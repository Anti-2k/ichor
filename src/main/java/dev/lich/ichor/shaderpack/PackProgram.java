package dev.lich.ichor.shaderpack;

import java.util.List;

/** A program of a pack for one dimension: its source, ready for {@code gl.Glsl}, and what it says it draws to. */
public final class PackProgram {
    /** A compute shader, run before the program (Iris: {@code composite1.csh}, {@code composite1_a.csh}, ...). */
    public record Compute(String path, String source, List<String> files) {
    }

    public final ProgramId id;
    /** Its path without the extension, as the pack's properties name it: {@code composite1}, {@code world-1/final}. */
    public final String path;
    /** The stages' sources with includes, settings and macros in place, or null for a stage the pack doesn't have. */
    public final String vertex;
    public final String fragment;
    /** The files the sources came from: the numbers in their {@code #line}s, and so in compile errors, are indices here. */
    public final List<String> vertexFiles;
    public final List<String> fragmentFiles;
    public final List<Compute> computes;
    /** The colour buffers its outputs go to, -1 for one that goes nowhere, or null: all of them. */
    int[] drawBuffers;
    /** Colour buffers that need mipmaps made before it runs, a bit each. */
    int mipmaps;

    PackProgram(ProgramId id, String path, String vertex, List<String> vertexFiles, String fragment, List<String> fragmentFiles,
                List<Compute> computes) {
        this.computes = computes;
        this.id = id;
        this.path = path;
        this.vertex = vertex;
        this.vertexFiles = vertexFiles;
        this.fragment = fragment;
        this.fragmentFiles = fragmentFiles;
    }

    public int[] drawBuffers() {
        return drawBuffers == null ? null : drawBuffers.clone();
    }

    public int mipmaps() {
        return mipmaps;
    }
}
