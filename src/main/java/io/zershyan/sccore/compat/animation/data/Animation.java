package io.zershyan.sccore.compat.animation.data;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * 动画数据的抽象基类，定义两端共有的属性。
 *
 * <p>服务端动画（{@link ServerAnimation}）在此基础上增加 AABB 移动与跳跃修正；
 * 客户端动画（{@link ClientAnimation}）是它的子集，只提供表现数据而没有 AABB，
 * 因此客户端注册动画不会间接定义碰撞箱。</p>
 *
 * @see ClientAnimation
 * @see ServerAnimation
 */
public abstract class Animation {
    protected final ResourceLocation animationLocation;
    protected final Optional<String> name;
    protected final int priority;
    protected final Optional<RideData> rideData;
    protected final boolean defaultThirdPerson;

    protected Animation(
            ResourceLocation animationLocation,
            Optional<String> name,
            int priority,
            Optional<RideData> rideData,
            boolean defaultThirdPerson
    ) {
        this.animationLocation = animationLocation;
        this.name = name;
        this.priority = priority;
        this.rideData = rideData;
        this.defaultThirdPerson = defaultThirdPerson;
    }

    public int priority() {
        return priority;
    }

    public ResourceLocation animationLocation() {
        return animationLocation;
    }

    public Optional<String> name() {
        return name;
    }

    public Optional<RideData> rideData() {
        return rideData;
    }

    public boolean defaultThirdPerson() {
        return defaultThirdPerson;
    }

    public Component getDescription() {
        if(getDescriptionId() == null) return Component.literal(name().orElse("undefined"));
        return Component.translatable(getDescriptionId());
    }

    public @Nullable String getDescriptionId() {
        return animationLocation.toLanguageKey("animation", "name").replace("/", ".");
    }
}
