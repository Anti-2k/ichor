package dev.lich.ichor.gl;

/**
 * A matrix call kept in a display list. The game's chunk lists are mostly these (push, the chunk's matrix, the
 * draw, pop), and running them as data in {@link Geometry}'s loop is cheaper than through a {@link Runnable}
 * each: that call goes to a different class every time, which the JIT can't make a direct one.
 */
final class MatrixCommand {
    static final int PUSH = 0;
    static final int POP = 1;
    static final int IDENTITY = 2;
    static final int LOAD = 3;
    static final int MULTIPLY = 4;
    static final int TRANSLATE = 5;
    static final int SCALE = 6;
    static final int ROTATE = 7;

    final int op;
    /** The matrix for LOAD and MULTIPLY, (x, y, z) for TRANSLATE and SCALE, (angle, x, y, z) for ROTATE. */
    final float[] values;

    MatrixCommand(int op, float[] values) {
        this.op = op;
        this.values = values;
    }

    void run() {
        float[] v = values;
        switch (op) {
            case PUSH -> GL.state.currentStack().push();
            case POP -> GL.popMatrix();
            case IDENTITY -> GL.loadIdentity();
            case LOAD -> GL.loadMatrix(v);
            case MULTIPLY -> GL.multMatrix(v);
            case TRANSLATE -> GL.translate(v[0], v[1], v[2]);
            case SCALE -> GL.scale(v[0], v[1], v[2]);
            default -> GL.rotate(v[0], v[1], v[2], v[3]);
        }
    }
}
