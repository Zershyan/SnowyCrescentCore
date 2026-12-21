package io.zershyan.sccore.features.animation.client;

import io.zershyan.sccore.features.hitbox.InteractionRay;
import io.zershyan.sccore.handler.client.CinematicClientHandler;
import io.zershyan.sccore.registry.config.ClientConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

import java.util.function.Supplier;

/** 眼位属于角色，屏幕中心射线还包含走路、受击及投影变换。 */
public final class FirstPersonAim {
    private record Frame(LocalPlayer player, Vec3 offset, InteractionRay ray) {}
    private static @Nullable Frame displayed;
    private static @Nullable InteractionRay picking;
    private static boolean vanillaEyes;

    static boolean localView(LocalPlayer player) {
        var mc = Minecraft.getInstance();
        return mc.player == player && mc.getCameraEntity() == player && mc.level == player.level()
                && player.isAlive() && !player.isRemoved() && !player.isSleeping() && !player.isSpectator()
                && !CinematicClientHandler.controlsCamera();
    }

    public static boolean enabled(LocalPlayer player) {
        return localView(player) && ClientConfig.SPEC.isLoaded() && ClientConfig.realFirstPerson.get() && !AnimationCamera.active();
    }

    public static boolean deferPick() {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null) return false;
        if (CameraTransition.needsPick(player)) return localView(player);
        return mc.options.getCameraType().isFirstPerson() && enabled(player);
    }

    public static void clear() { displayed = null; }

    public static void capture(Camera camera, Matrix4fc projection, Matrix4fc view) {
        if (!(camera.getEntity() instanceof LocalPlayer player) || camera.isDetached()) return;
        var position = camera.getPosition();
        var ray = unproject(position, projection, view);
        if (ray == null) ray = new InteractionRay(position, new Vec3(camera.getLookVector()).normalize());
        displayed = new Frame(player, position.subtract(player.getPosition(camera.getPartialTickTime())), ray);
    }

    static @Nullable InteractionRay unproject(Vec3 camera, Matrix4fc projection, Matrix4fc view) {
        // 逆投影的第三列是透视中心的齐次坐标，不能把近裁面当作射程起点。
        var inverse = projection.mul(view, new Matrix4f()).invert();
        if (!inverse.isFinite() || Math.abs(inverse.m23()) < 1e-7f) return null;
        var eye = new Vector3f(inverse.m20(), inverse.m21(), inverse.m22()).div(inverse.m23());
        var forward = inverse.transformProject(0, 0, -1, new Vector3f()).sub(eye).normalize();
        if (!eye.isFinite() || !forward.isFinite()) return null;
        return new InteractionRay(camera.add(eye.x, eye.y, eye.z), new Vec3(forward));
    }

    private static @Nullable Frame frame(Entity entity) {
        var frame = displayed;
        if (frame == null || frame.player != entity || vanillaEyes) return null;
        var mc = Minecraft.getInstance();
        return mc.isSameThread() && !mc.gameRenderer.getMainCamera().isDetached() && deferPick() ? frame : null;
    }

    public static @Nullable Vec3 offset(Entity entity) {
        var frame = frame(entity);
        return frame == null ? null : frame.offset;
    }

    public static @Nullable InteractionRay current(Entity entity) {
        var frame = frame(entity);
        return frame == null ? null : frame.ray;
    }

    public static @Nullable InteractionRay picking(Entity entity) {
        return picking != null && frame(entity) != null ? picking : null;
    }

    public static <T> T withVanillaEyes(Supplier<T> action) {
        boolean previous = vanillaEyes;
        vanillaEyes = true;
        try {
            return action.get();
        } finally {
            vanillaEyes = previous;
        }
    }

    public static HitResult pick(Entity entity, Supplier<HitResult> action) {
        if (picking != null) return action.get();
        var ray = current(entity);
        if (ray == null) return action.get();
        picking = ray;
        try {
            return action.get();
        } finally {
            picking = null;
        }
    }
}
