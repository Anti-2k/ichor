package dev.lich.ichor.v1_8_9.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.Expressions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelArmorStand;
import net.minecraft.client.model.ModelBanner;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelBat;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelBlaze;
import net.minecraft.client.model.ModelBoat;
import net.minecraft.client.model.ModelBook;
import net.minecraft.client.model.ModelChest;
import net.minecraft.client.model.ModelChicken;
import net.minecraft.client.model.ModelCow;
import net.minecraft.client.model.ModelCreeper;
import net.minecraft.client.model.ModelDragon;
import net.minecraft.client.model.ModelEnderCrystal;
import net.minecraft.client.model.ModelEnderMite;
import net.minecraft.client.model.ModelEnderman;
import net.minecraft.client.model.ModelGhast;
import net.minecraft.client.model.ModelGuardian;
import net.minecraft.client.model.ModelHorse;
import net.minecraft.client.model.ModelHumanoidHead;
import net.minecraft.client.model.ModelIronGolem;
import net.minecraft.client.model.ModelLargeChest;
import net.minecraft.client.model.ModelLeashKnot;
import net.minecraft.client.model.ModelMagmaCube;
import net.minecraft.client.model.ModelMinecart;
import net.minecraft.client.model.ModelOcelot;
import net.minecraft.client.model.ModelPig;
import net.minecraft.client.model.ModelQuadruped;
import net.minecraft.client.model.ModelRabbit;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.model.ModelSheep1;
import net.minecraft.client.model.ModelSheep2;
import net.minecraft.client.model.ModelSign;
import net.minecraft.client.model.ModelSilverfish;
import net.minecraft.client.model.ModelSkeleton;
import net.minecraft.client.model.ModelSkeletonHead;
import net.minecraft.client.model.ModelSlime;
import net.minecraft.client.model.ModelSnowMan;
import net.minecraft.client.model.ModelSpider;
import net.minecraft.client.model.ModelSquid;
import net.minecraft.client.model.ModelVillager;
import net.minecraft.client.model.ModelWitch;
import net.minecraft.client.model.ModelWither;
import net.minecraft.client.model.ModelWolf;
import net.minecraft.client.model.ModelZombie;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderBiped;
import net.minecraft.client.renderer.entity.RenderBoat;
import net.minecraft.client.renderer.entity.RenderLeashKnot;
import net.minecraft.client.renderer.entity.RenderMinecart;
import net.minecraft.client.renderer.entity.RenderZombie;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.client.renderer.entity.layers.LayerEnderDragonEyes;
import net.minecraft.client.renderer.entity.layers.LayerEndermanEyes;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import net.minecraft.client.renderer.entity.layers.LayerSheepWool;
import net.minecraft.client.renderer.entity.layers.LayerSpiderEyes;
import net.minecraft.client.renderer.tileentity.RenderEnderCrystal;
import net.minecraft.client.renderer.tileentity.RenderWitherSkull;
import net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityEnchantmentTableRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySignRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.boss.EntityDragon;
import net.minecraft.entity.boss.EntityWither;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.item.EntityBoat;
import net.minecraft.entity.item.EntityEnderCrystal;
import net.minecraft.entity.item.EntityMinecart;
import net.minecraft.entity.ai.EntityMinecartMobSpawner;
import net.minecraft.entity.item.EntityMinecartTNT;
import net.minecraft.entity.EntityLeashKnot;
import net.minecraft.entity.monster.EntityBlaze;
import net.minecraft.entity.monster.EntityCaveSpider;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.monster.EntityEnderman;
import net.minecraft.entity.monster.EntityEndermite;
import net.minecraft.entity.monster.EntityGhast;
import net.minecraft.entity.monster.EntityGuardian;
import net.minecraft.entity.monster.EntityIronGolem;
import net.minecraft.entity.monster.EntityMagmaCube;
import net.minecraft.entity.monster.EntityPigZombie;
import net.minecraft.entity.monster.EntitySilverfish;
import net.minecraft.entity.monster.EntitySkeleton;
import net.minecraft.entity.monster.EntitySlime;
import net.minecraft.entity.monster.EntitySnowman;
import net.minecraft.entity.monster.EntitySpider;
import net.minecraft.entity.monster.EntityWitch;
import net.minecraft.entity.monster.EntityZombie;
import net.minecraft.entity.passive.EntityBat;
import net.minecraft.entity.passive.EntityChicken;
import net.minecraft.entity.passive.EntityCow;
import net.minecraft.entity.passive.EntityHorse;
import net.minecraft.entity.passive.EntityMooshroom;
import net.minecraft.entity.passive.EntityOcelot;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.entity.passive.EntityRabbit;
import net.minecraft.entity.passive.EntitySheep;
import net.minecraft.entity.passive.EntitySquid;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.entity.passive.EntityWolf;
import net.minecraft.entity.projectile.EntityWitherSkull;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityBanner;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityEnchantmentTable;
import net.minecraft.tileentity.TileEntityEnderChest;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.tileentity.TileEntitySkull;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * OptiFine's custom entity models (CEM, optifine/cem/<name>.jem): a resource pack's model for a mob or a block entity,
 * built from the game's model of that kind with the pack's parts added to (or put in place of the boxes of) its parts,
 * and with animations, expressions run each time a part is drawn that set the parts' positions, angles, offsets and
 * scales. The game's renderer gets the new model (and shadow size, and texture) in place of its own, put back on each
 * reload; the model's parts are found by field, or by the order of a class' fields where they are private.
 */
public final class Cem {
    private static final Logger LOGGER = LogManager.getLogger("Ichor");

    private Cem() {
    }

    // ---- What the hooks set while the game draws.

    private static boolean eyes;
    private static EntityLivingBase entity;
    private static float limbSwing;
    private static float limbSpeed;
    private static float age;
    private static float headYaw;
    private static float headPitch;
    private static float scale;
    private static float partialTicks;
    private static final Map<Render<?>, ResourceLocation> TEXTURES = new IdentityHashMap<>();

    /** A living entity's renderer draws its model with these (RendererLivingEntity.doRender). */
    public static void living(EntityLivingBase drawn, float swing, float speed, float ageInTicks, float yaw, float pitch, float scaleFactor,
                              float partial) {
        entity = drawn;
        limbSwing = swing;
        limbSpeed = speed;
        age = ageInTicks;
        headYaw = yaw;
        headPitch = pitch;
        scale = scaleFactor;
        partialTicks = partial;
    }

    /** The living entity's renderer is done. */
    public static void livingDone() {
        entity = null;
        limbSwing = limbSpeed = age = headYaw = headPitch = scale = partialTicks = 0;
    }

    /** Whether a layer draws the model again with glowing eyes, where parts with a texture of their own are left out. */
    public static boolean eyesLayer(LayerRenderer<?> layer) {
        return layer instanceof LayerSpiderEyes || layer instanceof LayerEndermanEyes || layer instanceof LayerEnderDragonEyes;
    }

    public static void eyes(boolean on) {
        eyes = on;
    }

    static boolean skipTextured() {
        return eyes;
    }

    /** The texture an entity's renderer binds: the model's own where it has one. */
    public static ResourceLocation texture(Render<?> render, ResourceLocation original) {
        if (TEXTURES.isEmpty()) {
            return original;
        }
        ResourceLocation custom = TEXTURES.get(render);
        return custom != null ? custom : original;
    }

    static int boundTexture() {
        return GlStateManager.textureState[GlStateManager.activeTextureUnit].textureName;
    }

    // ---- Loading.

    private static final List<Runnable> UNDO = new ArrayList<>();
    private static final List<CemPart> PARTS = new ArrayList<>();
    /** The adapters a pack's model was loaded for. */
    private static volatile Set<String> loadedModels = Set.of();

    /** Whether a pack's model is in place of the game's for an adapter ("chest", "ender_chest", ...). */
    public static boolean replaces(String name) {
        return loadedModels.contains(name);
    }

    /** Puts the game's models back, then reads the resource packs' models (the setting on). */
    public static void reload(IResourceManager resources) {
        for (int i = UNDO.size() - 1; i >= 0; i--) {
            UNDO.get(i).run();
        }
        UNDO.clear();
        TEXTURES.clear();
        for (CemPart part : PARTS) {
            part.free();
        }
        PARTS.clear();
        loadedModels = Set.of();
        if (!Options.CUSTOM_ENTITY_MODELS.on()) {
            return;
        }
        List<String> loaded = new ArrayList<>();
        for (Adapter adapter : ADAPTERS) {
            String path = "optifine/cem/" + adapter.name + ".jem";
            JsonObject root;
            try {
                root = json(resources, path);
            } catch (Exception e) {
                LOGGER.warn("Ichor: custom entity model {} not read: {}", path, e.toString());
                continue;
            }
            if (root == null) {
                continue;
            }
            List<CemPart> made = new ArrayList<>();
            try {
                if (load(resources, adapter, root, made)) {
                    loaded.add(adapter.name);
                    PARTS.addAll(made);
                }
            } catch (Exception e) {
                LOGGER.warn("Ichor: custom entity model {} left out: {}", path, e.toString());
            }
        }
        if (!loaded.isEmpty()) {
            LOGGER.info("Ichor: custom entity models: {}", String.join(", ", loaded));
        }
        loadedModels = Set.copyOf(loaded);
    }

    private static JsonObject json(IResourceManager resources, String path) throws Exception {
        InputStream in;
        try {
            in = resources.getResource(new ResourceLocation(path)).getInputStream();
        } catch (java.io.IOException e) {
            return null;
        }
        try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return new JsonParser().parse(reader).getAsJsonObject();
        }
    }

    /** A path as OptiFine resolves it: no folder, or "./", from the model's folder; "~/" from optifine/. */
    private static ResourceLocation location(String basePath, String path, String extension) {
        if (!path.endsWith(extension)) {
            path = path + extension;
        }
        if (!path.contains("/")) {
            path = basePath + "/" + path;
        } else if (path.startsWith("./")) {
            path = basePath + "/" + path.substring(2);
        } else if (path.startsWith("~/")) {
            path = "optifine/" + path.substring(2);
        }
        return new ResourceLocation(path);
    }

    private record Element(String part, boolean attach, CemPart renderer, List<String[]> animations) {
    }

    private static boolean load(IResourceManager resources, Adapter adapter, JsonObject root, List<CemPart> made) throws Exception {
        String basePath = "optifine/cem";
        String texture = string(root, "texture");
        int[] textureSize = ints(root.get("textureSize"), 2);
        float shadow = root.has("shadowSize") ? root.get("shadowSize").getAsFloat() : -1.0F;
        JsonElement modelsJson = root.get("models");
        if (modelsJson == null) {
            throw new JsonParseException("Missing models");
        }
        JsonArray models = modelsJson.getAsJsonArray();
        Map<String, JsonObject> byId = new HashMap<>();
        List<Element> elements = new ArrayList<>();
        for (JsonElement e : models) {
            JsonObject elem = e.getAsJsonObject();
            String baseId = string(elem, "baseId");
            if (baseId != null) {
                JsonObject base = byId.get(baseId);
                if (base == null) {
                    LOGGER.warn("Ichor: custom entity model {}: base id not found: {}", adapter.name, baseId);
                } else {
                    copy(base, elem);
                }
            }
            String model = string(elem, "model");
            if (model != null) {
                ResourceLocation at = location(basePath, model, ".jpm");
                JsonObject external = json(resources, at.getResourcePath());
                if (external == null) {
                    LOGGER.warn("Ichor: custom entity model {}: model not found: {}", adapter.name, at);
                } else {
                    copy(external, elem);
                }
            }
            String id = string(elem, "id");
            if (id != null && !id.isEmpty() && !byId.containsKey(id)) {
                byId.put(id, elem);
            }
            String part = string(elem, "part");
            if (part == null) {
                throw new JsonParseException("Model part not specified");
            }
            boolean attach = elem.has("attach") && elem.get("attach").getAsBoolean();
            ModelBase base = new ModelBase() {
            };
            if (textureSize != null) {
                base.textureWidth = textureSize[0];
                base.textureHeight = textureSize[1];
            }
            List<String[]> animations = new ArrayList<>();
            JsonElement anims = elem.get("animations");
            if (anims != null) {
                for (JsonElement a : anims.getAsJsonArray()) {
                    for (Map.Entry<String, JsonElement> entry : a.getAsJsonObject().entrySet()) {
                        animations.add(new String[]{entry.getKey(), entry.getValue().getAsString()});
                    }
                }
            }
            elements.add(new Element(part, attach, part(elem, base, textureSize, basePath, made), animations));
        }
        ModelBase model = adapter.model.get();
        Set<ModelRenderer> vanilla = Collections.newSetFromMap(new IdentityHashMap<>());
        for (String name : adapter.parts.names) {
            ModelRenderer r = adapter.parts.get(model, name);
            if (r != null) {
                vanilla.add(r);
            }
        }
        for (Element element : elements) {
            ModelRenderer parent = adapter.parts.get(model, element.part);
            if (parent == null) {
                LOGGER.warn("Ichor: custom entity model {}: model part not found: {}", adapter.name, element.part);
                return false;
            }
            if (!element.attach) {
                if (parent.cubeList != null) {
                    parent.cubeList.clear();
                }
                if (parent.childModels != null) {
                    parent.childModels.removeIf(child -> !vanilla.contains(child));
                }
            }
            parent.addChild(element.renderer);
            if (!element.animations.isEmpty()) {
                Resolver resolver = new Resolver(adapter, model, elements, element.renderer, parent);
                int n = element.animations.size();
                Variable[] targets = new Variable[n];
                Expressions.FloatExpr[] exprs = new Expressions.FloatExpr[n];
                for (int i = 0; i < n; i++) {
                    String[] animation = element.animations.get(i);
                    targets[i] = resolver.variable(animation[0]);
                    if (targets[i] == null) {
                        LOGGER.warn("Ichor: custom entity model {}: model variable not found: {}", adapter.name, animation[0]);
                        return false;
                    }
                    try {
                        exprs[i] = Expressions.parseFloat(animation[1], resolver);
                    } catch (Expressions.ParseException e) {
                        LOGGER.warn("Ichor: custom entity model {}: error parsing expression {}: {}", adapter.name, animation[1],
                                e.getMessage());
                        return false;
                    }
                }
                element.renderer.animations = () -> {
                    for (int i = 0; i < targets.length; i++) {
                        targets[i].set(exprs[i].eval());
                    }
                };
            }
        }
        ResourceLocation textureLocation = texture != null ? location(basePath, texture, ".png") : null;
        return adapter.apply.apply(model, shadow >= 0 ? shadow : adapter.shadow, textureLocation);
    }

    private static void copy(JsonObject from, JsonObject to) {
        for (Map.Entry<String, JsonElement> entry : from.entrySet()) {
            if (!entry.getKey().equals("id") && !to.has(entry.getKey())) {
                to.add(entry.getKey(), entry.getValue());
            }
        }
    }

    private static String string(JsonObject obj, String key) {
        JsonElement e = obj.get(key);
        return e == null ? null : e.getAsString();
    }

    private static int[] ints(JsonElement e, int length) {
        if (e == null) {
            return null;
        }
        JsonArray array = e.getAsJsonArray();
        if (array.size() != length) {
            throw new JsonParseException("Wrong array length: " + array.size() + ", should be: " + length);
        }
        int[] out = new int[length];
        for (int i = 0; i < length; i++) {
            out[i] = array.get(i).getAsInt();
        }
        return out;
    }

    private static float[] floats(JsonElement e, int length) {
        if (e == null) {
            return null;
        }
        JsonArray array = e.getAsJsonArray();
        if (array.size() != length) {
            throw new JsonParseException("Wrong array length: " + array.size() + ", should be: " + length);
        }
        float[] out = new float[length];
        for (int i = 0; i < length; i++) {
            out[i] = array.get(i).getAsFloat();
        }
        return out;
    }

    /** A part and its children. */
    private static CemPart part(JsonObject elem, ModelBase base, int[] parentTextureSize, String basePath, List<CemPart> made) {
        CemPart part = new CemPart(base, string(elem, "id"));
        made.add(part);
        float s = elem.has("scale") ? elem.get("scale").getAsFloat() : 1.0F;
        part.scaleX = s;
        part.scaleY = s;
        part.scaleZ = s;
        String texture = string(elem, "texture");
        if (texture != null) {
            part.texture = location(basePath, texture, ".png");
        }
        int[] textureSize = ints(elem.get("textureSize"), 2);
        if (textureSize == null) {
            textureSize = parentTextureSize;
        }
        if (textureSize != null) {
            part.setTextureSize(textureSize[0], textureSize[1]);
        }
        String invert = elem.has("invertAxis") ? elem.get("invertAxis").getAsString().toLowerCase() : "";
        boolean ix = invert.contains("x");
        boolean iy = invert.contains("y");
        boolean iz = invert.contains("z");
        float[] translate = floats(elem.get("translate"), 3);
        if (translate == null) {
            translate = new float[3];
        }
        float[] rotate = floats(elem.get("rotate"), 3);
        if (rotate == null) {
            rotate = new float[3];
        }
        for (int i = 0; i < 3; i++) {
            rotate[i] = rotate[i] / 180.0F * (float) Math.PI;
        }
        if (ix) {
            translate[0] = -translate[0];
            rotate[0] = -rotate[0];
        }
        if (iy) {
            translate[1] = -translate[1];
            rotate[1] = -rotate[1];
        }
        if (iz) {
            translate[2] = -translate[2];
            rotate[2] = -rotate[2];
        }
        part.setRotationPoint(translate[0], translate[1], translate[2]);
        part.rotateAngleX = rotate[0];
        part.rotateAngleY = rotate[1];
        part.rotateAngleZ = rotate[2];
        String mirror = elem.has("mirrorTexture") ? elem.get("mirrorTexture").getAsString().toLowerCase() : "";
        if (mirror.contains("u")) {
            part.mirror = true;
        }
        if (mirror.contains("v")) {
            part.mirrorV = true;
        }
        JsonElement boxes = elem.get("boxes");
        if (boxes != null) {
            for (JsonElement b : boxes.getAsJsonArray()) {
                JsonObject box = b.getAsJsonObject();
                int[] offset = ints(box.get("textureOffset"), 2);
                int[][] uvs = faceUvs(box);
                if (offset == null && uvs == null) {
                    throw new JsonParseException("Texture offset not specified");
                }
                float[] c = coordinates(box, ix, iy, iz);
                float add = box.has("sizeAdd") ? box.get("sizeAdd").getAsFloat() : 0.0F;
                if (uvs != null) {
                    part.box(uvs, c[0], c[1], c[2], c[3], c[4], c[5], add);
                } else {
                    part.box(offset[0], offset[1], c[0], c[1], c[2], (int) c[3], (int) c[4], (int) c[5], add);
                }
            }
        }
        JsonElement sprites = elem.get("sprites");
        if (sprites != null) {
            for (JsonElement sp : sprites.getAsJsonArray()) {
                JsonObject sprite = sp.getAsJsonObject();
                int[] offset = ints(sprite.get("textureOffset"), 2);
                if (offset == null) {
                    throw new JsonParseException("Texture offset not specified");
                }
                float[] c = coordinates(sprite, ix, iy, iz);
                float add = sprite.has("sizeAdd") ? sprite.get("sizeAdd").getAsFloat() : 0.0F;
                part.sprite(offset[0], offset[1], c[0], c[1], c[2], (int) c[3], (int) c[4], (int) c[5], add);
            }
        }
        JsonElement submodel = elem.get("submodel");
        if (submodel != null) {
            part.addChild(part(submodel.getAsJsonObject(), base, textureSize, basePath, made));
        }
        JsonElement submodels = elem.get("submodels");
        if (submodels != null) {
            for (JsonElement sub : submodels.getAsJsonArray()) {
                part.addChild(part(sub.getAsJsonObject(), base, textureSize, basePath, made));
            }
        }
        return part;
    }

    private static float[] coordinates(JsonObject box, boolean ix, boolean iy, boolean iz) {
        float[] c = floats(box.get("coordinates"), 6);
        if (c == null) {
            throw new JsonParseException("Coordinates not specified");
        }
        if (ix) {
            c[0] = -c[0] - c[3];
        }
        if (iy) {
            c[1] = -c[1] - c[4];
        }
        if (iz) {
            c[2] = -c[2] - c[5];
        }
        return c;
    }

    private static int[][] faceUvs(JsonObject box) {
        int[][] uvs = {ints(box.get("uvDown"), 4), ints(box.get("uvUp"), 4), ints(box.get("uvNorth"), 4), ints(box.get("uvSouth"), 4),
                ints(box.get("uvWest"), 4), ints(box.get("uvEast"), 4)};
        if (uvs[2] == null) {
            uvs[2] = ints(box.get("uvFront"), 4);
        }
        if (uvs[3] == null) {
            uvs[3] = ints(box.get("uvBack"), 4);
        }
        if (uvs[4] == null) {
            uvs[4] = ints(box.get("uvLeft"), 4);
        }
        if (uvs[5] == null) {
            uvs[5] = ints(box.get("uvRight"), 4);
        }
        for (int[] uv : uvs) {
            if (uv != null) {
                return uvs;
            }
        }
        return null;
    }

    // ---- Expressions: model variables and the entity's parameters.

    /** A part's model variable (tx ty tz rx ry rz ox oy oz sx sy sz). */
    private record Variable(ModelRenderer part, int type) implements Expressions.FloatExpr {
        static final List<String> NAMES = List.of("tx", "ty", "tz", "rx", "ry", "rz", "ox", "oy", "oz", "sx", "sy", "sz");

        @Override
        public float eval() {
            ModelRenderer p = part;
            return switch (type) {
                case 0 -> p.rotationPointX;
                case 1 -> p.rotationPointY;
                case 2 -> p.rotationPointZ;
                case 3 -> p.rotateAngleX;
                case 4 -> p.rotateAngleY;
                case 5 -> p.rotateAngleZ;
                case 6 -> p.offsetX;
                case 7 -> p.offsetY;
                case 8 -> p.offsetZ;
                case 9 -> p instanceof CemPart c ? c.scaleX : 1.0F;
                case 10 -> p instanceof CemPart c ? c.scaleY : 1.0F;
                default -> p instanceof CemPart c ? c.scaleZ : 1.0F;
            };
        }

        void set(float v) {
            ModelRenderer p = part;
            switch (type) {
                case 0 -> p.rotationPointX = v;
                case 1 -> p.rotationPointY = v;
                case 2 -> p.rotationPointZ = v;
                case 3 -> p.rotateAngleX = v;
                case 4 -> p.rotateAngleY = v;
                case 5 -> p.rotateAngleZ = v;
                case 6 -> p.offsetX = v;
                case 7 -> p.offsetY = v;
                case 8 -> p.offsetZ = v;
                // The game's parts have no scale: only the pack's parts scale.
                case 9 -> {
                    if (p instanceof CemPart c) {
                        c.scaleX = v;
                    }
                }
                case 10 -> {
                    if (p instanceof CemPart c) {
                        c.scaleY = v;
                    }
                }
                default -> {
                    if (p instanceof CemPart c) {
                        c.scaleZ = v;
                    }
                }
            }
        }
    }

    /** A part with this id among a part's children, then their children, and so on. */
    private static ModelRenderer childDeep(ModelRenderer parent, String id) {
        if (parent.childModels == null || id == null) {
            return null;
        }
        for (ModelRenderer child : parent.childModels) {
            if (child instanceof CemPart part && id.equals(part.id)) {
                return child;
            }
        }
        for (ModelRenderer child : parent.childModels) {
            ModelRenderer found = childDeep(child, id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static final class Resolver implements Expressions.Resolver {
        private final Adapter adapter;
        private final ModelBase model;
        private final List<Element> elements;
        private final ModelRenderer self;
        private final ModelRenderer parent;

        Resolver(Adapter adapter, ModelBase model, List<Element> elements, ModelRenderer self, ModelRenderer parent) {
            this.adapter = adapter;
            this.model = model;
            this.elements = elements;
            this.self = self;
            this.parent = parent;
        }

        ModelRenderer renderer(String name) {
            if (name.contains(":")) {
                String[] path = name.split(":");
                ModelRenderer r = path[0].isEmpty() ? null : renderer(path[0]);
                for (int i = 1; i < path.length && r != null; i++) {
                    r = childDeep(r, path[i]);
                }
                return r;
            }
            if (name.equals("this")) {
                return self;
            }
            if (name.equals("part")) {
                return parent;
            }
            ModelRenderer r = adapter.parts.get(model, name);
            if (r != null) {
                return r;
            }
            for (Element element : elements) {
                if (name.equals(element.renderer.id)) {
                    return element.renderer;
                }
                ModelRenderer child = childDeep(element.renderer, name);
                if (child != null) {
                    return child;
                }
            }
            return null;
        }

        Variable variable(String name) {
            int dot = name.indexOf('.');
            if (dot <= 0 || dot != name.lastIndexOf('.') || dot == name.length() - 1) {
                return null;
            }
            int type = Variable.NAMES.indexOf(name.substring(dot + 1));
            if (type < 0) {
                return null;
            }
            ModelRenderer part = renderer(name.substring(0, dot));
            return part == null ? null : new Variable(part, type);
        }

        @Override
        public Expressions.Expr resolve(String name) {
            Variable variable = variable(name);
            if (variable != null) {
                return variable;
            }
            // Block entities have no parameters.
            return adapter.tile ? null : parameter(name);
        }

        @Override
        public float sin(float x) {
            return MathHelper.sin(x);
        }

        @Override
        public float cos(float x) {
            return MathHelper.cos(x);
        }

        @Override
        public double atan2(double y, double x) {
            return MathHelper.atan2(y, x);
        }

        @Override
        public float time() {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.theWorld == null) {
                return 0;
            }
            return (float) (mc.theWorld.getTotalWorldTime() % 24000L) + mc.timer.renderPartialTicks;
        }
    }

    private static Expressions.Expr parameter(String name) {
        return switch (name) {
            case "limb_swing" -> (Expressions.FloatExpr) () -> limbSwing;
            case "limb_speed" -> (Expressions.FloatExpr) () -> limbSpeed;
            case "age" -> (Expressions.FloatExpr) () -> age;
            case "head_yaw" -> (Expressions.FloatExpr) () -> headYaw;
            case "head_pitch" -> (Expressions.FloatExpr) () -> headPitch;
            case "scale" -> (Expressions.FloatExpr) () -> scale;
            case "health" -> (Expressions.FloatExpr) () -> entity == null ? 0 : entity.getHealth();
            case "hurt_time" -> (Expressions.FloatExpr) () -> entity == null ? 0 : entity.hurtTime;
            case "idle_time" -> (Expressions.FloatExpr) () -> entity == null ? 0 : entity.getAge();
            case "max_health" -> (Expressions.FloatExpr) () -> entity == null ? 0 : entity.getMaxHealth();
            case "move_forward" -> (Expressions.FloatExpr) () -> entity == null ? 0 : entity.moveForward;
            case "move_strafing" -> (Expressions.FloatExpr) () -> entity == null ? 0 : entity.moveStrafing;
            case "partial_ticks" -> (Expressions.FloatExpr) () -> entity == null ? 0 : partialTicks;
            case "pos_x" -> (Expressions.FloatExpr) () -> entity == null ? 0 : (float) entity.posX;
            case "pos_y" -> (Expressions.FloatExpr) () -> entity == null ? 0 : (float) entity.posY;
            case "pos_z" -> (Expressions.FloatExpr) () -> entity == null ? 0 : (float) entity.posZ;
            case "revenge_time" -> (Expressions.FloatExpr) () -> entity == null ? 0 : entity.getRevengeTimer();
            case "swing_progress" -> (Expressions.FloatExpr) () -> entity == null ? 0 : entity.getSwingProgress(partialTicks);
            case "is_alive" -> (Expressions.BoolExpr) () -> entity != null && entity.isEntityAlive();
            case "is_burning" -> (Expressions.BoolExpr) () -> entity != null && entity.isBurning();
            case "is_child" -> (Expressions.BoolExpr) () -> entity != null && entity.isChild();
            case "is_glowing" -> (Expressions.BoolExpr) () -> false;
            case "is_hurt" -> (Expressions.BoolExpr) () -> entity != null && entity.hurtTime > 0;
            case "is_in_lava" -> (Expressions.BoolExpr) () -> entity != null && entity.isInLava();
            case "is_in_water" -> (Expressions.BoolExpr) () -> entity != null && entity.isInWater();
            case "is_invisible" -> (Expressions.BoolExpr) () -> entity != null && entity.isInvisible();
            case "is_on_ground" -> (Expressions.BoolExpr) () -> entity != null && entity.onGround;
            case "is_ridden" -> (Expressions.BoolExpr) () -> entity != null && entity.riddenByEntity != null;
            case "is_riding" -> (Expressions.BoolExpr) () -> entity != null && entity.isRiding();
            case "is_sneaking" -> (Expressions.BoolExpr) () -> entity != null && entity.isSneaking();
            case "is_sprinting" -> (Expressions.BoolExpr) () -> entity != null && entity.isSprinting();
            case "is_wet" -> (Expressions.BoolExpr) () -> entity != null && entity.isWet();
            default -> null;
        };
    }

    // ---- The adapters: each kind's model, its parts by name, and where the game's renderer keeps the model.

    private interface Get {
        ModelRenderer get(ModelBase model);
    }

    private interface GetArray {
        ModelRenderer[] get(ModelBase model);
    }

    /** A model's parts by name; {@code names} are the ones packs use (the game's parts, kept by attach=false). */
    private static final class Parts {
        final List<String> names = new ArrayList<>();
        final Map<String, Get> gets = new LinkedHashMap<>();
        final Map<String, GetArray> arrays = new LinkedHashMap<>();

        Parts add(String name, Get get) {
            names.add(name);
            gets.put(name, get);
            return this;
        }

        /** A part found by name but not listed. */
        Parts extra(String name, Get get) {
            gets.put(name, get);
            return this;
        }

        /** Parts by the order of a class' fields of type ModelRenderer. */
        Parts fields(Class<?> owner, String list) {
            String[] split = list.split(",");
            for (int i = 0; i < split.length; i++) {
                int index = i;
                add(split[i], m -> (ModelRenderer) field(m, owner, ModelRenderer.class, index));
            }
            return this;
        }

        /** Parts of an array by name, in order. */
        Parts sides(String list, GetArray array) {
            String[] split = list.split(",");
            for (int i = 0; i < split.length; i++) {
                int index = i;
                add(split[i], m -> {
                    ModelRenderer[] a = array.get(m);
                    return a != null && index < a.length ? a[index] : null;
                });
            }
            return this;
        }

        /** Parts {@code prefix}1 to {@code prefix}n of an array. */
        Parts numbered(String prefix, int listed, GetArray array) {
            for (int i = 1; i <= listed; i++) {
                names.add(prefix + i);
            }
            arrays.put(prefix, array);
            return this;
        }

        Parts numbered(String prefix, int listed, Class<?> owner, int index) {
            return numbered(prefix, listed, m -> (ModelRenderer[]) field(m, owner, ModelRenderer[].class, index));
        }

        ModelRenderer get(ModelBase model, String name) {
            Get get = gets.get(name);
            if (get != null) {
                return get.get(model);
            }
            for (Map.Entry<String, GetArray> entry : arrays.entrySet()) {
                if (name.startsWith(entry.getKey())) {
                    int index;
                    try {
                        index = Integer.parseInt(name.substring(entry.getKey().length())) - 1;
                    } catch (NumberFormatException e) {
                        return null;
                    }
                    ModelRenderer[] a = entry.getValue().get(model);
                    return a != null && index >= 0 && index < a.length ? a[index] : null;
                }
            }
            return null;
        }
    }

    private interface Apply {
        boolean apply(ModelBase model, float shadow, ResourceLocation texture);
    }

    private record Adapter(String name, boolean tile, float shadow, Supplier<ModelBase> model, Parts parts, Apply apply) {
    }

    private static final Map<String, List<Field>> FIELDS = new HashMap<>();

    /** The index-th field of a type declared by a class (in the order the class declares them), of an object. */
    private static Object field(Object object, Class<?> owner, Class<?> type, int index) {
        Field f = fieldOf(owner, type, index);
        try {
            return f == null ? null : f.get(object);
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    private static Field fieldOf(Class<?> owner, Class<?> type, int index) {
        List<Field> list = FIELDS.computeIfAbsent(owner.getName() + "/" + type.getName(), k -> {
            List<Field> found = new ArrayList<>();
            for (Field f : owner.getDeclaredFields()) {
                if (f.getType() == type && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    found.add(f);
                }
            }
            return found;
        });
        return index < list.size() ? list.get(index) : null;
    }

    /** Sets a field found by type and order, to be put back on the next reload. */
    private static boolean setField(Object object, Class<?> owner, Class<?> type, int index, Object value) {
        Field f = fieldOf(owner, type, index);
        if (f == null || !owner.isInstance(object)) {
            LOGGER.warn("Ichor: custom entity models: no field of type {} in {}", type.getSimpleName(), owner.getSimpleName());
            return false;
        }
        try {
            Object old = f.get(object);
            f.set(object, value);
            UNDO.add(() -> {
                try {
                    f.set(object, old);
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            });
            return true;
        } catch (IllegalAccessException e) {
            return false;
        }
    }

    private static Render<?> renderer(Class<?> entityClass) {
        return Minecraft.getMinecraft().getRenderManager().entityRenderMap.get(entityClass);
    }

    private static void shadow(Render<?> render, float shadow) {
        float old = render.shadowSize;
        render.shadowSize = shadow;
        UNDO.add(() -> render.shadowSize = old);
    }

    private static void customTexture(Render<?> render, ResourceLocation texture) {
        if (texture != null) {
            TEXTURES.put(render, texture);
        }
    }

    /** A living entity's renderer: its main model (and a biped's, and a zombie's own, which it switches back to). */
    private static Apply living(Class<?> entityClass) {
        return (model, shadow, texture) -> {
            if (!(renderer(entityClass) instanceof RendererLivingEntity<?> render)) {
                return false;
            }
            ModelBase old = render.mainModel;
            render.mainModel = model;
            UNDO.add(() -> render.mainModel = old);
            if (render instanceof RenderBiped<?> biped && model instanceof ModelBiped modelBiped) {
                ModelBiped oldBiped = biped.modelBipedMain;
                biped.modelBipedMain = modelBiped;
                UNDO.add(() -> biped.modelBipedMain = oldBiped);
                if (render instanceof RenderZombie && !setField(render, RenderZombie.class, ModelBiped.class, 0, model)) {
                    return false;
                }
            }
            shadow(render, shadow);
            customTexture(render, texture);
            return true;
        };
    }

    /** A renderer that keeps its model in a field of its own. */
    private static Apply entityField(Class<?> entityClass, Class<?> owner, Class<?> type, int index) {
        return (model, shadow, texture) -> {
            Render<?> render = renderer(entityClass);
            if (render == null || !setField(render, owner, type, index, model)) {
                return false;
            }
            shadow(render, shadow);
            customTexture(render, texture);
            return true;
        };
    }

    /** A block entity's renderer, which keeps its model in a field. */
    private static Apply tileField(Class<? extends TileEntity> tileClass, Class<?> owner, Class<?> type, int index) {
        return (model, shadow, texture) -> {
            TileEntitySpecialRenderer<?> render = TileEntityRendererDispatcher.instance.mapSpecialRenderers.get(tileClass);
            return render != null && setField(render, owner, type, index, model);
        };
    }

    private static Parts biped() {
        return new Parts().add("head", m -> ((ModelBiped) m).bipedHead).add("headwear", m -> ((ModelBiped) m).bipedHeadwear)
                .add("body", m -> ((ModelBiped) m).bipedBody).add("left_arm", m -> ((ModelBiped) m).bipedLeftArm)
                .add("right_arm", m -> ((ModelBiped) m).bipedRightArm).add("left_leg", m -> ((ModelBiped) m).bipedLeftLeg)
                .add("right_leg", m -> ((ModelBiped) m).bipedRightLeg);
    }

    private static Parts quadruped() {
        return new Parts().add("head", m -> ((ModelQuadruped) m).head).add("body", m -> ((ModelQuadruped) m).body)
                .add("leg1", m -> ((ModelQuadruped) m).leg1).add("leg2", m -> ((ModelQuadruped) m).leg2)
                .add("leg3", m -> ((ModelQuadruped) m).leg3).add("leg4", m -> ((ModelQuadruped) m).leg4);
    }

    private static Parts spider() {
        return new Parts().add("head", m -> ((ModelSpider) m).spiderHead).add("neck", m -> ((ModelSpider) m).spiderNeck)
                .add("body", m -> ((ModelSpider) m).spiderBody).add("leg1", m -> ((ModelSpider) m).spiderLeg1)
                .add("leg2", m -> ((ModelSpider) m).spiderLeg2).add("leg3", m -> ((ModelSpider) m).spiderLeg3)
                .add("leg4", m -> ((ModelSpider) m).spiderLeg4).add("leg5", m -> ((ModelSpider) m).spiderLeg5)
                .add("leg6", m -> ((ModelSpider) m).spiderLeg6).add("leg7", m -> ((ModelSpider) m).spiderLeg7)
                .add("leg8", m -> ((ModelSpider) m).spiderLeg8);
    }

    private static Parts minecart() {
        return new Parts().sides("bottom,back,front,right,left,dirt", m -> ((ModelMinecart) m).sideModels);
    }

    private static Parts chest() {
        return new Parts().add("lid", m -> ((ModelChest) m).chestLid).add("base", m -> ((ModelChest) m).chestBelow)
                .add("knob", m -> ((ModelChest) m).chestKnob);
    }

    private static Parts villager() {
        return new Parts().add("head", m -> ((ModelVillager) m).villagerHead).add("body", m -> ((ModelVillager) m).villagerBody)
                .add("arms", m -> ((ModelVillager) m).villagerArms).add("right_leg", m -> ((ModelVillager) m).rightVillagerLeg)
                .add("left_leg", m -> ((ModelVillager) m).leftVillagerLeg).add("nose", m -> ((ModelVillager) m).villagerNose);
    }

    private static Adapter entity(Class<?> entityClass, String name, float shadow, Supplier<ModelBase> model, Parts parts) {
        return new Adapter(name, false, shadow, model, parts, living(entityClass));
    }

    /** The adapters (a later one for the same renderer wins). */
    private static final List<Adapter> ADAPTERS = List.of(
            entity(EntityArmorStand.class, "armor_stand", 0.0F, ModelArmorStand::new, biped()
                    .add("right", m -> ((ModelArmorStand) m).standRightSide).add("left", m -> ((ModelArmorStand) m).standLeftSide)
                    .add("waist", m -> ((ModelArmorStand) m).standWaist).add("base", m -> ((ModelArmorStand) m).standBase)),
            entity(EntityBat.class, "bat", 0.25F, ModelBat::new,
                    new Parts().fields(ModelBat.class, "head,body,right_wing,left_wing,outer_right_wing,outer_left_wing")),
            entity(EntityBlaze.class, "blaze", 0.5F, ModelBlaze::new, new Parts()
                    .add("head", m -> (ModelRenderer) field(m, ModelBlaze.class, ModelRenderer.class, 0))
                    .numbered("stick", 12, ModelBlaze.class, 0)),
            new Adapter("boat", false, 0.5F, ModelBoat::new, new Parts().sides("bottom,back,front,right,left", m -> ((ModelBoat) m).boatSides),
                    entityField(EntityBoat.class, RenderBoat.class, ModelBase.class, 0)),
            entity(EntityCaveSpider.class, "cave_spider", 0.7F, ModelSpider::new, spider()),
            entity(EntityChicken.class, "chicken", 0.3F, ModelChicken::new, new Parts()
                    .add("head", m -> ((ModelChicken) m).head).add("body", m -> ((ModelChicken) m).body)
                    .add("right_leg", m -> ((ModelChicken) m).rightLeg).add("left_leg", m -> ((ModelChicken) m).leftLeg)
                    .add("right_wing", m -> ((ModelChicken) m).rightWing).add("left_wing", m -> ((ModelChicken) m).leftWing)
                    .add("bill", m -> ((ModelChicken) m).bill).add("chin", m -> ((ModelChicken) m).chin)),
            entity(EntityCow.class, "cow", 0.7F, ModelCow::new, quadruped()),
            entity(EntityCreeper.class, "creeper", 0.5F, ModelCreeper::new, new Parts()
                    .add("head", m -> ((ModelCreeper) m).head).add("armor", m -> ((ModelCreeper) m).creeperArmor)
                    .add("body", m -> ((ModelCreeper) m).body).add("leg1", m -> ((ModelCreeper) m).leg1)
                    .add("leg2", m -> ((ModelCreeper) m).leg2).add("leg3", m -> ((ModelCreeper) m).leg3)
                    .add("leg4", m -> ((ModelCreeper) m).leg4)),
            entity(EntityDragon.class, "dragon", 0.5F, () -> new ModelDragon(0.0F), new Parts().fields(ModelDragon.class,
                    "head,spine,jaw,body,rear_leg,front_leg,rear_leg_tip,front_leg_tip,rear_foot,front_foot,wing,wing_tip")),
            new Adapter("end_crystal", false, 0.5F, () -> new ModelEnderCrystal(0.0F, true),
                    new Parts().fields(ModelEnderCrystal.class, "cube,glass,base"),
                    entityField(EntityEnderCrystal.class, RenderEnderCrystal.class, ModelBase.class, 0)),
            entity(EntityEnderman.class, "enderman", 0.5F, () -> new ModelEnderman(0.0F), biped()),
            entity(EntityEndermite.class, "endermite", 0.3F, ModelEnderMite::new, new Parts().numbered("body", 4, ModelEnderMite.class, 0)),
            entity(EntityGhast.class, "ghast", 0.5F, ModelGhast::new, new Parts()
                    .add("body", m -> (ModelRenderer) field(m, ModelGhast.class, ModelRenderer.class, 0))
                    .numbered("tentacle", 9, ModelGhast.class, 0)),
            entity(EntityGuardian.class, "guardian", 0.5F, ModelGuardian::new, new Parts()
                    .add("body", m -> (ModelRenderer) field(m, ModelGuardian.class, ModelRenderer.class, 0))
                    .add("eye", m -> (ModelRenderer) field(m, ModelGuardian.class, ModelRenderer.class, 1))
                    .numbered("spine", 12, ModelGuardian.class, 0).numbered("tail", 3, ModelGuardian.class, 1)),
            entity(EntityHorse.class, "horse", 0.75F, ModelHorse::new, new Parts().fields(ModelHorse.class, "head,upper_mouth,lower_mouth,"
                    + "horse_left_ear,horse_right_ear,mule_left_ear,mule_right_ear,neck,horse_face_ropes,mane,body,tail_base,tail_middle,"
                    + "tail_tip,back_left_leg,back_left_shin,back_left_hoof,back_right_leg,back_right_shin,back_right_hoof,front_left_leg,"
                    + "front_left_shin,front_left_hoof,front_right_leg,front_right_shin,front_right_hoof,mule_left_chest,mule_right_chest,"
                    + "horse_saddle_bottom,horse_saddle_front,horse_saddle_back,horse_left_saddle_rope,horse_left_saddle_metal,"
                    + "horse_right_saddle_rope,horse_right_saddle_metal,horse_left_face_metal,horse_right_face_metal,horse_left_rein,"
                    + "horse_right_rein")),
            entity(EntityIronGolem.class, "iron_golem", 0.5F, ModelIronGolem::new, new Parts()
                    .add("head", m -> ((ModelIronGolem) m).ironGolemHead).add("body", m -> ((ModelIronGolem) m).ironGolemBody)
                    .add("right_arm", m -> ((ModelIronGolem) m).ironGolemRightArm).add("left_arm", m -> ((ModelIronGolem) m).ironGolemLeftArm)
                    .add("left_leg", m -> ((ModelIronGolem) m).ironGolemLeftLeg).add("right_leg", m -> ((ModelIronGolem) m).ironGolemRightLeg)),
            new Adapter("lead_knot", false, 0.0F, ModelLeashKnot::new, new Parts().add("knot", m -> ((ModelLeashKnot) m).field_110723_a),
                    entityField(EntityLeashKnot.class, RenderLeashKnot.class, ModelLeashKnot.class, 0)),
            entity(EntityMagmaCube.class, "magma_cube", 0.5F, ModelMagmaCube::new, new Parts()
                    .add("core", m -> (ModelRenderer) field(m, ModelMagmaCube.class, ModelRenderer.class, 0))
                    .numbered("segment", 8, ModelMagmaCube.class, 0)),
            new Adapter("minecart", false, 0.5F, ModelMinecart::new, minecart(),
                    entityField(EntityMinecart.class, RenderMinecart.class, ModelBase.class, 0)),
            new Adapter("tnt_minecart", false, 0.5F, ModelMinecart::new, minecart(),
                    entityField(EntityMinecartTNT.class, RenderMinecart.class, ModelBase.class, 0)),
            new Adapter("spawner_minecart", false, 0.5F, ModelMinecart::new, minecart(),
                    entityField(EntityMinecartMobSpawner.class, RenderMinecart.class, ModelBase.class, 0)),
            entity(EntityMooshroom.class, "mooshroom", 0.7F, ModelCow::new, quadruped()),
            entity(EntityOcelot.class, "ocelot", 0.4F, ModelOcelot::new, new Parts().fields(ModelOcelot.class,
                    "back_left_leg,back_right_leg,front_left_leg,front_right_leg,tail,tail2,head,body")),
            entity(EntityPig.class, "pig", 0.7F, ModelPig::new, quadruped()),
            entity(EntityPigZombie.class, "zombie_pigman", 0.5F, ModelZombie::new, biped()),
            entity(EntityRabbit.class, "rabbit", 0.3F, ModelRabbit::new, new Parts().fields(ModelRabbit.class,
                    "left_foot,right_foot,left_thigh,right_thigh,body,left_arm,right_arm,head,right_ear,left_ear,tail,nose")),
            entity(EntitySheep.class, "sheep", 0.7F, ModelSheep2::new, quadruped()),
            entity(EntitySilverfish.class, "silverfish", 0.3F, ModelSilverfish::new, new Parts()
                    .numbered("body", 7, ModelSilverfish.class, 0).numbered("wing", 3, ModelSilverfish.class, 1)),
            entity(EntitySkeleton.class, "skeleton", 0.7F, ModelSkeleton::new, biped()),
            entity(EntitySlime.class, "slime", 0.25F, () -> new ModelSlime(16),
                    new Parts().fields(ModelSlime.class, "body,left_eye,right_eye,mouth")),
            entity(EntitySnowman.class, "snow_golem", 0.5F, ModelSnowMan::new, new Parts()
                    .add("body", m -> ((ModelSnowMan) m).body).add("body_bottom", m -> ((ModelSnowMan) m).bottomBody)
                    .add("head", m -> ((ModelSnowMan) m).head).add("right_hand", m -> ((ModelSnowMan) m).rightHand)
                    .add("left_hand", m -> ((ModelSnowMan) m).leftHand)),
            entity(EntitySpider.class, "spider", 1.0F, ModelSpider::new, spider()),
            entity(EntitySquid.class, "squid", 0.7F, ModelSquid::new, new Parts()
                    .add("body", m -> (ModelRenderer) field(m, ModelSquid.class, ModelRenderer.class, 0))
                    .numbered("tentacle", 8, ModelSquid.class, 0)),
            entity(EntityVillager.class, "villager", 0.5F, () -> new ModelVillager(0.0F), villager()),
            entity(EntityWitch.class, "witch", 0.5F, () -> new ModelWitch(0.0F), villager()
                    .add("mole", m -> (ModelRenderer) field(m, ModelWitch.class, ModelRenderer.class, 0))
                    .extra("hat", m -> (ModelRenderer) field(m, ModelWitch.class, ModelRenderer.class, 1))),
            entity(EntityWither.class, "wither", 0.5F, () -> new ModelWither(0.0F), new Parts()
                    .numbered("body", 3, ModelWither.class, 0).numbered("head", 3, ModelWither.class, 1)),
            new Adapter("wither_skull", false, 0.0F, ModelSkeletonHead::new, new Parts().add("head", m -> ((ModelSkeletonHead) m).skeletonHead),
                    entityField(EntityWitherSkull.class, RenderWitherSkull.class, ModelSkeletonHead.class, 0)),
            entity(EntityWolf.class, "wolf", 0.5F, ModelWolf::new, new Parts()
                    .add("head", m -> ((ModelWolf) m).wolfHeadMain).add("body", m -> ((ModelWolf) m).wolfBody)
                    .add("leg1", m -> ((ModelWolf) m).wolfLeg1).add("leg2", m -> ((ModelWolf) m).wolfLeg2)
                    .add("leg3", m -> ((ModelWolf) m).wolfLeg3).add("leg4", m -> ((ModelWolf) m).wolfLeg4)
                    .add("tail", m -> (ModelRenderer) field(m, ModelWolf.class, ModelRenderer.class, 6))
                    .add("mane", m -> (ModelRenderer) field(m, ModelWolf.class, ModelRenderer.class, 7))),
            entity(EntityZombie.class, "zombie", 0.5F, ModelZombie::new, biped()),
            new Adapter("sheep_wool", false, 0.7F, ModelSheep1::new, quadruped(), (model, shadow, texture) -> {
                if (!(renderer(EntitySheep.class) instanceof RendererLivingEntity<?> render)) {
                    return false;
                }
                for (LayerRenderer<?> layer : render.layerRenderers) {
                    if (layer instanceof LayerSheepWool) {
                        return setField(layer, LayerSheepWool.class, ModelSheep1.class, 0, model);
                    }
                }
                return false;
            }),
            new Adapter("banner", true, 0.0F, ModelBanner::new, new Parts().add("slate", m -> ((ModelBanner) m).bannerSlate)
                    .add("stand", m -> ((ModelBanner) m).bannerStand).add("top", m -> ((ModelBanner) m).bannerTop),
                    tileField(TileEntityBanner.class, TileEntityBannerRenderer.class, ModelBanner.class, 0)),
            new Adapter("book", true, 0.0F, ModelBook::new, new Parts()
                    .add("cover_right", m -> ((ModelBook) m).coverRight).add("cover_left", m -> ((ModelBook) m).coverLeft)
                    .add("pages_right", m -> ((ModelBook) m).pagesRight).add("pages_left", m -> ((ModelBook) m).pagesLeft)
                    .add("flipping_page_right", m -> ((ModelBook) m).flippingPageRight)
                    .add("flipping_page_left", m -> ((ModelBook) m).flippingPageLeft).add("book_spine", m -> ((ModelBook) m).bookSpine),
                    tileField(TileEntityEnchantmentTable.class, TileEntityEnchantmentTableRenderer.class, ModelBook.class, 0)),
            new Adapter("chest", true, 0.0F, ModelChest::new, chest(),
                    tileField(TileEntityChest.class, TileEntityChestRenderer.class, ModelChest.class, 0)),
            new Adapter("chest_large", true, 0.0F, ModelLargeChest::new, chest(),
                    tileField(TileEntityChest.class, TileEntityChestRenderer.class, ModelChest.class, 1)),
            new Adapter("ender_chest", true, 0.0F, ModelChest::new, chest(),
                    tileField(TileEntityEnderChest.class, TileEntityEnderChestRenderer.class, ModelChest.class, 0)),
            new Adapter("head_humanoid", true, 0.0F, ModelHumanoidHead::new, new Parts()
                    .add("head", m -> ((ModelSkeletonHead) m).skeletonHead)
                    .extra("head2", m -> (ModelRenderer) field(m, ModelHumanoidHead.class, ModelRenderer.class, 0)),
                    tileField(TileEntitySkull.class, TileEntitySkullRenderer.class, ModelSkeletonHead.class, 1)),
            // The skeleton head only.
            new Adapter("head_skeleton", true, 0.0F, () -> new ModelSkeletonHead(0, 0, 64, 32),
                    new Parts().add("head", m -> ((ModelSkeletonHead) m).skeletonHead),
                    tileField(TileEntitySkull.class, TileEntitySkullRenderer.class, ModelSkeletonHead.class, 0)),
            new Adapter("sign", true, 0.0F, ModelSign::new, new Parts().add("board", m -> ((ModelSign) m).signBoard)
                    .add("stick", m -> ((ModelSign) m).signStick),
                    tileField(TileEntitySign.class, TileEntitySignRenderer.class, ModelSign.class, 0)));

    static void free(int list) {
        GLAllocation.deleteDisplayLists(list);
    }
}
