package dev.lich.ichor.shaderpack;

import dev.lich.ichor.gl.Mat4;

import java.util.Arrays;

/**
 * The sun's (or at night the moon's) view of the world, from which a pack's shadow map is drawn: OptiFine's matrices,
 * and which boxes have to be drawn into it. Only what's in the light's own view can be, and of that only what can cast
 * a shadow on something the camera sees: the camera's frustum, stretched towards the light. Coordinates are relative to
 * the camera, as the game draws the world.
 */
public final class ShadowCamera {
    private static final float NEAR = 0.05F;
    private static final float FAR = 256;
    /** How far from the light's camera the player is. */
    private static final float DISTANCE = 100;
    private static final int FRUSTUM = 6;

    public final float[] modelView = new float[16];
    public final float[] projection = new float[16];
    /** What the light's view spans, for a search through the world's grid: corners relative to the camera. */
    public final float[] min = new float[3];
    public final float[] max = new float[3];

    /** How far around the camera everything is drawn, wherever the light is: for a pack that notes the blocks there; or 0. */
    public float keep;

    /** The planes a box must not be wholly behind: the light's six, then those of the camera's stretched frustum. */
    private final float[][] planes = new float[FRUSTUM + FRUSTUM + FRUSTUM * FRUSTUM][4];
    private int planeCount;
    private final float[] scratch = new float[16];
    private final float[] matrix = new float[16];
    private final float[] corner = new float[4];

    /** The light's matrices for this frame. */
    void aim(WorldState w, ShaderDirectives d) {
        float[] m = modelView;
        Mat4.identity(m);
        Mat4.translate(m, 0, 0, -DISTANCE);
        Mat4.rotate(m, 90, 1, 0, 0, scratch);
        float sunAngle = w.celestialAngle < 0.75F ? w.celestialAngle + 0.25F : w.celestialAngle - 0.75F;
        float angle = w.celestialAngle * -360;
        Mat4.rotate(m, sunAngle <= 0.5F ? angle : angle + 180, 0, 0, 1, scratch);
        Mat4.rotate(m, d.sunPathRotation, 1, 0, 0, scratch);
        boolean ortho = Float.isNaN(d.shadowFov);
        if (ortho && d.shadowIntervalSize > 0) {
            // The map moves with the camera in steps, so that shadows' edges don't crawl as it does.
            Mat4.translate(m, step(w.cameraX, d.shadowIntervalSize), step(w.cameraY, d.shadowIntervalSize), step(w.cameraZ, d.shadowIntervalSize));
        }
        Mat4.identity(projection);
        project(projection, d, d.shadowDistance);

        // Less than all of the map may be wanted for what's drawn into it.
        float[] p = scratchProjection;
        Mat4.identity(p);
        project(p, d, ortho && d.shadowDistanceRenderMul >= 0 ? d.shadowDistance * Math.min(1, d.shadowDistanceRenderMul) : d.shadowDistance);
        Mat4.multiply(p, m, matrix);
        planeCount = 0;
        addFrustum(matrix);
        bounds();
    }

    private final float[] scratchProjection = new float[16];

    private static float step(double position, float interval) {
        return (float) (position % interval) - interval * 0.5F;
    }

    private void project(float[] out, ShaderDirectives d, float half) {
        if (Float.isNaN(d.shadowFov)) {
            Mat4.ortho(out, -half, half, -half, half, NEAR, FAR, scratch);
        } else {
            double top = NEAR * Math.tan(Math.toRadians(d.shadowFov) / 2);
            Mat4.frustum(out, -top, top, -top, top, NEAR, FAR, scratch);
        }
    }

    /** A matrix' frustum as six planes, positive inside. */
    private void addFrustum(float[] m) {
        for (int side = 0; side < FRUSTUM; side++) {
            float sign = (side & 1) == 0 ? 1 : -1;
            int row = side >> 1;
            float[] plane = planes[planeCount++];
            for (int i = 0; i < 4; i++) {
                plane[i] = m[i * 4 + 3] + sign * m[i * 4 + row];
            }
        }
    }

    private void bounds() {
        Arrays.fill(min, Float.POSITIVE_INFINITY);
        Arrays.fill(max, Float.NEGATIVE_INFINITY);
        if (!Mat4.invert(matrix, scratch)) {
            Arrays.fill(min, 0);
            Arrays.fill(max, 0);
            return;
        }
        for (int i = 0; i < 8; i++) {
            Mat4.transform(scratch, (i & 1) * 2 - 1, (i & 2) - 1, (i & 4) / 2 - 1, 1, corner);
            for (int axis = 0; axis < 3; axis++) {
                float at = corner[axis] / corner[3];
                min[axis] = Math.min(min[axis], at);
                max[axis] = Math.max(max[axis], at);
            }
        }
        for (int axis = 0; axis < 3; axis++) {
            min[axis] = Math.min(min[axis], -keep);
            max[axis] = Math.max(max[axis], keep);
        }
    }

    /**
     * Leaves out what can't cast a shadow into the camera's view, given the camera's matrices. A plane of its frustum
     * stays if going towards the light stays inside it; where one that stays meets one that doesn't, a plane through
     * their edge along the light's direction takes over: the two added up so that the light's direction drops out.
     */
    void castersFor(float[] view, float[] viewProjection, ShaderDirectives d) {
        if (!Float.isNaN(d.shadowFov)) {
            return;
        }
        Mat4.multiply(viewProjection, view, matrix);
        int first = planeCount;
        addFrustum(matrix);
        float[][] frustum = new float[FRUSTUM][];
        float[] towards = new float[FRUSTUM];
        for (int i = 0; i < FRUSTUM; i++) {
            float[] p = planes[first + i].clone();
            frustum[i] = p;
            // The light looks down its z axis, so the way to it is that axis in the world.
            towards[i] = p[0] * modelView[2] + p[1] * modelView[6] + p[2] * modelView[10];
        }
        planeCount = first;
        for (int i = 0; i < FRUSTUM; i++) {
            if (towards[i] < 0) {
                continue;
            }
            System.arraycopy(frustum[i], 0, planes[planeCount++], 0, 4);
            for (int j = 0; j < FRUSTUM; j++) {
                if (towards[j] < 0 && towards[i] > 0) {
                    float[] plane = planes[planeCount++];
                    for (int k = 0; k < 4; k++) {
                        plane[k] = frustum[j][k] * towards[i] - frustum[i][k] * towards[j];
                    }
                }
            }
        }
    }

    /** Whether a column, relative to the camera, has something in it that is drawn in any case ({@link #keep}). */
    public boolean kept(double x0, double z0, double x1, double z1) {
        return keep > 0 && x1 > -keep && x0 < keep && z1 > -keep && z0 < keep;
    }

    /** Whether a box, relative to the camera, has to be drawn into the shadow map. */
    public boolean reaches(double x0, double y0, double z0, double x1, double y1, double z1) {
        if (kept(x0, z0, x1, z1) && y1 > -keep && y0 < keep) {
            return true;
        }
        for (int i = 0; i < planeCount; i++) {
            float[] p = planes[i];
            // An infinite box comes out as not a number, and stays.
            if (p[0] * (p[0] > 0 ? x1 : x0) + p[1] * (p[1] > 0 ? y1 : y0) + p[2] * (p[2] > 0 ? z1 : z0) + p[3] < 0) {
                return false;
            }
        }
        return true;
    }
}
