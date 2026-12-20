// SPDX-License-Identifier: GPL-3.0-only
// JCam 11.3 Night 601750. JNI class and method names form part of the ABI.
package com.prismraw.camera;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.os.Build;
import android.util.Log;
import com.qualcomm.qti.QnnDelegate;
import org.tensorflow.lite.Interpreter;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

final class NightNet implements AutoCloseable {
    private static final String TOKEN="ntc5b0a6150e3d44497b5101828b241233e2f1445a1bab2283b78c0ef264579b6d";
    private static final int SIDE=328;
    private QnnDelegate delegate;
    private Interpreter interpreter;
    private ByteBuffer[] inputs;
    private ByteBuffer result;
    private N7Job.Progress progress;

    private static FutureTask<Void> warming;
    private static boolean opened;

    private static boolean isQnn(){
        return Build.HARDWARE.startsWith("qcom") || Build.BOARD.startsWith("kalama")
                || (Build.VERSION.SDK_INT>=31 && Build.SOC_MODEL.startsWith("SM"));
    }
    private static File cache(Context app){
        return new File(app.getCodeCacheDir(),"night-601750-"+Build.FINGERPRINT.hashCode());
    }

    // Closing the delegate persists its compiled QNN graph. Never allocate the
    // two full tile buffers here. A shot can wait for a cold graph off the UI.
    static synchronized void warm(Context context){
        if(opened || warming!=null || !isQnn())return;
        Context app=context.getApplicationContext();
        FutureTask<Void> task=new FutureTask<>(()->{
            File[] binaries=cache(app).listFiles(f->f.getName().endsWith(".bin") && f.length()>4096);
            if(binaries!=null && binaries.length>0)return null;
            try(NightNet ignored=new NightNet(app,true)){
                Log.i("MiraNight","601750 graph ready");
            }catch(Exception | LinkageError | OutOfMemoryError e){
                Log.w("MiraNight","Graph warmup skipped",e);
            }
            return null;
        });
        N7Htp.warmNight(task);
        warming=task;
    }

    static NightNet load(Context context) throws IOException {
        System.loadLibrary("JCamNight");
        FutureTask<Void> ready;
        synchronized(NightNet.class){opened=true;ready=warming;}
        if(ready!=null){
            try{ready.get();}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
            catch(ExecutionException e){Log.w("MiraNight","Graph warmup failed",e.getCause());}
        }
        if(isQnn()){
            try {return new NightNet(context,true);}
            catch(Exception | LinkageError failure){
                Log.w("MiraNight","HTP unavailable, using CPU: "+failure.getClass().getSimpleName());
            }
        }
        return new NightNet(context,false);
    }

    private NightNet(Context context, boolean htp) throws IOException {
        ByteBuffer model;
        try(AssetFileDescriptor asset=context.getAssets().openFd("n7v5/night601750.tflite");
            FileInputStream file=new FileInputStream(asset.getFileDescriptor())){
            model=file.getChannel().map(FileChannel.MapMode.READ_ONLY,asset.getStartOffset(),asset.getLength());
        }
        try {
            Interpreter.Options options=new Interpreter.Options().setNumThreads(htp?3:5).setUseXNNPACK(!htp);
            if(htp){
                QnnDelegate.Options q=new QnnDelegate.Options();
                File libs=new File(context.getApplicationInfo().nativeLibraryDir);
                q.setBackendType(QnnDelegate.Options.BackendType.HTP_BACKEND);
                q.setLibraryPath(new File(libs,"libQnnHtp.so").getPath());
                q.setSkelLibraryDir(libs.getPath());
                q.setHtpPrecision(QnnDelegate.Options.HtpPrecision.HTP_PRECISION_FP16);
                q.setHtpPerformanceMode(QnnDelegate.Options.HtpPerformanceMode.HTP_PERFORMANCE_BURST);
                q.setHtpUseConvHmx(QnnDelegate.Options.HtpUseConvHmx.HTP_CONV_HMX_ON);
                q.setLogLevel(QnnDelegate.Options.LogLevel.LOG_LEVEL_ERROR);
                File cache=cache(context);
                if(cache.isDirectory() || cache.mkdirs()){
                    q.setModelToken(TOKEN);
                    q.setCacheDir(cache.getPath());
                }
                delegate=new QnnDelegate(q);
                options.addDelegate(delegate);
            }
            interpreter=new Interpreter(model,options);
            if(!Arrays.equals(interpreter.getInputTensor(0).shape(),new int[]{20,SIDE,SIDE,12}) ||
               !Arrays.equals(interpreter.getOutputTensor(0).shape(),new int[]{1,SIDE,SIDE,12}))
                throw new IOException("Night tensor shape");
        }catch(Throwable e){close();throw e;}
    }

    private native double[] process(String folder,int width,int height,int flip,int[] phase,
        float[] noise,double[] matrix,float scale,Bitmap jpeg,ByteBuffer first,ByteBuffer second,
        ByteBuffer out,int side);

    // Native code fills the next input tile while this one is being inferred.
    private void invoke(int index,int total){
        ByteBuffer tile=inputs[index&1];
        tile.rewind();
        result.rewind();
        interpreter.run(tile,result);
        progress.update(index+1,total);
    }
    private static ByteBuffer buffer(int n){
        return ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder());
    }
    double[] run(File dir,int width,int height,int flip,int[] phase,float[] noise,double[] matrix,
                 float scale,Bitmap image,N7Job.Progress callback) {
        progress=callback;
        int n=interpreter.getInputTensor(0).numBytes();
        inputs=new ByteBuffer[]{buffer(n),buffer(n)};
        result=buffer(interpreter.getOutputTensor(0).numBytes());
        Log.i("MiraNight","601750 "+(delegate==null?"CPU":"HTP")+" "+width+"x"+height+" flip="+flip);
        return process(dir.getPath(),width,height,flip,phase,noise,matrix,scale,image,inputs[0],inputs[1],result,SIDE);
    }
    @Override public void close(){
        try{if(interpreter!=null)interpreter.close();}
        finally{
            interpreter=null;
            if(delegate!=null)delegate.close();
            delegate=null;
            inputs=null;
            result=null;
            progress=null;
        }
    }
}
