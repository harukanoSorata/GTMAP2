# KCP 投屏会话快速软重置需求与计划

日期：2026-05-25

## 需求

### 背景

当前 Android APP 通过 KCP 向 ESP32-S3 发送导航投屏 JPEG 帧。用户可能在导航过程中从投屏模式切到仪表模式，过一段时间再切回投屏模式。

已观察到的异常是：

- 例如 12:10 切到仪表模式。
- 到 13:50 再切回投屏模式。
- 屏幕可能继续显示或接收 12:10 附近的旧投屏内容，而不是当前导航画面。

当前代码特征：

- APP 端 `ScreenCaptureService` 使用 `ImageReader.acquireLatestImage()` 读取最新画面，截图源本身倾向于丢旧图。
- APP 端 `ScreencastSender.tryAcquirePermit()` 目前始终返回 `true`。
- APP 端 `KcpSender.sendFrame()` 对每个编码后的 JPEG 直接调用 `ukcp.write(...)`。
- ESP32-S3 端 stream stop 时会保留 KCP session，stream start 时会尝试恢复旧 KCP session。
- 当前 KCP JPEG payload 没有 session/epoch 字段，ESP32-S3 无法判断一帧是否属于旧会话。

因此，旧画面的主要风险不是截图源停住，而是 KCP 可靠传输队列/重传队列里积压了旧帧。KCP 会尽力按序可靠交付，实时导航投屏却需要“只要最新帧，不补历史帧”。

### 总目标

当投屏链路发生模式切换、链路延迟超过 3 秒、或 KCP 状态不可信时，系统应快速丢弃旧投屏数据，并恢复到当前导航画面。

目标效果：

- 不重新配网。
- 不重新扫码。
- 不重启 APP。
- 不停止导航。
- 不改变数据端口。
- 切回投屏时不回放旧帧。
- 切回投屏后尽快显示当前全帧。
- 链路脏或延迟超过 3 秒时，能够稳定恢复。

### 非目标

- 不把 KCP 改造成完整视频协议。
- 不要求所有旧包都在网络层被删除。
- 不改变 Wi-Fi、BLE 配网、设备发现流程。
- 不把 ESP32-S3 端做成复杂的多会话管理器。
- 第一阶段不追求端到端时间同步。

### 约束

- ESP32-S3 侧改动必须最小化。
- 首选沿用现有端口：
  - KCP 数据端口：`37021`
  - APP 到 ESP32-S3 模式控制端口：现有控制链路继续使用
- 投屏 reset 不等于整机重连，只是 KCP 传输层软重置。
- reset 后第一帧必须是 full frame，ROI 必须等待 full frame 成功后再启用。
- reset 需要有冷却时间，避免弱网下反复 reset。

### 定义

#### KCP session

KCP 内部的一组可靠传输状态，包括：

- conv
- send queue
- resend buffer
- ACK 状态
- sequence number
- receive buffer

#### stream session / epoch

应用层定义的投屏逻辑会话 ID。每次投屏链路 reset 时递增或重新生成。

它用于区分：

- 当前投屏会话的帧
- reset 前旧会话遗留的帧

#### KCP 快速软重置

只重建 KCP 传输对象，不重建 Wi-Fi、配网、导航、APP 服务。

APP 侧含义：

```text
关闭旧 ukcp/client
使用同一 ESP32-S3 IP 和同一端口重新创建 KCP client
清空 latest frame / ROI baseline
下一帧强制 full frame
```

ESP32-S3 侧含义：

```text
release 当前 ikcpcb
create 新 ikcpcb
清空投屏接收/解码/ROI 状态
等待当前会话的 full frame
```

### 核心需求

#### R1. 端口保持不变

KCP reset 后继续使用同一个 ESP32-S3 UDP 数据端口 `37021`。

不得因为 session reset 引入动态端口扫描或重新发现流程。

#### R2. reset 必须清掉旧 KCP 状态

当执行 KCP 快速软重置时：

- APP 必须关闭旧 `Ukcp`。
- APP 必须停止旧 `KcpClient` 或确保旧 client 不再发送数据。
- ESP32-S3 必须 release 旧 `ikcpcb`。
- ESP32-S3 必须 create 新 `ikcpcb`。
- 双方必须清空 ROI baseline。
- ESP32-S3 必须丢弃未完成的帧组装状态和 decode queue 中旧会话数据。

#### R3. reset 后第一帧必须是 full frame

reset 后 APP 不允许立即发送 ROI 帧。

APP 必须：

- 清空 previous RGBA / ROI baseline。
- 标记 `forceFullFrameOnce = true`。
- 发送当前最新画面的 full frame。

ESP32-S3 必须：

- reset 后进入 `waiting_first_full_frame` 状态。
- 在收到 full frame 前丢弃 ROI 帧。
- full frame 成功显示后，再允许后续 ROI。

#### R4. 旧会话数据不得显示

reset 后旧 KCP 包可能仍在网络中，或者旧任务可能短时间内继续吐包。

系统必须防止旧会话帧被显示。

优先方案：

- reset 时变更 KCP `conv`。
- 新 `conv` 由 `baseConv` 和 `sessionId` 派生。
- ESP32-S3 新建 KCP 后只接收新 `conv` 的 segment。
- 旧 `conv` 的 UDP/KCP segment 被 KCP 层拒绝或无法进入新 session。

备选方案：

- KCP `conv` 不变。
- 在 KCP JPEG payload 增加 `sessionId`。
- ESP32-S3 解包后检查 `sessionId`，旧 session 帧直接丢弃。

推荐第一版使用“动态 conv”方案，因为它能更早挡住旧 KCP segment，对 ESP32-S3 侧更简单。

#### R5. APP 端必须 latest-only

APP 不应无限制把每个编码帧写进 KCP。

APP 端需要增加 latest-only 发送语义：

```text
截图/编码线程只更新 latestFrame
发送线程只在 KCP 可发送时取 latestFrame
如果新帧到来但旧 latestFrame 未发送，直接覆盖旧 latestFrame
```

这能减少 KCP reset 的频率，也能避免弱网下持续积压。

#### R6. 3 秒延迟/不健康触发 reset

任一侧检测到投屏链路超过 3 秒不健康时，应触发快速软重置。

触发条件包括：

- ESP32-S3 切回投屏模式。
- ESP32-S3 在投屏模式中超过 3 秒没有成功显示新鲜 frame。
- APP 超过 3 秒没有收到 ESP32-S3 的有效 heartbeat / ROI control / reset ack。
- APP 发现 KCP 连续发送失败或发送队列长时间不可消化。
- ESP32-S3 检测到 KCP 有原始输入但长时间没有完整 KCP message 或 frame。

#### R7. reset 必须限频

为避免弱网下 reset 风暴：

- 单端 reset 冷却时间建议为 3000-5000ms。
- reset 后 1000ms 内若未收到 full frame，可以重发 reset control。
- 每轮 reset 最多重试 3 次。
- 多次失败后显示等待状态，不显示旧帧。

#### R8. 兼容性

APP 和 ESP32-S3 可能出现版本不一致。

第一版应具备以下兼容策略：

- 如果 APP 不支持 reset control，ESP32-S3 仍可继续使用现有 KCP 路径。
- 如果 ESP32-S3 不支持动态 conv，APP 可退回固定 conv。
- 日志必须能明确显示当前是否进入新 reset 协议。

## 计划

### 总体策略

采用分阶段策略，先解决积压，再解决脏会话，最后补充诊断。

推荐最终策略：

```text
APP latest-only
  +
KCP 快速软重置
  +
动态 conv / sessionId 防旧包
  +
reset 后 full frame
  +
3 秒健康检查和 reset 冷却
```

ESP32-S3 侧尽量只改 stream backend，不扩大到 mode manager。

### 阶段 0：只读确认与回滚点

目标：在真正改代码前确认当前状态，降低误伤。

动作：

1. 记录当前 APP commit / 文件状态。
2. 记录当前 ESP32-S3 工程文件状态。
3. 确认当前可刷固件能运行。
4. 确认串口日志能看到：
   - mode switch
   - stream start/stop
   - KCP fps
   - restored/preserved KCP session

产出：

- 当前 baseline 日志。
- 明确的回滚点。

### 阶段 1：APP latest-only 发送队列

目标：即使不 reset KCP，也尽量不把旧帧塞进 KCP。

改动位置：

- `app/src/main/java/com/gtapp/gtmap/screencast/ScreencastSender.kt`
- 必要时少量触碰 `ScreenCaptureService.kt`

设计：

1. 在 `ScreencastSender` 或 `KcpSender` 内增加 latest frame slot。
2. `sendFrame(frame)` 不直接 `ukcp.write()`，而是更新 latest slot。
3. 单独 sender loop 检查：
   - KCP 是否 active
   - 是否 paused
   - 是否处于 reset waiting full frame
   - 是否可以发送
4. 每次发送只取最新 frame。
5. 如果 latest slot 被覆盖，旧 frame 直接丢弃。

发送策略：

```text
普通状态：
  最多按 CAST_MAX_SEND_FPS 发送 latest frame

reset 后：
  第一帧必须 full frame
  full frame 成功写入 KCP 后再允许 ROI

paused 状态：
  不写 KCP
  清 latest frame
```

验证：

- 人为降低网络质量时，APP 不应出现持续增长的发送积压。
- 切换仪表 30 秒后再切回，不应看到 30 秒前画面。

### 阶段 2：APP KCP 快速软重置能力

目标：APP 能在不重启服务、不重新配网的情况下重建 KCP。

改动位置：

- `ScreencastSender.kt`

新增状态：

```text
currentSessionId: UInt32
currentConv: UInt32
resetInProgress: Boolean
lastResetMs: Long
forceFullFrameOnce: Boolean
pausedByReceiver: Boolean
lastReceiverHeartbeatMs: Long
```

新增方法：

```kotlin
requestSoftReset(reason: String)
applyReceiverReset(sessionId: Long, conv: Int)
closeKcpTransportOnly()
startKcpTransport(sessionId: Long, conv: Int)
```

重置流程：

```text
1. 检查 reset 冷却。
2. pausedByReceiver = true。
3. 清 latest frame。
4. 清 ROI baseline 信号。
5. close 旧 ukcp/client。
6. 使用新 conv 创建 KcpClient。
7. pausedByReceiver = false。
8. forceFullFrameOnce = true。
```

注意：

- 不停止 `ScreenCaptureService`。
- 不停止导航。
- 不清 pairing state。
- 不改 target IP。
- 不改 target port。

验证：

- reset 单次耗时目标：100-300ms。
- reset 后第一帧是 full frame。
- reset 期间 APP 不继续写旧 frame。

### 阶段 3：控制协议扩展

目标：让 ESP32-S3 和 APP 能同步 session/conv/reset。

现有投屏控制包 `MAGIC_CONTROL = GTJC` 已用于 ROI enable/disable。

建议扩展 `GTJC` 控制类型：

```text
CONTROL_TYPE_ROI          = 1
CONTROL_TYPE_STREAM_STATE = 2
```

新增 stream state 命令：

```text
STREAM_STATE_PAUSE        = 0
STREAM_STATE_RESUME       = 1
STREAM_STATE_RESET        = 2
STREAM_STATE_HEARTBEAT    = 3
STREAM_STATE_RESET_ACK    = 4
```

建议包格式：

```text
struct StreamControlV2 {
  char    magic[4];      // "GTJC"
  uint8_t version;       // 1 or 2
  uint8_t type;          // CONTROL_TYPE_STREAM_STATE
  uint8_t command;       // PAUSE/RESUME/RESET/HEARTBEAT/ACK
  uint8_t flags;         // reserved
  uint32_t session_id;   // little-endian
  uint32_t kcp_conv;     // little-endian
}
```

兼容性：

- 旧 ROI control 仍保持 8 字节格式。
- 新 stream control 使用 16 字节格式。
- APP 收到未知 control type 直接忽略。
- ESP32-S3 收到未知/旧版本按当前逻辑继续。

### 阶段 4：ESP32-S3 最小改动

目标：ESP32-S3 只做必要支持，不大改 mode manager。

主要改动位置：

- `main/stream_backend_legacy.cpp`
- 必要时在 `stream_backend_legacy.h` 增加极少量接口
- 尽量不改 `mode_manager.c`

推荐新增状态：

```text
static uint32_t streamSessionId;
static uint32_t currentKcpConv;
static uint32_t lastKcpResetMs;
static bool waitingFirstFullFrameAfterReset;
```

推荐新增函数：

```text
stream_backend_soft_reset_kcp(reason)
stream_backend_next_session()
sendStreamStateControl(command)
```

#### ESP32-S3 reset 触发点

最小触发点 1：stream start

在 `stream_backend_start_runtime()` 中：

```text
进入 stream 模式时，创建/更新 sessionId 和 conv
不要恢复旧 KCP session，或只在非常短时间内恢复
发送 RESET/RESUME control
等待 first full frame
```

最小触发点 2：3 秒无有效帧

在 `stream_backend_poll_transport()` 或 net task 中：

```text
如果 stream 模式运行中
且超过 3 秒没有成功解码/display 新 frame
且 reset 冷却已过
则 soft reset KCP
```

最小触发点 3：恢复旧 KCP session 卡住

保留当前 stale restored session 兜底：

```text
有 KCP raw input
但没有 KCP message/frame
超过阈值
soft reset KCP
```

#### ESP32-S3 动态 conv

当前 `ikcp_create(kcpConv, nullptr)` 使用固定 conv。

计划改为：

```text
currentKcpConv = deriveConv(baseConv, streamSessionId)
ikcp_create(currentKcpConv, nullptr)
```

派生规则建议：

```text
currentKcpConv = BASE_KCP_CONV ^ streamSessionId
```

约束：

- 不改变 UDP 端口。
- sessionId 不为 0。
- conv 不为 0。
- 日志打印 sessionId/conv。

#### ESP32-S3 full frame 门控

reset 后：

```text
waitingFirstFullFrameAfterReset = true
streamFullFrameReady = false
streamRoiDisabledNotified = false
```

解码时：

```text
if waitingFirstFullFrameAfterReset && roiEnabled:
    drop ROI
    request ROI disable

if !roiEnabled && decode success:
    waitingFirstFullFrameAfterReset = false
    streamFullFrameReady = true
```

#### ESP32-S3 控制包发送

使用现有 peer 地址能力，尽量复用 `sendStreamControl()` 的发送路径。

发送时机：

- stream start：RESET/RESUME。
- reset KCP：RESET。
- stream stop：PAUSE。
- stream active：HEARTBEAT，每 500-1000ms。

注意：

- stream stop 时如果 peer 不存在，不强求发送成功。
- APP 端 heartbeat timeout 可兜底。

### 阶段 5：APP 处理 ESP32-S3 控制包

目标：APP 能响应 ESP32-S3 的 stream state。

改动位置：

- `ScreencastSender.kt`
- `ScreencastProtocol.kt`
- 必要时 `ScreenCaptureService.kt`

处理规则：

```text
PAUSE:
  pausedByReceiver = true
  clear latestFrame
  clear ROI baseline

RESUME:
  pausedByReceiver = false
  update sessionId/conv if present
  forceFullFrameOnce = true

RESET:
  applyReceiverReset(sessionId, conv)
  forceFullFrameOnce = true

HEARTBEAT:
  lastReceiverHeartbeatMs = now
  if sessionId/conv newer:
      applyReceiverReset(sessionId, conv)

RESET_ACK:
  resetInProgress = false
```

APP 主动 watchdog：

```text
if now - lastReceiverHeartbeatMs > 3000ms:
  pausedByReceiver = true
  clear latestFrame
  clear ROI baseline
  if stream mode still selected:
      requestSoftReset("heartbeat timeout")
```

### 阶段 6：日志与诊断

APP 日志建议：

```text
KCP soft reset begin reason=... session=... conv=...
KCP soft reset done session=... conv=... cost=...ms
KCP paused by receiver
KCP resumed by receiver session=... conv=...
Drop stale latest frame age=...ms
Force full frame after reset
```

ESP32-S3 日志建议：

```text
Stream session reset reason=... session=... conv=...
Stream control sent cmd=RESET session=... conv=...
Drop ROI before first full frame after reset
First full frame accepted session=...
KCP reset cooldown skip reason=...
```

串口验证关键字：

- `Stream session reset`
- `conv=`
- `First full frame accepted`
- `Drop ROI before first full frame`
- `KCP soft reset done`

### 阶段 7：测试矩阵

#### T1. 普通启动投屏

步骤：

1. APP 选择投屏。
2. ESP32-S3 进入 stream。
3. APP 开始发送。

期望：

- 首帧 full frame。
- 3 秒后可启 ROI。
- 无 reset 风暴。

#### T2. 12:10 切仪表，13:50 切回投屏

步骤：

1. 导航运行中投屏。
2. 切到仪表模式。
3. 等待 100 秒。
4. 切回投屏。

期望：

- 不显示 100 秒前旧画面。
- 切回后显示当前导航 full frame。
- APP 日志出现 pause/reset/resume。
- ESP32-S3 日志出现新 session/conv。

#### T3. 弱网/丢包

步骤：

1. 投屏运行。
2. 制造 Wi-Fi 抖动。
3. 观察 reset。

期望：

- reset 有冷却。
- 不连续疯狂 reset。
- 不显示旧帧。

#### T4. PAUSE 控制包丢失

步骤：

1. ESP32-S3 切仪表时模拟 PAUSE 未到达 APP。
2. APP 继续运行。

期望：

- APP heartbeat timeout 后暂停写 KCP。
- 切回后 reset。
- 不补历史帧。

#### T5. APP/ESP32-S3 版本不一致

组合：

- 新 APP + 旧 ESP32-S3
- 旧 APP + 新 ESP32-S3

期望：

- 不崩溃。
- 旧协议仍可投屏。
- 新能力不可用时日志明确。

### 实施顺序建议

推荐顺序：

1. APP latest-only。
2. APP soft reset KCP 能力，但先手动触发/日志验证。
3. ESP32-S3 stream start 时强制新 session/conv。
4. 扩展 GTJC stream control。
5. ESP32-S3 stop/start 发送 PAUSE/RESET/RESUME。
6. APP heartbeat timeout。
7. ROI reset/full frame 门控。
8. 压测和串口日志验证。

原因：

- 先在 APP 侧减少积压，风险最低。
- 再引入 KCP reset，确保恢复速度。
- 最后补 ESP32-S3 控制面，保持 ESP32-S3 改动集中。

### 最小可交付版本

第一版 MVP：

- APP latest-only。
- APP 支持 soft reset KCP。
- ESP32-S3 每次进入 stream 都创建新 session/conv，不恢复长期旧 session。
- reset 后 APP 强制 full frame。
- reset 后 ESP32-S3 丢 ROI 直到 full frame。
- 日志完整。

MVP 暂不要求：

- 完整 heartbeat。
- 完整 RESET_ACK。
- 复杂错误恢复 UI。

### 风险与缓解

#### 风险 1：动态 conv 同步失败

表现：

- APP 发送新 KCP，但 ESP32-S3 不接收。

缓解：

- RESET control 包重复发送 3 次。
- 日志打印 session/conv。
- 超时后 APP 退回固定 conv 兼容模式。

#### 风险 2：旧 KCP 任务短时间继续发送

表现：

- reset 后仍有旧 UDP 包到达。

缓解：

- 动态 conv 阻断旧包。
- reset 冷却。
- APP close 后清空 latest slot。

#### 风险 3：ROI 画面错位/脏

表现：

- 切回后局部画面错乱。

缓解：

- reset 后 APP 清 ROI baseline。
- reset 后 ESP32-S3 禁 ROI。
- full frame 成功后延迟 3 秒再允许 ROI。

#### 风险 4：reset 太频繁

表现：

- 弱网下画面一直重置。

缓解：

- reset cooldown 3000-5000ms。
- reset 重试最多 3 次。
- 多次失败进入等待状态。

### 参考资料

- Android `ImageReader.acquireLatestImage()` 官方文档：说明该 API 获取最新 image，并会丢弃较旧 image，适合实时消费场景。
- KCP 官方项目：KCP 是可靠 ARQ 协议，使用 conv 区分会话，协议本身不负责连接握手，上层需要自行管理会话语义。
- `kcp-base` Java 实现源码：`Ukcp` 暴露 `write()`/`close()` 等接口，内部存在 `writeBuffer`、KCP send/receive 队列，但没有稳定 public API 用于清空内部可靠队列。

