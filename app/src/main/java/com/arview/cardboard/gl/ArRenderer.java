package com.arview.cardboard.gl;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.Image;
import android.media.ImageReader;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;

import com.arview.cardboard.R;
import com.arview.cardboard.Settings;
import com.arview.cardboard.OrientationHelper;
import com.arview.cardboard.browser.BrowserController;
import com.arview.cardboard.hands.HandSmoothing;
import com.arview.cardboard.camera.CameraController;
import com.arview.cardboard.hands.HandTracker;
import com.google.ar.core.Anchor;
import com.google.ar.core.Camera;
import com.google.ar.core.Coordinates2d;
import com.google.ar.core.Frame;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingFailureReason;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.CameraNotAvailableException;
import com.google.ar.core.exceptions.NotYetAvailableException;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Renders stereoscopic camera passthrough, lens pre-distortion, the 3D scene and
 * the hand skeleton.
 *
 * Threading:
 *  - GLSurfaceView callbacks and queued events run on the GL thread.
 *  - Sensor data and the camera callback thread only publish volatile state.
 */
public final class ArRenderer implements GLSurfaceView.Renderer, CameraController.Listener {
    private static final String TAG = "ARViewRenderer";

    private static final int[] HAND_CONNECTIONS = {
            0, 1, 1, 2, 2, 3, 3, 4,
            0, 5, 5, 6, 6, 7, 7, 8,
            5, 9, 9, 10, 10, 11, 11, 12,
            9, 13, 13, 14, 14, 15, 15, 16,
            13, 17, 17, 18, 18, 19, 19, 20,
            0, 17
    };

    private static final String CAMERA_VS =
            "attribute vec2 aPosition;\n"
                    + "attribute vec2 aUv;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPosition, 0.0, 1.0);\n"
                    + "  vUv = aUv;\n"
                    + "}\n";

    private static final String CAMERA_FS =
            "#extension GL_OES_EGL_image_external : require\n"
                    + "precision mediump float;\n"
                    + "uniform samplerExternalOES uTexture;\n"
                    + "uniform mat4 uTexMatrix;\n"
                    + "uniform vec2 uCropScale;\n"
                    + "uniform int uRotation;\n"
                    + "varying vec2 vUv;\n"
                    + "void main() {\n"
                    + "  vec2 uv = (vUv - 0.5) * uCropScale + 0.5;\n"
                    + "  if (uRotation == 1) {\n"
                    + "    uv = vec2(1.0 - uv.y, uv.x);\n"
                    + "  } else if (uRotation == 2) {\n"
                    + "    uv = vec2(1.0 - uv.x, 1.0 - uv.y);\n"
                    + "  } else if (uRotation == 3) {\n"
                    + "    uv = vec2(uv.y, 1.0 - uv.x);\n"
                    + "  }\n"
                    + "  uv = (uTexMatrix * vec4(uv, 0.0, 1.0)).xy;\n"
                    + "  gl_FragColor = texture2D(uTexture, uv);\n"
                    + "}\n";

    private static final String ARCORE_BG_FS =
            "#extension GL_OES_EGL_image_external : require\n"
                    + "precision mediump float;\n"
                    + "uniform samplerExternalOES uTexture;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = texture2D(uTexture, vUv);\n"
                    + "}\n";

    private static final float[] AR_CORE_QUAD_NDC = {
            -1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f
    };

    private static final String FULLSCREEN_VS =
            "attribute vec2 aPosition;\n"
                    + "attribute vec2 aUv;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPosition, 0.0, 1.0);\n"
                    + "  vUv = aUv;\n"
                    + "}\n";

    private static final String HUD_TEXTURE_FS =
            "precision mediump float;\n"
                    + "uniform sampler2D uTexture;\n"
                    + "varying vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = texture2D(uTexture, vUv);\n"
                    + "}\n";

    private static final String PANEL_VS =
            "uniform mat4 uMvp;\n"
                    + "attribute vec3 aPosition;\n"
                    + "attribute vec2 aUv;\n"
                    + "varying mediump vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_Position = uMvp * vec4(aPosition, 1.0);\n"
                    + "  vUv = aUv;\n"
                    + "}\n";

    private static final String PANEL_TEXTURE_FS =
            "precision mediump float;\n"
                    + "uniform sampler2D uTexture;\n"
                    + "varying vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = texture2D(uTexture, vUv);\n"
                    + "}\n";

    private static final String PANEL_COLOR_FS =
            "precision mediump float;\n"
                    + "uniform vec4 uColor;\n"
                    + "varying vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = uColor;\n"
                    + "}\n";

    private static final String DISTORTION_FS =
            "precision mediump float;\n"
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
                    + "  float factor = 1.0 + uK1 * r2 + uK2 * r2 * r2;\n"
                    + "  p *= factor * uScale;\n"
                    + "  vec2 q = vec2(p.x / uAspect, p.y);\n"
                    + "  vec2 uv = q * 0.5 + 0.5;\n"
                    + "  float inside = step(0.0, uv.x) * step(uv.x, 1.0)\n"
                    + "               * step(0.0, uv.y) * step(uv.y, 1.0);\n"
                    + "  vec2 sampleUv = uv + vec2(uEyeShift, 0.0);\n"
                    + "  vec3 color = texture2D(uTexture,\n"
                    + "      clamp(sampleUv, vec2(0.001), vec2(0.999))).rgb;\n"
                    + "  gl_FragColor = vec4(color * inside, 1.0);\n"
                    + "}\n";

    private static final String VR_ENV_FS =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
                    + "precision highp float;\n"
                    + "#else\n"
                    + "precision mediump float;\n"
                    + "#endif\n"
                    + "varying mediump vec2 vUv;\n"
                    + "uniform mat4 uInvProj;\n"
                    + "uniform mat4 uInvView;\n"
                    + "float gridLine(float v) {\n"
                    + "  float d = abs(fract(v - 0.5) - 0.5);\n"
                    + "  return 1.0 - smoothstep(0.0, 0.035, d);\n"
                    + "}\n"
                    + "void main() {\n"
                    + "  vec2 ndc = vUv * 2.0 - 1.0;\n"
                    + "  vec4 p = uInvProj * vec4(ndc, -1.0, 1.0);\n"
                    + "  vec3 dirView = normalize(p.xyz / p.w);\n"
                    + "  vec3 dir = normalize((uInvView * vec4(dirView, 0.0)).xyz);\n"
                    + "  float h = dir.y;\n"
                    + "  vec3 zenith = vec3(0.012, 0.018, 0.050);\n"
                    + "  vec3 horizon = vec3(0.10, 0.14, 0.28);\n"
                    + "  vec3 col = mix(horizon, zenith, smoothstep(0.0, 0.65, h));\n"
                    + "  if (h < -0.004) {\n"
                    + "    float t = -1.0 / h;\n"
                    + "    vec3 pos = dir * t;\n"
                    + "    vec2 g = pos.xz * 0.75;\n"
                    + "    float grid = max(gridLine(g.x), gridLine(g.y));\n"
                    + "    float fade = clamp(1.0 - length(pos.xz) / 24.0, 0.0, 1.0);\n"
                    + "    col = mix(vec3(0.010, 0.015, 0.032), vec3(0.22, 0.44, 0.80),\n"
                    + "        grid * fade * 0.70);\n"
                    + "  }\n"
                    + "  col += vec3(0.26, 0.10, 0.36) * exp(-abs(h) * 14.0) * 0.45;\n"
                    + "  gl_FragColor = vec4(col, 1.0);\n"
                    + "}\n";

    private static final String HAND_VS =
            "attribute vec2 aPosition;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPosition, 0.0, 1.0);\n"
                    + "}\n";

    private static final String HAND_FS =
            "precision mediump float;\n"
                    + "uniform vec4 uColor;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = uColor;\n"
                    + "}\n";

    private final Context context;
    private final Settings settings;
    private final HandTracker handTracker;
    private final HandSmoothing handSmoothing = new HandSmoothing(2);
    private final GameRenderer gameRenderer;
    private final DrawingController drawingController;
    private final BrowserController browserController;

    private float ipdMeters;
    private float k1;
    private float k2;
    private float imageScale;
    private final boolean handsEnabled;
    private boolean vrEnvironment;
    private final Session arCoreSession;
    private final boolean arCoreMode;

    // Published by the camera thread / activity threads.
    private volatile CameraController.CameraInfo cameraInfo;
    private volatile String errorMessage;
    private volatile boolean cameraFrameReady = false;
    private volatile boolean hasSensorRotation = false;
    private volatile float[] sensorR = new float[9];
    private volatile int displayRotationDeg = 0;
    private volatile int cameraRotation = 0;
    private volatile boolean recenterRequested = false;
    private volatile boolean needsRecenter = true;

    // GL thread only.
    private CameraController cameraController;
    private boolean glInitialized = false;
    private int screenWidth = 0;
    private int screenHeight = 0;
    private int eyeWidth = 0;
    private int eyeHeight = 0;
    private int sceneWidth = 0;
    private int sceneHeight = 0;
    private int sceneOffsetX = 0;
    private int sceneOffsetY = 0;
    private float sceneAspect = 4f / 3f;
    private float arCoreCameraAspect = 4f / 3f;
    private boolean monoView;
    private int[] eyeFbos;
    private int[] eyeTextures;
    private int[] eyeDepthBuffers;
    private int cameraTextureId = 0;
    private SurfaceTexture cameraSurfaceTexture;
    private boolean cameraActive = false;
    private final AtomicBoolean cameraFrameAvailable = new AtomicBoolean(false);
    private final float[] cameraTexMatrix = new float[16];

    private int cameraProgram;
    private int distortionProgram;
    private int hudTextureProgram;
    private int handProgram;
    private int panelTextureProgram;
    private int panelColorProgram;
    private int cameraTextureLoc;
    private int cameraTexMatrixLoc;
    private int cameraCropLoc;
    private int cameraRotationLoc;
    private int distortionTextureLoc;
    private int distortionAspectLoc;
    private int distortionK1Loc;
    private int distortionK2Loc;
    private int distortionScaleLoc;
    private int distortionEyeShiftLoc;
    private int hudTextureLoc;
    private int handColorLoc;
    private int panelTextureMvpLoc;
    private int panelColorMvpLoc;
    private int panelTextureLoc;
    private int panelColorLoc;
    private int vrEnvProgram;
    private int vrEnvInvProjLoc;
    private int vrEnvInvViewLoc;

    private FloatBuffer quadBuffer;
    private FloatBuffer hudQuadBuffer;
    private FloatBuffer handVertexBuffer;
    private FloatBuffer panelQuadBuffer;
    private final float[] lineVertices = new float[512];
    private final float[] jointVertices = new float[512];
    private boolean handsStreamAvailable = false;

    private final float[] startCamToWorld = new float[16];
    private int previewRotationQuarter = 0;
    private boolean loggedFirstFrame = false;

    private LabelTexture statusTexture;
    private String statusText;
    private LabelTexture menuHomeTexture;
    private LabelTexture settingsPanelTexture;
    private LabelTexture arCoreWarningTexture;
    private LabelTexture statusBarTexture;
    private String statusBarText;
    private LabelTexture gameHudTexture;
    private String gameHudText;
    private LabelTexture gamesPanelTexture;
    private LabelTexture drawingBackgroundTexture;
    private LabelTexture resizeGripTexture;
    private int drawingShownColor = 0;
    private boolean drawingShownEraser = false;
    private long lastStatusBarUpdateNs = 0L;
    private long lastFrameNs = 0L;
    private volatile Runnable exitAction;

    private static final int TARGET_MENU_DRAG = 1000;
    private static final float POINTER_RAY_AHEAD_NDC = 0.20f;
    private static final float POINTER_FREEZE_RELEASE_NDC = 0.12f;
    private static final float SCREEN_RESIZE_VISUAL_NDC = 0.055f;
    private static final float SCREEN_RESIZE_TOUCH_NDC = 0.085f;
    private static final float HAND_SMOOTH_MIN_CUTOFF = 1.0f;
    private static final float HAND_SMOOTH_BETA = 1.25f;
    private static final float HAND_SMOOTH_D_CUTOFF = 1.0f;
    private static final long AR_CORE_CALIBRATION_NS = 2_500_000_000L;
    private static final float STATUS_WIDTH_NDC = 0.52f;
    private static final float STATUS_CENTER_X = 0.71f;
    private static final float STATUS_CENTER_Y = 0.90f;
    private static final long STATUS_UPDATE_NS = 30_000_000_000L;
    private static final int[] HOME_ACTIONS = {
            VrMenuSpec.ACTION_TOGGLE_BROWSER,
            VrMenuSpec.ACTION_OPEN_SETTINGS,
            VrMenuSpec.ACTION_OPEN_HELP,
            VrMenuSpec.ACTION_RECENTER,
            VrMenuSpec.ACTION_TOGGLE_ENVIRONMENT,
            VrMenuSpec.ACTION_OPEN_ENVIRONMENT,
            VrMenuSpec.ACTION_OPEN_GAMES,
            VrMenuSpec.ACTION_TOGGLE_MONO,
            VrMenuSpec.ACTION_EXIT
    };
    private int hoverTarget = VrMenuSpec.ACTION_NONE;
    private boolean pointerVisible = false;
    private final float[] pointerNdc = new float[2];
    private final float[] rawPointerNdc = new float[2];
    private boolean pointerFreezeBroken = false;
    private boolean pointerVisibleLastFrame = false;
    private long lastHandSmoothingNs = 0L;

    // World-anchored UI panels, expressed in the base camera frame.
    private static final float MENU_WORLD_WIDTH = 1.30f;
    private static final float MENU_WORLD_HEIGHT = 0.325f;
    private static final float MENU_BELOW_GAZE = 0.91f;
    private static final float BROWSER_WORLD_WIDTH = 1.75f;
    private static final float BROWSER_WORLD_HEIGHT = 1.09375f;
    private static final float SETTINGS_WORLD_WIDTH = 1.35f;
    private static final float ENVIRONMENT_WORLD_WIDTH = EnvironmentSpec.WORLD_WIDTH;
    private static final float SETTINGS_WORLD_HEIGHT =
            SETTINGS_WORLD_WIDTH * SettingsSpec.HEIGHT / SettingsSpec.WIDTH;
    private static final float BROWSER_OFFSET_Y = 1.27f;
    private final float[] menuWorld = {0f, -MENU_BELOW_GAZE, -3.0f};
    private final float[] browserWorld = {0f, -MENU_BELOW_GAZE + BROWSER_OFFSET_Y, -3.0f};
    private float uiScale = 1f;
    private float uiDistance = 3f;
    private float uiOffsetX;
    private float uiOffsetY;
    private float eyeVerticalOffsetMeters;
    private boolean swapEyes;
    private float screenConvergence;
    private float windowScale = 1f;
    private float menuWorldWidth = MENU_WORLD_WIDTH;
    private float menuWorldHeight = MENU_WORLD_HEIGHT;
    private float browserWorldWidth = BROWSER_WORLD_WIDTH;
    private float browserWorldHeight = BROWSER_WORLD_HEIGHT;
    private float browserYaw = 0f;
    private float settingsWorldWidth = SETTINGS_WORLD_WIDTH;
    private float settingsWorldHeight = SETTINGS_WORLD_HEIGHT;
    private float gamesWorldWidth = GamesSpec.GAME_WORLD_WIDTH;
    private float gamesWorldHeight = GamesSpec.GAME_WORLD_HEIGHT;
    private float environmentWorldWidth = ENVIRONMENT_WORLD_WIDTH;
    private float environmentWorldHeight = EnvironmentSpec.WORLD_HEIGHT;
    private float wallWorldWidth = DrawingSpec.WALL_WORLD_WIDTH;
    private float wallWorldHeight = DrawingSpec.WALL_WORLD_HEIGHT;
    private float browserOffsetY = BROWSER_OFFSET_Y;
    private final float[] centralMenuRect = new float[4];
    private final float[] centralBrowserRect = new float[4];
    private final float[] centralSettingsRect = new float[4];
    private final float[] centralGamesRect = new float[4];
    private final float[] centralEnvironmentRect = new float[4];
    private final float[] centralDrawingRect = new float[4];
    private final float[] drawingWallCenter = {
            DrawingSpec.WALL_CENTER[0], DrawingSpec.WALL_CENTER[1], DrawingSpec.WALL_CENTER[2]
    };
    private boolean drawingWallNeedsCenter = false;
    private boolean centralMenuVisible;
    private boolean centralBrowserVisible;
    private boolean browserVisible = true;
    private boolean settingsOpen = false;
    private boolean gameOpen = false;
    private boolean gamesOpen = false;
    private boolean drawingOpen = false;
    private boolean environmentOpen = false;
    private boolean menuVisible = true;
    private boolean menuGestureWasActive = false;
    private boolean environmentSliderDragging = false;
    private LabelTexture environmentPanelTexture;
    private boolean settingsOnScreen = false;
    private boolean gamesOnScreen = false;
    private boolean drawingOnScreen = false;
    private boolean environmentOnScreen = false;
    private boolean pointerOverBrowser;
    private float pointerBrowserX;
    private float pointerBrowserY;
    private final float[] pointerMenuUv = new float[2];
    private final float[] pointerBrowserUv = new float[2];
    private final float[] pointerSettingsUv = new float[2];
    private final float[] pointerGamesUv = new float[2];
    private final float[] pointerDrawingUv = new float[2];
    private final float[] pointerEnvironmentUv = new float[2];
    private boolean pointerMenuHit;
    private boolean pointerBrowserHit;
    private boolean pointerBrowserRayHit;
    private boolean pointerSettingsHit;
    private boolean pointerGamesHit;
    private boolean pointerDrawingHit;
    private boolean pointerEnvironmentHit;
    private boolean screenResizeVisible;
    private boolean screenResizeHover;
    private boolean screenResizeActive;
    private float resizeHandleVisualWorld = 0f;
    private float resizeHandleTouchWorld = 0f;
    private float resizeStartWindowScale = 1f;
    private float resizeStartWidth;
    private float resizeStartHeight;
    private final float[] resizeGrabOffset = new float[2];

    // Browser texture readback / pinch interaction state.
    private int browserTextureId = 0;
    private int browserTextureWidth = 0;
    private int browserTextureHeight = 0;
    private ByteBuffer browserUploadBuffer;
    private boolean pointerWasPinching = false;
    private boolean browserTouchActive = false;
    private float browserTouchStartX;
    private float browserTouchStartY;
    private boolean browserTouchMoved = false;
    private float lastBrowserTouchX;
    private float lastBrowserTouchY;
    private boolean menuDragging = false;
    private float dragDepth = 0f;
    private float dragOffsetX = 0f;
    private float dragOffsetY = 0f;
    private final float[] panelMvp = new float[16];

    // Current-frame hand landmarks mapped to eye NDC (both camera modes).
    private final float[][] handNdcPoints = new float[2][42];
    private final boolean[] handNdcPinch = new boolean[2];
    private final boolean[] handNdcFist = new boolean[2];
    private final boolean[] handNdcMenuGesture = new boolean[2];
    private final boolean[] handNdcMenuGestureReady = new boolean[2];
    private final float[][] climbHandCache = new float[2][42];
    private final boolean[] climbPinchCache = new boolean[2];
    private final boolean[] climbFistCache = new boolean[2];
    private final boolean[] climbMenuGestureCache = new boolean[2];
    private final boolean[] climbMenuGestureReadyCache = new boolean[2];
    private final boolean[] climbHandCachePresent = {false, false};
    private boolean climbHandGhost = false;
    private int handNdcCount = 0;
    private int handNdcIndicatorCount = 0;

    // ARCore state (GL thread only unless marked volatile).
    private int arCoreCameraProgram;
    private int arCoreCameraTextureLoc;
    private int arCoreCameraTextureId = 0;
    private boolean arCoreTextureNamesSet = false;
    private boolean arCoreUvsValid = false;
    private boolean arCoreCameraReady = false;
    private final float[] arCoreUvs = new float[8];
    private FloatBuffer arCoreQuadBuffer;
    private boolean arCoreBasePoseSet = false;
    private Anchor arCoreBaseAnchor;
    private volatile boolean arCoreSessionActive = false;
    private volatile boolean arCoreNeedsStart = false;
    private boolean arCoreProjectionValid = false;
    private boolean arCoreTracking = false;
    private boolean alignUiPending = false;
    private Frame arCoreFrame;
    private String arCoreStatus;
    private volatile boolean arCoreGeometryDirty = true;
    private int lastArCoreDisplayRotation = -1;
    private int lastArCoreDisplayWidth = -1;
    private int lastArCoreDisplayHeight = -1;
    private int arCoreHandRotation = -1;
    private long lastArCoreHandImageNs = 0L;
    private long arCoreCalibrationStartNs = 0L;
    private boolean arCoreWarningState = false;
    private final float[] arCoreHeadView = new float[16];
    private final float[] arCoreProjection = new float[16];
    private final float[] arCoreCurrentView = new float[16];
    private final float[] arCoreBaseCamToWorld = new float[16];
    private final float[] arCoreRawBaseMatrix = new float[16];

    public ArRenderer(Context context, Settings settings, HandTracker handTracker,
                      Session arCoreSession, BrowserController browserController) {
        this.context = context.getApplicationContext();
        this.settings = settings;
        this.handTracker = handTracker;
        this.browserController = browserController;
        this.arCoreSession = arCoreSession;
        this.arCoreMode = arCoreSession != null;
        this.gameRenderer = new GameRenderer(context, true);
        this.drawingController = new DrawingController(context);
        applyCalibrationFromSettings();
        resetWorkspacePosition();
        this.vrEnvironment = settings.isVrEnvironment();
        this.monoView = settings.isMonoView();
        this.handsEnabled = settings.isHandTracking() && handTracker != null;
        Matrix.setIdentityM(startCamToWorld, 0);
        Matrix.setIdentityM(cameraTexMatrix, 0);
        Matrix.setIdentityM(arCoreHeadView, 0);
        Matrix.setIdentityM(arCoreProjection, 0);
        Matrix.setIdentityM(arCoreCurrentView, 0);
        Matrix.setIdentityM(arCoreBaseCamToWorld, 0);
    }

    private void resetWorkspacePosition() {
        menuWorld[0] = uiOffsetX;
        menuWorld[1] = -MENU_BELOW_GAZE * uiScale + uiOffsetY;
        menuWorld[2] = -uiDistance;
        browserWorld[0] = uiOffsetX;
        browserWorld[1] = menuWorld[1] + browserOffsetY;
        browserWorld[2] = -uiDistance;
    }

    private void applyCalibrationFromSettings() {
        ipdMeters = settings.getIpdMm() / 1000f;
        float lens = settings.getLensPercent() / 100f;
        k1 = lens;
        k2 = lens * 0.35f;
        imageScale = settings.getScalePercent() / 100f;
        uiDistance = settings.getScreenDistanceCm() / 100f;
        uiScale = settings.getScreenSizePercent() / 100f;
        uiOffsetX = settings.getScreenOffsetXCm() / 100f;
        uiOffsetY = settings.getScreenOffsetYCm() / 100f;
        eyeVerticalOffsetMeters = settings.getEyeVerticalMm() / 1000f;
        swapEyes = settings.isSwapEyes();
        screenConvergence =
                settings.getScreenConvergencePercent() / 100f;
        windowScale = settings.getWindowScalePercent() / 100f;
        menuWorldWidth = MENU_WORLD_WIDTH * uiScale;
        menuWorldHeight = MENU_WORLD_HEIGHT * uiScale;
        browserWorldWidth = BROWSER_WORLD_WIDTH * uiScale * windowScale;
        browserWorldHeight = BROWSER_WORLD_HEIGHT * uiScale * windowScale;
        settingsWorldWidth = SETTINGS_WORLD_WIDTH * uiScale;
        settingsWorldHeight = SETTINGS_WORLD_HEIGHT * uiScale;
        gamesWorldWidth = GamesSpec.GAME_WORLD_WIDTH * uiScale;
        gamesWorldHeight = GamesSpec.GAME_WORLD_HEIGHT * uiScale;
        environmentWorldWidth = ENVIRONMENT_WORLD_WIDTH * uiScale;
        environmentWorldHeight = EnvironmentSpec.WORLD_HEIGHT * uiScale;
        wallWorldWidth = DrawingSpec.WALL_WORLD_WIDTH * uiScale;
        wallWorldHeight = DrawingSpec.WALL_WORLD_HEIGHT * uiScale;
        browserOffsetY = BROWSER_OFFSET_Y * uiScale;
    }

    public void setCameraController(CameraController controller) {
        this.cameraController = controller;
    }

    /**
     * Called from the GL thread when the in-VR menu's "Выйти" button is
     * activated. The activity is responsible for switching to the UI thread.
     */
    public void setExitAction(Runnable action) {
        this.exitAction = action;
    }

    /** Set by the activity after ARCore's Session.resume()/pause(). */
    public void setArCoreSessionActive(boolean active) {
        if (active) {
            arCoreNeedsStart = true;
        }
        this.arCoreSessionActive = active;
    }

    // ---------------------------------------------------------------------
    // Camera thread callbacks
    // ---------------------------------------------------------------------

    @Override
    public void onCameraStarted(CameraController.CameraInfo info) {
        cameraInfo = info;
        errorMessage = null;
        cameraFrameReady = false;
        cameraFrameAvailable.set(false);
        needsRecenter = true;
        handsStreamAvailable = info.handStreamEnabled && handsEnabled;
        loggedFirstFrame = false;
        updateCameraRotation();
        lastStatusBarUpdateNs = 0L;
        Log.i(TAG, "Camera started: id=" + info.cameraId
                + " preview=" + info.previewWidth + "x" + info.previewHeight
                + " fovH=" + info.sensorFovHDeg
                + " sensorOrientation=" + info.sensorOrientation
                + " hands=" + info.handStreamEnabled);
    }

    @Override
    public void onCameraError(String message) {
        errorMessage = message;
        cameraFrameReady = false;
        Log.w(TAG, "Camera error: " + message);
    }

    // ---------------------------------------------------------------------
    // Calls from the activity
    // ---------------------------------------------------------------------

    public void setSensorRotation(float[] rowMajor3x3) {
        if (rowMajor3x3 == null || rowMajor3x3.length < 9) {
            return;
        }
        sensorR = rowMajor3x3.clone();
        hasSensorRotation = true;
    }

    public void setDisplayRotation(int degrees) {
        int normalized = OrientationHelper.normalizeDegrees(degrees);
        if (normalized != displayRotationDeg) {
            displayRotationDeg = normalized;
            if (arCoreMode) {
                arCoreGeometryDirty = true;
            }
        }
        updateCameraRotation();
    }

    private synchronized void updateCameraRotation() {
        if (arCoreMode) {
            return;
        }
        CameraController.CameraInfo info = cameraInfo;
        if (info == null) {
            return;
        }
        int setting = settings.getCameraRotation();
        int rotation = setting < 0
                ? OrientationHelper.autoCameraRotation(info.sensorOrientation, displayRotationDeg)
                : setting;
        rotation = OrientationHelper.normalizeDegrees(rotation);
        cameraRotation = rotation;
        if (handTracker != null) {
            handTracker.setCameraRotation(rotation);
        }
    }

    /**
     * The AR scene is rendered into a centred viewport whose aspect ratio is
     * the camera image aspect ratio. This keeps the full camera frame visible
     * (letterboxed instead of cropped) and gives the virtual world the same
     * field of view as the real camera.
     */
    private void updateSceneGeometry(float desiredAspect) {
        if (eyeWidth <= 0 || eyeHeight <= 0 || desiredAspect <= 0.01f) {
            return;
        }
        float eyeAspect = eyeWidth / (float) eyeHeight;
        if (desiredAspect >= eyeAspect) {
            sceneWidth = eyeWidth;
            sceneHeight = Math.max(1, Math.round(eyeWidth / desiredAspect));
            sceneOffsetX = 0;
            sceneOffsetY = (eyeHeight - sceneHeight) / 2;
        } else {
            sceneHeight = eyeHeight;
            sceneWidth = Math.max(1, Math.round(eyeHeight * desiredAspect));
            sceneOffsetX = (eyeWidth - sceneWidth) / 2;
            sceneOffsetY = 0;
        }
        sceneAspect = sceneWidth / (float) sceneHeight;
    }

    private float camera2DisplayAspect() {
        CameraController.CameraInfo info = cameraInfo;
        if (info == null || info.previewHeight <= 0) {
            return 0f;
        }
        float rawAspect = info.previewWidth / (float) info.previewHeight;
        int rotationQuarter = ((cameraRotation / 90) % 4 + 4) % 4;
        boolean swapped = rotationQuarter == 1 || rotationQuarter == 3;
        return swapped ? 1f / rawAspect : rawAspect;
    }

    /** Called on the GL thread via queueEvent. */
    public void toggleBrowser() {
        if (browserController == null) {
            return;
        }
        browserVisible = !browserVisible;
        if (!browserVisible) {
            cancelBrowserTouch();
        }
    }

    /** Called on the GL thread via queueEvent. */
    public void requestRecenter() {
        recenterRequested = true;
    }

    /** Start the camera on the GL thread. */
    public void startCameraIfNeeded() {
        if (arCoreMode) {
            return;
        }
        if (!glInitialized || cameraActive || cameraController == null) {
            return;
        }
        try {
            int[] textures = new int[1];
            GLES20.glGenTextures(1, textures, 0);
            cameraTextureId = textures[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0);

            cameraSurfaceTexture = new SurfaceTexture(cameraTextureId);
            cameraSurfaceTexture.setOnFrameAvailableListener(
                    surfaceTexture -> cameraFrameAvailable.set(true));
            cameraFrameAvailable.set(false);
            cameraFrameReady = false;
            errorMessage = null;
            needsRecenter = true;
            cameraActive = true;
            cameraController.start(cameraSurfaceTexture);
        } catch (Throwable t) {
            cameraActive = false;
            errorMessage = context.getString(R.string.camera_error_open);
            Log.e(TAG, "Failed to create camera texture/surface", t);
        }
    }

    /** Stop the camera on the GL thread. */
    public void stopCamera() {
        if (arCoreMode) {
            arCoreFrame = null;
            pointerVisible = false;
            pointerVisibleLastFrame = false;
            pointerFreezeBroken = false;
            handSmoothing.reset();
            lastHandSmoothingNs = 0L;
            climbHandCachePresent[0] = false;
            climbHandCachePresent[1] = false;
            climbHandGhost = false;
            hoverTarget = VrMenuSpec.ACTION_NONE;
            menuDragging = false;
            screenResizeActive = false;
            pointerWasPinching = false;
            cancelBrowserTouch();
            return;
        }
        if (cameraController != null) {
            cameraController.close();
        }
        if (cameraSurfaceTexture != null) {
            try {
                cameraSurfaceTexture.setOnFrameAvailableListener(null);
                cameraSurfaceTexture.release();
            } catch (Throwable t) {
                Log.w(TAG, "SurfaceTexture release failed", t);
            }
            cameraSurfaceTexture = null;
        }
        if (cameraTextureId != 0) {
            GLES20.glDeleteTextures(1, new int[]{cameraTextureId}, 0);
            cameraTextureId = 0;
        }
        cameraActive = false;
        cameraFrameReady = false;
        cameraFrameAvailable.set(false);
        pointerVisible = false;
        pointerVisibleLastFrame = false;
        pointerFreezeBroken = false;
        handSmoothing.reset();
        lastHandSmoothingNs = 0L;
        climbHandCachePresent[0] = false;
        climbHandCachePresent[1] = false;
        climbHandGhost = false;
        hoverTarget = VrMenuSpec.ACTION_NONE;
        menuDragging = false;
        browserYaw = 0f;
        screenResizeActive = false;
        pointerWasPinching = false;
        cancelBrowserTouch();
    }

    // ---------------------------------------------------------------------
    // GLSurfaceView.Renderer
    // ---------------------------------------------------------------------

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        // A new EGL context invalidates all previous GL object names. Always
        // start with fresh arrays instead of deleting objects from the old one.
        eyeFbos = null;
        eyeTextures = null;
        eyeDepthBuffers = null;
        cameraTextureId = 0;
        cameraSurfaceTexture = null;
        cameraActive = false;
        cameraFrameAvailable.set(false);
        cameraFrameReady = false;
        statusTexture = null;
        statusText = null;
        menuHomeTexture = null;
        settingsPanelTexture = null;
        environmentPanelTexture = null;
        arCoreWarningTexture = null;
        statusBarTexture = null;
        statusBarText = null;
        gameHudTexture = null;
        gameHudText = null;
        gamesPanelTexture = null;
        drawingBackgroundTexture = null;
        resizeGripTexture = null;
        drawingShownColor = 0;
        drawingShownEraser = false;
        lastStatusBarUpdateNs = 0L;
        lastFrameNs = 0L;
        pointerVisible = false;
        climbHandCachePresent[0] = false;
        climbHandCachePresent[1] = false;
        climbHandGhost = false;
        pointerVisibleLastFrame = false;
        pointerFreezeBroken = false;
        handSmoothing.reset();
        lastHandSmoothingNs = 0L;
        hoverTarget = VrMenuSpec.ACTION_NONE;
        handNdcCount = 0;
        arCoreCameraTextureId = 0;
        arCoreTextureNamesSet = false;
        arCoreUvsValid = false;
        arCoreFrame = null;
        arCoreHandRotation = -1;
        arCoreCalibrationStartNs = 0L;
        arCoreGeometryDirty = true;
        lastArCoreDisplayRotation = -1;
        lastArCoreDisplayWidth = -1;
        lastArCoreDisplayHeight = -1;
        browserTextureId = 0;
        browserTextureWidth = 0;
        browserTextureHeight = 0;
        browserUploadBuffer = null;
        pointerWasPinching = false;
        browserTouchActive = false;
        menuDragging = false;
        browserYaw = 0f;
        settingsOpen = false;
        gameOpen = false;
        gamesOpen = false;
        drawingOpen = false;
        environmentOpen = false;
        environmentSliderDragging = false;
        environmentOnScreen = false;
        pointerEnvironmentHit = false;
        menuGestureWasActive = false;
        settingsOnScreen = false;
        gamesOnScreen = false;
        drawingOnScreen = false;
        pointerOverBrowser = false;
        screenResizeVisible = false;
        screenResizeHover = false;
        screenResizeVisible = false;
        screenResizeHover = false;
        screenResizeActive = false;

        buildPrograms();
        try {
            gameRenderer.init();
        } catch (Throwable t) {
            Log.e(TAG, "Could not initialize game renderer", t);
        }
        try {
            gameRenderer.setEnvironmentMap(settings.getEnvironmentMap());
        } catch (Throwable t) {
            Log.w(TAG, "Could not select the VR environment map", t);
        }
        try {
            drawingController.init();
        } catch (Throwable t) {
            Log.e(TAG, "Could not initialize drawing app", t);
        }
        buildMenuTextures();
        glInitialized = true;
        startCameraIfNeeded();
    }

    private void buildMenuTextures() {
        try {
            menuHomeTexture = LabelTexture.createDock(context,
                    new String[]{
                            context.getString(R.string.vr_menu_browser),
                            context.getString(R.string.vr_menu_settings_short),
                            context.getString(R.string.vr_menu_help),
                            context.getString(R.string.vr_menu_center),
                            "AR/VR",
                            context.getString(R.string.vr_menu_environment_short),
                            context.getString(R.string.vr_menu_game_short),
                            context.getString(R.string.vr_menu_single_view),
                            context.getString(R.string.vr_menu_exit)
                    });
            arCoreWarningTexture = LabelTexture.createHint(context,
                    context.getString(R.string.arcore_status_tracking_lost));
            drawingShownColor = drawingController.getColorIndex();
            drawingShownEraser = drawingController.isEraser();
            drawingBackgroundTexture = LabelTexture.createDrawingBackground(
                    context, drawingShownColor, drawingShownEraser);
            resizeGripTexture = LabelTexture.createResizeGrip();
        } catch (Throwable t) {
            Log.w(TAG, "Could not create in-VR menu textures", t);
            menuHomeTexture = null;
            arCoreWarningTexture = null;
            drawingBackgroundTexture = null;
            resizeGripTexture = null;
        }
    }

    private void buildPrograms() {
        cameraProgram = GlUtil.createProgram(CAMERA_VS, CAMERA_FS,
                new String[]{"aPosition", "aUv"}, new int[]{0, 1});
        cameraTextureLoc = GlUtil.uniform(cameraProgram, "uTexture");
        cameraTexMatrixLoc = GlUtil.uniform(cameraProgram, "uTexMatrix");
        cameraCropLoc = GlUtil.uniform(cameraProgram, "uCropScale");
        cameraRotationLoc = GlUtil.uniform(cameraProgram, "uRotation");

        arCoreCameraProgram = 0;
        if (arCoreMode) {
            try {
                arCoreCameraProgram = GlUtil.createProgram(CAMERA_VS, ARCORE_BG_FS,
                        new String[]{"aPosition", "aUv"}, new int[]{0, 1});
                arCoreCameraTextureLoc = GlUtil.uniform(arCoreCameraProgram, "uTexture");
            } catch (Throwable t) {
                arCoreCameraProgram = 0;
                Log.e(TAG, "ARCore background shader failed", t);
            }
        }

        distortionProgram = GlUtil.createProgram(FULLSCREEN_VS, DISTORTION_FS,
                new String[]{"aPosition", "aUv"}, new int[]{0, 1});
        distortionTextureLoc = GlUtil.uniform(distortionProgram, "uTexture");
        distortionAspectLoc = GlUtil.uniform(distortionProgram, "uAspect");
        distortionK1Loc = GlUtil.uniform(distortionProgram, "uK1");
        distortionK2Loc = GlUtil.uniform(distortionProgram, "uK2");
        distortionScaleLoc = GlUtil.uniform(distortionProgram, "uScale");
        distortionEyeShiftLoc = GlUtil.uniform(distortionProgram, "uEyeShift");

        hudTextureProgram = GlUtil.createProgram(FULLSCREEN_VS, HUD_TEXTURE_FS,
                new String[]{"aPosition", "aUv"}, new int[]{0, 1});
        hudTextureLoc = GlUtil.uniform(hudTextureProgram, "uTexture");

        handProgram = GlUtil.createProgram(HAND_VS, HAND_FS,
                new String[]{"aPosition"}, new int[]{0});
        handColorLoc = GlUtil.uniform(handProgram, "uColor");

        panelTextureProgram = GlUtil.createProgram(PANEL_VS, PANEL_TEXTURE_FS,
                new String[]{"aPosition", "aUv"}, new int[]{0, 1});
        panelTextureMvpLoc = GlUtil.uniform(panelTextureProgram, "uMvp");
        panelTextureLoc = GlUtil.uniform(panelTextureProgram, "uTexture");
        panelColorProgram = GlUtil.createProgram(PANEL_VS, PANEL_COLOR_FS,
                new String[]{"aPosition", "aUv"}, new int[]{0, 1});
        panelColorMvpLoc = GlUtil.uniform(panelColorProgram, "uMvp");
        panelColorLoc = GlUtil.uniform(panelColorProgram, "uColor");

        vrEnvProgram = 0;
        try {
            vrEnvProgram = GlUtil.createProgram(FULLSCREEN_VS, VR_ENV_FS,
                    new String[]{"aPosition", "aUv"}, new int[]{0, 1});
            vrEnvInvProjLoc = GlUtil.uniform(vrEnvProgram, "uInvProj");
            vrEnvInvViewLoc = GlUtil.uniform(vrEnvProgram, "uInvView");
        } catch (Throwable t) {
            Log.e(TAG, "VR environment shader failed", t);
            vrEnvProgram = 0;
        }

        quadBuffer = ByteBuffer.allocateDirect(4 * 4 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        quadBuffer.put(new float[]{
                -1f, -1f, 0f, 0f,
                1f, -1f, 1f, 0f,
                -1f, 1f, 0f, 1f,
                1f, 1f, 1f, 1f
        });
        quadBuffer.position(0);

        arCoreQuadBuffer = ByteBuffer.allocateDirect(4 * 4 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        arCoreQuadBuffer.put(new float[]{
                -1f, -1f, 0f, 0f,
                1f, -1f, 1f, 0f,
                -1f, 1f, 0f, 1f,
                1f, 1f, 1f, 1f
        });
        arCoreQuadBuffer.position(0);

        hudQuadBuffer = ByteBuffer.allocateDirect(4 * 4 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        handVertexBuffer = ByteBuffer.allocateDirect(512 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        panelQuadBuffer = ByteBuffer.allocateDirect(4 * 5 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        if (width < 2 || height < 2) {
            return;
        }
        screenWidth = width;
        screenHeight = height;
        eyeWidth = monoView ? width : width / 2;
        eyeHeight = height;
        createFramebuffers();
    }

    private void createFramebuffers() {
        releaseFramebuffers();
        eyeFbos = new int[2];
        eyeTextures = new int[2];
        eyeDepthBuffers = new int[2];
        GLES20.glGenFramebuffers(2, eyeFbos, 0);
        GLES20.glGenTextures(2, eyeTextures, 0);
        GLES20.glGenRenderbuffers(2, eyeDepthBuffers, 0);

        for (int eye = 0; eye < 2; eye++) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, eyeTextures[eye]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                    GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER,
                    GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S,
                    GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T,
                    GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
                    eyeWidth, eyeHeight, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);

            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, eyeDepthBuffers[eye]);
            GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER,
                    GLES20.GL_DEPTH_COMPONENT16, eyeWidth, eyeHeight);

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, eyeFbos[eye]);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER,
                    GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, eyeTextures[eye], 0);
            GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER,
                    GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, eyeDepthBuffers[eye]);
            int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                Log.e(TAG, "Eye framebuffer incomplete: 0x" + Integer.toHexString(status));
            }
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private void releaseFramebuffers() {
        if (eyeFbos != null) {
            GLES20.glDeleteFramebuffers(2, eyeFbos, 0);
            eyeFbos = null;
        }
        if (eyeTextures != null) {
            GLES20.glDeleteTextures(2, eyeTextures, 0);
            eyeTextures = null;
        }
        if (eyeDepthBuffers != null) {
            GLES20.glDeleteRenderbuffers(2, eyeDepthBuffers, 0);
            eyeDepthBuffers = null;
        }
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        if (!glInitialized || eyeWidth <= 0 || eyeHeight <= 0 || eyeFbos == null) {
            return;
        }
        long nowNs = System.nanoTime();
        float dtSeconds = lastFrameNs == 0L
                ? 1f / 30f
                : (nowNs - lastFrameNs) / 1_000_000_000f;
        lastFrameNs = nowNs;

        final float eyeAspect = eyeWidth / (float) eyeHeight;
        if (arCoreMode) {
            updateSceneGeometry(isFullVrScene() || monoView
                    ? eyeAspect : arCoreCameraAspect);
        }
        float fovYDeg = 60f;
        float cropX = 1f;
        float cropY = 1f;
        // Rotation of the upright camera image in the current display frame.
        int rotationQuarter = 0;
        // The SurfaceTexture matrix already maps the raw camera buffer to the
        // device's natural orientation (sensor orientation). Only the
        // difference between the requested display orientation and the sensor
        // orientation has to be applied by our shader.
        previewRotationQuarter = 0;
        final float[] headView = new float[16];
        final boolean ready;

        if (arCoreMode) {
            ready = updateArCoreFrame(nowNs);
            resetGlStateAfterArCore();
            System.arraycopy(arCoreHeadView, 0, headView, 0, 16);
        } else {
            if (cameraActive && cameraSurfaceTexture != null && errorMessage == null
                    && cameraFrameAvailable.getAndSet(false)) {
                try {
                    cameraSurfaceTexture.updateTexImage();
                    cameraSurfaceTexture.getTransformMatrix(cameraTexMatrix);
                    cameraFrameReady = true;
                } catch (Throwable t) {
                    Log.w(TAG, "updateTexImage failed", t);
                }
            }

            float[] currentCamToWorld = new float[16];
            if (hasSensorRotation) {
                OrientationHelper.cameraToWorld(sensorR, displayRotationDeg, currentCamToWorld);
            } else {
                Matrix.setIdentityM(currentCamToWorld, 0);
            }
            if (needsRecenter && hasSensorRotation) {
                OrientationHelper.gravityAlignedYaw(
                        currentCamToWorld, 0f, 0f, 1f, startCamToWorld);
                needsRecenter = false;
                alignUiPending = true;
            }
            if (recenterRequested) {
                if (hasSensorRotation) {
                    OrientationHelper.gravityAlignedYaw(
                            currentCamToWorld, 0f, 0f, 1f, startCamToWorld);
                }
                recenterRequested = false;
                alignUiPending = true;
            }
            OrientationHelper.relativeView(currentCamToWorld, startCamToWorld, headView);

            ready = cameraFrameReady && cameraInfo != null && errorMessage == null
                    && cameraActive;
            CameraController.CameraInfo info = cameraInfo;

            if (ready) {
                int rotation = cameraRotation;
                rotationQuarter = ((rotation / 90) % 4 + 4) % 4;
                // Safety net: most devices let SurfaceTexture handle the
                // sensor quarter-turn (the matrix is off-diagonal in that
                // case). If a vendor camera only flips the buffer, we rotate
                // it ourselves so the preview and the MediaPipe landmarks stay
                // aligned.
                boolean textureHandlesSensorTurn =
                        textureHandlesSensorTurn(cameraTexMatrix, info.sensorOrientation);
                int handledByTexture = textureHandlesSensorTurn ? info.sensorOrientation : 0;
                int relative = OrientationHelper.normalizeDegrees(rotation - handledByTexture);
                previewRotationQuarter = ((relative / 90) % 4 + 4) % 4;
                float rawAspect = info.previewWidth / (float) info.previewHeight;
                float fovH = info.sensorFovHDeg;
                double tanHalfH = Math.tan(Math.toRadians(fovH * 0.5));
                float fovV = (float) Math.toDegrees(2.0 * Math.atan(tanHalfH / rawAspect));
                boolean swapped = rotationQuarter == 1 || rotationQuarter == 3;
                float displayAspect = swapped ? 1f / rawAspect : rawAspect;
                float fovHDisplay = swapped ? fovV : fovH;
                float fovVDisplay = swapped ? fovH : fovV;

                if (isFullVrScene() || monoView) {
                    // Virtual environment does not show the camera; keep the
                    // previous full-screen projection.
                    if (eyeAspect < displayAspect) {
                        cropX = eyeAspect / displayAspect;
                        cropY = 1f;
                        fovYDeg = fovVDisplay;
                    } else {
                        cropX = 1f;
                        cropY = displayAspect / eyeAspect;
                        fovYDeg = (float) Math.toDegrees(2.0 * Math.atan(
                                Math.tan(Math.toRadians(fovHDisplay * 0.5)) / eyeAspect));
                    }
                } else {
                    // Show the complete camera image. The eye viewport is
                    // letterboxed to the camera aspect ratio above.
                    cropX = 1f;
                    cropY = 1f;
                    fovYDeg = fovVDisplay;
                }
                if (!loggedFirstFrame) {
                    loggedFirstFrame = true;
                    Log.i(TAG, "First camera frame: rotation=" + rotation
                            + " sensorOrientation=" + info.sensorOrientation
                            + " displayRotation=" + displayRotationDeg
                            + " previewShaderRotation=" + (previewRotationQuarter * 90)
                            + " surfaceTextureHandlesSensorTurn=" + textureHandlesSensorTurn
                            + " surfaceTextureMatrix=" + Arrays.toString(cameraTexMatrix));
                }
            }
        }

        if (!arCoreMode) {
            float cameraAspect = camera2DisplayAspect();
            updateSceneGeometry(isFullVrScene() || monoView || cameraAspect <= 0.01f
                    ? eyeAspect : cameraAspect);
        }

        if (alignUiPending) {
            alignUiPending = false;
            alignWorkspaceToGaze(headView);
            if (drawingOpen) {
                drawingWallNeedsCenter = true;
            }
        }
        if (drawingOpen && drawingWallNeedsCenter) {
            drawingWallNeedsCenter = false;
            alignWallToGaze(headView);
        }
        if (ready) {
            updateBrowserYaw(headView, dtSeconds);
        }

        HandTracker.Snapshot snapshot = handTracker == null ? null : handTracker.getLatest();
        final boolean handSnapshotFresh = snapshot != null
                && SystemClock.uptimeMillis() - snapshot.timestampMs < 600L;
        final boolean handsUi = ready && handsEnabled && handTracker != null
                && handTracker.isReady()
                && (arCoreMode ? arCoreTracking
                : (cameraInfo != null && cameraInfo.handStreamEnabled));
        final boolean climbGame = gameOpen && gameRenderer.isClimbMode();

        boolean menuGestureNow = false;
        if (handsUi && handSnapshotFresh && snapshot != null
                && snapshot.hands != null) {
            for (HandTracker.Hand hand : snapshot.hands) {
                if (hand != null && hand.menuGesture) {
                    menuGestureNow = true;
                    break;
                }
            }
        }
        if (menuGestureNow && !menuGestureWasActive) {
            toggleMenuVisibility();
        }
        menuGestureWasActive = menuGestureNow;

        if (ready) {
            if (handsUi && handSnapshotFresh) {
                if (arCoreMode) {
                    buildHandNdcFromArCore(snapshot, arCoreFrame);
                } else {
                    buildHandNdcFromCamera2(snapshot, cropX, cropY);
                }
            } else {
                handNdcCount = 0;
            }
        } else {
            handNdcCount = 0;
        }
        if (handNdcCount > 0) {
            float dt = lastHandSmoothingNs == 0L
                    ? 1f / 30f
                    : (nowNs - lastHandSmoothingNs) / 1_000_000_000f;
            handSmoothing.filter(handNdcCount, handNdcPoints, dt,
                    HAND_SMOOTH_MIN_CUTOFF, HAND_SMOOTH_BETA, HAND_SMOOTH_D_CUTOFF);
            lastHandSmoothingNs = nowNs;
        } else {
            handSmoothing.reset();
            lastHandSmoothingNs = 0L;
        }

        if (climbGame) {
            final int liveCount = handNdcCount;
            int[] liveSlot = {-1, -1};
            if (liveCount == 2) {
                boolean c0 = climbHandCachePresent[0];
                boolean c1 = climbHandCachePresent[1];
                if (c0 && c1) {
                    float direct = wristDistance(handNdcPoints[0], climbHandCache[0])
                            + wristDistance(handNdcPoints[1], climbHandCache[1]);
                    float swap = wristDistance(handNdcPoints[0], climbHandCache[1])
                            + wristDistance(handNdcPoints[1], climbHandCache[0]);
                    if (direct <= swap) {
                        liveSlot[0] = 0;
                        liveSlot[1] = 1;
                    } else {
                        liveSlot[0] = 1;
                        liveSlot[1] = 0;
                    }
                } else if (c0) {
                    if (wristDistance(handNdcPoints[0], climbHandCache[0])
                            <= wristDistance(handNdcPoints[1], climbHandCache[0])) {
                        liveSlot[0] = 0;
                        liveSlot[1] = 1;
                    } else {
                        liveSlot[0] = 1;
                        liveSlot[1] = 0;
                    }
                } else if (c1) {
                    if (wristDistance(handNdcPoints[0], climbHandCache[1])
                            <= wristDistance(handNdcPoints[1], climbHandCache[1])) {
                        liveSlot[0] = 1;
                        liveSlot[1] = 0;
                    } else {
                        liveSlot[0] = 0;
                        liveSlot[1] = 1;
                    }
                } else {
                    liveSlot[0] = 0;
                    liveSlot[1] = 1;
                }
            } else if (liveCount == 1) {
                if (climbHandCachePresent[0] && climbHandCachePresent[1]) {
                    liveSlot[0] = wristDistance(handNdcPoints[0], climbHandCache[0])
                            <= wristDistance(handNdcPoints[0], climbHandCache[1])
                            ? 0 : 1;
                } else if (climbHandCachePresent[0]) {
                    liveSlot[0] = 0;
                } else if (climbHandCachePresent[1]) {
                    liveSlot[0] = 1;
                } else {
                    liveSlot[0] = 0;
                }
            }

            boolean[] updated = {false, false};
            for (int h = 0; h < liveCount; h++) {
                int slot = liveSlot[h];
                if (slot < 0) {
                    continue;
                }
                System.arraycopy(handNdcPoints[h], 0, climbHandCache[slot], 0,
                        handNdcPoints[h].length);
                climbPinchCache[slot] = handNdcPinch[h];
                climbFistCache[slot] = handNdcFist[h];
                climbMenuGestureCache[slot] = handNdcMenuGesture[h];
                climbMenuGestureReadyCache[slot] = handNdcMenuGestureReady[h];
                climbHandCachePresent[slot] = true;
                updated[slot] = true;
            }

            handNdcCount = 0;
            climbHandGhost = false;
            for (int slot = 0; slot < 2; slot++) {
                if (!climbHandCachePresent[slot]) {
                    continue;
                }
                System.arraycopy(climbHandCache[slot], 0, handNdcPoints[handNdcCount], 0,
                        climbHandCache[slot].length);
                handNdcPinch[handNdcCount] = climbPinchCache[slot];
                handNdcFist[handNdcCount] = climbFistCache[slot];
                handNdcMenuGesture[handNdcCount] = climbMenuGestureCache[slot];
                handNdcMenuGestureReady[handNdcCount] =
                        climbMenuGestureReadyCache[slot];
                if (liveCount == 0 || !updated[slot]) {
                    climbHandGhost = true;
                }
                handNdcCount++;
            }
        } else {
            climbHandCachePresent[0] = false;
            climbHandCachePresent[1] = false;
            climbHandGhost = false;
        }

        // The pointer stays single-handed outside the climb, but menu-gesture
        // indicators are drawn for every tracked hand.
        handNdcIndicatorCount = handNdcCount;
        if (!climbGame && handNdcCount > 1) {
            handNdcCount = 1;
        }
        pointerVisible = ready && (handsUi || climbHandGhost) && handNdcCount > 0;

        final boolean pinchNow = ready && pointerVisible
                && handNdcCount > 0 && handNdcPinch[0];
        if (pointerVisible) {
            updateAimPointer();
            updateFrozenPointer(pinchNow);
        } else {
            pointerFreezeBroken = false;
        }
        pointerVisibleLastFrame = pointerVisible;

        float[] proj = new float[16];
        if (ready) {
            if (arCoreMode) {
                System.arraycopy(arCoreProjection, 0, proj, 0, 16);
            } else {
                Matrix.perspectiveM(proj, 0, fovYDeg, sceneAspect, 0.08f, 100f);
            }
        }

        boolean menuOnScreen = false;
        boolean browserOnScreen = false;
        int menuTarget = VrMenuSpec.ACTION_NONE;
        int settingsTarget = VrMenuSpec.ACTION_NONE;
        int gamesTarget = GamesSpec.ACTION_NONE;
        int environmentTarget = EnvironmentSpec.ACTION_NONE;
        settingsOnScreen = false;
        gamesOnScreen = false;
        drawingOnScreen = false;
        environmentOnScreen = false;
        pointerOverBrowser = false;
        screenResizeVisible = false;
        screenResizeHover = false;
        pointerMenuHit = false;
        pointerBrowserHit = false;
        pointerBrowserRayHit = false;
        pointerSettingsHit = false;
        pointerGamesHit = false;
        pointerDrawingHit = false;
        pointerEnvironmentHit = false;
        resizeHandleVisualWorld = 0f;
        resizeHandleTouchWorld = 0f;
        if (ready) {
            menuOnScreen = menuVisible && projectBillboardRect(menuWorld,
                    menuWorldWidth, menuWorldHeight, headView, proj, centralMenuRect);
            browserOnScreen = projectBillboardRect(browserWorld,
                    browserWorldWidth, browserWorldHeight, headView, proj,
                    centralBrowserRect);
            if (settingsOpen) {
                settingsOnScreen = projectBillboardRect(browserWorld,
                        settingsWorldWidth, settingsWorldHeight,
                        headView, proj, centralSettingsRect);
            }
            if (gamesOpen) {
                gamesOnScreen = projectBillboardRect(browserWorld,
                        gamesWorldWidth, gamesWorldHeight,
                        headView, proj, centralGamesRect);
            }
            if (environmentOpen) {
                environmentOnScreen = projectBillboardRect(browserWorld,
                        environmentWorldWidth, environmentWorldHeight,
                        headView, proj, centralEnvironmentRect);
            }
            if (drawingOpen) {
                drawingOnScreen = projectBillboardRect(drawingWallCenter,
                        wallWorldWidth, wallWorldHeight,
                        headView, proj, centralDrawingRect);
            }
            screenResizeVisible = browserVisible && browserController != null
                    && !settingsOpen && !gamesOpen && !gameOpen && !drawingOpen
                    && !environmentOpen
                    && browserOnScreen;
            if (screenResizeVisible) {
                float browserHeightNdc =
                        centralBrowserRect[3] - centralBrowserRect[1];
                if (browserHeightNdc > 1e-5f) {
                    resizeHandleVisualWorld = SCREEN_RESIZE_VISUAL_NDC
                            * browserWorldHeight / browserHeightNdc;
                    resizeHandleTouchWorld = SCREEN_RESIZE_TOUCH_NDC
                            * browserWorldHeight / browserHeightNdc;
                }
            }
            if (!screenResizeVisible) {
                screenResizeActive = false;
            }
            if (pointerVisible) {
                pointerMenuHit = panelUvFromNdc(pointerNdc[0], pointerNdc[1],
                        menuWorld, menuWorldWidth, menuWorldHeight,
                        headView, proj, pointerMenuUv) && uvInside(pointerMenuUv);
                pointerBrowserRayHit = panelUvFromNdcYaw(pointerNdc[0], pointerNdc[1],
                        browserWorld, browserWorldWidth, browserWorldHeight,
                        browserYaw, headView, proj, pointerBrowserUv);
                pointerBrowserHit = pointerBrowserRayHit
                        && uvInside(pointerBrowserUv);
                if (settingsOpen) {
                    pointerSettingsHit = panelUvFromNdcYaw(pointerNdc[0], pointerNdc[1],
                            browserWorld, settingsWorldWidth, settingsWorldHeight,
                            browserYaw, headView, proj, pointerSettingsUv)
                            && uvInside(pointerSettingsUv);
                }
                if (gamesOpen) {
                    pointerGamesHit = panelUvFromNdcYaw(pointerNdc[0], pointerNdc[1],
                            browserWorld, gamesWorldWidth, gamesWorldHeight,
                            browserYaw, headView, proj, pointerGamesUv)
                            && uvInside(pointerGamesUv);
                }
                if (environmentOpen) {
                    pointerEnvironmentHit = panelUvFromNdcYaw(
                            pointerNdc[0], pointerNdc[1],
                            browserWorld, environmentWorldWidth, environmentWorldHeight,
                            browserYaw, headView, proj, pointerEnvironmentUv)
                            && uvInside(pointerEnvironmentUv);
                }
                if (drawingOpen) {
                    pointerDrawingHit = panelUvFromNdc(pointerNdc[0], pointerNdc[1],
                            drawingWallCenter, wallWorldWidth, wallWorldHeight,
                            headView, proj, pointerDrawingUv)
                            && uvInside(pointerDrawingUv);
                }

                if (!settingsOpen && !gamesOpen && !drawingOpen && !environmentOpen
                        && !gameOpen && browserVisible
                        && browserController != null && browserOnScreen
                        && pointerBrowserRayHit) {
                    pointerBrowserX = clamp(pointerBrowserUv[0], 0f, 1f)
                            * BrowserController.WIDTH;
                    pointerBrowserY = clamp(pointerBrowserUv[1], 0f, 1f)
                            * BrowserController.HEIGHT;
                }

                if (screenResizeVisible && pointerBrowserHit) {
                    float uMin = 1f - resizeHandleTouchWorld
                            / browserWorldWidth;
                    float vMin = 1f - resizeHandleTouchWorld
                            / browserWorldHeight;
                    screenResizeHover = pointerBrowserUv[0] >= uMin
                            && pointerBrowserUv[0] <= 1f
                            && pointerBrowserUv[1] >= vMin
                            && pointerBrowserUv[1] <= 1f;
                }

                if (!settingsOpen && !gamesOpen && !drawingOpen && !environmentOpen
                        && !gameOpen && browserVisible
                        && browserController != null
                        && browserOnScreen && pointerBrowserHit) {
                    pointerOverBrowser = !screenResizeHover;
                }
                if (menuOnScreen) {
                    menuTarget = computeMenuTarget();
                }
                if (settingsOpen && settingsOnScreen) {
                    settingsTarget = computeSettingsTarget();
                }
                if (gamesOpen && gamesOnScreen) {
                    gamesTarget = computeGamesTarget();
                }
                if (environmentOpen && environmentOnScreen) {
                    environmentTarget = computeEnvironmentTarget();
                }
            }
        }
        int uiTarget = menuTarget;
        if (gamesOpen && gamesTarget != GamesSpec.ACTION_NONE) {
            uiTarget = gamesTarget;
        }
        if (settingsOpen && settingsTarget != VrMenuSpec.ACTION_NONE) {
            uiTarget = settingsTarget;
        }
        if (environmentOpen && environmentTarget != EnvironmentSpec.ACTION_NONE) {
            uiTarget = environmentTarget;
        }
        if (ready) {
            handlePointerPinch(pinchNow, headView, proj, uiTarget, menuOnScreen,
                    centralMenuRect, browserOnScreen);
            if (gameOpen && !environmentOpen) {
                gameRenderer.update(dtSeconds, headView, proj,
                        handNdcPoints, handNdcCount, handNdcFist);
                updateGameHud();
            }
            if (drawingOpen) {
                drawingController.uploadIfDirty();
                if (drawingController.getColorIndex() != drawingShownColor
                        || drawingController.isEraser() != drawingShownEraser) {
                    drawingShownColor = drawingController.getColorIndex();
                    drawingShownEraser = drawingController.isEraser();
                    rebuildDrawingBackground();
                }
            }
        } else {
            cancelBrowserTouch();
            menuDragging = false;
            screenResizeActive = false;
            pointerWasPinching = false;
            if (gameOpen) {
                gameRenderer.pause();
            }
            if (drawingOpen) {
                drawingController.onPinchUp();
            }
        }

        if (ready) {
            updateHoverTarget(uiTarget);
            updateStatusBar(nowNs);
            updateBrowserTexture();
        } else {
            hoverTarget = VrMenuSpec.ACTION_NONE;
        }

        if (!ready) {
            updateStatusTexture();
        }

        int eyeRenderCount = monoView ? 1 : 2;
        for (int eye = 0; eye < eyeRenderCount; eye++) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, eyeFbos[eye]);
            GLES20.glViewport(0, 0, eyeWidth, eyeHeight);
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glDepthMask(true);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

            if (ready) {
                GLES20.glViewport(sceneOffsetX, sceneOffsetY,
                        sceneWidth, sceneHeight);
                float[] eyeView = new float[16];
                System.arraycopy(headView, 0, eyeView, 0, 16);
                int eyeSide = swapEyes ? 1 - eye : eye;
                float eyeOffset = monoView ? 0f
                        : (eyeSide == 0 ? 0.5f : -0.5f) * ipdMeters;
                // Apply eye separation in the current camera frame. Offsetting
                // along the gravity-aligned base X introduces vertical parallax
                // when the head is rolled inside the viewer, which feels like a
                // doubled image. View-space X follows the eyes at every angle.
                eyeView[12] += eyeOffset;
                if (!monoView && eyeVerticalOffsetMeters != 0f) {
                    eyeView[13] += (eyeSide == 0 ? 0.5f : -0.5f)
                            * eyeVerticalOffsetMeters;
                }

                if (isFullVrScene()) {
                    if (gameRenderer != null && gameRenderer.isEnvironmentReady()) {
                        gameRenderer.drawEnvironmentSky(eyeView, proj);
                    } else {
                        drawVrEnvironment(eyeView, proj);
                    }
                } else if (arCoreMode) {
                    drawArCoreBackground();
                } else {
                    drawCameraBackground(cropX, cropY, previewRotationQuarter);
                }
                int backgroundDim = (int) clamp(
                        settings.getBackgroundDimPercent(), 0, 100);
                if (backgroundDim > 0) {
                    drawFlatRect(-1f, -1f, 1f, 1f, 0f, 0f, 0f,
                            backgroundDim / 100f);
                }
                GLES20.glDisable(GLES20.GL_BLEND);
                GLES20.glEnable(GLES20.GL_DEPTH_TEST);
                GLES20.glDepthMask(true);

                if (gameOpen) {
                    gameRenderer.draw(eyeView, proj, headView);
                }

                if (settingsOpen) {
                    drawSettingsPanel(eyeView, proj);
                } else if (gamesOpen) {
                    drawGamesPanel(eyeView, proj);
                } else if (environmentOpen) {
                    drawEnvironmentPanel(eyeView, proj);
                } else if (drawingOpen) {
                    drawDrawingPanel(eyeView, proj);
                } else if (!gameOpen) {
                    drawBrowserPanel(eyeView, proj);
                    if (screenResizeVisible) {
                        drawResizeGrip(eyeView, proj);
                    }
                }
                if (menuVisible) {
                    drawMenuPanel(eyeView, proj);
                }

                boolean showGamePointer = !(gameOpen || drawingOpen)
                        || hoverTarget != VrMenuSpec.ACTION_NONE || menuDragging
                        || environmentOpen;
                if ((handsUi || climbHandGhost) && handNdcCount > 0) {
                    drawHandsNdc();
                    if (showGamePointer) {
                        drawPointerBeam();
                    }
                }
                if (arCoreMode && arCoreWarningState && arCoreWarningTexture != null) {
                    drawHudLabel(arCoreWarningTexture, 0f, 0.86f, 0.9f, sceneAspect);
                }
                drawStatusBar(sceneAspect);
                if (gameOpen && !environmentOpen && gameHudTexture != null) {
                    drawHudLabel(gameHudTexture, -0.60f, 0.85f, 0.78f, sceneAspect);
                }
                if (showGamePointer) {
                    drawPointerHud();
                }
            } else {
                GLES20.glViewport(sceneOffsetX, sceneOffsetY,
                        sceneWidth, sceneHeight);
                if (arCoreMode && arCoreCameraReady && !isFullVrScene()) {
                    drawArCoreBackground();
                }
                GLES20.glViewport(0, 0, eyeWidth, eyeHeight);
                drawStatusOverlay();
            }
        }

        presentDistortion();
    }

    private void ensureArCoreCameraTexture() {
        if (arCoreCameraTextureId != 0) {
            return;
        }
        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        arCoreCameraTextureId = textures[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, arCoreCameraTextureId);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0);
        arCoreTextureNamesSet = false;
    }

    private String arCoreTrackingMessage(Camera camera) {
        TrackingFailureReason reason = camera.getTrackingFailureReason();
        if (reason == TrackingFailureReason.INSUFFICIENT_LIGHT) {
            return context.getString(R.string.arcore_status_low_light);
        }
        if (reason == TrackingFailureReason.EXCESSIVE_MOTION) {
            return context.getString(R.string.arcore_status_fast_motion);
        }
        if (reason == TrackingFailureReason.INSUFFICIENT_FEATURES) {
            return context.getString(R.string.arcore_status_no_features);
        }
        return context.getString(R.string.arcore_status_searching);
    }

    private int computeArCoreHandRotation(Frame frame, Camera camera) {
        try {
            int[] dims = camera.getImageIntrinsics().getImageDimensions();
            if (dims == null || dims.length < 2 || dims[0] <= 0 || dims[1] <= 0) {
                return -1;
            }
            float w = dims[0];
            float h = dims[1];
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float offset = Math.min(w, h) * 0.25f;
            float[] src = {cx, cy, cx, cy - offset};
            float[] dst = new float[4];
            frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS, src,
                    Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, dst);
            float vx = dst[2] - dst[0];
            float vy = dst[3] - dst[1];
            double angle = Math.toDegrees(Math.atan2(vx, vy));
            int rotation = (int) Math.round(-angle / 90.0) * 90;
            return OrientationHelper.normalizeDegrees(rotation);
        } catch (Throwable t) {
            Log.w(TAG, "Could not determine ARCore image rotation", t);
            return -1;
        }
    }

    /**
     * Updates ARCore, maps the world around the base pose, and submits a CPU
     * camera image to MediaPipe. Returns true once a camera frame and a valid
     * pose exist.
     */
    private boolean updateArCoreFrame(long nowNs) {
        if (eyeWidth <= 0 || eyeHeight <= 0) {
            return false;
        }
        arCoreCameraReady = false;
        if (!arCoreSessionActive) {
            arCoreStatus = context.getString(R.string.arcore_status_initializing);
            return false;
        }
        if (arCoreNeedsStart) {
            arCoreNeedsStart = false;
            // Re-register the camera texture and display geometry after a
            // pause/resume cycle, even if the EGL context survived.
            arCoreTextureNamesSet = false;
            arCoreGeometryDirty = true;
            arCoreUvsValid = false;
            arCoreHandRotation = -1;
        }
        if (arCoreCameraProgram == 0) {
            arCoreStatus = context.getString(R.string.arcore_status_error);
            return false;
        }
        ensureArCoreCameraTexture();
        if (!arCoreTextureNamesSet) {
            try {
                arCoreSession.setCameraTextureNames(new int[]{arCoreCameraTextureId});
                arCoreTextureNamesSet = true;
            } catch (Throwable t) {
                arCoreStatus = context.getString(R.string.arcore_status_error);
                Log.w(TAG, "ARCore setCameraTextureNames failed", t);
                return false;
            }
        }

        int rotationConstant = ((displayRotationDeg / 90) & 3);
        if (arCoreGeometryDirty || lastArCoreDisplayWidth != sceneWidth
                || lastArCoreDisplayHeight != sceneHeight
                || lastArCoreDisplayRotation != rotationConstant) {
            try {
                arCoreSession.setDisplayGeometry(rotationConstant, sceneWidth, sceneHeight);
            } catch (Throwable t) {
                Log.w(TAG, "ARCore setDisplayGeometry failed", t);
            }
            lastArCoreDisplayWidth = sceneWidth;
            lastArCoreDisplayHeight = sceneHeight;
            lastArCoreDisplayRotation = rotationConstant;
            arCoreGeometryDirty = false;
            arCoreUvsValid = false;
            arCoreHandRotation = -1;
            arCoreWarningState = true;
        }

        Frame frame;
        try {
            frame = arCoreSession.update();
        } catch (CameraNotAvailableException | RuntimeException e) {
            arCoreFrame = null;
            arCoreStatus = context.getString(R.string.arcore_status_error);
            Log.w(TAG, "ARCore update failed", e);
            return false;
        } catch (Throwable t) {
            arCoreFrame = null;
            arCoreStatus = context.getString(R.string.arcore_status_error);
            Log.w(TAG, "ARCore update failed", t);
            return false;
        }
        arCoreFrame = frame;
        if (frame.getTimestamp() == 0) {
            arCoreStatus = context.getString(R.string.arcore_status_initializing);
            return false;
        }

        if (!arCoreUvsValid || frame.hasDisplayGeometryChanged()) {
            try {
                frame.transformCoordinates2d(
                        Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                        AR_CORE_QUAD_NDC,
                        Coordinates2d.TEXTURE_NORMALIZED,
                        arCoreUvs);
                arCoreUvsValid = true;
            } catch (Throwable t) {
                arCoreStatus = context.getString(R.string.arcore_status_error);
                Log.w(TAG, "ARCore background UV transform failed", t);
                return false;
            }
        }
        arCoreCameraReady = true;

        Camera camera = frame.getCamera();
        updateArCoreCameraAspect(camera);
        arCoreTracking = camera.getTrackingState() == TrackingState.TRACKING;
        if (arCoreTracking) {
            if (!arCoreBasePoseSet) {
                long now = System.nanoTime();
                if (arCoreCalibrationStartNs == 0L) {
                    arCoreCalibrationStartNs = now;
                }
                if (now - arCoreCalibrationStartNs < AR_CORE_CALIBRATION_NS) {
                    arCoreStatus = context.getString(R.string.arcore_status_calibrating);
                    return false;
                }
            }
            // Use the display-oriented (virtual) camera pose here, because the
            // render view comes from Camera.getViewMatrix(). Camera.getPose()
            // is the physical camera and differs by the display rotation.
            Pose basePose = camera.getDisplayOrientedPose();
            if (arCoreBaseAnchor == null || recenterRequested) {
                Anchor newAnchor = null;
                try {
                    newAnchor = arCoreSession.createAnchor(basePose);
                } catch (Throwable t) {
                    Log.w(TAG, "Could not create ARCore base anchor", t);
                }
                if (newAnchor != null) {
                    if (arCoreBaseAnchor != null) {
                        arCoreBaseAnchor.detach();
                    }
                    arCoreBaseAnchor = newAnchor;
                }
                // Apply the recenter immediately; the anchor refines it later.
                // Drop pitch/roll so the virtual floor and table stay parallel
                // to the real ground even if the phone was tilted at capture.
                basePose.toMatrix(arCoreRawBaseMatrix, 0);
                OrientationHelper.gravityAlignedYaw(
                        arCoreRawBaseMatrix, 0f, 1f, 0f, arCoreBaseCamToWorld);
                arCoreBasePoseSet = true;
                alignUiPending = true;
                arCoreCalibrationStartNs = 0L;
                recenterRequested = false;
            }
            if (arCoreBaseAnchor != null
                    && arCoreBaseAnchor.getTrackingState() == TrackingState.TRACKING) {
                try {
                    arCoreBaseAnchor.getPose().toMatrix(arCoreRawBaseMatrix, 0);
                    OrientationHelper.gravityAlignedYaw(
                            arCoreRawBaseMatrix, 0f, 1f, 0f, arCoreBaseCamToWorld);
                } catch (Throwable t) {
                    Log.w(TAG, "Could not read ARCore base anchor pose", t);
                }
            }
            arCoreWarningState = false;
            try {
                camera.getViewMatrix(arCoreCurrentView, 0);
                Matrix.multiplyMM(arCoreHeadView, 0,
                        arCoreCurrentView, 0, arCoreBaseCamToWorld, 0);
                camera.getProjectionMatrix(arCoreProjection, 0, 0.08f, 100f);
                arCoreProjectionValid = true;
                arCoreStatus = null;
            } catch (Throwable t) {
                arCoreStatus = context.getString(R.string.arcore_status_error);
                Log.w(TAG, "ARCore camera matrices failed", t);
                return false;
            }
        } else if (!arCoreBasePoseSet) {
            arCoreCalibrationStartNs = 0L;
            arCoreStatus = arCoreTrackingMessage(camera);
            return false;
        } else {
            // Keep the last head view. The workspace stays frozen in its world
            // while ARCore tries to re-localise.
            arCoreWarningState = true;
        }

        if (handsEnabled && handTracker != null && arCoreTracking) {
            if (arCoreHandRotation < 0) {
                int rotation = computeArCoreHandRotation(frame, camera);
                if (rotation >= 0) {
                    arCoreHandRotation = rotation;
                    handTracker.setCameraRotation(rotation);
                    Log.i(TAG, "ARCore CPU image rotation=" + rotation);
                }
            }
            if (arCoreHandRotation >= 0
                    && !handTracker.isBusy()
                    && nowNs - lastArCoreHandImageNs >= 35_000_000L) {
                lastArCoreHandImageNs = nowNs;
                Image image = null;
                try {
                    image = frame.acquireCameraImage();
                    if (image != null) {
                        handTracker.submit(image);
                    }
                } catch (NotYetAvailableException e) {
                    // Normal during warm-up and while the small CPU image pool
                    // is temporarily exhausted.
                } catch (Throwable t) {
                    if (image != null) {
                        try {
                            image.close();
                        } catch (Throwable ignored) {
                        }
                    }
                    Log.w(TAG, "ARCore hand image acquisition failed", t);
                }
            }
        }
        return arCoreBasePoseSet && arCoreProjectionValid;
    }

    private void updateArCoreCameraAspect(Camera camera) {
        if (camera == null) {
            return;
        }
        try {
            int[] dimensions = camera.getTextureIntrinsics().getImageDimensions();
            if (dimensions == null || dimensions.length < 2
                    || dimensions[0] <= 0 || dimensions[1] <= 0) {
                return;
            }
            float aspect = Math.max(dimensions[0], dimensions[1])
                    / (float) Math.min(dimensions[0], dimensions[1]);
            if (aspect > 0.1f
                    && Math.abs(aspect - arCoreCameraAspect) > 0.01f) {
                arCoreCameraAspect = aspect;
                arCoreGeometryDirty = true;
                arCoreUvsValid = false;
                Log.i(TAG, "ARCore camera texture aspect=" + aspect
                        + " (" + dimensions[0] + "x" + dimensions[1] + ")");
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not read ARCore texture intrinsics", t);
        }
    }

    /**
     * ARCore runs inside the same EGL context. Restore the GL state our
     * client-side-array renderer depends on after Session.update().
     */
    private void resetGlStateAfterArCore() {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES30.glBindVertexArray(0);
        GLES20.glColorMask(true, true, true, true);
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
    }

    private void drawArCoreBackground() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        arCoreQuadBuffer.position(0);
        arCoreQuadBuffer.put(new float[]{
                -1f, -1f, arCoreUvs[0], arCoreUvs[1],
                1f, -1f, arCoreUvs[2], arCoreUvs[3],
                -1f, 1f, arCoreUvs[4], arCoreUvs[5],
                1f, 1f, arCoreUvs[6], arCoreUvs[7]
        });
        arCoreQuadBuffer.position(0);
        GLES20.glUseProgram(arCoreCameraProgram);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, arCoreQuadBuffer);
        arCoreQuadBuffer.position(2);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, arCoreQuadBuffer);
        arCoreQuadBuffer.position(0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, arCoreCameraTextureId);
        GLES20.glUniform1i(arCoreCameraTextureLoc, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0);
    }

    private void drawCameraBackground(float cropX, float cropY, int rotationQuarter) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glUseProgram(cameraProgram);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        quadBuffer.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, quadBuffer);
        quadBuffer.position(2);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, quadBuffer);
        quadBuffer.position(0);

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId);
        GLES20.glUniform1i(cameraTextureLoc, 0);
        GLES20.glUniformMatrix4fv(cameraTexMatrixLoc, 1, false, cameraTexMatrix, 0);
        GLES20.glUniform2f(cameraCropLoc, cropX, cropY);
        GLES20.glUniform1i(cameraRotationLoc, rotationQuarter);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0);
    }

    private void drawVrEnvironment(float[] eyeView, float[] proj) {
        if (vrEnvProgram == 0) {
            return;
        }
        float[] invProj = new float[16];
        float[] invView = new float[16];
        if (!Matrix.invertM(invProj, 0, proj, 0)
                || !Matrix.invertM(invView, 0, eyeView, 0)) {
            return;
        }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glUseProgram(vrEnvProgram);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        quadBuffer.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, quadBuffer);
        quadBuffer.position(2);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, quadBuffer);
        quadBuffer.position(0);
        GLES20.glUniformMatrix4fv(vrEnvInvProjLoc, 1, false, invProj, 0);
        GLES20.glUniformMatrix4fv(vrEnvInvViewLoc, 1, false, invView, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void presentDistortion() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glUseProgram(distortionProgram);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        quadBuffer.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, quadBuffer);
        quadBuffer.position(2);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, quadBuffer);
        quadBuffer.position(0);

        GLES20.glUniform1i(distortionTextureLoc, 0);
        GLES20.glUniform1f(distortionAspectLoc, eyeWidth / (float) eyeHeight);
        GLES20.glUniform1f(distortionK1Loc, monoView ? 0f : k1);
        GLES20.glUniform1f(distortionK2Loc, monoView ? 0f : k2);
        GLES20.glUniform1f(distortionScaleLoc, monoView ? 1f : imageScale);

        if (monoView) {
            GLES20.glUniform1f(distortionEyeShiftLoc, 0f);
            GLES20.glViewport(0, 0, eyeWidth, eyeHeight);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, eyeTextures[0]);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        } else {
            for (int eye = 0; eye < 2; eye++) {
                GLES20.glUniform1f(distortionEyeShiftLoc,
                        (eye == 0 ? -screenConvergence : screenConvergence));
                GLES20.glViewport(eye * eyeWidth, 0, eyeWidth, eyeHeight);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, eyeTextures[eye]);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            }
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private void buildHandNdcFromCamera2(HandTracker.Snapshot snapshot, float cropX, float cropY) {
        handNdcCount = 0;
        if (snapshot == null || snapshot.hands == null) {
            return;
        }
        for (HandTracker.Hand hand : snapshot.hands) {
            if (hand == null) {
                continue;
            }
            if (handNdcCount >= handNdcPoints.length) {
                break;
            }
            float[] out = handNdcPoints[handNdcCount];
            for (int i = 0; i < 21; i++) {
                float displayU = hand.points[i * 2];
                float displayVUp = 1f - hand.points[i * 2 + 1];
                float targetU = 0.5f + (displayU - 0.5f) / cropX;
                float targetV = 0.5f + (displayVUp - 0.5f) / cropY;
                targetU = clamp(targetU, -0.5f, 1.5f);
                targetV = clamp(targetV, -0.5f, 1.5f);
                out[i * 2] = targetU * 2f - 1f;
                out[i * 2 + 1] = targetV * 2f - 1f;
            }
            handNdcPinch[handNdcCount] = hand.pinch;
            handNdcFist[handNdcCount] = hand.fist;
            handNdcMenuGesture[handNdcCount] = hand.menuGesture;
            handNdcMenuGestureReady[handNdcCount] = hand.menuGestureReady;
            handNdcCount++;
        }
    }

    private void buildHandNdcFromArCore(HandTracker.Snapshot snapshot, Frame frame) {
        handNdcCount = 0;
        if (snapshot == null || frame == null || snapshot.hands == null) {
            return;
        }
        for (HandTracker.Hand hand : snapshot.hands) {
            if (hand == null || hand.rawPixels == null || hand.rawPixels.length < 42) {
                continue;
            }
            if (handNdcCount >= handNdcPoints.length) {
                break;
            }
            try {
                frame.transformCoordinates2d(
                        Coordinates2d.IMAGE_PIXELS,
                        hand.rawPixels,
                        Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                        handNdcPoints[handNdcCount]);
                handNdcPinch[handNdcCount] = hand.pinch;
                handNdcFist[handNdcCount] = hand.fist;
                handNdcMenuGesture[handNdcCount] = hand.menuGesture;
                handNdcMenuGestureReady[handNdcCount] = hand.menuGestureReady;
                handNdcCount++;
            } catch (Throwable t) {
                Log.w(TAG, "ARCore hand coordinate transform failed", t);
            }
        }
    }

    /**
     * The cursor is an air-pointer ray, not the fingertip: the ray runs from
     * the wrist through the base of the index finger and continues a little
     * further. That keeps the pinch itself from dragging the cursor.
     */
    private void updateAimPointer() {
        if (handNdcCount <= 0) {
            return;
        }
        float[] p = handNdcPoints[0];
        float wx = p[0];
        float wy = p[1];
        float ix = p[5 * 2];
        float iy = p[5 * 2 + 1];
        float dx = ix - wx;
        float dy = iy - wy;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.03f) {
            float mx = p[9 * 2];
            float my = p[9 * 2 + 1];
            dx = mx - wx;
            dy = my - wy;
            len = (float) Math.sqrt(dx * dx + dy * dy);
        }
        if (len < 0.02f) {
            float tx = p[8 * 2];
            float ty = p[8 * 2 + 1];
            dx = tx - wx;
            dy = ty - wy;
            len = (float) Math.sqrt(dx * dx + dy * dy);
        }
        if (len < 0.02f) {
            dx = 0f;
            dy = 1f;
        } else {
            dx /= len;
            dy /= len;
        }
        rawPointerNdc[0] = clamp(ix + dx * POINTER_RAY_AHEAD_NDC, -1.1f, 1.1f);
        rawPointerNdc[1] = clamp(iy + dy * POINTER_RAY_AHEAD_NDC, -1.1f, 1.1f);
    }

    private void updateFrozenPointer(boolean pinchNow) {
        if (pinchNow) {
            if (!pointerWasPinching || !pointerVisibleLastFrame) {
                if (!pointerVisibleLastFrame) {
                    pointerNdc[0] = rawPointerNdc[0];
                    pointerNdc[1] = rawPointerNdc[1];
                }
                pointerFreezeBroken = false;
            } else if (!pointerFreezeBroken) {
                float dx = rawPointerNdc[0] - pointerNdc[0];
                float dy = rawPointerNdc[1] - pointerNdc[1];
                if (dx * dx + dy * dy >= POINTER_FREEZE_RELEASE_NDC
                        * POINTER_FREEZE_RELEASE_NDC) {
                    pointerFreezeBroken = true;
                    pointerNdc[0] = rawPointerNdc[0];
                    pointerNdc[1] = rawPointerNdc[1];
                }
            } else {
                pointerNdc[0] = rawPointerNdc[0];
                pointerNdc[1] = rawPointerNdc[1];
            }
        } else {
            pointerNdc[0] = rawPointerNdc[0];
            pointerNdc[1] = rawPointerNdc[1];
            pointerFreezeBroken = false;
        }
    }

    private boolean projectBillboardRect(float[] center, float worldWidth, float worldHeight,
                                         float[] view, float[] proj, float[] out) {
        float[] cam = new float[4];
        Matrix.multiplyMV(cam, 0, view, 0,
                new float[]{center[0], center[1], center[2], 1f}, 0);
        float depth = -cam[2];
        if (depth <= 0.08f) {
            return false;
        }
        float[] clip = new float[4];
        Matrix.multiplyMV(clip, 0, proj, 0, cam, 0);
        if (clip[3] <= 0.0001f) {
            return false;
        }
        float widthNdc = worldWidth * proj[0] / depth;
        float heightNdc = worldHeight * proj[5] / depth;
        if (widthNdc <= 0f || heightNdc <= 0f) {
            return false;
        }
        float ndcX = clip[0] / clip[3];
        float ndcY = clip[1] / clip[3];
        out[0] = ndcX - widthNdc * 0.5f;
        out[1] = ndcY - heightNdc * 0.5f;
        out[2] = ndcX + widthNdc * 0.5f;
        out[3] = ndcY + heightNdc * 0.5f;
        return true;
    }

    /**
     * On launch and on "Center", move the whole UI group in front of the current
     * gaze. The floor and game world stay gravity-aligned; only the menu/browser
     * group is shifted so the screens are not left above or below the face.
     */
    private void alignWorkspaceToGaze(float[] headView) {
        float[] inverse = new float[16];
        if (!Matrix.invertM(inverse, 0, headView, 0)) {
            return;
        }
        float[] forward = new float[4];
        Matrix.multiplyMV(forward, 0, inverse, 0,
                new float[]{0f, 0f, -1f, 0f}, 0);
        float length = (float) Math.sqrt(
                forward[0] * forward[0]
                        + forward[1] * forward[1]
                        + forward[2] * forward[2]);
        if (length < 1e-5f) {
            return;
        }
        forward[0] /= length;
        forward[1] /= length;
        forward[2] /= length;
        float denominator = Math.max(0.35f, -forward[2]);
        float scale = uiDistance / denominator;
        float gazeX = clamp(forward[0] * scale, -1.6f, 1.6f);
        float gazeY = clamp(forward[1] * scale, -1.8f, 1.8f);
        menuWorld[0] = gazeX + uiOffsetX;
        menuWorld[1] = gazeY - MENU_BELOW_GAZE * uiScale + uiOffsetY;
        menuWorld[2] = -uiDistance;
        browserWorld[0] = menuWorld[0];
        browserWorld[1] = menuWorld[1] + browserOffsetY;
        browserWorld[2] = -uiDistance;
    }

    /**
     * Turn the browser and its overlay panels toward the head like a screen
     * that is being carried around. Only yaw changes: the screens stay upright
     * and keep their world-space positions.
     */
    private void updateBrowserYaw(float[] headView, float dt) {
        float[] inverse = new float[16];
        if (!Matrix.invertM(inverse, 0, headView, 0)) {
            return;
        }
        float headX = inverse[12];
        float headZ = inverse[14];
        float dx = headX - browserWorld[0];
        float dz = headZ - browserWorld[2];
        if (dx * dx + dz * dz < 0.0001f) {
            return;
        }
        float target = (float) Math.atan2(dx, dz);
        float delta = target - browserYaw;
        while (delta > Math.PI) {
            delta -= (float) (Math.PI * 2.0);
        }
        while (delta < -Math.PI) {
            delta += (float) (Math.PI * 2.0);
        }
        browserYaw += delta * Math.min(1f, dt * 12f);
        while (browserYaw > Math.PI) {
            browserYaw -= (float) (Math.PI * 2.0);
        }
        while (browserYaw < -Math.PI) {
            browserYaw += (float) (Math.PI * 2.0);
        }
    }

    private void alignWallToGaze(float[] headView) {
        float[] inverse = new float[16];
        if (!Matrix.invertM(inverse, 0, headView, 0)) {
            return;
        }
        float[] forward = new float[4];
        Matrix.multiplyMV(forward, 0, inverse, 0,
                new float[]{0f, 0f, -1f, 0f}, 0);
        float length = (float) Math.sqrt(
                forward[0] * forward[0]
                        + forward[1] * forward[1]
                        + forward[2] * forward[2]);
        if (length < 1e-5f) {
            return;
        }
        forward[0] /= length;
        forward[1] /= length;
        forward[2] /= length;
        float denominator = Math.max(0.35f, -forward[2]);
        float scale = uiDistance / denominator;
        drawingWallCenter[0] = clamp(forward[0] * scale, -1.2f, 1.2f) + uiOffsetX;
        drawingWallCenter[1] = clamp(forward[1] * scale, -1.2f, 1.4f) + uiOffsetY;
        drawingWallCenter[2] = -uiDistance;
    }

    private static void mapTextureRect(float[] panelRect,
                                       float left, float top, float right, float bottom,
                                       float texWidth, float texHeight, float[] out) {
        float width = panelRect[2] - panelRect[0];
        float height = panelRect[3] - panelRect[1];
        out[0] = panelRect[0] + (left / texWidth) * width;
        out[2] = panelRect[0] + (right / texWidth) * width;
        out[3] = panelRect[3] - (top / texHeight) * height;
        out[1] = panelRect[3] - (bottom / texHeight) * height;
    }

    private static void mapMenuRect(float[] panelRect, float[] pixelRect, float[] out) {
        mapTextureRect(panelRect, pixelRect[0], pixelRect[1], pixelRect[2], pixelRect[3],
                VrMenuSpec.DOCK_WIDTH, VrMenuSpec.DOCK_HEIGHT, out);
    }

    private static boolean pointInTextureRect(float u, float v, float[] pixelRect,
                                              float texWidth, float texHeight) {
        if (pixelRect == null || texWidth <= 0f || texHeight <= 0f) {
            return false;
        }
        float x = u * texWidth;
        float y = v * texHeight;
        return x >= pixelRect[0] && x <= pixelRect[2]
                && y >= pixelRect[1] && y <= pixelRect[3];
    }

    private int computeMenuTarget() {
        if (!pointerVisible || !pointerMenuHit) {
            return VrMenuSpec.ACTION_NONE;
        }
        if (pointInTextureRect(pointerMenuUv[0], pointerMenuUv[1],
                VrMenuSpec.DOCK_HANDLE_RECT,
                VrMenuSpec.DOCK_WIDTH, VrMenuSpec.DOCK_HEIGHT)) {
            return TARGET_MENU_DRAG;
        }
        int[] actions = currentPageActions();
        for (int i = 0; i < actions.length; i++) {
            if (actions[i] == VrMenuSpec.ACTION_NONE) {
                continue;
            }
            if (pointInTextureRect(pointerMenuUv[0], pointerMenuUv[1],
                    VrMenuSpec.DOCK_BUTTON_RECTS[i],
                    VrMenuSpec.DOCK_WIDTH, VrMenuSpec.DOCK_HEIGHT)) {
                return actions[i];
            }
        }
        return VrMenuSpec.ACTION_NONE;
    }

    private static void mapSettingsRect(float[] panelRect, float[] pixelRect, float[] out) {
        mapTextureRect(panelRect, pixelRect[0], pixelRect[1], pixelRect[2], pixelRect[3],
                SettingsSpec.WIDTH, SettingsSpec.HEIGHT, out);
    }

    private static void mapGamesRect(float[] panelRect, float[] pixelRect, float[] out) {
        mapTextureRect(panelRect, pixelRect[0], pixelRect[1], pixelRect[2], pixelRect[3],
                GamesSpec.WIDTH, GamesSpec.HEIGHT, out);
    }

    private int computeSettingsTarget() {
        if (!pointerVisible || !pointerSettingsHit) {
            return VrMenuSpec.ACTION_NONE;
        }
        for (int i = 0; i < SettingsSpec.CONTROL_RECTS.length; i++) {
            if (pointInTextureRect(pointerSettingsUv[0], pointerSettingsUv[1],
                    SettingsSpec.CONTROL_RECTS[i],
                    SettingsSpec.WIDTH, SettingsSpec.HEIGHT)) {
                return SettingsSpec.CONTROL_ACTIONS[i];
            }
        }
        return VrMenuSpec.ACTION_NONE;
    }

    private int computeGamesTarget() {
        if (!pointerVisible || !pointerGamesHit) {
            return GamesSpec.ACTION_NONE;
        }
        for (int i = 0; i < GamesSpec.OPTION_RECTS.length; i++) {
            if (pointInTextureRect(pointerGamesUv[0], pointerGamesUv[1],
                    GamesSpec.OPTION_RECTS[i],
                    GamesSpec.WIDTH, GamesSpec.HEIGHT)) {
                return GamesSpec.OPTION_ACTIONS[i];
            }
        }
        if (pointInTextureRect(pointerGamesUv[0], pointerGamesUv[1],
                GamesSpec.CLOSE_RECT, GamesSpec.WIDTH, GamesSpec.HEIGHT)) {
            return GamesSpec.ACTION_CLOSE;
        }
        return GamesSpec.ACTION_NONE;
    }

    private int computeEnvironmentTarget() {
        if (!pointerVisible || !pointerEnvironmentHit) {
            return EnvironmentSpec.ACTION_NONE;
        }
        if (pointInTextureRect(pointerEnvironmentUv[0], pointerEnvironmentUv[1],
                EnvironmentSpec.CLOSE_RECT,
                EnvironmentSpec.WIDTH, EnvironmentSpec.HEIGHT)) {
            return EnvironmentSpec.ACTION_CLOSE;
        }
        for (int i = 0; i < EnvironmentSpec.MAP_CARD_RECTS.length; i++) {
            if (pointInTextureRect(pointerEnvironmentUv[0], pointerEnvironmentUv[1],
                    EnvironmentSpec.MAP_CARD_RECTS[i],
                    EnvironmentSpec.WIDTH, EnvironmentSpec.HEIGHT)) {
                return EnvironmentSpec.ACTION_MAP_BASE + i;
            }
        }
        if (pointInTextureRect(pointerEnvironmentUv[0], pointerEnvironmentUv[1],
                EnvironmentSpec.DIM_TOUCH_RECT,
                EnvironmentSpec.WIDTH, EnvironmentSpec.HEIGHT)) {
            return EnvironmentSpec.ACTION_DIM_SLIDER;
        }
        return EnvironmentSpec.ACTION_NONE;
    }

    private int[] currentPageActions() {
        return HOME_ACTIONS;
    }

    private LabelTexture currentPageTexture() {
        return menuHomeTexture;
    }

    private static boolean pointInRect(float x, float y, float[] rect) {
        return x >= rect[0] && x <= rect[2] && y >= rect[1] && y <= rect[3];
    }

    private void beginMenuDrag(float[] menuRect, float[] headView) {
        float[] cam = new float[4];
        Matrix.multiplyMV(cam, 0, headView, 0,
                new float[]{menuWorld[0], menuWorld[1], menuWorld[2], 1f}, 0);
        float depth = -cam[2];
        if (depth <= 0.08f) {
            return;
        }
        dragDepth = depth;
        dragOffsetX = (menuRect[0] + menuRect[2]) * 0.5f - pointerNdc[0];
        dragOffsetY = (menuRect[1] + menuRect[3]) * 0.5f - pointerNdc[1];
        menuDragging = true;
    }

    private void updateMenuDrag(float[] headView, float[] proj) {
        if (!pointerVisible) {
            menuDragging = false;
            return;
        }
        float[] invProj = new float[16];
        float[] invView = new float[16];
        if (!Matrix.invertM(invProj, 0, proj, 0)
                || !Matrix.invertM(invView, 0, headView, 0)) {
            return;
        }
        float targetX = pointerNdc[0] + dragOffsetX;
        float targetY = pointerNdc[1] + dragOffsetY;
        float[] eye = new float[4];
        Matrix.multiplyMV(eye, 0, invProj, 0,
                new float[]{targetX, targetY, -1f, 1f}, 0);
        if (Math.abs(eye[3]) < 1e-6f) {
            return;
        }
        float ex = eye[0] / eye[3];
        float ey = eye[1] / eye[3];
        float ez = eye[2] / eye[3];
        if (ez >= -1e-4f) {
            return;
        }
        float scale = dragDepth / (-ez);
        float[] world = new float[4];
        Matrix.multiplyMV(world, 0, invView, 0,
                new float[]{ex * scale, ey * scale, ez * scale, 1f}, 0);
        if (Math.abs(world[3]) < 1e-6f) {
            return;
        }
        menuWorld[0] = world[0] / world[3];
        menuWorld[1] = world[1] / world[3];
        menuWorld[2] = world[2] / world[3];
        browserWorld[0] = menuWorld[0];
        browserWorld[1] = menuWorld[1] + browserOffsetY;
        browserWorld[2] = menuWorld[2];
    }

    private void drawResizeGrip(float[] view, float[] proj) {
        if (resizeGripTexture == null || resizeHandleVisualWorld <= 0f
                || browserWorldWidth <= 0.0001f || browserWorldHeight <= 0.0001f) {
            return;
        }
        float visualU = Math.max(0f,
                1f - resizeHandleVisualWorld / browserWorldWidth);
        float visualV = Math.max(0f,
                1f - resizeHandleVisualWorld / browserWorldHeight);
        if (screenResizeHover) {
            float touchU = Math.max(0f,
                    1f - resizeHandleTouchWorld / browserWorldWidth);
            float touchV = Math.max(0f,
                    1f - resizeHandleTouchWorld / browserWorldHeight);
            drawPanelColorRect(browserWorld,
                    browserWorldWidth, browserWorldHeight,
                    touchU, touchV, 1f, 1f,
                    0.36f, 0.88f, 0.95f, 0.28f, browserYaw, view, proj);
        }
        drawPanelTextureRect(resizeGripTexture.textureId,
                browserWorld, browserWorldWidth, browserWorldHeight,
                visualU, visualV, 1f, 1f, browserYaw, view, proj);
    }

    private boolean beginScreenResize(float[] headView, float[] proj) {
        if (!screenResizeVisible || browserWorldWidth <= 0.01f
                || browserWorldHeight <= 0.01f) {
            return false;
        }
        float[] pointerWorld = new float[3];
        if (!pointerWorldOnPanel(pointerNdc[0], pointerNdc[1],
                browserWorld, browserYaw, headView, proj, pointerWorld)) {
            return false;
        }
        cancelBrowserTouch();
        menuDragging = false;
        float rightX = (float) Math.cos(browserYaw);
        float rightZ = -(float) Math.sin(browserYaw);
        float localX = (pointerWorld[0] - browserWorld[0]) * rightX
                + (pointerWorld[2] - browserWorld[2]) * rightZ;
        float localY = pointerWorld[1] - browserWorld[1];
        resizeGrabOffset[0] = browserWorldWidth * 0.5f - localX;
        resizeGrabOffset[1] = -browserWorldHeight * 0.5f - localY;
        resizeStartWindowScale = windowScale;
        resizeStartWidth = browserWorldWidth;
        resizeStartHeight = browserWorldHeight;
        screenResizeActive = true;
        pointerFreezeBroken = true;
        return true;
    }

    private void updateScreenResize(float[] headView, float[] proj) {
        float[] pointerWorld = new float[3];
        if (!pointerWorldOnPanel(pointerNdc[0], pointerNdc[1],
                browserWorld, browserYaw, headView, proj, pointerWorld)) {
            return;
        }
        float rightX = (float) Math.cos(browserYaw);
        float rightZ = -(float) Math.sin(browserYaw);
        float localX = (pointerWorld[0] - browserWorld[0]) * rightX
                + (pointerWorld[2] - browserWorld[2]) * rightZ;
        float localY = pointerWorld[1] - browserWorld[1];
        float cornerX = localX + resizeGrabOffset[0];
        float cornerY = localY + resizeGrabOffset[1];
        float halfWidth = resizeStartWidth * 0.5f;
        float halfHeight = resizeStartHeight * 0.5f;
        float denominator = halfWidth * halfWidth
                + halfHeight * halfHeight;
        if (denominator < 1e-6f) {
            return;
        }
        float ratio = (cornerX * halfWidth - cornerY * halfHeight) / denominator;
        float minScale = Settings.MIN_WINDOW_SCALE_PCT / 100f;
        float maxScale = Settings.MAX_WINDOW_SCALE_PCT / 100f;
        float scale = clamp(resizeStartWindowScale * ratio, minScale, maxScale);
        int percent = Math.round(scale * 100f);
        if (percent == settings.getWindowScalePercent()) {
            return;
        }
        settings.setWindowScalePercent(percent);
        applyCalibrationFromSettings();
    }

    /**
     * Intersects the air-pointer ray with the base frame plane z=planeZ.
     * UI panels are base-aligned screens, so their planes are constant-z.
     */
    private boolean pointerWorldOnPlane(float ndcX, float ndcY, float planeZ,
                                        float[] headView, float[] proj,
                                        float[] outXy) {
        float[] invProj = new float[16];
        float[] invView = new float[16];
        if (!Matrix.invertM(invProj, 0, proj, 0)
                || !Matrix.invertM(invView, 0, headView, 0)) {
            return false;
        }
        float[] nearClip = {ndcX, ndcY, -1f, 1f};
        float[] farClip = {ndcX, ndcY, 1f, 1f};
        float[] nearEye = new float[4];
        float[] farEye = new float[4];
        Matrix.multiplyMV(nearEye, 0, invProj, 0, nearClip, 0);
        Matrix.multiplyMV(farEye, 0, invProj, 0, farClip, 0);
        if (Math.abs(nearEye[3]) < 1e-6f || Math.abs(farEye[3]) < 1e-6f) {
            return false;
        }
        float nearX = nearEye[0] / nearEye[3];
        float nearY = nearEye[1] / nearEye[3];
        float nearZ = nearEye[2] / nearEye[3];
        float farX = farEye[0] / farEye[3];
        float farY = farEye[1] / farEye[3];
        float farZ = farEye[2] / farEye[3];
        float[] nearWorld = new float[4];
        float[] farWorld = new float[4];
        Matrix.multiplyMV(nearWorld, 0, invView, 0,
                new float[]{nearX, nearY, nearZ, 1f}, 0);
        Matrix.multiplyMV(farWorld, 0, invView, 0,
                new float[]{farX, farY, farZ, 1f}, 0);
        if (Math.abs(nearWorld[3]) < 1e-6f
                || Math.abs(farWorld[3]) < 1e-6f) {
            return false;
        }
        float nw = nearWorld[3];
        float fw = farWorld[3];
        float nearWx = nearWorld[0] / nw;
        float nearWy = nearWorld[1] / nw;
        float nearWz = nearWorld[2] / nw;
        float farWx = farWorld[0] / fw;
        float farWy = farWorld[1] / fw;
        float farWz = farWorld[2] / fw;
        float dirX = farWx - nearWx;
        float dirY = farWy - nearWy;
        float dirZ = farWz - nearWz;
        if (Math.abs(dirZ) < 1e-6f) {
            return false;
        }
        float t = (planeZ - nearWz) / dirZ;
        if (t <= 0f) {
            return false;
        }
        outXy[0] = nearWx + dirX * t;
        outXy[1] = nearWy + dirY * t;
        return true;
    }

    /**
     * Maps a screen-space NDC point onto a base-aligned UI plane. The returned
     * UV is relative to the panel rectangle, with v=0 at the top edge.
     */
    private boolean panelUvFromNdc(float ndcX, float ndcY,
                                   float[] center, float width, float height,
                                   float[] view, float[] proj, float[] outUv) {
        if (width <= 0.0001f || height <= 0.0001f) {
            return false;
        }
        float[] world = new float[2];
        if (!pointerWorldOnPlane(ndcX, ndcY, center[2], view, proj, world)) {
            return false;
        }
        outUv[0] = 0.5f + (world[0] - center[0]) / width;
        outUv[1] = 0.5f - (world[1] - center[1]) / height;
        return true;
    }

    /** Intersects the air-pointer ray with a yawed vertical panel plane. */
    private boolean pointerWorldOnPanel(float ndcX, float ndcY,
                                        float[] center, float yaw,
                                        float[] headView, float[] proj,
                                        float[] outWorld) {
        float[] invProj = new float[16];
        float[] invView = new float[16];
        if (!Matrix.invertM(invProj, 0, proj, 0)
                || !Matrix.invertM(invView, 0, headView, 0)) {
            return false;
        }
        float[] nearClip = {ndcX, ndcY, -1f, 1f};
        float[] farClip = {ndcX, ndcY, 1f, 1f};
        float[] nearEye = new float[4];
        float[] farEye = new float[4];
        Matrix.multiplyMV(nearEye, 0, invProj, 0, nearClip, 0);
        Matrix.multiplyMV(farEye, 0, invProj, 0, farClip, 0);
        if (Math.abs(nearEye[3]) < 1e-6f || Math.abs(farEye[3]) < 1e-6f) {
            return false;
        }
        float[] nearWorld = new float[4];
        float[] farWorld = new float[4];
        Matrix.multiplyMV(nearWorld, 0, invView, 0,
                new float[]{nearEye[0] / nearEye[3], nearEye[1] / nearEye[3],
                        nearEye[2] / nearEye[3], 1f}, 0);
        Matrix.multiplyMV(farWorld, 0, invView, 0,
                new float[]{farEye[0] / farEye[3], farEye[1] / farEye[3],
                        farEye[2] / farEye[3], 1f}, 0);
        if (Math.abs(nearWorld[3]) < 1e-6f || Math.abs(farWorld[3]) < 1e-6f) {
            return false;
        }
        float nw = nearWorld[3];
        float fw = farWorld[3];
        float nearWx = nearWorld[0] / nw;
        float nearWy = nearWorld[1] / nw;
        float nearWz = nearWorld[2] / nw;
        float dirX = farWorld[0] / fw - nearWx;
        float dirY = farWorld[1] / fw - nearWy;
        float dirZ = farWorld[2] / fw - nearWz;
        float nx = (float) Math.sin(yaw);
        float nz = (float) Math.cos(yaw);
        float denominator = dirX * nx + dirZ * nz;
        if (Math.abs(denominator) < 1e-6f) {
            return false;
        }
        float t = ((center[0] - nearWx) * nx + (center[2] - nearWz) * nz)
                / denominator;
        if (t <= 0f) {
            return false;
        }
        outWorld[0] = nearWx + dirX * t;
        outWorld[1] = nearWy + dirY * t;
        outWorld[2] = nearWz + dirZ * t;
        return true;
    }

    private boolean panelUvFromNdcYaw(float ndcX, float ndcY,
                                      float[] center, float width, float height,
                                      float yaw, float[] view, float[] proj,
                                      float[] outUv) {
        float[] world = new float[3];
        if (!pointerWorldOnPanel(ndcX, ndcY, center, yaw, view, proj, world)) {
            return false;
        }
        float rightX = (float) Math.cos(yaw);
        float rightZ = -(float) Math.sin(yaw);
        float localX = (world[0] - center[0]) * rightX
                + (world[2] - center[2]) * rightZ;
        outUv[0] = 0.5f + localX / width;
        outUv[1] = 0.5f - (world[1] - center[1]) / height;
        return true;
    }

    private static boolean uvInside(float[] uv) {
        return uv[0] >= 0f && uv[0] <= 1f
                && uv[1] >= 0f && uv[1] <= 1f;
    }

    private static float wristDistance(float[] a, float[] b) {
        float dx = a[0] - b[0];
        float dy = a[1] - b[1];
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private void cancelBrowserTouch() {
        if (browserTouchActive && browserController != null) {
            browserController.cancelTouch();
        }
        browserTouchActive = false;
    }

    private void handlePointerPinch(boolean pinchNow, float[] headView, float[] proj,
                                    int menuTarget, boolean menuOnScreen,
                                    float[] menuRect, boolean browserOnScreen) {
        boolean pinchDown = pinchNow && !pointerWasPinching;
        if (browserTouchActive
                && (!browserVisible || browserController == null || !browserOnScreen)) {
            cancelBrowserTouch();
        }
        if (pinchDown) {
            boolean resizeStarted = screenResizeHover
                    && beginScreenResize(headView, proj);
            if (environmentOpen && isEnvironmentAction(menuTarget)) {
                if (menuTarget == EnvironmentSpec.ACTION_DIM_SLIDER) {
                    environmentSliderDragging = true;
                    updateEnvironmentDimFromPointer();
                } else {
                    performEnvironmentAction(menuTarget);
                }
            } else if (!resizeStarted && browserVisible && browserController != null
                    && browserOnScreen
                    && pointerOverBrowser) {
                browserTouchActive = true;
                browserTouchStartX = pointerBrowserX;
                browserTouchStartY = pointerBrowserY;
                browserTouchMoved = false;
                lastBrowserTouchX = pointerBrowserX;
                lastBrowserTouchY = pointerBrowserY;
                browserController.dispatchTouch(pointerBrowserX, pointerBrowserY,
                        MotionEvent.ACTION_DOWN);
            } else if (menuOnScreen && menuTarget == TARGET_MENU_DRAG) {
                // Dragging should not wait for the click-stabilisation deadzone.
                pointerFreezeBroken = true;
                beginMenuDrag(menuRect, headView);
            } else if (menuTarget != VrMenuSpec.ACTION_NONE) {
                performMenuAction(menuTarget);
            } else if (gameOpen && !environmentOpen) {
                gameRenderer.onPinchDown(headView, proj, handNdcPoints, handNdcCount);
            } else if (drawingOpen) {
                float[] uv = new float[2];
                if (drawingPinchUv(uv, headView, proj)) {
                    drawingController.onPinchDown(uv[0], uv[1]);
                }
            }
        }

        if (pinchNow && drawingOpen) {
            float[] uv = new float[2];
            if (drawingPinchUv(uv, headView, proj)) {
                drawingController.onPinchMove(uv[0], uv[1]);
            } else {
                drawingController.onPinchMove(-1f, -1f);
            }
        }

        if (browserTouchActive) {
            if (pinchNow && browserVisible && browserController != null
                    && browserOnScreen && pointerVisible) {
                if (!browserTouchMoved) {
                    float dx = pointerBrowserX - browserTouchStartX;
                    float dy = pointerBrowserY - browserTouchStartY;
                    if (dx * dx + dy * dy >= 18f * 18f) {
                        browserTouchMoved = true;
                        lastBrowserTouchX = pointerBrowserX;
                        lastBrowserTouchY = pointerBrowserY;
                        browserController.dispatchTouch(pointerBrowserX, pointerBrowserY,
                                MotionEvent.ACTION_MOVE);
                    }
                } else if (Math.abs(pointerBrowserX - lastBrowserTouchX) > 0.5f
                        || Math.abs(pointerBrowserY - lastBrowserTouchY) > 0.5f) {
                    lastBrowserTouchX = pointerBrowserX;
                    lastBrowserTouchY = pointerBrowserY;
                    browserController.dispatchTouch(pointerBrowserX, pointerBrowserY,
                            MotionEvent.ACTION_MOVE);
                }
            }
            if (!pinchNow) {
                if (browserController != null) {
                    browserController.dispatchTouch(lastBrowserTouchX, lastBrowserTouchY,
                            MotionEvent.ACTION_UP);
                }
                browserTouchActive = false;
            }
        }

        if (menuDragging) {
            if (pinchNow) {
                updateMenuDrag(headView, proj);
            } else {
                menuDragging = false;
            }
        }
        if (screenResizeActive) {
            if (pinchNow && screenResizeVisible) {
                updateScreenResize(headView, proj);
            } else {
                screenResizeActive = false;
            }
        }
        if (environmentSliderDragging) {
            if (pinchNow && environmentOpen) {
                updateEnvironmentDimFromPointer();
            } else {
                environmentSliderDragging = false;
            }
        }
        if (!pinchNow && pointerWasPinching) {
            if (gameOpen) {
                gameRenderer.onPinchUp();
            }
            if (drawingOpen) {
                drawingController.onPinchUp();
            }
        }
        pointerWasPinching = pinchNow;
    }

    private boolean drawingPinchUv(float[] outUv, float[] headView, float[] proj) {
        if (!drawingOnScreen || handNdcCount <= 0) {
            return false;
        }
        float[] hand = handNdcPoints[0];
        if (hand == null || hand.length < 18) {
            return false;
        }
        float pinchX = (hand[8] + hand[16]) * 0.5f;
        float pinchY = (hand[9] + hand[17]) * 0.5f;
        return panelUvFromNdc(pinchX, pinchY,
                drawingWallCenter, wallWorldWidth, wallWorldHeight,
                headView, proj, outUv) && uvInside(outUv);
    }

    private void ensureBrowserTexture() {
        if (browserTextureId != 0) {
            return;
        }
        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        browserTextureId = textures[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, browserTextureId);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        browserTextureWidth = 0;
        browserTextureHeight = 0;
    }

    private void updateBrowserTexture() {
        if (browserController == null) {
            return;
        }
        ImageReader reader = browserController.getImageReader();
        if (reader == null) {
            return;
        }
        Image image = null;
        try {
            image = reader.acquireLatestImage();
            if (image == null) {
                return;
            }
            if (!browserVisible || gameOpen || gamesOpen) {
                return;
            }
            int width = image.getWidth();
            int height = image.getHeight();
            if (width <= 0 || height <= 0) {
                return;
            }
            Image.Plane plane = image.getPlanes()[0];
            int rowStride = plane.getRowStride();
            int pixelStride = plane.getPixelStride();
            if (pixelStride != 4) {
                Log.w(TAG, "Unsupported browser image pixel stride " + pixelStride);
                return;
            }
            ByteBuffer source = plane.getBuffer();
            int needed = width * height * 4;
            boolean tight = rowStride == width * 4;
            if (!tight) {
                if (browserUploadBuffer == null
                        || browserUploadBuffer.capacity() < needed) {
                    browserUploadBuffer = ByteBuffer
                            .allocateDirect(needed)
                            .order(ByteOrder.nativeOrder());
                }
                browserUploadBuffer.clear();
                ByteBuffer src = source.duplicate();
                for (int y = 0; y < height; y++) {
                    int start = y * rowStride;
                    int end = Math.min(src.capacity(), start + width * 4);
                    src.position(start);
                    src.limit(end);
                    browserUploadBuffer.put(src);
                }
                browserUploadBuffer.flip();
                source = browserUploadBuffer;
            } else {
                source.position(0);
            }
            ensureBrowserTexture();
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, browserTextureId);
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
            if (browserTextureWidth != width || browserTextureHeight != height) {
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
                        width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, source);
                browserTextureWidth = width;
                browserTextureHeight = height;
            } else {
                GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0,
                        width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, source);
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        } catch (Throwable t) {
            Log.w(TAG, "Could not update browser texture", t);
        } finally {
            if (image != null) {
                try {
                    image.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void updateHoverTarget(int menuTarget) {
        int target = pointerVisible ? menuTarget : VrMenuSpec.ACTION_NONE;
        if (target != hoverTarget) {
            hoverTarget = target;
        }
    }

    private void toggleMenuVisibility() {
        menuVisible = !menuVisible;
        if (!menuVisible) {
            menuDragging = false;
        }
    }

    private void performMenuAction(int action) {
        if (isEnvironmentAction(action)) {
            if (action != EnvironmentSpec.ACTION_DIM_SLIDER) {
                performEnvironmentAction(action);
            }
            return;
        }
        switch (action) {
            case VrMenuSpec.ACTION_TOGGLE_BROWSER:
            {
                boolean wasOverlay = gameOpen || gamesOpen || drawingOpen
                        || settingsOpen || environmentOpen;
                if (gameOpen) {
                    closeGameMode();
                }
                if (gamesOpen) {
                    closeGamesMenu();
                }
                if (drawingOpen) {
                    closeDrawing();
                }
                if (settingsOpen) {
                    settingsOpen = false;
                }
                if (environmentOpen) {
                    closeEnvironmentPanel();
                }
                if (wasOverlay) {
                    browserVisible = true;
                } else {
                    toggleBrowser();
                }
                break;
            }
            case VrMenuSpec.ACTION_OPEN_SETTINGS:
                if (gameOpen) {
                    closeGameMode();
                }
                if (gamesOpen) {
                    closeGamesMenu();
                }
                if (drawingOpen) {
                    closeDrawing();
                }
                if (environmentOpen) {
                    closeEnvironmentPanel();
                }
                toggleSettingsPanel();
                break;
            case VrMenuSpec.ACTION_RECENTER:
                recenterRequested = true;
                break;
            case VrMenuSpec.ACTION_EXIT:
                Runnable actionRunnable = exitAction;
                if (actionRunnable != null) {
                    actionRunnable.run();
                }
                break;
            case VrMenuSpec.ACTION_OPEN_HELP:
                if (gameOpen) {
                    closeGameMode();
                }
                if (gamesOpen) {
                    closeGamesMenu();
                }
                if (drawingOpen) {
                    closeDrawing();
                }
                if (environmentOpen) {
                    closeEnvironmentPanel();
                }
                settingsOpen = false;
                if (browserController != null) {
                    browserVisible = true;
                    browserController.showHelpPage();
                }
                break;
            case VrMenuSpec.ACTION_TOGGLE_ENVIRONMENT:
                toggleEnvironment();
                break;
            case VrMenuSpec.ACTION_OPEN_ENVIRONMENT:
                if (environmentOpen) {
                    closeEnvironmentPanel();
                } else {
                    openEnvironmentPanel();
                }
                break;
            case VrMenuSpec.ACTION_TOGGLE_MONO:
                toggleMonoView();
                break;
            case VrMenuSpec.ACTION_OPEN_GAMES:
                if (gameOpen) {
                    closeGameMode();
                }
                if (environmentOpen) {
                    closeEnvironmentPanel();
                }
                toggleGamesMenu();
                break;
            case GamesSpec.ACTION_SANDBOX:
                startGame(true, false);
                break;
            case GamesSpec.ACTION_SHOOTER:
                startGame(false, false);
                break;
            case GamesSpec.ACTION_DRAWING:
                startDrawing();
                break;
            case GamesSpec.ACTION_CLIMB:
                startGame(false, true);
                break;
            case GamesSpec.ACTION_CLOSE:
                closeGamesMenu();
                break;
            case SettingsSpec.ACTION_IPD_MINUS:
                adjustIpd(-1);
                break;
            case SettingsSpec.ACTION_IPD_PLUS:
                adjustIpd(1);
                break;
            case SettingsSpec.ACTION_SCREEN_CONVERGENCE_MINUS:
                adjustScreenConvergence(-1);
                break;
            case SettingsSpec.ACTION_SCREEN_CONVERGENCE_PLUS:
                adjustScreenConvergence(1);
                break;
            case SettingsSpec.ACTION_LENS_MINUS:
                adjustLens(-2);
                break;
            case SettingsSpec.ACTION_LENS_PLUS:
                adjustLens(2);
                break;
            case SettingsSpec.ACTION_SCALE_MINUS:
                adjustScale(-2);
                break;
            case SettingsSpec.ACTION_SCALE_PLUS:
                adjustScale(2);
                break;
            case SettingsSpec.ACTION_ROTATION_NEXT:
                cycleCameraRotation();
                break;
            case SettingsSpec.ACTION_HANDS_TOGGLE:
                settings.setHandTracking(!settings.isHandTracking());
                rebuildSettingsPanelTexture();
                break;
            case SettingsSpec.ACTION_ARCORE_TOGGLE:
                settings.setUseArCore(!settings.isUseArCore());
                rebuildSettingsPanelTexture();
                break;
            case SettingsSpec.ACTION_ENV_TOGGLE:
                toggleEnvironment();
                break;
            case SettingsSpec.ACTION_SCREEN_DISTANCE_MINUS:
                adjustScreenDistance(-25);
                break;
            case SettingsSpec.ACTION_SCREEN_DISTANCE_PLUS:
                adjustScreenDistance(25);
                break;
            case SettingsSpec.ACTION_SCREEN_SIZE_MINUS:
                adjustScreenSize(-5);
                break;
            case SettingsSpec.ACTION_SCREEN_SIZE_PLUS:
                adjustScreenSize(5);
                break;
            case SettingsSpec.ACTION_SCREEN_OFFSET_X_MINUS:
                adjustScreenOffsetX(-2);
                break;
            case SettingsSpec.ACTION_SCREEN_OFFSET_X_PLUS:
                adjustScreenOffsetX(2);
                break;
            case SettingsSpec.ACTION_SCREEN_OFFSET_Y_MINUS:
                adjustScreenOffsetY(-2);
                break;
            case SettingsSpec.ACTION_SCREEN_OFFSET_Y_PLUS:
                adjustScreenOffsetY(2);
                break;
            case SettingsSpec.ACTION_EYE_VERTICAL_MINUS:
                adjustEyeVertical(-1);
                break;
            case SettingsSpec.ACTION_EYE_VERTICAL_PLUS:
                adjustEyeVertical(1);
                break;
            case SettingsSpec.ACTION_SWAP_EYES_TOGGLE:
                settings.setSwapEyes(!settings.isSwapEyes());
                applyCalibrationFromSettings();
                rebuildSettingsPanelTexture();
                break;
            case SettingsSpec.ACTION_CLOSE:
                settingsOpen = false;
                break;
            default:
                break;
        }
    }

    private void toggleGamesMenu() {
        if (gamesOpen) {
            closeGamesMenu();
            return;
        }
        if (!gameRenderer.isInitialized()) {
            Log.w(TAG, "Game renderer is not available");
            return;
        }
        if (gameOpen) {
            closeGameMode();
        }
        if (drawingOpen) {
            closeDrawing();
        }
        if (environmentOpen) {
            closeEnvironmentPanel();
        }
        settingsOpen = false;
        gamesOnScreen = false;
        cancelBrowserTouch();
        if (browserController != null) {
            browserController.dismissKeyboardForOverlay();
        }
        gamesOpen = true;
        rebuildGamesPanelTexture();
    }

    private void closeGamesMenu() {
        if (!gamesOpen) {
            return;
        }
        gamesOpen = false;
        gamesOnScreen = false;
        if (gamesPanelTexture != null) {
            gamesPanelTexture.release();
            gamesPanelTexture = null;
        }
    }

    private void rebuildGamesPanelTexture() {
        if (gamesPanelTexture != null) {
            gamesPanelTexture.release();
            gamesPanelTexture = null;
        }
        try {
            gamesPanelTexture = LabelTexture.createGamesPanel(context);
        } catch (Throwable t) {
            Log.w(TAG, "Could not create games panel", t);
            gamesPanelTexture = null;
        }
    }

    private void rebuildDrawingBackground() {
        if (drawingBackgroundTexture != null) {
            drawingBackgroundTexture.release();
            drawingBackgroundTexture = null;
        }
        try {
            drawingBackgroundTexture = LabelTexture.createDrawingBackground(
                    context, drawingShownColor, drawingShownEraser);
        } catch (Throwable t) {
            Log.w(TAG, "Could not create drawing background", t);
            drawingBackgroundTexture = null;
        }
    }

    private void startGame(boolean sandboxMode, boolean climbMode) {
        if (!gameRenderer.isInitialized()) {
            return;
        }
        if (gamesOpen) {
            closeGamesMenu();
        }
        if (drawingOpen) {
            closeDrawing();
        }
        settingsOpen = false;
        cancelBrowserTouch();
        if (browserController != null) {
            browserController.dismissKeyboardForOverlay();
        }
        gameRenderer.setGameMode(sandboxMode, climbMode);
        if (climbMode) {
            recenterRequested = true;
        }
        if (gameHudTexture != null) {
            gameHudTexture.release();
            gameHudTexture = null;
        }
        gameHudText = null;
        gameOpen = true;
    }

    private void startDrawing() {
        if (gamesOpen) {
            closeGamesMenu();
        }
        if (gameOpen) {
            closeGameMode();
        }
        if (settingsOpen) {
            settingsOpen = false;
        }
        if (environmentOpen) {
            closeEnvironmentPanel();
        }
        cancelBrowserTouch();
        if (browserController != null) {
            browserController.dismissKeyboardForOverlay();
        }
        drawingOnScreen = false;
        drawingWallNeedsCenter = true;
        drawingOpen = true;
    }

    private void closeDrawing() {
        if (!drawingOpen) {
            return;
        }
        drawingOpen = false;
        drawingOnScreen = false;
        drawingController.onPinchUp();
    }

    private void closeGameMode() {
        if (!gameOpen) {
            return;
        }
        gameOpen = false;
        gameRenderer.cancelInteraction();
        if (gameHudTexture != null) {
            gameHudTexture.release();
            gameHudTexture = null;
        }
        gameHudText = null;
    }

    private void toggleSettingsPanel() {
        if (settingsOpen) {
            settingsOpen = false;
            return;
        }
        if (gameOpen) {
            closeGameMode();
        }
        if (gamesOpen) {
            closeGamesMenu();
        }
        if (drawingOpen) {
            closeDrawing();
        }
        if (environmentOpen) {
            closeEnvironmentPanel();
        }
        settingsOpen = true;
        settingsOnScreen = false;
        cancelBrowserTouch();
        if (browserController != null) {
            browserController.dismissKeyboardForOverlay();
        }
        rebuildSettingsPanelTexture();
    }

    private void openEnvironmentPanel() {
        if (settingsOpen) {
            settingsOpen = false;
        }
        if (gamesOpen) {
            closeGamesMenu();
        }
        if (drawingOpen) {
            closeDrawing();
        }
        cancelBrowserTouch();
        menuDragging = false;
        environmentOpen = true;
        environmentOnScreen = false;
        environmentSliderDragging = false;
        if (browserController != null) {
            browserController.dismissKeyboardForOverlay();
        }
        rebuildEnvironmentPanelTexture();
    }

    private void closeEnvironmentPanel() {
        environmentOpen = false;
        environmentOnScreen = false;
        environmentSliderDragging = false;
        pointerEnvironmentHit = false;
    }

    private void rebuildEnvironmentPanelTexture() {
        int selected = (int) clamp(settings.getEnvironmentMap(), 0,
                EnvironmentSpec.MAP_COUNT - 1);
        int dim = (int) clamp(settings.getBackgroundDimPercent(), 0, 100);
        if (environmentPanelTexture != null) {
            environmentPanelTexture.release();
            environmentPanelTexture = null;
        }
        try {
            environmentPanelTexture = LabelTexture.createEnvironmentPanel(
                    context, selected, dim);
        } catch (Throwable t) {
            Log.w(TAG, "Could not create VR background panel", t);
            environmentPanelTexture = null;
        }
    }

    private boolean isEnvironmentAction(int action) {
        return action == EnvironmentSpec.ACTION_CLOSE
                || action == EnvironmentSpec.ACTION_DIM_SLIDER
                || (action >= EnvironmentSpec.ACTION_MAP_BASE
                && action < EnvironmentSpec.ACTION_MAP_BASE
                + EnvironmentSpec.MAP_COUNT);
    }

    private void performEnvironmentAction(int action) {
        if (action == EnvironmentSpec.ACTION_CLOSE) {
            closeEnvironmentPanel();
            return;
        }
        if (action >= EnvironmentSpec.ACTION_MAP_BASE
                && action < EnvironmentSpec.ACTION_MAP_BASE
                + EnvironmentSpec.MAP_COUNT) {
            selectEnvironmentMap(action - EnvironmentSpec.ACTION_MAP_BASE);
        }
    }

    private void selectEnvironmentMap(int index) {
        if (index < 0 || index >= EnvironmentSpec.MAP_COUNT) {
            return;
        }
        if (gameRenderer != null) {
            gameRenderer.setEnvironmentMap(index);
        }
        settings.setEnvironmentMap(index);
        rebuildEnvironmentPanelTexture();
    }

    private void updateEnvironmentDimFromPointer() {
        if (!environmentOpen || !pointerEnvironmentHit) {
            return;
        }
        float pixelX = clamp(pointerEnvironmentUv[0], 0f, 1f)
                * EnvironmentSpec.WIDTH;
        float t = (pixelX - EnvironmentSpec.DIM_TRACK_RECT[0])
                / (EnvironmentSpec.DIM_TRACK_RECT[2]
                - EnvironmentSpec.DIM_TRACK_RECT[0]);
        int percent = (int) Math.round(clamp(t, 0f, 1f) * 20f) * 5;
        if (percent == settings.getBackgroundDimPercent()) {
            return;
        }
        settings.setBackgroundDimPercent(percent);
        rebuildEnvironmentPanelTexture();
    }

    private void rebuildSettingsPanelTexture() {
        if (settingsPanelTexture != null) {
            settingsPanelTexture.release();
            settingsPanelTexture = null;
        }
        try {
            settingsPanelTexture = LabelTexture.createSettingsPanel(context, settings);
        } catch (Throwable t) {
            Log.w(TAG, "Could not create settings panel", t);
            settingsPanelTexture = null;
        }
    }

    private void toggleEnvironment() {
        settings.setVrEnvironment(!settings.isVrEnvironment());
        vrEnvironment = settings.isVrEnvironment();
        if (settingsOpen) {
            rebuildSettingsPanelTexture();
        }
    }

    /** The climbing game always runs in a full virtual world, never passthrough. */
    private boolean isFullVrScene() {
        return vrEnvironment
                || (gameOpen && gameRenderer != null && gameRenderer.isClimbMode());
    }

    private void toggleMonoView() {
        monoView = !monoView;
        settings.setMonoView(monoView);
        if (screenWidth > 2 && screenHeight > 2) {
            eyeWidth = monoView ? screenWidth : screenWidth / 2;
            eyeHeight = screenHeight;
            createFramebuffers();
            arCoreGeometryDirty = true;
            arCoreUvsValid = false;
            arCoreHandRotation = -1;
        }
    }

    private void adjustIpd(int delta) {
        int value = (int) clamp(settings.getIpdMm() + delta,
                Settings.MIN_IPD_MM, Settings.MAX_IPD_MM);
        settings.setIpdMm(value);
        applyCalibrationFromSettings();
        rebuildSettingsPanelTexture();
    }

    private void adjustLens(int delta) {
        int value = (int) clamp(settings.getLensPercent() + delta, 0f, 60f);
        settings.setLensPercent(value);
        applyCalibrationFromSettings();
        rebuildSettingsPanelTexture();
    }

    private void adjustScale(int delta) {
        int value = (int) clamp(settings.getScalePercent() + delta, 80f, 120f);
        settings.setScalePercent(value);
        applyCalibrationFromSettings();
        rebuildSettingsPanelTexture();
    }

    private void adjustScreenDistance(int delta) {
        int value = (int) clamp(settings.getScreenDistanceCm() + delta,
                Settings.MIN_SCREEN_DISTANCE_CM, Settings.MAX_SCREEN_DISTANCE_CM);
        settings.setScreenDistanceCm(value);
        applyCalibrationFromSettings();
        alignUiPending = true;
        rebuildSettingsPanelTexture();
    }

    private void adjustScreenSize(int delta) {
        int value = (int) clamp(settings.getScreenSizePercent() + delta,
                Settings.MIN_SCREEN_SIZE_PCT, Settings.MAX_SCREEN_SIZE_PCT);
        settings.setScreenSizePercent(value);
        applyCalibrationFromSettings();
        alignUiPending = true;
        rebuildSettingsPanelTexture();
    }

    private void adjustScreenOffsetX(int delta) {
        int value = (int) clamp(settings.getScreenOffsetXCm() + delta,
                Settings.MIN_SCREEN_OFFSET_CM, Settings.MAX_SCREEN_OFFSET_CM);
        settings.setScreenOffsetXCm(value);
        applyCalibrationFromSettings();
        alignUiPending = true;
        rebuildSettingsPanelTexture();
    }

    private void adjustScreenOffsetY(int delta) {
        int value = (int) clamp(settings.getScreenOffsetYCm() + delta,
                Settings.MIN_SCREEN_OFFSET_CM, Settings.MAX_SCREEN_OFFSET_CM);
        settings.setScreenOffsetYCm(value);
        applyCalibrationFromSettings();
        alignUiPending = true;
        rebuildSettingsPanelTexture();
    }

    private void adjustEyeVertical(int delta) {
        int value = (int) clamp(settings.getEyeVerticalMm() + delta,
                Settings.MIN_EYE_VERTICAL_MM, Settings.MAX_EYE_VERTICAL_MM);
        settings.setEyeVerticalMm(value);
        applyCalibrationFromSettings();
        rebuildSettingsPanelTexture();
    }

    private void adjustScreenConvergence(int delta) {
        int value = (int) clamp(settings.getScreenConvergencePercent() + delta,
                Settings.MIN_SCREEN_CONVERGENCE_PCT,
                Settings.MAX_SCREEN_CONVERGENCE_PCT);
        settings.setScreenConvergencePercent(value);
        applyCalibrationFromSettings();
        rebuildSettingsPanelTexture();
    }

    private void cycleCameraRotation() {
        int current = settings.getCameraRotation();
        int next;
        if (current < 0) {
            next = 0;
        } else if (current >= 270) {
            next = -1;
        } else {
            next = current + 90;
        }
        settings.setCameraRotation(next);
        updateCameraRotation();
        rebuildSettingsPanelTexture();
    }

    private void drawPanelHighlight(float[] center, float width, float height,
                                    float[] pixelRect, float texWidth, float texHeight,
                                    float alpha, float[] view, float[] proj) {
        drawPanelHighlight(center, width, height, pixelRect, texWidth, texHeight,
                alpha, 0f, view, proj);
    }

    private void drawPanelHighlight(float[] center, float width, float height,
                                    float[] pixelRect, float texWidth, float texHeight,
                                    float alpha, float yaw, float[] view, float[] proj) {
        if (pixelRect == null || texWidth <= 0f || texHeight <= 0f) {
            return;
        }
        drawPanelColorRect(center, width, height,
                pixelRect[0] / texWidth, pixelRect[1] / texHeight,
                pixelRect[2] / texWidth, pixelRect[3] / texHeight,
                0.36f, 0.88f, 0.95f, alpha, yaw, view, proj);
    }

    private void drawMenuPanel(float[] view, float[] proj) {
        LabelTexture pageTexture = currentPageTexture();
        if (pageTexture == null) {
            return;
        }
        drawPanelTextureRect(pageTexture.textureId,
                menuWorld, menuWorldWidth, menuWorldHeight,
                0f, 0f, 1f, 1f, view, proj);
        if (hoverTarget == TARGET_MENU_DRAG) {
            drawPanelHighlight(menuWorld, menuWorldWidth, menuWorldHeight,
                    VrMenuSpec.DOCK_HANDLE_RECT,
                    VrMenuSpec.DOCK_WIDTH, VrMenuSpec.DOCK_HEIGHT,
                    0.10f, view, proj);
        } else if (hoverTarget != VrMenuSpec.ACTION_NONE) {
            int[] actions = currentPageActions();
            for (int i = 0; i < actions.length; i++) {
                if (actions[i] != VrMenuSpec.ACTION_NONE
                        && actions[i] == hoverTarget) {
                    drawPanelHighlight(menuWorld, menuWorldWidth, menuWorldHeight,
                            VrMenuSpec.DOCK_BUTTON_RECTS[i],
                            VrMenuSpec.DOCK_WIDTH, VrMenuSpec.DOCK_HEIGHT,
                            0.22f, view, proj);
                    break;
                }
            }
        }
    }

    private void drawBrowserPanel(float[] view, float[] proj) {
        if (!browserVisible || browserController == null
                || browserTextureId == 0 || settingsOpen || gameOpen
                || gamesOpen || drawingOpen || environmentOpen) {
            return;
        }
        drawPanelTextureRect(browserTextureId,
                browserWorld, browserWorldWidth, browserWorldHeight,
                0f, 0f, 1f, 1f, browserYaw, view, proj);
    }

    private void drawSettingsPanel(float[] view, float[] proj) {
        if (settingsPanelTexture == null) {
            return;
        }
        drawPanelTextureRect(settingsPanelTexture.textureId,
                browserWorld, settingsWorldWidth, settingsWorldHeight,
                0f, 0f, 1f, 1f, browserYaw, view, proj);
        if (hoverTarget == VrMenuSpec.ACTION_NONE) {
            return;
        }
        for (int i = 0; i < SettingsSpec.CONTROL_ACTIONS.length; i++) {
            if (SettingsSpec.CONTROL_ACTIONS[i] == hoverTarget) {
                drawPanelHighlight(browserWorld,
                        settingsWorldWidth, settingsWorldHeight,
                        SettingsSpec.CONTROL_RECTS[i],
                        SettingsSpec.WIDTH, SettingsSpec.HEIGHT,
                        0.18f, browserYaw, view, proj);
                return;
            }
        }
    }

    private void drawEnvironmentPanel(float[] view, float[] proj) {
        if (environmentPanelTexture == null) {
            return;
        }
        drawPanelTextureRect(environmentPanelTexture.textureId,
                browserWorld, environmentWorldWidth, environmentWorldHeight,
                0f, 0f, 1f, 1f, browserYaw, view, proj);
        if (hoverTarget == EnvironmentSpec.ACTION_CLOSE) {
            drawPanelHighlight(browserWorld,
                    environmentWorldWidth, environmentWorldHeight,
                    EnvironmentSpec.CLOSE_RECT,
                    EnvironmentSpec.WIDTH, EnvironmentSpec.HEIGHT,
                    0.18f, browserYaw, view, proj);
            return;
        }
        if (hoverTarget == EnvironmentSpec.ACTION_DIM_SLIDER) {
            drawPanelHighlight(browserWorld,
                    environmentWorldWidth, environmentWorldHeight,
                    EnvironmentSpec.DIM_TOUCH_RECT,
                    EnvironmentSpec.WIDTH, EnvironmentSpec.HEIGHT,
                    0.12f, browserYaw, view, proj);
            return;
        }
        if (hoverTarget >= EnvironmentSpec.ACTION_MAP_BASE
                && hoverTarget < EnvironmentSpec.ACTION_MAP_BASE
                + EnvironmentSpec.MAP_COUNT) {
            int index = hoverTarget - EnvironmentSpec.ACTION_MAP_BASE;
            drawPanelHighlight(browserWorld,
                    environmentWorldWidth, environmentWorldHeight,
                    EnvironmentSpec.MAP_CARD_RECTS[index],
                    EnvironmentSpec.WIDTH, EnvironmentSpec.HEIGHT,
                    0.16f, browserYaw, view, proj);
        }
    }

    private void drawGamesPanel(float[] view, float[] proj) {
        if (gamesPanelTexture == null) {
            return;
        }
        drawPanelTextureRect(gamesPanelTexture.textureId,
                browserWorld, gamesWorldWidth, gamesWorldHeight,
                0f, 0f, 1f, 1f, browserYaw, view, proj);
        if (hoverTarget == GamesSpec.ACTION_NONE) {
            return;
        }
        int hoverIndex = -1;
        for (int i = 0; i < GamesSpec.OPTION_ACTIONS.length; i++) {
            if (hoverTarget == GamesSpec.OPTION_ACTIONS[i]) {
                hoverIndex = i;
                break;
            }
        }
        if (hoverIndex >= 0) {
            drawPanelHighlight(browserWorld,
                    gamesWorldWidth, gamesWorldHeight,
                    GamesSpec.OPTION_RECTS[hoverIndex],
                    GamesSpec.WIDTH, GamesSpec.HEIGHT,
                    0.18f, browserYaw, view, proj);
        } else if (hoverTarget == GamesSpec.ACTION_CLOSE) {
            drawPanelHighlight(browserWorld,
                    gamesWorldWidth, gamesWorldHeight,
                    GamesSpec.CLOSE_RECT,
                    GamesSpec.WIDTH, GamesSpec.HEIGHT,
                    0.18f, browserYaw, view, proj);
        }
    }

    private void drawDrawingPanel(float[] view, float[] proj) {
        if (drawingBackgroundTexture == null) {
            return;
        }
        drawPanelTextureRect(drawingBackgroundTexture.textureId,
                drawingWallCenter, wallWorldWidth, wallWorldHeight,
                0f, 0f, 1f, 1f, view, proj);
        int strokeTexture = drawingController.getTextureId();
        if (strokeTexture != 0) {
            drawPanelTextureRect(strokeTexture,
                    drawingWallCenter, wallWorldWidth, wallWorldHeight,
                    0f, 0f, 1f, 1f, view, proj);
        }
    }

    private void preparePanelQuad(float[] center, float width, float height,
                                  float u0, float v0, float u1, float v1) {
        preparePanelQuad(center, width, height, u0, v0, u1, v1, 0f);
    }

    private void preparePanelQuad(float[] center, float width, float height,
                                  float u0, float v0, float u1, float v1,
                                  float yaw) {
        float rightX = (float) Math.cos(yaw);
        float rightZ = -(float) Math.sin(yaw);
        float x0 = center[0] + rightX * (u0 - 0.5f) * width;
        float x1 = center[0] + rightX * (u1 - 0.5f) * width;
        float z0 = center[2] + rightZ * (u0 - 0.5f) * width;
        float z1 = center[2] + rightZ * (u1 - 0.5f) * width;
        float yTop = center[1] + (0.5f - v0) * height;
        float yBottom = center[1] + (0.5f - v1) * height;
        panelQuadBuffer.position(0);
        panelQuadBuffer.put(new float[]{
                x0, yBottom, z0, 0f, 1f,
                x1, yBottom, z1, 1f, 1f,
                x0, yTop, z0, 0f, 0f,
                x1, yTop, z1, 1f, 0f
        });
        panelQuadBuffer.position(0);
    }

    private void drawPanelTextureRect(int textureId,
                                      float[] center, float width, float height,
                                      float u0, float v0, float u1, float v1,
                                      float[] view, float[] proj) {
        drawPanelTextureRect(textureId, center, width, height,
                u0, v0, u1, v1, 0f, view, proj);
    }

    private void drawPanelTextureRect(int textureId,
                                      float[] center, float width, float height,
                                      float u0, float v0, float u1, float v1,
                                      float yaw, float[] view, float[] proj) {
        if (textureId == 0) {
            return;
        }
        preparePanelQuad(center, width, height, u0, v0, u1, v1, yaw);
        Matrix.multiplyMM(panelMvp, 0, proj, 0, view, 0);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(panelTextureProgram);
        GLES20.glUniformMatrix4fv(panelTextureMvpLoc, 1, false, panelMvp, 0);
        GLES20.glUniform1i(panelTextureLoc, 0);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 20,
                panelQuadBuffer);
        panelQuadBuffer.position(3);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 20,
                panelQuadBuffer);
        panelQuadBuffer.position(0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private void drawPanelColorRect(float[] center, float width, float height,
                                    float u0, float v0, float u1, float v1,
                                    float r, float g, float b, float a,
                                    float[] view, float[] proj) {
        drawPanelColorRect(center, width, height, u0, v0, u1, v1,
                r, g, b, a, 0f, view, proj);
    }

    private void drawPanelColorRect(float[] center, float width, float height,
                                    float u0, float v0, float u1, float v1,
                                    float r, float g, float b, float a,
                                    float yaw, float[] view, float[] proj) {
        preparePanelQuad(center, width, height, u0, v0, u1, v1, yaw);
        Matrix.multiplyMM(panelMvp, 0, proj, 0, view, 0);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(panelColorProgram);
        GLES20.glUniformMatrix4fv(panelColorMvpLoc, 1, false, panelMvp, 0);
        GLES20.glUniform4f(panelColorLoc, r, g, b, a);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 20,
                panelQuadBuffer);
        panelQuadBuffer.position(3);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 20,
                panelQuadBuffer);
        panelQuadBuffer.position(0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void drawPointerHud() {
        if (!pointerVisible) {
            return;
        }

        float outerPx = Math.max(4f, eyeHeight * 0.008f);
        float innerPx = Math.max(2f, outerPx * 0.45f);
        float outerX = outerPx * 2f / eyeWidth;
        float outerY = outerPx * 2f / eyeHeight;
        float innerX = innerPx * 2f / eyeWidth;
        float innerY = innerPx * 2f / eyeHeight;
        drawFlatRect(pointerNdc[0] - outerX, pointerNdc[1] - outerY,
                pointerNdc[0] + outerX, pointerNdc[1] + outerY,
                0.02f, 0.05f, 0.10f, 0.86f);
        if (hoverTarget != VrMenuSpec.ACTION_NONE || pointerOverBrowser
                || screenResizeHover) {
            drawFlatRect(pointerNdc[0] - innerX, pointerNdc[1] - innerY,
                    pointerNdc[0] + innerX, pointerNdc[1] + innerY,
                    1f, 1f, 1f, 0.98f);
        } else {
            drawFlatRect(pointerNdc[0] - innerX, pointerNdc[1] - innerY,
                    pointerNdc[0] + innerX, pointerNdc[1] + innerY,
                    0.36f, 0.88f, 0.95f, 0.95f);
        }
    }

    private void drawTextureRect(int textureId, float left, float bottom,
                                 float right, float top) {
        if (textureId == 0) {
            return;
        }
        hudQuadBuffer.position(0);
        hudQuadBuffer.put(new float[]{
                left, bottom, 0f, 1f,
                right, bottom, 1f, 1f,
                left, top, 0f, 0f,
                right, top, 1f, 0f
        });
        hudQuadBuffer.position(0);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(hudTextureProgram);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, hudQuadBuffer);
        hudQuadBuffer.position(2);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, hudQuadBuffer);
        hudQuadBuffer.position(0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
        GLES20.glUniform1i(hudTextureLoc, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private void drawHudLabel(LabelTexture label, float centerX, float centerY,
                              float widthNdc, float aspect) {
        float heightNdc = widthNdc * aspect / label.aspect;
        float hw = widthNdc * 0.5f;
        float hh = heightNdc * 0.5f;
        hudQuadBuffer.position(0);
        hudQuadBuffer.put(new float[]{
                centerX - hw, centerY - hh, 0f, 1f,
                centerX + hw, centerY - hh, 1f, 1f,
                centerX - hw, centerY + hh, 0f, 0f,
                centerX + hw, centerY + hh, 1f, 0f
        });
        hudQuadBuffer.position(0);

        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(hudTextureProgram);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, hudQuadBuffer);
        hudQuadBuffer.position(2);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, hudQuadBuffer);
        hudQuadBuffer.position(0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, label.textureId);
        GLES20.glUniform1i(hudTextureLoc, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private void drawFlatRect(float x0, float y0, float x1, float y1,
                              float r, float g, float b, float a) {
        handVertexBuffer.position(0);
        handVertexBuffer.put(new float[]{
                x0, y0, x1, y0, x1, y1,
                x0, y0, x1, y1, x0, y1
        });
        handVertexBuffer.position(0);
        GLES20.glUseProgram(handProgram);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glUniform4f(handColorLoc, r, g, b, a);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, handVertexBuffer);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
    }

    private void updateStatusBar(long nowNs) {
        if (statusBarTexture != null && nowNs - lastStatusBarUpdateNs < STATUS_UPDATE_NS) {
            return;
        }
        lastStatusBarUpdateNs = nowNs;
        String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
        int battery = -1;
        try {
            BatteryManager batteryManager =
                    (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
            if (batteryManager != null) {
                battery = batteryManager.getIntProperty(
                        BatteryManager.BATTERY_PROPERTY_CAPACITY);
            }
        } catch (Throwable ignored) {
        }
        String batteryText = battery >= 0 ? battery + "%" : "—";
        String mode = context.getString(arCoreMode
                ? R.string.status_mode_6dof
                : R.string.status_mode_3dof);
        if (monoView) {
            mode += " · " + context.getString(R.string.status_mode_mono);
        }
        String desired = time + "  ·  " + batteryText + "  ·  " + mode;
        if (desired.equals(statusBarText) && statusBarTexture != null) {
            return;
        }
        if (statusBarTexture != null) {
            statusBarTexture.release();
            statusBarTexture = null;
        }
        try {
            statusBarTexture = LabelTexture.createStatus(desired);
            statusBarText = desired;
        } catch (Throwable t) {
            Log.w(TAG, "Could not create status bar", t);
            statusBarText = null;
        }
    }

    private void updateGameHud() {
        if (!gameOpen || !gameRenderer.isInitialized()) {
            return;
        }
        String desired;
        if (gameRenderer.isClimbMode()) {
            int meters = gameRenderer.getClimbHeightMeters();
            if (gameRenderer.isClimbFinished()) {
                desired = context.getString(R.string.game_hud_climb_done, meters);
            } else if (gameRenderer.isClimbFalling()) {
                desired = context.getString(R.string.game_hud_climb_fall, meters);
            } else {
                desired = context.getString(R.string.game_hud_climb,
                        meters, gameRenderer.getClimbHeldCount());
            }
        } else if (gameRenderer.isSandboxMode()) {
            desired = context.getString(R.string.game_hud_sandbox);
        } else {
            String flow = context.getString(gameRenderer.isTimeStopped()
                    ? R.string.game_time_stop : R.string.game_time_flow);
            desired = context.getString(R.string.game_hud_shooter, gameRenderer.getHits(), flow);
        }
        if (desired.equals(gameHudText) && gameHudTexture != null) {
            return;
        }
        if (gameHudTexture != null) {
            gameHudTexture.release();
            gameHudTexture = null;
        }
        try {
            gameHudTexture = LabelTexture.createGameStatus(desired);
            gameHudText = desired;
        } catch (Throwable t) {
            Log.w(TAG, "Could not create game HUD", t);
            gameHudText = null;
        }
    }

    private void drawStatusBar(float aspect) {
        if (statusBarTexture == null) {
            return;
        }
        drawHudLabel(statusBarTexture, STATUS_CENTER_X, STATUS_CENTER_Y,
                STATUS_WIDTH_NDC, aspect);
    }

    private void updateStatusTexture() {
        String desired;
        if (arCoreMode) {
            desired = arCoreStatus != null
                    ? arCoreStatus
                    : context.getString(R.string.arcore_status_initializing);
        } else {
            desired = errorMessage != null
                    ? errorMessage
                    : context.getString(R.string.camera_starting);
        }
        if (desired.equals(statusText) && statusTexture != null) {
            return;
        }
        if (statusTexture != null) {
            statusTexture.release();
            statusTexture = null;
        }
        try {
            statusTexture = LabelTexture.createMessage(context, desired);
            statusText = desired;
        } catch (Throwable t) {
            Log.w(TAG, "Could not create status label", t);
            statusText = null;
        }
    }

    private void drawStatusOverlay() {
        if (statusTexture == null) {
            return;
        }
        final float aspect = eyeWidth / (float) eyeHeight;
        float widthNdc = 1.8f;
        float heightNdc = widthNdc * aspect / statusTexture.aspect;
        if (heightNdc > 1.3f) {
            heightNdc = 1.3f;
            widthNdc = heightNdc * statusTexture.aspect / aspect;
        }
        float hw = widthNdc * 0.5f;
        float hh = heightNdc * 0.5f;
        hudQuadBuffer.position(0);
        hudQuadBuffer.put(new float[]{
                -hw, -hh, 0f, 1f,
                hw, -hh, 1f, 1f,
                -hw, hh, 0f, 0f,
                hw, hh, 1f, 0f
        });
        hudQuadBuffer.position(0);

        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(hudTextureProgram);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, hudQuadBuffer);
        hudQuadBuffer.position(2);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, hudQuadBuffer);
        hudQuadBuffer.position(0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, statusTexture.textureId);
        GLES20.glUniform1i(hudTextureLoc, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private void drawHandsNdc() {
        if (handNdcCount == 0) {
            return;
        }
        GLES20.glUseProgram(handProgram);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glEnableVertexAttribArray(0);

        final float halfLinePx = Math.max(1.5f, eyeHeight * 0.0022f);
        final float halfJointPx = Math.max(3f, eyeHeight * 0.0042f);
        final float lineScaleX = halfLinePx * 2f / eyeWidth;
        final float lineScaleY = halfLinePx * 2f / eyeHeight;
        final float jointHalfX = halfJointPx * 2f / eyeWidth;
        final float jointHalfY = halfJointPx * 2f / eyeHeight;

        int handOrdinal = 0;
        for (int h = 0; h < handNdcCount; h++) {
            float[] points = handNdcPoints[h];
            int lineCount = 0;
            for (int c = 0; c < HAND_CONNECTIONS.length; c += 2) {
                int a = HAND_CONNECTIONS[c];
                int b = HAND_CONNECTIONS[c + 1];
                float x1 = points[a * 2];
                float y1 = points[a * 2 + 1];
                float x2 = points[b * 2];
                float y2 = points[b * 2 + 1];
                float dx = x2 - x1;
                float dy = y2 - y1;
                // Perpendicular in pixel space, converted back to NDC.
                float px = -dy * eyeHeight;
                float py = dx * eyeWidth;
                float length = (float) Math.sqrt(px * px + py * py);
                if (length < 1e-5f) {
                    continue;
                }
                float nx = px / length * lineScaleX;
                float ny = py / length * lineScaleY;
                lineCount = addQuad(lineVertices, lineCount,
                        x1 + nx, y1 + ny, x1 - nx, y1 - ny, x2 + nx, y2 + ny,
                        x2 - nx, y2 - ny);
            }

            int jointCount = 0;
            for (int i = 0; i < 21; i++) {
                float x = points[i * 2];
                float y = points[i * 2 + 1];
                jointCount = addQuad(jointVertices, jointCount,
                        x - jointHalfX, y - jointHalfY, x + jointHalfX, y - jointHalfY,
                        x + jointHalfX, y + jointHalfY, x - jointHalfX, y + jointHalfY);
            }

            float lr;
            float lg;
            float lb;
            float la;
            float jr;
            float jg;
            float jb;
            if (gameOpen && gameRenderer.isClimbMode() && handNdcFist[h]) {
                lr = 1.00f;
                lg = 0.74f;
                lb = 0.20f;
                la = 1.00f;
                jr = 1.00f;
                jg = 0.95f;
                jb = 0.72f;
            } else if (handNdcPinch[h]) {
                lr = 1.00f;
                lg = 0.36f;
                lb = 0.78f;
                la = 1.00f;
                jr = 1.00f;
                jg = 0.86f;
                jb = 0.95f;
            } else if (handOrdinal == 0) {
                lr = 0.36f;
                lg = 0.90f;
                lb = 0.95f;
                la = 0.92f;
                jr = 0.95f;
                jg = 0.99f;
                jb = 1.00f;
            } else {
                lr = 0.62f;
                lg = 0.55f;
                lb = 1.00f;
                la = 0.92f;
                jr = 0.95f;
                jg = 0.99f;
                jb = 1.00f;
            }

            GLES20.glUniform4f(handColorLoc, lr, lg, lb, la);
            drawHandTriangles(lineVertices, lineCount);
            GLES20.glUniform4f(handColorLoc, jr, jg, jb, 0.96f);
            drawHandTriangles(jointVertices, jointCount);
            handOrdinal++;
        }

        int indicatorLimit = Math.min(handNdcIndicatorCount, handNdcPoints.length);
        for (int h = 0; h < indicatorLimit; h++) {
            boolean active = handNdcMenuGesture[h];
            boolean ready = handNdcMenuGestureReady[h];
            if (active || ready) {
                drawPalmMenuIndicator(handNdcPoints[h], active);
            }
        }
    }

    /**
     * A small "menu gesture" ring on the palm. A dim ring means thumb and
     * little finger are getting close; a bright filled circle means the
     * gesture is active and the menu will toggle.
     */
    private void drawPalmMenuIndicator(float[] points, boolean active) {
        if (points == null || points.length < 36) {
            return;
        }
        float cx = (points[0] + points[10] + points[18] + points[26] + points[34]) / 5f;
        float cy = (points[1] + points[11] + points[19] + points[27] + points[35]) / 5f;
        float palmWidth = (float) Math.hypot(points[34] - points[10],
                points[35] - points[11]);
        float palmLength = (float) Math.hypot(points[18] - points[0],
                points[19] - points[1]);
        float radius = clamp(Math.min(palmWidth, palmLength) * 0.30f,
                0.025f, 0.10f);
        float aspectX = eyeHeight / (float) eyeWidth;
        float rx = radius * aspectX;

        final int segments = 24;
        float fillRadius = radius * (active ? 0.70f : 0.40f);
        int count = 0;
        for (int i = 0; i < segments; i++) {
            double a0 = Math.PI * 2.0 * i / segments;
            double a1 = Math.PI * 2.0 * (i + 1) / segments;
            lineVertices[count++] = cx;
            lineVertices[count++] = cy;
            lineVertices[count++] = cx + (float) Math.cos(a0) * rx * (fillRadius / radius);
            lineVertices[count++] = cy + (float) Math.sin(a0) * fillRadius;
            lineVertices[count++] = cx + (float) Math.cos(a1) * rx * (fillRadius / radius);
            lineVertices[count++] = cy + (float) Math.sin(a1) * fillRadius;
        }
        GLES20.glUniform4f(handColorLoc, 0.20f, 0.90f, 1.00f,
                active ? 0.72f : 0.30f);
        drawHandTriangles(lineVertices, count);

        float ringInner = radius * 0.76f;
        count = 0;
        for (int i = 0; i < segments; i++) {
            double a0 = Math.PI * 2.0 * i / segments;
            double a1 = Math.PI * 2.0 * (i + 1) / segments;
            float cos0 = (float) Math.cos(a0);
            float sin0 = (float) Math.sin(a0);
            float cos1 = (float) Math.cos(a1);
            float sin1 = (float) Math.sin(a1);
            count = addQuad(lineVertices, count,
                    cx + cos0 * rx, cy + sin0 * radius,
                    cx + cos1 * rx, cy + sin1 * radius,
                    cx + cos1 * rx * 0.76f, cy + sin1 * ringInner,
                    cx + cos0 * rx * 0.76f, cy + sin0 * ringInner);
        }
        GLES20.glUniform4f(handColorLoc, active ? 0.94f : 0.45f,
                active ? 1.00f : 0.92f, 1.00f, active ? 0.98f : 0.72f);
        drawHandTriangles(lineVertices, count);
    }

    private void drawPointerBeam() {
        if (!pointerVisible || handNdcCount <= 0) {
            return;
        }
        float ox = handNdcPoints[0][5 * 2];
        float oy = handNdcPoints[0][5 * 2 + 1];
        float ex = pointerNdc[0];
        float ey = pointerNdc[1];
        float dx = ex - ox;
        float dy = ey - oy;
        float px = -dy * eyeHeight;
        float py = dx * eyeWidth;
        float length = (float) Math.sqrt(px * px + py * py);
        if (length < 1e-5f) {
            return;
        }
        float halfPx = Math.max(1.2f, eyeHeight * 0.0016f);
        float nx = px / length * (halfPx * 2f / eyeWidth);
        float ny = py / length * (halfPx * 2f / eyeHeight);
        int count = addQuad(lineVertices, 0,
                ox + nx, oy + ny, ox - nx, oy - ny, ex + nx, ey + ny, ex - nx, ey - ny);
        GLES20.glUseProgram(handProgram);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(false);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glUniform4f(handColorLoc, 1f, 0.72f, 0.25f, 0.55f);
        drawHandTriangles(lineVertices, count);
    }

    private void drawHandTriangles(float[] vertices, int floatCount) {
        if (floatCount <= 0) {
            return;
        }
        handVertexBuffer.position(0);
        handVertexBuffer.put(vertices, 0, floatCount);
        handVertexBuffer.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, handVertexBuffer);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, floatCount / 2);
    }

    /** Six vertices (two triangles) for a quad; returns the new float count. */
    private static int addQuad(float[] out, int count,
                               float x0, float y0, float x1, float y1,
                               float x2, float y2, float x3, float y3) {
        out[count++] = x0;
        out[count++] = y0;
        out[count++] = x1;
        out[count++] = y1;
        out[count++] = x2;
        out[count++] = y2;
        out[count++] = x0;
        out[count++] = y0;
        out[count++] = x2;
        out[count++] = y2;
        out[count++] = x3;
        out[count++] = y3;
        return count;
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }

    /**
     * A camera SurfaceTexture matrix normally maps the raw buffer to the
     * device's natural orientation. A quarter turn shows up as non-zero
     * off-diagonal entries in its 2x2 linear part. For 0/180-degree sensors
     * there is no visible quarter turn to compensate, so the helper reports
     * true (the usual behavior) and the normal math applies.
     */
    private static boolean textureHandlesSensorTurn(float[] matrix, int sensorOrientation) {
        int s = OrientationHelper.normalizeDegrees(sensorOrientation);
        if (s == 90 || s == 270) {
            return Math.abs(matrix[1]) + Math.abs(matrix[4]) > 1e-3f;
        }
        return true;
    }
}
