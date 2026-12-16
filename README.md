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

开发环境开启示例后用 `/scc_animation @s stretch` 验证关节，用 `/scc_animation @s stop` 停止。`animationTest` 运行离线回归；`runClient2 -PsccoreWithYsm` 启用指定的 YSM 3.0 移植版，不加该参数时默认使用原版。YSM 2.x、旧动画 API、旧资源格式和旧骑乘等玩法不再提供。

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


