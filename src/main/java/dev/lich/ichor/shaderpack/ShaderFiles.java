package dev.lich.ichor.shaderpack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * A shader pack's files: a folder or a zip in the game's {@code shaderpacks} directory, with its {@code shaders} folder
 * at the top or (zips) inside one other folder, as OptiFine takes them. Paths are from the pack's top, with '/'
 * ({@code shaders/final.fsh}); {@code .} and {@code ..} in them are resolved, never to outside the pack.
 */
public final class ShaderFiles implements AutoCloseable {
    /** The file or folder's name, which the pack's settings are kept under ({@code <name>.txt} beside it). */
    public final String name;
    private final Path folder;
    private final ZipFile zip;
    /** The folder inside the zip that holds {@code shaders}, with its '/', or "". */
    private final String base;

    private ShaderFiles(String name, Path folder, ZipFile zip, String base) {
        this.name = name;
        this.folder = folder;
        this.zip = zip;
        this.base = base;
    }

    /** Opens a pack; throws if it's neither a folder nor a zip, or has no {@code shaders} folder. */
    public static ShaderFiles open(Path path) throws IOException {
        String name = path.getFileName().toString();
        if (Files.isDirectory(path)) {
            if (!Files.isDirectory(path.resolve("shaders"))) {
                throw new IOException(name + " has no shaders folder");
            }
            return new ShaderFiles(name, path, null, "");
        }
        ZipFile zip = new ZipFile(path.toFile());
        String base = base(zip);
        if (base == null) {
            zip.close();
            throw new IOException(name + " has no shaders folder");
        }
        return new ShaderFiles(name, null, zip, base);
    }

    /** The packs in a directory, by name: folders and zips that have a {@code shaders} folder. */
    public static List<String> list(Path directory) {
        List<String> names = new ArrayList<>();
        if (!Files.isDirectory(directory)) {
            return names;
        }
        try (Stream<Path> paths = Files.list(directory)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                if (!Files.isDirectory(path) && !path.toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    continue;
                }
                try (ShaderFiles files = open(path)) {
                    names.add(files.name);
                } catch (IOException | RuntimeException e) {
                    // Not a shader pack.
                }
            }
        } catch (IOException e) {
            return names;
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    private static String base(ZipFile zip) {
        String found = null;
        for (ZipEntry entry : Collections.list(zip.entries())) {
            // Not every zip has entries for its folders, so any file's path will do.
            String path = entry.getName();
            if (path.startsWith("shaders/")) {
                return "";
            }
            int slash = path.indexOf('/');
            if (found == null && slash > 0 && path.startsWith("shaders/", slash + 1)) {
                found = path.substring(0, slash + 1);
            }
        }
        return found;
    }

    /** A path with its {@code .} and {@code ..} resolved and no leading '/', or null if it leaves the pack. */
    static String normalize(String path) {
        Deque<String> parts = new ArrayDeque<>();
        for (String part : path.replace('\\', '/').split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    return null;
                }
                parts.removeLast();
            } else {
                parts.add(part);
            }
        }
        return String.join("/", parts);
    }

    /** A file's bytes, or null if the pack doesn't have it. */
    public byte[] read(String path) throws IOException {
        String normal = normalize(path);
        if (normal == null) {
            return null;
        }
        if (zip != null) {
            ZipEntry entry = zip.getEntry(base + normal);
            return entry == null || entry.isDirectory() ? null : zip.getInputStream(entry).readAllBytes();
        }
        Path file = folder.resolve(normal);
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    }

    /** A text file (UTF-8, as the language files are; GLSL is ASCII outside comments), or null. */
    public String text(String path) throws IOException {
        byte[] bytes = read(path);
        if (bytes == null) {
            return null;
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        // A byte order mark isn't text.
        return !text.isEmpty() && text.charAt(0) == 0xFEFF ? text.substring(1) : text;
    }

    /** Whether the pack has a folder (with something in it, in a zip). */
    public boolean hasFolder(String path) {
        if (zip == null) {
            return Files.isDirectory(folder.resolve(path));
        }
        String prefix = base + path + "/";
        for (ZipEntry entry : Collections.list(zip.entries())) {
            if (entry.getName().startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void close() throws IOException {
        if (zip != null) {
            zip.close();
        }
    }
}
