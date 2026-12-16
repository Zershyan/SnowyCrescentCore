package io.zershyan.sccore.datagen.lang;

import io.zershyan.sccore.SCCore;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

public class SCCKeyLang extends SCCLang {
    private static final String RESOURCE_KEY = SCCore.MODID + ".resources";
    public static final MutableComponent Resource = Component.translatable(RESOURCE_KEY);

    @Override
    protected void init() {
        addFinalEntry("key.sccore.toggle_first_person", "Toggle True First Person", "切换真实第一人称");
        String name = SCCore.class.getSimpleName();
        addFinalEntry(RESOURCE_KEY, name + "资源", "Resources for " + name);
    }
}
