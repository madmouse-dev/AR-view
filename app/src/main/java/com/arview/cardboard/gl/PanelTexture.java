package com.arview.cardboard.gl;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLUtils;

/** A 2D texture for interface bitmaps. Mipmaps keep small text from shimmering. */
final class PanelTexture {
    private static boolean mipmaps;

    private int id;
    private int width;
    private int height;

    /** Non-power-of-two mipmaps are only guaranteed from OpenGL ES 3.0 on. */
    static void detectSupport() {
        String version = GLES20.glGetString(GLES20.GL_VERSION);
        String extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS);
        mipmaps = (version != null && !version.contains("ES 2."))
                || (extensions != null && extensions.contains("GL_OES_texture_npot"));
    }

    int id() {
        return id;
    }

    /** Forgets the texture after the EGL context is gone. */
    void lost() {
        id = 0;
        width = 0;
        height = 0;
    }

    void upload(Bitmap bitmap) {
        begin();
        if (width == bitmap.getWidth() && height == bitmap.getHeight()) {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap);
        } else {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
            width = bitmap.getWidth();
            height = bitmap.getHeight();
        }
        end();
    }

    void upload(java.nio.ByteBuffer rgba, int newWidth, int newHeight) {
        begin();
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
        if (width == newWidth && height == newHeight) {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, newWidth, newHeight,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rgba);
        } else {
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, newWidth, newHeight,
                    0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rgba);
            width = newWidth;
            height = newHeight;
        }
        end();
    }

    void release() {
        if (id != 0) {
            GLES20.glDeleteTextures(1, new int[]{id}, 0);
        }
        lost();
    }

    private void begin() {
        if (id == 0) {
            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            id = ids[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                    mipmaps ? GLES20.GL_LINEAR_MIPMAP_LINEAR : GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER,
                    GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S,
                    GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T,
                    GLES20.GL_CLAMP_TO_EDGE);
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id);
        }
    }

    private void end() {
        if (mipmaps) {
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }
}
