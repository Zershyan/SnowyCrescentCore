package io.zershyan.sccore.features.cinematics.client;

import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack.EnvironmentKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public final class CinematicWorldRender {
    private static @Nullable Scope current;

    public static void render(float partial, Runnable original) {
        ClientLevel level = Minecraft.getInstance().level;
        var controller = CinematicController.INSTANCE;
        EnvironmentKey key = level == null ? null : controller.environment(level, partial);
        Scope previous = current;
        current = level == null || key == null ? null : new Scope(level, key);
        try {
            original.run();
        } finally {
            current = previous;
        }
    }

    @Nullable public static Integer dayTime(Object data) {
        Scope scope = current;
        if (scope == null || scope.level.getLevelData() != data || scope.level.dimensionType().hasFixedTime()
                || scope.level.effects().skyType() != DimensionSpecialEffects.SkyType.NORMAL) return null;
        Integer time = scope.key.dayTime();
        if (time != null) CinematicController.INSTANCE.noteVisual("天色");
        return time;
    }

    @Nullable public static Float precipitation(Level level, boolean thunder) {
        Scope scope = current;
        if (scope == null || scope.level != level || !level.dimensionType().hasSkyLight() || level.dimensionType().hasCeiling()) return null;
        Float value = thunder ? scope.key.thunder() : scope.key.rain();
        if (value != null) CinematicController.INSTANCE.noteVisual(thunder ? "雷雨" : "降水");
        return value;
    }

    private record Scope(ClientLevel level, EnvironmentKey key) {
    }
}
