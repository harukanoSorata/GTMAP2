# project-memory · GTMAP2 项目记忆库

> 建立日期：2026-10-15
> 用途：这是一个**跨会话的项目记忆**，让任何人（或任何 AI 会话）在 5 分钟内建立对本工程的正确认知，并直接进入问题定位。
> 所有 file:line 基于 2026-10-15 的工作区快照；代码变更后行号会漂移，请以"锚点描述 + 符号名"为准。

## 怎么读

| 你想做的事 | 先读这里 |
|---|---|
| 搞清楚"这个仓库到底是什么、能不能构建" | [`00_项目全景与可构建性.md`](00_项目全景与可构建性.md) |
| 找某个功能在哪个文件、哪一行 | [`01_模块索引与锚点.md`](01_模块索引与锚点.md) |
| **看 16 项问题的根因与解决方案** | [`02_十六项问题根因与解决方案.md`](02_十六项问题根因与解决方案.md) |
| 知道先修什么、后修什么、怎么验收 | [`03_修复路线图.md`](03_修复路线图.md) |
| 清理垃圾代码 / 判断某个类是不是死代码 | [`04_清理与死代码清单.md`](04_清理与死代码清单.md) |
| **看本轮实际改了什么（file:line 变更日志）** | [`05_修复记录_20261015.md`](05_修复记录_20261015.md) |
| **BLE 双链路 / 国产 OS 打架（问题 17）** | [`06_BLE双链路与国产OS适配.md`](06_BLE双链路与国产OS适配.md) |
| ⚠️ **回归诊断：车库创建失败（我引入的）** | [`07_回归诊断_车库创建失败.md`](07_回归诊断_车库创建失败.md) |
| 🎨 **视觉统一与导航改造计划（M0–M6）** | [`08_视觉统一与导航改造计划.md`](08_视觉统一与导航改造计划.md) |
| 🎨 **视觉改造变更记录（第一批，已实现）** | [`09_视觉改造变更记录_20261015.md`](09_视觉改造变更记录_20261015.md) |
| 🔍 **前端框架重构可行性评估（结论：不值得）** | [`10_前端框架重构可行性评估.md`](10_前端框架重构可行性评估.md) |
| 🧹 **技术债清除与前端重构方案（P0–P5）** | [`11_技术债清除与前端重构方案.md`](11_技术债清除与前端重构方案.md) |
| 🧭 **前端框架选型（结论：Jetpack 官方栈）** | [`12_前端框架选型_2026.md`](12_前端框架选型_2026.md) |
| 🚧 **视觉改造进度 + 并发写入冲突** | [`09_视觉改造进度与并发冲突.md`](09_视觉改造进度与并发冲突.md) |
| 🔌 **车锁 BLE 模组 OTA（国民 N32WB03x / NS-IUS DFU）移植** | [`14_车锁BLE模组OTA移植.md`](14_车锁BLE模组OTA移植.md) |
| 🧱 **车辆容器与设备绑定规则（硬规则，必读）** | [15_车辆容器与设备绑定规则.md](15_车辆容器与设备绑定规则.md) |

## ⚠️ 2026-10-15 更新：服务端与固件的真源不在本仓库

本仓库根目录的 Go 文件是 **ThingsPanel 时代旧架构片段**，不可编译、也不反映当前服务端行为。
**真源在 `D:\GT_EGTBOX`**：

| 层 | 路径 |
|---|---|
| 固件（QuecPython 0.1.5） | `D:\GT_EGTBOX\device\eg800k_tbox\` |
| 服务端（Go + EMQX + TimescaleDB） | `D:\GT_EGTBOX\platform\gt\server\` |
| 项目自带记忆 | `D:\GT_EGTBOX\AI认知文档与记忆\00-AI项目认知总览.md` |

影响：**「4G 在线状态」「命令延迟重放」「上下电同步」这三项的根因在固件/服务端**，改 App 只能兜底。
本轮已修固件侧两个时钟基线 bug，详见 `05_修复记录_20261015.md`。

## 本机构建环境（踩过的坑）

| 项 | 值 |
|---|---|
| Gradle 可用 JDK | `C:\Users\Zhun\.jdks\jdk-17.0.18+8`（必须显式设 `JAVA_HOME`） |
| ⚠️ 不可用 | `C:\Program Files\Android\Android Studio\jbr` —— **缺 `lib/jvm.cfg`** |
| 编译 | `./gradlew :app:compileDebugKotlin`（≈1~2 min） |
| 单测 | `./gradlew :app:testDebugUnitTest` |
| 固件测试 | `C:\Users\Zhun\.workbuddy\binaries\python\envs\default`（已装 pytest）→ `pytest tests/ -q` |

## 三条最重要的认知（读完能省几小时）

### 1. 这个仓库不是"一个 Android 工程"

它把 4 种不同性质的产物平铺在同一个目录里：

| 层 | 产物 | 状态 |
|---|---|---|
| L1 | Android App（Kotlin + Compose，`com.gtapp.gtmap`） | ✅ 唯一可构建部分，142 文件 / ≈4.2 万行 |
| L2 | Go 服务端 | ⚠️ **片段快照，不可编译**（无 `go.mod` / `main.go`） |
| L3 | Vue 后台页面 | ⚠️ 仅 3 个 `.vue` |
| L4 | ESP32 固件参考工程 | ⚠️ 外部参考（`_ext_compare/` 26M） |

**后果**：16 项问题里的 **#9（4G 在线状态）和 #10（命令延迟重放）的根因在 L2 和 L4，App 侧只能做显示层兜底。** 不要试图只改 App 解决这两项。

### 2. 16 项问题里有 4 项共用一个根因

**"命令已发送"被当成"命令成功"**：

- `VehicleRuntimeRouter.kt:65-88`：BLE 只要 `bleOutcome == true` 就下发 `ActionAcknowledged`，而 `true` 的真实语义只是"收到了任意一帧"（`BikeLockCoordinator.kt:547`）。
- TBOX 侧 `:149` 把 `accepted` 也算成功（`accepted` 只表示"已受理"）。

这直接违反项目自己的架构铁律（`docs/整体架构模块化重构目标文档.md` §2.3：「不得将命令已发送直接当成命令成功」），并放大成 #3（锁态错位）、#5（滑动误触发）、#8（静默无响应）、#10（迟到命令）四个症状。

### 3. 最大的可维护性负债是两个巨型文件

`HtmlReplicaUi.kt` **8173 行** + `MainActivity.kt` **4562 行** = 12735 行。共享组件（`FullScreenPanel:6217`、`HtmlCard:6268`）是 `private`，导致其他页面各自造标题栏和卡片——这是 #14「界面不统一」的**结构性根因**，不是设计不一致。

## 项目既有工作流程（必须遵守）

1. **改前**：给方案（file:line + before/after + rationale），**等用户显式批准**再落盘。
2. **高风险改动前**：做 checkpoint / archive。
3. **改后**：输出 file:line 变更日志。
4. **安装/烧录前**：再确认一次批准。
5. **scope 纪律**：只动被批准的部分，不顺手改无关代码（例如修 widget 不碰 screen-casting 链）。
6. **回归**：`./gradlew :app:testDebugUnitTest` + 手工回归清单。

## 关键入口速查

| 目的 | 命令 / 位置 |
|---|---|
| 编译 | `./gradlew :app:assembleDebug` |
| 单测 | `./gradlew :app:testDebugUnitTest` |
| APK | `app/build/outputs/apk/debug/` |
| API 基址 | `-PGT_API_BASE_URL=http://...` 或 `local.properties` → `gt.api.base.url`（默认 `http://124.222.196.154:8080`，`app/build.gradle.kts:24-27`） |
| 高德 Key | `local.properties` → `amap.api.key`（`app/build.gradle.kts:22-23`） |
| 崩溃栈抓取 | `adb logcat -b crash -d` |
| 主 UI 组合根 | `HtmlReplicaUi.kt:553-600` |
| 命令下发入口 | `HtmlReplicaUi.kt:1957-1989` → `VehicleRuntimeRouter.kt:39-198` |

## 术语表

| 术语 | 含义 |
|---|---|
| **车辆容器** | 一个车辆 = 一个容器，可挂载 0~3 个模块（蓝牙车锁 / 投屏仪表 / TBOX）。数据在 Room + 云端 |
| **模块（Module）** | 挂载到车辆上的一个设备实例，有 `hardwareKey`（如 `BIKE_LOCK:AA:BB:..`、`TBOX_ID:xxx`、`INSTRUMENT:xxx`） |
| **BCM** | Body Control Module，车身控制。本工程里指「锁 / 上电 / 尾门」这套车控动作的抽象与状态机 |
| **accountScope** | 本地车库归属标识。未登录 = `"guest"`；已登录 = `"remote:<accountId>"` 或 `"local:<sha256(phone)>"`（`AccountScopeResolver.kt:18-26`） |
| **HID** | 蓝牙遥控器（Human Interface Device），与 App 共用同一条主机蓝牙链路 |
| **TBOX** | 车载 T-BOX，负责 4G 上云 + 位置上报 + 远程车控 |
| **投屏仪表 / instrument** | 车机仪表屏，通过 WiFi 热点 + UDP/KCP 接收手机投屏 |
| **P0/P1/P2** | 本文件里指**修复批次**（见 `03_修复路线图.md`），不是严重性等级 |
| **guest 作用域** | 未登录时的本地车库归属。登出**不会**删除本地车库（`HtmlReplicaUi.kt:592-593` 注释） |

## 相关设计文档（仓库内已有，不要重复造）

| 文档 | 内容 |
|---|---|
| `docs/整体架构模块化重构目标文档.md` | 模块边界 / 单向依赖 / 命名规范（**架构铁律来源**） |
| `docs/基于当前代码的模块化重构详细规划.md` | 重构详细规划 |
| `docs/2026-08-11_ui_style_unification_requirements.md` | UI 统一验收标准（#14 依据） |
| `docs/车控状态机规划/BCM控制核心状态机与车控统一改造计划.md` | BCM 状态机设计（#3 依据） |
| `docs/2026-08-10_bike_lock_connection_issue_report.md` | 蓝牙连接问题报告（#7 参考，⚠️ **缺 bond 僵持这条结论**） |
| `docs/2026-08-18_tbox_control_integration_plan.md` | TBOX 车控集成方案（#9/#10 参考） |
| `docs/screencast_protocol.md` | 投屏协议 |
| `_attic/trash/2026-10-17/docs/2026-05-12_*.md`（4 篇） | ⚠️ 全部针对**副屏链路**，与本轮问题 4（手机端主页地图黑屏）**无关**；2026-10-17 已移入垃圾桶 |
| `docs/2026-08-28_vehicle_target_architecture.md` | 车辆容器目标架构 |
