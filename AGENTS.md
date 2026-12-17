# SCCore 目录与注册规则

SCCore 是多功能 Minecraft 模组库。本规则适用于后续新增和调整的 Java 源码、测试；通用模组规范与本仓库目录约定冲突时，以本文件为准。

## Java 根包目录

**不得擅自在 `src/main/java/io/zershyan/sccore/` 下新建一级目录。** 根级使用固定分层 `features`、`api`、`example`，以及已有共享基础包 `registry`、`client`、`handler`、`mixin`、`compat`、`datagen`、`util`。如确需增加新的基础目录，必须先得到用户明确批准。

- 独立功能实现只能放在 `io.zershyan.sccore.features.<功能>`，不能直接挂在 `sccore` 下。动画、过场和消息队列分别归 `features.animation`、`features.cinematics`、`features.message_queue`；不得重新创建同名的根级功能目录。

## 包归属

| 包 | 放置内容 |
| --- | --- |
| `io.zershyan.sccore` 及其基础子包 | 模组入口 `SCCore` 和共享基础设施。统一注册入口放在根级 `registry`；共享的客户端接线、事件处理、Mixin、兼容框架和 Datagen 保持原有职责分包，直接放在 `sccore` 下，不套 `features.platform` 或其他汇总层。 |
| `io.zershyan.sccore.features.<功能>` | 独立功能的内部实现和模块自己的静态注册入口。一个功能一个包，例如 `features.animation`、`features.message_queue`、`features.cinematics`；按需设子包。 |
| `io.zershyan.sccore.api.<功能>` | 对其他模组公开的接口、事件、数据类型等。公开签名不依赖内部实现或示例；`api.SCCoreApi` 仍是跨功能门面。 |
| `io.zershyan.sccore.example.<功能>` | 演示、示例注册和示例 Datagen。直接按功能分包，不加 `features` 层；沿用仓库的开发环境和示例开关。 |

同一功能在实现、API 和示例中使用相同的包名；多词包名用小写下划线。测试按所属功能归档。

## 功能 API 的目录树

`api.<功能>` 顶层保留常用入口及与入口紧密关联的类型。场景、事件、分区、订阅等有明确职责的 API 放在对应子包，不把所有公开类平铺到顶层，也不创建没有实际用途的层级。仅客户端使用的 API 仍留在对应功能的 `client` 子包。

| 功能 | 顶层入口 | 子包与职责 |
| --- | --- | --- |
| `cinematics` | `CinematicApi` | `scene`：场景、锚点、视觉轨道及 JSON；`events`：注册、生命周期和动画事件；`npc`：NPC 动作扩展。 |
| `animation` | `AnimationPlayer`（与 `Playback` 同包） | `clip`：动画片段及 JSON；`events`：动画注册事件；`pose`：公共姿态接口；`client`：客户端姿态、挂点与渲染回调。 |
| `message_queue` | `MessageQueue` | `partition`：分区操作接口；`subscription`：消费回调和订阅句柄。 |

公开类的完整包名是 API 的一部分。未经明确要求，不移动已对外暴露的类型；明确调整时，应同步改全仓引用，并提醒下游更新导入、重新编译。

## 注册从基础入口向功能模块分发

- 每种实际使用的注册类别必须有一个根级 `registry` 主入口，即使当前只有一个功能使用它。已有同类入口则复用；没有则创建 `SCCore<类别>`。模组入口只接线主入口，由主入口接收加载器事件或注册上下文，再显式调用各功能的静态注册方法。模块不得绕过主入口另挂同类注册监听。
- 网络包：`io.zershyan.sccore.registry.SCCorePackets` 在 `payloadRegister` 中取得 `PayloadRegistrar`，将同一个 registrar 传给 `io.zershyan.sccore.features.customfeature.SCCoreCustomFeaturePackets.doRegister(registrar)`，并按需分发给其他模块。
- 物品：若功能包提供 `SCCoreCustomFeatureItems`，根级 `io.zershyan.sccore.registry.SCCoreItems` 必须存在，由它调用 `SCCoreCustomFeatureItems.doRegister(...)`。命令、配置、附件等其他注册类别遵循同一模式。
- 模块注册类允许用 `SCC` 前缀，但优先使用完整的 `SCCore`，例如 `SCCoreCustomFeaturePackets`。根级主入口负责接线和分发，具体注册项和功能逻辑由所属模块维护。

仅整理目录时，更新包名、引用与加载路径，不顺带修改注册 ID、注册流程、协议、配置键、资源路径或功能行为。Datagen 产物通过声明源和 Provider 生成，不手工改写。
