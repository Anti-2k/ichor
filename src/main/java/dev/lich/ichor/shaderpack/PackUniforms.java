package dev.lich.ichor.shaderpack;

import dev.lich.ichor.gl.Mat4;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The values of OptiFine's uniforms, by name, as a shader pack's programs read them. They are worked out once a frame
 * from the game's state ({@link #frame}) and the camera's matrices ({@link #camera}); what changes while the world is
 * drawn is {@link #set}. {@link #version} moves with every change, so a program's copy is only written again when it's
 * out of date. All are kept as floats: the integers are small enough to be exact.
 */
public final class PackUniforms {
    private static final int FRAMES_WRAP = 720720;
    private static final float TIME_WRAP = 3600;
    /** The near plane: the game's projection starts there. */
    private static final float NEAR = 0.05F;
    private static final float[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

    private final Map<String, float[]> values = new HashMap<>();
    private final ShaderDirectives directives;
    private final float[] scratch = new float[16];
    private final float[] position = new float[4];
    public int version;

    private int frameCounter;
    private float frameTimeCounter;
    private long lastFrame;
    private float wetness;
    private float eyeBlock, eyeSky;
    private float centerDepth;
    private boolean started;
    private double offsetX, offsetZ;
    private double lastX, lastY, lastZ;

    private final CustomUniforms custom;
    /** Where the light sees the world from, as of this frame's {@link #camera}. */
    public final ShadowCamera shadow = new ShadowCamera();
    private final boolean cullShadows;
    private static final float MAX_KEPT = 128;

    public PackUniforms(ShaderDirectives directives, ShaderProperties properties, WorldState world) {
        this.directives = directives;
        cullShadows = !Boolean.FALSE.equals(properties.flag("shadow.culling"));
        if ("reversed".equals(properties.values.get("shadow.culling"))) {
            // Iris': near the camera nothing is left out, for packs that note the blocks there as the map is drawn.
            shadow.keep = directives.voxelDistance > 0 ? directives.voxelDistance : Math.min(directives.shadowDistance, MAX_KEPT);
        }
        for (String matrix : new String[]{"gbufferModelView", "gbufferProjection", "shadowModelView", "shadowProjection"}) {
            set(matrix, IDENTITY);
            set(matrix + "Inverse", IDENTITY);
        }
        set("gbufferPreviousModelView", IDENTITY);
        set("gbufferPreviousProjection", IDENTITY);
        set("near", NEAR);
        set("cameraPosition", 0, 0, 0);
        set("previousCameraPosition", 0, 0, 0);
        set("entityColor", 0, 0, 0, 0);
        set("entityId", -1);
        set("blockEntityId", -1);
        set("heldItemId2", -1);
        set("heldBlockLightValue2", 0);
        set("instanceId", 0);
        set("renderStage", 0);
        set("fogMode", 0);
        set("fogDensity", 0);
        set("fogStart", 0);
        set("fogEnd", 1);
        set("fogColor", 0, 0, 0);
        set("atlasSize", 0, 0);
        set("terrainTextureSize", 0, 0);
        set("terrainIconSize", 16);
        set("blendFunc", 0, 0, 0, 0);
        set("bossBattle", 0);
        for (String vector : new String[]{"sunPosition", "moonPosition", "shadowLightPosition", "upPosition", "skyColor"}) {
            set(vector, 0, 0, 0);
        }
        // What a pack for newer versions asks for too.
        for (String name : new String[]{"darknessFactor", "darknessLightFactor", "endFlashIntensity"}) {
            set(name, 0);
        }
        set("lightningBoltPosition", 0, 0, 0, 0);
        // Iris': the game's world is 256 blocks high from 0 on both versions.
        set("bedrockLevel", 0);
        set("heightLimit", 256);
        set("logicalHeightLimit", 256);
        set("ambientLight", 0);
        set("cloudHeight", 128);
        set("thunderStrength", 0);
        set("relativeEyePosition", 0, 0, 0);
        set("currentColorSpace", 0);
        set("firstPersonCamera", 1);
        set("isRightHanded", 1);
        set("currentRenderedItemId", 0);
        set("isSpectator", 0);
        // The rest of the names a pack's own uniforms can use, each with a value from the first frame on.
        for (String name : new String[]{"frameCounter", "frameTime", "frameTimeCounter", "viewWidth", "viewHeight", "aspectRatio", "far",
                "worldTime", "worldDay", "moonPhase", "sunAngle", "shadowAngle", "rainStrength", "wetness", "eyeAltitude",
                "centerDepthSmooth", "isEyeInWater", "nightVision", "blindness", "screenBrightness", "hideGUI", "heldItemId",
                "heldBlockLightValue"}) {
            set(name, 0);
        }
        set("eyeBrightness", 0, 0);
        set("eyeBrightnessSmooth", 0, 0);
        custom = new CustomUniforms(properties, this, world);
    }

    /** The array a uniform's value is kept in, to read it at each write; null for a name that isn't known. */
    public float[] value(String name) {
        return values.get(name);
    }

    public void set(String name, float... value) {
        float[] kept = values.get(name);
        if (kept == null || kept.length != value.length) {
            values.put(name, value.clone());
            version++;
        } else if (!Arrays.equals(kept, value)) {
            System.arraycopy(value, 0, kept, 0, value.length);
            version++;
        }
    }

    /** The start of a frame: the time, and everything about the world but the camera's matrices. */
    public void frame(WorldState w, int width, int height, float depthAtCenter) {
        long now = System.nanoTime();
        float seconds = started ? Math.min((now - lastFrame) / 1e9F, 10) : 0;
        lastFrame = now;
        frameCounter = (frameCounter + 1) % FRAMES_WRAP;
        frameTimeCounter = (frameTimeCounter + seconds) % TIME_WRAP;
        set("frameCounter", frameCounter);
        set("frameTime", seconds);
        set("frameTimeCounter", frameTimeCounter);
        set("viewWidth", width);
        set("viewHeight", height);
        set("aspectRatio", (float) width / height);
        set("far", w.renderDistanceChunks * 16);

        set("worldTime", w.worldTime % 24000);
        set("worldDay", w.worldTime / 24000 % 0x1000000);
        set("moonPhase", w.moonPhase);
        float sunAngle = w.celestialAngle < 0.75F ? w.celestialAngle + 0.25F : w.celestialAngle - 0.75F;
        set("sunAngle", sunAngle);
        set("shadowAngle", sunAngle <= 0.5F ? sunAngle : sunAngle - 0.5F);
        set("rainStrength", w.rainStrength);
        // Half-lives are in tenths of a second.
        wetness = started ? towards(wetness, w.rainStrength, seconds,
                wetness < w.rainStrength ? directives.wetnessHalflife : directives.drynessHalflife) : w.rainStrength;
        set("wetness", wetness);

        set("eyeBrightness", w.eyeBlockLight, w.eyeSkyLight);
        eyeBlock = started ? towards(eyeBlock, w.eyeBlockLight, seconds, directives.eyeBrightnessHalflife) : w.eyeBlockLight;
        eyeSky = started ? towards(eyeSky, w.eyeSkyLight, seconds, directives.eyeBrightnessHalflife) : w.eyeSkyLight;
        set("eyeBrightnessSmooth", Math.round(eyeBlock), Math.round(eyeSky));
        centerDepth = started ? towards(centerDepth, depthAtCenter, seconds, directives.centerDepthHalflife) : depthAtCenter;
        set("centerDepthSmooth", centerDepth);
        set("isEyeInWater", w.eyeInWater);
        set("nightVision", w.nightVision);
        set("blindness", w.blindness);
        set("screenBrightness", w.screenBrightness);
        set("hideGUI", w.hideGui ? 1 : 0);
        set("heldItemId", w.heldItem);
        set("heldBlockLightValue", w.heldItemLight);
        set("skyColor", w.skyColor);
        set("hasSkylight", w.surface ? 1 : 0);
        set("hasCeiling", w.dimension == -1 ? 1 : 0);
        for (int i = 0; i < w.flags.length; i++) {
            set(WorldState.FLAGS.get(i), w.flags[i] ? 1 : 0);
        }
    }

    private static float towards(float from, float to, float seconds, float halflife) {
        if (halflife <= 0) {
            return to;
        }
        float kept = (float) Math.pow(0.5, seconds * 10 / halflife);
        return from * kept + to * (1 - kept);
    }

    /**
     * The camera's matrices as the world is drawn with, the last frame's becoming the previous ones; the sun and moon by them.
     * The game's modelview also moves the world from where it has its origin (on 1.8.9 the player's feet) to the eye, or
     * to behind the player. Packs for newer versions take {@code cameraPosition} for the eye and find no more to undo in
     * {@code gbufferModelViewInverse}, so that way goes into {@code w}'s camera here, which the shadow map is drawn by too.
     */
    public void camera(WorldState w, float[] modelView, float[] projection) {
        double eyeX = w.cameraX;
        double eyeY = w.cameraY + w.eyeHeight;
        double eyeZ = w.cameraZ;
        if (Mat4.invert(modelView, scratch)) {
            w.cameraX += scratch[12];
            w.cameraY += scratch[13];
            w.cameraZ += scratch[14];
            Arrays.fill(modelView, 12, 15, 0);
        }
        // Far from the world's middle a float is too coarse for a position: thousands of blocks are left out, as in OptiFine.
        offsetX = offset(w.cameraX, offsetX);
        offsetZ = offset(w.cameraZ, offsetZ);
        if (started) {
            set("gbufferPreviousModelView", value("gbufferModelView"));
            set("gbufferPreviousProjection", value("gbufferProjection"));
            set("previousCameraPosition", (float) (lastX - offsetX), (float) lastY, (float) (lastZ - offsetZ));
        }
        lastX = w.cameraX;
        lastY = w.cameraY;
        lastZ = w.cameraZ;
        set("gbufferModelView", modelView);
        set("gbufferProjection", projection);
        if (Mat4.invert(modelView, scratch)) {
            set("gbufferModelViewInverse", scratch);
        }
        if (Mat4.invert(projection, scratch)) {
            set("gbufferProjectionInverse", scratch);
        }
        set("cameraPosition", (float) (w.cameraX - offsetX), (float) w.cameraY, (float) (w.cameraZ - offsetZ));
        set("eyePosition", (float) (eyeX - offsetX), (float) eyeY, (float) (eyeZ - offsetZ));
        set("relativeEyePosition", (float) (w.cameraX - eyeX), (float) (w.cameraY - eyeY), (float) (w.cameraZ - eyeZ));
        set("eyeAltitude", (float) eyeY);
        // Iris' camera position in two parts, exact however far out.
        if (started) {
            set("previousCameraPositionInt", value("cameraPositionInt"));
            set("previousCameraPositionFract", value("cameraPositionFract"));
        }
        double x = Math.floor(w.cameraX);
        double y = Math.floor(w.cameraY);
        double z = Math.floor(w.cameraZ);
        set("cameraPositionInt", (float) x, (float) y, (float) z);
        set("cameraPositionFract", (float) (w.cameraX - x), (float) (w.cameraY - y), (float) (w.cameraZ - z));
        if (!started) {
            set("previousCameraPositionInt", value("cameraPositionInt"));
            set("previousCameraPositionFract", value("cameraPositionFract"));
        }
        if (!started) {
            set("gbufferPreviousModelView", modelView);
            set("gbufferPreviousProjection", projection);
            set("previousCameraPosition", value("cameraPosition"));
            started = true;
        }

        // Where the sky puts them: turned a quarter to the east, tilted by the pack, then along their way.
        float[] sky = modelView.clone();
        Mat4.rotate(sky, -90, 0, 1, 0, scratch);
        direction("upPosition", sky, 100);
        Mat4.rotate(sky, directives.sunPathRotation, 0, 0, 1, scratch);
        Mat4.rotate(sky, w.celestialAngle * 360, 1, 0, 0, scratch);
        direction("sunPosition", sky, 100);
        direction("moonPosition", sky, -100);
        direction("shadowLightPosition", sky, value("sunAngle")[0] <= 0.5F ? 100 : -100);
        shadow.aim(w, directives);
        if (cullShadows) {
            shadow.castersFor(modelView, projection, directives);
        }
        set("shadowModelView", shadow.modelView);
        set("shadowProjection", shadow.projection);
        if (Mat4.invert(shadow.modelView, scratch)) {
            set("shadowModelViewInverse", scratch);
        }
        if (Mat4.invert(shadow.projection, scratch)) {
            set("shadowProjectionInverse", scratch);
        }
        custom.update();
    }

    private static double offset(double position, double offset) {
        return Math.abs(position - offset) > 1000 ? Math.rint(position / 1000) * 1000 : offset;
    }

    private void direction(String name, float[] sky, float y) {
        Mat4.transform(sky, 0, y, 0, 0, position);
        set(name, position[0], position[1], position[2]);
    }
}
