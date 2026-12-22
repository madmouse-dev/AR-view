package com.arview.cardboard.gl;

import android.content.Context;
import android.media.AudioManager;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.util.Log;

import com.arview.cardboard.OrientationHelper;
import com.arview.cardboard.R;
import com.arview.cardboard.Settings;
import com.arview.cardboard.browser.BrowserController;
import com.arview.cardboard.camera.CameraController;
import com.arview.cardboard.hands.HandState;
import com.arview.cardboard.hands.HandTracker;
import com.arview.cardboard.input.HandPointer;
import com.arview.cardboard.tracking.PoseHistory;
import com.google.ar.core.Session;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * The frame loop: takes the picture and the head pose, turns hands, gaze or
 * touch into one pointer, lets {@link Shell} react and draws both eyes.
 *
 * GLSurfaceView callbacks and queued events run on the GL thread. Setters for
 * the camera, sensors and display may be called from any thread.
 */
public final class ArRenderer implements GLSurfaceView.Renderer {
    private static final String TAG = "ARViewRenderer";
    /** From the start of drawing to the light of the display. */
    private static final long DISPLAY_AHEAD_NS = 16_000_000L;
    private static final long SETTLE_NS = 1_200_000_000L;
    private static final long GAZE_AFTER_NS = 700_000_000L;
    private static final float NEAR = 0.08f;
    private static final float FAR = 100f;

    private final Context context;
    private final Settings settings;
    private final HandTracker handTracker;
    private final PoseHistory poses = new PoseHistory();
    private final CameraFeed camera;
    private final ArCoreFeed arCore;
    private final Quads quads = new Quads();
    private final EyeBuffers eyes = new EyeBuffers();
    private final GameRenderer games;
    private final Shell shell;
    private final HandState hands = new HandState();
    private final HandPointer handPointer = new HandPointer();
    private final Shell.Pointer pointer = new Shell.Pointer();
    private final AudioManager audio;
    private volatile Runnable exitAction;
    private volatile int displayRotation;

    private boolean initialized;
    private int screenWidth;
    private int screenHeight;
    private boolean mono;
    private boolean resizePending;
    private boolean recenterPending = true;
    private long lastFrameNs;
    private long lastHandNs;
    private int pointerTrack = -1;

    private int sceneWidth;
    private int sceneHeight;
    private int sceneX;
    private int sceneY;
    private float sceneAspect = 1f;

    private boolean touchDown;
    private boolean touchLatched;
    private float touchX;
    private float touchY;
    private boolean triggerDown;
    private boolean triggerLatched;

    private final float[] sensor = new float[9];
    private final float[] camToWorld = new float[16];
    private final float[] start = new float[16];
    private boolean startSet;
    /** Until then the windows follow the gaze: a sensor that just woke up drifts. */
    private long settleUntilNs;
    private volatile boolean cameraWanted;
    private final float[] headView = new float[16];
    private final float[] projection = new float[16];
    private final float[] eyeView = new float[16];
    private final float[] lostCamToWorld = new float[16];
    private final float[] lostHeadView = new float[16];
    private boolean haveLostPose;
    private final float[] scratch = new float[16];
    private final float[] scratch2 = new float[16];
    private final float[] gamePoints = new float[42];
    private final boolean[] gameFist = new boolean[2];
    private final boolean[] gamePresent = new boolean[2];
    private int gamePrimary;
    private final float[][] gameHands = new float[2][];
    private final float[] point = new float[4];
    private final float[] clip = new float[4];

    public ArRenderer(Context context, Settings settings, HandTracker handTracker,
                      Session session, BrowserController browser) {
        this.context = context;
        this.settings = settings;
        this.handTracker = handTracker;
        audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        arCore = session == null ? null : new ArCoreFeed(context, session, handTracker);
        camera = new CameraFeed(context, degrees -> {
            if (handTracker != null) {
                handTracker.setCameraRotation(degrees);
            }
        });
        camera.setRotationSetting(settings.getCameraRotation());
        games = new GameRenderer(context, true);
        mono = settings.isMonoView();
        shell = new Shell(context, settings, browser, games, new Shell.Host() {
            @Override
            public void recenter() {
                recenterPending = true;
            }

            @Override
            public void exit() {
                Runnable action = exitAction;
                if (action != null) {
                    action.run();
                }
            }

            @Override
            public void gamePress() {
                games.onPinchDown(headView, projection, gameHands, gamePresent, gamePrimary);
            }

            @Override
            public void settingsChanged() {
                applySettings();
            }

            @Override
            public void click() {
                if (audio != null) {
                    audio.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.25f);
                }
            }
        });
        Matrix.setIdentityM(start, 0);
        Matrix.setIdentityM(headView, 0);
    }

    public CameraController.Listener cameraListener() {
        return camera;
    }

    public PoseHistory poses() {
        return poses;
    }

    public void setCameraController(CameraController controller) {
        camera.setController(controller);
    }

    public void setExitAction(Runnable action) {
        exitAction = action;
    }

    /** Set by the activity after ARCore's Session.resume() and pause(). */
    public void setArCoreSessionActive(boolean active) {
        if (arCore != null) {
            arCore.setSessionActive(active);
        }
    }

    public void setDisplayRotation(int degrees) {
        displayRotation = OrientationHelper.normalizeDegrees(degrees);
        camera.setDisplayRotation(displayRotation);
        if (arCore != null) {
            arCore.setDisplayRotation(displayRotation);
        }
    }

    // GL thread, through queueEvent().

    public void requestRecenter() {
        recenterPending = true;
    }

    /** @param x,y position on the screen, 0..1 from the top left */
    public void onTouch(boolean down, float x, float y) {
        touchX = x * 2f - 1f;
        touchY = 1f - y * 2f;
        if (down && !touchDown) {
            touchLatched = true;
        }
        touchDown = down;
    }

    /** The volume key works like the button of a Cardboard viewer. */
    public void onTrigger(boolean down) {
        if (down && !triggerDown) {
            triggerLatched = true;
        }
        triggerDown = down;
    }

    /**
     * The camera starts with the next frame. After a pause the GL thread runs
     * queued events before it has a context, so it must not start from one.
     */
    public void resumeCamera() {
        cameraWanted = true;
    }

    private void startCameraIfNeeded() {
        if (arCore == null && initialized) {
            camera.start();
        }
    }

    public void stopCamera() {
        cameraWanted = false;
        if (arCore == null) {
            camera.stop();
        } else {
            arCore.pause();
        }
        shell.cancelInteraction();
        games.pause();
        hands.reset();
        handPointer.reset();
        touchDown = false;
        touchLatched = false;
        triggerDown = false;
        triggerLatched = false;
        haveLostPose = false;
        lastFrameNs = 0L;
    }

    private void applySettings() {
        shell.applySettings();
        camera.setRotationSetting(settings.getCameraRotation());
        games.setEnvironmentMap(settings.getEnvironmentMap());
        if (settings.isMonoView() != mono) {
            mono = settings.isMonoView();
            resizePending = true;
        }
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        PanelTexture.detectSupport();
        quads.init();
        eyes.init();
        camera.init();
        if (arCore != null) {
            arCore.init();
        }
        try {
            games.init();
            games.setEnvironmentMap(settings.getEnvironmentMap());
        } catch (Throwable t) {
            Log.e(TAG, "Could not initialize the games", t);
        }
        shell.init();
        hands.reset();
        handPointer.reset();
        lastFrameNs = 0L;
        initialized = true;
        startCameraIfNeeded();
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        screenWidth = width;
        screenHeight = height;
        resizePending = true;
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        if (!initialized || screenWidth < 2 || screenHeight < 2) {
            return;
        }
        if (cameraWanted) {
            cameraWanted = false;
            startSet = false;
            startCameraIfNeeded();
        }
        if (resizePending || !eyes.isReady()) {
            resizePending = false;
            eyes.resize(screenWidth, screenHeight, mono);
            hands.reset();
        }
        long nowNs = SystemClock.elapsedRealtimeNanos();
        float dt = lastFrameNs == 0L ? 1f / 60f
                : Math.min(0.1f, (nowNs - lastFrameNs) / 1e9f);
        lastFrameNs = nowNs;

        String error = arCore == null ? camera.error() : null;
        // Without a camera the interface still works in the virtual place.
        boolean virtual = settings.isVrEnvironment() || shell.isClimbing() || error != null;
        boolean ready = arCore != null
                ? updateArCorePose(dt, virtual, nowNs)
                : updateSensorPose(virtual, nowNs, error != null);
        if (ready) {
            updateHands(virtual, nowNs, dt);
            updatePointer(nowNs, dt);
            updateGameHands();
            shell.setWarning(error != null ? error : arCore != null ? arCore.status() : null);
            shell.update(dt, headView, projection, pointer, hands);
            if (shell.consumeDragRequest()) {
                handPointer.startDragNow();
            }
            if (shell.isPlaying()) {
                games.update(dt, headView, projection, gameHands, gamePresent, gameFist,
                        gamePrimary);
            }
            virtual = settings.isVrEnvironment() || shell.isClimbing() || error != null;
        } else {
            shell.cancelInteraction();
        }

        for (int eye = 0; eye < (mono ? 1 : 2); eye++) {
            eyes.bind(eye);
            GLES20.glViewport(sceneX, sceneY, sceneWidth, sceneHeight);
            if (ready) {
                drawEye(eye, virtual);
            } else {
                if (arCore != null && !virtual) {
                    arCore.draw();
                }
                GLES20.glViewport(0, 0, eyes.width, eyes.height);
                shell.drawStatus(quads, statusText(), eyes.width / (float) eyes.height,
                        eyes.height);
            }
        }
        float lens = settings.getLensPercent() / 100f;
        eyes.present(lens, lens * 0.35f, settings.getScalePercent() / 100f,
                settings.getScreenConvergencePercent() / 100f);
    }

    private String statusText() {
        String text = arCore != null ? arCore.status() : null;
        return text != null ? text : context.getString(R.string.camera_starting);
    }

    /** The camera picture is shown whole; a virtual place fills the screen. */
    private void fitScene(float aspect) {
        float eyeAspect = eyes.width / (float) eyes.height;
        if (aspect <= 0.01f) {
            aspect = eyeAspect;
        }
        sceneWidth = aspect >= eyeAspect ? eyes.width : Math.round(eyes.height * aspect);
        sceneHeight = aspect >= eyeAspect ? Math.round(eyes.width / aspect) : eyes.height;
        sceneX = (eyes.width - sceneWidth) / 2;
        sceneY = (eyes.height - sceneHeight) / 2;
        sceneAspect = sceneWidth / (float) sceneHeight;
    }

    private boolean sensorPose(long timeNs, float[] out) {
        if (!poses.sample(timeNs, sensor)) {
            return false;
        }
        OrientationHelper.cameraToWorld(sensor, displayRotation, out);
        return true;
    }

    private boolean updateSensorPose(boolean virtual, long nowNs, boolean cameraFailed) {
        camera.updateFrame();
        float eyeAspect = eyes.width / (float) eyes.height;
        fitScene(virtual || mono ? eyeAspect : camera.displayAspect());
        camera.project(sceneAspect);
        Matrix.perspectiveM(projection, 0, camera.fovY, sceneAspect, NEAR, FAR);

        // Over the camera picture, use the pose of the moment it was taken:
        // the windows then stay glued to the room.
        long target = virtual || !camera.isReady() ? nowNs + DISPLAY_AHEAD_NS
                : camera.frameNs();
        boolean tracked = sensorPose(target, camToWorld);
        if (!tracked) {
            Matrix.setIdentityM(camToWorld, 0);
        }
        boolean ready = camera.isReady() || cameraFailed || virtual;
        if (tracked && !startSet && ready) {
            settleUntilNs = nowNs + SETTLE_NS;
        }
        if (ready && (recenterPending || tracked && nowNs < settleUntilNs)
                || tracked && !startSet) {
            recenterPending = false;
            startSet = tracked && ready;
            if (tracked) {
                OrientationHelper.gravityAlignedYaw(camToWorld, 0f, 0f, 1f, start);
            }
            shell.align();
        }
        OrientationHelper.relativeView(camToWorld, start, headView);
        return ready;
    }

    private boolean updateArCorePose(float dt, boolean virtual, long nowNs) {
        fitScene(virtual || mono ? eyes.width / (float) eyes.height : arCore.cameraAspect());
        boolean ready = arCore.update(sceneWidth, sceneHeight, dt,
                recenterPending && arCore.isTracking());
        if (arCore.consumeBaseChange()) {
            recenterPending = false;
            shell.align();
        }
        if (!ready) {
            return false;
        }
        System.arraycopy(arCore.projection, 0, projection, 0, 16);
        System.arraycopy(arCore.headView, 0, headView, 0, 16);
        long pictureNs = arCore.frameNs();
        if (arCore.isTracking()) {
            System.arraycopy(headView, 0, lostHeadView, 0, 16);
            haveLostPose = sensorPose(pictureNs, lostCamToWorld);
            if (virtual && haveLostPose && sensorPose(nowNs + DISPLAY_AHEAD_NS, camToWorld)) {
                // ARCore answers 30 times a second; the gyroscope fills the gaps.
                turnHead();
            }
        } else if (haveLostPose && sensorPose(
                virtual ? nowNs + DISPLAY_AHEAD_NS : pictureNs, camToWorld)) {
            // ARCore is lost: keep turning with the gyroscope until it is back.
            turnHead();
        }
        return true;
    }

    /** Applies the rotation since the last good pose to the head. */
    private void turnHead() {
        Matrix.invertM(scratch, 0, camToWorld, 0);
        Matrix.multiplyMM(scratch2, 0, scratch, 0, lostCamToWorld, 0);
        Matrix.multiplyMM(headView, 0, scratch2, 0, lostHeadView, 0);
    }

    private void updateHands(boolean virtual, long nowNs, float dt) {
        if (handTracker == null || !handTracker.isReady()) {
            hands.reset();
            return;
        }
        long target = virtual ? nowNs + DISPLAY_AHEAD_NS
                : arCore != null ? arCore.frameNs() : camera.frameNs();
        hands.update(handTracker, this::handToNdc, target, dt);
    }

    private boolean handToNdc(HandTracker.Hand hand, float[] out) {
        if (arCore != null) {
            return arCore.imageToNdc(hand.rawPixels, out);
        }
        for (int i = 0; i < 42; i += 2) {
            out[i] = (hand.points[i] - 0.5f) / camera.cropX * 2f;
            out[i + 1] = (0.5f - hand.points[i + 1]) / camera.cropY * 2f;
        }
        return true;
    }

    private void updatePointer(long nowNs, float dt) {
        boolean touch = touchDown || touchLatched;
        boolean trigger = triggerDown || triggerLatched;
        touchLatched = false;
        triggerLatched = false;
        int primary = hands.primary;
        if (primary >= 0) {
            lastHandNs = nowNs;
        }
        if (mono && touch) {
            pointer.source = Shell.Pointer.TOUCH;
            pointer.x = touchX;
            pointer.y = touchY;
            pointer.pressed = true;
            pointer.strength = 1f;
            handPointer.reset();
        } else if (primary >= 0) {
            if (pointerTrack != hands.primaryTrack) {
                pointerTrack = hands.primaryTrack;
                handPointer.reset();
            }
            pointer.pressed = hands.pinch[primary] || trigger || touch;
            handPointer.update(nowNs, dt, hands.points[primary], sceneAspect, pointer.pressed);
            pointer.source = Shell.Pointer.HAND;
            pointer.x = handPointer.x;
            pointer.y = handPointer.y;
            pointer.strength = pointer.pressed ? 1f : hands.pinchStrength[primary];
        } else {
            handPointer.reset();
            pointer.pressed = trigger || touch;
            boolean gaze = !mono && (pointer.pressed || nowNs - lastHandNs > GAZE_AFTER_NS);
            pointer.source = gaze || pointer.pressed ? Shell.Pointer.GAZE : Shell.Pointer.NONE;
            pointer.x = 0f;
            pointer.y = 0f;
            pointer.strength = pointer.pressed ? 1f : 0f;
        }
    }

    /** What the games see: the real hands, or a touch or the gaze instead. */
    private void updateGameHands() {
        gamePrimary = Math.max(0, hands.primary);
        for (int s = 0; s < 2; s++) {
            gameHands[s] = hands.points[s];
            gamePresent[s] = hands.present[s];
            gameFist[s] = hands.fist[s];
        }
        if (pointer.source != Shell.Pointer.HAND && pointer.source != Shell.Pointer.NONE) {
            standInHand(pointer.x, pointer.y);
            gamePrimary = 0;
            gameHands[0] = gamePoints;
            gamePresent[0] = true;
            gameFist[0] = pointer.pressed;
        }
    }

    /** A hand for the games made from a touch or the gaze. */
    private void standInHand(float x, float y) {
        for (int i = 0; i < 21; i++) {
            gamePoints[i * 2] = x;
            gamePoints[i * 2 + 1] = y;
        }
        gamePoints[1] = y - 0.6f;
        gamePoints[5 * 2 + 1] = y - 0.2f;
        gamePoints[6 * 2 + 1] = y + 0.2f;
    }

    private void drawEye(int eye, boolean virtual) {
        System.arraycopy(headView, 0, eyeView, 0, 16);
        if (!mono) {
            // Along the eyes, not along the horizon: otherwise a tilted head
            // gets a vertical offset and sees double.
            float side = (settings.isSwapEyes() ? 1 - eye : eye) == 0 ? 0.5f : -0.5f;
            eyeView[12] += side * settings.getIpdMm() / 1000f;
            eyeView[13] += side * settings.getEyeVerticalMm() / 1000f;
        }
        if (virtual) {
            if (games.isEnvironmentReady()) {
                games.drawEnvironmentSky(eyeView, projection);
            }
        } else if (arCore != null) {
            arCore.draw();
        } else {
            camera.draw();
        }
        int dim = settings.getBackgroundDimPercent();
        if (dim > 0) {
            quads.beginScreen(sceneAspect, sceneHeight);
            Matrix.setIdentityM(scratch, 0);
            quads.shape(scratch, 2.2f * sceneAspect, 2.2f, 0f, 0f, 0xFF000000, dim / 100f, 1f);
        }
        if (shell.isGame()) {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glDepthMask(true);
            games.draw(eyeView, projection, headView);
        }
        float pixel = 2f / (projection[5] * sceneHeight);
        // Hands lie under the windows' cursor but over the windows themselves.
        shell.draw(quads, eyeView, headView, projection, pixel);
        HandView.draw(quads, hands, sceneAspect, sceneHeight, virtual);
        if (shell.cursorVisible() && hands.primary >= 0) {
            shell.cursorPosition(point);
            point[3] = 1f;
            Matrix.multiplyMV(clip, 0, eyeView, 0, point, 0);
            Matrix.multiplyMV(point, 0, projection, 0, clip, 0);
            if (point[3] > 0.05f) {
                HandView.beam(quads, hands.points[hands.primary], point[0] / point[3],
                        point[1] / point[3], sceneAspect, sceneHeight);
            }
        }
    }
}
