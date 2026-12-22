package dev.lich.ichor.v1_8_9.pack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.model.PositionTextureVertex;
import net.minecraft.client.model.TexturedQuad;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.List;

/**
 * A part of a custom entity model ({@link Cem}): a model renderer with what OptiFine adds to the game's (a scale, a
 * texture of its own, boxes with a UV rectangle per face, flat "sprites", an id, and the animations it runs each time
 * it is drawn).
 */
public final class CemPart extends ModelRenderer {
    public float scaleX = 1.0F;
    public float scaleY = 1.0F;
    public float scaleZ = 1.0F;
    boolean mirrorV;
    ResourceLocation texture;
    final String id;
    /** The animations, run before the part is drawn (they may move any part, this one included). */
    Runnable animations;
    private final List<TexturedQuad[]> boxes = new ArrayList<>();
    private final List<float[]> sprites = new ArrayList<>();
    private int list = -1;

    CemPart(ModelBase model, String id) {
        super(model);
        this.id = id;
    }

    /** Frees the part's display list (the model is no longer used). */
    void free() {
        if (list >= 0) {
            Cem.free(list);
            list = -1;
        }
    }

    /** A box from a texture offset, as the game's {@code ModelBox}. */
    void box(int u, int v, float x, float y, float z, int dx, int dy, int dz, float delta) {
        PositionTextureVertex[] p = corners(x, y, z, dx, dy, dz, delta);
        float w = textureWidth;
        float h = textureHeight;
        TexturedQuad[] quads = {
                new TexturedQuad(new PositionTextureVertex[]{p[5], p[1], p[2], p[6]}, u + dz + dx, v + dz, u + dz + dx + dz, v + dz + dy, w, h),
                new TexturedQuad(new PositionTextureVertex[]{p[0], p[4], p[7], p[3]}, u, v + dz, u + dz, v + dz + dy, w, h),
                new TexturedQuad(new PositionTextureVertex[]{p[5], p[4], p[0], p[1]}, u + dz, v, u + dz + dx, v + dz, w, h),
                new TexturedQuad(new PositionTextureVertex[]{p[2], p[3], p[7], p[6]}, u + dz + dx, v + dz, u + dz + dx + dx, v, w, h),
                new TexturedQuad(new PositionTextureVertex[]{p[1], p[0], p[3], p[2]}, u + dz, v + dz, u + dz + dx, v + dz + dy, w, h),
                new TexturedQuad(new PositionTextureVertex[]{p[4], p[5], p[6], p[7]}, u + dz + dx + dz, v + dz, u + dz + dx + dz + dx, v + dz + dy, w, h)};
        add(quads);
    }

    /** A box with a UV rectangle per face (down, up, north, south, west, east; null for none). */
    void box(int[][] uvs, float x, float y, float z, float dx, float dy, float dz, float delta) {
        PositionTextureVertex[] p = corners(x, y, z, dx, dy, dz, delta);
        TexturedQuad[] quads = {
                face(new PositionTextureVertex[]{p[5], p[1], p[2], p[6]}, uvs[4], false),
                face(new PositionTextureVertex[]{p[0], p[4], p[7], p[3]}, uvs[5], false),
                face(new PositionTextureVertex[]{p[5], p[4], p[0], p[1]}, uvs[1], true),
                face(new PositionTextureVertex[]{p[2], p[3], p[7], p[6]}, uvs[0], true),
                face(new PositionTextureVertex[]{p[1], p[0], p[3], p[2]}, uvs[2], false),
                face(new PositionTextureVertex[]{p[4], p[5], p[6], p[7]}, uvs[3], false)};
        add(quads);
    }

    private TexturedQuad face(PositionTextureVertex[] corners, int[] uv, boolean reversed) {
        if (uv == null) {
            return null;
        }
        return reversed ? new TexturedQuad(corners, uv[2], uv[3], uv[0], uv[1], textureWidth, textureHeight)
                : new TexturedQuad(corners, uv[0], uv[1], uv[2], uv[3], textureWidth, textureHeight);
    }

    private void add(TexturedQuad[] quads) {
        if (mirror) {
            for (TexturedQuad quad : quads) {
                if (quad != null) {
                    quad.flipFace();
                }
            }
        }
        boxes.add(quads);
    }

    private PositionTextureVertex[] corners(float x, float y, float z, float dx, float dy, float dz, float delta) {
        float x2 = x + dx + delta;
        float y2 = y + dy + delta;
        float z2 = z + dz + delta;
        float x1 = x - delta;
        float y1 = y - delta;
        float z1 = z - delta;
        if (mirror) {
            float t = x2;
            x2 = x1;
            x1 = t;
        }
        return new PositionTextureVertex[]{
                new PositionTextureVertex(x1, y1, z1, 0.0F, 0.0F), new PositionTextureVertex(x2, y1, z1, 0.0F, 8.0F),
                new PositionTextureVertex(x2, y2, z1, 8.0F, 8.0F), new PositionTextureVertex(x1, y2, z1, 8.0F, 0.0F),
                new PositionTextureVertex(x1, y1, z2, 0.0F, 0.0F), new PositionTextureVertex(x2, y1, z2, 0.0F, 8.0F),
                new PositionTextureVertex(x2, y2, z2, 8.0F, 8.0F), new PositionTextureVertex(x1, y2, z2, 8.0F, 0.0F)};
    }

    /** A flat textured box: the texture rectangle extruded {@code sz} deep, pixel by pixel. */
    void sprite(int u, int v, float x, float y, float z, int sx, int sy, int sz, float add) {
        float minU = u / textureWidth;
        float minV = v / textureHeight;
        float maxU = (u + sx) / textureWidth;
        float maxV = (v + sy) / textureHeight;
        sprites.add(new float[]{x, y, z, sx, sy, sz, minU, minV, maxU, maxV});
    }

    private void compile(float scale) {
        list = GLAllocation.generateDisplayLists(1);
        GL11.glNewList(list, GL11.GL_COMPILE);
        WorldRenderer buffer = Tessellator.getInstance().getWorldRenderer();
        for (TexturedQuad[] quads : boxes) {
            for (TexturedQuad quad : quads) {
                if (quad != null) {
                    quad.draw(buffer, scale);
                }
            }
        }
        for (float[] s : sprites) {
            GlStateManager.translate(s[0] * scale, s[1] * scale, s[2] * scale);
            float minU = mirror ? s[8] : s[6];
            float maxU = mirror ? s[6] : s[8];
            float minV = mirrorV ? s[9] : s[7];
            float maxV = mirrorV ? s[7] : s[9];
            flat(minU, minV, maxU, maxV, (int) s[3], (int) s[4], scale * s[5]);
            GlStateManager.translate(-s[0] * scale, -s[1] * scale, -s[2] * scale);
        }
        GL11.glEndList();
    }

    /** A texture rectangle as a slab {@code depth} thick: front, back, and a strip per pixel column and row. */
    private void flat(float minU, float minV, float maxU, float maxV, int columns, int rows, float depth) {
        float d = Math.max(depth, 6.25E-4F);
        float du = maxU - minU;
        float dv = maxV - minV;
        double w = Math.abs(du) * (textureWidth / 16.0F);
        double h = Math.abs(dv) * (textureHeight / 16.0F);
        Tessellator t = Tessellator.getInstance();
        WorldRenderer b = t.getWorldRenderer();
        GL11.glNormal3f(0.0F, 0.0F, -1.0F);
        b.begin(7, DefaultVertexFormats.POSITION_TEX);
        b.pos(0, h, 0).tex(minU, maxV).endVertex();
        b.pos(w, h, 0).tex(maxU, maxV).endVertex();
        b.pos(w, 0, 0).tex(maxU, minV).endVertex();
        b.pos(0, 0, 0).tex(minU, minV).endVertex();
        t.draw();
        GL11.glNormal3f(0.0F, 0.0F, 1.0F);
        b.begin(7, DefaultVertexFormats.POSITION_TEX);
        b.pos(0, 0, d).tex(minU, minV).endVertex();
        b.pos(w, 0, d).tex(maxU, minV).endVertex();
        b.pos(w, h, d).tex(maxU, maxV).endVertex();
        b.pos(0, h, d).tex(minU, maxV).endVertex();
        t.draw();
        float halfU = 0.5F * du / columns;
        float halfV = 0.5F * dv / rows;
        GL11.glNormal3f(-1.0F, 0.0F, 0.0F);
        b.begin(7, DefaultVertexFormats.POSITION_TEX);
        for (int i = 0; i < columns; i++) {
            float f = (float) i / columns;
            float tu = minU + du * f + halfU;
            b.pos(f * w, h, d).tex(tu, maxV).endVertex();
            b.pos(f * w, h, 0).tex(tu, maxV).endVertex();
            b.pos(f * w, 0, 0).tex(tu, minV).endVertex();
            b.pos(f * w, 0, d).tex(tu, minV).endVertex();
        }
        t.draw();
        GL11.glNormal3f(1.0F, 0.0F, 0.0F);
        b.begin(7, DefaultVertexFormats.POSITION_TEX);
        for (int i = 0; i < columns; i++) {
            float f = (float) i / columns;
            float tu = minU + du * f + halfU;
            float f2 = f + 1.0F / columns;
            b.pos(f2 * w, 0, d).tex(tu, minV).endVertex();
            b.pos(f2 * w, 0, 0).tex(tu, minV).endVertex();
            b.pos(f2 * w, h, 0).tex(tu, maxV).endVertex();
            b.pos(f2 * w, h, d).tex(tu, maxV).endVertex();
        }
        t.draw();
        GL11.glNormal3f(0.0F, 1.0F, 0.0F);
        b.begin(7, DefaultVertexFormats.POSITION_TEX);
        for (int i = 0; i < rows; i++) {
            float f = (float) i / rows;
            float tv = minV + dv * f + halfV;
            float f2 = f + 1.0F / rows;
            b.pos(0, f2 * h, d).tex(minU, tv).endVertex();
            b.pos(w, f2 * h, d).tex(maxU, tv).endVertex();
            b.pos(w, f2 * h, 0).tex(maxU, tv).endVertex();
            b.pos(0, f2 * h, 0).tex(minU, tv).endVertex();
        }
        t.draw();
        GL11.glNormal3f(0.0F, -1.0F, 0.0F);
        b.begin(7, DefaultVertexFormats.POSITION_TEX);
        for (int i = 0; i < rows; i++) {
            float f = (float) i / rows;
            float tv = minV + dv * f + halfV;
            b.pos(w, f * h, d).tex(maxU, tv).endVertex();
            b.pos(0, f * h, d).tex(minU, tv).endVertex();
            b.pos(0, f * h, 0).tex(minU, tv).endVertex();
            b.pos(w, f * h, 0).tex(maxU, tv).endVertex();
        }
        t.draw();
    }

    /** Binds the part's texture; the texture bound before, to put back (0 for none). */
    private int bind() {
        if (texture == null) {
            return 0;
        }
        int previous = Cem.boundTexture();
        Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
        return previous;
    }

    private boolean scaled() {
        return scaleX != 1.0F || scaleY != 1.0F || scaleZ != 1.0F;
    }

    private void drawContents(float scale) {
        boolean scaled = scaled();
        if (scaled) {
            GlStateManager.scale(scaleX, scaleY, scaleZ);
        }
        GlStateManager.callList(list);
        if (childModels != null) {
            for (ModelRenderer child : childModels) {
                child.render(scale);
            }
        }
        if (scaled) {
            GlStateManager.scale(1.0F / scaleX, 1.0F / scaleY, 1.0F / scaleZ);
        }
    }

    @Override
    public void render(float scale) {
        if (isHidden || !showModel || texture != null && Cem.skipTextured()) {
            return;
        }
        if (list < 0) {
            compile(scale);
        }
        int previous = bind();
        if (animations != null) {
            animations.run();
        }
        GlStateManager.translate(offsetX, offsetY, offsetZ);
        if (rotateAngleX == 0.0F && rotateAngleY == 0.0F && rotateAngleZ == 0.0F) {
            if (rotationPointX == 0.0F && rotationPointY == 0.0F && rotationPointZ == 0.0F) {
                drawContents(scale);
            } else {
                GlStateManager.translate(rotationPointX * scale, rotationPointY * scale, rotationPointZ * scale);
                drawContents(scale);
                GlStateManager.translate(-rotationPointX * scale, -rotationPointY * scale, -rotationPointZ * scale);
            }
        } else {
            GlStateManager.pushMatrix();
            GlStateManager.translate(rotationPointX * scale, rotationPointY * scale, rotationPointZ * scale);
            if (rotateAngleZ != 0.0F) {
                GlStateManager.rotate(rotateAngleZ * (180F / (float) Math.PI), 0.0F, 0.0F, 1.0F);
            }
            if (rotateAngleY != 0.0F) {
                GlStateManager.rotate(rotateAngleY * (180F / (float) Math.PI), 0.0F, 1.0F, 0.0F);
            }
            if (rotateAngleX != 0.0F) {
                GlStateManager.rotate(rotateAngleX * (180F / (float) Math.PI), 1.0F, 0.0F, 0.0F);
            }
            drawContents(scale);
            GlStateManager.popMatrix();
        }
        GlStateManager.translate(-offsetX, -offsetY, -offsetZ);
        if (previous != 0) {
            GlStateManager.bindTexture(previous);
        }
    }

    @Override
    public void renderWithRotation(float scale) {
        if (isHidden || !showModel || texture != null && Cem.skipTextured()) {
            return;
        }
        if (list < 0) {
            compile(scale);
        }
        int previous = bind();
        if (animations != null) {
            animations.run();
        }
        GlStateManager.pushMatrix();
        GlStateManager.translate(rotationPointX * scale, rotationPointY * scale, rotationPointZ * scale);
        if (rotateAngleY != 0.0F) {
            GlStateManager.rotate(rotateAngleY * (180F / (float) Math.PI), 0.0F, 1.0F, 0.0F);
        }
        if (rotateAngleX != 0.0F) {
            GlStateManager.rotate(rotateAngleX * (180F / (float) Math.PI), 1.0F, 0.0F, 0.0F);
        }
        if (rotateAngleZ != 0.0F) {
            GlStateManager.rotate(rotateAngleZ * (180F / (float) Math.PI), 0.0F, 0.0F, 1.0F);
        }
        drawContents(scale);
        GlStateManager.popMatrix();
        if (previous != 0) {
            GlStateManager.bindTexture(previous);
        }
    }

    @Override
    public void postRender(float scale) {
        if (isHidden || !showModel) {
            return;
        }
        if (rotateAngleX == 0.0F && rotateAngleY == 0.0F && rotateAngleZ == 0.0F) {
            if (rotationPointX != 0.0F || rotationPointY != 0.0F || rotationPointZ != 0.0F) {
                GlStateManager.translate(rotationPointX * scale, rotationPointY * scale, rotationPointZ * scale);
            }
        } else {
            GlStateManager.translate(rotationPointX * scale, rotationPointY * scale, rotationPointZ * scale);
            if (rotateAngleZ != 0.0F) {
                GlStateManager.rotate(rotateAngleZ * (180F / (float) Math.PI), 0.0F, 0.0F, 1.0F);
            }
            if (rotateAngleY != 0.0F) {
                GlStateManager.rotate(rotateAngleY * (180F / (float) Math.PI), 0.0F, 1.0F, 0.0F);
            }
            if (rotateAngleX != 0.0F) {
                GlStateManager.rotate(rotateAngleX * (180F / (float) Math.PI), 1.0F, 0.0F, 0.0F);
            }
        }
    }
}
