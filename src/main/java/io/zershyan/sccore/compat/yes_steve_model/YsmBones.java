package io.zershyan.sccore.compat.yes_steve_model;

import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

public final class YsmBones {
    public static String normalized(String name) {
        return name.toLowerCase(Locale.ROOT).replace("_", "");
    }

    public static @Nullable Joint joint(String name) {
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

    static @Nullable Joint bodyJoint(String name) {
        return switch (name) {
            case "body", "torso", "chest" -> CHEST;
            case "waist", "hips" -> WAIST;
            case "leftthigh" -> LEFT_LEG;
            case "rightthigh" -> RIGHT_LEG;
            case "leftupperarm" -> LEFT_ARM;
            case "rightupperarm" -> RIGHT_ARM;
            case "leftlowerarm" -> LEFT_FOREARM;
            case "rightlowerarm" -> RIGHT_FOREARM;
            case "allbody" -> null;
            default -> joint(name);
        };
    }
}
