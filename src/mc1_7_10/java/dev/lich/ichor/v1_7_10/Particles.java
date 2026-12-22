package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_7_10.chunk.Culling;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.culling.Frustrum;

/**
 * Particles out of view aren't drawn: {@code EffectRenderer.renderParticles} has every particle look up its light and
 * write its quad, behind the camera and inside hills too. A particle is drawn when the box its quad can reach is in
 * the frustum and in a chunk section the culling walk found ({@link Culling}).
 */
public final class Particles {
    private static Frustrum frustum;
    private static EntityFX last;
    private static boolean lastVisible;

    private Particles() {
    }

    /** At the start of renderParticles, once the camera's position for particles is set. */
    public static void begin() {
        frustum = new Frustrum();
        frustum.setPosition(EntityFX.interpPosX, EntityFX.interpPosY, EntityFX.interpPosZ);
        last = null;
    }

    /** Whether the particle is drawn (asked for its light, then for its quad: the answer is kept for the second). */
    public static boolean visible(EntityFX particle, float partialTicks) {
        if (particle != last) {
            last = particle;
            lastVisible = inView(particle, partialTicks);
        }
        return lastVisible;
    }

    private static boolean inView(EntityFX particle, float partialTicks) {
        if (frustum == null || !Settings.cullParticle(particle.getClass())) {
            return true;
        }
        double x = particle.prevPosX + (particle.posX - particle.prevPosX) * partialTicks;
        double y = particle.prevPosY + (particle.posY - particle.prevPosY) * partialTicks;
        double z = particle.prevPosZ + (particle.posZ - particle.prevPosZ) * partialTicks;
        double r = Settings.PARTICLE_REACH;
        return frustum.isBoxInFrustum(x - r, y - r, z - r, x + r, y + r, z + r)
                && Culling.visible(x - r, y - r, z - r, x + r, y + r, z + r);
    }
}
