package dev.lich.ichor.shaderpack;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** What a shader pack needs of the game's textures, by OpenGL's numbers for them: each version's answers. Render thread. */
public interface GameTextures {
    /**
     * Where a texture's normal and specular maps are: {@code atlas} with a part per sprite, else one part, the whole.
     */
    record Maps(boolean atlas, List<Part> parts) {
    }

    /**
     * A sprite's place in its atlas, with {@code border} texels of it around its image (its own, repeated), and its
     * maps ({@code stone_n.png}, {@code stone_s.png}). Any thread can open them.
     */
    record Part(int x, int y, int width, int height, int border, File normal, File specular) {
    }

    /** A resource pack's file, which needn't be there. */
    interface File {
        InputStream open() throws IOException;
    }

    /** A texture's maps; null for one that isn't an image of the resource packs. */
    Maps maps(int texture);

    /** The game's texture of a name ({@code minecraft:textures/atlas/blocks.png}), or 0. */
    int texture(String location);
}
