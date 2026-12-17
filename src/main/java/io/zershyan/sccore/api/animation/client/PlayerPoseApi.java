package io.zershyan.sccore.api.animation.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.features.animation.client.AnimationClient;
import io.zershyan.sccore.features.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.pose.JointPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;

import java.util.Optional;
import java.util.function.Consumer;

/** 客户端模型适配接口；只在渲染线程使用。 */
@OnlyIn(Dist.CLIENT)
public final class PlayerPoseApi {
    /** 采样玩家当前的动画叠层；没有动画覆盖时返回空。 */
    public static Optional<JointPose> sample(AbstractClientPlayer player, float partialTick) {
        return Optional.ofNullable(AnimationClient.sample(player, partialTick));
    }

    /** 仅在指定玩家的当前世界绘制范围内采集骨骼；不匹配时不会执行 read。 */
    public static void capture(AbstractClientPlayer player, PoseStack stack, int light,
                               PlayerPose.Backend backend, Consumer<BoneSink> read) {
        PlayerPoseFrames.capture(player, stack, light, backend, read);
    }

    @FunctionalInterface
    public interface BoneSink {
        /** 接收当前骨骼矩阵的快照；名称和标准关节至少提供一个。 */
        void add(@Nullable String name, @Nullable Joint joint, Matrix4fc matrix);
    }
}
