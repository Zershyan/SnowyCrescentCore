package io.zershyan.sccore.registry.packet.cinematics;

import io.zershyan.sccore.features.cinematics.CinematicCodecs;

import java.util.Arrays;
import java.util.function.BiConsumer;

public final class CinematicEditorTransfer {
    public static final int PART_BYTES = 24 * 1024;
    public static final int MAX_PARTS = (CinematicCodecs.MAX_JSON_BYTES + PART_BYTES - 1) / PART_BYTES;
    private final byte[] document;
    private int received;

    public CinematicEditorTransfer(int length) {
        if (!validLength(length)) throw new IllegalArgumentException("无效的场景文档长度");
        document = new byte[length];
    }

    public static boolean validLength(int length) {
        return length > 0 && length <= CinematicCodecs.MAX_JSON_BYTES;
    }

    public boolean append(int index, byte[] bytes) {
        if (complete() || index != received / PART_BYTES || bytes.length != Math.min(PART_BYTES, document.length - received)) return false;
        System.arraycopy(bytes, 0, document, received, bytes.length);
        received += bytes.length;
        return true;
    }

    public boolean complete() {
        return received == document.length;
    }

    public byte[] contents() {
        if (!complete()) throw new IllegalStateException("场景文档尚未收齐");
        return document.clone();
    }

    public static void split(byte[] bytes, BiConsumer<Integer, byte[]> into) {
        if (!validLength(bytes.length)) throw new IllegalArgumentException("无效的场景文档长度");
        for (int offset = 0, index = 0; offset < bytes.length; offset += PART_BYTES, index++) {
            into.accept(index, Arrays.copyOfRange(bytes, offset, Math.min(bytes.length, offset + PART_BYTES)));
        }
    }
}
