package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.pack.Formats;
import dev.lich.ichor.pack.PackFiles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.AbstractResourcePack;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.ResourcePackRepository;

import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** The enabled resource packs' files ({@link PackFiles}), for the formats that list folders. */
public final class Packs {
    private Packs() {
    }

    /** The files of the packs the game has on now, its own resources below them. */
    public static PackFiles files() {
        List<File> roots = new ArrayList<>();
        for (Object entry : Minecraft.getMinecraft().getResourcePackRepository().getRepositoryEntries()) {
            IResourcePack pack = ((ResourcePackRepository.Entry) entry).getResourcePack();
            if (pack instanceof AbstractResourcePack files) {
                roots.add(files.resourcePackFile);
            }
        }
        return new PackFiles(roots);
    }

    /** The resources as the shared formats read them: the top-most copy of a file, and the packs' files when listed. */
    public static Formats.Files resources(IResourceManager resources) {
        return new Formats.Files() {
            private PackFiles files;

            @Override
            public InputStream open(String path) {
                try {
                    return resources.getResource(new ResourceLocation(path)).getInputStream();
                } catch (Exception e) {
                    return null;
                }
            }

            @Override
            public boolean has(String path) {
                try {
                    resources.getResource(new ResourceLocation(path)).getInputStream().close();
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }

            @Override
            public PackFiles files() {
                if (files == null) {
                    files = Packs.files();
                }
                return files;
            }
        };
    }
}
