package com.prismraw.camera;

import java.io.*;
import java.util.Random;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

public class JpegProfileTest {
    private static byte[] original(byte[] source, byte[] profile) throws IOException {
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        JpegProfile.replace(new ByteArrayInputStream(source), target, profile);
        return target.toByteArray();
    }

    @Test public void streamingMatchesPreviousEncoderAtMarkerBoundaries() throws IOException {
        Random fixed = new Random(601750);
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(jpeg);
        data.writeShort(0xffd8);
        data.writeShort(0xffe0);
        data.writeShort(7);
        data.writeBytes("JFIF");
        data.writeByte(0);
        data.writeShort(0xffe1);
        data.writeShort(59002);
        data.write(new byte[59000]);
        data.writeShort(0xffda);
        data.writeShort(2);
        byte[] scan = new byte[151013];
        fixed.nextBytes(scan);
        data.write(scan);
        data.writeShort(0xffd9);
        byte[] profile = new byte[320];
        fixed.nextBytes(profile);
        byte[] previous = original(jpeg.toByteArray(), new byte[128]);
        for (byte[] source : new byte[][] {jpeg.toByteArray(), previous}) {
            byte[] expected = original(source, profile);
            for (int size : new int[]{1, 17, 32768, 65535, source.length}) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                try (OutputStream stream = JpegProfile.stream(output, profile)) {
                    for (int i=0; i<source.length; i+=size) {
                        if (size==1) stream.write(source[i]);
                        else stream.write(source, i, Math.min(size, source.length-i));
                    }
                }
                assertArrayEquals(expected, output.toByteArray());
            }
        }
    }

    @Test public void truncatedHeaderFailsOnClose() throws IOException {
        OutputStream stream = JpegProfile.stream(new ByteArrayOutputStream(), new byte[128]);
        stream.write(new byte[]{-1,-40,-1,-32,0,10});
        assertThrows(EOFException.class, stream::close);
    }
}
