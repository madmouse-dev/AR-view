package com.arview.cardboard.gl;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.Matrix;

import com.arview.cardboard.R;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Draws the three holographic scenes and the floating text cards.
 * Works with OpenGL ES 2.0 and does not allocate textures or programs per frame.
 */
public final class SceneRenderer {
    public static final int SCENE_COUNT = 3;

    private static final float[] C_CYAN = {0.32f, 0.88f, 0.95f};
    private static final float[] C_VIOLET = {0.55f, 0.49f, 1.00f};
    private static final float[] C_PINK = {1.00f, 0.36f, 0.78f};
    private static final float[] C_ORANGE = {1.00f, 0.70f, 0.36f};
    private static final float[] C_GREEN = {0.43f, 1.00f, 0.69f};
    private static final float[] C_BLUE = {0.36f, 0.60f, 1.00f};
    private static final float[] C_WHITE = {0.90f, 0.97f, 1.00f};

    private static final float[][] CUBE_POSITIONS = {
            {0.00f, 0.05f, -2.80f},
            {-0.82f, 0.27f, -2.95f},
            {0.84f, 0.22f, -2.90f},
            {-0.48f, -0.38f, -2.55f},
            {0.55f, -0.32f, -2.50f},
            {0.05f, 0.52f, -3.15f}
    };
    private static final float[] CUBE_SIZES = {0.36f, 0.22f, 0.26f, 0.17f, 0.15f, 0.18f};
    private static final float[] CUBE_SPEEDS = {18f, -22f, 16f, -26f, 20f, -15f};
    private static final float[][] CUBE_COLORS = {
            C_CYAN, C_VIOLET, C_PINK, C_ORANGE, C_GREEN, C_BLUE
    };

    private static final float[] ORBIT_RADII = {0.55f, 0.78f, 0.42f};
    private static final float[] ORBIT_SIZES = {0.10f, 0.075f, 0.12f};
    private static final float[] ORBIT_TILTS = {65f, 38f, 78f};
    private static final float[] ORBIT_YAWS = {0f, 32f, -28f};
    private static final float[] ORBIT_SPEEDS = {55f, -38f, 70f};
    private static final float[][] ORBIT_COLORS = {C_CYAN, C_VIOLET, C_PINK};

    private static final String MESH_VS =
            "uniform mat4 uMvp;\n"
                    + "uniform mat4 uModel;\n"
                    + "attribute vec3 aPosition;\n"
                    + "attribute vec3 aNormal;\n"
                    + "varying mediump vec3 vNormal;\n"
                    + "varying mediump vec3 vWorldPos;\n"
                    + "void main() {\n"
                    + "  vec4 world = uModel * vec4(aPosition, 1.0);\n"
                    + "  vWorldPos = world.xyz;\n"
                    + "  vNormal = (uModel * vec4(aNormal, 0.0)).xyz;\n"
                    + "  gl_Position = uMvp * vec4(aPosition, 1.0);\n"
                    + "}\n";

    private static final String MESH_FS =
            "precision mediump float;\n"
                    + "uniform vec3 uColor;\n"
                    + "uniform vec3 uEmissive;\n"
                    + "uniform float uAlpha;\n"
                    + "uniform float uRim;\n"
                    + "varying vec3 vNormal;\n"
                    + "varying vec3 vWorldPos;\n"
                    + "void main() {\n"
                    + "  vec3 n = normalize(vNormal);\n"
                    + "  vec3 viewDir = normalize(-vWorldPos);\n"
                    + "  float diffuse = max(dot(n, normalize(vec3(0.35, 0.65, 0.70))), 0.0);\n"
                    + "  float rim = pow(1.0 - clamp(dot(n, viewDir), 0.0, 1.0), 2.4);\n"
                    + "  vec3 color = uColor * (0.30 + 0.70 * diffuse)\n"
                    + "             + uEmissive * (0.35 + 0.65 * rim)\n"
                    + "             + vec3(1.0) * rim * uRim;\n"
                    + "  gl_FragColor = vec4(color, uAlpha);\n"
                    + "}\n";

    private static final String POINT_VS =
            "uniform mat4 uMvp;\n"
                    + "uniform float uPointSize;\n"
                    + "attribute vec3 aPosition;\n"
                    + "void main() {\n"
                    + "  gl_Position = uMvp * vec4(aPosition, 1.0);\n"
                    + "  gl_PointSize = uPointSize;\n"
                    + "}\n";

    private static final String POINT_FS =
            "precision mediump float;\n"
                    + "uniform vec3 uColor;\n"
                    + "uniform float uAlpha;\n"
                    + "void main() {\n"
                    + "  vec2 c = gl_PointCoord - vec2(0.5);\n"
                    + "  float falloff = smoothstep(0.5, 0.0, length(c));\n"
                    + "  gl_FragColor = vec4(uColor, falloff * uAlpha);\n"
                    + "}\n";

    private static final String LINE_VS =
            "uniform mat4 uMvp;\n"
                    + "attribute vec3 aPosition;\n"
                    + "void main() {\n"
                    + "  gl_Position = uMvp * vec4(aPosition, 1.0);\n"
                    + "}\n";

    private static final String LINE_FS =
            "precision mediump float;\n"
                    + "uniform vec3 uColor;\n"
                    + "uniform float uAlpha;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = vec4(uColor, uAlpha);\n"
                    + "}\n";

    private static final String LABEL_VS =
            "uniform mat4 uMvp;\n"
                    + "attribute vec3 aPosition;\n"
                    + "attribute vec2 aUv;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_Position = uMvp * vec4(aPosition, 1.0);\n"
                    + "  vUv = aUv;\n"
                    + "}\n";

    private static final String LABEL_FS =
            "precision mediump float;\n"
                    + "uniform sampler2D uTexture;\n"
                    + "varying vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = texture2D(uTexture, vUv);\n"
                    + "}\n";

    private final Context context;
    private boolean initialized = false;

    private int meshProgram;
    private int pointProgram;
    private int lineProgram;
    private int labelProgram;

    private int meshMvpLoc;
    private int meshModelLoc;
    private int meshColorLoc;
    private int meshEmissiveLoc;
    private int meshAlphaLoc;
    private int meshRimLoc;
    private int pointMvpLoc;
    private int pointSizeLoc;
    private int pointColorLoc;
    private int pointAlphaLoc;
    private int lineMvpLoc;
    private int lineColorLoc;
    private int lineAlphaLoc;
    private int labelMvpLoc;
    private int labelTextureLoc;

    private Mesh cubeMesh;
    private Mesh sphereMesh;
    private Mesh torusThick;
    private Mesh torusThin;
    private Mesh octahedronMesh;
    private Mesh portalParticles;
    private Mesh starParticles;
    private Mesh orbitLine;

    private LabelTexture[] titleLabels;
    private LabelTexture hintNoHands;
    private LabelTexture hintHands;
    private FloatBuffer labelBuffer;

    public SceneRenderer(Context context) {
        this.context = context.getApplicationContext();
    }

    public void init() {
        meshProgram = GlUtil.createProgram(MESH_VS, MESH_FS,
                new String[]{"aPosition", "aNormal"}, new int[]{0, 1});
        pointProgram = GlUtil.createProgram(POINT_VS, POINT_FS,
                new String[]{"aPosition"}, new int[]{0});
        lineProgram = GlUtil.createProgram(LINE_VS, LINE_FS,
                new String[]{"aPosition"}, new int[]{0});
        labelProgram = GlUtil.createProgram(LABEL_VS, LABEL_FS,
                new String[]{"aPosition", "aUv"}, new int[]{0, 1});

        meshMvpLoc = GlUtil.uniform(meshProgram, "uMvp");
        meshModelLoc = GlUtil.uniform(meshProgram, "uModel");
        meshColorLoc = GlUtil.uniform(meshProgram, "uColor");
        meshEmissiveLoc = GlUtil.uniform(meshProgram, "uEmissive");
        meshAlphaLoc = GlUtil.uniform(meshProgram, "uAlpha");
        meshRimLoc = GlUtil.uniform(meshProgram, "uRim");

        pointMvpLoc = GlUtil.uniform(pointProgram, "uMvp");
        pointSizeLoc = GlUtil.uniform(pointProgram, "uPointSize");
        pointColorLoc = GlUtil.uniform(pointProgram, "uColor");
        pointAlphaLoc = GlUtil.uniform(pointProgram, "uAlpha");

        lineMvpLoc = GlUtil.uniform(lineProgram, "uMvp");
        lineColorLoc = GlUtil.uniform(lineProgram, "uColor");
        lineAlphaLoc = GlUtil.uniform(lineProgram, "uAlpha");

        labelMvpLoc = GlUtil.uniform(labelProgram, "uMvp");
        labelTextureLoc = GlUtil.uniform(labelProgram, "uTexture");

        cubeMesh = buildCube();
        sphereMesh = buildSphere(28, 18);
        torusThick = buildTorus(0.11f, 56, 16);
        torusThin = buildTorus(0.035f, 64, 10);
        octahedronMesh = buildOctahedron();
        portalParticles = buildPortalParticles();
        starParticles = buildStarParticles();
        orbitLine = buildOrbitLine(128);

        buildLabels();
        labelBuffer = ByteBuffer.allocateDirect(4 * 5 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        // Canvas bitmaps are stored top-to-bottom, while GL texture row 0
        // corresponds to V=0. Flip V here so labels are not upside down.
        labelBuffer.put(new float[]{
                -0.5f, -0.5f, 0f, 0f, 1f,
                0.5f, -0.5f, 0f, 1f, 1f,
                -0.5f, 0.5f, 0f, 0f, 0f,
                0.5f, 0.5f, 0f, 1f, 0f
        });
        labelBuffer.position(0);

        initialized = true;
    }

    private void buildLabels() {
        titleLabels = new LabelTexture[SCENE_COUNT];
        titleLabels[0] = LabelTexture.createTitle(context,
                context.getString(R.string.scene_portal_title),
                context.getString(R.string.scene_portal_subtitle));
        titleLabels[1] = LabelTexture.createTitle(context,
                context.getString(R.string.scene_cubes_title),
                context.getString(R.string.scene_cubes_subtitle));
        titleLabels[2] = LabelTexture.createTitle(context,
                context.getString(R.string.scene_orbits_title),
                context.getString(R.string.scene_orbits_subtitle));
        hintNoHands = LabelTexture.createHint(context, context.getString(R.string.vr_hint_controls));
        hintHands = LabelTexture.createHint(context, context.getString(R.string.vr_hint_controls_hands));
    }

    /**
     * @param view projection*view for one eye (includes IPD eye offset)
     * @param headView projection*head-view without eye offset, used for billboards
     * @param handsActive whether pinch is currently available, selects the hint
     */
    public void draw(int sceneIndex, float[] view, float[] proj, float[] headView,
                     float timeSeconds, boolean showHints, boolean handsActive,
                     int eyeHeightPx) {
        if (!initialized) {
            return;
        }
        int scene = ((sceneIndex % SCENE_COUNT) + SCENE_COUNT) % SCENE_COUNT;
        float[] viewProj = new float[16];
        Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0);

        switch (scene) {
            case 0:
                drawPortal(viewProj, timeSeconds, eyeHeightPx);
                break;
            case 1:
                drawCubes(viewProj, timeSeconds, eyeHeightPx);
                break;
            case 2:
            default:
                drawOrbits(viewProj, timeSeconds, eyeHeightPx);
                break;
        }

        if (showHints) {
            drawLabel(titleLabels[scene], 0f, 0.92f, -3.02f, 1.55f, headView, viewProj);
            LabelTexture hint = handsActive ? hintHands : hintNoHands;
            drawLabel(hint, 0f, -0.82f, -2.40f, 1.55f, headView, viewProj);
        }

        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
    }

    private void drawPortal(float[] viewProj, float time, int heightPx) {
        final float cx = 0f;
        final float cy = 0.02f;
        final float cz = -2.78f;
        float[] m = new float[16];

        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, cx, cy - 0.56f, cz);
        Matrix.rotateM(m, 0, 90f, 1f, 0f, 0f);
        Matrix.scaleM(m, 0, 0.63f, 0.63f, 0.63f);
        drawAdditiveMesh(torusThin, m, C_VIOLET, 0.60f, viewProj);

        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, cx, cy, cz);
        Matrix.rotateM(m, 0, time * 12f, 0f, 0f, 1f);
        Matrix.rotateM(m, 0, (float) Math.sin(time * 0.6) * 6f, 1f, 0f, 0f);
        Matrix.scaleM(m, 0, 0.56f, 0.56f, 0.56f);
        drawSolid(torusThick, m, C_CYAN, 0.55f, viewProj);

        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, cx, cy, cz);
        Matrix.rotateM(m, 0, -time * 18f, 0f, 0f, 1f);
        Matrix.rotateM(m, 0, 58f, 1f, 0f, 0f);
        Matrix.scaleM(m, 0, 0.42f, 0.42f, 0.42f);
        drawAdditiveMesh(torusThin, m, C_PINK, 0.80f, viewProj);

        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, cx, cy, cz);
        Matrix.rotateM(m, 0, time * 24f, 0f, 0f, 1f);
        Matrix.rotateM(m, 0, 40f, 0f, 1f, 0f);
        Matrix.rotateM(m, 0, 65f, 1f, 0f, 0f);
        Matrix.scaleM(m, 0, 0.36f, 0.36f, 0.36f);
        drawAdditiveMesh(torusThin, m, C_VIOLET, 0.80f, viewProj);

        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, cx, cy, cz);
        Matrix.rotateM(m, 0, time * 50f, 0f, 1f, 0f);
        Matrix.rotateM(m, 0, time * 28f, 1f, 0f, 0f);
        Matrix.scaleM(m, 0, 0.17f, 0.17f, 0.17f);
        drawSolid(octahedronMesh, m, C_WHITE, 0.85f, viewProj);

        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, cx, cy, cz);
        Matrix.rotateM(m, 0, time * 5f, 0f, 0f, 1f);
        drawPoints(portalParticles, m, C_CYAN, 0.90f,
                Math.max(3f, heightPx * 0.0045f), viewProj);
    }

    private void drawCubes(float[] viewProj, float time, int heightPx) {
        float[] m = new float[16];

        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, 0f, -0.55f, -2.85f);
        Matrix.rotateM(m, 0, 90f, 1f, 0f, 0f);
        Matrix.scaleM(m, 0, 0.75f, 0.75f, 0.75f);
        drawAdditiveMesh(torusThin, m, C_VIOLET, 0.45f, viewProj);

        for (int i = 0; i < CUBE_POSITIONS.length; i++) {
            float bx = CUBE_POSITIONS[i][0];
            float by = CUBE_POSITIONS[i][1]
                    + (float) Math.sin(time * 0.8 + i * 1.3) * 0.025f;
            float bz = CUBE_POSITIONS[i][2];
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, bx, by, bz);
            Matrix.rotateM(m, 0, time * CUBE_SPEEDS[i] + i * 30f, 0f, 1f, 0f);
            Matrix.rotateM(m, 0, time * CUBE_SPEEDS[i] * 0.6f + i * 17f, 1f, 0f, 0f);
            Matrix.scaleM(m, 0, CUBE_SIZES[i], CUBE_SIZES[i], CUBE_SIZES[i]);
            drawSolid(cubeMesh, m, CUBE_COLORS[i], 0.20f, viewProj);
        }

        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, 0f, 0.05f, -2.95f);
        Matrix.rotateM(m, 0, -time * 4f, 0f, 0f, 1f);
        drawPoints(portalParticles, m, C_VIOLET, 0.35f,
                Math.max(3f, heightPx * 0.004f), viewProj);
    }

    private void drawOrbits(float[] viewProj, float time, int heightPx) {
        final float cx = 0f;
        final float cy = 0.02f;
        final float cz = -2.88f;
        float[] m = new float[16];

        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, cx, cy, cz);
        Matrix.rotateM(m, 0, time * 2.5f, 0f, 1f, 0f);
        drawPoints(starParticles, m, C_WHITE, 0.55f,
                Math.max(2.5f, heightPx * 0.004f), viewProj);

        for (int i = 0; i < ORBIT_RADII.length; i++) {
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, cx, cy, cz);
            Matrix.rotateM(m, 0, ORBIT_YAWS[i], 0f, 1f, 0f);
            Matrix.rotateM(m, 0, ORBIT_TILTS[i], 1f, 0f, 0f);
            Matrix.scaleM(m, 0, ORBIT_RADII[i], ORBIT_RADII[i], ORBIT_RADII[i]);
            drawLineLoop(orbitLine, m, ORBIT_COLORS[i], 0.55f, viewProj);

            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, cx, cy, cz);
            Matrix.rotateM(m, 0, ORBIT_YAWS[i], 0f, 1f, 0f);
            Matrix.rotateM(m, 0, ORBIT_TILTS[i], 1f, 0f, 0f);
            Matrix.rotateM(m, 0, time * ORBIT_SPEEDS[i] + i * 90f, 0f, 0f, 1f);
            Matrix.translateM(m, 0, ORBIT_RADII[i], 0f, 0f);
            Matrix.scaleM(m, 0, ORBIT_SIZES[i], ORBIT_SIZES[i], ORBIT_SIZES[i]);
            drawSolid(sphereMesh, m, ORBIT_COLORS[i], 0.45f, viewProj);
        }

        Matrix.setIdentityM(m, 0);
        Matrix.translateM(m, 0, cx, cy, cz);
        Matrix.rotateM(m, 0, time * 10f, 0f, 1f, 0f);
        Matrix.scaleM(m, 0, 0.27f, 0.27f, 0.27f);
        drawSolid(sphereMesh, m, C_ORANGE, 0.80f, viewProj);
    }

    private void drawSolid(Mesh mesh, float[] model, float[] color, float rim, float[] viewProj) {
        GLES20.glUseProgram(meshProgram);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        bindMesh(mesh);

        float[] mvp = new float[16];
        Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0);
        GLES20.glUniformMatrix4fv(meshMvpLoc, 1, false, mvp, 0);
        GLES20.glUniformMatrix4fv(meshModelLoc, 1, false, model, 0);
        GLES20.glUniform3f(meshColorLoc, color[0], color[1], color[2]);
        GLES20.glUniform3f(meshEmissiveLoc, color[0] * 0.35f, color[1] * 0.35f, color[2] * 0.35f);
        GLES20.glUniform1f(meshAlphaLoc, 1f);
        GLES20.glUniform1f(meshRimLoc, rim);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount);
    }

    private void drawAdditiveMesh(Mesh mesh, float[] model, float[] color, float alpha,
                                  float[] viewProj) {
        GLES20.glUseProgram(meshProgram);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        bindMesh(mesh);

        float[] mvp = new float[16];
        Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0);
        GLES20.glUniformMatrix4fv(meshMvpLoc, 1, false, mvp, 0);
        GLES20.glUniformMatrix4fv(meshModelLoc, 1, false, model, 0);
        GLES20.glUniform3f(meshColorLoc, color[0], color[1], color[2]);
        GLES20.glUniform3f(meshEmissiveLoc, color[0] * 0.5f, color[1] * 0.5f, color[2] * 0.5f);
        GLES20.glUniform1f(meshAlphaLoc, alpha);
        GLES20.glUniform1f(meshRimLoc, 0.8f);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount);
    }

    private void drawPoints(Mesh mesh, float[] model, float[] color, float alpha,
                            float pointSize, float[] viewProj) {
        GLES20.glUseProgram(pointProgram);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        GLES20.glEnableVertexAttribArray(0);
        mesh.positions.position(0);
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 0, mesh.positions);

        float[] mvp = new float[16];
        Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0);
        GLES20.glUniformMatrix4fv(pointMvpLoc, 1, false, mvp, 0);
        GLES20.glUniform1f(pointSizeLoc, pointSize);
        GLES20.glUniform3f(pointColorLoc, color[0], color[1], color[2]);
        GLES20.glUniform1f(pointAlphaLoc, alpha);
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, mesh.vertexCount);
    }

    private void drawLineLoop(Mesh mesh, float[] model, float[] color, float alpha,
                              float[] viewProj) {
        GLES20.glUseProgram(lineProgram);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        GLES20.glEnableVertexAttribArray(0);
        mesh.positions.position(0);
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 0, mesh.positions);

        float[] mvp = new float[16];
        Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0);
        GLES20.glUniformMatrix4fv(lineMvpLoc, 1, false, mvp, 0);
        GLES20.glUniform3f(lineColorLoc, color[0], color[1], color[2]);
        GLES20.glUniform1f(lineAlphaLoc, alpha);
        GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, mesh.vertexCount);
    }

    private void drawLabel(LabelTexture label, float x, float y, float z, float width,
                           float[] headView, float[] viewProj) {
        float[] billboard = new float[16];
        billboard[0] = headView[0];
        billboard[1] = headView[4];
        billboard[2] = headView[8];
        billboard[4] = headView[1];
        billboard[5] = headView[5];
        billboard[6] = headView[9];
        billboard[8] = headView[2];
        billboard[9] = headView[6];
        billboard[10] = headView[10];
        billboard[15] = 1f;

        float[] model = new float[16];
        Matrix.setIdentityM(model, 0);
        Matrix.translateM(model, 0, x, y, z);
        float[] placed = new float[16];
        Matrix.multiplyMM(placed, 0, model, 0, billboard, 0);
        Matrix.scaleM(placed, 0, width, width / label.aspect, 1f);

        GLES20.glUseProgram(labelProgram);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        labelBuffer.position(0);
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 20, labelBuffer);
        labelBuffer.position(3);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 20, labelBuffer);

        float[] mvp = new float[16];
        Matrix.multiplyMM(mvp, 0, viewProj, 0, placed, 0);
        GLES20.glUniformMatrix4fv(labelMvpLoc, 1, false, mvp, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, label.textureId);
        GLES20.glUniform1i(labelTextureLoc, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void bindMesh(Mesh mesh) {
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        mesh.positions.position(0);
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 0, mesh.positions);
        mesh.normals.position(0);
        GLES20.glVertexAttribPointer(1, 3, GLES20.GL_FLOAT, false, 0, mesh.normals);
    }

    // ---------------------------------------------------------------------
    // Geometry
    // ---------------------------------------------------------------------

    private static final class MeshData {
        final List<Float> positions = new ArrayList<>();
        final List<Float> normals = new ArrayList<>();

        void vertex(float x, float y, float z, float nx, float ny, float nz) {
            positions.add(x);
            positions.add(y);
            positions.add(z);
            normals.add(nx);
            normals.add(ny);
            normals.add(nz);
        }

        void quad(float[] p0, float[] p1, float[] p2, float[] p3, float nx, float ny, float nz) {
            vertex(p0[0], p0[1], p0[2], nx, ny, nz);
            vertex(p1[0], p1[1], p1[2], nx, ny, nz);
            vertex(p2[0], p2[1], p2[2], nx, ny, nz);
            vertex(p0[0], p0[1], p0[2], nx, ny, nz);
            vertex(p2[0], p2[1], p2[2], nx, ny, nz);
            vertex(p3[0], p3[1], p3[2], nx, ny, nz);
        }

        Mesh triangles() {
            return Mesh.triangles(toArray(positions), toArray(normals));
        }
    }

    private static float[] toArray(List<Float> values) {
        float[] result = new float[values.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = values.get(i);
        }
        return result;
    }

    private static Mesh buildCube() {
        MeshData d = new MeshData();
        final float h = 0.5f;
        d.quad(new float[]{-h, -h, h}, new float[]{h, -h, h},
                new float[]{h, h, h}, new float[]{-h, h, h}, 0f, 0f, 1f);
        d.quad(new float[]{h, -h, -h}, new float[]{-h, -h, -h},
                new float[]{-h, h, -h}, new float[]{h, h, -h}, 0f, 0f, -1f);
        d.quad(new float[]{h, -h, h}, new float[]{h, -h, -h},
                new float[]{h, h, -h}, new float[]{h, h, h}, 1f, 0f, 0f);
        d.quad(new float[]{-h, -h, -h}, new float[]{-h, -h, h},
                new float[]{-h, h, h}, new float[]{-h, h, -h}, -1f, 0f, 0f);
        d.quad(new float[]{-h, h, h}, new float[]{h, h, h},
                new float[]{h, h, -h}, new float[]{-h, h, -h}, 0f, 1f, 0f);
        d.quad(new float[]{-h, -h, -h}, new float[]{h, -h, -h},
                new float[]{h, -h, h}, new float[]{-h, -h, h}, 0f, -1f, 0f);
        return d.triangles();
    }

    private static Mesh buildSphere(int slices, int stacks) {
        MeshData d = new MeshData();
        final float pi = (float) Math.PI;
        for (int stack = 0; stack < stacks; stack++) {
            float theta0 = -pi / 2f + pi * stack / stacks;
            float theta1 = -pi / 2f + pi * (stack + 1) / stacks;
            for (int slice = 0; slice < slices; slice++) {
                float phi0 = 2f * pi * slice / slices;
                float phi1 = 2f * pi * (slice + 1) / slices;
                addSphereTriangle(d, theta0, phi0, theta0, phi1, theta1, phi1);
                addSphereTriangle(d, theta0, phi0, theta1, phi1, theta1, phi0);
            }
        }
        return d.triangles();
    }

    private static void addSphereTriangle(MeshData d, float thetaA, float phiA,
                                          float thetaB, float phiB,
                                          float thetaC, float phiC) {
        addSphereVertex(d, thetaA, phiA);
        addSphereVertex(d, thetaB, phiB);
        addSphereVertex(d, thetaC, phiC);
    }

    private static void addSphereVertex(MeshData d, float theta, float phi) {
        float cosTheta = (float) Math.cos(theta);
        float x = cosTheta * (float) Math.cos(phi);
        float y = (float) Math.sin(theta);
        float z = cosTheta * (float) Math.sin(phi);
        d.vertex(x, y, z, x, y, z);
    }

    private static Mesh buildTorus(float tubeRadius, int majorSegments, int minorSegments) {
        MeshData d = new MeshData();
        final float twoPi = (float) (Math.PI * 2.0);
        for (int i = 0; i < majorSegments; i++) {
            float u0 = twoPi * i / majorSegments;
            float u1 = twoPi * (i + 1) / majorSegments;
            for (int j = 0; j < minorSegments; j++) {
                float v0 = twoPi * j / minorSegments;
                float v1 = twoPi * (j + 1) / minorSegments;
                addTorusVertex(d, u0, v0, tubeRadius);
                addTorusVertex(d, u1, v0, tubeRadius);
                addTorusVertex(d, u1, v1, tubeRadius);
                addTorusVertex(d, u0, v0, tubeRadius);
                addTorusVertex(d, u1, v1, tubeRadius);
                addTorusVertex(d, u0, v1, tubeRadius);
            }
        }
        return d.triangles();
    }

    private static void addTorusVertex(MeshData d, float u, float v, float tubeRadius) {
        float cosV = (float) Math.cos(v);
        float sinV = (float) Math.sin(v);
        float ring = 1f + tubeRadius * cosV;
        float x = ring * (float) Math.cos(u);
        float y = ring * (float) Math.sin(u);
        float z = tubeRadius * sinV;
        float nx = cosV * (float) Math.cos(u);
        float ny = cosV * (float) Math.sin(u);
        d.vertex(x, y, z, nx, ny, sinV);
    }

    private static Mesh buildOctahedron() {
        MeshData d = new MeshData();
        float[] top = {0f, 1f, 0f};
        float[] bottom = {0f, -1f, 0f};
        float[][] equator = {
                {1f, 0f, 0f},
                {0f, 0f, -1f},
                {-1f, 0f, 0f},
                {0f, 0f, 1f}
        };
        for (int i = 0; i < 4; i++) {
            addFlatTriangle(d, top, equator[i], equator[(i + 1) % 4]);
            addFlatTriangle(d, bottom, equator[(i + 1) % 4], equator[i]);
        }
        return d.triangles();
    }

    private static void addFlatTriangle(MeshData d, float[] a, float[] b, float[] c) {
        float ux = b[0] - a[0];
        float uy = b[1] - a[1];
        float uz = b[2] - a[2];
        float vx = c[0] - a[0];
        float vy = c[1] - a[1];
        float vz = c[2] - a[2];
        float nx = uy * vz - uz * vy;
        float ny = uz * vx - ux * vz;
        float nz = ux * vy - uy * vx;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < 1e-6f) {
            length = 1f;
        }
        nx /= length;
        ny /= length;
        nz /= length;
        float cxm = (a[0] + b[0] + c[0]) / 3f;
        float cym = (a[1] + b[1] + c[1]) / 3f;
        float czm = (a[2] + b[2] + c[2]) / 3f;
        if (nx * cxm + ny * cym + nz * czm < 0f) {
            nx = -nx;
            ny = -ny;
            nz = -nz;
        }
        d.vertex(a[0], a[1], a[2], nx, ny, nz);
        d.vertex(b[0], b[1], b[2], nx, ny, nz);
        d.vertex(c[0], c[1], c[2], nx, ny, nz);
    }

    private static Mesh buildPortalParticles() {
        Random random = new Random(7L);
        float[] positions = new float[160 * 3];
        for (int i = 0; i < 160; i++) {
            float angle = random.nextFloat() * (float) (Math.PI * 2.0);
            float radius = 0.35f + random.nextFloat() * 0.65f;
            float z = (random.nextFloat() * 2f - 1f) * 0.35f;
            positions[i * 3] = radius * (float) Math.cos(angle);
            positions[i * 3 + 1] = radius * (float) Math.sin(angle);
            positions[i * 3 + 2] = z;
        }
        return Mesh.points(positions);
    }

    private static Mesh buildStarParticles() {
        Random random = new Random(21L);
        float[] positions = new float[220 * 3];
        for (int i = 0; i < 220; i++) {
            float z = random.nextFloat() * 2f - 1f;
            float angle = random.nextFloat() * (float) (Math.PI * 2.0);
            float r = (float) Math.sqrt(Math.max(0f, 1f - z * z));
            float radius = 0.85f + random.nextFloat() * 0.95f;
            positions[i * 3] = radius * r * (float) Math.cos(angle);
            positions[i * 3 + 1] = radius * r * (float) Math.sin(angle);
            positions[i * 3 + 2] = radius * z;
        }
        return Mesh.points(positions);
    }

    private static Mesh buildOrbitLine(int segments) {
        float[] positions = new float[segments * 3];
        for (int i = 0; i < segments; i++) {
            float angle = (float) (Math.PI * 2.0 * i / segments);
            positions[i * 3] = (float) Math.cos(angle);
            positions[i * 3 + 1] = (float) Math.sin(angle);
            positions[i * 3 + 2] = 0f;
        }
        return Mesh.lineLoop(positions);
    }
}
