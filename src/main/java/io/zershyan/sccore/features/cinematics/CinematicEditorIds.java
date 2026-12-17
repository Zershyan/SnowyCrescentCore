package io.zershyan.sccore.features.cinematics;

import io.zershyan.sccore.registry.packet.cinematics.CinematicEditorPackets;
import net.minecraft.resources.ResourceLocation;

import java.util.regex.Pattern;

public final class CinematicEditorIds {
    private static final Pattern PART = Pattern.compile("[a-z0-9_-]{1,64}");
    private static final Pattern RESERVED = Pattern.compile("(?:con|prn|aux|nul|com[0-9]|lpt[0-9])");

    private CinematicEditorIds() {
    }

    public static boolean writable(ResourceLocation id) {
        if (id.toString().length() > CinematicEditorPackets.MAX_ID || !safe(id.getNamespace())) return false;
        String[] parts = id.getPath().split("/", -1);
        if (parts.length > 8) return false;
        for (String part : parts) if (!safe(part)) return false;
        return true;
    }

    private static boolean safe(String part) {
        return PART.matcher(part).matches() && !RESERVED.matcher(part).matches();
    }
}
