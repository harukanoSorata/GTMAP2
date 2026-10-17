# GTMAP 车辆域现状全局审计

日期：2026-08-28

## 1. 审计范围与结论

本次审计覆盖当前 Android 工程中的车库、添加设备、蓝牙车锁、TBOX、投屏仪表、账号、本地持久化和现有 APP 端云接口。

仓库中没有 GT 后端源码，因此云端现状只能依据 Android 已调用的 HTTP 接口和既有设计文档确认；数据库真实表结构仍需在后端仓库单独复核。

结论：当前工程没有“车辆”数据模型。蓝牙车锁、TBOX、投屏仪表各自保存，各自维护一个全局活动设备；车库和车控页面再临时拼接这些全局状态。这种结构无法表达“哪个硬件属于哪辆车”，因此 A 车蓝牙与 B 车 TBOX 串在一起不是偶发 Bug，而是当前模型必然产生的结果。

## 2. 当前工程结构

工程只有一个 Android `app` 模块，尚未使用 Room、DataStore、SQLite DAO、依赖注入或 Repository 层。

核心文件规模：

| 文件 | 约行数 | 当前职责 |
| --- | ---: | --- |
| `HtmlReplicaUi.kt` | 6554 | 多个页面、车库组装、设置、车控路由、TBOX 兜底、弹窗 |
| `MainActivity.kt` | 4421 | 权限、扫码、生命周期、三套设备入口、导航、OTA、Compose 接线 |
| `DevicePairingCoordinator.kt` | 2890 | 投屏仪表配网、热点、BLE、UDP、状态监控、记忆设备 |
| `BikeLockCoordinator.kt` | 1054 | 蓝牙扫描、连接、认证、查询、控制、重连、车锁状态 |
| `BikeLockBrandScreen.kt` | 823 | 厂商页面分派及共享车控 UI |
| `GarageScreen.kt` | 652 | 新车库及侧页 UI |
| `TboxCoordinator.kt` | 179 | TBOX 列表、全局活动设备、命令和位置查询 |

通信协议实现本身已经按模块分开，主要问题发生在设备归属、持久化和 UI 接线层。

## 3. 当前设备模型

### 3.1 蓝牙车锁

`BikeLockSavedDevice` 以蓝牙 MAC 地址为主键，保存：

- 地址、名称、认证 Profile、系统 Bond 状态。
- `vehicleModelCode`、厂商、协议版本、主机版本。
- 页面键、图片、车型确认时间。
- 最后连接时间、最后选择时间。

`BikeLockCoordinator` 只有一个 `activeDevice` 和一套全局车锁状态。启动时选择最近使用的车锁自动连接。系统中符合条件的 Bond 设备会被直接导入车库。

### 3.2 TBOX

`TboxDevice` 保存服务器设备 ID、模块 SN、显示名、在线字段、最后消息、位置缓存。

`TboxCoordinator` 只有一个全局 `activeDeviceId`。刷新服务器列表后，如果原活动 ID 无效，会直接选择列表第一项。所有位置和命令调用都使用这个全局活动 TBOX。

### 3.3 投屏仪表

`RememberedPairingDevice` 以 `deviceId` 为标识，保存 Wi-Fi MAC、BLE MAC、IP、端口和最后发现时间。

`DevicePairingCoordinator` 只有一套全局连接状态。设备列表最多持久化 6 台，但设备没有车辆归属字段。

### 3.4 不存在的模型

当前没有以下概念：

- `Vehicle` / 车辆容器。
- A01、A02 之类的账号内车辆编号。
- 车辆与蓝牙、TBOX、仪表的关联关系。
- 当前选中的车辆 ID。
- 模块能力集合和模块级运行状态。
- 同一车辆内的控制通道路由约束。

## 4. 本地持久化全量统计

车辆域现在有三套独立 JSON `SharedPreferences`：

| 存储文件 | Key | 内容 | 最终来源 | 主要风险 |
| --- | --- | --- | --- | --- |
| `bike_lock_store` | `devices` | 蓝牙车锁列表和车型 | 本机/系统蓝牙 | 不区分账号，不记录所属车辆 |
| `gtmap_pairing_devices` | `devices` | 仪表列表，最多 6 台 | 本机配网结果 | 不区分账号，不记录所属车辆 |
| `gtmap_tbox` | `devices` | TBOX 列表和位置缓存 | 服务器缓存 | 不区分账号，退出账号后可能残留旧账号设备 |
| `gtmap_tbox` | `active_device_id` | 全局活动 TBOX | 本地选择 | 与当前车库车辆没有关系 |

其他持久化：

| 存储 | 内容 | 是否应进入车辆数据库 |
| --- | --- | --- |
| `gtmap_settings` | 主题、投屏参数、权限提示、地点、账号 token 等 | 否，属于应用设置/会话 |
| `NAVI_STRATEGY` | 高德昼夜模式兼容值 | 否，SDK 设置 |
| `cacheDir/ota_upload` | 临时 OTA 文件 | 否，缓存 |
| `filesDir/ota_remote` | 远程 OTA 下载和解包 | 否，文件资源 |
| `filesDir/app_update` | APK 更新包 | 否，文件资源 |

统计结果：源码共有约 60 处 `getSharedPreferences()` 调用；车辆绑定数据明确分散在 3 个设备 Store 中。项目没有 Room/DataStore/SQLite 实现。

“本地库只能有一个”应限定为车辆及其已绑定硬件只写一个车辆数据库。主题、权限偏好和账号会话不应塞进车辆表；登录 token 更不应与普通车辆数据放在同一个未加密表中。

## 5. 当前实际流程

### 5.1 APP 启动

1. `MainActivity` 初始化 `BikeLockCoordinator` 和 `TboxCoordinator`。
2. 蓝牙协调器加载本地车锁、导入系统 Bond 设备并自动连接最近设备。
3. TBOX 协调器先加载未按账号隔离的缓存，再请求 `/api/gt/app/devices`。
4. 仪表协调器另行加载记忆设备并尝试恢复配网。
5. 三套恢复流程互不知道对方属于哪辆车。

### 5.2 当前车库

`HtmlReplicaUi.kt` 临时构造 `GarageVehicleUi`：

1. 只要存在蓝牙车锁，就把每个蓝牙车锁当成一辆车。
2. 只有蓝牙车锁列表为空时，才把 TBOX 列出来。
3. 投屏仪表完全不进入车库车辆列表。
4. 点击蓝牙项会连接该蓝牙并进入车控。
5. 点击 TBOX 项会进入旧设置页，而不是车控页。

所以当前车库并不是车辆列表，只是一个有互斥条件的设备列表。

### 5.3 当前添加设备

- 蓝牙搜索成功后直接写入 `BikeLockStore`。
- 扫描仪表码成功后直接写入 `PairingDeviceStore`。
- 扫描 TBOX SN 成功后调用云端绑定，再把列表缓存写入 `TboxStore`。
- 添加入口没有目标车辆 ID，因此无法区分“创建新车”和“给 A01 增加模块”。

### 5.4 当前车控

车控页面以全局活动蓝牙设备决定页面模板，但同时：

- 位置来自全局活动 TBOX。
- `poweredOn`、`doorsLocked`、`tailgateOpen` 优先取全局 TBOX 状态，再取蓝牙状态。
- 日志直接合并两套全局日志。
- 只要账号有任意 TBOX，蓝牙 2 秒无回执就向该全局 TBOX 发命令。
- 设置命令始终直接发给蓝牙协调器。

这里没有任何代码验证活动蓝牙和活动 TBOX 属于同一辆车。

## 6. 问题分级

### P0：可能控制错误车辆

`hasTbox` 只表示账号下存在任意 TBOX。当前蓝牙超时后会操作全局活动 TBOX，因此 A 车蓝牙与 B 车 TBOX 可以被同一个按钮连续控制。

### P0：TBOX 本地缓存未按账号隔离

`TboxStore` 没有用户 ID。退出账号只删除 token，不清除或切换 TBOX 缓存。换账号、token 失效或离线启动时可能短暂展示上一个账号的数据。

### P1：车控入口错误依赖蓝牙

`hasSavedBikeLock` 同时控制车控页可见性、底部入口和无设备跳转。TBOX-only 车辆无法成为正常车控车辆。

### P1：状态合并没有时效和来源

当前使用 Kotlin Elvis 运算符合并 TBOX 与蓝牙状态，没有时间戳、来源、质量和目标车辆校验。旧 TBOX 状态可以覆盖刚收到的蓝牙状态。

### P1：全局活动设备造成隐式路由

三套协调器都围绕“当前活动设备”工作。页面调用命令时不传车辆 ID 或模块 ID，无法在代码审查中证明命令目标正确。

### P1：解绑语义不完整

删除蓝牙等于从车锁 Store 删除；解绑 TBOX 等于服务器解除账号绑定；删除仪表等于删除本地记忆。当前没有“从车辆移除模块但保留车辆”和“删除车辆”的统一语义。

### P2：业务逻辑位于 UI

设备列表拼装、蓝牙到 TBOX 动作映射、2 秒回退和状态合并均在 `HtmlReplicaUi.kt`。UI 文件同时承担 Repository、Use Case 和 Router 职责。

### P2：账户实现存在遗留路径

`SettingsStore.registerLocalAccount()`、`loginLocalAccount()` 和 `LocalAccountAuthResult` 当前没有调用者，但仍保留本地明文密码逻辑。远程登录已经使用 `GtAccountApi`，这套旧逻辑应在确认迁移后移除。

### P2：测试缺口

当前测试主要覆盖车锁协议和扫码解析，没有覆盖：

- Store 迁移与账号隔离。
- 多车辆设备归属。
- 同车控制路由。
- 蓝牙超时后的 TBOX 目标校验。
- 登出/切换账号。
- 车库聚合和删除行为。

## 7. 可移除与必须保留的旧代码

以下不是立即删除清单，而是达到对应切换条件后才能删除。

### 7.1 迁移完成后可删除

| 旧代码 | 删除条件 | 替代物 |
| --- | --- | --- |
| `BikeLockStore.kt` | Room 迁移验证、双读比对完成 | 单一 `VehicleRepository` |
| `TboxStore.kt` | 账号车辆同步及缓存迁移完成 | 单一 `VehicleRepository` |
| `PairingDeviceStore.kt` | 仪表模块迁移及自动恢复改接完成 | 单一 `VehicleRepository` |
| 车库中的临时 `buildList` 设备拼装 | 车库改读 `VehicleSummary` | `ObserveGarageVehicles` |
| `hasSavedBikeLock` 对车控入口的限制 | 车控按车辆能力开放 | `VehicleCapabilities` |
| UI 内 `tboxActionForBikeLockCommand()` | 控制动作改为领域枚举 | `VehicleControlRouter` |
| UI 内蓝牙 2 秒回退代码 | 路由器通过同车模块执行 | `VehicleControlRouter.execute()` |
| `TboxCoordinator.preferBluetoothState()` | 状态不再互相清空 | 模块状态聚合器 |
| `TboxUiState.activeDeviceId` 的全局选择语义 | 所有调用显式传 TBOX 模块 ID | 车辆会话上下文 |
| 本地账号注册/登录及明文密码字段 | 远程账号流程回归完成 | `GtAccountApi` + 安全会话存储 |

### 7.2 可以整理，但不应整文件删除

- `BikeLockCoordinator`：保留 BLE 协议和连接实现，移除持久化所有权，并改为显式目标模块。
- `TboxCoordinator`：保留网络命令与回执，移除全局活动设备和跨通道状态覆盖。
- `DevicePairingCoordinator`：保留仪表配网、热点和 UDP；持久化改走车辆 Repository。
- `BikeLockVehicleCatalog`：车型图片/页面解析仍有用；其中 control/settings 定义目前未被页面消费，可在页面注册表稳定后精简。
- `HtmlReplicaUi.kt`：逐步拆出车辆域接线，不能一次删除，因为旧主页和设置页仍需保留。

### 7.3 必须保留

- `BikeLockProtocol.kt`、`BikeLockGattClient.kt` 及已验证的车锁回执逻辑。
- 仪表配网协议、热点、UDP 发现和投屏链路。
- TBOX HTTP 命令与最终回执协议。
- 厂商独立页面及 DW01A 页面。
- 旧主页和旧设置页兼容入口，直到产品明确下线。

## 8. 审计边界

本仓库没有后端实现，无法确认服务器表约束、事务、账号 ID、设备资产唯一索引及现有绑定历史。重构前必须在后端仓库验证这些内容，不能仅依据 APP 返回 JSON 推断生产数据库。

