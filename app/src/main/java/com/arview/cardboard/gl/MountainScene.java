package com.arview.cardboard.gl;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.util.Log;

import com.arview.cardboard.ui.EnvironmentPanel;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Static rock scene exported from mountain.blend.
 *
 * The mountain and every wooden handle are separate meshes. All vertices are
 * already in the game's Y-up base frame; the climbing camera moves upward while
 * the scene itself stays fixed.
 */
final class MountainScene {
    private static final String TAG = "ARViewMountain";
    private static final String ASSET_DIR = "mountain/";
    private static final int MAGIC = 0x4E43534D; // "MSCN" in little endian
    private static final int VERSION = 1;
    private static final int MATERIAL_COUNT = 3;
    private static final int VERTEX_FLOATS = 8;

    private static final String MODEL_VS =
            "uniform mat4 uMvp;\n"
                    + "attribute vec3 aPosition;\n"
                    + "attribute vec3 aNormal;\n"
                    + "attribute vec2 aUv;\n"
                    + "varying mediump vec3 vNormal;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_Position = uMvp * vec4(aPosition, 1.0);\n"
                    + "  vNormal = aNormal;\n"
                    + "  vUv = aUv;\n"
                    + "}\n";

    private static final String MODEL_FS =
            "precision mediump float;\n"
                    + "uniform sampler2D uDiffuse;\n"
                    + "uniform vec3 uTint;\n"
                    + "uniform vec3 uHighlight;\n"
                    + "uniform vec3 uSunDir;\n"
                    + "varying mediump vec3 vNormal;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  vec3 albedo = texture2D(uDiffuse, vUv).rgb;\n"
                    + "  vec3 n = normalize(vNormal);\n"
                    + "  float ndl = max(dot(n, normalize(uSunDir)), 0.0);\n"
                    + "  float hemi = 0.5 + 0.5 * n.y;\n"
                    + "  vec3 light = vec3(0.56) + vec3(0.34) * hemi\n"
                    + "             + vec3(0.42) * ndl;\n"
                    + "  vec3 color = albedo * light * uTint + uHighlight;\n"
                    + "  gl_FragColor = vec4(color, 1.0);\n"
                    + "}\n";

    private static final String SKY_VS =
            "attribute vec2 aPosition;\n"
                    + "attribute vec2 aUv;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPosition, 0.0, 1.0);\n"
                    + "  vUv = aUv;\n"
                    + "}\n";

    private static final String SKY_FS =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
                    + "precision highp float;\n"
                    + "#else\n"
                    + "precision mediump float;\n"
                    + "#endif\n"
                    + "uniform sampler2D uSky;\n"
                    + "uniform mat4 uInvProj;\n"
                    + "uniform mat4 uInvView;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  vec2 ndc = vUv * 2.0 - 1.0;\n"
                    + "  vec4 p = uInvProj * vec4(ndc, -1.0, 1.0);\n"
                    + "  vec3 dirView = normalize(p.xyz / p.w);\n"
                    + "  vec3 dir = normalize((uInvView * vec4(dirView, 0.0)).xyz);\n"
                    + "  vec3 b = vec3(-dir.x, dir.z, dir.y);\n"
                    + "  float u = -atan(b.y, b.x) * 0.15915494309 + 0.5;\n"
                    + "  float v = acos(clamp(b.z, -1.0, 1.0)) * 0.31830988618;\n"
                    + "  vec3 color = texture2D(uSky, vec2(u, v)).rgb;\n"
                    + "  gl_FragColor = vec4(color, 1.0);\n"
                    + "}\n";

    private static final class SubMesh {
        final int material;
        final FloatBuffer vertices;
        final int vertexCount;

        SubMesh(int material, FloatBuffer vertices, int vertexCount) {
            this.material = material;
            this.vertices = vertices;
            this.vertexCount = vertexCount;
        }
    }

    static final class Handle {
        final String name;
        final SubMesh[] subMeshes;
        final float x;
        final float y;
        final float z;
        final float radius;

        Handle(String name, SubMesh[] subMeshes,
               float x, float y, float z, float radius) {
            this.name = name;
            this.subMeshes = subMeshes;
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
        }
    }

    private final Context context;
    private boolean initialized = false;
    private int modelProgram;
    private int modelMvpLoc;
    private int modelDiffuseLoc;
    private int modelTintLoc;
    private int modelHighlightLoc;
    private int modelSunLoc;
    private int skyProgram;
    private int skyTextureLoc;
    private int skyInvProjLoc;
    private int skyInvViewLoc;
    private final int[] textures = new int[MATERIAL_COUNT];
    private int skyTexture = 0;
    private int environmentMapIndex = 0;
    private SubMesh[] mountain = new SubMesh[0];
    private Handle[] handles = new Handle[0];
    private float[] modelMatrix = new float[16];
    private final FloatBuffer fullscreenQuad;

    MountainScene(Context context) {
        this.context = context.getApplicationContext();
        ByteBuffer quad = ByteBuffer.allocateDirect(4 * 4 * 4)
                .order(ByteOrder.nativeOrder());
        fullscreenQuad = quad.asFloatBuffer();
        fullscreenQuad.put(new float[]{
                -1f, -1f, 0f, 0f,
                1f, -1f, 1f, 0f,
                -1f, 1f, 0f, 1f,
                1f, 1f, 1f, 1f
        });
        fullscreenQuad.position(0);
    }

    boolean init() {
        if (initialized) {
            return true;
        }
        try {
            modelProgram = GlUtil.createProgram(MODEL_VS, MODEL_FS,
                    new String[]{"aPosition", "aNormal", "aUv"}, new int[]{0, 1, 2});
            modelMvpLoc = GlUtil.uniform(modelProgram, "uMvp");
            modelDiffuseLoc = GlUtil.uniform(modelProgram, "uDiffuse");
            modelTintLoc = GlUtil.uniform(modelProgram, "uTint");
            modelHighlightLoc = GlUtil.uniform(modelProgram, "uHighlight");
            modelSunLoc = GlUtil.uniform(modelProgram, "uSunDir");
            skyProgram = GlUtil.createProgram(SKY_VS, SKY_FS,
                    new String[]{"aPosition", "aUv"}, new int[]{0, 1});
            skyTextureLoc = GlUtil.uniform(skyProgram, "uSky");
            skyInvProjLoc = GlUtil.uniform(skyProgram, "uInvProj");
            skyInvViewLoc = GlUtil.uniform(skyProgram, "uInvView");
            textures[0] = loadTexture("mountain_diffuse.jpg", true);
            textures[1] = loadTexture("handle_teak.jpg", true);
            textures[2] = loadTexture("handle_oak.jpg", true);
            skyTexture = loadEnvironmentMap(0);
            parseScene();
            initialized = mountain.length > 0;
        } catch (Throwable t) {
            Log.e(TAG, "Could not load mountain scene", t);
            initialized = false;
        }
        return initialized;
    }

    boolean isReady() {
        return initialized;
    }

    boolean hasEnvironmentMap() {
        return initialized && skyTexture != 0;
    }

    boolean setEnvironmentMap(int index) {
        if (!initialized) {
            return false;
        }
        if (index < 0 || index >= EnvironmentPanel.MAP_COUNT) {
            index = 0;
        }
        if (index == environmentMapIndex && skyTexture != 0) {
            return true;
        }
        int newTexture = loadEnvironmentMap(index);
        if (newTexture == 0) {
            return false;
        }
        if (skyTexture != 0) {
            GLES20.glDeleteTextures(1, new int[]{skyTexture}, 0);
        }
        skyTexture = newTexture;
        environmentMapIndex = index;
        return true;
    }

    int getHandleCount() {
        return handles.length;
    }

    Handle getHandle(int index) {
        return handles[index];
    }

    float getMaxHandleY() {
        float max = 0f;
        for (Handle handle : handles) {
            max = Math.max(max, handle.y);
        }
        return max;
    }

    void drawSky(float[] view, float[] proj) {
        if (!initialized) {
            return;
        }
        float[] invProj = new float[16];
        float[] invView = new float[16];
        if (!android.opengl.Matrix.invertM(invProj, 0, proj, 0)
                || !android.opengl.Matrix.invertM(invView, 0, view, 0)) {
            return;
        }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glUseProgram(skyProgram);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        fullscreenQuad.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16,
                fullscreenQuad);
        fullscreenQuad.position(2);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16,
                fullscreenQuad);
        fullscreenQuad.position(0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, skyTexture);
        GLES20.glUniform1i(skyTextureLoc, 0);
        GLES20.glUniformMatrix4fv(skyInvProjLoc, 1, false, invProj, 0);
        GLES20.glUniformMatrix4fv(skyInvViewLoc, 1, false, invView, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    void drawMountain(float[] view, float[] proj) {
        if (!initialized) {
            return;
        }
        beginModels(view, proj);
        drawSubMeshes(mountain, new float[]{1.2f, 1.2f, 1.2f}, new float[3]);
    }

    void drawHandle(int index, float[] view, float[] proj, float[] highlight) {
        if (!initialized || index < 0 || index >= handles.length) {
            return;
        }
        beginModels(view, proj);
        Handle handle = handles[index];
        drawSubMeshes(handle.subMeshes, new float[]{1.2f, 1.2f, 1.2f}, highlight);
    }

    private void beginModels(float[] view, float[] proj) {
        float[] viewProj = new float[16];
        android.opengl.Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glUseProgram(modelProgram);
        GLES20.glUniformMatrix4fv(modelMvpLoc, 1, false, viewProj, 0);
        GLES20.glUniform3f(modelSunLoc, 0.35f, 0.80f, 0.55f);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glUniform1i(modelDiffuseLoc, 0);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(true);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        GLES20.glEnableVertexAttribArray(2);
    }

    private void drawSubMeshes(SubMesh[] subMeshes, float[] tint, float[] highlight) {
        GLES20.glUniform3f(modelTintLoc, tint[0], tint[1], tint[2]);
        GLES20.glUniform3f(modelHighlightLoc,
                highlight[0], highlight[1], highlight[2]);
        for (SubMesh sub : subMeshes) {
            FloatBuffer buffer = sub.vertices;
            buffer.position(0);
            GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false,
                    VERTEX_FLOATS * 4, buffer);
            buffer.position(3);
            GLES20.glVertexAttribPointer(1, 3, GLES20.GL_FLOAT, false,
                    VERTEX_FLOATS * 4, buffer);
            buffer.position(6);
            GLES20.glVertexAttribPointer(2, 2, GLES20.GL_FLOAT, false,
                    VERTEX_FLOATS * 4, buffer);
            buffer.position(0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[sub.material]);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, sub.vertexCount);
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private float[] lastViewProj = new float[16];

    private int loadEnvironmentMap(int index) {
        return loadTextureAt("environment/map_" + index + ".jpg", false);
    }

    private int loadTexture(String assetName, boolean repeat) {
        return loadTextureAt(ASSET_DIR + assetName, repeat);
    }

    private int loadTextureAt(String assetPath, boolean repeat) {
        Bitmap bitmap = null;
        try (InputStream input = context.getAssets().open(assetPath)) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            bitmap = BitmapFactory.decodeStream(input, null, options);
            if (bitmap == null) {
                throw new IllegalStateException("Bitmap decode failed: " + assetPath);
            }
            int[] names = new int[1];
            GLES20.glGenTextures(1, names, 0);
            int texture = names[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            int wrap = repeat ? GLES20.GL_REPEAT : GLES20.GL_CLAMP_TO_EDGE;
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            return texture;
        } catch (Throwable t) {
            Log.e(TAG, "Texture load failed: " + assetPath, t);
            return 0;
        } finally {
            if (bitmap != null) {
                bitmap.recycle();
            }
        }
    }

    private void parseScene() throws Exception {
        byte[] bytes;
        try (InputStream input = context.getAssets().open(ASSET_DIR + "scene.bin");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16 * 1024];
            int count;
            while ((count = input.read(buffer)) > 0) {
                output.write(buffer, 0, count);
            }
            bytes = output.toByteArray();
        }
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (data.getInt() != MAGIC || data.getInt() != VERSION) {
            throw new IllegalStateException("Unsupported scene file");
        }
        int materialCount = data.getInt();
        if (materialCount != MATERIAL_COUNT) {
            throw new IllegalStateException("Unexpected material count");
        }
        for (int i = 0; i < materialCount; i++) {
            readString(data);
            readString(data);
        }
        int meshCount = data.getInt();
        MountainScene.SubMesh[] loadedMountain = null;
        java.util.List<Handle> loadedHandles = new java.util.ArrayList<>();
        for (int m = 0; m < meshCount; m++) {
            String name = readString(data);
            int kind = data.getInt();
            int subMeshCount = data.getInt();
            SubMesh[] subMeshes = new SubMesh[subMeshCount];
            for (int s = 0; s < subMeshCount; s++) {
                int material = data.getInt();
                int vertexCount = data.getInt();
                FloatBuffer vertexBuffer = ByteBuffer
                        .allocateDirect(vertexCount * VERTEX_FLOATS * 4)
                        .order(ByteOrder.nativeOrder())
                        .asFloatBuffer();
                for (int i = 0; i < vertexCount * VERTEX_FLOATS; i++) {
                    vertexBuffer.put(data.getFloat());
                }
                vertexBuffer.position(0);
                subMeshes[s] = new SubMesh(material, vertexBuffer, vertexCount);
            }
            if (kind == 0) {
                loadedMountain = subMeshes;
            } else {
                float x = data.getFloat();
                float y = data.getFloat();
                float z = data.getFloat();
                float radius = data.getFloat();
                loadedHandles.add(new Handle(name, subMeshes, x, y, z, radius));
            }
        }
        if (loadedMountain == null) {
            throw new IllegalStateException("Mountain mesh missing");
        }
        mountain = loadedMountain;
        handles = loadedHandles.toArray(new Handle[0]);
    }

    private static String readString(ByteBuffer data) {
        int length = data.getInt();
        if (length < 0 || length > 4096) {
            throw new IllegalStateException("Bad scene string length");
        }
        byte[] bytes = new byte[length];
        data.get(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }
}
