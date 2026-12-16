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

```java
var animations = SCCoreApi.animations(player);
var layer = ResourceLocation.fromNamespaceAndPath("example", "gesture");
animations.play(layer, SCCore.id("waltz_lady"), 200, 10, 1.0f, 1.0f);
// 需要提前结束时调用 animations.stop(layer)，清空本端全部层用 animations.clear()。
```

播放参数依次为图层、动作 ID、持续游戏 tick（`-1` 常驻）、优先级、速率、权重。服务端写入会同步给玩家和追踪者；客户端只能写本地层。同名层服务端优先，不同层按优先级再按层 ID 升序混合，CG 最后覆盖。每端每名玩家最多 16 层。单个 JSON 不超过 512 KiB、8192 个关键帧，时长为 1–72000 tick。

开发环境开启示例后用 `/scc_animation @s stretch` 验证关节，用 `/scc_animation @s stop` 停止。`animationTest` 运行离线回归；`runClient2 -PsccoreWithYsm` 启用指定的 YSM 3.0 移植版，不加该参数时默认使用原版。不支持 YSM 2.x。

##### 从 Player Animator 迁移动作

使用 Node.js 18+ 运行 [tools/convert-pa.cjs](tools/convert-pa.cjs)，无需安装 npm 包。输入是含 `emote.moves` 的 PA 动画 JSON，不是存档、二进制动作或 Bedrock 动画。示例中的 `example` 换成自己的命名空间：

```sh
node tools/convert-pa.cjs wave.json assets/example/sccore/animations/wave.json
node tools/convert-pa.cjs assets/example/player_animations assets/example/sccore/animations
```

- 目录模式递归保留相对路径。脚本不覆盖已有文件，单个文件失败会继续处理其余文件，最终返回非零退出码。用原文件名保留动作 ID，如 `example:wave`。
- 转换全身、躯干、头和四肢的位移与旋转，将四肢 `bend` 转为肘膝的 `pitch`。`degrees` 默认为 `false`（弧度），`endTick` 决定时长，循环读取 `isLoop` 和 `returnTick`。默认从零姿态进入；要衔接上一个动作（如躺下后翻身），在命令末尾加 `--hold-first`。
- 支持 `LINEAR`、`STEP` / `CONSTANT`、`EASEINOUTQUAD`。非零 `turn`、非零弯曲轴及不支持的缓动或关节会报错，不会静默改成线性。`beginTick` 和 `stopTick` 的播放控制需由调用端处理。

**升级说明**：客户端和服务端请一起升级到同一 SCCore 构建。旧 API、骑乘合演、碰撞箱与移动修正、第一人称镜头跟随及默认切换第三人称不再提供。脚本只转换动作资源，不迁移旧存档中的动画附件或骑乘实体。新版保存后这些数据可能丢失；如需回退，升级前请停服备份整个世界并在副本上升级，回退时恢复原世界和旧模组组合，仅换回旧 JAR 不能恢复已丢失的数据。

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


