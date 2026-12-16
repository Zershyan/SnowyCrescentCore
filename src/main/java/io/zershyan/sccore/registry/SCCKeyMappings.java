package io.zershyan.sccore.registry;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

public final class SCCKeyMappings {
    public static final KeyMapping FIRST_PERSON = key("toggle_first_person", InputConstants.UNKNOWN.getValue());
    public static final KeyMapping CINEMATIC_SKIP = key("cg.skip", GLFW.GLFW_KEY_K);
    public static final KeyMapping CINEMATIC_EDITOR_RETURN = key("cg.editor_return", GLFW.GLFW_KEY_F8);

    public static void doRegister(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent event) -> {
            event.register(FIRST_PERSON);
            event.register(CINEMATIC_SKIP);
            event.register(CINEMATIC_EDITOR_RETURN);
        });
    }

    private static KeyMapping key(String path, int code) {
        return new KeyMapping("key.sccore." + path, InputConstants.Type.KEYSYM, code, "key.categories.misc");
    }
}
