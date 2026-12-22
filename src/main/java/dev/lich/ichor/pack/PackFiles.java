package dev.lich.ichor.pack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The files of the enabled resource packs, by name: what OptiFine's formats need that the game's resource manager
 * doesn't give, a listing of a folder (every {@code .properties} under {@code optifine/ctm}, say). Each pack is a zip
 * or a folder; the names are paths within {@code assets/minecraft}, as the formats use them. Made anew on every
 * resource reload, from the packs in the order the game stacks them (the last one on top).
 */
public final class PackFiles {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final String ASSETS = "assets/minecraft/";

    /** Per pack, lowest first: the names of its files within assets/minecraft. */
    private final List<List<String>> packs = new ArrayList<>();
    private final List<Set<String>> packSets = new ArrayList<>();
    private final List<String> packNames = new ArrayList<>();
    private final List<File> packRoots = new ArrayList<>();
    /** Every pack's names together. */
    private final Set<String> all = new HashSet<>();

    /** The packs' files, {@code roots} lowest first (each a zip or a folder; others are skipped). */
    public PackFiles(List<File> roots) {
        for (File root : roots) {
            List<String> names = new ArrayList<>();
            try {
                if (root.isDirectory()) {
                    Path base = root.toPath().resolve(ASSETS);
                    if (Files.isDirectory(base)) {
                        try (Stream<Path> files = Files.walk(base)) {
                            files.filter(Files::isRegularFile).forEach(file -> names.add(base.relativize(file).toString().replace('\\', '/')));
                        }
                    }
                } else if (root.isFile()) {
                    try (ZipFile zip = new ZipFile(root)) {
                        Enumeration<? extends ZipEntry> entries = zip.entries();
                        while (entries.hasMoreElements()) {
                            ZipEntry entry = entries.nextElement();
                            String name = entry.getName();
                            if (!entry.isDirectory() && name.startsWith(ASSETS)) {
                                names.add(name.substring(ASSETS.length()));
                            }
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                LOG.warn("Ichor: can't list the resource pack {}: {}", root, e.toString());
            }
            packs.add(names);
            packSets.add(new HashSet<>(names));
            packRoots.add(root);
            packNames.add(root.getName());
            all.addAll(names);
        }
    }

    /**
     * The files under {@code folder} (a path within assets/minecraft, ending in {@code /}) whose names end with
     * {@code suffix}, of every pack, each name once, sorted.
     */
    public List<String> list(String folder, String suffix) {
        TreeSet<String> found = new TreeSet<>();
        String lowerSuffix = suffix.toLowerCase(Locale.ROOT);
        for (List<String> names : packs) {
            for (String name : names) {
                if (name.startsWith(folder) && name.toLowerCase(Locale.ROOT).endsWith(lowerSuffix)) {
                    found.add(name);
                }
            }
        }
        return new ArrayList<>(found);
    }

    /**
     * Per pack, lowest first, the files under {@code folder} ending with {@code suffix}, sorted: for formats whose
     * rules add up over the packs (connected textures), each pack's own.
     */
    public List<List<String>> listPerPack(String folder, String suffix) {
        List<List<String>> result = new ArrayList<>();
        String lowerSuffix = suffix.toLowerCase(Locale.ROOT);
        for (List<String> names : packs) {
            TreeSet<String> found = new TreeSet<>();
            for (String name : names) {
                if (name.startsWith(folder) && name.toLowerCase(Locale.ROOT).endsWith(lowerSuffix)) {
                    found.add(name);
                }
            }
            result.add(new ArrayList<>(found));
        }
        return result;
    }

    /** The number of packs. */
    public int size() {
        return packs.size();
    }

    /** A pack's file name, for log lines. */
    public String name(int pack) {
        return packNames.get(pack);
    }

    /** The highest pack that has this file, or -1 if none does (the game's own resources then). */
    public int definingPack(String path) {
        for (int i = packSets.size() - 1; i >= 0; i--) {
            if (packSets.get(i).contains(path)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * A file of this pack (not the top pack's copy, as formats that read each pack's own rules need), or null if the
     * pack doesn't have it or it can't be read.
     */
    public java.io.InputStream open(int pack, String path) {
        if (!has(pack, path)) {
            return null;
        }
        File root = packRoots.get(pack);
        try {
            if (root.isDirectory()) {
                return Files.newInputStream(root.toPath().resolve(ASSETS + path));
            }
            try (ZipFile zip = new ZipFile(root)) {
                ZipEntry entry = zip.getEntry(ASSETS + path);
                if (entry == null) {
                    return null;
                }
                try (java.io.InputStream in = zip.getInputStream(entry)) {
                    return new java.io.ByteArrayInputStream(in.readAllBytes());
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("Ichor: can't read {} from {}: {}", path, root, e.toString());
            return null;
        }
    }

    /** Whether this pack has the file. */
    public boolean has(int pack, String path) {
        return packSets.get(pack).contains(path);
    }

    /** A pack's files within assets/minecraft, in the order the pack lists them. */
    public List<String> names(int pack) {
        return packs.get(pack);
    }

    /** Whether some pack has this file. */
    public boolean has(String path) {
        return all.contains(path);
    }
}
