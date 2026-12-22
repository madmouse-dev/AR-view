package com.arview.cardboard.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.opengl.Matrix;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Checks window placement against an independent projection. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
public class WorkspaceTest {
    private final Workspace workspace = new Workspace();
    private final float[] view = new float[16];
    private final float[] proj = new float[16];

    @Before
    public void setUp() {
        Matrix.perspectiveM(proj, 0, 60f, 1.4f, 0.08f, 100f);
    }

    /** A head at a point that has turned left by a yaw and up by a pitch. */
    private void look(float yaw, float pitch, float x, float y, float z) {
        float[] cam = new float[16];
        Matrix.setIdentityM(cam, 0);
        Matrix.translateM(cam, 0, x, y, z);
        Matrix.rotateM(cam, 0, yaw, 0f, 1f, 0f);
        Matrix.rotateM(cam, 0, pitch, 1f, 0f, 0f);
        Matrix.invertM(view, 0, cam, 0);
    }

    private float[] toScreen(float x, float y) {
        float[] m = new float[16];
        workspace.model(x, y, 1f, m);
        float[] eye = new float[4];
        Matrix.multiplyMV(eye, 0, view, 0, new float[]{m[12], m[13], m[14], 1f}, 0);
        float[] clip = new float[4];
        Matrix.multiplyMV(clip, 0, proj, 0, eye, 0);
        assertTrue("in front of the user", clip[3] > 0f);
        return new float[]{clip[0] / clip[3], clip[1] / clip[3]};
    }

    @Test
    public void alignsToTheGazeAndRaysHitWhatIsDrawn() {
        float[][] heads = {{0, 0, 0, 0, 0}, {70, 0, 1, 0.2f, -2}, {-160, 12, 0, 0, 3},
                {25, -20, -1, 1, 0}};
        workspace.scale = 1.2f;
        for (float[] h : heads) {
            look(h[0], h[1], h[2], h[3], h[4]);
            workspace.update(view, proj, 0.016f);
            workspace.align();
            float[] center = toScreen(0f, 0f);
            assertEquals(0f, center[0], 1e-3f);
            assertEquals(0f, center[1], 1e-3f);
            assertTrue("x goes right", toScreen(0.3f, 0f)[0] > 0.05f);
            assertTrue("y goes up", toScreen(0f, 0.3f)[1] > 0.05f);
            for (float[] p : new float[][]{{0.4f, 0.2f}, {-0.5f, -0.6f}}) {
                float[] ndc = toScreen(p[0], p[1]);
                assertTrue(workspace.cast(ndc[0], ndc[1]));
                assertEquals(p[0], workspace.hitX, 2e-3f);
                assertEquals(p[1], workspace.hitY, 2e-3f);
            }
        }
    }

    @Test
    public void dragFollowsTheRayAtTheSameDistance() {
        look(30, 0, 0, 0, 0);
        workspace.update(view, proj, 0.016f);
        workspace.align();
        float[] from = toScreen(0f, -0.6f);
        workspace.beginDrag(from[0], from[1]);
        workspace.drag(from[0], from[1]);
        assertEquals(from[0], toScreen(0f, -0.6f)[0], 1e-3f);
        assertEquals(from[1], toScreen(0f, -0.6f)[1], 1e-3f);
        workspace.drag(from[0] + 0.3f, from[1]);
        assertEquals(from[0] + 0.3f, toScreen(0f, -0.6f)[0], 0.03f);
        float[] m = new float[16];
        workspace.model(0f, 0f, 1f, m);
        assertEquals(3f, Math.hypot(m[12], m[14]), 1e-3);
    }

    @Test
    public void offsetsMoveWindowsAndComeBack() {
        look(-50, 0, 0, 0, 0);
        workspace.update(view, proj, 0.016f);
        workspace.align();
        workspace.offsetX = 0.3f;
        workspace.refit(0f, 0f);
        assertTrue(toScreen(0f, 0f)[0] > 0.05f);
        workspace.offsetX = 0f;
        workspace.refit(0.3f, 0f);
        assertEquals(0f, toScreen(0f, 0f)[0], 0.02f);
    }
}
