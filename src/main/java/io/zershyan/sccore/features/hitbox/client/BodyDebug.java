package io.zershyan.sccore.features.hitbox.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public final class BodyDebug {
    public static void draw(Player player, PoseStack stack, VertexConsumer out) {
        var body = PlayerBody.shape(player);
        var corners = new Vec3[8];
        for (var box : body.boxes()) {
            for (int i = 0; i < 8; i++) corners[i] = box.corner(i).add(body.offset());
            for (int axis = 0; axis < 3; axis++) {
                int mask = 1 << axis;
                var normal = box.edge(axis).normalize();
                for (int i = 0; i < 8; i++) {
                    if ((i & mask) != 0) continue;
                    vertex(stack.last(), out, corners[i], normal);
                    vertex(stack.last(), out, corners[i | mask], normal);
                }
            }
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, Vec3 point, Vec3 normal) {
        out.addVertex(pose, (float) point.x, (float) point.y, (float) point.z).setColor(60, 240, 215, 255)
                .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
    }
}
