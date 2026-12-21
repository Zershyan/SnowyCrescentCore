package io.zershyan.sccore.features.hitbox;

import com.mojang.authlib.GameProfile;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.events.RegisterAnimationMovementsEvent;
import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.handler.common.AnimationMovementHandler;
import io.zershyan.sccore.registry.SCCAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

@PrefixGameTestTemplate(false)
public final class HitboxGameTests {
    private static final ResourceLocation ARM = SCCore.id("gametest/extended_arm");
    private static final ResourceLocation SHIFT = SCCore.id("gametest/through_wall");
    private static final ResourceLocation OUTSIDE = SCCore.id("gametest/outside_body");
    private static final ResourceLocation DASH = SCCore.id("gametest/arm_dash");
    private static final ResourceLocation LOOK = SCCore.id("gametest/limited_head");
    private static final ResourceLocation RIGHT = SCCore.id("gametest/right_half_turn");
    private static final ResourceLocation LEFT = SCCore.id("gametest/left_half_turn");

    public static void registerPoses(RegisterAnimationMovementsEvent event) {
        event.registerPose(ARM, AnimationClip.builder(10).key(LEFT_ARM, PITCH, 0, -90).key(LEFT_ARM, ROLL, 0, 0).build());
        event.registerPose(SHIFT, AnimationClip.builder(10).key(ROOT, Z, 0, -48).build());
        event.registerPose(OUTSIDE, AnimationClip.builder(10).key(ROOT, Z, 0, -96).build());
        event.registerPose(LOOK, AnimationClip.builder(10).key(HEAD, PITCH, 0, 5).key(HEAD, PITCH_MAX, 0, 15)
                .key(HEAD, YAW, 0, -10).key(HEAD, YAW_MAX, 0, 30).build());
        event.registerPose(RIGHT, AnimationClip.builder(10).key(HEAD, YAW, 0, 10).key(HEAD, YAW_MAX, 0, 180).build());
        event.registerPose(LEFT, AnimationClip.builder(10).key(HEAD, YAW, 0, 10).key(HEAD, YAW_MIN, 0, -180).build());
        event.register(DASH, AnimationClip.builder(2).key(LEFT_ARM, PITCH, 0, -90).key(LEFT_ARM, ROLL, 0, 0)
                .movement(AnimationClip.MovementChannel.Z, 0, 0).movement(AnimationClip.MovementChannel.Z, 1, 4).build());
    }

    private static BlockPos floor(GameTestHelper test) {
        var floor = test.absolutePos(BlockPos.ZERO).above(5);
        var level = test.getLevel();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 3; z++) level.setBlockAndUpdate(floor.offset(x, 0, z), Blocks.STONE.defaultBlockState());
            for (int y = 1; y <= 3; y++) level.setBlockAndUpdate(floor.offset(x, y, 2), Blocks.STONE.defaultBlockState());
        }
        return floor;
    }

    private static Vec3 place(ServerPlayer player, BlockPos floor) {
        var position = Vec3.atBottomCenterOf(floor.above());
        player.absMoveTo(position.x, position.y, position.z, 0, 0);
        player.yBodyRot = player.yHeadRot = 0;
        return position;
    }

    private static FakePlayer actor(GameTestHelper test) {
        return new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "body-test"));
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void dashUsesVanillaBounds(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        var animation = SCCoreApi.animations(player);
        animation.play(DASH, DASH, 2);
        test.startSequence().thenExecuteAfter(1, () -> {
            AnimationMovementHandler.advance(player);
            var bounds = PlayerContacts.searchBox(player);
            double travel = player.getZ() - start.z;
            test.assertTrue(Math.abs(travel + player.getBbWidth() / 2 - 1.5) < 1e-5 && bounds.maxZ > start.z + 1.7,
                    "位移轨道应由原版框挡墙，伸出的手臂不回缩：" + travel + " / " + bounds);
            animation.clear();
        }).thenSucceed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void wallDoesNotDisplacePose(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        var animation = SCCoreApi.animations(player);
        animation.play(SHIFT, SHIFT, 10);
        var bounds = PlayerContacts.searchBox(player);
        test.assertTrue(bounds.minZ > start.z + 2.5 && player.position().equals(start), "根骨位移不能被墙截断：" + bounds);
        animation.play(SHIFT, ARM, 10);
        double extent = PlayerBody.shape(player).bounds().maxZ;
        player.move(MoverType.SELF, new Vec3(0, 0, 4));
        test.assertTrue(Math.abs(player.getBoundingBox().maxZ - start.z - 1.5) < 1e-5, "原版框未停在墙边");
        test.assertTrue(extent > 0.5 && Math.abs(PlayerContacts.searchBox(player).maxZ - player.getZ() - extent) < 1e-5, "撞墙后姿态被移走");
        test.runAfterDelay(1, () -> {
            player.move(MoverType.SELF, new Vec3(0, 0, -0.625));
            var current = PlayerContacts.searchBox(player);
            test.assertTrue(Math.abs(current.maxZ - player.getZ() - extent) < 1e-5 && current.maxZ < start.z + 1.5,
                    "离墙后碰撞箱没有跟随脚点：" + current);
            test.succeed();
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void outsidePoseFollowsMovement(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(OUTSIDE, OUTSIDE, 10);
        var center = PlayerContacts.searchBox(player).getCenter();
        var step = new Vec3(0.375, 0, 0);
        player.move(MoverType.SELF, step);
        test.assertTrue(player.position().distanceToSqr(start.add(step)) < 1e-10, "超界姿态不应冻结空地平移");
        test.runAfterDelay(1, () -> {
            var bounds = PlayerContacts.searchBox(player);
            test.assertTrue(bounds.intersects(player.getBoundingBox()) && bounds.getCenter().distanceToSqr(center.add(step)) < 1e-10,
                    "持续超界时，回退碰撞箱应随脚点移动而非留在原地：" + bounds);
            test.succeed();
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void outsidePoseAllowsFalling(GameTestHelper test) {
        var player = actor(test);
        var surface = place(player, floor(test));
        player.setPos(surface.add(0, 1, 0));
        SCCoreApi.animations(player).play(OUTSIDE, OUTSIDE, 10);
        player.removeData(SCCAttachments.BODY);
        player.move(MoverType.SELF, new Vec3(0, -0.375, 0));
        test.assertTrue(Math.abs(player.getY() - surface.y - 0.625) < 1e-5 && !player.onGround(), "无历史姿态时不得悬空");
        player.move(MoverType.SELF, new Vec3(0, -2, 0));
        test.assertTrue(player.onGround() && Math.abs(player.getY() - surface.y) < 1e-5, "回退碰撞箱应在地板上落地");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void outsidePoseStillStopsAtWall(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        var animation = SCCoreApi.animations(player);
        animation.play(ARM, ARM, 10);
        double extent = PlayerBody.shape(player).bounds().maxZ;
        animation.play(ARM, OUTSIDE, 10);
        player.move(MoverType.SELF, new Vec3(0, 0, 4));
        double travel = player.getZ() - start.z;
        test.assertTrue(extent > 0.5 && Math.abs(travel + player.getBbWidth() / 2 - 1.5) < 1e-5,
                "超界姿态不应改变原版挡墙距离：" + travel);
        test.succeed();
    }

    // FakePlayer 默认吞掉移动和传送确认包；只替换出站网络，入站走完整原版处理。
    private static final class MovementListener extends ServerGamePacketListenerImpl implements AutoCloseable {
        private @Nullable ClientboundPlayerPositionPacket correction;
        private @Nullable ClientboundContainerSetSlotPacket handCorrection;

        MovementListener(ServerPlayer player) {
            super(player.server, new Connection(PacketFlow.SERVERBOUND), player, CommonListenerCookie.createInitial(player.getGameProfile(), false));
            player.serverLevel().addNewPlayer(player);
        }

        @Override
        public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
            if (packet instanceof ClientboundPlayerPositionPacket position) correction = position;
            if (packet instanceof ClientboundContainerSetSlotPacket slot
                    && slot.getContainerId() == ClientboundContainerSetSlotPacket.PLAYER_INVENTORY) handCorrection = slot;
        }

        void moveTo(Vec3 target) {
            new ServerboundMovePlayerPacket.PosRot(target.x, target.y, target.z, 25, -10, true).handle(this);
        }

        void confirm(GameTestHelper test, Vec3 expected) {
            confirm(test, expected, 25, -10);
        }

        void confirm(GameTestHelper test, Vec3 expected, float yaw, float pitch) {
            var packet = correction;
            if (packet == null) {
                test.fail("未向客户端同步裁决位置");
                return;
            }
            test.assertTrue(expected.distanceToSqr(packet.getX(), packet.getY(), packet.getZ()) < 1e-10
                    && packet.getYRot() == yaw && packet.getXRot() == pitch, "位置修正包应携带实际落点与朝向");
            new ServerboundAcceptTeleportationPacket(packet.getId()).handle(this);
            correction = null;
            test.assertTrue(player.position().distanceToSqr(expected) < 1e-10, "确认后不应回退：" + player.position());
        }

        @Override
        public void close() {
            player.serverLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }
    }

    private static Vec3 placeOnPath(GameTestHelper test, ServerPlayer player) {
        var ground = floor(test);
        test.getLevel().setBlockAndUpdate(ground, Blocks.DIRT_PATH.defaultBlockState());
        test.getLevel().setBlockAndUpdate(ground.south(), Blocks.GRASS_BLOCK.defaultBlockState());
        var start = place(player, ground).subtract(0, 1.0 / 16, 0);
        player.setPos(start);
        player.setOnGround(true);
        // 前脚已越过原版框，但还没有抬过草方块顶面。
        player.yBodyRot = player.yHeadRot = 30;
        player.walkAnimation.setSpeed(0.2f);
        return start;
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void idleAtPathEdge(GameTestHelper test) {
        var player = actor(test);
        var edge = placeOnPath(test, player).add(0, 0, 3.0 / 16);
        var grass = new AABB(BlockPos.containing(edge).south());
        try (var listener = new MovementListener(player)) {
            listener.moveTo(edge);
            test.assertTrue(listener.correction == null && player.position().distanceToSqr(edge) < 1e-10, "无法到达草径边缘：" + player.position());
            test.assertTrue(!player.getBoundingBox().intersects(grass), "原版框不应进入草方块");
            for (float speed : new float[]{0.2f, 0, 0.2f, 0}) {
                player.walkAnimation.setSpeed(speed);
                var frame = PlayerBody.vanilla(player, PlayerBody.REST, false);
                PlayerBody.render(player, frame);
                test.assertTrue(PlayerContacts.touches(player, grass) == (speed > 0), "前脚应随步态进出草方块：" + speed);
                player.move(MoverType.SELF, new Vec3(0, -0.08, 0));
                listener.moveTo(edge);
                test.assertTrue(player.onGround() && listener.correction == null && player.position().distanceToSqr(edge) < 1e-10,
                        "原地切换步态不应移动玩家或触发位置修正");
                test.assertTrue(PlayerContacts.searchBox(player).equals(frame.shape().bounds().move(edge)), "地面不应推移模型");
            }
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void idleInComposter(GameTestHelper test) {
        var player = actor(test);
        var bin = floor(test).above();
        test.getLevel().setBlockAndUpdate(bin, Blocks.COMPOSTER.defaultBlockState());
        var bottom = place(player, bin).subtract(0, 14.0 / 16, 0);
        var rim = new AABB(bin).setMinX(bin.getX() + 14.0 / 16);
        try (var listener = new MovementListener(player)) {
            for (int i = 0; i < 5; i++) {
                player.tickCount++;
                PlayerBody.render(player, PlayerBody.vanilla(player, PlayerBody.REST, false));
                player.move(MoverType.SELF, new Vec3(0, i == 0 ? -1 : -0.08, 0));
                test.assertTrue(player.onGround() && player.position().distanceToSqr(bottom) < 1e-10, "桶沿托住了手臂：" + player.position());
                test.assertTrue(!player.getBoundingBox().intersects(rim) && PlayerContacts.touches(player, rim), "只有手臂应伸入桶沿");
                listener.moveTo(bottom);
                test.assertTrue(listener.correction == null, "静站时桶沿触发位置修正");
            }
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void walkFromPathToGrass(GameTestHelper test) {
        var player = actor(test);
        var start = placeOnPath(test, player);
        for (int i = 1; i <= 32; i++) {
            int direction = i <= 16 ? 1 : -1;
            player.move(MoverType.SELF, new Vec3(0, -0.08, direction / 16.0));
            double expected = start.z + Math.min(i, 32 - i) / 16.0;
            test.assertTrue(Math.abs(player.getZ() - expected) < 1e-6, "草径往返卡脚：第 " + i + " 步，位移 " + (player.getZ() - start.z));
            if (i == 16) test.assertTrue(player.onGround() && Math.abs(player.getY() - start.y - 1.0 / 16) < 1e-6, "未踏上草方块");
        }
        test.assertTrue(player.onGround() && player.position().distanceToSqr(start) < 1e-10, "未落回草径");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void sneakFromPathToGrass(GameTestHelper test) {
        var player = actor(test);
        var start = placeOnPath(test, player);
        player.setShiftKeyDown(true);
        player.setPose(Pose.CROUCHING);
        for (int i = 1; i <= 20; i++) {
            player.walkAnimation.setSpeed(i % 2 == 0 ? 0.2f : 0);
            PlayerBody.render(player, PlayerBody.vanilla(player, PlayerBody.REST, false));
            player.move(MoverType.SELF, new Vec3(0, -0.08, 0.05));
            test.assertTrue(player.onGround() && !player.horizontalCollision && Math.abs(player.getZ() - start.z - i * 0.05) < 1e-6,
                    "潜行踏上草方块时卡脚或回退：第 " + i + " 步");
        }
        test.assertTrue(Math.abs(player.getY() - start.y - 1.0 / 16) < 1e-6, "潜行未踏上草方块");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void fallAlongBrokenWall(GameTestHelper test) {
        var ground = floor(test);
        var wall = ground.east().above(2);
        test.getLevel().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        test.getLevel().setBlockAndUpdate(wall.above(2), Blocks.STONE.defaultBlockState());
        var player = actor(test);
        double floorY = ground.getY() + 1;
        player.setPos(wall.getX() - player.getBbWidth() / 2.0, floorY + 4, ground.getZ() + 0.5);
        player.setOnGround(false);
        for (int i = 1; i <= 14; i++) {
            player.move(MoverType.SELF, new Vec3(0.04, -0.3, 0));
            if (i == 4) {
                var ledge = new AABB(wall.above(2));
                test.assertTrue(!player.getBoundingBox().intersects(ledge) && PlayerContacts.touches(player, ledge),
                        "应仅有伸出的手臂碰到墙面凸起");
            }
            test.assertTrue(Math.abs(player.getY() - floorY - Math.max(0, 4 - i * 0.3)) < 1e-6 && player.onGround() == (i == 14),
                    "贴断层墙下落被截停或未落地：第 " + i + " 步");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void sprintFromPathToGrass(GameTestHelper test) {
        var player = actor(test);
        var start = placeOnPath(test, player).subtract(0, 0, 0.125);
        player.setPos(start);
        player.setSprinting(true);
        var stride = new Vec3(0, -0.08, 0.28);
        for (int i = 1; i <= 4; i++) {
            player.setDeltaMovement(stride);
            player.move(MoverType.SELF, stride);
            test.assertTrue(!player.horizontalCollision, "草径上坡误判横向碰撞：第 " + i + " 步");
            test.assertTrue(player.isSprinting(), "草径上坡中断疾跑：第 " + i + " 步");
            test.assertTrue(player.getDeltaMovement().z == stride.z, "草径上坡丢失前进速度：第 " + i + " 步");
            test.assertTrue(Math.abs(player.getZ() - start.z - i * stride.z) < 1e-6, "疾跑过草径时位移被截断");
        }
        test.assertTrue(player.onGround() && Math.abs(player.getY() - start.y - 1.0 / 16) < 1e-6, "疾跑应平稳踏上草方块");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void jumpWithFootUnderSlab(GameTestHelper test) {
        var ground = floor(test);
        var slab = ground.south().above();
        test.getLevel().setBlockAndUpdate(slab, Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
        var player = jumpAtSlab(test, slab);
        double rise = player.getY() - slab.getY();
        test.assertTrue(!player.onGround() && Math.abs(rise - player.getAttributeValue(Attributes.JUMP_STRENGTH)) < 1e-6,
                "抬腿碰到半砖下沿截断了起跳：" + rise);
        test.assertTrue(player.horizontalCollision && Math.abs(player.getBoundingBox().maxZ - slab.getZ()) < 1e-6,
                "起跳时原版碰撞箱仍应停在半砖侧面");
        for (int i = 0; i < 16 && !player.onGround(); i++) {
            player.zza = 1;
            player.aiStep();
        }
        test.assertTrue(player.onGround() && Math.abs(player.getY() - slab.getY() - 1) < 1e-6, "一次跳跃未能登上半砖");

        var ceiling = ground.above(3);
        test.getLevel().setBlockAndUpdate(ceiling, Blocks.STONE.defaultBlockState());
        var blocked = jumpAtSlab(test, slab);
        test.assertTrue(blocked.verticalCollision && Math.abs(blocked.getBoundingBox().maxY - ceiling.getY()) < 1e-6,
                "头顶的真实方块仍应限制跳跃");
        test.succeed();
    }

    private static FakePlayer jumpAtSlab(GameTestHelper test, BlockPos slab) {
        var player = actor(test);
        var start = place(player, slab.north().below()).add(0, 0, 0.125);
        player.setPos(start);
        player.setOnGround(true);
        player.walkAnimation.setSpeed(0.4f);
        var frame = PlayerBody.vanilla(player, PlayerBody.REST, false);
        PlayerBody.render(player, frame);
        var body = PlayerBody.shape(player);
        var block = new AABB(slab).move(-start.x, -start.y, -start.z);
        var lip = block.setMinY(0.5);
        double jump = player.getAttributeValue(Attributes.JUMP_STRENGTH);
        test.assertTrue(PlayerBody.active(player) && body.touches(block.setMaxY(0.5)) && !body.touches(lip)
                && body.touches(lip.move(0, -jump, 0)), "测试步态必须让前脚从半砖下方扫入下沿");
        player.setDeltaMovement(0, 0, 0.15);
        player.setJumping(true);
        player.aiStep();
        player.setJumping(false);
        return player;
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void jumpLandsOnFeet(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        player.setOnGround(true);
        player.walkAnimation.setSpeed(0.12f);
        var frame = PlayerBody.vanilla(player, PlayerBody.REST, false);
        test.assertTrue(frame.shape().bounds().minY < 0, "落地步态的脚尖应低于原版框");
        player.setDeltaMovement(0, 0.42, 0);
        player.travel(Vec3.ZERO);
        test.assertTrue(!player.onGround() && player.getY() > start.y, "玩家未起跳");
        for (int i = 0; i < 20 && !player.onGround(); i++) {
            PlayerBody.render(player, frame);
            player.travel(Vec3.ZERO);
        }
        test.assertTrue(player.onGround() && player.position().distanceToSqr(start) < 1e-10, "脚尖导致提前落地：" + player.position());
        PlayerBody.render(player, frame);
        test.assertTrue(PlayerContacts.searchBox(player).equals(frame.shape().bounds().move(start)), "落地后模型不应被向上推移");
        player.travel(Vec3.ZERO);
        test.assertTrue(player.onGround() && player.position().distanceToSqr(start) < 1e-10, "落地后不应二次下沉或弹起");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void walkThroughOpenDoor(GameTestHelper test) {
        var level = test.getLevel();
        var ground = floor(test);
        var lower = ground.offset(0, 1, 2);
        var door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH).setValue(DoorBlock.OPEN, true);
        level.setBlockAndUpdate(lower, door);
        level.setBlockAndUpdate(lower.above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        var player = actor(test);
        var start = place(player, ground);
        player.setOnGround(true);
        for (int direction : new int[]{1, -1}) {
            player.move(MoverType.SELF, new Vec3(0, -0.08, direction * 3));
            var end = direction == 1 ? start.add(0, 0, 3) : start;
            test.assertTrue(player.position().distanceToSqr(end) < 1e-10, "肩臂卡在打开的门扇：" + player.position());
        }
        ((DoorBlock) Blocks.OAK_DOOR).setOpen(player, level, level.getBlockState(lower), lower, false);
        player.move(MoverType.SELF, new Vec3(0, -0.08, 3));
        test.assertTrue(Math.abs(player.getBoundingBox().maxZ - lower.getZ()) < 1e-6, "关门后应停在门扇表面");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void walkAcrossPartialBlocks(GameTestHelper test) {
        var player = actor(test);
        var ground = floor(test);
        var start = place(player, ground);
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var step = ground.offset(0, 1, 1);
        for (var block : List.of(Blocks.STONE_SLAB.defaultBlockState(),
                Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH), Blocks.WHITE_CARPET.defaultBlockState())) {
            test.getLevel().setBlockAndUpdate(step, block);
            player.setOnGround(true);
            for (int i = 1; i <= 8; i++) {
                player.move(MoverType.SELF, new Vec3(0, -0.08, 0.125));
                test.assertTrue(Math.abs(player.getZ() - start.z - i * 0.125) < 1e-5, "水平移动被截断：" + block + " / " + i);
            }
            double height = block.getCollisionShape(test.getLevel(), step).max(Direction.Axis.Y);
            test.assertTrue(Math.abs(player.getY() - start.y - height) < 1e-5 && player.onGround(), "未站稳：" + block);
            player.move(MoverType.SELF, new Vec3(0, 0, -1));
            player.move(MoverType.SELF, new Vec3(0, -1.1, 0));
            test.assertTrue(player.onGround() && player.position().distanceToSqr(start) < 1e-10, "解析框阻碍落地：" + block);
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void movementPacketSlidesAlongWall(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var contact = start.add(0, 0, 1.5 - PlayerBody.shape(player).bounds().maxZ);
        player.setPos(contact);
        try (var listener = new MovementListener(player)) {
            var slide = contact.add(0.25, 0, 0.125);
            test.assertTrue(test.getLevel().noCollision(player, player.getBoundingBox().move(0.25, 0, 0.125)), "测试终点应仅手臂触墙");
            listener.moveTo(slide);
            test.assertTrue(listener.correction == null && player.position().distanceToSqr(slide) < 1e-10,
                    "仅手臂入墙不得触发传送修正：" + player.position());
            listener.moveTo(contact);
            test.assertTrue(listener.correction == null && player.position().distanceToSqr(contact) < 1e-10, "离墙时应可立即移动");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void movementPacketRejectsNewCollision(GameTestHelper test) {
        var player = actor(test);
        var before = place(player, floor(test)).add(0, 0, 1.125);
        player.setPos(before);
        try (var listener = new MovementListener(player)) {
            listener.moveTo(before.add(0.25, 0, 0.125));
            test.assertTrue(player.position().equals(before), "原版碰撞箱新进入墙体时仍应拒绝整包");
            listener.confirm(test, before);
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void solidEntityUsesArm(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var boat = new Boat(test.getLevel(), start.x, start.y + 1, start.z + 1.75);
        test.getLevel().addFreshEntity(boat);
        try {
            player.move(MoverType.SELF, new Vec3(0, 0, 0.75));
            double front = boat.getBoundingBox().minZ;
            test.assertTrue(player.getBoundingBox().maxZ < front - 0.2 && Math.abs(PlayerContacts.searchBox(player).maxZ - front) < 1e-5,
                    "实体障碍应由前伸的手臂挡住，不能使用原版框");
            player.move(MoverType.SELF, new Vec3(0, 0, -0.25));
            test.assertTrue(Math.abs(PlayerContacts.searchBox(player).maxZ - front + 0.25) < 1e-5, "手臂无法离开实体");
        } finally {
            boat.discard();
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void incomingEntityUsesArm(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test).north());
        var mob = new Zombie(test.getLevel());
        mob.setPos(start.add(0, 0, 1.6));
        test.assertTrue(!mob.isWithinMeleeAttackRange(player), "站立时生物不应够到玩家");
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        test.assertTrue(mob.isWithinMeleeAttackRange(player), "生物近战未检测原版框外的手臂");
        var boat = new Boat(test.getLevel(), start.x, start.y + 1, start.z + 1.45);
        var cart = new Minecart(test.getLevel(), start.x, start.y + 1, start.z + 1.45);
        test.getLevel().addNewPlayer(player);
        try {
            for (var vehicle : List.of(boat, cart)) {
                vehicle.move(MoverType.SELF, new Vec3(0, 0, -0.6));
                var contact = vehicle.getBoundingBox();
                test.assertTrue(Math.abs(contact.minZ - PlayerContacts.searchBox(player).maxZ) < 1e-5,
                        "载具主动移向玩家时未被手臂挡住：" + vehicle);
                test.assertTrue(!test.getLevel().noCollision(vehicle, contact.move(0, 0, -0.125)), "载具位置复核漏掉手臂：" + vehicle);
                vehicle.move(MoverType.SELF, new Vec3(0, 0, 0.25));
                test.assertTrue(vehicle.getBoundingBox().minZ > PlayerContacts.searchBox(player).maxZ + 0.24, "载具未能脱离：" + vehicle);
                test.assertTrue(test.getLevel().noCollision(vehicle), "载具脱离后位置复核仍有阻挡：" + vehicle);
            }
        } finally {
            test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void movementPacketChecksEntity(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var boat = new Boat(test.getLevel(), start.x, start.y + 1, start.z + 1.4);
        test.getLevel().addFreshEntity(boat);
        try (var listener = new MovementListener(player)) {
            var target = start.add(0, 0, 0.2);
            test.assertTrue(!boat.getBoundingBox().intersects(player.getBoundingBox().move(0, 0, 0.2)), "原版框不应与船相交");
            test.assertTrue(!test.getLevel().noCollision(player, player.getBoundingBox().move(0, 0, 0.2)), "玩家位置复核漏掉手臂");
            listener.moveTo(target);
            listener.confirm(test, start);
            boat.discard();
            listener.moveTo(target);
            test.assertTrue(listener.correction == null && player.position().distanceToSqr(target) < 1e-10, "实体移走后仍有阻挡");
        } finally {
            boat.discard();
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void movementPacketKeepsEntitySweep(GameTestHelper test) {
        checkBoatCorner(test, 0.05, 0.05, new Vec3(-0.1, 0, 0.18));
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void movementPacketBelowMoveThreshold(GameTestHelper test) {
        checkBoatCorner(test, 0.00004, 0.00013, new Vec3(-0.0001, 0, 0.00036));
        checkBoatCorner(test, 0.00004, 0.00013, new Vec3(-0.0001, 0, 0.00022));
        test.succeed();
    }

    private static void checkBoatCorner(GameTestHelper test, double overlap, double gap, Vec3 delta) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var arm = PlayerBody.shape(player).boxes().stream().map(OrientedBox::bounds)
                .max(Comparator.comparingDouble(box -> box.maxZ)).orElseThrow();
        var boat = new Boat(test.getLevel(), start.x, start.y + 1, start.z);
        double radius = boat.getBbWidth() / 2;
        boat.setPos(start.add(arm.maxX + radius - overlap, 1, arm.maxZ + radius + gap));
        test.getLevel().addFreshEntity(boat);
        try (var listener = new MovementListener(player)) {
            // 先沿 Z 碰到船角，再沿 X 滑出；极短的裁剪位移不会写回坐标。
            var end = start.add(delta);
            var clipped = delta.with(Direction.Axis.Z, gap);
            var contact = clipped.lengthSqr() > 1e-7 ? start.add(clipped) : start;
            test.assertTrue(PlayerContacts.overlaps(player, start, null).isEmpty()
                    && PlayerContacts.overlaps(player, end, null).isEmpty(), "起点与终点都不应与船重叠");
            player.setOnGround(false);
            new ServerboundMovePlayerPacket.PosRot(end.x, end.y, end.z, 25, -10, false).handle(listener);
            test.assertTrue(player.horizontalCollision && player.position().distanceToSqr(contact) < 1e-14,
                    "移动包覆盖了手臂扫过船角的落点：" + player.position().subtract(start));
            listener.confirm(test, contact);
            if (contact.equals(start)) boat.discard();
            listener.moveTo(end);
            test.assertTrue(listener.correction == null && player.position().distanceToSqr(end) < 1e-14, "解除接触后仍被拉回");
        } finally {
            boat.discard();
        }
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void movementPacketKeepsVanillaBlockCorner(GameTestHelper test) {
        checkBlockCorner(test, 0.05, 0.05, new Vec3(-0.1, 0, 0.18));
        checkBlockCorner(test, 0.00004, 0.00013, new Vec3(-0.0001, 0, 0.00036));
        test.succeed();
    }

    private static void checkBlockCorner(GameTestHelper test, double overlap, double gap, Vec3 delta) {
        var player = actor(test);
        var corner = floor(test).south().above();
        test.getLevel().setBlockAndUpdate(corner, Blocks.STONE.defaultBlockState());
        double half = player.getBbWidth() / 2;
        var start = Vec3.atLowerCornerOf(corner).add(overlap - half, 0, -gap - half);
        var end = start.add(delta);
        player.setPos(start);
        player.setOnGround(false);
        var clipped = Entity.collideBoundingBox(player, delta, player.getBoundingBox(), test.getLevel(), List.of());
        test.assertTrue(Math.abs(clipped.z - gap) < 1e-6, "方块对照必须同样截短 Z 位移");
        try (var listener = new MovementListener(player)) {
            listener.moveTo(end);
            test.assertTrue(listener.correction == null && player.position().distanceToSqr(end) < 1e-14,
                    "只有方块截短移动时应保留原版包判定");
        }
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void animatedRaycast(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        var source = actor(test);
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var from = start.add(0.33, 2.5, 0.5);
        var to = from.add(0, -3, 0);
        var area = new AABB(from, to).inflate(0.02);
        test.getLevel().addNewPlayer(player);
        try {
            var pick = ProjectileUtil.getEntityHitResult(source, from, to, area, e -> e == player, 9);
            var shot = ProjectileUtil.getEntityHitResult(test.getLevel(), source, from, to, area, e -> e == player, 0.3f);
            test.assertTrue(pick != null && shot != null && pick.getLocation().distanceTo(shot.getLocation()) < 1e-5, "原框外的手臂应可选取且能挡箭");
            test.succeed();
        } finally {
            test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void limitedHead(GameTestHelper test) {
        var player = actor(test);
        place(player, floor(test));
        player.setXRot(60);
        player.yBodyRot = 179;
        player.yHeadRot = -179;
        SCCoreApi.animations(player).play(LOOK, LOOK, 10);
        assertHead(test, player, 20, -8);
        test.assertTrue(player.getXRot() == 60 && player.yHeadRot == -179, "采样碰撞箱不应改写玩家角度");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void halfTurnHead(GameTestHelper test) {
        var ground = floor(test);
        for (int sign : new int[]{1, -1}) {
            var player = actor(test);
            place(player, ground);
            var layer = sign > 0 ? RIGHT : LEFT;
            for (int angle : new int[]{-180 * sign, 177 * sign}) {
                player.yHeadRot = angle;
                SCCoreApi.animations(player).play(layer, layer, 10);
                assertHead(test, player, 0, 10 + sign * Math.abs(angle));
            }
        }
        test.succeed();
    }

    private static void assertHead(GameTestHelper test, ServerPlayer player, float pitch, float yaw) {
        var fixed = new AnimationPose();
        fixed.blend(AnimationClip.builder(1).key(HEAD, PITCH, 0, pitch).key(HEAD, YAW, 0, yaw).build(), 0, 1);
        var expected = VanillaBody.model(false).sample(player, fixed).boxes().stream()
                .max(Comparator.comparingDouble(box -> box.center().y)).orElseThrow();
        var actual = PlayerBody.shape(player).boxes().stream().max(Comparator.comparingDouble(box -> box.center().y)).orElseThrow();
        test.assertTrue(actual.center().distanceToSqr(expected.center()) < 1e-10, "头部中心不符：" + pitch + " / " + yaw);
        for (int i = 0; i < 3; i++) {
            test.assertTrue(actual.edge(i).distanceToSqr(expected.edge(i)) < 1e-10, "头部碰撞姿态不符，期望俯仰和偏航：" + pitch + " / " + yaw);
        }
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void vanillaSwing(GameTestHelper test) {
        var player = actor(test);
        place(player, floor(test));
        var model = VanillaBody.model(false);
        double idle = model.sample(player, PlayerBody.REST).bounds().maxZ;
        player.attackAnim = 0.15f;
        var swinging = model.sample(player, PlayerBody.REST);
        test.assertTrue(swinging.bounds().maxZ > idle + 0.2, "服务端挥臂时未更新手部范围");
        test.succeed();
    }

    private static final class MeleeTarget extends FakePlayer implements AutoCloseable {
        int hits;
        int interactions;
        int partInteractions;
        InteractionResult mainPartResult = InteractionResult.PASS;
        InteractionResult mainResult = InteractionResult.SUCCESS;
        InteractionResult offPartResult = InteractionResult.PASS;
        InteractionResult offResult = InteractionResult.SUCCESS;
        @Nullable InteractionHand lastHand;
        boolean sneakingOnUse;
        boolean sneakingOnHit;

        MeleeTarget(GameTestHelper test, BlockPos ground) {
            super(test.getLevel(), new GameProfile(UUID.randomUUID(), "melee-target"));
            place(this, ground);
            SCCoreApi.animations(this).play(ARM, ARM, 10);
            test.getLevel().addNewPlayer(this);
        }

        @Override
        public void close() {
            serverLevel().removePlayerImmediately(this, Entity.RemovalReason.DISCARDED);
        }

        @Override
        public InteractionResult interact(Player player, InteractionHand hand) {
            interactions++;
            lastHand = hand;
            sneakingOnUse = player.isShiftKeyDown();
            return hand == InteractionHand.MAIN_HAND ? mainResult : offResult;
        }

        @Override
        public InteractionResult interactAt(Player player, Vec3 point, InteractionHand hand) {
            partInteractions++;
            return hand == InteractionHand.MAIN_HAND ? mainPartResult : offPartResult;
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            if (source.getEntity() instanceof ServerPlayer attacker && amount > 0) {
                hits++;
                sneakingOnHit = attacker.isShiftKeyDown();
            }
            return false;
        }
    }

    private static MovementListener attacker(GameTestHelper test, MeleeTarget target, double distance) {
        var player = actor(test);
        player.absMoveTo(target.getX() + distance, target.getY() + 1.29 - player.getEyeHeight(), target.getZ() + 0.48, -90, 0);
        return new MovementListener(player);
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void interactWithArm(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var hand = InteractionHand.MAIN_HAND;
            var use = ServerboundInteractPacket.createInteractionPacket(target, false, hand);
            use.handle(listener);
            test.assertTrue(target.interactions == 0, "背对玩家时不能仅凭编号交互");
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.interactions == 0, "没有部位命中时不能用后续转向补交互");
            var hit = armPacket(listener, target, hand);
            hit.handle(listener);
            use.handle(listener);
            test.assertTrue(target.partInteractions == 1 && target.interactions == 1, "原版框外的手臂应可交互");
            ServerboundInteractPacket.createInteractionPacket(target, false, hand, new Vec3(0, 0.8, 0.48)).handle(listener);
            test.assertTrue(target.partInteractions == 1, "部件间的空隙不能作为交互点");
        }
        test.succeed();
    }

    private static ServerboundInteractPacket armPacket(MovementListener listener, MeleeTarget target, InteractionHand hand) {
        var eye = listener.player.getEyePosition();
        var point = PlayerBody.shape(target).clip(target.position(), eye, eye.add(-3, 0, 0));
        if (point == null) throw new GameTestAssertException("测试射线未命中手臂");
        return ServerboundInteractPacket.createInteractionPacket(target, false, hand, point.subtract(target.position()));
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void interactPacketOrder(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var hand = InteractionHand.MAIN_HAND;
            var hit = armPacket(listener, target, hand);
            var use = ServerboundInteractPacket.createInteractionPacket(target, false, hand);
            var turn = new ServerboundMovePlayerPacket.Rot(90, 0, false);
            turn.handle(listener);
            hit.handle(listener);
            use.handle(listener);
            test.assertTrue(target.partInteractions == 1 && target.interactions == 1, "转向先到，部位 PASS 后应立即普通交互");
            new ServerboundMovePlayerPacket.Rot(-90, 0, false).handle(listener);
            hit.handle(listener);
            use.handle(listener);
            test.assertTrue(target.partInteractions == 2 && target.interactions == 1, "转向晚到，确认朝向前只应结算部位交互");
            new ServerboundPlayerCommandPacket(listener.player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY).handle(listener);
            turn.handle(listener);
            test.assertTrue(target.interactions == 2 && target.lastHand == hand, "转向晚到丢失部位 PASS 后的普通交互");
            test.assertTrue(target.sneakingOnUse && listener.player.isShiftKeyDown(), "补交互不能回放旧潜行状态");
            turn.handle(listener);
            test.assertTrue(target.partInteractions == 2 && target.interactions == 2, "后续转向不能重放部位或普通交互");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void interactPacketLimits(GameTestHelper test) {
        var ground = floor(test);
        try (var target = new MeleeTarget(test, ground); var listener = attacker(test, target, 2.1)) {
            var player = listener.player;
            var hand = InteractionHand.OFF_HAND;
            var hit = armPacket(listener, target, hand);
            var use = ServerboundInteractPacket.createInteractionPacket(target, false, hand);
            var turn = new ServerboundMovePlayerPacket.Rot(90, 0, false);
            var away = new ServerboundMovePlayerPacket.Rot(-90, 0, false);
            ServerboundInteractPacket.createInteractionPacket(target, false, hand, new Vec3(0, 0.8, 0.48)).handle(listener);
            use.handle(listener);
            turn.handle(listener);
            test.assertTrue(target.partInteractions == 0 && target.interactions == 0, "无效部位不能触发普通交互补判");
            away.handle(listener);
            hit.handle(listener);
            ServerboundInteractPacket.createInteractionPacket(target, false, InteractionHand.MAIN_HAND).handle(listener);
            turn.handle(listener);
            test.assertTrue(target.interactions == 0, "不同手的部位包不能配对");
            away.handle(listener);
            hit.handle(listener);
            use.handle(listener);
            new ServerboundMovePlayerPacket.Rot(0, 0, false).handle(listener);
            turn.handle(listener);
            test.assertTrue(target.interactions == 0, "首次转向未命中不能继续等待");
            away.handle(listener);
            hit.handle(listener);
            use.handle(listener);
            player.setItemInHand(hand, Items.STICK.getDefaultInstance());
            turn.handle(listener);
            test.assertTrue(target.interactions == 0, "更换副手物品应取消待补交互");
            away.handle(listener);
            int beforeWall = target.partInteractions;
            hit.handle(listener);
            use.handle(listener);
            var wall = ground.offset(1, 2, 0);
            test.getLevel().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            turn.handle(listener);
            hit.handle(listener);
            use.handle(listener);
            test.assertTrue(target.interactions == 0 && target.partInteractions == beforeWall + 1, "两种包序都不得隔墙交互");
            test.getLevel().setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
            away.handle(listener);
            hit.handle(listener);
            use.handle(listener);
            var step = player.position().add(1.65, 0, 0);
            new ServerboundMovePlayerPacket.PosRot(step.x, step.y, step.z, 90, 0, false).handle(listener);
            test.assertTrue(target.interactions == 0, "转向时已越距，不能从旧眼位补交互");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void interactPacketExpires(GameTestHelper test) {
        var target = new MeleeTarget(test, floor(test));
        var listener = attacker(test, target, 2.1);
        var hand = InteractionHand.MAIN_HAND;
        armPacket(listener, target, hand).handle(listener);
        ServerboundInteractPacket.createInteractionPacket(target, false, hand).handle(listener);
        test.runAfterDelay(2, () -> {
            try (target; listener) {
                new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
                test.assertTrue(target.partInteractions == 1 && target.interactions == 0, "过期的普通交互不能补判");
                test.succeed();
            }
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void interactBothHands(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            target.mainResult = InteractionResult.PASS;
            useBothHands(listener, target);
            var step = listener.player.position().add(0, 0, 0.25);
            new ServerboundMovePlayerPacket.PosRot(step.x, step.y, step.z, 90, 0, false).handle(listener);
            test.assertTrue(target.partInteractions == 2 && target.interactions == 2 && target.lastHand == InteractionHand.OFF_HAND,
                    "主手 PASS 后应使用点击时的眼位依次补判副手部位和普通交互");
        }
        test.succeed();
    }

    private static void useBothHands(MovementListener listener, MeleeTarget target) {
        for (var hand : InteractionHand.values()) useEntity(listener, target, hand);
    }

    private static void useEntity(MovementListener listener, MeleeTarget target, InteractionHand hand) {
        armPacket(listener, target, hand).handle(listener);
        ServerboundInteractPacket.createInteractionPacket(target, false, hand).handle(listener);
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void entityBeforeOffHandItem(GameTestHelper test) {
        for (boolean earlyTurn : List.of(false, true)) {
            checkShield(test, earlyTurn, InteractionResult.SUCCESS, InteractionResult.PASS);
            checkShield(test, earlyTurn, InteractionResult.PASS, InteractionResult.CONSUME);
            checkShield(test, earlyTurn, InteractionResult.PASS, InteractionResult.PASS);
        }
        test.succeed();
    }

    private static void checkShield(GameTestHelper test, boolean earlyTurn, InteractionResult main, InteractionResult off) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var player = listener.player;
            var hand = InteractionHand.OFF_HAND;
            var turn = new ServerboundMovePlayerPacket.Rot(90, 0, false);
            target.mainResult = main;
            target.offResult = off;
            player.setItemInHand(hand, Items.SHIELD.getDefaultInstance());
            if (earlyTurn) turn.handle(listener);
            useBothHands(listener, target);
            new ServerboundUseItemPacket(hand, 1, 90, 0).handle(listener);
            if (!earlyTurn) {
                test.assertTrue(!player.isUsingItem(), "实体交互尚未结算，副手已举盾");
                turn.handle(listener);
            }
            int uses = main.consumesAction() ? 1 : 2;
            test.assertTrue(target.partInteractions == uses && target.interactions == uses, "物品包打乱双手实体交互顺序");
            boolean allowed = !main.consumesAction() && !off.consumesAction();
            test.assertTrue(player.isUsingItem() == allowed && (!allowed || player.getUsedItemHand() == hand),
                    "仅两手实体交互均未消费时才应举盾：" + main + "/" + off);
            player.stopUsingItem();
            turn.handle(listener);
            test.assertTrue(!player.isUsingItem(), "下一次转向不能重复使用物品");
            new ServerboundUseItemPacket(hand, 2, 90, 0).handle(listener);
            test.assertTrue(player.isUsingItem(), "已结算的点击不应阻止独立使用副手物品");
        }
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void mainItemBeforeOffHandEntity(GameTestHelper test) {
        var main = InteractionHand.MAIN_HAND;
        var off = InteractionHand.OFF_HAND;
        for (var item : List.of(Items.SHIELD, Items.STICK)) {
            try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
                var player = listener.player;
                player.setItemInHand(main, item.getDefaultInstance());
                target.mainResult = InteractionResult.PASS;
                useEntity(listener, target, main);
                new ServerboundUseItemPacket(main, 1, 90, 0).handle(listener);
                useEntity(listener, target, off);
                test.assertTrue(!player.isUsingItem() && target.partInteractions == 1, "主手普通交互未完成前不得抢跑");
                new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
                boolean shield = item == Items.SHIELD;
                int uses = shield ? 1 : 2;
                test.assertTrue(player.isUsingItem() == shield && target.partInteractions == uses && target.interactions == uses,
                        "主手物品的真实结果应决定是否执行副手实体交互：" + item);
            }
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingShieldChecksHand(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            queueShield(listener, target);
            listener.player.setItemInHand(InteractionHand.OFF_HAND, Items.SPYGLASS.getDefaultInstance());
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(!listener.player.isUsingItem() && target.interactions == 1, "换手持物后不应补用旧物品或新物品");
        }
        test.succeed();
    }

    private static void queueShield(MovementListener listener, MeleeTarget target) {
        listener.player.setItemInHand(InteractionHand.OFF_HAND, Items.SHIELD.getDefaultInstance());
        target.mainResult = target.offResult = InteractionResult.PASS;
        useBothHands(listener, target);
        new ServerboundUseItemPacket(InteractionHand.OFF_HAND, 1, 90, 0).handle(listener);
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingShieldCancelledOnTeleport(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var player = listener.player;
            queueShield(listener, target);
            listener.teleport(player.getX(), player.getY(), player.getZ(), 90, 0);
            listener.confirm(test, player.position(), 90, 0);
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(listener.handCorrection != null && !player.isUsingItem() && target.interactions == 0,
                    "传送应撤销预测，不能在新位置补判交互");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingShieldExpires(GameTestHelper test) {
        var target = new MeleeTarget(test, floor(test));
        var listener = attacker(test, target, 2.1);
        queueShield(listener, target);
        test.runAfterDelay(3, () -> {
            try (target; listener) {
                new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
                test.assertTrue(listener.handCorrection != null && !listener.player.isUsingItem() && target.interactions == 0,
                        "过期的物品预测应撤销，不能被后续转向触发");
                test.succeed();
            }
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void releaseBeforeTurn(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            queueShield(listener, target);
            new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN).handle(listener);
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.interactions == 2 && !listener.player.isUsingItem(), "松键应撤销待举盾操作，不应丢失先前的实体交互");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingItemChecksSlot(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var player = listener.player;
            var inventory = player.getInventory();
            inventory.selected = 2;
            inventory.setItem(2, Items.SHIELD.getDefaultInstance());
            inventory.setItem(3, Items.SHIELD.getDefaultInstance());
            target.mainResult = InteractionResult.PASS;
            useEntity(listener, target, InteractionHand.MAIN_HAND);
            new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 1, 90, 0).handle(listener);
            inventory.selected = 3;
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            var slot = listener.handCorrection;
            test.assertTrue(!player.isUsingItem() && slot != null && slot.getSlot() == 2, "切换到同种物品后应取消并同步原槽位");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingBucketKeepsClickEye(GameTestHelper test) {
        for (var hand : InteractionHand.values()) {
            checkPendingBucket(test, hand, false, 0);
            checkPendingBucket(test, hand, false, 0.08);
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingBucketLosesTarget(GameTestHelper test) {
        for (var hand : InteractionHand.values()) {
            checkPendingBucket(test, hand, true, 0);
            checkPendingBucket(test, hand, true, 0.08);
        }
        test.succeed();
    }

    private static void checkPendingBucket(GameTestHelper test, InteractionHand hand, boolean remove, double moveZ) {
        var ground = floor(test);
        var level = test.getLevel();
        var clicked = ground.offset(-2, 2, 0);
        var adjacent = clicked.south();
        level.setBlockAndUpdate(clicked, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(adjacent, Blocks.STONE.defaultBlockState());
        try (var target = new MeleeTarget(test, ground); var listener = attacker(test, target, 2.1)) {
            var player = listener.player;
            target.mainResult = target.offResult = InteractionResult.PASS;
            player.setItemInHand(hand, Items.WATER_BUCKET.getDefaultInstance());
            useEntity(listener, target, InteractionHand.MAIN_HAND);
            if (hand == InteractionHand.OFF_HAND) useEntity(listener, target, hand);
            new ServerboundUseItemPacket(hand, 1, 90, 0).handle(listener);
            test.assertTrue(target.interactions == 0 && level.getFluidState(clicked.east()).isEmpty(), "实体待判时不得先放水");
            if (remove) level.removeBlock(clicked, false);
            var step = player.position().add(0, 0, moveZ);
            if (moveZ == 0) new ServerboundMovePlayerPacket.Rot(89, 0, false).handle(listener);
            else new ServerboundMovePlayerPacket.PosRot(step.x, step.y, step.z, 89, 0, false).handle(listener);
            int expected = hand == InteractionHand.MAIN_HAND ? 1 : 2;
            test.assertTrue(target.interactions == expected && target.lastHand == hand, "物品应等待同手实体交互返回 PASS");
            test.assertTrue(player.position().distanceToSqr(step) < 1e-10 && player.getYRot() == 89 && player.yRotO == 89,
                    "物品补判不能覆盖已接受的移动和转向");
            test.assertTrue(Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE).getBlockPos().equals(adjacent)
                    && level.getFluidState(adjacent.east()).isEmpty(), "移动后视线应指向邻块，但不能改在邻块放水");
            test.assertTrue(level.getFluidState(clicked.east()).isSource() != remove, "应从点击时眼位复核水桶目标：" + hand);
            if (remove) {
                var slot = listener.handCorrection;
                int original = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : Inventory.SLOT_OFFHAND;
                test.assertTrue(slot != null && slot.getSlot() == original && slot.getItem().is(Items.WATER_BUCKET)
                        && player.getItemInHand(hand).is(Items.WATER_BUCKET), "原目标消失时应撤销水桶预测：" + hand);
            }
        } finally {
            level.setBlockAndUpdate(clicked.east(), Blocks.AIR.defaultBlockState());
        }
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingBucketExposedBlock(GameTestHelper test) {
        for (var hand : InteractionHand.values()) {
            checkBucketTargetChange(test, hand, Items.WATER_BUCKET, false);
            checkBucketTargetChange(test, hand, Items.WATER_BUCKET, true);
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingEmptyBucketExposedSource(GameTestHelper test) {
        for (var hand : InteractionHand.values()) checkBucketTargetChange(test, hand, Items.BUCKET, false);
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingEmptyBucketKeepsSource(GameTestHelper test) {
        var ground = floor(test);
        var level = test.getLevel();
        var source = ground.offset(-2, 2, 0);
        level.setBlockAndUpdate(source.west(), Blocks.STONE.defaultBlockState());
        try (var target = new MeleeTarget(test, ground); var listener = attacker(test, target, 1.85)) {
            var player = listener.player;
            var hand = InteractionHand.OFF_HAND;
            target.mainResult = target.offResult = InteractionResult.PASS;
            player.setItemInHand(hand, Items.BUCKET.getDefaultInstance());
            level.setBlockAndUpdate(source, Blocks.WATER.defaultBlockState());
            useBothHands(listener, target);
            new ServerboundUseItemPacket(hand, 1, 90, 0).handle(listener);
            test.assertTrue(level.getFluidState(source).isSource() && player.getOffhandItem().is(Items.BUCKET), "空桶不能提前取水");
            new ServerboundMovePlayerPacket.Rot(89, 0, false).handle(listener);
            test.assertTrue(target.interactions == 2 && level.getFluidState(source).isEmpty() && player.getOffhandItem().is(Items.WATER_BUCKET)
                    && listener.handCorrection == null, "空桶应按点击时的水源取水，不能将后方石块当作目标");
        }
        test.succeed();
    }

    private static void checkBucketTargetChange(GameTestHelper test, InteractionHand hand, Item item, boolean projected) {
        var ground = floor(test);
        var level = test.getLevel();
        var front = projected ? ground.offset(2, 4, 0) : ground.offset(-2, 2, 0);
        var rear = projected ? front.above() : front.west();
        var block = item == Items.BUCKET ? Blocks.WATER : Blocks.STONE;
        level.setBlockAndUpdate(front, block.defaultBlockState());
        level.setBlockAndUpdate(rear, block.defaultBlockState());
        try (var target = new MeleeTarget(test, ground); var listener = attacker(test, target, 1.85)) {
            var player = listener.player;
            player.getInventory().selected = 3;
            player.setItemInHand(hand, item.getDefaultInstance());
            target.mainResult = target.offResult = InteractionResult.PASS;
            useEntity(listener, target, InteractionHand.MAIN_HAND);
            if (hand == InteractionHand.OFF_HAND) useEntity(listener, target, hand);
            if (projected) {
                var ray = new InteractionRay(player.getEyePosition(), new Vec3(0, 1, 0));
                new InteractionRay.Input(true, 1, ray).remember(player);
            }
            new ServerboundUseItemPacket(hand, 1, 90, 0).handle(listener);
            level.setBlockAndUpdate(front, Blocks.AIR.defaultBlockState());
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.lastHand == hand && level.getBlockState(front).isAir() && level.getBlockState(rear).is(block),
                    "原命中消失后不得向后方方块放水或取水：" + hand);
            var correction = listener.handCorrection;
            int slot = hand == InteractionHand.MAIN_HAND ? 3 : Inventory.SLOT_OFFHAND;
            test.assertTrue(player.getItemInHand(hand).is(item) && correction != null && correction.getSlot() == slot
                    && correction.getItem().is(item), "目标改变应保留并同步原槽位的桶：" + hand);
            listener.handCorrection = null;
            new ServerboundUseItemPacket(hand, 2, 90, projected ? -90 : 0).handle(listener);
            test.assertTrue(listener.handCorrection == null && player.getItemInHand(hand).is(item == Items.BUCKET ? Items.WATER_BUCKET : Items.BUCKET),
                    "后方目标应可供下一次独立点击使用");
        } finally {
            level.setBlockAndUpdate(front, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(rear, Blocks.AIR.defaultBlockState());
        }
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingBucketChangedFace(GameTestHelper test) {
        var ground = floor(test);
        var level = test.getLevel();
        var pos = ground.offset(-2, 1, 0);
        var slab = Blocks.STONE_SLAB.defaultBlockState();
        level.setBlockAndUpdate(pos, slab.setValue(SlabBlock.TYPE, SlabType.DOUBLE));
        try (var target = new MeleeTarget(test, ground); var listener = attacker(test, target, 1.85)) {
            var player = listener.player;
            target.mainResult = InteractionResult.PASS;
            var hand = InteractionHand.MAIN_HAND;
            player.setItemInHand(hand, Items.WATER_BUCKET.getDefaultInstance());
            useEntity(listener, target, hand);
            new ServerboundUseItemPacket(hand, 1, 90, 12).handle(listener);
            var before = Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE);
            level.setBlockAndUpdate(pos, slab.setValue(SlabBlock.TYPE, SlabType.BOTTOM));
            var after = Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE);
            test.assertTrue(before.getBlockPos().equals(pos) && after.getBlockPos().equals(pos)
                    && before.getDirection() == Direction.EAST && after.getDirection() == Direction.UP, "对照应在同格从东面换至顶面");
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.interactions == 1 && listener.handCorrection != null && player.getMainHandItem().is(Items.WATER_BUCKET)
                    && level.getFluidState(pos).isEmpty() && level.getFluidState(pos.above()).isEmpty(), "同格换面后不得放水");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingBucketInitialMiss(GameTestHelper test) {
        var ground = floor(test);
        var level = test.getLevel();
        var ceiling = ground.offset(2, 4, 0);
        try (var target = new MeleeTarget(test, ground); var listener = attacker(test, target, 1.85)) {
            var player = listener.player;
            target.mainResult = InteractionResult.PASS;
            var hand = InteractionHand.MAIN_HAND;
            player.setItemInHand(hand, Items.WATER_BUCKET.getDefaultInstance());
            useEntity(listener, target, hand);
            new ServerboundUseItemPacket(hand, 1, 90, -90).handle(listener);
            test.assertTrue(Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE).getType() == HitResult.Type.MISS,
                    "点击时头顶应为空");
            level.setBlockAndUpdate(ceiling, Blocks.STONE.defaultBlockState());
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.interactions == 1 && listener.handCorrection != null && player.getMainHandItem().is(Items.WATER_BUCKET)
                    && level.getFluidState(ceiling.below()).isEmpty(), "原本未命中的水桶不能使用等待期间新出现的目标");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingThrowKeepsClickRotation(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var player = listener.player;
            var hand = InteractionHand.MAIN_HAND;
            target.mainResult = InteractionResult.PASS;
            player.setItemInHand(hand, Items.SNOWBALL.getDefaultInstance());
            useEntity(listener, target, hand);
            new ServerboundUseItemPacket(hand, 1, 0, -30).handle(listener);
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            var shots = test.getLevel().getEntitiesOfClass(Snowball.class, player.getBoundingBox().inflate(1), ball -> ball.getOwner() == player);
            test.assertTrue(target.interactions == 1 && shots.size() == 1, "普通交互 PASS 后应只投掷一次");
            var velocity = shots.getFirst().getDeltaMovement();
            shots.getFirst().discard();
            test.assertTrue(velocity.z > 1 && velocity.y > 0.5, "投掷方向应来自物品包，而非后到的转向：" + velocity);
            test.assertTrue(player.getYRot() == 90 && player.getXRot() == 0, "投掷后应保留移动包朝向");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void pendingItemKeepsProjectedRay(GameTestHelper test) {
        var ground = floor(test);
        var ceiling = ground.offset(2, 4, 0);
        var level = test.getLevel();
        for (boolean remove : List.of(true, false)) {
            try (var target = new MeleeTarget(test, ground); var listener = attacker(test, target, 2.1)) {
                var player = listener.player;
                var hand = InteractionHand.OFF_HAND;
                player.setItemInHand(hand, Items.WATER_BUCKET.getDefaultInstance());
                target.mainResult = target.offResult = InteractionResult.PASS;
                level.setBlockAndUpdate(ceiling, Blocks.STONE.defaultBlockState());
                useBothHands(listener, target);
                var ray = new InteractionRay(player.getEyePosition(), new Vec3(0, 1, 0));
                new InteractionRay.Input(true, 1, ray).remember(player);
                new ServerboundUseItemPacket(hand, 1, 90, 0).handle(listener);
                test.assertTrue(level.getFluidState(ceiling.below()).isEmpty(), "收到物品包时不能越过待判的实体交互放水");
                if (remove) level.removeBlock(ceiling, false);
                new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
                test.assertTrue(target.interactions == 2 && level.getFluidState(ceiling.below()).isSource() != remove,
                        "两手 PASS 后应按原补充射线复核放水目标");
                if (remove) {
                    var slot = listener.handCorrection;
                    test.assertTrue(slot != null && slot.getSlot() == Inventory.SLOT_OFFHAND && slot.getItem().is(Items.WATER_BUCKET),
                            "等待期间目标消失后未同步副手水桶");
                }
            }
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void mainInteractionStopsOffHand(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            useBothHands(listener, target);
            var turn = new ServerboundMovePlayerPacket.Rot(90, 0, false);
            turn.handle(listener);
            test.assertTrue(target.partInteractions == 1 && target.interactions == 1 && target.lastHand == InteractionHand.MAIN_HAND,
                    "主手普通交互成功后仍执行了副手：" + target.partInteractions + "/" + target.interactions);
            target.mainResult = InteractionResult.CONSUME;
            useBothHands(listener, target);
            test.assertTrue(target.partInteractions == 2 && target.interactions == 2 && target.lastHand == InteractionHand.MAIN_HAND,
                    "转向先到时，不挥手的消费结果也应阻止副手");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void partInteractionStopsFallback(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            target.mainPartResult = InteractionResult.SUCCESS;
            useBothHands(listener, target);
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.partInteractions == 1 && target.interactions == 0,
                    "主手部位成功后仍执行了回退：" + target.partInteractions + "/" + target.interactions);
            target.mainPartResult = InteractionResult.CONSUME_PARTIAL;
            useBothHands(listener, target);
            test.assertTrue(target.partInteractions == 2 && target.interactions == 0, "主手部位消费后不应立即回退");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void offHandPartStopsFallback(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            target.mainResult = InteractionResult.PASS;
            target.offPartResult = InteractionResult.CONSUME;
            useBothHands(listener, target);
            test.assertTrue(target.partInteractions == 1 && target.interactions == 0, "主手等待转向时副手不能抢先执行");
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.partInteractions == 2 && target.interactions == 1 && target.lastHand == InteractionHand.MAIN_HAND,
                    "副手部位消费后不应再补普通交互");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void turnBetweenHands(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var main = InteractionHand.MAIN_HAND;
            var off = InteractionHand.OFF_HAND;
            armPacket(listener, target, main).handle(listener);
            ServerboundInteractPacket.createInteractionPacket(target, false, main).handle(listener);
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            armPacket(listener, target, off).handle(listener);
            ServerboundInteractPacket.createInteractionPacket(target, false, off).handle(listener);
            test.assertTrue(target.partInteractions == 1 && target.interactions == 1 && target.lastHand == main,
                    "转向夹在两手之间时，主手补判的消费结果丢失");
            target.mainResult = InteractionResult.PASS;
            useBothHands(listener, target);
            test.assertTrue(target.partInteractions == 3 && target.interactions == 3 && target.lastHand == off,
                    "上一次的消费不能影响下一次主手 PASS 后的回退");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void sweepHitsArm(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test).north())) {
            var attacker = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "sweep-test")) {
                @Override
                public float getAttackStrengthScale(float adjustTicks) { return 1; }
            };
            attacker.setPos(target.position().add(1.5, 0, 1.75));
            attacker.setOnGround(true);
            attacker.setSpeed(0.1f);
            var sword = Items.IRON_SWORD.getDefaultInstance();
            attacker.setItemInHand(InteractionHand.MAIN_HAND, sword);
            var mob = new Zombie(test.getLevel());
            mob.setPos(target.position().add(0, 0, 1.75));
            var range = sword.getSweepHitBox(attacker, mob);
            test.assertTrue(!range.intersects(target.getBoundingBox()) && PlayerContacts.touches(target, range), "横扫用例应仅覆盖手臂");
            attacker.attack(mob);
            test.assertTrue(target.hits == 1, "横扫未命中原版框外的手臂");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleePacketOrder(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var attack = ServerboundInteractPacket.createAttackPacket(target, false);
            var turn = new ServerboundMovePlayerPacket.Rot(90, 0, false);
            turn.handle(listener);
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "先转向应立即命中伸出的手臂");
            new ServerboundMovePlayerPacket.Rot(-90, 0, false).handle(listener);
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "没有对应转向不能凭目标编号命中");
            turn.handle(listener);
            test.assertTrue(target.hits == 2, "先攻击、后转向也应命中同一手臂");
            turn.handle(listener);
            test.assertTrue(target.hits == 2, "后续转向不能重复结算");
            new ServerboundMovePlayerPacket.Rot(-90, 0, false).handle(listener);
            attack.handle(listener);
            var step = listener.player.position().add(0, 0, 0.25);
            new ServerboundMovePlayerPacket.PosRot(step.x, step.y, step.z, 90, 0, false).handle(listener);
            test.assertTrue(target.hits == 3 && PlayerContacts.aimedPoint(listener.player, target, listener.player.getEyePosition()) == null,
                    "同包侧移与转向应使用点击时的眼位，不应改从侧移后瞄准");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedInput(GameTestHelper test) {
        var player = actor(test);
        var ground = floor(test);
        place(player, ground);
        var eye = player.getEyePosition();
        var down = new Vec3(0, -1, 0);
        var input = new InteractionRay.Input(true, 7, new InteractionRay(eye, down));
        input.remember(player);
        test.assertTrue(InteractionRay.take(player, false, 7) == null, "物品视线不能用于攻击");
        input.remember(player);
        test.assertTrue(InteractionRay.take(player, true, 8) == null, "物品预测序号不匹配");
        for (var invalid : new InteractionRay[]{new InteractionRay(eye, Vec3.ZERO), new InteractionRay(eye, down.scale(2)),
                new InteractionRay(eye.add(Double.NaN, 0, 0), down), new InteractionRay(eye.add(3, 0, 0), down)}) {
            new InteractionRay.Input(true, 7, invalid).remember(player);
            test.assertTrue(InteractionRay.take(player, true, 7) == null, "无效射线被接受");
        }
        input.remember(player);
        var ray = InteractionRay.take(player, true, 7);
        if (ray == null) {
            test.fail("物品射线丢失");
            return;
        }
        var hit = ray.useItem(player, () -> Item.getPlayerPOVHitResult(player.level(), player, ClipContext.Fluid.NONE), null);
        test.assertTrue(hit.getBlockPos().equals(ground) && InteractionRay.itemHit(player, ClipContext.Fluid.NONE) == null,
                "物品没有从准星重新拾取或使用后泄漏射线");
        input.remember(player);
        test.runAfterDelay(2, () -> {
            test.assertTrue(InteractionRay.take(player, true, 7) == null, "过期输入不可复用");
            test.succeed();
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedBucket(GameTestHelper test) {
        var player = actor(test);
        var ground = floor(test);
        place(player, ground);
        var level = test.getLevel();
        var vanilla = ground.south().above(2);
        var projected = ground.east().above();
        var eye = player.getEyePosition();
        var target = Vec3.atBottomCenterOf(projected);
        var outside = eye.add(2.5, 0, 0);
        var rejected = new InteractionRay(outside, target.subtract(outside).normalize());
        var valid = new InteractionRay(eye, target.subtract(eye).normalize());
        try (var listener = new MovementListener(player)) {
            player.setItemInHand(InteractionHand.MAIN_HAND, Items.WATER_BUCKET.getDefaultInstance());
            var predicted = rejected.useItem(player, () -> Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE),
                    () -> new InteractionRay.Input(true, 1, rejected).remember(player));
            test.assertTrue(predicted.getType() == HitResult.Type.BLOCK && predicted.getDirection() == Direction.UP
                    && predicted.getBlockPos().equals(projected.below()), "偏移眼位应预测在身侧放水");
            new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 1, 0, 0).handle(listener);
            test.assertTrue(level.getFluidState(vanilla).isEmpty() && level.getFluidState(projected).isEmpty()
                    && player.getMainHandItem().is(Items.WATER_BUCKET), "拒收补充射线后不能改在原版目标放水或消耗物品");
            player.noPhysics = true;
            new InteractionRay.Input(true, 2, valid).remember(player);
            player.noPhysics = false;
            new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 2, 0, 0).handle(listener);
            test.assertTrue(level.getFluidState(vanilla).isEmpty() && level.getFluidState(projected).isEmpty(),
                    "收包时不可用的射线不能在恢复后按原版结算");
            player.setItemInHand(InteractionHand.OFF_HAND, Items.WATER_BUCKET.getDefaultInstance());
            new InteractionRay.Input(true, 3, valid).remember(player);
            player.removeData(SCCAttachments.BODY);
            new ServerboundUseItemPacket(InteractionHand.OFF_HAND, 3, 0, 0).handle(listener);
            var correction = listener.handCorrection;
            test.assertTrue(correction != null && correction.getSlot() == Inventory.SLOT_OFFHAND && correction.getItem().is(Items.WATER_BUCKET)
                    && level.getFluidState(vanilla).isEmpty() && level.getFluidState(projected).isEmpty(), "快照失效后应拒收并校正副手物品");
            new InteractionRay.Input(true, 4, valid).remember(player);
            new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 4, 0, 0).handle(listener);
            test.assertTrue(level.getFluidState(projected).isSource() && level.getFluidState(vanilla).isEmpty(),
                    "合法补充射线应只在身侧放水");
            player.setItemInHand(InteractionHand.MAIN_HAND, Items.WATER_BUCKET.getDefaultInstance());
            new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 5, 0, 0).handle(listener);
            test.assertTrue(level.getFluidState(vanilla).isSource(), "没有补充射线的下一次使用仍走原版");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedBucketLostTargetMainHand(GameTestHelper test) {
        checkLostBucketTarget(test, InteractionHand.MAIN_HAND);
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedBucketLostTargetOffHand(GameTestHelper test) {
        checkLostBucketTarget(test, InteractionHand.OFF_HAND);
    }

    private static void checkLostBucketTarget(GameTestHelper test, InteractionHand hand) {
        var player = actor(test);
        var ground = floor(test);
        place(player, ground);
        var level = test.getLevel();
        var target = ground.above(4);
        var vanilla = ground.south().above(2);
        var ray = new InteractionRay(player.getEyePosition(), new Vec3(0, 1, 0));
        try (var listener = new MovementListener(player)) {
            player.getInventory().selected = 4;
            player.setItemInHand(hand, Items.WATER_BUCKET.getDefaultInstance());
            level.setBlockAndUpdate(target, Blocks.STONE.defaultBlockState());
            var predicted = ray.useItem(player, () -> Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE),
                    () -> new InteractionRay.Input(true, 1, ray).remember(player));
            test.assertTrue(predicted.getType() == HitResult.Type.BLOCK && predicted.getBlockPos().equals(target)
                    && predicted.getDirection() == Direction.DOWN, "水桶应先预测命中头顶方块的底面");

            level.removeBlock(target, false);
            new ServerboundUseItemPacket(hand, 1, 0, 0).handle(listener);
            test.assertTrue(level.getFluidState(target.below()).isEmpty() && level.getFluidState(vanilla).isEmpty()
                    && player.getItemInHand(hand).is(Items.WATER_BUCKET), "目标消失后不能放水或消耗水桶");
            var correction = listener.handCorrection;
            int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : Inventory.SLOT_OFFHAND;
            test.assertTrue(correction != null && correction.getSlot() == slot && correction.getItem().is(Items.WATER_BUCKET),
                    "补充射线有效但目标消失后应校正水桶：" + hand);

            listener.handCorrection = null;
            new ServerboundUseItemPacket(hand, 2, 0, -90).handle(listener);
            test.assertTrue(listener.handCorrection == null && player.getItemInHand(hand).is(Items.WATER_BUCKET),
                    "无补充射线时朝天空使用水桶不应额外校正");

            level.setBlockAndUpdate(target, Blocks.STONE.defaultBlockState());
            new InteractionRay.Input(true, 3, ray).remember(player);
            new ServerboundUseItemPacket(hand, 3, 0, 0).handle(listener);
            test.assertTrue(listener.handCorrection == null && level.getFluidState(target.below()).isSource()
                    && level.getFluidState(vanilla).isEmpty(), "恢复目标后同一射线应正常放水且不额外校正");
        }
        test.succeed();
    }

    private static BlockHitResult useRay(ServerPlayer player, Vec3 origin, Vec3 direction, ClipContext.Fluid fluid) {
        var ray = new InteractionRay(origin, direction.normalize());
        new InteractionRay.Input(true, 9, ray).remember(player);
        var input = Objects.requireNonNull(InteractionRay.take(player, true, 9), "测试眼位应通过包校验");
        return input.useItem(player, () -> Item.getPlayerPOVHitResult(player.level(), player, fluid), null);
    }

    private static BlockHitResult outline(ServerPlayer player, Vec3 from, Vec3 to) {
        return player.level().clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedItemFace(GameTestHelper test) {
        var player = actor(test);
        var ground = floor(test);
        place(player, ground);
        var eye = player.getEyePosition();
        var block = ground.south().above(2);
        test.getLevel().setBlockAndUpdate(block, Blocks.STONE.defaultBlockState());
        var origin = eye.add(0.9, 0, 0);
        var front = useRay(player, origin, new Vec3(-0.65, 0, 0.5), ClipContext.Fluid.NONE);
        test.assertTrue(front.getType() == HitResult.Type.BLOCK && front.getBlockPos().equals(block)
                && front.getDirection() == Direction.NORTH && front.getLocation().closerThan(eye.add(0.25, 0, 0.5), 1e-6),
                "偏移眼位仍可命中可见的正面");
        var side = useRay(player, origin, new Vec3(-0.4, 0, 1), ClipContext.Fluid.NONE);
        test.assertTrue(side.getType() == HitResult.Type.MISS, "正面遮挡的同格侧面不能用于放桶");
        var edgeOrigin = eye.add(1, 0, 0.5);
        var west = new Vec3(-1, 0, 0);
        var eastFace = outline(player, edgeOrigin, edgeOrigin.add(west));
        var northFace = outline(player, eye, eye.add(1, 0, 1));
        test.assertTrue(eastFace.getBlockPos().equals(block) && northFace.getBlockPos().equals(block)
                && eastFace.getDirection() == Direction.EAST && northFace.getDirection() == Direction.NORTH
                && eastFace.getLocation().closerThan(northFace.getLocation(), 1e-6), "棱边应有同点异面的两个命中");
        var edge = useRay(player, edgeOrigin, west, ClipContext.Fluid.NONE);
        test.assertTrue(edge.getType() == HitResult.Type.MISS, "同一棱边的相同交点也不能更换命中面");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedItemPoint(GameTestHelper test) {
        var player = actor(test);
        var ground = floor(test);
        place(player, ground);
        var step = ground.south().above();
        var level = test.getLevel();
        level.setBlockAndUpdate(step, Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
        var eye = player.getEyePosition();
        var over = eye.add(0, 0, 1.15);
        var down = new Vec3(0, -1, 0);
        var low = outline(player, over, over.add(down.scale(2)));
        var high = outline(player, eye, low.getLocation());
        test.assertTrue(low.getBlockPos().equals(step) && high.getBlockPos().equals(step)
                && low.getDirection() == Direction.UP && high.getDirection() == Direction.UP
                && high.getLocation().y - low.getLocation().y > 0.49, "楼梯应有同格同面、深度不同的两个交点");
        test.assertTrue(useRay(player, over, down, ClipContext.Fluid.NONE).getType() == HitResult.Type.MISS,
                "不能穿过上级台阶拾取下级台阶");
        level.setBlockAndUpdate(step, Blocks.WATER.defaultBlockState());
        var water = useRay(player, over, down, ClipContext.Fluid.SOURCE_ONLY);
        var floor = useRay(player, over, down, ClipContext.Fluid.NONE);
        test.assertTrue(water.getType() == HitResult.Type.BLOCK && water.getBlockPos().equals(step) && water.getDirection() == Direction.UP
                && floor.getType() == HitResult.Type.BLOCK && floor.getBlockPos().equals(step.below()), "复核须沿用物品的流体模式");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedMelee(GameTestHelper test) {
        var ground = floor(test);
        try (var target = new MeleeTarget(test, ground); var listener = attacker(test, target, 2.1)) {
            var player = listener.player;
            var eye = player.getEyePosition();
            var attack = ServerboundInteractPacket.createAttackPacket(target, false);
            var ray = new InteractionRay(eye.add(0, 0.2, 0), new Vec3(-2.1, -0.2, 0).normalize());
            var input = new InteractionRay.Input(false, target.getId(), ray);
            input.remember(player);
            attack.handle(listener);
            test.assertTrue(target.hits == 1 && player.getYRot() == -90 && player.getXRot() == 0,
                    "头部视线应能命中旋转手臂，不能回写角色朝向");
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "点击射线只能消费一次");
            new InteractionRay.Input(false, target.getId(), new InteractionRay(eye.add(0, 1, 0), new Vec3(-1, 0, 0))).remember(player);
            attack.handle(listener);
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.hits == 1, "准星未命中时不能再用角色转向补判");
            test.getLevel().setBlockAndUpdate(ground.offset(1, 2, 0), Blocks.STONE.defaultBlockState());
            input.remember(player);
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "模型眼位不能隔墙命中");
            test.getLevel().removeBlock(ground.offset(1, 2, 0), false);
        }
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 3.75)) {
            var player = listener.player;
            var near = new InteractionRay(player.getEyePosition().add(-1, 0, 0), new Vec3(-1, 0, 0));
            new InteractionRay.Input(false, target.getId(), near).remember(player);
            ServerboundInteractPacket.createAttackPacket(target, false).handle(listener);
            test.assertTrue(target.hits == 0, "前探的眼位不能增加服务器攻击距离");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleeTurnsAboveSlab(GameTestHelper test) {
        var ground = floor(test);
        var player = actor(test);
        test.getLevel().setBlockAndUpdate(ground.east(2), Blocks.STONE.defaultBlockState());
        place(player, ground.east(2));
        test.getLevel().setBlockAndUpdate(ground.offset(1, 2, 0), Blocks.STONE_SLAB.defaultBlockState());
        try (var target = new MeleeTarget(test, ground); var listener = new MovementListener(player)) {
            var attack = ServerboundInteractPacket.createAttackPacket(target, false);
            var blocked = new ServerboundMovePlayerPacket.Rot(90, 15, true);
            var clear = new ServerboundMovePlayerPacket.Rot(90, 0, true);
            blocked.handle(listener);
            test.assertTrue(PlayerContacts.aimedPoint(player, target, player.getEyePosition()) != null
                    && !PlayerContacts.canAttack(player, target), "旧射线应与目标相交，但被半砖挡住");
            attack.handle(listener);
            new ServerboundMovePlayerPacket.Rot(90, 12, true).handle(listener);
            clear.handle(listener);
            test.assertTrue(target.hits == 0, "首次转向仍有遮挡时不能穿过半砖或继续等待");
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "先抬头再攻击应立即命中半砖上方的头部");
            blocked.handle(listener);
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "旧射线不能隔着半砖命中");
            clear.handle(listener);
            test.assertTrue(target.hits == 2, "先攻击再抬头也应命中同一目标的头部");
            clear.handle(listener);
            test.assertTrue(target.hits == 2, "后续转向不得重复结算");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleePreservesSneakOnHit(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            ServerboundInteractPacket.createAttackPacket(target, false).handle(listener);
            new ServerboundPlayerCommandPacket(listener.player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY).handle(listener);
            test.assertTrue(listener.player.isShiftKeyDown() && target.hits == 0, "转向前应已按下潜行且尚未命中");
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.hits == 1 && target.sneakingOnHit && listener.player.isShiftKeyDown(),
                    "补判命中时和命中后都应保留新按下的潜行");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleePreservesSneakReleaseOnMiss(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            ServerboundInteractPacket.createAttackPacket(target, true).handle(listener);
            test.assertTrue(listener.player.isShiftKeyDown(), "初次交互应读取包内潜行状态");
            new ServerboundPlayerCommandPacket(listener.player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY).handle(listener);
            test.assertFalse(listener.player.isShiftKeyDown(), "转向前应已松开潜行");
            new ServerboundMovePlayerPacket.Rot(0, 0, false).handle(listener);
            test.assertTrue(target.hits == 0 && !listener.player.isShiftKeyDown(), "补判未命中时不得恢复点击时的潜行");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleeWhileRiding(GameTestHelper test) {
        var level = test.getLevel();
        var ground = floor(test);
        var rider = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "melee-rider"),
                ClientInformation.createDefault());
        var start = Vec3.atBottomCenterOf(ground.above()).add(2.1, 0, 0);
        var cart = new Minecart(level, start.x, start.y, start.z);
        rider.absMoveTo(start.x, start.y, start.z, -90, 0);
        try (var target = new MeleeTarget(test, ground); var listener = new MovementListener(rider)) {
            test.assertTrue(rider.startRiding(cart, true), "应能乘坐矿车");
            var seat = rider.position();
            listener.confirm(test, seat, rider.getYRot(), rider.getXRot());
            float pitch = (float) Math.toDegrees(Math.atan2(rider.getEyeY() - target.getEyeY(), 2.1));
            var attack = ServerboundInteractPacket.createAttackPacket(target, false);
            var turn = new ServerboundMovePlayerPacket.Rot(90, pitch, false);
            attack.handle(listener);
            test.assertTrue(target.hits == 0, "骑乘时不能仅凭目标编号命中");
            turn.handle(listener);
            test.assertTrue(rider.isPassenger() && rider.position().equals(seat) && rider.getYRot() == 90, "骑乘应只接受转向");
            test.assertTrue(target.hits == 1, "骑乘时先攻击后转向应补判一次");
            turn.handle(listener);
            test.assertTrue(target.hits == 1, "后续骑乘转向不得重复结算");
            attack.handle(listener);
            test.assertTrue(target.hits == 2, "骑乘时先转向后攻击应立即结算");
            new ServerboundMovePlayerPacket.Rot(-90, 0, false).handle(listener);
            attack.handle(listener);
            new ServerboundMovePlayerPacket.StatusOnly(false).handle(listener);
            turn.handle(listener);
            test.assertTrue(target.hits == 2, "骑乘时不含转向的移动也应消耗等待机会");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleePacketExpires(GameTestHelper test) {
        var target = new MeleeTarget(test, floor(test));
        var listener = attacker(test, target, 2.1);
        ServerboundInteractPacket.createAttackPacket(target, false).handle(listener);
        test.runAfterDelay(2, () -> {
            try (target; listener) {
                new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
                test.assertTrue(target.hits == 0, "过期攻击不能由后续转向补命中");
                test.succeed();
            }
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleePacketLimits(GameTestHelper test) {
        var ground = floor(test);
        try (var target = new MeleeTarget(test, ground)) {
            var attack = ServerboundInteractPacket.createAttackPacket(target, false);
            var turn = new ServerboundMovePlayerPacket.Rot(90, 0, false);
            try (var listener = attacker(test, target, 3.75)) {
                test.assertTrue(listener.player.canInteractWithEntity(PlayerContacts.searchBox(target), 1), "越距用例应通过原版粗筛");
                attack.handle(listener);
                turn.handle(listener);
                attack.handle(listener);
                test.assertTrue(target.hits == 0, "两种包序均不得越距命中");
            }
            try (var listener = attacker(test, target, 2.1)) {
                attack.handle(listener);
                listener.player.setItemInHand(InteractionHand.MAIN_HAND, Items.STICK.getDefaultInstance());
                turn.handle(listener);
                test.assertTrue(target.hits == 0, "等待转向时更换主手物品应取消攻击");
            }
            try (var listener = attacker(test, target, 2.1)) {
                attack.handle(listener);
                var away = listener.player.position().add(1.65, 0, 0);
                new ServerboundMovePlayerPacket.PosRot(away.x, away.y, away.z, 90, 0, false).handle(listener);
                test.assertTrue(target.hits == 0, "转向时已移出攻击距离，不能用旧眼位越距命中");
            }
            try (var listener = attacker(test, target, 2.1)) {
                attack.handle(listener);
                new ServerboundMovePlayerPacket.Rot(0, 0, false).handle(listener);
                turn.handle(listener);
                test.assertTrue(target.hits == 0, "首个转向仍未命中时，不得继续等待");
                new ServerboundMovePlayerPacket.Rot(-90, 0, false).handle(listener);
                test.getLevel().setBlockAndUpdate(ground.offset(1, 2, 0), Blocks.STONE.defaultBlockState());
                attack.handle(listener);
                turn.handle(listener);
                attack.handle(listener);
                test.assertTrue(target.hits == 0, "两种包序均不得隔墙命中");
            }
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleeAndBodyContact(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "push-test")) {
            void pushNearby() { pushEntities(); }
        };
        var ground = floor(test);
        var start = place(player, ground);
        var other = actor(test);
        other.setPos(start.add(0, 0, 0.7));
        var source = actor(test);
        source.absMoveTo(start.x + 2.1, start.y + 1.29 - source.getEyeHeight(), start.z + 0.48, 90, 0);
        test.assertTrue(!player.getBoundingBox().intersects(other.getBoundingBox()), "测试原框不应相交");
        test.assertTrue(!PlayerContacts.touching(player, other), "站立时不应隔空接触");
        test.assertTrue(!CommonHooks.onPlayerAttackTarget(source, player), "近战空挥不应命中");
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        test.getLevel().addNewPlayer(other);
        try {
            player.pushNearby();
            test.assertTrue(other.getDeltaMovement().z > 0, "原框外的手部未实际推开玩家");
        } finally {
            test.getLevel().removePlayerImmediately(other, Entity.RemovalReason.DISCARDED);
        }
        test.assertTrue(CommonHooks.onPlayerAttackTarget(source, player), "近战未命中伸出的手臂");
        test.getLevel().setBlockAndUpdate(ground.offset(1, 2, 0), Blocks.STONE.defaultBlockState());
        test.assertTrue(!CommonHooks.onPlayerAttackTarget(source, player), "近战不应隔墙命中手臂");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void lyingPlayer(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(ARM, SCCore.id("am_stand_to_lying"), 20);
        test.runAfterDelay(6, () -> {
            var eye = start.add(0, 1.6, -1);
            var end = eye.add(0, 0, 2);
            var source = actor(test);
            test.getLevel().addNewPlayer(player);
            try {
                var hit = ProjectileUtil.getEntityHitResult(test.getLevel(), source, eye, end, new AABB(eye, end).inflate(1), e -> e == player);
                test.assertTrue(hit == null && PlayerBody.shape(player).bounds().maxY < 1, "躺倒后仍命中站立位置");
                test.succeed();
            } finally {
                test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            }
        });
    }
}
