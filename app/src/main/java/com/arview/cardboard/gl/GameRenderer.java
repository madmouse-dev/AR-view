package com.arview.cardboard.gl;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.Matrix;
import android.util.Log;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * 3D game renderer used by two separate builds:
 *  - sandbox: cubes on a table, grabbed directly with the hand;
 *  - shooter: SUPERHOT-style time-dilated target range, with a pistol held in
 *    the hand.
 * The world is rendered into the same eye framebuffers as the camera/browser,
 * with normal depth testing.
 */
final class GameRenderer {
    private static final String TAG = "ARViewGame";

    private static final int CUBE_COUNT = 6;
    private static final int TARGET_COUNT = 4;

    private static final float FLOOR_Y = -0.36f;
    private static final float TABLE_Z = -1.55f;
    private static final float TABLE_WIDTH = 1.60f;
    private static final float TABLE_DEPTH = 0.85f;
    private static final float BOUND_X = 0.72f;
    private static final float BOUND_Z_MIN = -1.92f;
    private static final float BOUND_Z_MAX = -1.18f;
    private static final float TARGET_HIT_RADIUS = 0.17f;
    private static final float TARGET_RADIUS = 0.13f;
    private static final float GRAVITY = 3.8f;
    private static final float RAY_MIN_T = 0.15f;
    private static final float TIME_STOP_ENTER = 0.06f;
    private static final float TIME_STOP_EXIT = 0.20f;
    private static final float GUN_SCALE = 0.45f;
    private static final float GUN_DEPTH = 0.82f;
    private static final float HOLD_DEPTH = 1.22f;
    private static final float HAND_AIM_AHEAD = 0.20f;
    private static final float GRAB_TOLERANCE = 1.35f;
    private static final float GUN_MUZZLE_X = 0.0f;
    private static final float GUN_MUZZLE_Y = 0.04f;
    private static final float GUN_MUZZLE_Z = -0.31f;

    private static final float CLIMB_REACH_Y = 0.55f;
    private static final float CLIMB_REACH_MIN = -0.75f;
    private static final float CLIMB_REACH_MAX = 1.25f;
    private static final float CLIMB_GRAB_TOLERANCE = 0.065f;
    private static final float CLIMB_FALL_GRAVITY = 14f;
    private static final float CLIMB_FALL_MAX_SPEED = 9f;

    private static final float[] C_WHITE = {0.92f, 0.96f, 1.00f};
    private static final float[] C_CYAN = {0.32f, 0.88f, 0.95f};
    private static final float[] C_VIOLET = {0.55f, 0.49f, 1.00f};
    private static final float[] C_ORANGE = {1.00f, 0.70f, 0.36f};
    private static final float[] C_GREEN = {0.43f, 1.00f, 0.69f};
    private static final float[] C_PINK = {1.00f, 0.36f, 0.78f};
    private static final float[] C_TARGET = {1.00f, 0.12f, 0.20f};
    private static final float[] C_TARGET_HOVER = {1.00f, 0.58f, 0.60f};
    private static final float[] C_PLATFORM = {0.075f, 0.095f, 0.15f};
    private static final float[] C_GUN_SLIDE = {0.72f, 0.76f, 0.84f};
    private static final float[] C_GUN_DARK = {0.10f, 0.12f, 0.18f};
    private static final float[] C_GUN_ACCENT = {1.00f, 0.58f, 0.26f};
    private static final float[] C_MUZZLE = {1.00f, 0.64f, 0.22f};
    private static final float[] C_ROCK_DARK = {0.12f, 0.15f, 0.20f};
    private static final float[] C_ROCK = {0.20f, 0.23f, 0.29f};
    private static final float[] C_ROCK_LIGHT = {0.30f, 0.34f, 0.40f};
    private static final float[] C_SNOW = {0.86f, 0.92f, 1.00f};
    private static final float[] C_POLE = {0.66f, 0.70f, 0.80f};
    private static final float[] C_FLAG = {0.98f, 0.30f, 0.26f};
    private static final float[] C_CLIMB_REACHABLE = {0.03f, 0.10f, 0.16f};
    private static final float[] C_CLIMB_HELD = {0.42f, 0.25f, 0.04f};

    private static final float[][] CUBE_COLORS = {
            C_WHITE, C_CYAN, C_VIOLET, C_WHITE, C_GREEN, C_PINK
    };
    private static final float[] CUBE_SIZES = {
            0.20f, 0.16f, 0.22f, 0.18f, 0.15f, 0.24f
    };
    private static final float[] CUBE_START_X = {
            -0.45f, -0.15f, 0.18f, 0.44f, -0.30f, 0.28f
    };
    private static final float[] CUBE_START_Z = {
            -1.35f, -1.55f, -1.43f, -1.65f, -1.78f, -1.72f
    };

    /** {baseX, baseY, baseZ, ampX, ampY, speed, phase} */
    private static final float[][] TARGET_CONFIG = {
            {-0.55f, 0.30f, -3.25f, 0.26f, 0.07f, 1.35f, 0.4f},
            {0.05f, 0.48f, -3.35f, 0.30f, 0.05f, 1.75f, 1.8f},
            {0.55f, 0.25f, -3.18f, 0.22f, 0.08f, 1.55f, 3.2f},
            {-0.20f, 0.56f, -3.42f, 0.27f, 0.05f, 1.25f, 4.5f}
    };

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

    private static final class Target {
        float baseX;
        float baseY;
        float baseZ;
        float ampX;
        float ampY;
        float speed;
        float phase;
        float x;
        float y;
        float z;
        boolean active = true;
        float respawnAt;
    }

    private static final class Ray {
        final float[] origin = new float[3];
        final float[] dir = new float[3];
    }

    private static final class Pick {
        final int type;
        final int index;
        final float t;

        Pick(int type, int index, float t) {
            this.type = type;
            this.index = index;
            this.t = t;
        }
    }

    private static final int PICK_CUBE = 1;
    private static final int PICK_TARGET = 2;

    private boolean sandboxMode;
    private boolean climbMode;
    private boolean initialized = false;
    private final Context context;
    private MountainScene climbScene;
    private boolean climbSceneReady = false;
    private int meshProgram;
    private int lineProgram;
    private int meshMvpLoc;
    private int meshModelLoc;
    private int meshColorLoc;
    private int meshEmissiveLoc;
    private int meshAlphaLoc;
    private int meshRimLoc;
    private int lineMvpLoc;
    private int lineColorLoc;
    private int lineAlphaLoc;
    private Mesh cubeMesh;
    private Mesh sphereMesh;
    private FloatBuffer lineBuffer;

    private final float[][] cubeCenter = new float[CUBE_COUNT][3];
    private final float[][] cubeVelocity = new float[CUBE_COUNT][3];
    private final Target[] targets = new Target[TARGET_COUNT];

    private int heldCube = -1;
    private boolean justGrabbed = false;
    private int hoverCube = -1;
    private int hoverTarget = -1;
    private final float[] dragPrev = new float[3];
    private final float[] dragVelocity = new float[3];

    private boolean haveHand = false;
    private final float[] palmNdc = new float[2];
    private final float[] pinchNdc = new float[2];
    private final float[] grabNdc = new float[2];
    private final float[] aimNdc = new float[2];

    private int hits = 0;
    private float gameTime = 0f;
    private float timeScale = 0f;
    private boolean timeStopped = true;
    private final float[] prevWrist = new float[2];
    private final float[] prevIndex = new float[2];
    private boolean havePrevHand = false;
    private final float[] prevForward = new float[3];
    private boolean havePrevHead = false;

    private long lastShotNs = 0L;
    private long shotUntilNs = 0L;
    private final float[] shotEnd = new float[3];

    private boolean climbFinished = false;
    private float climbHeight = 0f;
    private float climbMaxHeight = 0f;
    private boolean climbFalling = false;
    private float climbFallSpeed = 0f;
    private final int[] climbGripHandle = {-1, -1};
    private final float[] climbGripPrevY = new float[2];
    private final boolean[] climbHandPresent = {false, false};
    private final float[][] climbGrabNdc = new float[2][2];
    private final boolean[] climbHandFist = {false, false};

    GameRenderer(Context context, boolean sandboxMode) {
        this.context = context.getApplicationContext();
        this.sandboxMode = sandboxMode;
        reset();
    }

    boolean isInitialized() {
        return initialized;
    }

    boolean isEnvironmentReady() {
        return climbSceneReady && climbScene != null && climbScene.hasEnvironmentMap();
    }

    void setEnvironmentMap(int index) {
        if (climbSceneReady && climbScene != null) {
            climbScene.setEnvironmentMap(index);
        }
    }

    void drawEnvironmentSky(float[] view, float[] proj) {
        if (climbSceneReady && climbScene != null) {
            climbScene.drawSky(view, proj);
        }
    }

    boolean isSandboxMode() {
        return sandboxMode;
    }

    boolean isClimbMode() {
        return climbMode;
    }

    void setGameMode(boolean sandbox, boolean climb) {
        sandboxMode = sandbox;
        climbMode = climb;
        reset();
    }

    void setSandboxMode(boolean sandboxMode) {
        this.sandboxMode = sandboxMode;
        this.climbMode = false;
        reset();
    }

    void init() {
        initialized = false;
        meshProgram = GlUtil.createProgram(MESH_VS, MESH_FS,
                new String[]{"aPosition", "aNormal"}, new int[]{0, 1});
        meshMvpLoc = GlUtil.uniform(meshProgram, "uMvp");
        meshModelLoc = GlUtil.uniform(meshProgram, "uModel");
        meshColorLoc = GlUtil.uniform(meshProgram, "uColor");
        meshEmissiveLoc = GlUtil.uniform(meshProgram, "uEmissive");
        meshAlphaLoc = GlUtil.uniform(meshProgram, "uAlpha");
        meshRimLoc = GlUtil.uniform(meshProgram, "uRim");

        lineProgram = GlUtil.createProgram(LINE_VS, LINE_FS,
                new String[]{"aPosition"}, new int[]{0});
        lineMvpLoc = GlUtil.uniform(lineProgram, "uMvp");
        lineColorLoc = GlUtil.uniform(lineProgram, "uColor");
        lineAlphaLoc = GlUtil.uniform(lineProgram, "uAlpha");

        cubeMesh = buildCube();
        sphereMesh = buildSphere(24, 16);
        lineBuffer = ByteBuffer.allocateDirect(2 * 3 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        try {
            climbScene = new MountainScene(context);
            climbSceneReady = climbScene.init();
            if (climbSceneReady) {
                climbMaxHeight = Math.max(0f,
                        climbScene.getMaxHandleY() - CLIMB_REACH_Y);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not initialize mountain scene", t);
            climbSceneReady = false;
        }
        initialized = true;
    }

    void reset() {
        heldCube = -1;
        justGrabbed = false;
        hoverCube = -1;
        hoverTarget = -1;
        haveHand = false;
        clearCubeVelocities();
        for (int i = 0; i < CUBE_COUNT; i++) {
            cubeCenter[i][0] = CUBE_START_X[i];
            cubeCenter[i][1] = FLOOR_Y + CUBE_SIZES[i] * 0.5f;
            cubeCenter[i][2] = CUBE_START_Z[i];
            cubeVelocity[i][0] = 0f;
            cubeVelocity[i][1] = 0f;
            cubeVelocity[i][2] = 0f;
        }
        for (int i = 0; i < TARGET_COUNT; i++) {
            Target target = new Target();
            target.baseX = TARGET_CONFIG[i][0];
            target.baseY = TARGET_CONFIG[i][1];
            target.baseZ = TARGET_CONFIG[i][2];
            target.ampX = TARGET_CONFIG[i][3];
            target.ampY = TARGET_CONFIG[i][4];
            target.speed = TARGET_CONFIG[i][5];
            target.phase = TARGET_CONFIG[i][6];
            targets[i] = target;
        }
        hits = 0;
        gameTime = 0f;
        timeScale = sandboxMode ? 1f : 0f;
        timeStopped = !sandboxMode;
        havePrevHand = false;
        havePrevHead = false;
        lastShotNs = 0L;
        shotUntilNs = 0L;
        climbFinished = false;
        climbHeight = 0f;
        climbFalling = false;
        climbFallSpeed = 0f;
        for (int i = 0; i < 2; i++) {
            climbGripHandle[i] = -1;
            climbGripPrevY[i] = 0f;
            climbHandPresent[i] = false;
            climbHandFist[i] = false;
        }
        updateTargetPositions();
    }

    void pause() {
        dropHeld(false);
        hoverCube = -1;
        hoverTarget = -1;
        haveHand = false;
        havePrevHand = false;
        havePrevHead = false;
        timeScale = sandboxMode ? 1f : 0f;
        timeStopped = !sandboxMode;
    }

    void cancelInteraction() {
        pause();
        shotUntilNs = 0L;
        lastShotNs = 0L;
    }

    int getHits() {
        return hits;
    }

    boolean isClimbFinished() {
        return climbFinished;
    }

    boolean isClimbFalling() {
        return climbFalling;
    }

    int getClimbHeightMeters() {
        return Math.max(0, Math.round(climbHeight));
    }

    int getClimbHeldCount() {
        int count = 0;
        for (int i = 0; i < 2; i++) {
            if (climbGripHandle[i] >= 0) {
                count++;
            }
        }
        return count;
    }

    boolean isTimeStopped() {
        return timeStopped;
    }

    boolean isHoldingCube() {
        return heldCube >= 0;
    }

    boolean onPinchDown(float[] headView, float[] proj,
                        float[][] handPoints, int handCount) {
        if (!initialized) {
            return false;
        }
        updateHandAnchors(handPoints, handCount);
        if (climbMode) {
            return false;
        }
        if (sandboxMode) {
            if (!haveHand || heldCube >= 0) {
                return false;
            }
            int pick = pickCubeNearPinch(headView, proj);
            if (pick < 0) {
                return false;
            }
            heldCube = pick;
            justGrabbed = true;
            System.arraycopy(cubeCenter[pick], 0, dragPrev, 0, 3);
            dragVelocity[0] = 0f;
            dragVelocity[1] = 0f;
            dragVelocity[2] = 0f;
            hoverCube = pick;
            hoverTarget = -1;
            return true;
        }
        if (!haveHand) {
            return false;
        }
        Ray ray = makeRay(aimNdc, headView, proj);
        if (ray != null) {
            fire(ray);
        }
        return false;
    }

    void onPinchUp() {
        if (climbMode) {
            return;
        }
        if (sandboxMode) {
            dropHeld(true);
        }
    }

    private void dropHeld(boolean throwCube) {
        if (heldCube < 0) {
            return;
        }
        float[] v = cubeVelocity[heldCube];
        if (throwCube) {
            v[0] = clamp(dragVelocity[0], -3.0f, 3.0f);
            v[1] = clamp(dragVelocity[1], -3.0f, 3.0f);
            v[2] = clamp(dragVelocity[2], -3.0f, 3.0f);
        } else {
            v[0] = 0f;
            v[1] = 0f;
            v[2] = 0f;
        }
        heldCube = -1;
        justGrabbed = false;
    }

    /**
     * Update the simulation once per render frame. The sandbox runs in real
     * time; the shooter's clock is scaled by the Superhot-style time factor.
     */
    void update(float dtSeconds, float[] headView, float[] proj,
                float[][] handPoints, int handCount, boolean[] handFist) {
        if (!initialized) {
            return;
        }
        float dt = clamp(dtSeconds, 0.005f, 0.1f);
        updateHandAnchors(handPoints, handCount);
        if (climbMode) {
            updateClimb(dt, headView, proj, handFist);
            return;
        }
        if (sandboxMode) {
            timeScale = 1f;
            timeStopped = false;
        } else {
            updateActivity(dt, headView, handPoints, handCount);
        }

        float scaledDt = dt * timeScale;
        gameTime += scaledDt;

        if (sandboxMode) {
            for (int i = 0; i < CUBE_COUNT; i++) {
                if (i != heldCube) {
                    integrateCube(i, scaledDt);
                }
            }
            updateHeldCube(dt, headView, proj);
            hoverCube = haveHand ? pickCubeNearPinch(headView, proj) : -1;
            hoverTarget = -1;
        } else {
            for (Target target : targets) {
                if (!target.active && gameTime >= target.respawnAt) {
                    target.active = true;
                }
            }
            updateTargetPositions();
            hoverCube = -1;
            hoverTarget = -1;
            if (haveHand) {
                Ray ray = makeRay(aimNdc, headView, proj);
                if (ray != null) {
                    Pick hover = nearestTargetPick(ray);
                    if (hover != null) {
                        hoverTarget = hover.index;
                    }
                }
            }
        }
    }

    private void resetClimb() {
        climbFinished = false;
        climbHeight = 0f;
        climbFalling = false;
        climbFallSpeed = 0f;
        for (int i = 0; i < 2; i++) {
            climbGripHandle[i] = -1;
            climbGripPrevY[i] = 0f;
        }
        gameTime = 0f;
    }

    private void updateClimb(float dt, float[] headView, float[] proj,
                             boolean[] handFist) {
        if (!climbSceneReady || climbScene == null) {
            return;
        }
        gameTime += dt;
        for (int i = 0; i < 2; i++) {
            climbHandFist[i] = climbHandPresent[i]
                    && handFist != null && i < handFist.length && handFist[i];
        }

        float[] gameHead = viewWithAltitude(headView, climbHeight);
        float[] gameHeadPlus = viewWithAltitude(headView, climbHeight + 0.02f);
        float heightDeltaSum = 0f;
        float heightWeightSum = 0f;
        for (int hand = 0; hand < 2; hand++) {
            if (!climbHandPresent[hand]) {
                // A lost hand keeps its grip until tracking comes back.
                continue;
            }
            if (climbGripHandle[hand] >= 0) {
                if (!climbHandFist[hand]) {
                    climbGripHandle[hand] = -1;
                    continue;
                }
                float handY = climbGrabNdc[hand][1];
                float moveY = handY - climbGripPrevY[hand];
                climbGripPrevY[hand] = handY;
                if (Math.abs(moveY) > 0.0003f) {
                    MountainScene.Handle handle =
                            climbScene.getHandle(climbGripHandle[hand]);
                    float y0 = handleNdcY(handle, gameHead, proj);
                    float y1 = handleNdcY(handle, gameHeadPlus, proj);
                    if (!Float.isNaN(y0) && !Float.isNaN(y1)) {
                        float slope = (y1 - y0) / 0.02f;
                        if (slope < -0.03f) {
                            float contribution = moveY / slope;
                            float weight = Math.abs(moveY);
                            heightDeltaSum += contribution * weight;
                            heightWeightSum += weight;
                        }
                    }
                }
            } else if (climbHandFist[hand]) {
                int handleIndex = findClimbHandle(hand, gameHead, proj);
                if (handleIndex >= 0) {
                    climbGripHandle[hand] = handleIndex;
                    climbGripPrevY[hand] = climbGrabNdc[hand][1];
                }
            }
        }

        if (heightWeightSum > 0.0001f) {
            float delta = heightDeltaSum / heightWeightSum;
            delta = clamp(delta, -0.35f, 0.35f);
            climbHeight = clamp(climbHeight + delta, 0f, climbMaxHeight);
        }

        int held = getClimbHeldCount();
        if (held == 0) {
            if (climbHeight > 0.005f) {
                if (!climbFalling) {
                    climbFalling = true;
                    climbFallSpeed = 0f;
                }
                climbFallSpeed = Math.min(CLIMB_FALL_MAX_SPEED,
                        climbFallSpeed + CLIMB_FALL_GRAVITY * dt);
                climbHeight = Math.max(0f, climbHeight - climbFallSpeed * dt);
                if (climbHeight <= 0.001f) {
                    climbHeight = 0f;
                    climbFalling = false;
                    climbFallSpeed = 0f;
                }
            } else {
                climbHeight = 0f;
                climbFalling = false;
                climbFallSpeed = 0f;
            }
        } else {
            climbFalling = false;
            climbFallSpeed = 0f;
        }
        if (climbFalling) {
            climbFinished = false;
        }
        if (climbFinished && climbHeight < climbMaxHeight - 0.1f) {
            climbFinished = false;
        }
        if (!climbFinished && !climbFalling && climbMaxHeight > 0f
                && climbHeight >= climbMaxHeight - 0.02f) {
            climbFinished = true;
        }
    }

    private int findClimbHandle(int hand, float[] gameHead, float[] proj) {
        if (!climbSceneReady || climbScene == null
                || gameHead == null || proj == null) {
            return -1;
        }
        float[] viewProj = new float[16];
        Matrix.multiplyMM(viewProj, 0, proj, 0, gameHead, 0);
        float aspect = proj[0] == 0f ? 1f : proj[5] / proj[0];
        if (aspect < 0.2f) {
            aspect = 1f;
        }
        int best = -1;
        float bestScore = 1f;
        int count = climbScene.getHandleCount();
        for (int i = 0; i < count; i++) {
            if (climbGripHandle[0] == i || climbGripHandle[1] == i) {
                if (climbGripHandle[hand] != i) {
                    continue;
                }
            }
            MountainScene.Handle handle = climbScene.getHandle(i);
            if (handle.y < 0f) {
                continue;
            }
            float relativeY = handle.y - climbHeight;
            if (relativeY < CLIMB_REACH_MIN || relativeY > CLIMB_REACH_MAX) {
                continue;
            }
            float[] clip = new float[4];
            Matrix.multiplyMV(clip, 0, viewProj, 0,
                    new float[]{handle.x, handle.y, handle.z, 1f}, 0);
            if (clip[3] <= 0.05f) {
                continue;
            }
            float ndcX = clip[0] / clip[3];
            float ndcY = clip[1] / clip[3];
            float dx = climbGrabNdc[hand][0] - ndcX;
            float dy = (climbGrabNdc[hand][1] - ndcY) / aspect;
            float half = handle.radius * proj[0] / clip[3];
            float tolerance = Math.max(CLIMB_GRAB_TOLERANCE,
                    half * 1.05f + 0.02f);
            float score = (dx * dx + dy * dy) / (tolerance * tolerance);
            if (score <= 1f && score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    private static float[] viewWithAltitude(float[] view, float altitude) {
        float[] translation = new float[16];
        Matrix.setIdentityM(translation, 0);
        Matrix.translateM(translation, 0, 0f, -altitude, 0f);
        float[] out = new float[16];
        Matrix.multiplyMM(out, 0, view, 0, translation, 0);
        return out;
    }

    private float handleNdcY(MountainScene.Handle handle, float[] view, float[] proj) {
        float[] viewProj = new float[16];
        Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0);
        float[] clip = new float[4];
        Matrix.multiplyMV(clip, 0, viewProj, 0,
                new float[]{handle.x, handle.y, handle.z, 1f}, 0);
        if (clip[3] <= 0.05f) {
            return Float.NaN;
        }
        return clip[1] / clip[3];
    }

    private void updateHandAnchors(float[][] handPoints, int handCount) {
        haveHand = false;
        climbHandPresent[0] = false;
        climbHandPresent[1] = false;
        if (handPoints == null) {
            return;
        }
        int[] grabIndices = {5, 6, 9, 10, 13, 14, 17, 18};
        for (int h = 0; h < 2 && h < handCount; h++) {
            float[] p = handPoints[h];
            if (p == null || p.length < 42) {
                continue;
            }
            float grabX = 0f;
            float grabY = 0f;
            for (int index : grabIndices) {
                grabX += p[index * 2];
                grabY += p[index * 2 + 1];
            }
            climbGrabNdc[h][0] = grabX / grabIndices.length;
            climbGrabNdc[h][1] = grabY / grabIndices.length;
            climbHandPresent[h] = true;

            if (h != 0) {
                continue;
            }
            float palmX = 0f;
            float palmY = 0f;
            int[] palmIndices = {0, 5, 9, 13, 17};
            for (int index : palmIndices) {
                palmX += p[index * 2];
                palmY += p[index * 2 + 1];
            }
            palmNdc[0] = palmX / palmIndices.length;
            palmNdc[1] = palmY / palmIndices.length;
            pinchNdc[0] = (p[4 * 2] + p[8 * 2]) * 0.5f;
            pinchNdc[1] = (p[4 * 2 + 1] + p[8 * 2 + 1]) * 0.5f;
            grabNdc[0] = climbGrabNdc[0][0];
            grabNdc[1] = climbGrabNdc[0][1];

            float wristX = p[0];
            float wristY = p[1];
            float indexX = p[5 * 2];
            float indexY = p[5 * 2 + 1];
            float dx = indexX - wristX;
            float dy = indexY - wristY;
            float length = length2(dx, dy);
            if (length < 0.03f) {
                dx = p[9 * 2] - wristX;
                dy = p[9 * 2 + 1] - wristY;
                length = length2(dx, dy);
            }
            if (length < 0.02f) {
                dx = p[8 * 2] - wristX;
                dy = p[8 * 2 + 1] - wristY;
                length = length2(dx, dy);
            }
            if (length < 0.02f) {
                dx = 0f;
                dy = 1f;
            } else {
                dx /= length;
                dy /= length;
            }
            aimNdc[0] = clamp(indexX + dx * HAND_AIM_AHEAD, -1.1f, 1.1f);
            aimNdc[1] = clamp(indexY + dy * HAND_AIM_AHEAD, -1.1f, 1.1f);
            haveHand = true;
        }
    }

    private void updateHeldCube(float dt, float[] headView, float[] proj) {
        if (heldCube < 0) {
            return;
        }
        if (!haveHand) {
            dropHeld(false);
            return;
        }
        float[] camera = new float[3];
        if (!ndcPointAtDepth(proj, pinchNdc, HOLD_DEPTH, camera)) {
            dropHeld(false);
            return;
        }
        float[] invHead = new float[16];
        if (!Matrix.invertM(invHead, 0, headView, 0)) {
            dropHeld(false);
            return;
        }
        float[] world = new float[4];
        Matrix.multiplyMV(world, 0, invHead, 0,
                new float[]{camera[0], camera[1], camera[2], 1f}, 0);
        if (Math.abs(world[3]) < 1e-6f) {
            dropHeld(false);
            return;
        }
        float[] pos = new float[]{
                world[0] / world[3], world[1] / world[3], world[2] / world[3]
        };
        float half = CUBE_SIZES[heldCube] * 0.5f;
        pos[0] = clamp(pos[0], -BOUND_X + half, BOUND_X - half);
        pos[1] = Math.max(FLOOR_Y + half, pos[1]);
        pos[2] = clamp(pos[2], BOUND_Z_MIN + half, BOUND_Z_MAX - half);
        if (justGrabbed) {
            System.arraycopy(pos, 0, dragPrev, 0, 3);
            dragVelocity[0] = 0f;
            dragVelocity[1] = 0f;
            dragVelocity[2] = 0f;
            justGrabbed = false;
        } else {
            for (int j = 0; j < 3; j++) {
                float velocity = (pos[j] - dragPrev[j]) / dt;
                float blend = Math.min(1f, dt * 18f);
                dragVelocity[j] += (velocity - dragVelocity[j]) * blend;
                dragPrev[j] = pos[j];
            }
        }
        cubeCenter[heldCube][0] = pos[0];
        cubeCenter[heldCube][1] = pos[1];
        cubeCenter[heldCube][2] = pos[2];
        cubeVelocity[heldCube][0] = 0f;
        cubeVelocity[heldCube][1] = 0f;
        cubeVelocity[heldCube][2] = 0f;
    }

    private int pickCubeNearPinch(float[] headView, float[] proj) {
        if (!haveHand || headView == null || proj == null) {
            return -1;
        }
        float[] viewProj = new float[16];
        Matrix.multiplyMM(viewProj, 0, proj, 0, headView, 0);
        float aspect = proj[0] == 0f ? 1f : proj[5] / proj[0];
        if (aspect < 0.2f) {
            aspect = 1f;
        }
        int best = -1;
        float bestScore = 1f;
        for (int i = 0; i < CUBE_COUNT; i++) {
            if (i == heldCube) {
                continue;
            }
            float[] clip = new float[4];
            Matrix.multiplyMV(clip, 0, viewProj, 0,
                    new float[]{cubeCenter[i][0], cubeCenter[i][1], cubeCenter[i][2], 1f}, 0);
            if (clip[3] <= 0.05f) {
                continue;
            }
            float cubeNdcX = clip[0] / clip[3];
            float cubeNdcY = clip[1] / clip[3];
            float dx = pinchNdc[0] - cubeNdcX;
            float dy = (pinchNdc[1] - cubeNdcY) / aspect;
            float half = CUBE_SIZES[i] * 0.5f * proj[0] / clip[3];
            float tolerance = half * GRAB_TOLERANCE + 0.025f;
            float score = (dx * dx + dy * dy) / (tolerance * tolerance);
            if (score <= 1f && score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    private static boolean ndcDirection(float[] proj, float[] ndc, float[] out) {
        if (proj == null || ndc == null || out == null) {
            return false;
        }
        float[] invProj = new float[16];
        if (!Matrix.invertM(invProj, 0, proj, 0)) {
            return false;
        }
        float[] near = new float[4];
        Matrix.multiplyMV(near, 0, invProj, 0,
                new float[]{ndc[0], ndc[1], -1f, 1f}, 0);
        if (Math.abs(near[3]) < 1e-6f) {
            return false;
        }
        float x = near[0] / near[3];
        float y = near[1] / near[3];
        float z = near[2] / near[3];
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length < 1e-6f) {
            return false;
        }
        out[0] = x / length;
        out[1] = y / length;
        out[2] = z / length;
        return true;
    }

    private static boolean ndcPointAtDepth(float[] proj, float[] ndc, float depth, float[] out) {
        float[] direction = new float[3];
        if (!ndcDirection(proj, ndc, direction) || direction[2] >= -1e-4f) {
            return false;
        }
        float scale = -depth / direction[2];
        out[0] = direction[0] * scale;
        out[1] = direction[1] * scale;
        out[2] = -depth;
        return true;
    }

    private void clearCubeVelocities() {
        for (int i = 0; i < CUBE_COUNT; i++) {
            cubeVelocity[i][0] = 0f;
            cubeVelocity[i][1] = 0f;
            cubeVelocity[i][2] = 0f;
        }
    }

    private void updateActivity(float dt, float[] headView, float[][] handPoints, int handCount) {
        float handTarget = 0f;
        if (handCount > 0 && handPoints != null && handPoints[0] != null
                && handPoints[0].length >= 12) {
            float wristX = handPoints[0][0];
            float wristY = handPoints[0][1];
            float indexX = handPoints[0][10];
            float indexY = handPoints[0][11];
            if (havePrevHand) {
                float wristSpeed = length2(wristX - prevWrist[0], wristY - prevWrist[1]) / dt;
                float indexSpeed = length2(indexX - prevIndex[0], indexY - prevIndex[1]) / dt;
                float speed = Math.max(wristSpeed, indexSpeed);
                handTarget = clamp((speed - 0.06f) / 0.55f, 0f, 1f);
            }
            prevWrist[0] = wristX;
            prevWrist[1] = wristY;
            prevIndex[0] = indexX;
            prevIndex[1] = indexY;
            havePrevHand = true;
        } else {
            havePrevHand = false;
        }

        float headTarget = 0f;
        if (headView != null) {
            float[] inv = new float[16];
            if (Matrix.invertM(inv, 0, headView, 0)) {
                float[] forward = new float[4];
                Matrix.multiplyMV(forward, 0, inv, 0,
                        new float[]{0f, 0f, -1f, 0f}, 0);
                float length = (float) Math.sqrt(forward[0] * forward[0]
                        + forward[1] * forward[1] + forward[2] * forward[2]);
                if (length > 1e-5f) {
                    forward[0] /= length;
                    forward[1] /= length;
                    forward[2] /= length;
                    if (havePrevHead) {
                        float dot = forward[0] * prevForward[0]
                                + forward[1] * prevForward[1]
                                + forward[2] * prevForward[2];
                        float angle = dot > 0.999999f
                                ? 0f : (float) Math.acos(clamp(dot, -1f, 1f));
                        headTarget = clamp((angle / dt - 0.04f) / 0.65f, 0f, 1f);
                    }
                    prevForward[0] = forward[0];
                    prevForward[1] = forward[1];
                    prevForward[2] = forward[2];
                    havePrevHead = true;
                }
            }
        }

        float target = Math.max(handTarget, headTarget);
        float blend = 1f - (float) Math.exp(-dt / 0.06f);
        timeScale = clamp(timeScale + (target - timeScale) * blend, 0f, 1f);
        if (timeStopped && timeScale > TIME_STOP_EXIT) {
            timeStopped = false;
        } else if (!timeStopped && timeScale < TIME_STOP_ENTER) {
            timeStopped = true;
        }
    }

    private void integrateCube(int index, float dt) {
        if (dt <= 0f) {
            return;
        }
        float[] pos = cubeCenter[index];
        float[] velocity = cubeVelocity[index];
        float half = CUBE_SIZES[index] * 0.5f;

        velocity[1] -= GRAVITY * dt;
        pos[0] += velocity[0] * dt;
        pos[1] += velocity[1] * dt;
        pos[2] += velocity[2] * dt;

        float floor = FLOOR_Y + half;
        if (pos[1] < floor) {
            pos[1] = floor;
            if (velocity[1] < -0.35f) {
                velocity[1] = -velocity[1] * 0.32f;
            } else {
                velocity[1] = 0f;
            }
            velocity[0] *= 0.72f;
            velocity[2] *= 0.72f;
        }
        float maxX = BOUND_X - half;
        if (pos[0] < -maxX) {
            pos[0] = -maxX;
            velocity[0] = Math.abs(velocity[0]) * 0.4f;
        } else if (pos[0] > maxX) {
            pos[0] = maxX;
            velocity[0] = -Math.abs(velocity[0]) * 0.4f;
        }
        float minZ = BOUND_Z_MIN + half;
        float maxZ = BOUND_Z_MAX - half;
        if (pos[2] < minZ) {
            pos[2] = minZ;
            velocity[2] = Math.abs(velocity[2]) * 0.4f;
        } else if (pos[2] > maxZ) {
            pos[2] = maxZ;
            velocity[2] = -Math.abs(velocity[2]) * 0.4f;
        }
    }

    private void updateTargetPositions() {
        for (Target target : targets) {
            target.x = target.baseX + (float) Math.sin(
                    gameTime * target.speed + target.phase) * target.ampX;
            target.y = target.baseY + (float) Math.cos(
                    gameTime * target.speed * 0.8f + target.phase * 0.7f) * target.ampY;
            target.z = target.baseZ + (float) Math.sin(
                    gameTime * target.speed * 0.6f + target.phase * 1.3f) * 0.14f;
        }
    }

    private Ray makeRay(float[] pointerNdc, float[] headView, float[] proj) {
        if (pointerNdc == null || headView == null || proj == null) {
            return null;
        }
        float[] invProj = new float[16];
        float[] invView = new float[16];
        if (!Matrix.invertM(invProj, 0, proj, 0)
                || !Matrix.invertM(invView, 0, headView, 0)) {
            return null;
        }
        float[] near = new float[4];
        Matrix.multiplyMV(near, 0, invProj, 0,
                new float[]{pointerNdc[0], pointerNdc[1], -1f, 1f}, 0);
        if (Math.abs(near[3]) < 1e-6f) {
            return null;
        }
        float nx = near[0] / near[3];
        float ny = near[1] / near[3];
        float nz = near[2] / near[3];
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < 1e-6f) {
            return null;
        }
        nx /= length;
        ny /= length;
        nz /= length;

        Ray ray = new Ray();
        float[] direction = new float[4];
        Matrix.multiplyMV(direction, 0, invView, 0,
                new float[]{nx, ny, nz, 0f}, 0);
        float dl = (float) Math.sqrt(direction[0] * direction[0]
                + direction[1] * direction[1] + direction[2] * direction[2]);
        if (dl < 1e-6f) {
            return null;
        }
        ray.dir[0] = direction[0] / dl;
        ray.dir[1] = direction[1] / dl;
        ray.dir[2] = direction[2] / dl;

        float[] origin = new float[4];
        Matrix.multiplyMV(origin, 0, invView, 0,
                new float[]{0f, 0f, 0f, 1f}, 0);
        if (Math.abs(origin[3]) < 1e-6f) {
            return null;
        }
        ray.origin[0] = origin[0] / origin[3];
        ray.origin[1] = origin[1] / origin[3];
        ray.origin[2] = origin[2] / origin[3];
        return ray;
    }

    private Pick nearestPick(Ray ray) {
        Pick best = null;
        for (int i = 0; i < CUBE_COUNT; i++) {
            if (i == heldCube) {
                continue;
            }
            float t = raySphere(ray, cubeCenter[i], CUBE_SIZES[i] * 0.64f);
            if (t >= 0f && (best == null || t < best.t)) {
                best = new Pick(PICK_CUBE, i, t);
            }
        }
        for (int i = 0; i < TARGET_COUNT; i++) {
            Target target = targets[i];
            if (!target.active) {
                continue;
            }
            float t = raySphere(ray, target.x, target.y, target.z, TARGET_HIT_RADIUS);
            if (t >= 0f && (best == null || t < best.t)) {
                best = new Pick(PICK_TARGET, i, t);
            }
        }
        return best;
    }

    private Pick nearestTargetPick(Ray ray) {
        Pick best = null;
        for (int i = 0; i < TARGET_COUNT; i++) {
            Target target = targets[i];
            if (!target.active) {
                continue;
            }
            float t = raySphere(ray, target.x, target.y, target.z, TARGET_HIT_RADIUS);
            if (t >= 0f && (best == null || t < best.t)) {
                best = new Pick(PICK_TARGET, i, t);
            }
        }
        return best;
    }

    private static float raySphere(Ray ray, float[] center, float radius) {
        return raySphere(ray, center[0], center[1], center[2], radius);
    }

    private static float raySphere(Ray ray, float cx, float cy, float cz, float radius) {
        float ox = ray.origin[0] - cx;
        float oy = ray.origin[1] - cy;
        float oz = ray.origin[2] - cz;
        float tca = ox * ray.dir[0] + oy * ray.dir[1] + oz * ray.dir[2];
        if (tca < 0f) {
            return -1f;
        }
        float r2 = radius * radius;
        float d2 = ox * ox + oy * oy + oz * oz - tca * tca;
        if (d2 > r2) {
            return -1f;
        }
        float t = tca - (float) Math.sqrt(Math.max(0f, r2 - d2));
        if (t < RAY_MIN_T) {
            return -1f;
        }
        return t;
    }

    private void fire(Ray ray) {
        Pick targetPick = nearestTargetPick(ray);
        float endT = 4.6f;
        if (targetPick != null) {
            Target target = targets[targetPick.index];
            target.active = false;
            target.respawnAt = gameTime + 1.35f;
            hits++;
            endT = targetPick.t;
        }
        for (int j = 0; j < 3; j++) {
            shotEnd[j] = ray.origin[j] + ray.dir[j] * endT;
        }
        lastShotNs = System.nanoTime();
        shotUntilNs = lastShotNs + 120_000_000L;
    }

    void draw(float[] view, float[] proj, float[] headView) {
        if (!initialized) {
            return;
        }
        float[] viewProj = new float[16];
        Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0);

        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);

        float[] model = new float[16];
        long now = System.nanoTime();
        if (climbMode) {
            drawClimb(view, proj);
        } else if (sandboxMode) {
            // Floating workbench for the sandbox cubes.
            Matrix.setIdentityM(model, 0);
            Matrix.translateM(model, 0, 0f, FLOOR_Y - 0.025f, TABLE_Z);
            Matrix.scaleM(model, 0, TABLE_WIDTH, 0.05f, TABLE_DEPTH);
            drawSolid(cubeMesh, model, C_PLATFORM, 0.15f, viewProj);

            for (int i = 0; i < CUBE_COUNT; i++) {
                Matrix.setIdentityM(model, 0);
                Matrix.translateM(model, 0, cubeCenter[i][0], cubeCenter[i][1], cubeCenter[i][2]);
                Matrix.scaleM(model, 0, CUBE_SIZES[i], CUBE_SIZES[i], CUBE_SIZES[i]);
                float[] color = CUBE_COLORS[i];
                if (i == heldCube || i == hoverCube) {
                    color = brighten(color, 0.28f);
                }
                drawSolid(cubeMesh, model, color, i == heldCube ? 0.8f : 0.22f, viewProj);
            }
        } else {
            for (int i = 0; i < TARGET_COUNT; i++) {
                Target target = targets[i];
                if (!target.active) {
                    continue;
                }
                Matrix.setIdentityM(model, 0);
                Matrix.translateM(model, 0, target.x, target.y, target.z);
                Matrix.scaleM(model, 0, TARGET_RADIUS, TARGET_RADIUS, TARGET_RADIUS);
                drawSolid(sphereMesh, model, i == hoverTarget ? C_TARGET_HOVER : C_TARGET,
                        i == hoverTarget ? 0.95f : 0.60f, viewProj);
            }

            float[] invView = new float[16];
            if (haveHand && Matrix.invertM(invView, 0, view, 0)) {
                float recoil = 0f;
                if (lastShotNs > 0L) {
                    float age = (now - lastShotNs) / 1_000_000_000f;
                    if (age >= 0f && age < 0.16f) {
                        recoil = 0.035f * (1f - age / 0.16f);
                    }
                }
                float[] gunCamera = buildGunCamera(proj, recoil);
                if (gunCamera != null) {
                    float[] gun = new float[16];
                    Matrix.multiplyMM(gun, 0, invView, 0, gunCamera, 0);
                    drawGunPart(gun, 0f, 0.04f, -0.06f, 0.07f, 0.055f, 0.24f, 0f,
                            C_GUN_SLIDE, viewProj);
                    drawGunPart(gun, 0f, 0.04f, -0.24f, 0.035f, 0.035f, 0.14f, 0f,
                            C_GUN_DARK, viewProj);
                    drawGunPart(gun, 0f, 0.0f, 0.02f, 0.08f, 0.08f, 0.14f, 0f,
                            C_GUN_SLIDE, viewProj);
                    drawGunPart(gun, 0f, -0.11f, 0.06f, 0.065f, 0.16f, 0.075f, -12f,
                            C_GUN_DARK, viewProj);
                    drawGunPart(gun, 0.04f, 0.06f, -0.10f, 0.016f, 0.02f, 0.10f, 0f,
                            C_GUN_ACCENT, viewProj);
                    drawGunPart(gun, 0f, -0.055f, 0.11f, 0.07f, 0.012f, 0.10f, 0f,
                            C_GUN_DARK, viewProj);

                    float[] muzzle = muzzleWorld(invView, gunCamera);
                    if (shotUntilNs > now && lastShotNs > 0L) {
                        float alpha = clamp((shotUntilNs - now) / 120_000_000f, 0f, 1f);
                        drawBeam(viewProj, muzzle, alpha);
                    }
                    if (lastShotNs > 0L) {
                        float age = (now - lastShotNs) / 1_000_000_000f;
                        if (age >= 0f && age < 0.07f) {
                            float flash = 0.045f * (1f - age / 0.07f);
                            if (flash > 0.003f) {
                                Matrix.setIdentityM(model, 0);
                                Matrix.translateM(model, 0, muzzle[0], muzzle[1], muzzle[2]);
                                Matrix.scaleM(model, 0, flash, flash, flash);
                                drawSolid(sphereMesh, model, C_MUZZLE, 1.0f, viewProj);
                            }
                        }
                    }
                }
            }
        }

        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glUseProgram(0);
    }

    private void drawClimb(float[] view, float[] proj) {
        if (!climbSceneReady || climbScene == null) {
            return;
        }
        float[] gameView = viewWithAltitude(view, climbHeight);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
        climbScene.drawMountain(gameView, proj);

        int count = climbScene.getHandleCount();
        float[] highlight = new float[3];
        for (int i = 0; i < count; i++) {
            MountainScene.Handle handle = climbScene.getHandle(i);
            boolean held = climbGripHandle[0] == i || climbGripHandle[1] == i;
            float relativeY = handle.y - climbHeight;
            boolean reachable = handle.y >= 0f
                    && relativeY >= CLIMB_REACH_MIN
                    && relativeY <= CLIMB_REACH_MAX;
            if (held) {
                highlight[0] = C_CLIMB_HELD[0];
                highlight[1] = C_CLIMB_HELD[1];
                highlight[2] = C_CLIMB_HELD[2];
            } else if (reachable && !climbFinished) {
                highlight[0] = C_CLIMB_REACHABLE[0];
                highlight[1] = C_CLIMB_REACHABLE[1];
                highlight[2] = C_CLIMB_REACHABLE[2];
            } else {
                highlight[0] = 0f;
                highlight[1] = 0f;
                highlight[2] = 0f;
            }
            climbScene.drawHandle(i, gameView, proj, highlight);
        }
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glUseProgram(0);
    }

    private float[] buildGunCamera(float[] proj, float recoil) {
        if (!haveHand) {
            return null;
        }
        float[] anchor = new float[3];
        if (!ndcPointAtDepth(proj, palmNdc, GUN_DEPTH, anchor)) {
            return null;
        }
        float[] aim = new float[3];
        if (!ndcDirection(proj, aimNdc, aim)) {
            return null;
        }
        anchor[0] -= aim[0] * recoil;
        anchor[1] -= aim[1] * recoil;
        anchor[2] -= aim[2] * recoil;

        float zx = -aim[0];
        float zy = -aim[1];
        float zz = -aim[2];
        float ux = 0f;
        float uy = 1f;
        float uz = 0f;
        float dot = ux * zx + uy * zy + uz * zz;
        if (Math.abs(dot) > 0.97f) {
            ux = 0f;
            uy = 0f;
            uz = -1f;
            dot = uz * zz;
        }
        float yx = ux - zx * dot;
        float yy = uy - zy * dot;
        float yz = uz - zz * dot;
        float yLength = (float) Math.sqrt(yx * yx + yy * yy + yz * yz);
        if (yLength < 1e-5f) {
            return null;
        }
        yx /= yLength;
        yy /= yLength;
        yz /= yLength;
        float xx = yy * zz - yz * zy;
        float xy = yz * zx - yx * zz;
        float xz = yx * zy - yy * zx;

        float[] rotation = new float[16];
        Matrix.setIdentityM(rotation, 0);
        rotation[0] = xx;
        rotation[1] = xy;
        rotation[2] = xz;
        rotation[4] = yx;
        rotation[5] = yy;
        rotation[6] = yz;
        rotation[8] = zx;
        rotation[9] = zy;
        rotation[10] = zz;

        float[] translation = new float[16];
        Matrix.setIdentityM(translation, 0);
        translation[12] = anchor[0];
        translation[13] = anchor[1];
        translation[14] = anchor[2];

        float[] local = new float[16];
        Matrix.multiplyMM(local, 0, translation, 0, rotation, 0);
        Matrix.scaleM(local, 0, GUN_SCALE, GUN_SCALE, GUN_SCALE);
        return local;
    }

    private float[] muzzleWorld(float[] invView, float[] gunCamera) {
        float[] point = new float[4];
        Matrix.multiplyMV(point, 0, gunCamera, 0,
                new float[]{GUN_MUZZLE_X, GUN_MUZZLE_Y, GUN_MUZZLE_Z, 1f}, 0);
        float[] world = new float[4];
        Matrix.multiplyMV(world, 0, invView, 0, point, 0);
        if (Math.abs(world[3]) < 1e-6f) {
            return new float[]{0f, 0f, 0f};
        }
        return new float[]{world[0] / world[3], world[1] / world[3], world[2] / world[3]};
    }

    private void drawGunPart(float[] gunBase, float tx, float ty, float tz,
                             float sx, float sy, float sz, float rotXDeg,
                             float[] color, float[] viewProj) {
        float[] local = new float[16];
        Matrix.setIdentityM(local, 0);
        Matrix.translateM(local, 0, tx, ty, tz);
        if (rotXDeg != 0f) {
            Matrix.rotateM(local, 0, rotXDeg, 1f, 0f, 0f);
        }
        Matrix.scaleM(local, 0, sx, sy, sz);
        float[] model = new float[16];
        Matrix.multiplyMM(model, 0, gunBase, 0, local, 0);
        drawSolid(cubeMesh, model, color, 0.18f, viewProj);
    }

    private void drawBeam(float[] viewProj, float[] start, float alpha) {
        lineBuffer.position(0);
        lineBuffer.put(start[0]).put(start[1]).put(start[2]);
        lineBuffer.put(shotEnd[0]).put(shotEnd[1]).put(shotEnd[2]);
        lineBuffer.position(0);
        GLES20.glUseProgram(lineProgram);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE);
        GLES20.glLineWidth(4f);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 0, lineBuffer);
        GLES20.glUniformMatrix4fv(lineMvpLoc, 1, false, viewProj, 0);
        GLES20.glUniform3f(lineColorLoc, 1f, 0.82f, 0.42f);
        GLES20.glUniform1f(lineAlphaLoc, alpha);
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2);
        GLES20.glLineWidth(1f);
        GLES20.glDisableVertexAttribArray(0);
    }

    private void drawSolid(Mesh mesh, float[] model, float[] color,
                           float rim, float[] viewProj) {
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
        GLES20.glUniform3f(meshEmissiveLoc,
                color[0] * 0.35f, color[1] * 0.35f, color[2] * 0.35f);
        GLES20.glUniform1f(meshAlphaLoc, 1f);
        GLES20.glUniform1f(meshRimLoc, rim);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount);
    }

    private void bindMesh(Mesh mesh) {
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        mesh.positions.position(0);
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 0, mesh.positions);
        mesh.normals.position(0);
        GLES20.glVertexAttribPointer(1, 3, GLES20.GL_FLOAT, false, 0, mesh.normals);
    }

    private static float[] brighten(float[] color, float amount) {
        return new float[]{
                clamp(color[0] + amount, 0f, 1f),
                clamp(color[1] + amount, 0f, 1f),
                clamp(color[2] + amount, 0f, 1f)
        };
    }

    private static float distance(float[] a, float[] b) {
        float dx = a[0] - b[0];
        float dy = a[1] - b[1];
        float dz = a[2] - b[2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static float length2(float x, float y) {
        return (float) Math.sqrt(x * x + y * y);
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }

    // ---------------------------------------------------------------------
    // Mesh construction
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

        void quad(float[] p0, float[] p1, float[] p2, float[] p3,
                  float nx, float ny, float nz) {
            vertex(p0[0], p0[1], p0[2], nx, ny, nz);
            vertex(p1[0], p1[1], p1[2], nx, ny, nz);
            vertex(p2[0], p2[1], p2[2], nx, ny, nz);
            vertex(p0[0], p0[1], p0[2], nx, ny, nz);
            vertex(p2[0], p2[1], p2[2], nx, ny, nz);
            vertex(p3[0], p3[1], p3[2], nx, ny, nz);
        }

        Mesh triangles() {
            float[] p = new float[positions.size()];
            float[] n = new float[normals.size()];
            for (int i = 0; i < p.length; i++) {
                p[i] = positions.get(i);
            }
            for (int i = 0; i < n.length; i++) {
                n[i] = normals.get(i);
            }
            return Mesh.triangles(p, n);
        }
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
}
