# BCM控制核心状态机与车控统一改造计划

## 核心改造思路

现在车控页最容易混乱的地方，是把“蓝牙锁”和“TBOX”当成了两辆不同的车，或者两套互相抢状态的控制系统。实际上不是这样。

**蓝牙模块和 TBOX 的最终目标都是同一个 BCM。** BCM 才是真正负责车门开关锁、车辆上电下电的控制核心；蓝牙和 TBOX 只是把手机命令送到 BCM 的两条不同通道。因此，APP 页面不应该问“蓝牙现在说什么”或“TBOX 现在说什么”，而应该只问：**这辆车的 BCM 当前是什么状态。**

以后每一辆车先是一个虚拟车辆容器，例如 `A01`、`A02`。用户可以给它起名字；如果暂时不取名，就一直显示默认编号。蓝牙锁、TBOX、仪表都是挂在这辆车下面的模块，不能用某个设备名称、SN 码、MAC 地址或车型代号替代车辆标题。

车控命令也按这个原则处理：

- 只有蓝牙锁时，就通过蓝牙控制 BCM。
- 只有 TBOX 时，就通过 TBOX 控制 BCM。
- 蓝牙锁和 TBOX 都有时，蓝牙已连接就优先用蓝牙；蓝牙断开或没有响应时，立即改用**同一辆车**的 TBOX。
- 不管命令从哪条通道发出，最终回执都交给同一个“BCM控制核心状态机”。状态机确认 BCM 已解锁、已闭锁、已上电或已下电后，界面才变化。

这样做可以解决三个核心问题：

1. 蓝牙和 TBOX 不会各自改一套状态，车控页不会来回跳。
2. 不会因为“手机命令发出去了”就假装车辆已经执行成功，必须等 BCM 的明确回执或可靠查询。
3. 不保存旧状态。用户离开 APP 后用钥匙操作车辆，手机不会带着过期状态回来误导用户；重新打开 APP 能查到就更新，查不到则统一按安全默认值显示为“已闭锁、已下电”。

首期状态机只管理两件事：**开关锁**与**上下电**。尾门目前没有可靠持续状态回执，只保留命令成功提示和倒计时，不假装它存在“已开/已关”的长期状态。

## 1. 改造目标

车控页不再以蓝牙锁型号、当前选中的 TBOX，或某个设备的临时 UI 状态作为标题和状态来源。每个车辆容器拥有独立的控制目标与运行态：

- 标题默认显示车辆容器编号，例如 `A01`、`A02`。
- 用户为车辆取名后，标题显示用户名称；车辆编号仍保留为内部稳定标识和次要信息。
- 蓝牙锁与 TBOX 都是向同一 BCM 发送控制数据的通道，而不是两套彼此独立的车辆状态。
- 新增可扩展的 **BCM控制核心状态机**，作为开关锁、上下电状态的唯一 UI 数据源。
- BCM 状态只存在于内存，不保存“上一次状态”。应用新启动、车辆刚添加或查询不被旧型号支持时，界面统一回到“已闭锁、已下电”的安全默认值。

本轮只实现开关锁和上下电两个维度。尾门命令仍可发送，但不进入 BCM 状态机，因为当前没有可靠的持续状态回执。

## 2. 当前代码现状与问题

| 当前位置 | 现在的职责 | 需要收口的问题 |
| --- | --- | --- |
| `vehicle/runtime/VehicleRuntimeRouter.kt` | 读取同车模块、BLE 优先发送、TBOX 命令兜底 | BLE/TBOX 命令成功后直接修改 `doorsLocked`、`poweredOn`，没有区分“运输层写入成功”和“BCM 已确认状态”。 |
| `vehicle/runtime/VehicleRuntimeState.kt` | 按 `vehicleId` 保存内存运行态 | `doorsLocked`、`poweredOn`、`tailgateOpen` 仍是普通字段，缺少状态来源、置信度、请求代际和通道信息。 |
| `device/bikelock/connection/internal/BikeLockCoordinator.kt` | BLE GATT、认证、查询、回执解析、重连 | 已能解析部分开关锁与上下电回执；其状态只能作为 BCM 的输入，不能再被车控页直接择一显示。 |
| `device/tbox/connection/internal/TboxCoordinator.kt` | TBOX 命令、轮询回执、在线和位置数据 | 已能映射 `locked/doorsLocked`、`powerOn/poweredOn`；同样应转换为 BCM 事件。 |
| `HtmlReplicaUi.kt` 正式车辆路由 | 组合车辆页面参数 | 当前“有 TBOX 就显示 TBOX 状态，否则显示蓝牙状态”，会使同一 BCM 的界面来源随模块存在与否跳变。标题也优先使用设备名称或型号。 |

现有 `VehicleRuntimeRouter` 的“只找同一车辆模块、BLE 已连接时优先、否则同车 TBOX”边界正确，继续保留；本计划只替换状态归属和显式通道选择，不修改 BLE 帧、GATT、TBOX HTTP/MQTT、仪表协议。

## 3. 车辆标题与命名规则

### 3.1 标题优先级

车辆标题固定按以下顺序获取：

```text
车辆自定义名称（displayName，非空）
    -> 车辆容器编号（displayCode，例如 A01）
```

不得再使用蓝牙名称、TBOX SN、仪表设备号、厂商代号或车型代号作为车控页标题。型号可以作为标题下方的辅助标签，但不会覆盖车辆名。

### 3.2 创建后的命名流程

首个设备成功绑定并原子创建车辆容器后，显示统一风格的命名弹窗：

| 用户操作 | 结果 |
| --- | --- |
| 输入名称并确认 | 调用 `renameVehicle(vehicleId, name)`，更新 Room；已登录且云端可用时同步车辆名称。 |
| 点击“稍后” | `displayName` 保持空，页面显示默认 `A01` / `A02`。 |
| 关闭或返回 | 等同“稍后”，不影响已经成功的设备绑定。 |

命名弹窗只在新容器的首个模块绑定成功后出现，避免用户为一个失败或半成品车辆命名。后续可以在车辆管理入口再次修改名称。

### 3.3 数据层最小扩展

现有 `Vehicle.displayCode` 和 `displayName` 已足够承载该规则。仅补充 Repository/Cloud Repository 的重命名方法及对应事务，不新建第二张车辆表，也不把运行状态写入 Room。

## 4. BCM控制核心状态机

### 4.1 位置与职责

新增目录：

```text
vehicle/runtime/bcm/
    BcmControlState.kt
    BcmControlEvent.kt
    BcmControlStateMachine.kt
    BcmControlChannelSelector.kt
    BcmControlStatusMapper.kt
```

状态机按 `vehicleId` 隔离，仅负责把 BLE/TBOX 的已验证输入归并为同一 BCM 状态。它不直接调用 GATT、网络 API、Room 或 Compose UI。

### 4.2 首期状态模型

```kotlin
enum class BcmLockState { LOCKED, UNLOCKED }
enum class BcmPowerState { POWERED_OFF, POWERED_ON }
enum class BcmStateConfidence { DEFAULTED, CONFIRMED }
enum class BcmControlChannel { BLE, TBOX, NONE }

data class BcmControlCoreState(
    val vehicleId: String,
    val lockState: BcmLockState = LOCKED,
    val powerState: BcmPowerState = POWERED_OFF,
    val lockConfidence: BcmStateConfidence = DEFAULTED,
    val powerConfidence: BcmStateConfidence = DEFAULTED,
    val activeChannel: BcmControlChannel = NONE,
    val pendingAction: VehicleAction? = null,
    val lastConfirmedAt: Long? = null,
    val queryState: BcmQueryState = BcmQueryState.Idle,
    val sessionGeneration: Long,
)
```

`DEFAULTED` 表示本次进程中没有取得可靠状态，不表示真实车辆一定已闭锁或下电；为了避免旧型号无查询回执时界面长期显示“未知”，UI 仍统一显示“已闭锁、已下电”。一旦收到可验证查询或动作回执，对应维度标记为 `CONFIRMED`。

未来需要增加报警、尾门、座桶、设防等能力时，新增独立状态维度和事件即可，不改变锁车/电源既有状态的定义。

### 4.3 事件模型

状态机只接收带明确车辆、模块、会话代际和来源的数据：

| 事件 | 来源 | 允许改变的状态 |
| --- | --- | --- |
| `SessionStarted` | 当前车辆会话启动 | 建立新的 `sessionGeneration`，锁定为默认闭锁、下电。 |
| `StatusQuerySucceeded` | BLE 或 TBOX 的状态查询解析结果 | 更新查询中实际返回的锁、电状态。 |
| `ActionAcknowledged` | 已被协议/服务端识别为明确动作回执 | 仅更新该动作对应的锁或电状态。 |
| `ActionRejected` / `QueryUnsupported` / `QueryTimedOut` | 通道结果 | 清除等待态；不把猜测结果写成已确认。 |
| `ChannelChanged` | 通道选择器 | 更新当前使用通道，不更改锁/电状态。 |
| `SessionStopped` | 车辆切换、退出登录、解绑、资源回收 | 清除该车辆内存状态。 |

以下输入必须丢弃：车辆 ID 不一致、模块不属于该车、请求 ID 不一致、会话代际已过期、或已切换账号后迟到的 BLE/TBOX 回执。

### 4.4 关键规则

1. **不乐观改状态**：点击按钮、GATT write 成功、HTTP 请求已提交，均只能设置 `pendingAction`，不能立即把界面切成“已解锁”或“已上电”。
2. **只接受确认回执**：BLE 需由现有协议解析确认对应动作或状态帧；TBOX 需得到服务端已确认的设备回执或带明确状态的查询结果。普通 `submitted/pending` 不改 BCM 状态。
3. **首次查询优先**：当前车辆建立 BLE/TBOX 会话后，分别发起该通道已有能力支持的状态查询。没有查询能力、超时或旧型号不返回时，保持默认闭锁、下电。
4. **不跨进程保存**：进程结束、应用重启或车辆解绑后清除内存状态。用户使用钥匙改变车辆状态不会被旧手机缓存误导；下次查询成功后自然修正。
5. **不处理尾门状态**：尾门按钮的倒计时/回执提示保留在车控交互层，不写入 `BcmControlCoreState`。

## 5. BLE 与 TBOX 通道选择

### 5.1 选择规则

每一次动作都从目标车辆聚合数据中选择模块，禁止读取账号下其他车辆、全局活动设备或列表第一项。

| 当前车辆模块情况 | 本次命令通道 |
| --- | --- |
| 仅蓝牙锁 | BLE。未连接则返回“蓝牙已断开，重连中”，不伪造 TBOX。 |
| 仅 TBOX | TBOX。 |
| 蓝牙锁 + TBOX，BLE 已连接且目标匹配 | 先 BLE；最多等待 2 秒明确 BCM 回执。 |
| 蓝牙锁 + TBOX，BLE 断开、目标不匹配或正在重连 | 直接 TBOX，不等待 BLE。 |
| 蓝牙锁 + TBOX，BLE 已连接但 2 秒内无明确回执 | 同一车辆的 TBOX 接管；BLE 的迟到回执仍可更新原车辆 BCM 状态，但不能影响其他车。 |
| 两者都不可用 | 明确返回无可用控制通道，不改 BCM 状态。 |

这里的“BLE 已连接”必须以 `BikeLockConnectionPort` 的 `DeviceConnectionState.Connected` 且硬件标识与当前车辆蓝牙模块一致为准。系统是否保持蓝牙连接、是否处于 Bond 状态，不可替代 APP GATT 会话的连接判断。

### 5.2 Router 改造边界

`VehicleRuntimeRouter` 仍负责命令路由和 2 秒回退，但不再直接写：

```text
doorsLocked
poweredOn
tailgateOpen
```

它改为：

```text
选择同车通道
    -> 投递 BcmControlEvent.CommandStarted
    -> 调用 BLE/TBOX
    -> 由解析后的确认回执投递 ActionAcknowledged / StatusQuerySucceeded
    -> BCM 状态机更新
```

现有 `VehicleRuntimeStateStore` 继续存放在线、连接、位置、错误等运行信息。锁、电状态逐步从其中移除或标记为兼容镜像；车控 UI 只读 BCM 状态机。

## 6. 现有状态输入映射

| 产品通道 | 现有可信输入 | 映射到 BCM |
| --- | --- | --- |
| 蓝牙锁 | `BikeLockProtocol` 解析出的 `poweredOn`、`doorsLocked`；Coordinator 已识别的 `0x21`、`0x23`、`0x24` 等动作回执 | `StatusQuerySucceeded` 或 `ActionAcknowledged(channel = BLE)`。DW 主机状态中被明确忽略的门锁位继续忽略，不能误覆盖锁状态。 |
| TBOX | TBOX 返回中的 `doorsLocked/locked`、`poweredOn/powerOn`，以及服务端确认的锁/电动作回执 | `StatusQuerySucceeded` 或 `ActionAcknowledged(channel = TBOX)`。位置刷新和仅 `submitted` 的命令不更新锁、电状态。 |
| 仪表 | 本阶段不作为 BCM 控制通道 | 不写 BCM 状态；仪表仍使用自身投屏与连接逻辑。 |

为防止字段含义不一致，产品解析器先输出各自的结构化状态，再由 `BcmControlStatusMapper` 进行唯一映射。Compose 页面、Router 和 Coordinator 不得自行解释 `doorsLocked`、`armed`、`powerOn` 等原始字段。

## 7. 车控页面统一改造

### 7.1 标题与状态栏

- 所有厂商、所有已识别或未识别型号的正式车控页，标题均显示 `vehicle.displayName ?: vehicle.displayCode`。
- 型号仅作为辅助信息，例如 `DW01`，不得参与标题选择。
- 状态栏文案完全来自 `BcmControlCoreState`：

```text
已解锁 · 已上电
已闭锁 · 已下电
```

- 通道和连接异常单独显示，例如“蓝牙已断开，重连中”或“TBOX 离线”；不能把车型改成“暂不支持”，也不能覆盖 BCM 已确认的车型资料。

### 7.2 按钮规则

| 控件 | 状态机输入 | 点击后动作 | 视觉更新条件 |
| --- | --- | --- | --- |
| 锁车/解锁按钮 | `lockState` | `Lock` 或 `Unlock` | 仅确认回执或查询结果抵达后切换图标、颜色和文案。 |
| 上电/下电按钮 | `powerState` | `PowerOn` 或 `PowerOff` | 仅确认回执或查询结果抵达后切换图标、颜色和文案。 |
| 尾门按钮 | 不读取 BCM 状态 | `OpenTailgate` | 保持现有回执提示和短时操作限制，不写成“尾门持续开启/关闭”状态。 |

当车辆处于 `POWERED_ON` 时，现有“上电禁操作车锁”限制继续以 BCM `powerState` 判断。默认下电状态允许发锁车/解锁命令；收到确认上电后立即禁用锁车按钮。

## 8. 实施顺序

| 里程碑 | 改动范围 | 完成条件 |
| --- | --- | --- |
| M1 | 新增 BCM 纯模型、事件和 reducer；为每车建立内存状态流 | 无 Android 通信依赖，可单测默认值、确认状态和过期事件丢弃。 |
| M2 | 新增 BLE/TBOX 状态映射器；连接成功后触发首查 | 原始协议字段只在 Mapper 中解释，旧型号无查询回执保持默认。 |
| M3 | 改造 `VehicleRuntimeRouter` 为显式通道选择和事件投递 | BLE/TBOX 同车选择、2 秒回退、失败不改状态。 |
| M4 | 车控页切换为读取 BCM 状态；统一标题来源 | 所有型号页面标题均为车辆名或 A 编号，按钮/文案不再直接择一读取 BLE/TBOX UI state。 |
| M5 | 新车命名弹窗、重命名 Repository 接口和云端同步适配 | “稍后”稳定显示 A 编号，已有车辆不受影响。 |
| M6 | 回归清理与测试 | 无跨车回执、无状态持久化、尾门不误入状态机。 |

每个里程碑独立提交和验证。M1/M2 不改页面；M3 不改蓝牙和 TBOX 协议；M4 只替换页面状态来源，避免把界面重构与通信改造混在同一批修改中。

## 9. 测试计划

### 状态机单元测试

- 新会话、查询超时和旧型号不支持查询时均为“已闭锁、已下电、默认值”。
- BLE 锁车、解锁、上电、下电的确认回执分别更新对应维度。
- TBOX 的已确认状态/动作回执更新同样的状态机。
- HTTP/GATT 提交成功但没有明确回执时不改变状态。
- 旧车辆、旧账号、旧会话代际的迟到回执被丢弃。
- 进程状态清理后不恢复上一次锁、电结果。

### 路由测试

- BLE-only、TBOX-only、BLE+TBOX 三种车辆各自选择正确通道。
- 双模块车辆中 BLE 已断开时立即走同车 TBOX。
- BLE 已连接但两秒没有确认回执时，只回退同车 TBOX。
- A01 的蓝牙或 TBOX 回执不能更新 A02。
- 两个通道均不可用时返回明确错误，BCM 状态不被命令污染。

### UI 与命名测试

- `displayName` 非空时显示用户名称；为空时显示 `A01`/`A02`。
- 创建设备后的“稍后”不阻塞绑定，不产生空容器。
- 所有车控页从 BCM 状态读取锁、电文案和按钮颜色。
- 尾门交互仍遵循原回执与倒计时，不显示虚构尾门状态。

## 10. 非目标与验收标准

本轮不修改 BLE 验证口令、系统 Bond 鉴权、重连帧、TBOX 服务端协议、仪表投屏协议，也不把尾门、设防或震动功能强行塞入 BCM 状态机。

完成后应同时满足：

1. 所有车控页标题统一为用户车辆名或默认 A 编号。
2. BLE 与 TBOX 不再各自决定页面锁、电状态，而是共同向 BCM 控制核心状态机提供事件。
3. 命令发送成功不再被当作 BCM 状态成功；只有确认回执或可靠查询会更新 UI。
4. 状态不落库、不跨进程保存；无查询结果时稳定默认闭锁、下电。
5. BLE/TBOX 仅能控制并更新同一车辆容器，BLE 断开时可立即使用同车 TBOX。
6. 尾门保持独立交互，不制造不存在的持续状态。
