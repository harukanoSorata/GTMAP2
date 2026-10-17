# GTMAP APP TBOX 控制接入改造方案

## 1. 文档目的

本文档描述 GTMAP Android APP 接入 TBOX 设备的第一阶段方案。

本阶段目标：

- 用户可以在 APP 中注册/登录 GT 账号后绑定 TBOX。
- TBOX 使用模块 SN 作为设备标识。
- TBOX 二维码内容就是模块 SN。
- 扫码失败时可以手动输入模块 SN。
- TBOX 与蓝牙车锁都出现在同一个 APP 中。
- 两者共用现有车控界面。
- 蓝牙优先控制；蓝牙 2 秒没有收到回执时，自动使用 TBOX 通过 4G 控制。
- APP 启动时自动连接上一次最后使用的蓝牙设备和 TBOX 设备。
- 本阶段不判断蓝牙和 TBOX 是否属于同一辆车。

本阶段不做：

- 蓝牙设备与 TBOX 的车辆归属匹配。
- 自动判断 A 车蓝牙和 B 车 TBOX 的关系。
- 新增第二套车控页面。
- 短信验证码。
- 修改 TBOX 固件通信协议。

## 2. 已确认的业务规则

### 2.1 TBOX 设备标识

TBOX 的绑定输入只有一个核心字段：

```text
模块 SN
```

二维码内容直接是 SN 字符串，例如：

```text
MPN25LJ0P0643170P
```

二维码可以不带 JSON、不带 URL、不带额外前缀。

APP 扫码后直接执行：

1. 读取二维码文本。
2. 去除首尾空格。
3. 校验 SN 非空，长度不超过 128 个字符。
4. 调用服务器绑定接口。

如果二维码无法识别，用户可以手动输入相同的模块 SN。

### 2.2 登录要求

绑定 TBOX 前必须登录 GT 账号。

流程如下：

```text
点击添加 TBOX
  -> 检查本地 GT token
  -> 未登录：打开登录/注册窗口
  -> 已登录：进入扫码或手动输入
```

服务器负责最终判断账号是否存在、token 是否有效、设备是否允许绑定。

APP 不根据本地缓存直接认为绑定成功。

### 2.3 蓝牙与 TBOX 的关系

本阶段明确采用“两个独立设备列表”方案：

- 蓝牙设备由现有 `BikeLockStore` 管理。
- TBOX 设备由新增的 `TboxStore` 管理。
- 不建立蓝牙设备和 TBOX 设备之间的同车关系。
- 不阻止用户同时连接 A 车蓝牙和 B 车 TBOX。

因此本阶段只保证通信通道优先级，不保证两个通道控制的是同一辆车。

### 2.4 最后使用设备

APP 每次启动时：

- 自动连接上一次最后使用的蓝牙设备。
- 自动查询/连接上一次最后使用的 TBOX 设备。

蓝牙和 TBOX 分别保存自己的最后使用设备 ID。

```text
lastBluetoothDeviceAddress
lastTboxDeviceId
```

用户在各自卡片中切换设备后，应立即更新对应的最后使用 ID。

## 3. APP 现有代码接入点

### 3.1 现有蓝牙链路

当前蓝牙相关代码主要位于：

```text
app/src/main/java/com/gtapp/gtmap/bikelock/
```

关键组件：

- `BikeLockCoordinator.kt`
- `BikeLockStore.kt`
- `BikeLockBrandScreen`
- `BikeLockPairingBottomSheet.kt`
- `BikeLockProtocol.kt`

现有车控页面在 `HtmlReplicaUi.kt` 的 `HtmlReplicaTab.CarControl` 分支中调用蓝牙协调器。

第一阶段不重写蓝牙协议，也不移动现有蓝牙页面。

### 3.2 新增 TBOX 代码目录

建议新增：

```text
app/src/main/java/com/gtapp/gtmap/tbox/
├─ TboxDevice.kt
├─ TboxStore.kt
├─ TboxApi.kt
├─ TboxCoordinator.kt
├─ TboxControlResult.kt
└─ TboxUiState.kt
```

职责划分：

#### `TboxDevice.kt`

描述 APP 侧的 TBOX 设备：

```kotlin
data class TboxDevice(
    val id: String,
    val moduleSn: String,
    val displayName: String,
    val online: Boolean = false,
    val lastMessageAt: String? = null,
    val lastStatusAt: Long = 0L
)
```

#### `TboxStore.kt`

使用 Android 私有存储保存：

- 已绑定 TBOX 列表缓存。
- 当前选择的 TBOX ID。
- 上一次最后使用的 TBOX ID。

服务器列表是最终来源，本地缓存只用于启动时快速显示和恢复选择。

#### `TboxApi.kt`

只负责 HTTP 请求，不直接修改 Compose 状态。

主要方法：

```text
listDevices()
bindByModuleSn(moduleSn)
unbind(deviceId)
sendCommand(deviceId, method, params)
getCommandStatus(commandId)
```

#### `TboxCoordinator.kt`

负责：

- 初始化。
- 加载服务器设备列表。
- 启动时查询最后使用 TBOX。
- 切换 TBOX。
- 发起 TBOX 命令。
- 等待 TBOX 回执。
- 向 UI 提供 `StateFlow<TboxUiState>`。

#### `TboxUiState.kt`

建议包含：

```kotlin
data class TboxUiState(
    val devices: List<TboxDevice> = emptyList(),
    val activeDeviceId: String? = null,
    val status: TboxConnectionStatus = TboxConnectionStatus.Idle,
    val lastCommand: TboxCommandState? = null,
    val error: String? = null
)
```

状态至少包括：

```text
Idle
Loading
Querying
Online
Offline
CommandPending
Error
```

## 4. 设置页面改造

现有设置页面位于：

```text
HtmlReplicaUi.kt
SettingsScreenReplica(...)
```

新增卡片位置：

```text
仪表卡片
蓝牙车锁卡片
TBOX 卡片
```

不新增独立页面，不改变现有整体布局和颜色体系。

### 4.1 TBOX 卡片内容

未绑定时：

```text
TBOX 配对与连接
尚未绑定 TBOX

[扫码添加 TBOX]
[手动输入 SN]
```

已绑定时：

```text
TBOX 配对与连接
当前设备：MPN25LJ0P0643170P
状态：在线/离线/查询中

[切换设备]
[扫码添加]
[手动添加]
[解除绑定]
```

多个 TBOX 使用和蓝牙记忆设备一致的紧凑列表样式。

### 4.2 手动添加输入

手动添加使用现有 APP 风格的弹窗或底部面板，不新建复杂页面。

输入规则：

- 非空。
- 去除首尾空格。
- 长度不超过 128。
- 允许字母、数字及设备 SN 中实际存在的字符。
- 服务器返回设备不存在时显示明确错误。

## 5. TBOX 扫码绑定流程

### 5.1 入口检查

```text
用户点击“扫码添加 TBOX”
  -> 检查 SettingsStore 中的 GT token
  -> token 不存在或已过期：要求登录
  -> token 有效：打开扫码器
```

### 5.2 二维码处理

二维码文本直接当作模块 SN：

```kotlin
val moduleSn = scannedText.trim()
```

不复用投屏仪表的 `PairingQrPayload`，因为投屏仪表二维码是多字段结构，TBOX 二维码只有 SN。

### 5.3 服务器绑定

APP 调用：

```text
POST /api/gt/app/tbox/bind
```

请求：

```json
{
  "moduleSn": "MPN25LJ0P0643170P"
}
```

服务器执行：

1. 根据 `module_sn` 查询 `gt_device_assets`。
2. 确认设备存在且未报废、未退回。
3. 确认当前用户没有重复绑定。
4. 绑定为 Owner，或按照现有业务规则进入共享绑定。
5. 更新设备业务名称和绑定状态。
6. 返回设备概要，不返回 ThingsPanel token 和完整 ICCID。

成功响应：

```json
{
  "ok": true,
  "data": {
    "id": "asset-id",
    "moduleSn": "MPN25LJ0P0643170P",
    "displayName": "16620437374-MPN25LJ0P0643170P",
    "bindingRole": "owner"
  }
}
```

## 6. APP 启动连接流程

### 6.1 启动时序

```text
MainActivity.onCreate
  -> 初始化 BikeLockCoordinator
  -> 初始化 TboxCoordinator
  -> 蓝牙自动连接最后设备
  -> 如果用户已登录，加载 TBOX 列表
  -> 查询最后使用 TBOX 状态
  -> UI 显示各自状态
```

蓝牙和 TBOX 连接互不阻塞，不能因为 TBOX 网络异常阻止地图和蓝牙启动。

### 6.2 TBOX 查询状态

APP 启动时对最后使用 TBOX 发起：

```text
getStatus
```

服务器向 TBOX 下发 RPC。

只有收到 TBOX 最终回执才显示“在线”。以下情况显示“离线”或“查询失败”：

- MQTT 命令无法提交。
- TBOX 超时无回执。
- 设备没有有效绑定。
- token 失效。

ThingsPanel 的在线字段只作为辅助信息，不能代替本次查询回执。

## 7. 统一车控与回退策略

### 7.1 页面不感知传输方式

现有 `BikeLockBrandScreen` 保留。

页面继续只产生业务动作：

```text
lock
unlock
powerOn
powerOff
queryStatus
```

页面不直接调用：

- `BikeLockCoordinator`
- `TboxApi`
- MQTT
- HTTP

页面改为调用统一控制接口：

```text
VehicleControlCoordinator.execute(action)
```

### 7.2 控制优先级

```text
如果蓝牙当前已连接
  -> 蓝牙发送
  -> 等待最多 2000ms 的明确回执
  -> 回执成功：返回成功
  -> 超时/断开/写入失败：切换 TBOX

如果蓝牙未连接
  -> 直接切换 TBOX

如果没有可用 TBOX
  -> 返回控制失败
```

### 7.3 TBOX 控制命令

APP 调用：

```text
POST /api/gt/app/devices/{deviceId}/commands
```

车控示例：

```json
{
  "method": "vehicleControl",
  "params": {
    "action": "unlock",
    "commandId": "app-..."
  }
}
```

后端必须返回命令 ID，APP 继续查询最终状态。

### 7.4 命令结果

统一返回：

```text
BluetoothSuccess
BluetoothTimeoutThenTboxSuccess
TboxSuccess
TboxTimeout
NoTransport
```

车控页面只显示人话：

- 已通过蓝牙执行。
- 蓝牙无回执，已切换 4G 执行。
- 已通过 TBOX 执行。
- TBOX 未收到回执。
- 当前没有可用控制通道。

## 8. 后端需要新增或调整的接口

### 8.1 TBOX 绑定

新增：

```text
POST /api/gt/app/tbox/bind
```

### 8.2 TBOX 解绑

新增或复用：

```text
DELETE /api/gt/app/tbox/{deviceId}/binding
```

只能解除当前用户自己的绑定，不能删除设备资产。

### 8.3 命令状态

新增：

```text
GET /api/gt/app/commands/{commandId}
```

至少返回：

```text
commandId
method
status
message
submittedAt
deviceTime
```

### 8.4 设备列表

现有：

```text
GET /api/gt/app/devices
```

可以继续复用，但 APP 侧只筛选 `product_type = TBox` 或拥有 `module_sn` 的设备。

## 9. 数据与状态边界

### APP 本地保存

- 登录 token。
- TBOX 设备概要缓存。
- 最后使用 TBOX ID。
- TBOX 当前选择状态。
- 最近一次查询结果。

### 服务器保存

- 用户账户。
- TBOX 设备资产。
- 用户绑定关系。
- 设备在线状态。
- 命令记录和命令回执。

### APP 不保存

- ThingsPanel 设备访问 token。
- 完整 ICCID。
- TBOX MQTT 密码。
- 服务器内部管理员凭据。

## 10. 异常处理

| 情况 | APP 显示 | 是否切换 TBOX |
|---|---|---|
| 蓝牙未连接 | 蓝牙未连接 | 是 |
| 蓝牙写入失败 | 蓝牙连接异常 | 是 |
| 蓝牙 2 秒无回执 | 蓝牙无回执，正在使用 4G | 是 |
| TBOX 命令提交失败 | 4G 通道不可用 | 否 |
| TBOX 无最终回执 | TBOX 未响应 | 否 |
| 用户未登录 | 请先登录 | 否 |
| TBOX 未绑定 | 未绑定 TBOX | 否 |
| 服务器网络异常 | 网络连接失败 | 否 |

所有超时都必须结束，不允许后台无限轮询。

## 11. 施工顺序

### 第一阶段：服务器接口

1. 增加按模块 SN 绑定 TBOX 接口。
2. 增加 APP 解绑接口。
3. 增加命令状态查询接口。
4. 增加 TBOX 设备状态查询权限校验。
5. 写服务器接口测试。

### 第二阶段：APP TBOX 管理

1. 新增 `TboxDevice`、`TboxStore`。
2. 新增 `TboxApi`。
3. 新增 `TboxCoordinator` 和 `TboxUiState`。
4. 在设置页增加 TBOX 卡片。
5. 接入扫码 SN 绑定。
6. 接入手动 SN 绑定。
7. 接入多设备切换和解绑。

### 第三阶段：启动查询

1. APP 启动读取登录状态。
2. 加载服务器绑定设备。
3. 自动查询最后使用 TBOX。
4. 显示在线、离线、查询中。

### 第四阶段：统一车控

1. 抽象 `VehicleControlCoordinator`。
2. 将现有蓝牙控制包装为统一接口。
3. 让蓝牙控制返回明确回执结果。
4. 增加 2000ms 蓝牙超时。
5. 增加 TBOX 兜底控制。
6. 保持现有 `BikeLockBrandScreen` 外观和入口不变。

## 12. 验收标准

- 未登录用户点击绑定 TBOX 会先进入登录/注册。
- 登录后扫描只包含 SN 的二维码可以绑定设备。
- 扫码失败可以手动输入 SN 绑定。
- 不存在的 SN 有明确错误提示。
- 设置页能显示 TBOX 卡片。
- 多个 TBOX 可以切换。
- APP 重启后自动查询上一次使用的 TBOX。
- TBOX 有回执时显示在线，无回执时显示离线或超时。
- 蓝牙有回执时不发送 TBOX。
- 蓝牙 2000ms 无回执时自动发送 TBOX。
- 蓝牙未连接时直接发送 TBOX。
- 蓝牙与 TBOX 都不可用时车控失败且有明确提示。
- 现有蓝牙页面、仪表页面、地图页面视觉和行为不回归。
- 不产生重复绑定、不泄露设备访问 token 和完整 ICCID。

## 13. 本阶段明确取舍

本阶段接受以下业务取舍：

- 不判断蓝牙和 TBOX 是否属于同一辆车。
- 不建立跨设备车辆关联。
- 只实现通信优先级和最后使用设备恢复。
- 由用户自行保证当前蓝牙设备和 TBOX 设备选择正确。

后续如果需要解决“蓝牙 A 车、TBOX B 车”的问题，再增加车辆实体和设备关联，不在本阶段扩大改造范围。
