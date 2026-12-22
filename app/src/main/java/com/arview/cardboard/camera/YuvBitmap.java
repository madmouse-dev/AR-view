package com.arview.cardboard.camera;

import android.graphics.Bitmap;
import android.media.Image;

import java.nio.ByteBuffer;

/**
 * Converts a YUV_420_888 camera frame directly into an upright ARGB bitmap.
 * The rotation is applied while converting, so no second bitmap copy is needed.
 */
public final class YuvBitmap {
    private YuvBitmap() {
    }

    /**
     * @param rotationDegrees clockwise rotation applied to the raw sensor image
     */
    public static Bitmap convert(Image image, int rotationDegrees) {
        return convert(image, rotationDegrees, 0);
    }

    /**
     * Same conversion as {@link #convert(Image, int)} but optionally scales
     * the upright image down so its longest side is at most maxLongSide.
     * MediaPipe hand tracking does not need full camera resolution and the
     * smaller bitmap is noticeably faster.
     */
    public static Bitmap convert(Image image, int rotationDegrees, int maxLongSide) {
        int rotation = ((rotationDegrees % 360) + 360) % 360;
        if (rotation != 90 && rotation != 180 && rotation != 270) {
            rotation = 0;
        }

        final int sourceWidth = image.getWidth();
        final int sourceHeight = image.getHeight();
        final boolean swapped = rotation == 90 || rotation == 270;
        final int uprightWidth = swapped ? sourceHeight : sourceWidth;
        final int uprightHeight = swapped ? sourceWidth : sourceHeight;
        final int longSide = Math.max(uprightWidth, uprightHeight);
        final float scale = maxLongSide > 0 && longSide > maxLongSide
                ? maxLongSide / (float) longSide
                : 1f;
        final int targetWidth = Math.max(1, Math.round(uprightWidth * scale));
        final int targetHeight = Math.max(1, Math.round(uprightHeight * scale));

        final Image.Plane[] planes = image.getPlanes();
        final ByteBuffer yBuffer = planes[0].getBuffer();
        final ByteBuffer uBuffer = planes[1].getBuffer();
        final ByteBuffer vBuffer = planes[2].getBuffer();
        final int yRowStride = planes[0].getRowStride();
        final int yPixelStride = planes[0].getPixelStride();
        final int uRowStride = planes[1].getRowStride();
        final int uPixelStride = planes[1].getPixelStride();
        final int vRowStride = planes[2].getRowStride();
        final int vPixelStride = planes[2].getPixelStride();

        final int[] pixels = new int[targetWidth * targetHeight];
        int out = 0;

        for (int ty = 0; ty < targetHeight; ty++) {
            final int displayY = Math.min(uprightHeight - 1,
                    Math.max(0, (int) ((ty + 0.5f) * uprightHeight / targetHeight)));
            for (int tx = 0; tx < targetWidth; tx++) {
                final int displayX = Math.min(uprightWidth - 1,
                        Math.max(0, (int) ((tx + 0.5f) * uprightWidth / targetWidth)));
                int sx;
                int sy;
                switch (rotation) {
                    case 90:
                        sx = displayY;
                        sy = sourceHeight - 1 - displayX;
                        break;
                    case 180:
                        sx = sourceWidth - 1 - displayX;
                        sy = sourceHeight - 1 - displayY;
                        break;
                    case 270:
                        sx = sourceWidth - 1 - displayY;
                        sy = displayX;
                        break;
                    case 0:
                    default:
                        sx = displayX;
                        sy = displayY;
                        break;
                }

                final int y = yBuffer.get(sy * yRowStride + sx * yPixelStride) & 0xff;
                final int chromaX = sx >> 1;
                final int chromaY = sy >> 1;
                final int u = (uBuffer.get(chromaY * uRowStride + chromaX * uPixelStride) & 0xff) - 128;
                final int v = (vBuffer.get(chromaY * vRowStride + chromaX * vPixelStride) & 0xff) - 128;

                final int r = y + ((1436 * v) >> 10);
                final int g = y - ((352 * u + 731 * v) >> 10);
                final int b = y + ((1815 * u) >> 10);

                pixels[out++] = 0xff000000
                        | (clamp(r) << 16)
                        | (clamp(g) << 8)
                        | clamp(b);
            }
        }

        return Bitmap.createBitmap(pixels, targetWidth, targetHeight, Bitmap.Config.ARGB_8888);
    }

    private static int clamp(int value) {
        return value < 0 ? 0 : (value > 255 ? 255 : value);
    }
}
