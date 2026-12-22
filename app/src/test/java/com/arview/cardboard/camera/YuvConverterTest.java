package com.arview.cardboard.camera;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Checks the table-driven conversion against the direct per-pixel mapping. */
public class YuvConverterTest {
    private static final int W = 16;
    private static final int H = 12;

    @Test
    public void everyRotationReadsTheRightPixels() {
        int stride = W + 4;
        byte[][] planes = {new byte[stride * H], new byte[stride * H / 2],
                new byte[stride * H / 2]};
        for (int i = 0; i < planes[0].length; i++) {
            planes[0][i] = (byte) (i * 7);
        }
        for (int p = 1; p < 3; p++) {
            for (int i = 0; i < planes[p].length; i++) {
                planes[p][i] = (byte) (128 + (i * p * 5) % 40);
            }
        }
        int[] rows = {stride, stride, stride};
        int[] steps = {1, 2, 2};
        for (int rotation = 0; rotation < 360; rotation += 90) {
            boolean swapped = rotation % 180 == 90;
            int w = (swapped ? H : W) / 2;
            int h = (swapped ? W : H) / 2;
            int[] out = new int[w * h];
            YuvConverter.convert(planes, rows, steps, W, H, rotation, w, h, out);
            for (int ty = 0; ty < h; ty++) {
                for (int tx = 0; tx < w; tx++) {
                    int dx = tx * 2 + 1;
                    int dy = ty * 2 + 1;
                    int sx = dx;
                    int sy = dy;
                    if (rotation == 90) {
                        sx = dy;
                        sy = H - 1 - dx;
                    } else if (rotation == 180) {
                        sx = W - 1 - dx;
                        sy = H - 1 - dy;
                    } else if (rotation == 270) {
                        sx = W - 1 - dy;
                        sy = dx;
                    }
                    assertEquals("rotation " + rotation + " at " + tx + "," + ty,
                            pixel(planes, stride, sx, sy), out[ty * w + tx]);
                }
            }
        }
    }

    private static int pixel(byte[][] planes, int stride, int sx, int sy) {
        int y = planes[0][sy * stride + sx] & 0xff;
        int u = (planes[1][(sy >> 1) * stride + (sx >> 1) * 2] & 0xff) - 128;
        int v = (planes[2][(sy >> 1) * stride + (sx >> 1) * 2] & 0xff) - 128;
        int r = Math.max(0, Math.min(255, y + ((1436 * v) >> 10)));
        int g = Math.max(0, Math.min(255, y - ((352 * u + 731 * v) >> 10)));
        int b = Math.max(0, Math.min(255, y + ((1815 * u) >> 10)));
        return 0xff000000 | r << 16 | g << 8 | b;
    }
}
