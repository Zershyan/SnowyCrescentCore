package io.zershyan.sccore.compat.yes_steve_model;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.compat.ICompatUtils;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmFirstPerson;
import io.zershyan.sccore.compat.yes_steve_model.event.YsmClientHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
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
    public void addClientListener(IEventBus gameBus, IEventBus modBus) {
        YsmClientHandler.doRegister(gameBus);
    }

    /** 无可用 YSM 模型时返回 null 以使用原版渲染，否则返回是否已绘制第一人称双臂。 */
    @OnlyIn(Dist.CLIENT)
    public @Nullable Boolean drawFirstPerson(LocalPlayer player, boolean drawHands, float partial,
                                             PoseStack stack, MultiBufferSource buffers, int light) {
        return testLoadedAndCall(() -> YsmFirstPerson.drawIfPresent(player, drawHands, partial, stack, buffers, light), null);
    }
}
