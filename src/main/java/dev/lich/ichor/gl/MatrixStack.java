package dev.lich.ichor.gl;

import java.util.Arrays;

/** One of OpenGL's matrix stacks. It grows past its starting depth instead of failing as OpenGL's would. */
public final class MatrixStack {
    private float[][] stack;
    private int depth;
    /** The current matrix; the same array until the next push or pop. */
    public float[] top;

    MatrixStack(int capacity) {
        stack = new float[capacity][];
        for (int i = 0; i < capacity; i++) {
            stack[i] = new float[16];
        }
        top = stack[0];
        Mat4.identity(top);
    }

    public int depth() {
        return depth + 1;
    }

    void push() {
        if (depth + 1 == stack.length) {
            int old = stack.length;
            stack = Arrays.copyOf(stack, old * 2);
            for (int i = old; i < stack.length; i++) {
                stack[i] = new float[16];
            }
        }
        System.arraycopy(top, 0, stack[depth + 1], 0, 16);
        depth++;
        top = stack[depth];
    }

    /** False at the bottom of the stack: an underflow, which OpenGL reports and otherwise ignores. */
    boolean pop() {
        if (depth == 0) {
            return false;
        }
        depth--;
        top = stack[depth];
        return true;
    }
}
