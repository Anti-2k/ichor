package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.patch.Settings;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.culling.Frustum;

/**
 * Particles out of view aren't drawn: {@code EffectRenderer.renderParticles} has every particle look up its light and
 * write its quad, behind the camera and inside hills too. A particle is drawn when the box its quad can reach is in
 * the frustum and in a chunk section drawn this frame ({@link Sections}).
 */
public final class Particles {
    private static Frustum frustum;

    private Particles() {
    }

    /** At the start of renderParticles, once the camera's position for particles is set. */
    public static void begin() {
        frustum = new Frustum();
        frustum.setPosition(EntityFX.interpPosX, EntityFX.interpPosY, EntityFX.interpPosZ);
    }

    /** Whether the particle is drawn. */
    public static boolean visible(EntityFX particle, float partialTicks) {
        if (frustum == null || !Settings.cullParticle(particle.getClass())) {
            return true;
        }
        double x = particle.prevPosX + (particle.posX - particle.prevPosX) * partialTicks;
        double y = particle.prevPosY + (particle.posY - particle.prevPosY) * partialTicks;
        double z = particle.prevPosZ + (particle.posZ - particle.prevPosZ) * partialTicks;
        double r = Settings.PARTICLE_REACH;
        return frustum.isBoxInFrustum(x - r, y - r, z - r, x + r, y + r, z + r)
                && Sections.visible(x - r, y - r, z - r, x + r, y + r, z + r);
    }
}
