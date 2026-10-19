# GTMAP2 重构文档 · 索引

> 建立日期：2026-10-17
> 阶段：**稳定 checkpoint（暂停重构）**
> 代码状态：**97 个 Kotlin 文件 / 36,893 非空行（含文件头注释）**；`:app:compileDebugKotlin` 与 `:app:testDebugUnitTest` 均通过。
> 适用读者：接手本项目的工程师、后续 AI 会话、产品/测试负责人。

---

## 0. 先看结论

1. **这个仓库不是“一个 Android 工程”**：Android App（唯一可构建部分）+ Go 服务端片段 + Vue 后台页面 + ESP32 固件参考 + 大量日志/构建产物混在同一目录。
2. **Android 侧已经做过一轮“设备层/车辆层”模块化**（`device/*`、`vehicle/*` 包已存在），但 **UI 层仍是单体**：`HtmlReplicaUi.kt` 约 7.5k 行、`MainActivity.kt` 约 4.4k 行，仓库根 composable 直接创建 Repository/Coordinator，属于“前端与业务未分离”。
3. **两个 P0 构建阻塞已修复，构建闭环已恢复**：① 源码根已从 `app/src/src/main` 移回 `app/src/main`；② `CloudVehicleRepository.kt` 的重复参数已删除。2026-10-17 18:00 宿主机 `:app:compileDebugKotlin` **BUILD SUCCESSFUL**，`:app:testDebugUnitTest` **BUILD SUCCESSFUL**；当前仅有 deprecation warning，无编译错误。
4. **APK 体积的主要矛盾不是 UI 框架，而是高德导航 SDK 的原生库 + 内置 assets + dex**：Debug APK 156.31 MB，其中 `jniLibs` 110.5 MB、dex 压缩后 22.4 MB、assets 压缩后 18.9 MB（AMap jar 内置 assets 未压缩 24.75 MB）。换 Flutter/RN 只会更大；正确方向是原生栈 + ABI 拆分 + R8 + 清资源。
5. **工作区曾有大量未提交的重构代码**（HEAD 只有 60 个旧文件，工作区有 192 个源文件），已通过 `refactor/baseline` 分支 + `baseline-2026-10-17` tag 完整保存。

---

## 1. 本地 git 基线

| 项 | 值 |
|---|---|
| 分支 | `refactor/baseline` |
| 基线提交 | `f1b57f0 snapshot: capture pre-refactor working tree` |
| 基线 tag | `baseline-2026-10-17` |
| P0.1 checkpoint | `3c23a5c` / tag `checkpoint-p0.1-source-root`（源码根 + 编译阻塞） |
| P0.3 checkpoint | `80cff3b` / tag `checkpoint-p0.3-dead-code`（死代码 −18 文件 / −4,006 行） |
| P0.2 checkpoint | `25bd131` / tag `checkpoint-p0.2-cleanup`（日志/构建产物/垃圾清理） |
| 原云端 remote | 已移除；原地址 `https://github.com/vmcmota-lang/GTMAP2.git`（仅记录，不再依赖） |
| 当前跟踪文件数 | 408 |
| 工作区剩余未跟踪 | 4 个根目录垃圾文件（截图/抓包/备份文本），见 `05` |

恢复方式：

```powershell
git switch refactor/baseline
git reset --hard baseline-2026-10-17
```

> ⚠️ `reset --hard` 会丢弃工作区改动。执行前先确认没有新的未提交代码。

---

## 2. 文档地图

| 文档 | 回答什么问题 | 建议阅读顺序 |
|---|---|---|
| [`01-现状架构与构建基线.md`](01-现状架构与构建基线.md) | 仓库由什么组成、怎么构建、为什么现在构建不了、APK 多大 | 1 |
| [`02-业务领域模型.md`](02-业务领域模型.md) | 账号、车辆容器、模块、绑定、多端同步、免配对到底是什么 | 2 |
| [`03-连接与协议.md`](03-连接与协议.md) | 蓝牙锁双模式、仪表投屏、TBOX 云端、账号 API 的协议细节 | 3 |
| [`04-模块索引与数据流.md`](04-模块索引与数据流.md) | 每个包/关键类负责什么，启动/控车/绑定/同步怎么流动 | 4 |
| [`05-垃圾与死代码清单.md`](05-垃圾与死代码清单.md) | 哪些是垃圾、哪些是死代码、各自体积/证据/处置 | 5 |
| [`06-解耦方案.md`](06-解耦方案.md) | 目标分层、依赖规则、UI/业务怎么拆、命令结果模型怎么改 | 6 |
| [`07-重构路线图.md`](07-重构路线图.md) | 分几批、每批做什么、验收/回滚是什么 | 7 |
| [`08-验收与回归清单.md`](08-验收与回归清单.md) | 每批怎么证明没坏、真机矩阵、性能/体积指标 | 8 |
| [`09-前端框架与体积性能选型.md`](09-前端框架与体积性能选型.md) | 为什么选 Jetpack 官方栈、APK 怎么从 156MB 降下来 | 9 |
| [`10-代码量削减与标准化.md`](10-代码量削减与标准化.md) | 代码量浪费在哪、7 个削减杠杆、标准化/复用规范、分阶段执行 | 10 |
| [`11-革命式重构架构.md`](11-革命式重构架构.md) | 垂直切片替换、文件级模块化规则、复用资产、功能可用性保障 | 11 |
| [`12-文件索引.md`](12-文件索引.md) | 97 个 Kotlin 文件的职责、边界、非空行数 | 12 |
| [`13-架构总览与边界.md`](13-架构总览与边界.md) | 停止点架构分层、三端隔离、数据流、债务与验证命令 | 13 |
| [`14-UI与Bug修复记录.md`](14-UI与Bug修复记录.md) | 界面流畅性/一致性、lint 0 error、每轮 bug 修复记录 | 14 |
| [`15-浮层与交互规范.md`](15-浮层与交互规范.md) | 底部弹层/侧边栏/对话框统一组件、视觉 token 与交互语义 | 15 |
| [`16-待修复问题清单.md`](16-待修复问题清单.md) | 真机反馈的 P0/P1/P2 问题、根因、修复方案与验收 | 16 |
| [`17-DW01全功能模板与车辆设置方案.md`](17-DW01全功能模板与车辆设置方案.md) | DW01 全功能模板、车辆设置交互、协议功能补齐、回执与时间戳方案 | 17 |
| [`18-启动连接顺序与主动查询优化方案.md`](18-启动连接顺序与主动查询优化方案.md) | 启动自动连接、车库排序、上次使用标签、TBOX/仪表连接顺序与主动查询 | 18 |

配套：

- [`_attic/MANIFEST.md`](../../_attic/MANIFEST.md)：垃圾堆登记模板（本阶段只登记，不搬运）。
- [`project-memory/13_性能体积与框架复核_20261017.md`](../../project-memory/13_性能体积与框架复核_20261017.md)：APK zip 构成、jar/dex/assets 拆分、ELF 对齐、2026-10 版本核实的实测附录。
- 历史文档：`docs/`（39 篇设计/实施记录）与 `project-memory/`（16 项问题、死代码、路线图）。**它们是线索，不是事实**；本目录的结论以 2026-10-17 工作区实测为准，冲突处已标注。

---

## 3. 接手时实测指标（2026-10-17）

| 指标 | 实测值 | 口径 |
|---|---|---|
| Android Kotlin 源文件 | **142** | `app/src/src/main/**/*.kt` |
| Android 源码行数 | **39,343**（含空行） / 36,905（非空） | 同上（不含测试） |
| 测试 Kotlin 文件 | 14 | `app/src/src/test` |
| >1000 行文件 | **7** | 见 `01` §5 |
| `Log.*` 调用 | **131**（d25 / i58 / w48 / e0） | 12 个文件；`DevicePairingCoordinator.kt` 独占 88 |
| `LaunchedEffect` | **92** | 全源码 |
| `mutableStateOf` | **131** | 全源码 |
| `BackHandler` | **6 个实际调用**（18 处符号引用含 import/参数） | 全源码 |
| `ViewModel` 子类 | **0** | `GarageViewModel` 是普通 class |
| DI 框架 | **0** | 手工 `remember`/object |
| 手写 `HttpURLConnection` | **21 处引用** | 8 个文件 |
| Debug APK | **156.31 MB** | `app/build/outputs/apk/debug/GT智行.apk` |
| `jniLibs` | **110.5 MB** | AMap NAVI/neonui `.so`，两个 ABI |
| AMap jar | **18.93 MB**（5.87MB class + 24.75MB assets） | `app/libs/`；assets 会进 APK |
| 仓库垃圾（可删） | **约 1.0 GB** | 主要是 `app/build` 895MB + 根日志 65MB + `$out` 63MB |
| 根目录 JVM 崩溃日志 | **113 个 / 65.3 MB** | 74 个 `hs_err_pid*` + 39 个 `replay_pid*` |

### 3.1 清理后（2026-10-17）

| 指标 | 清理后 |
|---|---:|
| Kotlin 源文件 | **124**（−18） |
| 非空源码行 | **33,079**（−3,826） |
| 根 JVM 崩溃日志 | **0** |
| `app/build` | **0**（旧 APK 已归档到 `_attic/artifacts/`） |
| `$out` | **62.3 MB 残留**（`resources/app.asar` 被运行中的进程占用，待进程退出后删） |
| 死代码 | 删除 18 个文件 + 35 个 UI 函数，约 **−4,006 行** |
| 参考工程/服务端片段 | 已移入 `_attic/reference/`（不占 Android 构建） |

> 截至 Batch 73 + 文件注释（2026-10-17 晚）：**97 个 Kotlin 文件 / 36,893 非空行**，其中约 475 行为新增文件头注释；去掉注释后的代码量约 36,418 行（合并前 191 文件 / 38,833 行）。`MainActivity` **378 行**，`RideNaviSession` **756 行**。已按设备域/feature 合并运行文件、模型与 UI 文件；Compose 状态宿主保留并写明原因；车锁、仪表、TBOX 三端实现保持隔离。**编译与单测均 BUILD SUCCESSFUL**。

---

## 4. 本阶段做出的决定（需你确认）

| # | 决定 | 当前选择 | 备选 |
|---|---|---|---|
| D1 | git 托管 | **纯本地**，已移除 `origin` | 保留云端镜像 |
| D2 | 备份方式 | **git 分支/tag + `_attic/` 隔离区**，不物理删代码 | 仓库外 zip |
| D3 | UI 框架 | **Jetpack 官方栈（Compose）**，不换 Flutter/RN/CMP | 经典 View/XML |
| D4 | DI | **手工 `AppContainer`**（省体积/编译期） | Hilt 2.53 |
| D5 | 网络 | **OkHttp 5 + kotlinx.serialization**（P2 单独一批） | Ktor 3 / 保留 `HttpURLConnection` |
| D6 | 推进节奏 | 先 P0 清障与基线修复，再骨架/数据/设备/UI 分批 | 大爆炸重写 |

> D3–D5 的详细论证见 `09` 与 `06`。如果其中任何一项与你的预期不同，请在第二批开始前纠正。

---

## 5. P0 执行记录（2026-10-17 已完成）

| 批次 | 结果 | commit / tag |
|---|---|---|
| P0.1 源码根 + 编译阻塞 | `app/src/src/*` 已归位；重复参数已删 | `3c23a5c` / `checkpoint-p0.1-source-root` |
| P0.3 死代码 | 18 个文件 + 35 个 UI 函数，约 −4,006 行 | `80cff3b` / `checkpoint-p0.3-dead-code` |
| P0.2 垃圾/构建产物 | 根日志 65MB、`app/build` 895MB、临时目录已清；旧 APK 已归档 | `25bd131` / `checkpoint-p0.2-cleanup` |

**尚未完成**：

1. **宿主机构建验证**：已完成；`:app:compileDebugKotlin` 与 `:app:testDebugUnitTest` 在 Batch 73 + 文件注释后均通过。
2. `$out/resources/app.asar`（62.3MB）被运行中的进程占用，暂未删除；进程退出后执行 `Remove-Item '$out' -Recurse -Force`。
3. `_attic/secrets-2026-10-17/` 含 `auth_test.json` 等凭据，**请轮换并删除**；不要提交。
4. **APK 与真机回归尚未执行**：`assembleDebug` 未跑，BLE/仪表/TBOX/投屏/厂商页未做真机冒烟。
5. `BcmControlChannelSelector`/`InstrumentDetailsMapper` 有测试引用，暂留。

> 当前只能宣称“编译与单测通过”，不能宣称“功能全部回归通过”；真机矩阵见 `08`。

---

## 6. 维护约定

- 本目录文档随代码演进更新；每批重构结束必须回写“实际改动 vs 计划差异”。
- 所有 `file:line` 以 2026-10-17 工作区为准；代码变动后行号会漂移，优先用“符号名 + 路径”定位。
- 不在文档里复制大段源码；只记录契约、边界、证据和决策。
