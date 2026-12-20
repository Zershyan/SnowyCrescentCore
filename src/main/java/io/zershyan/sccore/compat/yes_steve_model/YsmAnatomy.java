package io.zershyan.sccore.compat.yes_steve_model;

import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.features.hitbox.OrientedBox;
import net.minecraft.world.phys.Vec3;

import java.util.EnumMap;
import java.util.Map;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

/** 服装可以和身体共用骨骼，甚至完全替代躯干网格。用绑定姿态的关节间距定形。 */
final class YsmAnatomy {
    private final Map<Joint, Vec3> pivots;
    private final Map<Joint, OrientedBox> boxes = new EnumMap<>(Joint.class);

    private YsmAnatomy(Map<Joint, Vec3> pivots) {
        this.pivots = pivots;
    }

    static Map<Joint, OrientedBox> fit(Map<Joint, Vec3> pivots) {
        var head = pivots.get(HEAD);
        var left = pivots.get(LEFT_ARM);
        var right = pivots.get(RIGHT_ARM);
        var hips = pivots.get(WAIST);
        if (pivots.containsKey(LEFT_LEG) && pivots.containsKey(RIGHT_LEG)) {
            hips = pivots.get(LEFT_LEG).lerp(pivots.get(RIGHT_LEG), 0.5);
        }
        if (head == null || hips == null) return Map.of();
        double height = head.y - hips.y;
        boolean shoulders = left != null && right != null;
        double radius = shoulders ? Math.min(Math.abs(right.x - left.x) / 2, height / 3) : height / 4;
        if (!(radius > 1e-4)) return Map.of();

        var body = new YsmAnatomy(pivots);
        var chest = pivots.getOrDefault(CHEST, head);
        double split = pivots.containsKey(WAIST) ? Math.clamp(chest.y, hips.y, head.y) : hips.y;
        var center = shoulders ? left.lerp(right, 0.5) : hips.lerp(head, 0.5);
        body.section(WAIST, center, hips.y, split, radius, radius * 0.55);
        body.section(CHEST, center, split, head.y, radius, radius * 0.55);
        body.section(HEAD, head, head.y, head.y + radius * 2, radius, radius);
        body.limb(LEFT_ARM, LEFT_FOREARM, LEFT_HAND, radius * 0.44, height);
        body.limb(RIGHT_ARM, RIGHT_FOREARM, RIGHT_HAND, radius * 0.44, height);
        body.limb(LEFT_LEG, LEFT_SHIN, LEFT_FOOT, radius * 0.5, height);
        body.limb(RIGHT_LEG, RIGHT_SHIN, RIGHT_FOOT, radius * 0.5, height);
        return body.boxes;
    }

    private void limb(Joint upper, Joint lower, Joint end, double radius, double height) {
        var start = pivots.get(upper);
        if (start == null) return;
        var hinge = pivots.get(lower);
        boolean leg = upper == LEFT_LEG || upper == RIGHT_LEG;
        double top = start.y + radius * 0.6;
        if (hinge == null || hinge.y >= start.y || start.y - hinge.y > height) {
            section(upper, start, leg ? 0 : start.y - height, top, radius, radius);
            return;
        }
        section(upper, start.lerp(hinge, 0.5), hinge.y, top, radius, radius);
        var tip = pivots.get(end);
        // 部分模型将手脚定位器放在模型原点或远离肢体的位置。
        if (tip == null || tip.y >= hinge.y || hinge.y - tip.y > height || leg && tip.y < 0) {
            section(lower, hinge, leg ? 0 : hinge.y - (start.y - hinge.y), hinge.y, radius, radius);
            return;
        }
        var axis = leg ? hinge : hinge.lerp(tip, 0.5);
        section(lower, axis, tip.y, hinge.y, radius, radius);
        section(end, leg ? hinge : tip, leg ? 0 : tip.y - radius, tip.y, radius, radius);
    }

    private void section(Joint joint, Vec3 center, double bottom, double top, double width, double depth) {
        if (top - bottom <= 1e-4 || !pivots.containsKey(joint)) return;
        boxes.put(joint, OrientedBox.cube(center.x, (bottom + top) / 2, center.z, width, (top - bottom) / 2, depth));
    }
}
