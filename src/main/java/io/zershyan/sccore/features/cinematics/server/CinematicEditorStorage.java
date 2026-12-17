package io.zershyan.sccore.features.cinematics.server;

import com.google.common.hash.Hashing;
import io.zershyan.sccore.features.cinematics.CinematicCodecs;
import io.zershyan.sccore.features.cinematics.CinematicEditorIds;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;

final class CinematicEditorStorage {
    static final String PACK_DIRECTORY = "sccore-cinematics-editor";
    static final String PACK_ID = "file/" + PACK_DIRECTORY;
    private static final LinkOption NO_LINK = LinkOption.NOFOLLOW_LINKS;

    private final Path datapacks;
    private final int packVersion;

    CinematicEditorStorage(Path datapacks, int packVersion) {
        this.datapacks = datapacks.toAbsolutePath().normalize();
        this.packVersion = packVersion;
    }

    static String digest(byte[] bytes) {
        return Hashing.sha256().hashBytes(bytes).toString();
    }

    Prepared prepare(ResourceLocation id, String expected, byte[] canonical) throws IOException {
        if (!CinematicEditorIds.writable(id)) throw new IOException("无效的托管场景 ID");
        Path root = directory(datapacks, false);
        Path pack = childDirectory(root, PACK_DIRECTORY);
        Path metadata = pack.resolve("pack.mcmeta");
        if (!Files.exists(metadata, NO_LINK)) {
            var bytes = ("{\"pack\":{\"pack_format\":" + packVersion + ",\"description\":\"SCCore Cinematic Editor\"}}\n").getBytes(StandardCharsets.UTF_8);
            replace(metadata, bytes, false);
        } else regularFile(metadata);
        Path folder = childDirectory(childDirectory(childDirectory(pack, "data"), id.getNamespace()), "cinematics");
        List<String> parts = List.of(id.getPath().split("/"));
        for (String part : parts.subList(0, parts.size() - 1)) folder = childDirectory(folder, part);
        Path target = folder.resolve(parts.getLast() + ".json");
        byte[] previous = readExisting(target);
        if (previous == null ? !expected.isEmpty() : !expected.equals(digest(previous))) throw new Conflict();
        Path staged = Files.createTempFile(folder, ".sccore-cg-", ".tmp");
        try {
            Files.write(staged, canonical, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, NO_LINK);
            return new Prepared(target, staged, previous, digest(canonical));
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(staged);
            throw exception;
        }
    }

    static void commit(Prepared prepared) throws IOException {
        byte[] current = readExisting(prepared.target);
        if (!java.util.Arrays.equals(current, prepared.previous)) throw new Conflict();
        verifyAncestors(prepared.staged.getParent());
        regularFile(prepared.staged);
        Files.move(prepared.staged, prepared.target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static void rollback(Prepared prepared) throws IOException {
        byte[] current = readExisting(prepared.target);
        if (current == null || !digest(current).equals(prepared.digest)) throw new Conflict();
        if (prepared.previous == null) Files.delete(prepared.target);
        else replace(prepared.target, prepared.previous, true);
    }

    static void discard(Prepared prepared) throws IOException {
        verifyAncestors(prepared.staged.getParent());
        Files.deleteIfExists(prepared.staged);
    }

    private static Path childDirectory(Path parent, String child) throws IOException {
        return directory(parent.resolve(child), true);
    }

    private static Path directory(Path path, boolean create) throws IOException {
        verifyAncestors(path.getParent());
        if (create && !Files.exists(path, NO_LINK)) Files.createDirectory(path);
        if (!Files.readAttributes(path, BasicFileAttributes.class, NO_LINK).isDirectory()) throw new IOException("无效的托管目录");
        if (!path.toRealPath().equals(path)) throw new IOException("托管目录不能使用链接或重解析点");
        return path;
    }

    private static void verifyAncestors(Path path) throws IOException {
        if (!path.toRealPath().equals(path) || !path.toRealPath(NO_LINK).equals(path)) throw new IOException("托管路径不在规范目录内");
    }

    private static void regularFile(Path path) throws IOException {
        if (!Files.readAttributes(path, BasicFileAttributes.class, NO_LINK).isRegularFile() || !path.toRealPath().equals(path)) {
            throw new IOException("托管文件不能是链接或其他文件类型");
        }
    }

    private static byte @Nullable [] readExisting(Path file) throws IOException {
        verifyAncestors(file.getParent());
        if (Files.notExists(file, NO_LINK)) return null;
        regularFile(file);
        try (var input = Files.newInputStream(file, StandardOpenOption.READ, NO_LINK)) {
            byte[] contents = input.readNBytes(CinematicCodecs.MAX_JSON_BYTES + 1);
            if (contents.length > CinematicCodecs.MAX_JSON_BYTES) throw new IOException("托管场景超过大小限制");
            return contents;
        }
    }

    private static void replace(Path file, byte[] bytes, boolean replace) throws IOException {
        verifyAncestors(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), ".sccore-cg-", ".tmp");
        try {
            Files.write(temporary, bytes, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, NO_LINK);
            if (replace) Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    record Prepared(Path target, Path staged, byte @Nullable [] previous, String digest) {}

    static final class Conflict extends IOException {
    }
}
