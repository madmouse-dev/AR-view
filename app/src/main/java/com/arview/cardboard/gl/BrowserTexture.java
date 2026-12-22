package com.arview.cardboard.gl;

import android.media.Image;
import android.media.ImageReader;
import android.util.Log;

import com.arview.cardboard.browser.BrowserController;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Copies the latest picture of the web page into a texture. */
final class BrowserTexture {
    private final BrowserController browser;
    private final PanelTexture texture = new PanelTexture();
    private ByteBuffer packed;

    BrowserTexture(BrowserController browser) {
        this.browser = browser;
    }

    int id() {
        return texture.id();
    }

    void lost() {
        texture.lost();
    }

    /** Pictures are taken even while hidden, otherwise the page stops drawing. */
    void update(boolean visible) {
        ImageReader reader = browser == null ? null : browser.getImageReader();
        if (reader == null) {
            return;
        }
        try (Image image = reader.acquireLatestImage()) {
            if (image == null || (!visible && texture.id() != 0)) {
                return;
            }
            int width = image.getWidth();
            int height = image.getHeight();
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer source = plane.getBuffer();
            int stride = plane.getRowStride();
            // Never hand the reader's own memory to OpenGL: some drivers (the
            // Android emulator's too) hang on it.
            if (packed == null || packed.capacity() < width * height * 4) {
                packed = ByteBuffer.allocateDirect(width * height * 4)
                        .order(ByteOrder.nativeOrder());
            }
            packed.clear();
            if (stride == width * 4) {
                source.position(0);
                source.limit(width * height * 4);
                packed.put(source);
            } else {
                for (int y = 0; y < height; y++) {
                    source.limit(y * stride + width * 4);
                    source.position(y * stride);
                    packed.put(source);
                }
            }
            packed.flip();
            texture.upload(packed, width, height);
        } catch (Throwable t) {
            Log.w("ARViewBrowser", "Could not update the browser picture", t);
        }
    }
}
