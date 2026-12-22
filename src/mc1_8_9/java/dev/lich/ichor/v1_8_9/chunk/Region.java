package dev.lich.ichor.v1_8_9.chunk;

/** A chunk section's {@code RegionRenderCache}, with the mod's copy of it ({@code RegionRenderCacheMixin}). */
public interface Region {
    /** Its copy. */
    SectionCopy ichor$copy();
}
