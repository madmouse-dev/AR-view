package com.arview.cardboard;

import android.opengl.Matrix;
import android.view.Surface;

/**
 * Helpers that turn Android sensor / display data into OpenGL view matrices
 * and camera preview orientation.
 */
public final class OrientationHelper {
    private OrientationHelper() {
    }

    public static int rotationToDegrees(int rotation) {
        switch (rotation) {
            case Surface.ROTATION_90:
                return 90;
            case Surface.ROTATION_180:
                return 180;
            case Surface.ROTATION_270:
                return 270;
            case Surface.ROTATION_0:
            default:
                return 0;
        }
    }

    public static int normalizeDegrees(int degrees) {
        int value = degrees % 360;
        return value < 0 ? value + 360 : value;
    }

    /**
     * Angle (clockwise) by which the raw camera image has to be rotated so it is
     * upright on the current display. This matches the classic Camera1
     * setDisplayOrientation() formula and works for back-facing cameras.
     */
    public static int autoCameraRotation(int sensorOrientation, int displayRotationDegrees) {
        return normalizeDegrees(sensorOrientation - displayRotationDegrees);
    }

    /**
     * Camera-to-device matrix for the current display rotation.
     * Camera local axes: +X = screen right, +Y = screen up, +Z = towards the user.
     * The camera looks along -Z, i.e. out of the back of the phone.
     *
     * @param rotationDegrees display rotation in degrees: 0, 90, 180 or 270
     */
    public static float[] cameraToDevice(int rotationDegrees) {
        switch (normalizeDegrees(rotationDegrees)) {
            case 90:
                return new float[]{
                        0f, -1f, 0f, 0f,
                        1f, 0f, 0f, 0f,
                        0f, 0f, 1f, 0f,
                        0f, 0f, 0f, 1f
                };
            case 180:
                return new float[]{
                        -1f, 0f, 0f, 0f,
                        0f, -1f, 0f, 0f,
                        0f, 0f, 1f, 0f,
                        0f, 0f, 0f, 1f
                };
            case 270:
                return new float[]{
                        0f, 1f, 0f, 0f,
                        -1f, 0f, 0f, 0f,
                        0f, 0f, 1f, 0f,
                        0f, 0f, 0f, 1f
                };
            case 0:
            default:
                return new float[]{
                        1f, 0f, 0f, 0f,
                        0f, 1f, 0f, 0f,
                        0f, 0f, 1f, 0f,
                        0f, 0f, 0f, 1f
                };
        }
    }

    /**
     * @param sensorR row-major 3x3 device-to-world matrix from SensorManager
     * @param rotationDegrees display rotation in degrees: 0, 90, 180 or 270
     * @param outCamToWorld column-major 4x4 camera-to-world matrix
     */
    public static void cameraToWorld(float[] sensorR, int rotationDegrees, float[] outCamToWorld) {
        float[] sensorMatrix = new float[16];
        sensorMatrix[0] = sensorR[0];
        sensorMatrix[1] = sensorR[3];
        sensorMatrix[2] = sensorR[6];
        sensorMatrix[4] = sensorR[1];
        sensorMatrix[5] = sensorR[4];
        sensorMatrix[6] = sensorR[7];
        sensorMatrix[8] = sensorR[2];
        sensorMatrix[9] = sensorR[5];
        sensorMatrix[10] = sensorR[8];
        sensorMatrix[15] = 1f;

        float[] cameraToDevice = cameraToDevice(rotationDegrees);
        Matrix.multiplyMM(outCamToWorld, 0, sensorMatrix, 0, cameraToDevice, 0);
    }

    /**
     * Keeps the camera heading but removes pitch and roll so that the camera's
     * local +Y axis matches the supplied gravity-up vector. The translation of
     * camToWorld is preserved. This is what keeps the virtual floor horizontal
     * even when the phone is tilted during calibration.
     */
    public static void gravityAlignedYaw(float[] camToWorld,
                                         float upX, float upY, float upZ,
                                         float[] out) {
        if (camToWorld == null || out == null) {
            return;
        }
        float upLength = (float) Math.sqrt(upX * upX + upY * upY + upZ * upZ);
        if (upLength < 1e-5f) {
            Matrix.setIdentityM(out, 0);
            return;
        }
        upX /= upLength;
        upY /= upLength;
        upZ /= upLength;

        // Camera-local axes in world space. The camera looks along -Z.
        float rx = camToWorld[0];
        float ry = camToWorld[1];
        float rz = camToWorld[2];
        float fx = -camToWorld[8];
        float fy = -camToWorld[9];
        float fz = -camToWorld[10];
        float fDotUp = fx * upX + fy * upY + fz * upZ;
        float horizontalForwardX = fx - upX * fDotUp;
        float horizontalForwardY = fy - upY * fDotUp;
        float horizontalForwardZ = fz - upZ * fDotUp;
        float forwardLength = (float) Math.sqrt(
                horizontalForwardX * horizontalForwardX
                        + horizontalForwardY * horizontalForwardY
                        + horizontalForwardZ * horizontalForwardZ);

        float xx;
        float xy;
        float xz;
        float zx;
        float zy;
        float zz;
        if (forwardLength > 0.02f) {
            horizontalForwardX /= forwardLength;
            horizontalForwardY /= forwardLength;
            horizontalForwardZ /= forwardLength;
            // Camera +Z (back) is opposite the horizontal forward.
            zx = -horizontalForwardX;
            zy = -horizontalForwardY;
            zz = -horizontalForwardZ;
            // Right-handed basis: X = Y x Z.
            xx = upY * zz - upZ * zy;
            xy = upZ * zx - upX * zz;
            xz = upX * zy - upY * zx;
        } else {
            // Looking straight up/down: heading is ambiguous. Derive X from
            // the camera's right axis projected onto the horizontal plane.
            float rDotUp = rx * upX + ry * upY + rz * upZ;
            float horizontalRightX = rx - upX * rDotUp;
            float horizontalRightY = ry - upY * rDotUp;
            float horizontalRightZ = rz - upZ * rDotUp;
            float rightLength = (float) Math.sqrt(
                    horizontalRightX * horizontalRightX
                            + horizontalRightY * horizontalRightY
                            + horizontalRightZ * horizontalRightZ);
            if (rightLength < 0.02f) {
                horizontalRightX = 1f;
                horizontalRightY = 0f;
                horizontalRightZ = 0f;
                rDotUp = upX;
                horizontalRightX = 1f - upX * rDotUp;
                horizontalRightY = -upY * rDotUp;
                horizontalRightZ = -upZ * rDotUp;
                rightLength = (float) Math.sqrt(
                        horizontalRightX * horizontalRightX
                                + horizontalRightY * horizontalRightY
                                + horizontalRightZ * horizontalRightZ);
                if (rightLength < 1e-5f) {
                    horizontalRightX = 0f;
                    horizontalRightY = 1f;
                    horizontalRightZ = 0f;
                    rDotUp = upY;
                    horizontalRightX = -upX * rDotUp;
                    horizontalRightY = 1f - upY * rDotUp;
                    horizontalRightZ = -upZ * rDotUp;
                    rightLength = (float) Math.sqrt(
                            horizontalRightX * horizontalRightX
                                    + horizontalRightY * horizontalRightY
                                    + horizontalRightZ * horizontalRightZ);
                }
            }
            xx = horizontalRightX / rightLength;
            xy = horizontalRightY / rightLength;
            xz = horizontalRightZ / rightLength;
            // Z = X x Y.
            zx = xy * upZ - xz * upY;
            zy = xz * upX - xx * upZ;
            zz = xx * upY - xy * upX;
        }

        Matrix.setIdentityM(out, 0);
        out[0] = xx;
        out[1] = xy;
        out[2] = xz;
        out[4] = upX;
        out[5] = upY;
        out[6] = upZ;
        out[8] = zx;
        out[9] = zy;
        out[10] = zz;
        out[12] = camToWorld[12];
        out[13] = camToWorld[13];
        out[14] = camToWorld[14];
    }

    /**
     * view = inverse(currentCamToWorld) * startCamToWorld
     *
     * Objects are authored in the camera frame captured when "recenter" was
     * pressed, so this matrix keeps them fixed in the real world while the head
     * rotates.
     */
    public static void relativeView(float[] currentCamToWorld, float[] startCamToWorld, float[] outView) {
        float[] inverse = new float[16];
        if (!Matrix.invertM(inverse, 0, currentCamToWorld, 0)) {
            Matrix.setIdentityM(outView, 0);
            return;
        }
        Matrix.multiplyMM(outView, 0, inverse, 0, startCamToWorld, 0);
    }

    public static void identity(float[] out) {
        Matrix.setIdentityM(out, 0);
    }
}
