package io.zershyan.sccore.util.mixin.sccore.common;

import net.minecraft.network.syncher.SynchedEntityData;

public interface IMixinLivingEntity {
    SynchedEntityData.DataValue<Byte> sccore$useFlags();
}
