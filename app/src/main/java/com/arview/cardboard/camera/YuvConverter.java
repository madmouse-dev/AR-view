package com.arview.cardboard.camera;

import android.graphics.Bitmap;
import android.media.Image;

import java.nio.ByteBuffer;

/**
 * Converts YUV_420_888 camera frames into an upright, downscaled ARGB bitmap.
 * All buffers are reused between frames: one instance belongs to one thread,
 * and the returned bitmap is valid until the next call.
 */
public final class YuvConverter {
    private final byte[][] planeData = new byte[3][];
    private final int[] rowStride = new int[3];
    private final int[] pixelStride = new int[3];
    private int sourceWidth;
    private int sourceHeight;
    private int[] pixels = new int[0];
    private Bitmap bitmap;

    /** Copies the planes out, so the caller can close the image right away. */
    public void load(Image image) {
        sourceWidth = image.getWidth();
        sourceHeight = image.getHeight();
        Image.Plane[] planes = image.getPlanes();
        for (int i = 0; i < 3; i++) {
            ByteBuffer buffer = planes[i].getBuffer();
            buffer.rewind();
            int length = buffer.remaining();
            if (planeData[i] == null || planeData[i].length < length) {
                planeData[i] = new byte[length];
            }
            buffer.get(planeData[i], 0, length);
            rowStride[i] = planes[i].getRowStride();
            pixelStride[i] = planes[i].getPixelStride();
        }
    }

    /** @param rotationDegrees clockwise rotation applied to the raw sensor image */
    public Bitmap toBitmap(int rotationDegrees, int maxLongSide) {
        int rotation = ((rotationDegrees % 360) + 360) % 360;
        boolean swapped = rotation == 90 || rotation == 270;
        int uprightWidth = swapped ? sourceHeight : sourceWidth;
        int uprightHeight = swapped ? sourceWidth : sourceHeight;
        float scale = Math.min(1f,
                maxLongSide / (float) Math.max(uprightWidth, uprightHeight));
        int width = Math.max(1, Math.round(uprightWidth * scale));
        int height = Math.max(1, Math.round(uprightHeight * scale));
        if (pixels.length != width * height) {
            pixels = new int[width * height];
        }
        convert(planeData, rowStride, pixelStride, sourceWidth, sourceHeight,
                rotation, width, height, pixels);
        if (bitmap == null || bitmap.getWidth() != width || bitmap.getHeight() != height) {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
        return bitmap;
    }

    static void convert(byte[][] planes, int[] rowStride, int[] pixelStride,
                        int sourceWidth, int sourceHeight, int rotation,
                        int width, int height, int[] out) {
        // For right-angle rotations a source offset is always the sum of one
        // term from the target column and one from the target row.
        int[] columnY = new int[width];
        int[] columnU = new int[width];
        int[] columnV = new int[width];
        int[] rowY = new int[height];
        int[] rowU = new int[height];
        int[] rowV = new int[height];
        boolean swapped = rotation == 90 || rotation == 270;
        boolean columnFlip = rotation == 90 || rotation == 180;
        boolean rowFlip = rotation == 180 || rotation == 270;
        axis(columnY, columnU, columnV, swapped, columnFlip,
                swapped ? sourceHeight : sourceWidth, rowStride, pixelStride);
        axis(rowY, rowU, rowV, !swapped, rowFlip,
                swapped ? sourceWidth : sourceHeight, rowStride, pixelStride);

        final byte[] planeY = planes[0];
        final byte[] planeU = planes[1];
        final byte[] planeV = planes[2];
        int index = 0;
        for (int ty = 0; ty < height; ty++) {
            final int baseY = rowY[ty];
            final int baseU = rowU[ty];
            final int baseV = rowV[ty];
            for (int tx = 0; tx < width; tx++) {
                final int y = planeY[baseY + columnY[tx]] & 0xff;
                final int u = (planeU[baseU + columnU[tx]] & 0xff) - 128;
                final int v = (planeV[baseV + columnV[tx]] & 0xff) - 128;
                out[index++] = 0xff000000
                        | clamp(y + ((1436 * v) >> 10)) << 16
                        | clamp(y - ((352 * u + 731 * v) >> 10)) << 8
                        | clamp(y + ((1815 * u) >> 10));
            }
        }
    }

    private static void axis(int[] y, int[] u, int[] v, boolean sourceRows, boolean flip,
                             int sourceSize, int[] rowStride, int[] pixelStride) {
        for (int t = 0; t < y.length; t++) {
            int s = Math.min(sourceSize - 1, (int) ((t + 0.5f) * sourceSize / y.length));
            if (flip) {
                s = sourceSize - 1 - s;
            }
            y[t] = s * (sourceRows ? rowStride[0] : pixelStride[0]);
            u[t] = (s >> 1) * (sourceRows ? rowStride[1] : pixelStride[1]);
            v[t] = (s >> 1) * (sourceRows ? rowStride[2] : pixelStride[2]);
        }
    }

    private static int clamp(int value) {
        return value < 0 ? 0 : Math.min(value, 255);
    }
}
