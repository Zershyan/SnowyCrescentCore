# SnowyCrescentCore


### Project Introduction

#### 1.Capability Tool

- You can register a capability with very little code. And It will auto sync to client.
- **Supports for players and other entities**

#### 2. 玩家动画组件（1.21.1）

在资源包 `assets/<namespace>/sccore/animations/<path>.json` 定义动作 `<namespace>:<path>`。客户端可在模组总线的 `RegisterAnimationsEvent` 中用 `AnimationClip.builder(duration)` 注册同样的轨道，重载时资源包优先。服务端和各客户端应使用相同的动作 ID；服务端不下发关键帧。未安装其他动画模组即可播放。可选适配 `lhx28/YetAnotherYesSteveModel` 的 `1.21.1` 发行版，不要求下游使用其骨骼名称。

```json
{
  "format_version": 1,
  "duration": 20,
  "loop_from": 0,
  "joints": {"right_forearm": {"pitch": [[0, 0], [10, -90, "quad_in_out"], [20, 0]]}}
}
```

- `root` 以髋部为中心作用于全身，`waist`、`chest`、`head` 为腰、胸、头。左右关节用 `left_` / `right_` 加 `arm`、`forearm`、`hand`、`leg`、`shin`、`foot`。
- `x/y/z` 为局部像素偏移，方向为玩家左、下、后；`pitch/yaw/roll` 为绕 X/Y/Z 的角度。每个通道按 tick 严格递增，元组为 `[tick, 值, 可选的入段缓动]`，支持 `linear`（默认）、`step` 和 `quad_in_out`。未写通道保留基础动作。不写 `loop_from` 时播到末帧后保持，直到播放期结束。
- `joints.head` 可在 `pitch`（XRot）和 `yaw`（相对身体的 YRot）之外分别添加 `pitch_min` / `pitch_max`、`yaw_min` / `yaw_max` 关键帧。它们限制的是**相对当前动画角度的额外转动**，不是世界朝向。例如 `"pitch":[[0,5]],"pitch_min":[[0,-10]],"pitch_max":[[0,25]]` 允许头部在 −5° 至 30° 间转动。下限不大于零，上限不小于零，俯仰范围不超过 ±90°，偏航不超过 ±180°。限位须有对应的旋转轨；省略的一侧为零。满权重时只写旋转轨会锁定该轴，未写旋转轨的轴保持自由。

```java
var animations = SCCoreApi.animations(player);
var layer = ResourceLocation.fromNamespaceAndPath("example", "gesture");
animations.play(layer, SCCore.id("waltz_lady"), 200, 10, 1.0f, 1.0f);
// 需要提前结束时调用 animations.stop(layer)，清空本端全部层用 animations.clear()。
```

播放参数依次为图层、动作 ID、持续游戏 tick（`-1` 常驻）、优先级、速率、权重。服务端写入会同步给玩家和追踪者；客户端只能写本地层。同名层服务端优先，不同层按优先级再按层 ID 升序混合，CG 最后覆盖。每端每名玩家最多 16 层。单个 JSON 不超过 512 KiB、8192 个关键帧，时长为 1–72000 tick。

开发环境开启示例后用 `/scc_animation @s stretch` 验证关节，用 `/scc_animation @s stop` 停止。`animationTest` 运行离线回归；`runClient2 -PsccoreWithYsm` 启用指定的 YSM 3.0 移植版，不加该参数时默认使用原版。不支持 YSM 2.x。

##### 绑定玩家移动与第三人称镜头

`movement`（真实位移）和 `camera`（本人运镜）都是可选轨道，和 `joints` 共用时间轴、缓动及播放速率。没有控制轨的动作不限制移动或切换视角。不要用 `root` 的像素偏移代替真实移动。

例如让玩家在 40 tick 内向前走 3 格，镜头从后方移到右侧并拉近：

```json
{
  "format_version": 1,
  "duration": 40,
  "movement": {"z": [[0, 0], [40, 3, "quad_in_out"]]},
  "camera": {
    "x": [[0, 0], [40, -3, "quad_in_out"]],
    "y": [[0, 1.6], [40, 2.2]],
    "z": [[0, -4], [40, -1]],
    "fov": [[0, 70], [40, 55]]
  },
  "joints": {"right_arm": {"pitch": [[0, 0], [20, -70], [40, 0]]}}
}
```

把这份 JSON 分别放到服务端 `data/example/sccore/animations/stride.json` 和客户端 `assets/example/sccore/animations/stride.json`。也可拆开：服务端只留 `movement`，客户端只留 `joints` 和 `camera`，两端保留相同的版本、时长和循环起点。服务端数据包重载用 `/reload`，客户端资源重载用 F3+T。服务端调用：

```java
var animations = SCCoreApi.animations(player);
var layer = ResourceLocation.parse("example:action");
animations.play(layer, ResourceLocation.parse("example:stride"), 40);
```

- **移动**：`x/y/z` 分别向左、向上、向前，单位为方块，按动作开始时的水平朝向计算。每条位移曲线从 `[0, 0]` 开始，值为累计位移；`yaw` 为相对转角（度），不会改变路径坐标系。`"movement":{"z":[[0,0]]}` 可原地定身。播放期间锁定自主移动和转向，保留方块碰撞；碰壁后不补走被挡的距离。每 tick 位移超过 4 格、越界或进入未加载区块时中止。只有服务端可驱动实体，本地播放不会移动玩家。
- **镜头**：只接管动作本人的主相机，随玩家当前位置和水平朝向运动。`x/y/z` 从脚底算起，方向同上，默认 `[0, 眼高, -4]`，各轴范围 ±32 格。默认看向眼高的 70% 处，可分别指定 `yaw`（相对玩家）、`pitch`（向下为正，±90°）、`roll` 和 `fov`（1–170°，省略时沿用游戏设置）。镜头遇遮挡会缩近；播放期间暂停鼠标转向和 F5 切换，不改动原视角设置。
- **播放控制**：每类控制轨独立选取排序最后的非零权重层，不混合位移或镜头。位移循环累计每圈净变化，镜头循环回到 `loop_from`。非循环动作到达末帧后仍占用控制权，直到播放期满、同层替换、`stop(layer)` 或 `clear()`；`-1` 需主动结束。结束保留实际落点并恢复视角。遇到外部传送、换维、死亡或 CG 接管时中断移动动作。CG 和预览的镜头优先于动作镜头。
- **Java 注册**：用 `AnimationClip.builder(duration).movement(MovementChannel.Z, 0, 0).movement(MovementChannel.Z, 40, 3).camera(CameraChannel.Z, 0, -4).build()` 构造（枚举在 `AnimationClip` 内）。服务端在游戏总线 `RegisterAnimationMovementsEvent` 注册位移，客户端在模组总线 `RegisterAnimationsEvent` 注册镜头和关节；两端均调用 `event.register(id, clip)`。开发环境开启示例后，使用权限等级 2 的命令 `/scc_animation @s stride` 可体验 60 tick 的前进、转身和运镜，可用 `/scc_animation @s stop` 提前停止。

##### 查询骨骼与绘制独立挂饰（仅客户端）

使用 `io.zershyan.sccore.api.animation.client` 下的类型即可，不用依赖 YSM，也不用注册 `RenderLayer`。`SCCoreApi.playerPose(player)` 返回本帧实际绘出的姿态，包含原生动作、SCCore 图层、父骨骼和模型缩放。没有播放 SCCore 动作时也可以查询。

```java
// 在 RenderPlayerPoseEvent 或世界渲染的 AFTER_ENTITIES 阶段查询。
Optional<Vec3> neck = SCCoreApi.playerPose(player)
        .flatMap(pose -> pose.bone("Neck"))
        .map(BoneTransform::position);
```

- `pose.boneNames()` 列出可用的实际名称，`bone(name)` 区分大小写。`Neck` 不是保留名；原版没有这根骨骼，其他模型也未必有。`pose.joint(AnimationClip.Joint.HEAD)` 查询跨模型的头部支点，不等同于 `Neck`。原版的肘、腕、膝、脚等分段关节用 `joint` 查询。
- `position()` 是双精度世界坐标。`point(local)` 变换一个点，`direction(local)` 保留旋转及缩放但不平移；`matrix()` 和 `relativeTo(origin)` 分别返回世界矩阵和相对矩阵的副本。挂点局部坐标沿用原版模型轴：**左、下、后**，长度用方块；`offsetPixels` 用模型像素，16 像素为 1 个局部方块。`transform` 右乘局部矩阵，可以一次指定偏移、旋转和缩放。

在客户端游戏总线监听 `RenderPlayerPoseEvent`，`event.render` 会传入已经对齐挂点的独立 `PoseStack`，缺骨时跳过。挂点定义可复用，缓冲区仅限本次回调使用：

```java
private static final AttachmentPoint EARS = AttachmentPoint.bone("CatEars")
        .orElse(AttachmentPoint.joint(AnimationClip.Joint.HEAD).offsetPixels(0, -8, 0));

public static void doRegister(IEventBus gameBus) {
    gameBus.addListener((RenderPlayerPoseEvent event) ->
            event.render(EARS, stack -> drawEars(stack, event.buffers(), event.light())));
}
```

如果已有独立绘制流程，可直接用自己的栈。以下在 `RenderLevelStageEvent.Stage.AFTER_ENTITIES` 中执行；需要包含真实第一人称身体时用 `EventPriority.LOWEST`，或直接订阅上面的挂点事件。

```java
var stack = event.getPoseStack();
var origin = event.getCamera().getPosition();
SCCoreApi.playerPose(player).flatMap(EARS::resolve).ifPresent(ears ->
        ears.render(stack, origin, () -> drawEars(stack, buffers, light)));
```

`render` 自动压栈、应用完整变换和法线、在退出时恢复。自行管理栈时改用 `apply(stack, origin)`。若栈已平移到玩家脚下，`origin` 传**该次平移对应的插值世界位置**，而非相机位置；不要再次叠加玩家朝向、身体缩放或头部旋转。

查询仅在渲染线程、本次世界绘制且该玩家本体画完后有效。未绘出、隐身、旁观、界面预览或帧外查询返回空，不补用上一帧。缺失、重名或矩阵不可用时返回空，可用 `orElse` 明确指定备选挂点。快照不会随下一帧自动更新，不用于服务端碰撞或伤害判定。

真实第一人称绘制当前玩家模型的躯干、双臂和双腿，持物跟随手腕。开启 YSM 自身模型时使用所选模型及其持物挂点，关闭后恢复原版皮肤。两者都不提供隐藏的头部关节；读地图时保留身体，双手交回第一人称持图流程，不提供手臂关节。

开发环境开启示例后，主手拿线，切到第三人称，执行 `/scc_animation @s stretch` 即可查看猫耳。完整绘制和不同模型偏移见 [ExampleAttachmentHandler.java](src/main/java/io/zershyan/sccore/example/animation/ExampleAttachmentHandler.java)。

##### 从 Player Animator 迁移动作

使用 Node.js 18+ 运行 [tools/convert-pa.cjs](tools/convert-pa.cjs)，无需安装 npm 包。输入是含 `emote.moves` 的 PA 动画 JSON，不是存档、二进制动作或 Bedrock 动画。示例中的 `example` 换成自己的命名空间：

```sh
node tools/convert-pa.cjs wave.json assets/example/sccore/animations/wave.json
node tools/convert-pa.cjs assets/example/player_animations assets/example/sccore/animations
```

- 目录模式递归保留相对路径。脚本不覆盖已有文件，单个文件失败会继续处理其余文件，最终返回非零退出码。用原文件名保留动作 ID，如 `example:wave`。
- 转换全身、躯干、头和四肢的位移与旋转，将四肢 `bend` 转为肘膝的 `pitch`。`degrees` 默认为 `false`（弧度），`endTick` 决定时长，循环读取 `isLoop` 和 `returnTick`。默认从零姿态进入；要衔接上一个动作（如躺下后翻身），在命令末尾加 `--hold-first`。
- 支持 `LINEAR`、`STEP` / `CONSTANT`、`EASEINOUTQUAD`。非零 `turn`、非零弯曲轴及不支持的缓动或关节会报错，不会静默改成线性。`beginTick` 和 `stopTick` 的播放控制需由调用端处理。

**升级说明**：客户端和服务端请一起升级到同一 SCCore 构建。旧 API、骑乘合演、碰撞箱与移动修正以及默认切换第三人称不再提供。真实第一人称由客户端配置控制；CG、动作运镜、真实第一人称按此顺序接管相机。脚本只转换动作资源，不迁移旧存档中的动画附件或骑乘实体。新版保存后这些数据可能丢失；如需回退，升级前请停服备份整个世界并在副本上升级，回退时恢复原世界和旧模组组合，仅换回旧 JAR 不能恢复已丢失的数据。

### How to implementation?

​	**In repositories:**

```java
repositories {
	maven {
		name = "Mafuyu404 Maven"
		url = "https://maven.sighs.cc/repository/maven-public/"
    }
}
```
Or you can use :
```java
repositories {
	maven {
		name = "LTD Maven"
        url = "https://nexus.bot.leisuretimedock.top/repository/maven-public/"
    }
}
```

​	**In dependencies:**

```java
dependencies {
	implementation("io.zershyan:sccore:1.20.1-1.0.0")
}
```


