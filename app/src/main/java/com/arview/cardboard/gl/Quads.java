package com.arview.cardboard.gl;

import android.opengl.GLES20;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Draws everything flat: textured windows with round corners and simple
 * antialiased shapes (rounded boxes, circles, rings, arcs, capsules).
 */
public final class Quads {
    private static final String VS =
            "uniform mat4 uMvp;\n"
                    + "attribute vec2 aPosition;\n"
                    + "varying vec2 vP;\n"
                    + "void main() {\n"
                    + "  vP = aPosition;\n"
                    + "  gl_Position = uMvp * vec4(aPosition, 0.0, 1.0);\n"
                    + "}\n";

    private static final String FS_HEAD =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
                    + "precision highp float;\n"
                    + "#else\n"
                    + "precision mediump float;\n"
                    + "#endif\n"
                    + "varying vec2 vP;\n"
                    + "uniform vec2 uSize;\n"
                    + "uniform float uRadius;\n"
                    + "uniform float uSoft;\n"
                    + "float box() {\n"
                    + "  vec2 q = abs(vP * uSize) - uSize * 0.5 + uRadius;\n"
                    + "  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - uRadius;\n"
                    + "}\n";

    private static final String TEXTURE_FS = FS_HEAD
            + "uniform sampler2D uTexture;\n"
            + "uniform float uAlpha;\n"
            + "uniform float uOpaque;\n"
            + "void main() {\n"
            + "  float mask = clamp(0.5 - box() / uSoft, 0.0, 1.0);\n"
            + "  vec4 c = texture2D(uTexture, vec2(vP.x + 0.5, 0.5 - vP.y));\n"
            + "  c.a = max(c.a, uOpaque);\n"
            + "  gl_FragColor = c * (mask * uAlpha);\n"
            + "}\n";

    private static final String SHAPE_FS = FS_HEAD
            + "uniform vec4 uColor;\n"
            + "uniform float uStroke;\n"
            + "uniform float uArc;\n"
            + "void main() {\n"
            + "  float d = box();\n"
            + "  if (uStroke > 0.0) d = abs(d + uStroke * 0.5) - uStroke * 0.5;\n"
            + "  float mask = clamp(0.5 - d / uSoft, 0.0, 1.0);\n"
            + "  float turn = atan(vP.x, vP.y) / 6.2831853;\n"
            + "  if (turn < 0.0) turn += 1.0;\n"
            + "  if (turn > uArc) mask = 0.0;\n"
            + "  float a = uColor.a * mask;\n"
            + "  gl_FragColor = vec4(uColor.rgb * a, a);\n"
            + "}\n";

    private int textureProgram;
    private int shapeProgram;
    private int tMvp;
    private int tSize;
    private int tRadius;
    private int tSoft;
    private int tAlpha;
    private int tOpaque;
    private int tTexture;
    private int sMvp;
    private int sSize;
    private int sRadius;
    private int sSoft;
    private int sColor;
    private int sStroke;
    private int sArc;
    private FloatBuffer quad;

    private final float[] viewProj = new float[16];
    private final float[] mvp = new float[16];
    private final float[] local = new float[16];
    private float soft = 0.002f;

    void init() {
        textureProgram = GlUtil.createProgram(VS, TEXTURE_FS,
                new String[]{"aPosition"}, new int[]{0});
        tMvp = GlUtil.uniform(textureProgram, "uMvp");
        tSize = GlUtil.uniform(textureProgram, "uSize");
        tRadius = GlUtil.uniform(textureProgram, "uRadius");
        tSoft = GlUtil.uniform(textureProgram, "uSoft");
        tAlpha = GlUtil.uniform(textureProgram, "uAlpha");
        tOpaque = GlUtil.uniform(textureProgram, "uOpaque");
        tTexture = GlUtil.uniform(textureProgram, "uTexture");
        shapeProgram = GlUtil.createProgram(VS, SHAPE_FS,
                new String[]{"aPosition"}, new int[]{0});
        sMvp = GlUtil.uniform(shapeProgram, "uMvp");
        sSize = GlUtil.uniform(shapeProgram, "uSize");
        sRadius = GlUtil.uniform(shapeProgram, "uRadius");
        sSoft = GlUtil.uniform(shapeProgram, "uSoft");
        sColor = GlUtil.uniform(shapeProgram, "uColor");
        sStroke = GlUtil.uniform(shapeProgram, "uStroke");
        sArc = GlUtil.uniform(shapeProgram, "uArc");
        quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{-0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f});
        quad.position(0);
    }

    /** Starts drawing in world space. @param pixel world size of one screen pixel */
    void beginWorld(float[] view, float[] proj, float pixel) {
        Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0);
        soft = Math.max(1e-5f, pixel * 1.4f);
        state();
    }

    /** Starts drawing in screen space: y is -1..1, x is -aspect..aspect. */
    void beginScreen(float aspect, int viewportHeight) {
        Matrix.setIdentityM(viewProj, 0);
        viewProj[0] = 1f / aspect;
        soft = 2f / viewportHeight * 1.4f;
        state();
    }

    private void state() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glDisableVertexAttribArray(1);
    }

    /** @param model places the centre of the quad; its size is applied here */
    void texture(int textureId, float[] model, float width, float height,
                 float radius, float alpha, boolean opaque) {
        if (textureId == 0 || alpha <= 0.003f) {
            return;
        }
        GLES20.glUseProgram(textureProgram);
        matrix(model, width, height, tMvp);
        GLES20.glUniform2f(tSize, width, height);
        GLES20.glUniform1f(tRadius, radius);
        GLES20.glUniform1f(tSoft, soft);
        GLES20.glUniform1f(tAlpha, alpha);
        GLES20.glUniform1f(tOpaque, opaque ? 1f : 0f);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
        GLES20.glUniform1i(tTexture, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    /**
     * @param stroke outline width, or 0 for a filled shape
     * @param arc visible part of the turn, clockwise from the top; 1 for all of it
     */
    void shape(float[] model, float width, float height, float radius, float stroke,
               int color, float alpha, float arc) {
        float a = (color >>> 24) / 255f * alpha;
        if (a <= 0.003f || width <= 0f || height <= 0f) {
            return;
        }
        GLES20.glUseProgram(shapeProgram);
        matrix(model, width, height, sMvp);
        GLES20.glUniform2f(sSize, width, height);
        GLES20.glUniform1f(sRadius, Math.min(radius, Math.min(width, height) * 0.5f));
        GLES20.glUniform1f(sSoft, soft);
        GLES20.glUniform4f(sColor, (color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f,
                (color & 255) / 255f, a);
        GLES20.glUniform1f(sStroke, stroke);
        GLES20.glUniform1f(sArc, arc);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    /** A line with round ends in screen space. */
    void capsule(float x0, float y0, float x1, float y1, float width, int color, float alpha) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float length = (float) Math.hypot(dx, dy);
        Matrix.setIdentityM(local, 0);
        if (length > 1e-6f) {
            local[0] = dx / length;
            local[1] = dy / length;
            local[4] = -dy / length;
            local[5] = dx / length;
        }
        local[12] = (x0 + x1) * 0.5f;
        local[13] = (y0 + y1) * 0.5f;
        shape(local, length + width, width, width * 0.5f, 0f, color, alpha, 1f);
    }

    /** A disc or a ring in screen space. */
    void circle(float x, float y, float diameter, float stroke, int color, float alpha,
                float arc) {
        Matrix.setIdentityM(local, 0);
        local[12] = x;
        local[13] = y;
        shape(local, diameter, diameter, diameter * 0.5f, stroke, color, alpha, arc);
    }

    private void matrix(float[] model, float width, float height, int location) {
        Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0);
        for (int i = 0; i < 4; i++) {
            mvp[i] *= width;
            mvp[4 + i] *= height;
        }
        GLES20.glUniformMatrix4fv(location, 1, false, mvp, 0);
        quad.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad);
    }
}
