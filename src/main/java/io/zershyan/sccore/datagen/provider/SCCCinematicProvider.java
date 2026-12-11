package io.zershyan.sccore.datagen.provider;

import com.google.common.hash.Hashing;
import com.mojang.serialization.JsonOps;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.cinematics.CinematicCodecs;
import io.zershyan.sccore.cinematics.CinematicSample;
import net.minecraft.SharedConstants;
import net.minecraft.data.CachedOutput;
import net.minecraft.data.DataProvider;
import net.minecraft.data.PackOutput;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

public final class SCCCinematicProvider implements DataProvider {
    private final PackOutput.PathProvider files;
    private final PackOutput.PathProvider structures;

    public SCCCinematicProvider(PackOutput output) {
        files = output.createPathProvider(PackOutput.Target.DATA_PACK, "cinematics");
        structures = output.createPathProvider(PackOutput.Target.DATA_PACK, "structure");
    }

    @Override
    public CompletableFuture<?> run(CachedOutput output) {
        var hall = DataProvider.saveStable(output, CinematicCodecs.SCENE.encodeStart(JsonOps.INSTANCE, CinematicSample.hall()).getOrThrow(),
                files.json(SCCore.id(CinematicSample.ID)));
        var stage = DataProvider.saveStable(output, CinematicCodecs.SCENE.encodeStart(JsonOps.INSTANCE, CinematicSample.stage()).getOrThrow(),
                files.json(SCCore.id(CinematicSample.P1_ID)));
        return CompletableFuture.allOf(hall, stage, testStructure(output));
    }

    private CompletableFuture<Void> testStructure(CachedOutput output) {
        var structure = new CompoundTag();
        structure.putInt("DataVersion", SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        var size = new ListTag();
        for (int i = 0; i < 3; i++) size.add(IntTag.valueOf(1));
        structure.put("size", size);
        structure.put("blocks", new ListTag());
        structure.put("entities", new ListTag());
        structure.put("palette", new ListTag());
        try (var bytes = new ByteArrayOutputStream()) {
            NbtIo.writeCompressed(structure, bytes);
            byte[] data = bytes.toByteArray();
            output.writeIfNeeded(structures.file(SCCore.id("cinematics_test"), "nbt"), data, Hashing.sha256().hashBytes(data));
            return CompletableFuture.completedFuture(null);
        } catch (IOException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    @Override
    public String getName() {
        return "SCCore Cinematics";
    }
}
