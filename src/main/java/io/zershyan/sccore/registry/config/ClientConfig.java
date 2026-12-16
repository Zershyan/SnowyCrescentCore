package io.zershyan.sccore.registry.config;

import io.zershyan.sccore.datagen.lang.SCCConfigLang;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class ClientConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue realFirstPerson;

    static {
        var builder = new ModConfigSpec.Builder();
        realFirstPerson = builder.comment("第一人称跟随头部动画，低头可见实时动作中的身体、双手和持物。")
                .translation(SCCConfigLang.RealFirstPerson.key()).define(SCCConfigLang.RealFirstPerson.name(), true);
        SPEC = builder.build();
    }
}
