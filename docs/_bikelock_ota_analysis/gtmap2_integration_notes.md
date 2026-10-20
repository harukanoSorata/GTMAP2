# GTMAP2 蓝牙固件 OTA（BLE DFU）落点勘察笔记

> 目的：在不改任何现有源码的前提下，把「GTMAP2 现有蓝牙连接栈」摸清，判断有没有上一轮 OTA 移植残留，
> 并给出新增 BLE 固件升级模块的目录落点、关键类签名、与现有连接栈的隔离方案和风险清单。
> 本笔记供移植计划文档直接引用；**所有结论都尽量带 `文件:行号` 证据**。
>
> 仓库基线：`refactor/baseline` @ `13eb43e`（2026-10-20 11:07，`revert: restore native AMap secondary navigation HUD`）。
> 行号口径：按**当前工作区**（含 3 个文件的未提交小改动：`BikeLockConnectionFlow.kt` / `BikeLockCoordinator.kt` / `GtHtmlReplicaApp.kt`，`git diff --stat` 共 +38/-9，改动发生在本次勘察前）核算；若这些改动被提交或回滚，行号可能有 ±15 行漂移。
> 约束：只读勘察，不构建、不装 APK、不改现有源码。
>
> 同批产出（team task-1 / task-2，供交叉引用）：
> - `docs/_bikelock_ota_analysis/legacy_runtime_notes.md`：旧 Uniapp OTA 工具运行时行为 / 时序 / BUG 全集；
> - `docs/_bikelock_ota_analysis/ns_ius_protocol_notes.md`：Goodix DFU 协议与固件包格式考据（本文写作时该文件可能尚未落盘）。

---

## 0. 结论速览（TL;DR）

1. **现有蓝牙栈是原生 `BluetoothGatt` 手写实现**，没有 FastBle / 任何第三方 BLE 库；
   连接、服务发现、notify、写、重连、轮询全部集中在 `device/bikelock/connection/internal/`（8 个文件、约 3.5k 行）。
2. **全仓没有 BLE MTU 协商**：`requestMtu` / `onMtuChanged` 在 `app/src` **0 命中**（`mtu` 唯一命中是 KCP 的 UDP MTU，`screencast/ScreencastSender.kt:329`，与 BLE 无关）。
   即当前连接实际跑在默认 ATT MTU 23（单包有效 20B）上——这正好是「旧的 128B DFU 分包方案」在 Android 上第一个会撞的墙。
3. **没有 DFU/OTA 半成品**：仓库内 `ota/` 是「App/仪表 OTA（HTTP 上传 37024 端口）」，与 BLE 固件 DFU 无关；
   git 历史里 `11110001` **0 命中**；`_attic` 里只有一份 ESP32 侧伪代码。**上一轮移植的 Kotlin 代码不存在于本仓库**（详见 §3）。
4. 真正可参考的实现是**仓库外**的旧 Uniapp 工具（`D:\gt_tool-20251010d\gt_tool` 等三代副本）：
   DFU 服务 UUID 前缀 `11110001`，CC=notify+write、RC=write-only，MTU 131，块 2048B、包 128B，
   CC 后 25ms / RC 后 35ms 节流，外加 2500/1000/360/500/1200/1200ms 一批「魔法延时」。
5. **最自然的入口是「车辆设置页」新增一行「蓝牙固件升级」**：设置页本身是 `BikeLockPageFrame` 里 `settingsPageOpen`
   的全屏覆盖层（`BikeLockPageFrame.kt:175,686-703`），`BikeLockSettingsPage` 已有可复用的设置行组件
   （`BikeLockSettingsComponents.kt:217-289,955-981`），加一行即可，不用动导航框架。
6. **隔离策略建议：复用当前这条已认证的 GATT 会话，不新开第二条 GATT**。理由见 §6.6：
   DFU 服务和 NUS 服务（`6E401521-…`）在同一台设备上，旧工具也是在同一连接上二次发现服务；
   但必须给 `BikeLockCoordinator` 加一个正式的「OTA 独占租约」来**停掉 0x14 轮询、看门狗与自动重连**——
   现有代码只有 `sendCommand` 里临时的「取消轮询→finally 重启」先例（`BikeLockCoordinator.kt:549-551,585-590`），没有通用机制。
7. 三个最大风险：**①MTU 131/128B 分片的协商与写类型**；**②魔法延时与「通知早于等待者」的 ack 竞态**；
   **③0x07 激活重启带来的「预期内断线」与现有 300ms 自动重连/轮询互相打架**。详见 §7。
8. 依赖层面**零新增**即可开工：`kotlinx-coroutines`/`Flow` 已在全仓使用（传递依赖）、zip 用 `java.util.zip.ZipInputStream`
   已有先例（`RemoteOtaUpdateCoordinator.kt:478-481`）、CRC 必须**自实现非反射 CRC-32/MPEG-2**（`java.util.zip.CRC32` 是反射式 IEEE，不能用）。

---

## 1. 勘察范围与证据方法

| 项 | 内容 |
|---|---|
| 代码 | `app/src/main/java/com/gtapp/gtmap/` 全量（重点 `device/bikelock/**`、`feature/**`、`garage/vehicle/bikelock/**`、`ota/**`） |
| 历史 | `git log --all --oneline -- '*ota*' '*dfu*'`、`git log --all -S "11110001"`、`git log --all -S dfu`、`git branch -a`、`git stash list`、`git reflog`、`git fsck --lost-found` |
| 归档 | `_attic/code/2026-10-17/`（旧代码快照）、`_attic/trash/`、`_attic/reference/` |
| 文档 | `docs/refactor/*`、`project-memory/06_BLE双链路与国产OS适配.md` |
| 外部参考 | `D:\gt_tool-20251010d\gt_tool`（记为 L）、`D:\GTproj\ota_APP\gt_tool`（G2）、`D:\GTproj\ota_APP\gt_tool187`（G1）、`D:\GTproj\ota_APP\gt_tool\gt_tool251104E.zip`（G3） |
| 方法 | 只读 grep/read；「无命中」也作为证据记录（并写清搜索范围） |

证据格式约定：`路径:行号`；路径相对仓库根，外部参考用 `L:` / `G2:` / `G3:` 前缀。

---

## 2. 现有蓝牙连接栈解剖

### 2.1 文件与职责

| 文件 | 行数 | 职责 |
|---|---|---|
| `device/bikelock/connection/BikeLockProtocol.kt` | 311 | 协议常量/UUID/帧编解码/HOTP 动态握手 |
| `device/bikelock/connection/BikeLockConnectionAdapter.kt` | 321 | 对外适配器（`DeviceConnectionSource` 契约、把 coordinator 映射成 `DeviceConnectionState`） |
| `device/bikelock/connection/internal/BikeLockGattClient.kt` | 359 | **传输层**：扫描/连接/服务发现/notify/读写（`Session`） |
| `device/bikelock/connection/internal/BikeLockConnectionFlow.kt` | 536 | **流程层**：连接→认证→首查→Ready、状态轮询、看门狗、日志/回执分发 |
| `device/bikelock/connection/internal/BikeLockCoordinator.kt` | 1403 | **协调层**：单例状态机、连接租约/模式、命令、重连、会话缓存 |
| `device/bikelock/pairing/*` | 748 | 配对 UI/适配器（与 OTA 无直接关系） |
| `device/core/DeviceConnectionResult.kt` | 358 | 设备域通用契约 + `BluetoothOperationGate` |
| `garage/navigation/FormalDeviceModules.kt` | 222 | UI 层唯一入口（object 门面），`AppContainer` 里装配 |

调用方向：`GtHtmlReplicaApp`/`MainActivityRoot` → `FormalDeviceModules` → `BikeLockPairingAdapter` →（设备域）`BikeLockConnectionAdapter` → `BikeLockCoordinator` → `BikeLockConnectionFlow` → `BikeLockGattClient.Session`。

### 2.2 传输层：`BikeLockGattClient`（原生 BluetoothGatt）

| 关注点 | 现状 | 证据 |
|---|---|---|
| 第三方库 | **无**。导入 `android.bluetooth.*` 手写回调 | `BikeLockGattClient.kt:8-19`；`app/build.gradle.kts:93-121` 依赖里无 BLE 库 |
| GATT 创建 | `connectGatt(context, autoConnect=false, callback, TRANSPORT_LE)`；`autoConnect` 恒 false | `BikeLockGattClient.kt:226-240` |
| 回调线程 | **未传 Handler ⇒ 默认 binder 回调线程**；通知在回调里 `copyOf()` 后进 `Channel(BUFFERED)` 并同步回调 | `:114-224`、`:251-252`、`:316-320` |
| 连接优先级 | 连上后立刻 `requestConnectionPriority(HIGH)`（best-effort） | `:132-141` |
| 服务发现 | 只发现并查找 **NUS 服务** `6E401521-B5A3-F393-E0A9-E50E24DCCA9E` 下的 write/notify 特征 | `:142`、`:153-172`；`BikeLockProtocol.kt:73-75` |
| 特征兜底 | 优先按 UUID，找不到则该服务下第一个可写/可 notify 的 | `:154-160` |
| MTU | **没有任何 BLE `requestMtu`/`onMtuChanged` 代码**（`app/src` 0 命中；`mtu` 唯一命中为 KCP UDP，`screencast/ScreencastSender.kt:329`）⇒ 默认 MTU 23 / 有效载荷 20B | 搜索命令见 §1 |
| notify | `setCharacteristicNotification` + 写 CCCD `00002902-…`，等 `onDescriptorWrite` 才算就绪 | `:173-206`；CCCD 常量 `:39` |
| 写 | **单槽 `pendingWrite`**：并发第二写直接失败；2s 超时；写类型按特征属性自动选择（含 `NO_RESPONSE` 时不等待回调）；**无队列、无包间隔、无重试** | `:262-302` |
| 写失败语义 | 返回 `false`，但**不主动拆链**；仅当 `isConnected==false` 才认为断线 | `:262-294`；`BikeLockCoordinator.kt:565-575` |
| GATT 133 处理 | 连接失败时反射调用 `BluetoothGatt.refresh()` 清缓存；服务/特征缺失时也刷新 | `:118`、`:161-166`、`:354-357` |
| 断开回调 | `onDisconnected(code)`，由 coordinator 决定重连 | `:304-314`；`BikeLockConnectionFlow.kt:114-119` |

> **对 OTA 的直接含义**：DFU 需要的 `MTU 131`、第二组服务（`11110001` 前缀）、CC/RC 两个新特征、
> 128B 连续写节流、`onMtuChanged` 回调，**当前传输层一个都没有**，必须扩展 `Session`（见 §6.4）。

### 2.3 流程层：`BikeLockConnectionFlow`（连接/认证/轮询）

| 关注点 | 现状 | 证据 |
|---|---|---|
| 连接流程 | Connecting → Discovering →（可选系统链路）→ Authenticating → Ready | `BikeLockConnectionFlow.kt:86-247` |
| 认证 | 静态握手 + 500ms + 动态 HOTP（同一连接上）；系统 Bond 优先走 `0x10` 身份查询 | `:129-159`；`BikeLockProtocol.kt:125-140` |
| 首查 | 连接成功后立刻查状态，失败 120ms 再查一次，仍失败判 `PROTOCOL_NO_RESPONSE` | `:195-203` |
| 状态轮询 | Ready 后每 **2000ms** 查一次：DW 先 `0x14` 再 `0x30`，BN/WS 走 `0xba`，其余先 `0x30` 再 `0x14` | `:268-328`、`:330-347`；`BikeLockCoordinator.kt:126` |
| 单次查询超时 | **800ms** | `BikeLockCoordinator.kt:120`；`Flow:289` |
| 静默判死 | 连续 **8 次**无回复 ⇒ 拆链重连 | `BikeLockCoordinator.kt:121-124`；`Flow:313-326` |
| 看门狗 | 每 **500ms** 只检查 `session.isConnected`（不推断协议静默） | `Flow:348-363` |
| 通知分发 | 通知除了给 `receive()` 消费，还会独立解析并更新 UI 状态（物理操作→UI） | `Flow:389-470` |

> **对 OTA 的直接含义**：只要连接处于 Ready，就有一个 2s 周期的 `0x14/0x30` 轮询在往 NUS 特征上写。
> OTA 必须让它停，且不能被「8 次超时判死」「看门狗」在升级期间拆链（见 §6.6）。

### 2.4 协调层：`BikeLockCoordinator`（状态/租约/命令/重连）

| 关注点 | 现状 | 证据 |
|---|---|---|
| 单例 + 主线程作用域 | `object`，`scope = SupervisorJob() + Dispatchers.Main.immediate` | `BikeLockCoordinator.kt:55-60` |
| 互斥 | `requestMutex`（写）与 `commandMutex`（写→回执窗口）；命令串行 | `:66-72`、`:552-593` |
| 连接租约 | `BikeLockConnectionLease(vehicleId,address,mode,generation)`；`generation` 递增用于丢弃旧回调 | `:88-89`、`:63-64`、`:1136-1141` |
| 连接模式 | `SYSTEM`/`APP_DIRECT` **每个进程只判定一次**，断线不切换 | `:97-108`、`:924-940`、`:1020-1033` |
| 命令 ack | 普通命令：写后 2s 内等 `vehicleResponseSequence` 变化；设置类另有 6s ack 超时；模块配置帧 `55 AA` 独立 ack | `:527-593`、`:658-694`、`:696-724`；`BikeLockConnectionFlow.kt:436-470` |
| 断线重连 | 固定 **300ms** 一轮无限重试；GATT 建连 20s 超时×2；133/8/19/22 视为瞬时错误 | `:118-119`、`:1035-1076`；`Flow:956-981` |
| 断线处理 | `handleConnectionLost`：取消所有 job、关会话、置 Disconnected、`scheduleReconnect` | `:985-1018` |
| 关会话 | `closeCurrentSession()`：清回调 + `Session.close()`（disconnect+close） | `:1078-1083` |
| 蓝牙开关 | 监听 `ACTION_STATE_CHANGED`，重新打开时恢复重连 | `:154-199` |
| 连接值/超时 | `RECONNECT_INTERVAL_MS=300`、`RECONNECT_GATT_TIMEOUT_MS=1700`（常量存在但当前流程实际用 20s 超时）、`COMMAND_RESPONSE_TIMEOUT_MS=2000` | `:118-130`；`Flow:961-968` |

> 注：`project-memory/06_BLE双链路与国产OS适配.md` 里记录的「退避阶梯 / 12s 健康超时 / SYSTEM 模式可达」是一次
> 计划性改造（文中行号对应改造前代码），**当前 HEAD 上并未完全落地**：HEAD 仍是 `RECONNECT_INTERVAL_MS = 300L`
> （`BikeLockCoordinator.kt:118`）、`PROTOCOL_HEALTH_RECONNECT_THRESHOLD = 8` 次×2s（`:121-124`）、
> `sessionConnectionModes` 一次性判定（`:924-940`）。OTA 设计必须以**当前代码**为准，别按该文档的行号找代码。

### 2.5 设备域契约与装配

| 件 | 说明 | 证据 |
|---|---|---|
| `DeviceConnectionSource/State/Result` | 设备域通用契约（连接态、错误码 `DeviceErrorCode`、`DeviceIdentity` 含 `firmwareVersion` 字段） | `device/core/DeviceConnectionResult.kt:15-146`、`:180-214`、`:304-357` |
| `BluetoothOperationGate` | **只串行化 `connectGatt` 那一瞬**，避免车锁/仪表同时建链触发 133；不覆盖发现/认证 | `DeviceConnectionResult.kt:279-301`；`BikeLockGattClient.kt:229` |
| `BikeLockConnectionAdapter` | 把旧单例映射成产品中性契约；`DeviceErrorCode`/`DeviceConnectionState` 的映射点 | `BikeLockConnectionAdapter.kt:45-80` 起 |
| `FormalDeviceModules` | UI 层唯一设备门面（`bikeLock`/`instrument`/`tbox` 三个适配器）；新模块应在同类位置挂一个门面方法 | `garage/navigation/FormalDeviceModules.kt:37-108` |
| `AppContainer` | 手写 DI：`bikeLockConnection`、`vehicleActivation`、`tboxRuntimeAdapter` 等 lazy 装配 | `AppContainer.kt:37-50` |
| `GtMapApplication` | `onCreate` 只建 `AppContainer`，无 BLE 初始化 | `GtMapApplication.kt:15-27` |

### 2.6 「独占连接 / 暂停轮询」现状评估

**结论：没有现成机制，但有可借用的先例与挂点。**

| 需求 | 现状 | 最接近的先例/挂点 |
|---|---|---|
| 暂停 0x14 轮询 | 仅 `sendCommand` 内：进入前 cancel `vehicleStateMonitorJob`，`finally` 里重启 | `BikeLockCoordinator.kt:549-551`、`:585-590` |
| 暂停自动重连 | 无开关；`handleConnectionLost`/`scheduleReconnect` 无条件执行 | `:985-1076` |
| 独占 GATT | 无「租约/会话锁」概念；只有 `commandMutex` 串行命令 | `:69-72` |
| 禁止其他命令 | 无；UI 任意按钮都能 `sendCommand` | `:527-593` |
| 断开普通连接 | `disconnect()` 会 `closeCurrentSession()`，**会把 GATT 整个关掉** | `:734-766` |
| 连接模式保护 | `sessionConnectionModes` 进程级缓存，OTA 后重连仍用同一模式 | `:106`、`:924-940` |
| 前台服务 | 只有一个投屏 `ScreenCaptureService`（`android:foregroundServiceType="dataSync\|location\|mediaProjection"`），**没有为 BLE 长任务准备的前台服务** | `AndroidManifest.xml` application 段 |

---

## 3. 上一轮 OTA 移植痕迹排查（重点：**不存在可复用的 Kotlin 代码**）

### 3.1 仓库内 / git 历史 / 归档的负向结论

| 检索 | 结果 | 结论 |
|---|---|---|
| `grep -ril "dfu\|11110001\|firmware\|ota" app/src docs _attic` | `app/src` 命中集中在 `com.gtapp.gtmap.ota`（App/仪表 OTA）与个别日志/升级文案；`11110001` / `dfu` **0 命中** | 无 BLE DFU 实现 |
| `git log --all --oneline -- '*ota*' '*dfu*'` | 9 条，全是「App/仪表 OTA 卡片/HTTP 客户端/远端版本查询」 | 与 BLE DFU 无关 |
| `git log --all -S "11110001" --oneline` | **0 条** | 协议从未进过本仓库 |
| `git log --all -S "dfu" --oneline -i` | 4 条（`Initial commit`/`Restore...`/`chore: purge logs...`），是脚本/清理快照 | 无实现提交 |
| `git branch -a` / `git stash list` / `git reflog` / `git fsck --lost-found` | 仅 `main` 与 `refactor/baseline`；无 stash；reflog 无 OTA 分支；dangling 全是普通 blob | 没有「失败后被丢弃」的分支 |
| `_attic/code/2026-10-17/`（旧代码快照） | 与仓库同代，无 `ota`/`dfu` 设备域代码 | 无残留 |
| `_attic/trash/2026-10-17/docs/OTA_ESP32_PSEUDOCODE.md`（622 行） | **ESP32 侧** OTA 伪代码（Wi-Fi/BLE 双通道、BEGIN/DATA/END、双 bank 回滚） | 与本次 Goodix DFU（`11110001`/`config.txt`/`dfu_setting.dat`）**不是同一协议**，只能参考「双银行回滚」思路（该文档 `:78-123`、`:530-563`） |

`com.gtapp.gtmap.ota` 的真实职责（易与 DFU 混淆，务必区分）：

| 文件 | 作用 | 证据 |
|---|---|---|
| `ota/OtaUpdateCoordinator.kt` | 选择本地 OTA 包（**这是仪表/App 的包，不是 BLE 模组固件**）→ 缓存 → 通过局域网 HTTP 上传到仪表 `37024` 端口 | `:56-66`（`OTA_HTTP_PORT=37024`）、`:68-101`、`:103-140` |
| `ota/RemoteOtaUpdateCoordinator.kt` | 远端 manifest 拉取、解密、zip 解包、下载 | `:288-294`、`:478-481`（`ZipInputStream`） |
| `update/AppUpdateCoordinator.kt` | App 自身安装包更新 | 文件存在 |
| UI | 设置页「高级选项」里的 `OtaUpdateCardReplica` | `AdvancedOptionsScreen.kt:1196-1252` |

> 注意：`app/src/main/java/com/gtapp/gtmap/feature/ota/` **目录存在但为空**（0 文件）。历史提交说明
> `feature/ota/OtaUpdateCard.kt` 曾被拆出后又合并回 `AdvancedOptionsScreen`（`git log` 中 `439f109`/`722d80f`）。
> 这个空目录正好可以给新的 BLE 固件 OTA UI 用（见 §6.1），但建议在包级 KDoc 里写清它与根 `ota/` 的区别。

### 3.2 「上一轮移植」究竟是什么

用户说的「之前自己尝试移植过但失败了，似乎是时序问题」，在本仓库**没有留下 Kotlin 代码**。
可考的证据链指向：**把仓库外的旧 Uniapp（`gt_tool`）DFU 流程手工搬到 Android**，失败后没有落到 `app/src`。
因此本节把「旧工具侧最可能被搬错的点」列为移植基线，配合 `legacy_runtime_notes.md` §5 使用。

旧工具三代/四份副本（详见同批 task-1 笔记 §6）：`G1=gt_tool187`、`L=gt_tool-20251010d\gt_tool`、
`G2=GTproj\ota_APP\gt_tool`、`G3=gt_tool251104E.zip`。DFU 协议参数在三代中**冻结**，唯一实质时序改动是
GAP max conn interval `0x18`(30ms) → `0x09`(11.25ms)（`L:gmDFU.js:493-496` vs `G2:585`）。这是「时序敏感」的最强证据。

本次勘察亲自核验到的协议事实（用于类签名，行号按 `L:`）：

| 事实 | 值/形状 | 证据 |
|---|---|---|
| DFU 服务 | UUID 前缀 `11110001`（旧工具只按前缀匹配，完整 UUID 待抓包确认） | `L:Bluetooth.js:609`、`577` |
| NUS 服务 | `0x1521`（对应本仓库 `6E401521-…`） | `L:Bluetooth.js:362`、`584`；`BikeLockProtocol.kt:73` |
| CC 特征 | `properties.notify && properties.write` | `L:Bluetooth.js:646-652` |
| RC 特征 | `properties.write && !properties.notify` | `L:Bluetooth.js:653-656` |
| CC 命令帧 | `0x01`=9B GAP；`0x02`=3B MTU；`0x03`=17B 固件信息；`0x04`=5B 签名文件大小；`0x05`=13B 块头；`0x06`/`0x07`=1B | `L:gmDFU.js:492-500`、`:522-523`、`:565-574`、`:600-604`、`:665-673`、`:723`、`:752` |
| `0x03` 帧 | 16B 大端，旧代码后三次 `setUint32` 都写 offset 4 ⇒ 实际 `APP1_SIZE ‖ 00000002 ‖ 00000000 ‖ 00000000` | `L:gmDFU.js:557-560,565-574` |
| `0x05` 帧 | `offset(4B BE) ‖ len(4B BE) ‖ blockCrc32(4B BE)` | `L:gmDFU.js:657-673` |
| 通知语义 | `<cmd> <status>`，成功 `status==0`；**`0x03` 特例**：判定 `array[13]∈{1,2}` 决定写 APP1/APP2 | `L:gmDFU.js:196-242` |
| 分块 | 每块 2048B；RC 每包 **128B**；每块 `ceil(len/128)` 包；`offset += 2048` 由 `0x05` ack 驱动 | `L:gmDFU.js:643-651`、`:689-694`、`:223-226`；`L:Bluetooth.js:740-745` |
| 节流 | CC 写成功后 **25ms**；RC 写成功后 **35ms** | `L:Bluetooth.js:711-716`、`:740-745` |
| 魔法延时 | 订阅后 **2500ms** 发 `0x01`；`setMTU(131)` 后 **1000ms** 发 `0x02`；`0x04` 后 **500ms** 发 RC(116B)；`0x05` 后 **360ms** 发 RC；最后一块后 **1200ms** 发 `0x06`；`0x06` ack 后 **1200ms** 发 `0x07` | `L:gmDFU.js:480-482`、`:531-544`、`:616-624`、`:686-711`、`:733-741`、`:762-770` |
| ack 轮询 | 100ms × 200 = **20s** 超时；状态变量 `dfuCcCmd/dfuCcVal` 粘性 | `L:gmDFU.js:243-284` |
| CRC | 非反射 **CRC-32/MPEG-2**（poly `0x04C11DB7`，init `0xFFFFFFFF`，无 final xor），**不是** zlib/`java.util.zip.CRC32` | `L:utils.js:33-78`（同批 task-2 笔记会给出复算结论） |
| 双 bank 语义 | `0x03` 后设备回 `1`/`2` 表示写哪个非运行 bank；`ImageUpdate.bin` 只参与 `0x03` 的 size/version 字段，**从不传输** | `L:gmDFU.js:196-226`、`:557-574` |

### 3.3 与本仓库代码绑定的「移植失败点」排序

> 前 5 条本质来自旧工具（同批 task-1 笔记 §5 有完整论证），这里只补「落到本仓库现有栈上会怎样」。

| # | 失败点 | 落到 GTMAP2 的症状 | 规避 |
|---|---|---|---|
| 1 | **流程被启动两次**（旧工具 `devInit` 里先 `startDfu()`，外层又调一次；靠 `return resolve(res)` 的 ReferenceError 才没双启，`L:gmDFU.js:188-189` + `L:pages/index/index.vue:626-627`） | 若移植时写成「进入页面 → `LaunchedEffect` 启动」+「ViewModel init 也启动」，会出现两套 notify 消费者抢同一批帧、offset 跳块 | 引擎只允许 `start()` 一次（状态机 `Idle→…` 原子迁移）；UI 用 `LaunchEffect` 只读状态，不触发启动 |
| 2 | **MTU 131 时机 + 128B 写**（旧工具先 `setBLEMTU(131)`、等 1000ms 再发 `0x02`；本仓库 `Session` 根本不能 requestMtu） | 默认 MTU 23 ⇒ 写 128B 直接失败/截断；或没有 `onMtuChanged` 就发 `0x02`，设备回失败 | 以 `onMtuChanged` 回调为准，拿到实际 MTU 后再发 `0x02`；`mtu < 131` 时**明确失败并提示机型不支持**，不要偷偷拆包 |
| 3 | **写类型 / 节流**（旧工具 CC/RC 都走「写成功回调 + 25/35ms」） | 若 RC 误用 `WRITE_TYPE_NO_RESPONSE` 且无节流 ⇒ 16 包瞬间灌入 → 设备 CRC/长度校验失败或断连 | 先 dump 特征属性；优先 **with response**；每包后 `delay(≥35ms)`；见 §6.4 传输层 API |
| 4 | **魔法延时被「优化」掉**（2500/1000/500/360/1200/1200） | 表现为「一按开始就没反应」「第一块必失败」「验证/激活超时」——很像用户描述的「时序问题」 | 全部保留为可配置常量（`OtaTimingConfig`），先照搬旧值，再按 §6.5 表逐项二分压缩 |
| 5 | **ack 早于等待者 → 丢通知**（旧工具靠 25ms/360ms 窗口 + 粘性状态变量「恰好」覆盖） | Kotlin 写成「先写命令、再挂 `Channel.receive()`」会偶发 20s 超时 | 传输层必须**可重放最近一条通知**（`StateFlow`/带缓存 Channel），并在**写之前**建立等待 |
| 6 | **本仓库特有：现有 `Session` 不暴露 gatt、不在同一连接上二次发现服务、且没有写队列** | 想「新开一条 GATT 去做 DFU」会和现有会话抢链路（GATT 133 风险，`DeviceConnectionResult.kt:279-284` 注释即为此坑） | 走「独占租约 + 复用同一 Session」方案（§6.6），给 `Session` 补 5 个 API（§6.4） |

---

## 4. UI / 导航现状与 OTA 入口设计

### 4.1 页面与路由机制（没有 navigation-compose）

| 机制 | 现状 | 证据 |
|---|---|---|
| 顶层路由 | `enum class FormalGarageRoute { Garage, Vehicle }` + `var selectedRoute by remember` + `when(selectedRoute)` | `garage/navigation/FormalDeviceModules.kt:110-113`；`GtHtmlReplicaApp.kt:412`、`:1254`、`:1469` |
| 车辆页 | `FormalGarageRoute.Vehicle` 分支里构造 `BikeLockBrandPageArgs` 并调用 `BikeLockBrandScreen(args)` | `GtHtmlReplicaApp.kt:1469-1502` |
| 品牌页分发 | `when(vehicleBrand)` → `DwBikeLockPage`/`TnBikeLockPage`/…（每品牌独立文件） | `garage/vehicle/bikelock/BikeLockBrandScreen.kt:220-239` |
| 车辆设置页 | **同一页面内的全屏覆盖层**：`settingsPageOpen` 布尔 + `AnimatedVisibility(slideInHorizontally)` + `BikeLockSettingsPage` | `BikeLockPageFrame.kt:175`、`:563-598`（入口行「车辆设置」）、`:686-703` |
| 仪表管理/TBOX 管理 | 同样是布尔覆盖层 | `BikeLockPageFrame.kt:176-177`、`:698-699` |
| 通用全屏容器 | `FullScreenPanel` / `HtmlCard` / `SectionTitle` / `GtDialog` | `ui/component/GtSurfaces.kt:40,91,131`；`ui/component/GtOverlays.kt:189` |

> 结论：OTA 页**不要引入导航库**，照抄「`BikeLockPageFrame` 内布尔 + `AnimatedVisibility` 全屏层」即可，
> 天然获得返回手势（`BackHandler`，见 `BikeLockSettingsPage` 的 `BackHandler(onBack=...)`，`BikeLockSettingsComponents.kt:227`）。

### 4.2 推荐入口：车辆设置页新增一行

现有设置页结构（`BikeLockSettingsComponents.kt:217-289`）：

```
「车辆设置 {品牌}」标题
└─ HostSettingsCard(args)                        // 车辆状态/震动灵敏度/感应距离/…（私有组件）
├─ [投屏仪表管理]  ← BikeLockSettingsRow          // args.hasInstrumentModule 时
├─ [投屏仪表重配]
├─ [4G/GPS 模块 管理]                            // args.hasTboxModule 时
└─ [4G/GPS 模块 重配]
```

`BikeLockSettingsRow(icon, title, subtitle, darkMode, onClick)` 是 `internal` 可复用组件
（`BikeLockSettingsComponents.kt:955-981`），**新增一行成本最低**：

```kotlin
// 建议插在 BikeLockSettingsComponents.kt:BikeLockSettingsPage() 内、HostSettingsCard 之后
BikeLockSettingsRow(
    Icons.Default.SystemUpdate,          // 或 Icons.Default.Memory / Icons.Default.Bluetooth
    "蓝牙固件升级",
    "通过蓝牙直接升级车锁蓝牙模组固件（升级期间请保持车辆通电）",
    args.darkMode,
    args.onOpenFirmwareOta,
)
```

入口链路（需要补的参数见 §6.4）：

```
BikeLockSettingsPage(onOpenFirmwareOta)
  → BikeLockBrandPageArgs.onOpenFirmwareOta（新增字段）
  → GtHtmlReplicaApp 构造 args 时传 { bikeLockOtaOpen = true }
  → BikeLockPageFrame 内 AnimatedVisibility(visible = bikeLockOtaOpen) { FirmwareOtaScreen(...) }
```

> 备选入口：车控页（`BikeLockPageFrame` 主内容区）放「升级」卡片；不推荐——设置页更符合「低频高风险操作」。
> 另一个约束：`BikeLockSettingsPage` 是**所有品牌页共用**，加在这里等于所有品牌都能看到入口；
> 若只想对特定品牌开放，用 `args.vehicleBrand` 判断（现有 `DwBikeLockPage.kt:226` 之类的品牌分支即先例）。

### 4.3 全屏 OTA 页样式复用

| 要素 | 复用点 | 证据 |
|---|---|---|
| 页面背景/标题色 | `HtmlReplicaColors.SurfaceDark/SurfaceLight`、`SubtitleDark/SubtitleLight` | `BikeLockSettingsComponents.kt:231-233` |
| 卡片 | `bikeLockCardModifier(darkMode)` / `nightSurfaceBorder` / `nightSurfaceShadow` | `BikeLockSettingsComponents.kt:272-279`；`BikeLockPageFrame.kt:564-572` |
| 主按钮 | `HtmlReplicaColors.Primary` + `BikeLockButtonShape` | `BikeLockSettingsComponents.kt:351-358` |
| 进度条 | 现有 OTA 卡片已有进度条/阶段色实现可抄 | `AdvancedOptionsScreen.kt:1204-1210`、`:1255-1300` |
| 危险提示文案 | 「升级期间屏幕将黑屏…切勿断电」参考 `Downloads\ota_upgrade_screen.html` / `clean_ota_update.html`（设计稿） | 外部文件 |
| 深色模式 | 一律走 `args.darkMode`，不要自判 | 全仓惯例 |

### 4.4 文件选择：已有 OpenDocument 先例（直接复用）

| 现状 | 证据 |
|---|---|
| 设置页 OTA 已有 launcher：`ActivityResultContracts.OpenDocument()`，选中后 `takePersistableUriPermission` 再交给 coordinator | `feature/home/MainActivityRoot.kt:636-649` |
| 启动 MIME 列表（二进制 + `*/*` 兜底） | `MainActivityRoot.kt:1686-1695`（`onSelectOtaFile`） |
| Uri→文件名/大小读取的先例 | `ota/OtaUpdateCoordinator.kt` 内 `OpenableColumns`/`prepareFile`（`:8-27`、`:140+`） |

> OTA 固件包是 **zip**，但 Android 文件选择器对 zip 的 MIME 识别不稳定，建议
> `arrayOf("application/zip", "application/octet-stream", "*/*")`；拿到 Uri 后**按内容魔数 `PK\x03\x04` 校验**，
> 不要只信 MIME/后缀。

### 4.5 权限与 Android 版本适配

| 权限 | 现状 | 证据 |
|---|---|---|
| `BLUETOOTH_SCAN`（`neverForLocation`）/`BLUETOOTH_CONNECT` | 已声明（Android 12+） | `AndroidManifest.xml:14-17` |
| `BLUETOOTH`/`BLUETOOTH_ADMIN`（`maxSdkVersion=30`） | 已声明 | `AndroidManifest.xml:20-25` |
| `ACCESS_FINE_LOCATION` | 已声明（Android 11 及以下扫描需要） | `AndroidManifest.xml:9-10` |
| `WAKE_LOCK` | 已声明 | `AndroidManifest.xml:19` |
| `POST_NOTIFICATIONS` | 已声明（若做进度通知） | `AndroidManifest.xml:31` |
| 存储 | **不需要**：走 SAF（OpenDocument）拿 Uri；`WRITE_EXTERNAL_STORAGE` 虽声明但不要用于 OTA | `AndroidManifest.xml:26` |
| 运行时申请 | 已有统一权限门禁（`MainActivityPermissions`/`MainActivityRoot`），OTA 复用即可，**不要自建申请流程** | `MainActivityRoot.kt:394-649` 附近 |

结论：**OTA 不需要新增任何权限**；唯一可能需要新增的是「前台服务」声明（若要抗后台被杀），见 §7。

---

## 5. 构建与依赖评估

| 项 | 值 | 证据 |
|---|---|---|
| 插件 | AGP `8.10.1`、Kotlin `2.0.21`、Compose 编译器插件、KSP | `gradle/libs.versions.toml:2-6,22-25` |
| compileSdk / minSdk / targetSdk | **36 / 24 / 35** | `app/build.gradle.kts:43,47,48` |
| JVM target | 11 | `app/build.gradle.kts:72` |
| Compose BOM | `2024.09.00`（material3） | `gradle/libs.versions.toml:10` |
| coroutines/Flow | **未显式声明**，靠 `lifecycle-runtime-ktx`/Compose 传递；全仓大量 `kotlinx.coroutines` import 证明可用 | `app/build.gradle.kts:93-107`；任意 coordinator 文件 |
| Room/KSP | 有（车辆库） | `app/build.gradle.kts:104-106` |
| DataStore | **无**（全仓 `SharedPreferences`，见 `AccountStore`/`CastSettings`/`GeneralSettings`） | grep `DataStore` 0 命中；`AccountStore.kt:28` |
| zip | **无第三方库**，标准库即可；已有 `ZipInputStream` 先例 | `ota/RemoteOtaUpdateCoordinator.kt:32,478-481` |
| CRC | 标准库 `java.util.zip.CRC32` 是**反射式 IEEE**，与本协议 **CRC-32/MPEG-2（非反射）** 不同 ⇒ **必须自实现**查表 | 外部 `L:utils.js:33-78`；同批 task-2 |
| 单测 | JUnit4（`libs.junit`），纯 JVM 测试目录 `app/src/test/java/com/gtapp/gtmap/`，已有协议纯函数测试先例 | `gradle/libs.versions.toml:11,14`；`app/src/test/java/com/gtapp/gtmap/bikelock/BikeLockProtocolTest.kt`、`BikeLockConnectionModePolicyTest.kt` |
| coroutines-test | **没有**；若引擎测试要跑 `runTest` 需新增 `kotlinx-coroutines-test`，否则用「纯状态机 + 假时钟/假传输」避免协程测试依赖 | `app/build.gradle.kts:115-121` |

> 结论：BLE DFU 模块**不需要新增任何运行时依赖**；建议新增的只有测试依赖（可选）。

---

## 6. 建议落点：目录树 + 关键类签名 + 隔离方案

### 6.1 包结构决策

| 层 | 落点 | 理由 |
|---|---|---|
| 协议/包解析/引擎/传输 | `device/ota/`（新包） | 这是**设备域**逻辑，与 `device/bikelock`、`device/instrument`、`device/tbox` 平级；仓库边界规范明确「设备协议不进 UI/业务层」（各文件头 KDoc，如 `BikeLockProtocol.kt:1-5`、`FormalDeviceModules.kt:1-5`） |
| UI | `feature/ota/`（已存在且为空） | 仓库惯例 `feature/<域>/XxxScreen.kt`；同域 `feature/settings/AdvancedOptionsScreen.kt`、`feature/screencast/StreamStatusScreen.kt` 都是这个形状 |
| 与根 `ota/` 的关系 | **不要放进去** | 根 `ota/` 是「App/仪表 OTA（HTTP `37024`）」，语义不同；放一起会让后人误以为同一条链路。建议在 `device/ota` 与 `feature/ota` 的文件头写清「BLE 模组固件 DFU，对应旧 gt_tool；不同于 `com.gtapp.gtmap.ota`（App/仪表 OTA）」 |
| 设备域门面 | `garage/navigation/FormalDeviceModules.kt` 加 `ota*` 委托 | 与 `bikeLockState`/`instrumentState`/`tboxState` 同级（`:37-108`） |
| DI | `AppContainer` 加 lazy | 与 `bikeLockConnection`/`tboxRuntimeAdapter` 同级（`AppContainer.kt:37-50`） |

### 6.2 目录树

```text
app/src/main/java/com/gtapp/gtmap/
├── device/ota/                                   # 设备域：纯逻辑，可在 JVM 单测
│   ├── protocol/
│   │   ├── OtaProtocol.kt                        # 常量 + 帧编码 + 通知解析
│   │   ├── OtaCrc32.kt                           # CRC-32/MPEG-2（非反射查表）
│   │   └── OtaNotification.kt                    # data class
│   ├── packagefmt/
│   │   ├── OtaPackage.kt                         # 解析结果模型
│   │   └── OtaPackageParser.kt                   # zip → config.txt/dfu_setting.dat/APP*.bin/ImageUpdate.bin
│   ├── transport/
│   │   ├── OtaGattTransport.kt                   # 接口（Driver seam，便于 fake 测试）
│   │   └── BikeLockOtaTransport.kt               # 实现：包住 BikeLockGattClient.Session
│   ├── engine/
│   │   ├── OtaStep.kt                            # 8 步枚举 + 状态迁移合法性
│   │   ├── OtaTimingConfig.kt                    # 全部魔法延时（默认照搬旧工具）
│   │   ├── OtaProgress.kt                        # 进度事件
│   │   └── OtaSession.kt                         # 8 步状态机 + 超时/重试（无 Android 依赖）
│   ├── OtaScanner.kt                             # 找目标锁 / 预检 DFU 服务是否可发现
│   ├── OtaPackageStore.kt                        # 导入包落到 filesDir/ota，按 SHA-256 去重
│   ├── OtaCoordinator.kt                         # 单例：独占租约、生命周期、StateFlow
│   └── OtaUiState.kt                             # 与现有 Coordinator 风格一致的 UiState
├── feature/ota/                                  # UI（目录已存在、当前为空）
│   ├── FirmwareOtaScreen.kt                      # 全屏页（选包/预检/进度/危险提示/结果）
│   ├── FirmwareOtaEntryRow.kt                    # 设置页那一行（可选，也可直接用 BikeLockSettingsRow）
│   └── FirmwareOtaDialogs.kt                     # 二次确认/失败详情（可选）
└── (测试) app/src/test/java/com/gtapp/gtmap/device/ota/
    ├── OtaCrc32Test.kt                           # 标准向量 + 与 dfu_setting.dat 尾部 CRC 对照
    ├── OtaProtocolTest.kt                        # 帧字节逐字节断言（对照旧工具帧）
    ├── OtaPackageParserTest.kt                   # 真包 + 损坏包
    └── OtaSessionStateMachineTest.kt             # FakeTransport 跑通 8 步/超时/断线
```

### 6.3 关键类签名（建议实现形态）

> 原则：**引擎不碰 Android、传输层不碰状态机、UI 不碰 GATT**。
> 协程用 `suspend` + `Flow`，所有等待都有超时；「设备准备窗」用显式 `delay`，不用事件代替（见 §3.3 #4）。

```kotlin
// device/ota/protocol/OtaCrc32.kt —— 注意：不是 java.util.zip.CRC32
object OtaCrc32 {
    /** CRC-32/MPEG-2: poly=0x04C11DB7, init=0xFFFFFFFF, refin=false, refout=false, xorout=0x00000000 */
    fun of(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size): Long

    /** 测试/抓包对照用：0x00000000-0x000000FF 的经典向量 */
    fun ofAscii(text: String): Long
}
```

```kotlin
// device/ota/protocol/OtaProtocol.kt
object OtaProtocol {
    /** 旧工具按前缀匹配，完整 UUID 需抓包确认；实现里用「前 8 位匹配」兜底 */
    const val DFU_SERVICE_PREFIX = "11110001"
    const val NUS_SERVICE_UUID = "6E401521-B5A3-F393-E0A9-E50E24DCCA9E"   // 与 BikeLockProtocol.SERVICE_UUID 一致
    const val GATT_MTU = 131
    const val NEGOTIATED_MTU_MIN = 131                                  // 低于此值直接失败，不拆包
    const val PAYLOAD_SIZE = 128
    const val BLOCK_SIZE = 2048

    const val CMD_SET_GAP = 0x01
    const val CMD_SET_MTU = 0x02
    const val CMD_SYNC_FIRMWARE_INFO = 0x03
    const val CMD_SEND_SIGNATURE_SIZE = 0x04
    const val CMD_SEND_BLOCK_HEADER = 0x05
    const val CMD_VALIDATE = 0x06
    const val CMD_ACTIVATE = 0x07

    fun gapFrame(minInterval: Int = 0x0006, maxInterval: Int = 0x0009,
                 slaveLatency: Int = 0x0003, supervisionTimeout: Int = 0x03E8): ByteArray
    fun mtuFrame(mtu: Int = GATT_MTU): ByteArray
    fun firmwareInfoFrame(app1Size: Int, app2Size: Int,
                          imageUpdateSize: Int, imageUpdateVersion: Int): ByteArray
    fun signatureSizeFrame(dfuSettingSize: Int): ByteArray
    fun blockHeaderFrame(offset: Int, length: Int, blockCrc32: Long): ByteArray
    fun validateFrame(): ByteArray
    fun activateFrame(): ByteArray

    /** <cmd, status, bankMode?>；0x03 特例用 array[13] 判 APP1/APP2 */
    fun parseNotification(bytes: ByteArray): OtaNotification?
}

data class OtaNotification(val command: Int, val status: Int, val bankMode: Int? = null) {
    val isOk: Boolean get() = status == 0
}
```

```kotlin
// device/ota/packagefmt/OtaPackage.kt
data class OtaConfig(
    val app1Start: Long, val app1Version: Int, val app1Size: Int,
    val app2Start: Long, val app2Version: Int, val app2Size: Int,
    val imageUpdateStart: Long, val imageUpdateSize: Int, val imageUpdateVersion: Int,
)

enum class OtaBank { APP1, APP2 }

data class OtaPackage(
    val sourceName: String,
    val sourceSha256: String,
    val config: OtaConfig,
    val dfuSetting: ByteArray,        // 116B，CRC 尾随 4B（同批 task-2 复算确认）
    val app1: ByteArray,
    val app2: ByteArray,
    val imageUpdate: ByteArray,
) {
    /** 只做一致性校验：config 里的 size 必须与 bin 实际长度一致 */
    fun validate(): OtaPackageValidation
    /** 依据设备回报的 0x03 bankMode(1/2) 选目标 bank */
    fun bankFor(mode: Int): OtaBank
    fun bytesFor(bank: OtaBank): ByteArray
}

sealed interface OtaParseResult {
    data class Success(val pkg: OtaPackage) : OtaParseResult
    data class Failure(val code: OtaParseError, val detail: String) : OtaParseResult
}
```

```kotlin
// device/ota/packagefmt/OtaPackageParser.kt
class OtaPackageParser(
    private val maxPackageBytes: Long = 16L * 1024 * 1024,   // 旧包 ~130KB，留足余量但防zip炸弹
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun parse(context: Context, uri: Uri): OtaParseResult
    suspend fun parse(file: File): OtaParseResult
    /** 纯流版本，便于单测 */
    fun parse(input: InputStream, displayName: String): OtaParseResult
}
```

```kotlin
// device/ota/transport/OtaGattTransport.kt —— Driver 抽象，测试用 Fake
interface OtaGattTransport {
    /** 协商 MTU；返回实际值（来自 onMtuChanged），低于 NEGOTIATED_MTU_MIN 视为失败 */
    suspend fun requestMtu(target: Int = OtaProtocol.GATT_MTU): Int
    /** 在既有 GATT 上二次发现 DFU 服务，返回 CC/RC 特征句柄；找不到返回 null */
    suspend fun discoverDfuChannels(): DfuChannels?
    /** 订阅 CC notify（写 CCCD 并等 onDescriptorWrite） */
    suspend fun subscribeCc(): Boolean
    /** CC 写：with response，写完已含 ~25ms 间隔 */
    suspend fun writeCc(bytes: ByteArray): Boolean
    /** RC 写：按 128B 原样写，写完已含 ~35ms 间隔 */
    suspend fun writeRc(bytes: ByteArray): Boolean
    /** 可重放通知源：先订阅再写命令；允许重复读最近一条（粘性） */
    fun notifications(): Flow<OtaNotification>
    fun close()
}

data class DfuChannels(val cc: Any, val rc: Any)   // 类型由实现决定（BluetoothGattCharacteristic）
```

```kotlin
// device/ota/engine/OtaSession.kt —— 无 Android 依赖，可 JVM 单测
class OtaSession(
    private val transport: OtaGattTransport,
    private val timing: OtaTimingConfig = OtaTimingConfig.legacySafe,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** 8 步状态机；幂等：重复 start 直接返回 Busy */
    suspend fun run(pkg: OtaPackage, onProgress: (OtaProgress) -> Unit): OtaResult
    val step: OtaStep
}

enum class OtaStep { IDLE, PREPARE, SET_GAP, SET_MTU, SYNC_INFO, SEND_SIGNATURE, SEND_BLOCKS, VALIDATE, ACTIVATE, AWAIT_REBOOT, DONE, FAILED }

sealed interface OtaResult {
    data class Success(val bank: OtaBank, val elapsedMillis: Long) : OtaResult
    data class Failed(val step: OtaStep, val code: OtaErrorCode, val detail: String) : OtaResult
    data object Cancelled : OtaResult
}
```

```kotlin
// device/ota/engine/OtaTimingConfig.kt —— 全部来自旧工具，默认值先照搬
data class OtaTimingConfig(
    val afterSubscribeMillis: Long = 2500,      // L:gmDFU.js:480-482
    val afterSetMtuMillis: Long = 1000,         // L:gmDFU.js:531-544（实现里改成 onMtuChanged 后 +300ms 兜底）
    val afterSignatureSizeMillis: Long = 500,   // L:gmDFU.js:616-624
    val afterBlockHeaderMillis: Long = 360,     // L:gmDFU.js:686-711
    val afterValidateMillis: Long = 1200,       // L:gmDFU.js:733-741
    val afterActivateMillis: Long = 1200,       // L:gmDFU.js:762-770
    val ccWriteGapMillis: Long = 25,            // L:Bluetooth.js:711-716
    val rcWriteGapMillis: Long = 35,            // L:Bluetooth.js:740-745
    val ackTimeoutMillis: Long = 20_000,        // L:gmDFU.js:243-284
    val ackPollMillis: Long = 20,               // 旧工具 100ms 轮询；事件驱动后可缩短
)
```

```kotlin
// device/ota/OtaCoordinator.kt —— 对齐 BikeLockCoordinator 的单例风格（比 ViewModel 更贴合本仓库）
object OtaCoordinator {
    val state: StateFlow<OtaUiState>

    fun initialize(context: Context)
    fun selectPackage(context: Context, uri: Uri)   // 异步解析 + 缓存 + SHA-256
    fun start(vehicleAddress: String)               // 前置：车锁 Ready、包已就绪、电量阈值
    fun cancel()
    fun onDeviceRebooted()                          // 供重连流程回调
    fun dismissError()
}
```

```kotlin
// device/ota/OtaUiState.kt —— 字段风格对齐 BikeLockUiState / OtaUpdateUiState
data class OtaUiState(
    val stage: OtaStage = OtaStage.Idle,
    val step: OtaStep? = null,
    val selectedFileName: String? = null,
    val packageSize: Long = 0L,
    val packageSha256: String? = null,
    val targetVersion: String? = null,          // 来自 config.txt 的 APP1_VERSION/APP2_VERSION
    val progressPercent: Int = 0,
    val sentBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val statusText: String = "未选择固件包",
    val error: OtaUiError? = null,
    val batteryVoltage: Double? = null,
    val connected: Boolean = false,
)

sealed interface OtaUiError {
    data class PackageInvalid(val detail: String) : OtaUiError
    data class BluetoothUnavailable(val detail: String) : OtaUiError
    data class MtuTooSmall(val negotiated: Int) : OtaUiError
    data class StepTimeout(val step: OtaStep) : OtaUiError
    data class DeviceRejected(val step: OtaStep, val status: Int) : OtaUiError
    data class Disconnected(val step: OtaStep) : OtaUiError
}
```

```kotlin
// feature/ota/FirmwareOtaScreen.kt —— 纯展示，状态/动作全部来自参数（现有 UI 风格）
@Composable
internal fun FirmwareOtaScreen(
    state: OtaUiState,
    darkMode: Boolean,
    onPickPackage: () -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
    onDismissError: () -> Unit,
)
```

### 6.4 对现有栈的最小改动清单（只增不改语义）

| # | 文件 | 改动 | 目的 | 风险 |
|---|---|---|---|---|
| 1 | `BikeLockGattClient.kt` | `Session` 增加：`internal val gatt: BluetoothGatt`、`internal val writeCharacteristic` 访问器（或 `fun borrowGatt()`） | 让 OTA 能在同一连接上二次发现 DFU 服务 | 低（只读暴露） |
| 2 | 同上 | 增加 `suspend fun requestMtu(target: Int): Int`（回调 `onMtuChanged`，超时 3s 返回当前值）；增加 `onMtuChanged` override | MTU 131 协商 | 中（会影响该设备后续所有写；但现有协议帧都 <20B，不受影响） |
| 3 | 同上 | 增加 `suspend fun discoverService(prefix: String): BluetoothGattService?` 或 `fun characteristicOf(uuid)`；`Session` 缓存 `BluetoothGatt` 特征表 | 找到 CC/RC | 低 |
| 4 | 同上 | 增加 `suspend fun writeRaw(characteristic, bytes, writeType)`（绕过 NUS `writeCharacteristic` 字段） | CC/RC 写 + 每包节流 | 低（独立方法，不影响 NUS 写） |
| 5 | `BikeLockCoordinator.kt` | 增加 `fun beginOtaLease(address: String): BikeLockGattClient.Session?` / `fun endOtaLease(reconnect: Boolean, expectDeviceReboot: Boolean = false)`；新增 `otaLease` 字段；在 `handleConnectionLost`/`scheduleReconnect`/`startVehicleStateMonitor`/`refreshVehicleStateInternal`/`sendCommand`/`connect` 入口加 `if (otaLease != null) return`（`expectDeviceReboot` 期间允许一次预期断线） | 独占 + 停轮询 + 防抢链 | **中高**（动的是并发核心，必须真机回归） |
| 6 | `BikeLockBrandPageArgs`（`BikeLockBrandScreen.kt:124-212`） | 新增 `onOpenFirmwareOta: () -> Unit = {}`、`firmwareOtaState: OtaUiState? = null` 及若干回调 | UI 传参 | 低 |
| 7 | `BikeLockSettingsComponents.kt:280-287` | 设置页加一行「蓝牙固件升级」 | 入口 | 低 |
| 8 | `BikeLockPageFrame.kt` | 增加 `var firmwareOtaOpen by rememberSaveable`；按 `settingsPageOpen` 相同模式加全屏层 | 页面承载 | 低 |
| 9 | `GtHtmlReplicaApp.kt:1503+` / `MainActivityRoot.kt` | 构造 args 时接线；新增 zip 选择 launcher（照抄 `:636-649`）与 `OtaCoordinator.start(...)` | 端到端 | 中 |
| 10 | `FormalDeviceModules.kt` / `AppContainer.kt` | 加门面方法与 lazy 装配 | 一致性 | 低 |
| 11 | `BikeLockProtocol.kt` | （可选，后续）补蓝牙模组版本查询 `0xaa`（旧工具 `getHostVer`），用于升级后版本校验 | 升级后验证 | 需先抓包确认字段 |

> 明确**不建议**的做法：
> - 新开第二个 `connectGatt` 去做 DFU（与现有会话抢链路，GATT 133；且现有 `BluetoothOperationGate` 只保护建链瞬间，`DeviceConnectionResult.kt:279-301`）；
> - 直接 `BikeLockCoordinator.disconnect()` 再 OTA（会把已认证会话丢掉，重连 300ms 高频重试 + 用户可见状态抖动，`BikeLockCoordinator.kt:734-766`）；
> - 改 `BikeLockGattClient.Session.write()` 去支持 128B（NUS 通道的既有命令全是 <20B，改它只会扩大回归面）。

### 6.5 8 步状态机（对齐旧工具，供 `OtaSession` 实现）

| 步 | `OtaStep` | CC 帧 | 期望通知 | 时序前置 | 备注 |
|---|---|---|---|---|---|
| 0 | `PREPARE` | — | — | 订阅 CC 完成后 **≥2000~2500ms** | 旧工具 2500ms（`L:gmDFU.js:480-482`） |
| 1 | `SET_GAP` | `01 00 06 00 09 00 03 03 E8`（建议用新值 11.25ms；旧 L 是 `00 18`） | `01 00` | CC 后 25ms | 失败不致命，可降级继续 |
| 2 | `SET_MTU` | `02 00 83` | `02 00` | `onMtuChanged` 拿到 ≥131 后 **+≥300ms**（旧 1000ms） | **必须先 `requestMtu(131)` 成功**；否则中止 |
| 3 | `SYNC_INFO` | `03` + 16B（`APP1_SIZE`/`APP2_SIZE`/`IMAGE_UPDATE_SIZE`/`IMAGE_UPDATE_VERSION`，大端；旧代码后 3 字段被覆盖为 `00000002/00000000/00000000`，移植时**照抄抓包**或按 task-2 结论） | `03 00` + `array[13]∈{1,2}` | 25ms | 用 `array[13]` 选 bank（1=APP1，2=APP2） |
| 4 | `SEND_SIGNATURE` | `04` + 4B size（116） | `04 00` | `0x04` 写成功后 **500ms** 再发 RC | RC 一次写 116B（<128，单包） |
| 5 | `SEND_BLOCKS` | 每块 `05` + `offset(4B)/len(4B)/crc32(4B)` | `05 00` | `0x05` 写成功后 **360ms** 再发 RC | 每块 16×128B（末块按 len），RC 包间 **35ms**；`offset += 2048` 由 ack 驱动；`crc32` 为**整块**（末块为实际长度） |
| 6 | `VALIDATE` | `06` | `06 00` | 最后一块 ack 后 **1200ms** | 失败不要重试，直接报错 |
| 7 | `ACTIVATE` | `07` | `07 00` | `06` ack 后 **1200ms** | 之后设备重启 ⇒ **预期断线**，不进失败路径 |
| 8 | `AWAIT_REBOOT` | — | 重连成功 | — | 重新走现有 `connectSavedLock`，再做健康检查 |

补充规则（来自旧工具语义与本仓库现状）：

- **ack 等待**：必须在**写命令之前**建立等待；通知源必须粘性/可重放（`OtaGattTransport.notifications()` 建议 `StateFlow` + 最近一条缓存）；
- **每步超时**：`ackTimeoutMillis = 20_000`；超时即 `Failed(step)`，**不做自动重试**（重试要用户确认，避免把设备刷成半块）；
- **取消**：用户取消 → 停在当前步，**不要**发 `0x06/0x07`；提示「可重新开始，设备会从 0 重新写」；
- **进度**：`progressPercent` 以 **block 为单位**（每块 ack 后更新），加上每包发送的字节数做平滑；旧工具 UI 也是轮询 `upProgress`。

### 6.6 与现有连接栈的隔离方案（推荐：**独占租约 + 复用同一 GATT**）

```text
[用户点「开始升级」]
        │
        ▼
OtaCoordinator.start(address)
        │ 0. 前置：BikeLockUiState.isReady && 包已解析校验 && 电量/连接检查
        ▼
BikeLockCoordinator.beginOtaLease(address)          ← 新增（§6.4 #5）
        │ • cancel vehicleStateMonitorJob / identityRefreshJob / connectionWatchdogJob（断线由 OTA 传输回调报告）
        │ • otaLease = Lease(address, generation=当前)
        │ • 阻止 scheduleReconnect / handleConnectionLost / sendCommand / refreshVehicleState
        │ • 返回当前 Session（不 disconnect！）
        ▼
BikeLockOtaTransport(session)                        ← OTA 自己的传输实现（§6.3）
        │ • session.requestMtu(131)  → 实际 MTU ≥131
        │ • session.discoverService("11110001") → CC/RC
        │ • subscribeCc()  → 等 CCCD 写完
        │ • delay 2000~2500ms（设备从 NUS 业务态切 DFU 的窗口）
        ▼
OtaSession.run(pkg)  — 8 步状态机（§6.5）
        │ 进度 → OtaUiState → UI
        ▼
结果分支
├─ Success(0x07 已发) → endOtaLease(expectDeviceReboot=true)
│     → 设备断线（预期）→ 等 3~8s → connectSavedLock() → 健康检查（0x14/0x30 + 0x10）
│     → UI 成功 + 显示目标版本
├─ Failed / Cancelled → endOtaLease(reconnect=true)
│     → 恢复轮询 + 允许自动重连；UI 显示失败步骤 + 错误码；提示「重新开始会从 0 写」
└─ 传输断线（非 0x07 后）→ Failed(Disconnected, step)
      → 不自动重试；提示「重新连接后可重试」
```

关键约束（必须写进实现）：

1. **不新开 GATT**：DFU 服务与 NUS 在同一设备同一连接上；旧工具也是 `gmDfuGetBLEDeviceServices` 在同一 `deviceId` 上发现（`L:Bluetooth.js:593-627`）。
2. **OTA 期间禁止普通命令**：`sendCommand` 直接返回 `false`（UI 按钮禁用 + coordinator 拦截双保险）。
3. **预期断线不算失败**：`0x07` 后设备重启是**成功路径**；`handleConnectionLost` 不能在 `expectDeviceReboot` 期间触发 `scheduleReconnect` 的 300ms 高频重试（会创建立即失败的 GATT 循环）。
4. **`ExpectReboot` 期间允许一次自动重连**：由 `OtaCoordinator.onDeviceRebooted()` 主动调用 `BikeLockCoordinator.connectSavedLock(...)`，而不是让 300ms 重连循环去撞。
5. **连接模式不变**：`sessionConnectionModes` 是进程级一次性判定（`BikeLockCoordinator.kt:924-940`）；OTA 后重连继续沿用同一模式，别改。
6. **失败后状态复位**：`endOtaLease` 内必须恢复 `startVehicleStateMonitor(address)`（照抄 `sendCommand` 的 `finally`，`BikeLockCoordinator.kt:585-590`），否则页面上车辆状态永远停在最后一帧。

### 6.7 升级后校验版本（分两级）

| 级别 | 内容 | 可行性/证据 |
|---|---|---|
| L1（必须） | 重连成功 + `0x14`/`0x30` 状态查询有回复 + `0x10` 设备代号查询有回复 | 现有代码已具备：`connectSavedLock`→`connect`（`Flow:197-203`）、`readDeviceIdentityWithRetries`（`Flow:250-266`） |
| L2（建议，需补协议） | 读取**蓝牙模组固件版本**并与包内 `config.txt` 的 `APP1_VERSION/APP2_VERSION` 对比 | 现有 `BikeLockProtocol` **没有** `0xa3`/`0xaa` 版本查询（`BikeLockProtocol.kt` 全文）；旧工具 `getBleVer(0xa3)`/`getHostVer(0xaa)`（`L:CarDev.js:305-318`）。需要先抓包确认回复字段，再补 `moduleVersionQueryFrame()` |
| L3（可选） | 显示包内目标版本 + 当前设备 `vehicleVersion/hostsUpVersion`（BCM 版本，不等价于模组固件） | `BikeLockDeviceIdentity.version/hostsUpVersion`（`BikeLockProtocol.kt:26-31`、`:284-290`） |

> 注意：`ImageUpdate.bin` 在旧流程里**从不传输**（只参与 `0x03` 的元数据），所以「升级后 ImageUpdate 版本是否变化」不能作为校验依据（`L:gmDFU.js:196-226,557-574`）。

### 6.8 测试策略

| 层 | 测法 | 依据 |
|---|---|---|
| `OtaCrc32` | JUnit：标准 CRC-32/MPEG-2 向量；对 `dfu_setting.dat` 尾部 4B 复算 | 同批 task-2 会给出复算结论；现有测试风格见 `app/src/test/java/com/gtapp/gtmap/bikelock/BikeLockProtocolTest.kt` |
| `OtaProtocol` | 逐字节断言帧（对照旧工具帧，含 `0x03` 特例、`0x05` 大端） | 同上 |
| `OtaPackageParser` | 真包解压 + 篡改包（缺文件/大小不符/zip 炸弹/非 zip） | 测试资源可放 `app/src/test/resources/`（当前无该目录，新建即可） |
| `OtaSession` | `FakeOtaGattTransport`（脚本化 ack/超时/断线）+ 假时钟；覆盖：正常 8 步、某步超时、早期 ack 丢失、最后一块非 2048、`0x03` bank=2 | 无需 `kotlinx-coroutines-test`（可用 `runBlocking` + 假 transport） |
| UI | 手动/截图；Compose 测试可选 | 现有工程只有少量 compose test 依赖 |

---

## 7. 风险清单

### 7.1 Top 3

| 排名 | 风险 | 为什么致命 | 缓解 |
|---|---|---|---|
| **1** | **MTU 131 / 128B 分片 / 写类型** | 协议要求「一次写 128B」（`L:Bluetooth.js:740-745`）；默认 MTU 23 只有 20B；若协商失败还偷偷拆包，设备端按 128B 重组会直接失败；`WRITE_TYPE_NO_RESPONSE` 会造成无流控灌包 | ①`requestMtu(131)` 以 `onMtuChanged` 实际值为准；②`<131` 直接中止并给出「机型不支持」错误；③先 dump 特征属性，优先 with-response；④每包后 `delay(≥35ms)`；⑤真机抓 `btsnoop_hci.log` 验证 |
| **2** | **时序魔法延时 + 通知早到竞态** | 旧工具靠 2500/1000/500/360/1200/1200ms 与 25/35ms 这几个窗口「恰好」跑通；删任何一个都会表现为「没反应/第一块失败/验证超时」——正是上一轮移植的症状 | ①全部集中到 `OtaTimingConfig`，默认照搬；②ack 等待必须在写之前建立且通知源粘性；③`FakeTransport` 单测覆盖「ack 早于等待者」；④真机逐项二分压缩，不要一次改多个 |
| **3** | **0x07 激活重启 = 预期断线，与现有重连/轮询打架** | 设备重启会触发 `onDisconnected`；现有 `handleConnectionLost` 会取消 job、置 Disconnected、立刻 300ms 一轮重连（`BikeLockCoordinator.kt:985-1076`），在设备还没起来时会连出 GATT 133 循环，且 UI 报「已断开，重连中」让用户以为升级失败 | ①`otaLease.expectDeviceReboot` 期间屏蔽自动重连；②由 `OtaCoordinator` 主动延迟 3~8s 后调用一次 `connectSavedLock`；③UI 在 `AWAIT_REBOOT` 显示「设备重启中，请勿断电」 |

### 7.2 其余风险

| # | 风险 | 说明/缓解 |
|---|---|---|
| 4 | **写回调线程** | 现有回调在 binder 线程（未传 Handler，`BikeLockGattClient.kt:226-240`）。OTA 引擎跑在 `Dispatchers.Default/IO`，通知用 `Channel`/`StateFlow` 跨线程；**不要在回调线程里直接 `delay`/写下一包**，要 `launch` 到引擎作用域并保证单消费者 |
| 5 | **现有 `Session.write` 单槽 2s 被 NUS 轮询抢占** | OTA 期间必须停轮询（§6.6）；否则 `pendingWrite != null` 会让 OTA 的 CC 写直接返回 `false`（`BikeLockGattClient.kt:265-268`） |
| 6 | **进程/后台被杀** | 当前**没有 BLE 前台服务**（只有投屏 `ScreenCaptureService`，`AndroidManifest.xml` application 段）。v1 建议：OTA 页 `keepScreenOn` + 明确「请保持 App 在前台」；若要抗后台，需新增 `foregroundServiceType="connectedDevice"` 的 FGS（`AndroidManifest.xml:27-30` 已有 `FOREGROUND_SERVICE*` 权限但类型不含 connectedDevice，需补）——**这会引入通知与权限成本，建议二期** |
| 7 | **投屏/仪表 BLE 竞争** | 仪表也走 BLE（`device/instrument`），`BluetoothOperationGate` 只保护建链瞬间。OTA 期间若仪表在重连/扫描，共享射频可能拖慢 OTA。缓解：OTA 期间暂停仪表重连/扫描（`FormalDeviceModules` 已有集中入口），v1 先观测 |
| 8 | **固件包来源** | v1 只支持**本地 zip**（OpenDocument，已有先例 `MainActivityRoot.kt:636-649`）；云端下载需新增 manifest/签名/解密，`RemoteOtaUpdateCoordinator` 已有 HTTP+解密+zip 能力可复用（`:288-294,478-481`），但**不要**与本地包逻辑混写。注意：D 盘存在 `gt_display_ota_test_20260609_*.enc.zip`，说明同族产品包**可能加密**，需确认本次包是否明文（旧工具 `fileUnZip` 直接解压 ⇒ 旧包是明文 zip，`L:file.js:116-135`） |
| 9 | **断电保护/变砖** | 双 bank：只写非运行 bank，`0x06` 校验、`0x07` 激活，失败不激活 ⇒ 理论上可回滚（旧工具流程本身就依赖这点，`L:gmDFU.js:196-226,723-770`）。但**必须在实现里保证**：块 ack 失败/超时绝不发 `0x06/0x07`；0x07 前校验总字节数与 block 数；升级中禁止 App 主动断链。ESP32 侧伪代码也强调 first-boot check + rollback（`_attic/trash/2026-10-17/docs/OTA_ESP32_PSEUDOCODE.md:530-563`），但那是 ESP32 固件侧，不是 Goodix 模组，不能当作本次的保证 |
| 10 | **降级/跳过** | 旧工具完全不比较 `APP1_VERSION/APP2_VERSION`（只用于 `0x03` 元数据，且被覆盖成垃圾值）。建议 v1 照搬（不比较）以免行为差异；但 UI 应展示「目标版本」，并**禁止**在设备电量低/版本未知时强刷 |
| 11 | **`0x03` 特例判定** | 不要统一按「notification[1]==0 即成功」判；`0x03` 必须额外看 `array[13]∈{1,2}`（`L:gmDFU.js:206-216`） |
| 12 | **CRC 变体** | 用 `java.util.zip.CRC32` 会 100% 块校验失败。必须自实现非反射 MPEG-2（§6.3）并用真包复算验证 |
| 13 | **错误码/文案** | 现有 UI 错误文案带「错误代码：」惯例（如 `BikeLockCoordinator.kt:1085-1092`），OTA 错误也应遵循，便于真机定位 |

---

## 8. 待确认问题（需 Lead/用户/实机）

| # | 问题 | 影响 |
|---|---|---|
| 1 | DFU 服务/特征的**完整 UUID**（旧工具只按前缀 `11110001` 匹配） | 服务发现实现；需抓包或 nRF Connect dump |
| 2 | 本批目标固件包的**真实来源**（`ota_dual_bank.zip`？`D:\gt_display_ota_test_*.enc.zip` 是另一产品？） | 包解析/是否加密 |
| 3 | `0x03` 帧的**正确字段布局**与 `array[13]` 的正式语义（运行 image id？） | `OtaProtocol.firmwareInfoFrame` 与 bank 选择 |
| 4 | 设备端是否要求发送 `ImageUpdate.bin`（旧工具从不发） | 协议是否完整 |
| 5 | 目标机型 MTU 上限实测（是否都能到 131） | 兼容性/失败提示 |
| 6 | 是否要做「升级后自动重连并校验模组版本」（需补 `0xaa`/`0xa3` 查询） | L2 校验 |
| 7 | 是否允许在车辆「行驶/上电」状态升级（旧工具无此限制，但产品上应限制） | 前置条件/电量阈值 |
| 8 | 是否需要抗后台（前台服务） | 架构与权限成本 |

---

## 9. 证据索引（文件 → 关键行）

| 主题 | 位置 |
|---|---|
| 原生 GATT 建连/回调 | `app/src/main/java/com/gtapp/gtmap/device/bikelock/connection/internal/BikeLockGattClient.kt:114-245` |
| NUS 服务 UUID / 特征 | `device/bikelock/connection/BikeLockProtocol.kt:72-75` |
| 服务发现/特征兜底 | `BikeLockGattClient.kt:142-172` |
| notify 订阅 + CCCD | `BikeLockGattClient.kt:173-206`（CCCD 常量 `:39`） |
| 写（单槽/2s/写类型） | `BikeLockGattClient.kt:247-302` |
| 通知通道/回调 | `BikeLockGattClient.kt:251-252,316-324` |
| 连接优先级 | `BikeLockGattClient.kt:132-141` |
| GATT 133 刷新缓存 | `BikeLockGattClient.kt:118,354-357` |
| 连接流程（认证/首查） | `device/bikelock/connection/internal/BikeLockConnectionFlow.kt:41-248` |
| 轮询/看门狗 | `BikeLockConnectionFlow.kt:268-364`；`BikeLockCoordinator.kt:118-130` |
| 命令互斥/ack | `BikeLockCoordinator.kt:66-72,527-593,658-724` |
| 断线重连 | `BikeLockCoordinator.kt:985-1018,1035-1076`；`BikeLockConnectionFlow.kt:956-981` |
| 关会话/断开 | `BikeLockCoordinator.kt:734-766,1078-1083` |
| 连接模式一次性判定 | `BikeLockCoordinator.kt:97-108,924-940` |
| 连接闸门 | `device/core/DeviceConnectionResult.kt:279-301` |
| 车辆设置页（入口） | `garage/vehicle/bikelock/BikeLockSettingsComponents.kt:217-289`（行组件 `:955-981`） |
| 设置页覆盖层 | `garage/vehicle/bikelock/BikeLockPageFrame.kt:175,563-598,686-703` |
| 页面参数契约 | `garage/vehicle/bikelock/BikeLockBrandScreen.kt:124-212`（品牌分发 `:220-239`） |
| 路由枚举 | `garage/navigation/FormalDeviceModules.kt:110-113`；`feature/home/GtHtmlReplicaApp.kt:412,1469-1502` |
| 文件选择先例 | `feature/home/MainActivityRoot.kt:636-649,1686-1695` |
| App/仪表 OTA（勿混） | `ota/OtaUpdateCoordinator.kt:56-101`；`ota/RemoteOtaUpdateCoordinator.kt:288-294,478-481`；UI `feature/settings/AdvancedOptionsScreen.kt:1196-1252` |
| zip 先例 | `ota/RemoteOtaUpdateCoordinator.kt:32,478-481` |
| 构建基线 | `app/build.gradle.kts:43,47,48,72`；`gradle/libs.versions.toml:2-25` |
| 权限清单 | `app/src/main/AndroidManifest.xml:5-32` |
| 双链路/OS 适配历史 | `project-memory/06_BLE双链路与国产OS适配.md`（注意：计划性文档，行号对应改造前代码） |
| ESP32 OTA 伪代码（非本次协议） | `_attic/trash/2026-10-17/docs/OTA_ESP32_PSEUDOCODE.md:78-123,530-563` |
| 旧工具 DFU 实现（外部） | `L:common/js/gmDFU.js`、`L:common/js/Bluetooth.js`、`L:common/js/file.js`、`L:common/js/utils.js`、`L:pages/index/index.vue` |
