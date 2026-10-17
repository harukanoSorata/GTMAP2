# 问题 #17：BLE 连接与国产 OS 打架（双链路失效）

> 提出时间：2026-10-15（第二批）
> 用户描述：**"蓝牙状态变化太快，而且在很多国产 OS 上经常和系统打架。系统连上了，我们 APP 却完全无法连接，需要重启 APP 才行。表现为一直连接中，其实系统已经连上蓝牙了。"**
> 用户明确的设计意图：**App 有两套链路**
> - **链路 A（不依赖系统配对/连接）**：App 自己建 GATT + 应用层认证。用途：在别的手机登录不需要重新配对；用户分享设备也不需要重新配对。**这是必须保留的能力。**
> - **链路 B（依赖系统连接）**：跟随系统已建立的连接。用途：**加快配对 + 防止冲突**。
> 用户要求：**系统已经连上时，走系统渠道，而不是 App 再去发起连接去订阅。**

---

## 一、结论：链路 B 是**死代码**，实际永远只跑链路 A

这是本问题最核心的发现。两条链路在代码里**都有实现**，但链路 B 没有任何调用者。

| 链路 | 入口 | 关键参数 | 谁在调用 |
|---|---|---|---|
| A（App 自建） | `BikeLockCoordinator.pairDirect` `:331` | `requireBond = false` → `useSystemConnectionAuthentication = false` | 无（死） |
| B（系统） | `BikeLockCoordinator.pairWithSystemBond` `:336` | `requireBond = true` → 认证走 system-bonded 帧 | **无（死）** |
| B（系统） | `BikeLockCoordinator.connectSystemDevice` `:389` | `requireBond = true` | **无（死）** |
| 实际在跑 | `connectSavedLock` `:394` → `connectStoredLock` `:409` → `connect(requireBond=false, useSystemConnectionAuthentication=false)` `:440-452` | 恒为 `false, false` | `FormalDeviceModules.connectSavedBikeLock` `:39`、`autoConnectLatestBikeLock` `:40` |

验证方式：全仓 grep `pairDirect(` / `pairWithSystemBond(` / `connectSystemDevice` —— 除定义处以外**零调用**。
`BikeLockPairingPort` 的 `pairDirect` / `pairWithSystemBond` / `pairSaved` 三个方法同样**无调用者**。

**后果**：App 日常只会走链路 A，**每次都由自己发起连接（page）**。当系统（或 ROM 的自动连接）已经持有 ACL 链路时，App 的 `connectGatt(autoConnect = false)` 就会与系统抢链路 → 失败或回调不触发 → 用户看到"一直连接中"。

而且 `connectStoredLock` 里那段注释写的是**另一套（正确的）意图**：

```kotlin
// Bond only proves that the lock was authorized when it was added.
// Daily use must not depend on that historical record: use the system
// path only while Android currently owns a live connection, otherwise
// establish an app GATT session and perform application authentication.
requireBond = false,
useSystemConnectionAuthentication = false,   // ← 与上面注释矛盾，意图未实现
```

**注释描述的行为从来没有被实现过** —— 这正是本次要补的。

---

## 二、四个具体缺陷（叠加造成"一直连接中 / 需要重启 / 状态变化太快"）

### 缺陷 1：系统通道永远不可用 → 模式判定恒为 APP_DIRECT

`BikeLockCoordinator.kt:116-120`（改前）：
```kotlin
private val systemTransportProvider: SystemBikeLockTransportProvider =
    object : SystemBikeLockTransportProvider {
        override fun isConnected(address: String): Boolean = client.connectedDevices(setOf(address))
            .any { it.address.equals(address, ignoreCase = true) }
    }                                              // ← 没有 override isAvailable()
```
接口默认 `isAvailable(): Boolean = false`（`:55`）⇒ `BikeLockConnectionModePolicy.initialMode` **永远返回 APP_DIRECT** ⇒ `SYSTEM` 分支不可达，日志里的 `mode=` 一直是错的。
另外 `connect()` 里模式计算还额外用 `useSystemConnectionAuthentication` 做门（`:695-698` 改前），而调用方恒传 `false` ⇒ 双重锁死。

### 缺陷 2：`connectGatt` 恒为 `autoConnect = false`（自己发起 page）

`BikeLockGattClient.kt:207-212`（改前）：
```kotlin
device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
```
`autoConnect = false` = "现在就去连，连不上快速失败"。当系统已持有链路时，部分 ROM 会：
- 返回 gatt 对象但**永不回调** `onConnectionStateChange`；或
- 持续返回 `GATT_133`。

这正是用户说的"系统已连上、App 却卡在连接中"。Android 里对应的正确 API 是 **`autoConnect = true`**：让协议栈"在该设备已连接时通知我"，**不主动发起连接**，从而搭上系统已有的 ACL —— 也就是用户说的"走系统渠道"。

> 说明：Android 公开 API **不能直接拿别的进程的 `BluetoothGatt` 做 I/O**，所以"走系统渠道"落地为"**挂到系统已有的链路上**（`autoConnect=true`）+ 用系统语义的认证帧"，而不是复用系统的 GATT 对象。这一点代码里的接口注释（`:48-53`）说对了，但缺了 `autoConnect` 这半截。

### 缺陷 3：回调晚到 / 漏 `close()` → 泄漏 GATT 客户端 → **必须重启 App**

改前的 `connect()` 存在两个问题：
1. **没有终态保护**：超时（4 s / 1.7 s）后 `invokeOnCancellation` 会 `close()` 该 GATT，但**回调没有"已终结"判断**。若 ROM 稍后才投递 `onConnectionStateChange(STATE_CONNECTED)`，回调会继续执行 `discoverServices()` —— **在已关闭的 GATT 上调用**，是非法操作，部分栈会因此把蓝牙进程搞坏。
2. **两条失败路径漏 `close()`**：
   - `NOTIFICATION_CONFIG_FAILED`（`writeDescriptor` 返回 false）
   - `onDescriptorWrite` 返回失败
   两条都只 `resumeWith(failure)`，**没有 `close()`**。

Android 的 `BluetoothGatt` 客户端槽位是有限的；反复失败又不关闭 ⇒ **槽位耗尽 ⇒ 之后所有连接都失败，只有杀掉进程才恢复** ⇒ 完全对上"需要重启 APP 才行"。

### 缺陷 4：重连与健康检查过于激进 → "状态变化太快"

| 项 | 改前 | 问题 |
|---|---|---|
| 重连间隔 | `RECONNECT_INTERVAL_MS = 300L` 固定 | 每 300 ms 一轮：Connecting → Discovering → Failed → Disconnected 反复横跳；且在同一次连接尝试就要经历 4 次状态翻转 ⇒ 一秒钟内多次变化 |
| 健康断连阈值 | `HEALTH_DISCONNECT_TIMEOUT_MS = 4_000L` | BLE 在国产 ROM 上偶尔 >4 s 才回复，健康连接被误判为死链 ⇒ connect → ready → 拆链 → reconnect 死循环 |
| 看门狗节奏 | 每 500 ms 检查一次 | 且**不区分"查询正在进行中"**，把"还在等回复"也算成"静默" |

---

## 三、修复内容

### 3.1 `BikeLockGattClient.kt`（传输层）

| 位置 | 改动 |
|---|---|
| `:76-86` | 新增 `isSystemConnected(address: String)` 与 `isSystemConnected(device: BluetoothDevice)` —— 用 `BluetoothManager.getConnectionState(device, BluetoothProfile.GATT)`，比 `connectedDevices` 列表扫描更准，也能看到**被系统或其它进程持有**的链路 |
| `:92-101` | 新增 `systemGattViewAvailable()` —— 作为 `SystemBikeLockTransportProvider.isAvailable()` 的真实实现；顺带用 `runCatching` 兜住 ROM 在蓝牙状态切换中抛异常的情况 |
| `:150-160` | `connect(device, timeoutMillis, forceAdoptSystemConnection = false)` —— 新增第三参数，作为调用方"强制搭车"的逃生口 |
| `:265-267` | **`autoConnect` 由内部决定**：`forceAdoptSystemConnection \|\| isSystemConnected(device)`。放在最后一刻判断，连"调用方解析标识期间系统把链路抢走"也覆盖 |
| `:165-170` | 新增 `settled: AtomicBoolean` + `finishFailure(gatt, error)` —— **保证一次尝试只有一个终态、只 `close()` 一次** |
| `:171-201` | `onConnectionStateChange` / `onServicesDiscovered` 全部改为走 `finishFailure`，且**回调一进来先查 `settled`**，晚到的回调不再触碰已关闭的 GATT |
| `:203-232` | 补齐 `SERVICE_CHARACTERISTIC_MISSING` / `NOTIFICATION_ENABLE_FAILED` / `NOTIFICATION_CONFIG_FAILED` 三条路径的 `close()`（原本后两条漏） |
| `:234-245` | `onDescriptorWrite` 失败改走 `finishFailure`（**原本漏 `close()`**） |
| `:281-286` | 取消/超时路径：**先 `settled.set(true)` 再 `close()`**，消除"回调与关闭竞态" |

### 3.2 `BikeLockCoordinator.kt`（策略与节奏层）

| 位置 | 改动 |
|---|---|
| `:121-129` | `systemTransportProvider` 补上 **`override fun isAvailable() = client.systemGattViewAvailable()`**，`isConnected` 改用精确 API。**这是让 `SYSTEM` 模式第一次真正可达的关键** |
| `:440-465` | `connectStoredLock` 实现注释里承诺的双链路选择：<br>`systemConnected = 系统通道可用 && 当前持有链路 && isSystemBonded(地址)`<br>→ `useSystemConnectionAuthentication = systemConnected`（改前恒为 `false`）<br>要求 `isSystemBonded` 是为了避免"我们自己还没关掉的会话"被误判成系统链路 |
| `:712-726` | `connect()` 的模式计算改为反映**真实传输**（不再被 `useSystemConnectionAuthentication` 反向门控），并加 `isSystemBonded(地址) \|\| useSystemConnectionAuthentication`，让显式要求系统路径的调用方（`pairWithSystemBond`/`connectSystemDevice`）仍能正确显示 SYSTEM |
| `:1252-1272` | `connectGattFast` 改为**两段式**：先让客户端自行判断搭车；仍超时则**强制 `autoConnect = true`** 重试。<br>并把 `GATT_CONNECT_TIMEOUT` / `GATT_DISCONNECTED` 加入可重试码 —— 这是"卡在连接中"的解锁点 |
| `:143` | `RECONNECT_INTERVAL_MS = 300L` → `RECONNECT_BACKOFF_MS = [600, 1200, 2500, 4000, 6000]` 退避阶梯 |
| `:1335-1340` | 重连循环按 `reconnectAttempt` 取退避档位 |
| `:151` | `HEALTH_DISCONNECT_TIMEOUT_MS` 4_000L → **12_000L**（避免把慢但在线的连接判死） |
| `:991-999` | 看门狗：tick 500 ms → 1_000 ms；**`requestMutex.isLocked` 时跳过一次判断**（查询在途不算静默）；文案同步改为 12 秒 |

### 3.3 **刻意没有改**（保护链路 A）

| 项 | 原因 |
|---|---|
| `requireBond` 语义 | 链路 A 必须能在**没有任何系统配对**的手机上工作（跨手机登录 / 分享设备），所以 `connectStoredLock` 仍传 `requireBond = false` |
| `BikeLockProtocol.authenticationFrames(profile, systemBonded)` 本身 | 认证帧内容未动，只改了**何时**选择 system-bonded 变体 |
| 链路 A 的传输方式 | 系统**没有**链路时仍用 `autoConnect = false` 自己发起 page。`autoConnect=true` 只在"已检测到有人持有链路"或"第一次超时后的强制重试"时使用 |

---

## 四、验证

| 项 | 命令 | 结果 |
|---|---|---|
| App 编译 | `./gradlew :app:compileDebugKotlin` | ✅ **BUILD SUCCESSFUL in 26s**，`^e: ` 计数 **0**（仅 deprecation 警告） |
| App 单测 | `./gradlew :app:testDebugUnitTest` | ✅ **BUILD SUCCESSFUL in 18s**，无 FAILED |

### ⚠️ 验证过程记录（重要教训，别再踩）

本轮首次编译**静默失败并被误判为成功**。真实原因**不是代码**：

```
Gradle build daemon disappeared unexpectedly (it may have been killed or may have crashed)
JVM crash log found: .../hs_err_pid34300.log
OpenJDK 64-Bit Server VM warning: os::commit_memory(...) failed;
  error='页面文件太小，无法完成操作。' (DOS error/errno=1455)
```

实测本机环境：

| 项 | 值 |
|---|---|
| 物理内存总量 | 15.4 GB（空闲 ≈3.0 GB） |
| **空闲虚拟内存** | **仅 ≈1.0 GB** ← 真正的瓶颈 |
| 页面文件 | 在 `D:\pagefile.sys`，峰值仅 1831 MB（几乎用满） |
| 僵尸守护进程 | 曾累积到「**1 busy + 9 stopped**」 |

而 `gradle.properties` 默认要求 `-Xmx8192m` + Kotlin daemon `-Xmx4096m` ⇒ 必然启动失败。
**根目录那 67 个 `hs_err_pid*.log` 就是这个原因**，不是代码问题。

**正确的验证姿势**：

```bash
./gradlew --stop                       # 先清僵尸 daemon（必须）
./gradlew :app:compileDebugKotlin --console=plain --max-workers=2 \
  -Dorg.gradle.jvmargs="-Xms256m -Xmx1536m -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8" \
  -Dkotlin.daemon.jvmargs="-Xms256m -Xmx1024m"
```

**且不要用 `grep -E "BUILD|FAILED"` 过滤输出**：守护进程启动失败时**输出里根本没有 `BUILD` 行**，
"grep 无匹配"会被误读成"无错误 = 成功"。务必检查 `$?` 或直接看完整 `tail`。

## 五、真机回归清单（必须做，涉及 ROM 差异）

| 场景 | 期望 |
|---|---|
| 系统已配对且系统已连接 → App 打开车控页 | **不在"连接中"卡死**；日志 `mode=SYSTEM`、`forceAdopt` 生效；数秒内 Ready |
| 系统已配对但未连接 → App 打开车控页 | 走链路 A 自己 page，正常 Ready（`mode=APP_DIRECT`） |
| **未配对**的手机 → 登录同一账号 → 打开车控页 | 链路 A 生效，**不需要系统配对**即可连接（跨手机登录 / 分享设备的既有能力不能被破坏） |
| 反复进/出车控页 10 次 | 无状态横跳；无"连接中"残留 |
| 连接过程中把车锁断电 12 秒 | 12 秒后判定断链并进入退避重连（不再每 4 秒误拆） |
| 连续失败 3 次后接回车锁 | 退避阶梯生效（约 0.6→1.2→2.5→4→6 秒），不会一秒内多次翻转状态 |
| 长按反复操作 5 分钟 | 无 GATT 泄漏（观察日志中无持续 `att` 句柄增长；App 不出现"必须重启才能连"） |
| MIUI/HyperOS、ColorOS、OriginOS 各测一台 | 上述均通过 |

## 六、待你确认

| # | 项 | 说明 |
|---|---|---|
| 1 | **链路 B 是否要在 UI 上暴露** | `pairWithSystemBond` / `connectSystemDevice` / `BikeLockPairingPort` 的 `pairDirect`/`pairWithSystemBond`/`pairSaved` 目前全是死代码。本次是让**日常连接**能自动选链路 B；是否要（重新）把"用系统配对添加设备"的入口接上，属产品决策 |
| 2 | **`HEALTH_RESPONSE_TIMEOUT_MS = 800L`** | 单次状态查询等待 800 ms，对慢 ROM 偏紧（会触发重试）。本次未动（改动它会直接影响命令时延），建议真机观察后再定 |
| 3 | **强制搭车是否可能削弱配对** | 若某车型在"系统已配对但未连接"时也遇到 133，第二步的强制 `autoConnect=true` 会等待链路出现。真机若发现配对变慢，可把第二步的强制搭车限制为"仅重连时" |
