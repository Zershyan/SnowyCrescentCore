package io.zershyan.sccore.features.animation.client;

import io.zershyan.sccore.api.animation.Playback;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.features.animation.AnimationTimeline;
import io.zershyan.sccore.features.animation.client.CameraTransition.Frame;
import io.zershyan.sccore.features.animation.client.vanilla.HeadCameraTransform;
import io.zershyan.sccore.handler.client.FirstPersonHandler;
import net.minecraft.client.Camera;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.function.UnaryOperator;

import static io.zershyan.sccore.features.animation.AnimationChecks.check;
import static io.zershyan.sccore.features.animation.AnimationChecks.near;

final class CameraTransitionChecks {
    private static final UnaryOperator<Vec3> OPEN = UnaryOperator.identity();

    static void run() {
        for (boolean front : new boolean[]{false, true}) {
            release(front, 0.125f);
            release(front, 0.5f);
            release(front, 0.75f);
        }
        eyeHandoff();
        newObstacle();
        interrupt();
        orbit();
        cameraKeys();
        sleepHandoff();
        limitKeys();
    }

    private static void sleepHandoff() {
        var clip = AnimationClip.builder(20)
                .camera(AnimationClip.CameraChannel.X, 0, 2).camera(AnimationClip.CameraChannel.Y, 0, 2)
                .camera(AnimationClip.CameraChannel.YAW, 0, 60).camera(AnimationClip.CameraChannel.PITCH, 0, 0)
                .camera(AnimationClip.CameraChannel.FOV, 0, 45).build();
        var timeline = new AnimationTimeline(clip, new Playback(ResourceLocation.parse("test:sleep"), 0, 0, -1, 1, 1));
        var transition = new CameraTransition();
        transition.advance(new Frame(Vec3.ZERO, new HeadCameraTransform(0, 0, 0), 0, false), false, 0, OPEN);
        transition.fieldOfView(70);
        AnimationCamera previous = null;
        for (int i = 0; i <= 10; i++) {
            float height = i >= 2 && i < 9 ? 0.2f : 1.62f;
            var shot = AnimationCamera.at(timeline, i * 0.75, Vec3.ZERO, 0, height);
            var angles = new HeadCameraTransform(shot.yaw(), shot.pitch(), shot.roll());
            var target = new Frame(shot.position(10).subtract(0, height, 0), angles, 0, true);
            var frame = transition.advance(target, previous == null || shot.cutAfter(previous), 0.75f, OPEN);
            double amount = frame.offset().x / 2;
            if (i == 4) near((float) amount, 0.5);
            near(frame.angles().yaw() / 60, amount);
            near((float) transition.fieldOfView(shot.fieldOfView(70)), Mth.lerp(amount, 70, 45));
            if (i >= 8) check(frame == target, "入睡或起身不应中断同一动画镜头");
            previous = shot;
        }
    }

    private static void limitKeys() {
        var clip = AnimationClip.builder(40).loopFrom(0)
                .key(AnimationClip.Joint.HEAD, AnimationClip.Channel.PITCH, 0, 0)
                .key(AnimationClip.Joint.HEAD, AnimationClip.Channel.PITCH_MAX, 0, 80)
                .key(AnimationClip.Joint.HEAD, AnimationClip.Channel.PITCH_MAX, 12, 0, AnimationClip.Easing.STEP)
                .key(AnimationClip.Joint.RIGHT_ARM, AnimationClip.Channel.PITCH, 0, 0)
                .key(AnimationClip.Joint.RIGHT_ARM, AnimationClip.Channel.PITCH, 14, 90, AnimationClip.Easing.STEP).build();
        var timeline = new AnimationTimeline(clip, new Playback(ResourceLocation.parse("test:head"), 0, 0, -1, 1, 1));
        var before = new CameraTransition.HeadLayer(timeline, 11.9);
        var during = new CameraTransition.HeadLayer(timeline, 12);
        var after = new CameraTransition.HeadLayer(timeline, 15);
        check(during.cutAfter(before) && before.cutAfter(after), "头部限位突然收紧或循环时未衔接");
        check(!after.cutAfter(during) && !during.cutAfter(during), "手臂的变化不应影响镜头");
    }

    private static void cameraKeys() {
        var clip = AnimationClip.builder(20).loopFrom(0)
                .camera(AnimationClip.CameraChannel.FOV, 0, 70)
                .camera(AnimationClip.CameraChannel.FOV, 10, 45, AnimationClip.Easing.STEP)
                .camera(AnimationClip.CameraChannel.FOV, 15, 65).build();
        var playback = new Playback(ResourceLocation.parse("test:camera"), 0, 0, -1, 1, 1);
        var timeline = new AnimationTimeline(clip, playback);
        var before = AnimationCamera.at(timeline, 9.75, Vec3.ZERO, 0, 1.62f);
        var step = AnimationCamera.at(timeline, 10, Vec3.ZERO, 0, 1.62f);
        var after = AnimationCamera.at(timeline, 12, Vec3.ZERO, 0, 1.62f);
        check(step.cutAfter(before) && before.cutAfter(after), "跳变关键帧或循环边界没有触发衔接");
        check(!after.cutAfter(step) && !step.cutAfter(step), "连续关键帧或暂停时重复开始过渡");
        near((float) before.fieldOfView(90), 70);
        near((float) step.fieldOfView(90), 45);
        near((float) after.fieldOfView(90), 53);

        var loop = AnimationClip.builder(10).loopFrom(2)
                .camera(AnimationClip.CameraChannel.YAW, 2, 15)
                .camera(AnimationClip.CameraChannel.YAW, 5, 40)
                .camera(AnimationClip.CameraChannel.YAW, 10, 15).build();
        var continuous = new AnimationTimeline(loop, playback);
        check(!continuous.crossedCut(loop.camera().values(), 9.9, 2.1), "连续循环不应反复启动回镜");
        check(timeline.crossedCut(clip.camera().values(), 9, 13), "跨帧采样遗漏了阶跃关键帧");
    }

    private static Frame third(float yaw, float pitch) {
        var angles = new HeadCameraTransform(yaw, pitch, 0);
        return new Frame(angles.behind(4), angles, 4, true);
    }

    private static void release(boolean front, float step) {
        var transition = new CameraTransition();
        float yaw = front ? 180 : 0;
        int sign = front ? -1 : 1;
        var free = third(yaw, 0);
        var locked = third(yaw + 140, 30 * sign);
        var frame = transition.advance(locked, false, step, OPEN);
        check(transition.advance(free, true, 10, OPEN) == frame, "突然解锁的第一帧应保留环绕画面");
        for (float t = step; t <= 6; t += step) {
            var previous = frame;
            frame = transition.advance(free, false, step, OPEN);
            float distance = Mth.wrapDegrees(frame.angles().yaw() - yaw);
            check(distance >= 0 && distance < Mth.wrapDegrees(previous.angles().yaw() - yaw), "回镜绕远或反转");
            near((float) frame.offset().length(), 4);
            if (t == 3) {
                near(distance, 70);
                near(frame.angles().pitch(), 15 * sign);
            }
        }
        check(frame == free, "回镜结束必须完全交还原版");
        check(transition.advance(locked, false, step, OPEN) == locked, "普通鼠标转头被持续平滑");
    }

    private static void eyeHandoff() {
        var transition = new CameraTransition();
        var eyes = new Frame(Vec3.ZERO, new HeadCameraTransform(0, 0, 0), 0, false);
        var rear = third(0, 0);
        transition.advance(eyes, false, 0, OPEN);
        check(transition.advance(rear, true, 1, OPEN) == eyes, "切换人称时提前离开了眼位");
        var near = transition.advance(rear, false, 12, OPEN);
        check(!near.detached() && near.radius() < 0.2, "掉帧时瞬移到了角色背后");
        var away = transition.advance(rear, false, 0.75f, OPEN);
        check(away.detached(), "已离开头部却还在使用眼位拾取");
        var camera = new Camera();
        FirstPersonHandler.followCamera(camera, near, true);
        check(FirstPersonHandler.firstPerson(false), "镜头尚未离开眼位，地图手部提前消失");
        FirstPersonHandler.followCamera(camera, away, false);
        check(!FirstPersonHandler.firstPerson(true), "回到眼位前提前显示了屏幕手部");
        FirstPersonHandler.clearFrame();
        check(FirstPersonHandler.firstPerson(true) && !FirstPersonHandler.firstPerson(false), "交接状态泄漏到下一帧");
        check(transition.advance(eyes, true, 1, OPEN) == away, "中断离开时没有延续实际镜头");
        check(transition.advance(eyes, false, 0.75f, OPEN).detached(), "回程过早切换到眼位");
        check(!transition.advance(eyes, false, 0.75f, OPEN).detached(), "贴近头部未恢复眼位");
    }

    private static void newObstacle() {
        var transition = new CameraTransition();
        var eyes = new Frame(Vec3.ZERO, new HeadCameraTransform(0, 0, 0), 0, false);
        var rear = third(35, 15);
        transition.advance(rear, false, 1, OPEN);
        transition.fieldOfView(70);
        var wall = transition.advance(eyes, true, 1, offset -> offset.normalize().scale(1.4));
        near((float) wall.offset().length(), 1.4);
        near((float) wall.radius(), 1.4);
        check(wall.angles().equals(rear.angles()) && wall.detached(), "新增遮挡只应缩短首帧距离");
        near((float) transition.fieldOfView(50), 70);
        var paused = transition.advance(eyes, false, 0, Vec3::normalize);
        near((float) paused.radius(), 1);
        check(transition.advance(rear, true, 0, OPEN) == paused, "中断时未沿用暂停帧的裁剪结果");
        var close = transition.advance(eyes, true, 1, offset -> offset.scale(0.3));
        check(!close.detached(), "首帧被墙推回头部时没有恢复眼位");
        near((float) close.radius(), 0.3);
        var next = transition.advance(eyes, false, 0.25f, OPEN);
        check(next.offset().length() < close.offset().length(), "移除墙体后回镜从墙后重新开始");
    }

    private static void interrupt() {
        var transition = new CameraTransition();
        var eyes = new Frame(new Vec3(0, 0.25, 0), new HeadCameraTransform(179, 88, 25), 0, false);
        var shot = new Frame(new Vec3(2, 1, -3), new HeadCameraTransform(-179, 92, 25), 0, true);
        transition.advance(eyes, false, 1, OPEN);
        transition.fieldOfView(70);
        transition.advance(shot, true, 1, OPEN);
        Frame shown = eyes;
        for (int i = 0; i < 12; i++) shown = transition.advance(shot, false, 0.25f, OPEN);
        near((float) shown.offset().distanceTo(eyes.offset().lerp(shot.offset(), 0.5)), 0);
        check(Math.abs(shown.angles().rotation().dot(eyes.angles().rotation())) > 0.999f, "跨垂直或半圈时镜头翻转");
        near((float) transition.fieldOfView(40), 55);
        check(transition.advance(eyes, true, 1, OPEN) == shown, "中断必须从当前画面衔接");
        check(transition.advance(eyes, false, 0, OPEN) == shown, "暂停时镜头仍在移动");
        near((float) transition.fieldOfView(90), 55);
        for (int i = 0; i < 24; i++) shown = transition.advance(eyes, false, 0.25f, OPEN);
        check(shown == eyes, "未回到真实第一人称眼位");
        near((float) transition.fieldOfView(90), 90);
        transition.advance(shot, true, 1, OPEN);
        transition.clear();
        check(transition.advance(shot, true, 0, OPEN) == shot, "切换玩家后沿用了上一位玩家的镜头");
        near((float) transition.fieldOfView(40), 40);
    }

    private static void orbit() {
        var transition = new CameraTransition();
        transition.advance(third(179, 0), false, 0, OPEN);
        transition.advance(third(-179, 0), true, 1, OPEN);
        var turned = transition.advance(third(-164, 5), false, 0.25f, OPEN);
        check(Math.abs(Mth.wrapDegrees(turned.angles().yaw() - 194)) < 0.1, "回镜期间应保留新增的鼠标偏航");
        near(turned.angles().pitch(), 5);
        transition.advance(third(16, -5), true, 1, OPEN);
        var clipped = transition.advance(third(16, -5), false, 0.25f, offset -> offset.normalize());
        near((float) clipped.offset().length(), 1);
        check(transition.advance(turned, true, 1, OPEN) == clipped, "近墙打断应从裁切后的镜头开始");
    }
}
