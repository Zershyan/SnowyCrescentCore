package io.zershyan.sccore.compat.yes_steve_model.client;

import com.elfmcys.ysm.YesSteveModel;
import com.elfmcys.ysm.capability.PlayerAnimatableCapability;
import com.elfmcys.ysm.capability.YsmClientAttachments;
import com.elfmcys.ysm.config.ClientConfig;
import com.elfmcys.ysm.geckolib3.model.AnimatedGeoBone;
import com.elfmcys.ysm.geckolib3.model.AnimatedGeoModel;
import com.mojang.blaze3d.systems.RenderSystem;
import io.zershyan.sccore.animation.client.AnimationClient;
import io.zershyan.sccore.api.animation.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.JointPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

import static io.zershyan.sccore.api.animation.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.AnimationClip.Joint.*;

public final class YsmRig {
    private record Frame(YsmRig rig, JointPose pose) {}

    private static final Map<AnimatedGeoModel, Frame> MODELS = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Joint, AnimatedGeoBone> bones = new EnumMap<>(Joint.class);

    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> MODELS.clear());
    }

    public static boolean replacesLocalPlayer(AbstractClientPlayer player) {
        return YesSteveModel.isAvailable() && !ClientConfig.DISABLE_SELF_MODEL.get()
                && YsmClientAttachments.playerAnimatable(player)
                .filter(owner -> owner.isPresentationAllowed() && owner.getLoadedGeoModel() != null).isPresent();
    }

    YsmRig(Iterable<AnimatedGeoBone> modelBones) {
        AnimatedGeoBone root = null;
        for (var bone : modelBones) {
            String name = normalized(bone.getName());
            if (name.equals("root")) root = bone;
            Joint joint = joint(name);
            if (joint != null) bones.putIfAbsent(joint, bone);
        }
        if (root != null) bones.putIfAbsent(ROOT, root);
    }

    static String normalized(String name) {
        return name.toLowerCase(Locale.ROOT).replace("_", "");
    }

    static @Nullable Joint joint(String name) {
        return switch (name) {
            case "allbody" -> ROOT;
            case "upbody" -> WAIST;
            case "upperbody" -> CHEST;
            case "head" -> HEAD;
            case "leftarm" -> LEFT_ARM;
            case "rightarm" -> RIGHT_ARM;
            case "leftforearm" -> LEFT_FOREARM;
            case "rightforearm" -> RIGHT_FOREARM;
            case "lefthand" -> LEFT_HAND;
            case "righthand" -> RIGHT_HAND;
            case "leftleg" -> LEFT_LEG;
            case "rightleg" -> RIGHT_LEG;
            case "leftlowerleg", "leftshin" -> LEFT_SHIN;
            case "rightlowerleg", "rightshin" -> RIGHT_SHIN;
            case "leftfoot" -> LEFT_FOOT;
            case "rightfoot" -> RIGHT_FOOT;
            default -> null;
        };
    }

    // 世界绘制会复用并行预取的姿态。在提交前采样，工作线程只读取该模型的快照。
    public static void prepare(PlayerAnimatableCapability owner) {
        var model = owner.getLoadedGeoModel();
        if (model == null) return;
        var pose = RenderSystem.isOnRenderThread() && owner.getEntity() instanceof AbstractClientPlayer player
                ? AnimationClient.sample(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true)) : null;
        if (pose == null) {
            MODELS.remove(model);
            return;
        }
        var previous = MODELS.get(model);
        var rig = previous == null ? new YsmRig(model.getSortedBones()) : previous.rig;
        MODELS.put(model, new Frame(rig, pose));
    }

    public static boolean extract(AnimatedGeoModel model, BooleanSupplier extract) {
        var frame = MODELS.get(model);
        return frame == null ? extract.getAsBoolean() : frame.rig.extract(frame.pose, extract);
    }

    boolean extract(JointPose pose, BooleanSupplier extract) {
        var saved = new float[bones.size() * 6];
        int index = 0;
        try {
            for (var entry : bones.entrySet()) {
                var joint = entry.getKey();
                if (!pose.has(joint)) continue;
                var bone = entry.getValue();
                saved[index++] = bone.getPositionX();
                saved[index++] = bone.getPositionY();
                saved[index++] = bone.getPositionZ();
                saved[index++] = bone.getRotationX();
                saved[index++] = bone.getRotationY();
                saved[index++] = bone.getRotationZ();
                apply(joint, bone, pose);
            }
            return extract.getAsBoolean();
        } finally {
            int offset = 0;
            for (var entry : bones.entrySet()) {
                if (offset == index) break;
                if (!pose.has(entry.getKey())) continue;
                var bone = entry.getValue();
                bone.setPosition(saved[offset], saved[offset + 1], saved[offset + 2]);
                bone.setRotation(saved[offset + 3], saved[offset + 4], saved[offset + 5]);
                offset += 6;
            }
        }
    }

    private static void apply(Joint joint, AnimatedGeoBone bone, JointPose pose) {
        // 两端相差绕 Z 半圈；YSM 的提取器还会单独反转位置 X，静态初姿不参与混合。
        bone.setPosition(pose.resolve(joint, X, bone.getPositionX()), -pose.resolve(joint, Y, -bone.getPositionY()),
                pose.resolve(joint, Z, bone.getPositionZ()));
        float rx = bone.getInitialRotationX(), ry = bone.getInitialRotationY(), rz = bone.getInitialRotationZ();
        bone.setRotation(rx - pose.resolve(joint, PITCH, rx - bone.getRotationX()),
                ry - pose.resolve(joint, YAW, ry - bone.getRotationY()), rz + pose.resolve(joint, ROLL, bone.getRotationZ() - rz));
    }
}
