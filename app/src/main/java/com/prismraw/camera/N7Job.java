// SPDX-License-Identifier: GPL-3.0-only
// JCam 10.1 (y-g-jiang/Jiangtherapee-Cam). Adapted for Mira, 2026-12-14.
package com.prismraw.camera;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.Log;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

final class N7Job {
    private static final String TAG = "MiraEngine";
    static { System.loadLibrary("JCamN7"); }
    interface Progress { void update(int done, int total); }

    private final Progress listener;
    private final File alignmentLog;
    private Process matcher;
    static final boolean COMPACT=loadCompact();
    private static boolean loadCompact(){
        try {System.loadLibrary("JCamN7Raw");return true;}
        catch(LinkageError e){Log.w(TAG,"N7 compact decoder unavailable",e);return false;}
    }
    static native String compactRaw(String path,String prefix);
    private static native void warmNative(String kernel);
    private static final java.util.concurrent.atomic.AtomicBoolean preparing=new java.util.concurrent.atomic.AtomicBoolean();
    static void warm(File kernel) {
        if(!preparing.compareAndSet(false,true))return;
        try{
            Thread thread=new Thread(()->{
                try{warmNative(kernel.getPath());}
                catch(Throwable e){preparing.set(false);Log.w(TAG,"N7 OpenCL warmup",e);}
            },"n7-opencl-build");
            thread.start();
        }catch(RuntimeException | OutOfMemoryError e){preparing.set(false);}
    }
    private JSONObject measurements;
    private Decoded noiseReference;
    private float[] shotProfile;
    private int noiseFrames;
    private boolean measureEnabled;
    void finishPreparation() throws Exception {
        awaitAlignment();
        listener.update(-3,0);
        if (noiseReference!=null && measurements==null) {
            measurements=temporalNoise(alignmentLog.getParentFile(),noiseReference,noiseFrames,shotProfile,measureEnabled);
        }
    }
    private boolean alignmentReady;

    N7Job(Progress listener, File job) {
        this.listener = listener;
        alignmentLog = new File(job, "alignment.log");
    }

    void prepare(Process matcher, Decoded reference, float[] noise) {
        this.matcher = matcher;
        noiseReference = reference;
        noiseFrames = noise.length / 8;
        shotProfile = noise;
        measureEnabled = true;
    }

    void nativeCheckpoint(String message) { Log.d(TAG, message); }
    void progress(int done, int total) { listener.update(done, total); }

    static void encodeJpeg(Bitmap image, File file, int quality, byte[] profile) throws IOException {
        try (java.io.OutputStream out = JpegProfile.stream(
                new BufferedOutputStream(new FileOutputStream(file), 256 * 1024), profile)) {
            if (!image.compress(Bitmap.CompressFormat.JPEG, quality, out)) throw new IOException("N7 JPEG 编码失败");
        }
    }

    void awaitAlignment() throws IOException, InterruptedException {
        if (alignmentReady) return;
        int status = matcher.waitFor();
        if (alignmentLog.length() > 0 && alignmentLog.length() < 64 * 1024) {
            List<String> lines = Files.readAllLines(alignmentLog.toPath(), StandardCharsets.UTF_8);
            for (String line : lines) Log.i(TAG, line);
            Log.i(TAG, "JSR-Nano DIS ARM NEON 退出码 " + status + "\n" + String.join("\n", lines));
        }
        if (status != 0) throw new IOException("DIS NEON 配准失败，退出码 " + status);
        alignmentReady = true;
    }

    void stopAlignment() {
        stopProcess(matcher);
    }

    private static void stopProcess(Process process) {
        if (process == null || !process.isAlive()) return;
        process.destroyForcibly();
        boolean interrupted = false;
        while (process.isAlive()) {
            try { process.waitFor(); }
            catch (InterruptedException stopping) { interrupted = true; }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private JSONObject temporalNoise(File job, Decoded reference, int frames, float[] noise,
                                     boolean measureNoise) throws Exception {
        JSONObject summary = new JSONObject();
        if (!measureNoise) return summary.put("mode", "iso_calibration");
        awaitAlignment();
        long started = SystemClock.elapsedRealtime();
        double black = 0;
        for (int p = 0; p < 4; p++) black += reference.classic.getJSONArray(p).getDouble(0) / 4;
        // The f32 plane is already normalized per pixel. This span only scales the statistics.
        double span = reference.metadata.getDouble("white") - black;
        JSONObject neif = readNeif(job);
        JSONArray neifPhases = neif.optJSONArray("phases");
        summary.put("neif", neif);
        double[] neifRead = new double[4], neifShot = new double[4];
        boolean needsFallback = false;
        for (int p = 0; p < 4; p++) {
            JSONObject phase = neifPhases == null ? null : neifPhases.optJSONObject(p);
            if (phase != null) {
                neifRead[p] = positiveVariance(phase.optDouble("readVariance", 0));
                neifShot[p] = positiveVariance(phase.optDouble("shot", 0));
            }
            needsFallback |= neifRead[p] == 0 || neifShot[p] == 0;
        }
        N7TemporalNoise.Estimate estimate = new N7TemporalNoise.Estimate();
        if (needsFallback) {
            try {
                estimate = N7TemporalNoise.estimate(job, reference.width, reference.height, frames, span, noise);
            } catch (IOException error) {
                Log.w(TAG, "N7 temporal noise could not read the aligned RAW samples", error);
            }
        }
        N7TemporalNoise.Phase[] phases = estimate.phases;
        JSONArray measurements = new JSONArray();
        int reads = 0, shots = 0;
        for (int p = 0; p < phases.length; p++) {
            N7TemporalNoise.Phase sample = phases[p];
            double read = neifRead[p] > 0 ? neifRead[p] : sample.read;
            double shot = neifShot[p] > 0 ? neifShot[p] : sample.shot;
            JSONObject phase = new JSONObject().put("phase", p).put("stableTiles", sample.tiles)
                .put("darkTiles", sample.dark).put("brightTiles", sample.bright)
                .put("rowVariance", sample.row).put("fallbackShot", noise[p])
                .put("fallbackReadVariance", noise[p + 4]);
            if (read > 0) {
                reads++;
                phase.put("readSource", neifRead[p] > 0 ? "NEIF" : "N7")
                    .put("readVariance", read).put("readSigmaDn", Math.sqrt(read) * span);
                for (int f = 0; f < frames; f++) noise[8 * f + 4 + p] = (float) read;
            }
            if (shot > 0) {
                shots++;
                phase.put("shotSource", neifShot[p] > 0 ? "NEIF" : "N7").put("shot", shot);
                for (int f = 0; f < frames; f++) noise[8 * f + p] = (float) shot;
            }
            measurements.put(phase);
        }
        summary.put("mode", "aligned_temporal").put("frames", frames)
            .put("alignedFrames", neif.optInt("alignedFrames", estimate.alignedFrames)).put("spanDn", span)
            .put("readPhases", reads).put("shotPhases", shots).put("phases", measurements)
            .put("ms", SystemClock.elapsedRealtime() - started);
        Log.i(TAG, "N7_TEMPORAL_NOISE " + summary);
        return summary;
    }

    private static double positiveVariance(double value) {
        return value > 0 && Double.isFinite(value) ? value : 0;
    }

    private static JSONObject readNeif(File job) {
        File report = new File(job, "n7-neif.json");
        if (!report.isFile()) return new JSONObject();
        try {
            return new JSONObject(new String(Files.readAllBytes(report.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | org.json.JSONException error) {
            Log.w(TAG, "Could not read the NEIF estimate", error);
            return new JSONObject();
        }
    }

    static void writeNoise(float[] values, int offset, Integer iso) {
        // Same electron-domain curve as mobile-jsr-sf/run.py, expressed in normalized RAW units.
        int sensitivity = iso == null || iso <= 0 ? 100 : iso;
        double fullwell = 43900.0 * 50.0 / sensitivity;
        double stops = Math.log(sensitivity / 50.0) / Math.log(2.0);
        double read = 20.0 * Math.pow(0.25, Math.max(0.0, Math.min(1.0, stops / 5.0)));
        Arrays.fill(values, offset, offset + 4, (float) (1.0 / fullwell));
        Arrays.fill(values, offset + 4, offset + 8, (float) Math.pow(read / fullwell, 2));
    }

    static final class Decoded {
        final int width, height, flip;
        final int[] phase;
        final JSONObject metadata;
        final JSONArray classic;

        Decoded(JSONObject metadata, int[] phase, JSONArray classic) throws Exception {
            this.metadata=metadata;
            this.phase=phase;
            this.classic=classic;
            width=metadata.getInt("width");
            height=metadata.getInt("height");
            flip=metadata.getInt("flip");
        }
    }

    native double[] runNative(N7Htp.Job htp, String kernels, String directory, int width, int height, int flip,
        int[] phase, float[] noise, double[] color, float previewExposureScale, Bitmap bitmap, int cells, boolean deghost,
        android.content.res.AssetManager assets)
        throws IOException;
}
