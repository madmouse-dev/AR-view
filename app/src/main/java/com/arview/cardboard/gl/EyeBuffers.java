package com.arview.cardboard.gl;

import android.opengl.GLES20;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** One off-screen picture per eye and the lens correction that shows them. */
final class EyeBuffers {
    private static final String TAG = "ARViewEyes";

    private static final String VS =
            "attribute vec2 aPosition;\n"
                    + "varying vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPosition, 0.0, 1.0);\n"
                    + "  vUv = aPosition * 0.5 + 0.5;\n"
                    + "}\n";

    private static final String FS =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
                    + "precision highp float;\n"
                    + "#else\n"
                    + "precision mediump float;\n"
                    + "#endif\n"
                    + "uniform sampler2D uTexture;\n"
                    + "uniform float uAspect;\n"
                    + "uniform float uK1;\n"
                    + "uniform float uK2;\n"
                    + "uniform float uScale;\n"
                    + "uniform float uEyeShift;\n"
                    + "varying vec2 vUv;\n"
                    + "void main() {\n"
                    + "  vec2 p = vUv * 2.0 - 1.0;\n"
                    + "  p.x *= uAspect;\n"
                    + "  float r2 = dot(p, p);\n"
                    + "  p *= (1.0 + uK1 * r2 + uK2 * r2 * r2) * uScale;\n"
                    + "  vec2 uv = vec2(p.x / uAspect, p.y) * 0.5 + 0.5;\n"
                    + "  float inside = step(0.0, uv.x) * step(uv.x, 1.0)\n"
                    + "               * step(0.0, uv.y) * step(uv.y, 1.0);\n"
                    + "  vec2 s = clamp(uv + vec2(uEyeShift, 0.0), vec2(0.001), vec2(0.999));\n"
                    + "  gl_FragColor = vec4(texture2D(uTexture, s).rgb * inside, 1.0);\n"
                    + "}\n";

    private int program;
    private int textureLoc;
    private int aspectLoc;
    private int k1Loc;
    private int k2Loc;
    private int scaleLoc;
    private int shiftLoc;
    private FloatBuffer quad;

    private int[] framebuffers;
    private int[] textures;
    private int[] depths;
    private int count;
    int width;
    int height;

    /** Call from onSurfaceCreated: names from the previous context are void. */
    void init() {
        framebuffers = null;
        textures = null;
        depths = null;
        program = GlUtil.createProgram(VS, FS, new String[]{"aPosition"}, new int[]{0});
        textureLoc = GlUtil.uniform(program, "uTexture");
        aspectLoc = GlUtil.uniform(program, "uAspect");
        k1Loc = GlUtil.uniform(program, "uK1");
        k2Loc = GlUtil.uniform(program, "uK2");
        scaleLoc = GlUtil.uniform(program, "uScale");
        shiftLoc = GlUtil.uniform(program, "uEyeShift");
        quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f});
        quad.position(0);
    }

    boolean isReady() {
        return framebuffers != null && width > 0 && height > 0;
    }

    void resize(int screenWidth, int screenHeight, boolean mono) {
        release();
        count = mono ? 1 : 2;
        width = mono ? screenWidth : screenWidth / 2;
        height = screenHeight;
        framebuffers = new int[count];
        textures = new int[count];
        depths = new int[count];
        GLES20.glGenFramebuffers(count, framebuffers, 0);
        GLES20.glGenTextures(count, textures, 0);
        GLES20.glGenRenderbuffers(count, depths, 0);
        for (int eye = 0; eye < count; eye++) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[eye]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                    GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER,
                    GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S,
                    GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T,
                    GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, depths[eye]);
            GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16,
                    width, height);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffers[eye]);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, textures[eye], 0);
            GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT,
                    GLES20.GL_RENDERBUFFER, depths[eye]);
            int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                Log.e(TAG, "Eye framebuffer incomplete: 0x" + Integer.toHexString(status));
            }
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private void release() {
        if (framebuffers == null) {
            return;
        }
        GLES20.glDeleteFramebuffers(count, framebuffers, 0);
        GLES20.glDeleteTextures(count, textures, 0);
        GLES20.glDeleteRenderbuffers(count, depths, 0);
        framebuffers = null;
    }

    void bind(int eye) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffers[eye]);
        GLES20.glViewport(0, 0, width, height);
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        GLES20.glClearColor(0f, 0f, 0f, 1f);
        GLES20.glDepthMask(true);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
    }

    void present(float k1, float k2, float scale, float convergence) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glUseProgram(program);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glDisableVertexAttribArray(1);
        quad.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad);
        boolean mono = count == 1;
        GLES20.glUniform1i(textureLoc, 0);
        GLES20.glUniform1f(aspectLoc, width / (float) height);
        GLES20.glUniform1f(k1Loc, mono ? 0f : k1);
        GLES20.glUniform1f(k2Loc, mono ? 0f : k2);
        GLES20.glUniform1f(scaleLoc, mono ? 1f : scale);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        for (int eye = 0; eye < count; eye++) {
            GLES20.glUniform1f(shiftLoc, mono ? 0f : eye == 0 ? -convergence : convergence);
            GLES20.glViewport(eye * width, 0, width, height);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[eye]);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }
}
