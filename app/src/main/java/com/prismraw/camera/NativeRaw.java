// SPDX-License-Identifier: GPL-3.0-only
// JCam 10.1 (y-g-jiang/Jiangtherapee-Cam). Adapted for Mira, 2026-12-14.
package com.prismraw.camera;
final class NativeRaw {
 static final class Cancellation { volatile boolean cancelled; volatile int percent=-1; }
 static {System.loadLibrary("prism");}
 static native long open(int fd) throws java.io.IOException;
 static native String metadata(long handle);
 static native int[] n7Mosaic(long handle,String output,String censor,String sensorCodes) throws java.io.IOException;
 static native String classicSpec(long handle) throws java.io.IOException;
 static native float renderCapture(long h,android.graphics.Bitmap target,double[] matrix,double autoEv);
 static native void colorInput(long h,double[] camera,double[] display,java.nio.ByteBuffer out);
 static native void close(long handle);
}
