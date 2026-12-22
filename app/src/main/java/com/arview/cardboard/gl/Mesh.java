package com.arview.cardboard.gl;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Immutable client-side vertex arrays (positions and optional normals). */
public final class Mesh {
    public final FloatBuffer positions;
    public final FloatBuffer normals;
    public final int vertexCount;
    public final int mode;

    private Mesh(float[] positions, float[] normals, int mode) {
        this.positions = toBuffer(positions);
        this.normals = normals == null ? null : toBuffer(normals);
        this.vertexCount = positions.length / 3;
        this.mode = mode;
    }

    public static Mesh triangles(float[] positions, float[] normals) {
        return new Mesh(positions, normals, android.opengl.GLES20.GL_TRIANGLES);
    }

    public static Mesh points(float[] positions) {
        return new Mesh(positions, null, android.opengl.GLES20.GL_POINTS);
    }

    public static Mesh lineLoop(float[] positions) {
        return new Mesh(positions, null, android.opengl.GLES20.GL_LINE_LOOP);
    }

    private static FloatBuffer toBuffer(float[] data) {
        FloatBuffer buffer = ByteBuffer.allocateDirect(data.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        buffer.put(data);
        buffer.position(0);
        return buffer;
    }
}
