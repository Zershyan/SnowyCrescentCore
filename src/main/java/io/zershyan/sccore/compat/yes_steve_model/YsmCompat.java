package io.zershyan.sccore.compat.yes_steve_model;

import io.zershyan.sccore.api.animation.pose.JointPose;
import io.zershyan.sccore.compat.ICompatUtils;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmBody;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmFirstPerson;
import io.zershyan.sccore.compat.yes_steve_model.event.YsmClientHandler;
import io.zershyan.sccore.features.animation.client.vanilla.FirstPersonRenderer;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

public final class YsmCompat implements ICompatUtils {
    public static final String MOD_ID = "yes_steve_model";
    public static final String VERSION = "3.0-dev-neoforge+mc1.21.1";

    @Override
    public boolean isModLoaded() {
        return ModList.get().getModContainerById(MOD_ID)
                .filter(mod -> VERSION.equals(mod.getModInfo().getVersion().toString())).isPresent();
    }

    @Override
    public void addCommonListener(IEventBus gameBus, IEventBus modBus) {
        YsmServer.doRegister(gameBus);
    }

    @Override
    public void registerNetwork(PayloadRegistrar registrar) {
        YsmFrame.doRegister(registrar);
    }

    public void registerTests(RegisterGameTestsEvent event) {
        testLoadedAndRun(() -> event.register(YsmHitboxGameTests.class));
    }

    public @Nullable PlayerBody.Sample body(ServerPlayer player, JointPose pose) {
        return testLoadedAndCall(() -> YsmServer.sample(player, pose), null);
    }

    @OnlyIn(Dist.CLIENT)
    public @Nullable PlayerBody.Sample clientBody(AbstractClientPlayer player, JointPose pose) {
        return testLoadedAndCall(() -> YsmBody.sample(player, pose), null);
    }

    @Override
    public void addClientListener(IEventBus gameBus, IEventBus modBus) {
        YsmClientHandler.doRegister(gameBus);
    }

    @OnlyIn(Dist.CLIENT)
    public @Nullable FirstPersonRenderer.ModelFrame firstPerson(LocalPlayer player, float partial, boolean drawHands, JointPose pose, boolean sourcePass) {
        return testLoadedAndCall(() -> YsmFirstPerson.prepare(player, partial, drawHands, pose, sourcePass), null);
    }
}
