package io.zershyan.sccore.datagen.provider;

import com.google.common.hash.Hashing;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.animation.clip.AnimationJson;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.features.cinematics.CinematicCodecs;
import io.zershyan.sccore.features.cinematics.CinematicVisuals;
import io.zershyan.sccore.example.cinematics.ExampleCinematics;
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
    private final PackOutput.PathProvider animations;
    private final PackOutput.PathProvider shaders;
    private final PackOutput.PathProvider structures;

    public SCCCinematicProvider(PackOutput output) {
        files = output.createPathProvider(PackOutput.Target.DATA_PACK, "cinematics");
        animations = output.createPathProvider(PackOutput.Target.RESOURCE_PACK, "sccore/animations");
        shaders = output.createPathProvider(PackOutput.Target.RESOURCE_PACK, "shaders/core");
        structures = output.createPathProvider(PackOutput.Target.DATA_PACK, "structure");
    }

    @Override
    public CompletableFuture<?> run(CachedOutput output) {
        var squat = JsonParser.parseString(AnimationJson.write(ExampleCinematics.partnerSquat()));
        var fxaa = JsonParser.parseString("""
                {
                  "vertex": "blit_screen",
                  "fragment": "%s",
                  "samplers": [{"name": "DiffuseSampler"}],
                  "uniforms": []
                }
                """.formatted(CinematicVisuals.FXAA));
        return CompletableFuture.allOf(
                scene(output, ExampleCinematics.ID, ExampleCinematics.hall()),
                scene(output, ExampleCinematics.P1_ID, ExampleCinematics.stage()),
                scene(output, ExampleCinematics.PARTNER_SQUATS_ID, ExampleCinematics.partnerSquats()),
                scene(output, ExampleCinematics.REVEAL_ID, ExampleCinematics.reveal()),
                scene(output, ExampleCinematics.TRANSITIONS_ID, ExampleCinematics.transitions()),
                DataProvider.saveStable(output, fxaa, shaders.json(CinematicVisuals.FXAA)),
                DataProvider.saveStable(output, squat, animations.json(ExampleCinematics.PARTNER_SQUAT)),
                testStructure(output));
    }

    private CompletableFuture<?> scene(CachedOutput output, String id, CinematicScene scene) {
        var json = CinematicCodecs.SCENE.encodeStart(JsonOps.INSTANCE, scene).getOrThrow();
        return DataProvider.saveStable(output, json, files.json(SCCore.id(id)));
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
