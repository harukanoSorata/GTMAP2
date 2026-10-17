# GTMAP 车辆容器重构实施方案

日期：2026-08-28

## 1. 重构目标

把当前“设备即车辆”改为“车辆包含设备模块”：

```text
账号
  -> A01 车辆
       -> 蓝牙车锁（可选）
       -> TBOX（可选）
       -> 投屏仪表（可选）
  -> A02 车辆
       -> ...
```

核心约束：

1. 车库只展示车辆，不直接展示设备。
2. 车控入口属于车辆，不属于蓝牙。
3. 首次绑定任意模块会创建车辆容器。
4. 从某辆车内部添加模块时，只能挂到该车，不创建新车。
5. 控制回退只能使用同一车辆内的 TBOX。
6. 蓝牙、TBOX、仪表连接和错误状态始终独立。
7. 车辆绑定信息在本地只写一个 Room 数据库。
8. 协议实现尽量不动，先重构所有权和调用接口。

## 2. 建议新增模块边界

仍可保留单 Android module，但新增文件级目录：

```text
vehicle/
  data/
    VehicleDatabase.kt
    VehicleDao.kt
    VehicleEntities.kt
    VehicleRepository.kt
    LegacyVehicleMigration.kt
    VehicleRemoteDataSource.kt
  domain/
    Vehicle.kt
    VehicleModule.kt
    VehicleCapabilities.kt
    VehicleAction.kt
    VehicleRuntimeState.kt
    VehicleControlRouter.kt
    VehicleStateAggregator.kt
  runtime/
    VehicleSessionCoordinator.kt
    BikeLockTransportAdapter.kt
    TboxTransportAdapter.kt
    InstrumentTransportAdapter.kt
  ui/
    GarageViewModel.kt
    VehicleControlViewModel.kt
    VehicleBindingViewModel.kt
```

Compose 页面不直接访问 Store、API 或三个 Coordinator，只消费 ViewModel 暴露的车辆状态并发送领域动作。

## 3. 单一本地数据库

新增 Room 数据库文件：

```text
gtmap_vehicle.db
```

### 3.1 `vehicles`

| 字段 | 说明 |
| --- | --- |
| `local_id` | 本地 UUID，离线也能创建 |
| `server_id` | 云端车辆 ID，可空 |
| `account_id` | 所属账号 ID；游客车辆使用明确的 guest scope |
| `display_code` | A01、A02；云端车辆以服务器为准 |
| `display_name` | 用户自定义名称，可空 |
| `profile_key` | 当前车辆页面模板，例如 `DW01A`、`GENERIC` |
| `created_at` / `updated_at` | 时间 |
| `last_used_at` | 车库恢复选择 |
| `sync_state` | LOCAL_ONLY、SYNCED、PENDING、CONFLICT |
| `server_version` | 乐观锁版本 |

### 3.2 `vehicle_modules`

| 字段 | 说明 |
| --- | --- |
| `module_id` | 本地 UUID |
| `vehicle_id` | 外键指向 `vehicles.local_id` |
| `type` | BIKE_LOCK、TBOX、INSTRUMENT |
| `hardware_key` | 规范化唯一标识 |
| `display_name` | 界面名称 |
| `server_asset_id` | 云端资产 ID，可空 |
| `binding_state` | BOUND、PENDING、DETACHED、ERROR |
| `verified_at` | 最近一次真实验证时间 |
| `created_at` / `updated_at` | 时间 |

首期约束：同一辆车每种模块最多一个；同一硬件在当前账号下只能绑定到一辆车。

`hardware_key` 规则：

- 蓝牙：规范化大写 MAC。
- TBOX：服务器资产 ID 为主，SN/IMEI 作为别名。
- 仪表：`GTSTREAM_XXXXXX` 的稳定 deviceId。

### 3.3 模块详情表

- `bike_lock_details`：Profile、Bond、车型原始字段、`vehicleModelCode`、页面键、身份查询时间、最后连接时间。
- `tbox_details`：模块 SN、IMEI、服务器设备 ID、最后位置和服务器状态缓存。
- `instrument_details`：Wi-Fi MAC、BLE MAC、最近 IP/端口、固件、最后发现时间。

运行中的 GATT Session、socket、命令 Pending、瞬时在线状态不写数据库。

### 3.4 不进入车辆数据库的数据

- 主题、权限提示、投屏画质等应用设置。
- 登录密码。
- MQTT/ThingsPanel 密钥。
- GATT Session、热点 Reservation、socket。
- 原始通信日志。

账号 token 应迁移到 Keystore 支持的安全会话存储，不建议写入 Room。

## 4. Repository 契约

```kotlin
interface VehicleRepository {
    fun observeVehicles(accountId: String): Flow<List<Vehicle>>
    fun observeVehicle(vehicleId: String): Flow<VehicleAggregate?>
    suspend fun createVehicle(accountId: String): Vehicle
    suspend fun attachModule(vehicleId: String, module: VehicleModule)
    suspend fun detachModule(vehicleId: String, moduleId: String)
    suspend fun deleteVehicle(vehicleId: String)
    suspend fun selectVehicle(vehicleId: String)
    suspend fun sync(accountId: String)
}
```

只有 Repository 可以写车辆表。三个通信 Coordinator 不再拥有设备列表持久化权，只接收模块配置并返回运行状态。

## 5. 分阶段施工

### 阶段 0：保护现状

- 为三套旧 Store 写读取和迁移测试。
- 为当前 BLE 命令回执、TBOX 命令回执、仪表恢复补充回归测试。
- 保存真实 DW01 数据样本：`vehicleModelCode=DW01`，原始字段 `version=0/hostsUpVersion=1`。
- 不在这一阶段调整协议或 UI。

### 阶段 1：建立 Room 和只读车辆模型

- 引入 Room/KSP。
- 新增表、DAO 和 `VehicleRepository`。
- 首次启动运行一次幂等迁移。
- 暂时双读：新库为主，旧 Store 仅用于迁移校验。
- 所有迁移记录写版本号，不反复生成 A01。

### 阶段 2：迁移旧数据

旧数据没有归属关系，禁止把“第一个蓝牙 + 第一个 TBOX + 第一个仪表”自动合并。

安全迁移规则：

1. 云端已有 TBOX：每个现有 TBOX 由服务器创建或映射一辆车辆。
2. 本地蓝牙：每个未明确归属的车锁先创建独立本地车辆。
3. 本地仪表：每个未明确归属的仪表先创建独立本地车辆。
4. 用户后续通过“移动模块/合并车辆”明确归属。
5. 只有已经存在可靠服务器关联 ID 时才自动合并。

这会暂时多出车辆，但不会把 A 车控制命令误发给 B 车。

### 阶段 3：车库切换到车辆 Repository

- `GarageScreen` 只接收 `VehicleSummary`。
- TBOX-only、BLE-only、仪表-only 都能成为车辆。
- 车控入口条件改为车辆存在可控能力，不再检查 `hasSavedBikeLock`。
- 点击车辆只设置 `selectedVehicleId`，不在 UI 中猜测全局活动设备。

### 阶段 4：添加设备支持目标车辆

新增两种上下文：

```text
CreateVehicle
AttachToVehicle(vehicleId)
```

- 从车库“添加新车”进入：首个设备成功后创建车辆并挂载。
- 从 A01 车控页进入：设备成功后直接挂载到 A01。
- 已绑定到其他车辆的模块必须阻止重复绑定，并明确提示所属车辆。
- 每次操作只能提交一个模块，数据库事务成功后页面才显示完成。

### 阶段 5：通信协调器去持久化、去全局目标

蓝牙：

- 保留扫描、Bond、GATT、认证、回执和重连。
- `connectSavedLock(device)` 改为 `connect(module)`。
- 返回模块 ID 对应的 `BikeLockRuntimeState`。
- 不再直接写 `BikeLockStore`。

TBOX：

- API 的 list/bind/unbind 仍保留。
- `send()` 和 `refreshLocation()` 必须显式接收 TBOX server ID。
- 删除“列表第一台即活动设备”的隐式规则。
- 运行状态按模块 ID 保存，不再只有一个全局状态。

仪表：

- 配网完成由 Repository 将仪表挂入目标车辆。
- 自动恢复明确使用选中车辆的仪表模块。
- 不再直接写 `PairingDeviceStore`。

### 阶段 6：统一控制路由

UI 只发送：

```kotlin
VehicleControlRouter.execute(vehicleId, VehicleAction.Unlock)
```

路由器先从 Repository 取同一 `vehicleId` 的模块，再按动作能力选择通道：

1. 同车蓝牙 Ready：立即发送并等待最多 2 秒明确回执。
2. 蓝牙成功：结束，不发 TBOX。
3. 蓝牙失败/超时：仅当同车 TBOX 可用且支持动作时，发 TBOX。
4. 没有同车可用通道：返回明确失败。

任何路由分支都不得使用“账号下任意 TBOX”或全局活动设备。

### 阶段 7：状态聚合和页面能力

- 模块状态分别保存来源、时间和可信度。
- 车辆状态按字段聚合，不再用 `tbox ?: bluetooth`。
- 车型页面来自车辆 Profile；蓝牙确认 `DW01` 后 Profile 为 `DW01A`。
- TBOX-only 使用通用页面，绑定并识别蓝牙后可实时切换厂商页面。
- 设置页按模块能力显示通用、蓝牙独有、TBOX 独有和仪表独有项目。

### 阶段 8：云端切换与清理

- APP 改用车辆聚合 API。
- 完成双读比对和迁移遥测。
- 停止写旧 SharedPreferences。
- 至少经过一个稳定版本后再删除三个旧 Store 和 UI 旧拼装逻辑。

## 6. 云端施工摘要

云端需要新增车辆实体和模块挂载关系，而不是继续只返回账号下平铺设备：

- 账号内生成 A01/A02 的事务和唯一约束。
- 车辆 CRUD。
- TBOX、蓝牙、仪表挂载/移除接口。
- 同一资产不得同时挂到两辆车。
- TBOX 命令必须通过 `vehicleId` 校验模块归属。
- 设备列表接口升级为车辆聚合接口。
- 登录返回稳定 `userId`，APP 本地缓存按账号隔离。
- 解绑、移动模块和删除车辆必须写审计记录。

完整目标接口见 `2026-08-28_vehicle_target_architecture.md`。

## 7. 风险控制

- 使用数据库事务保证“创建车辆 + 挂载首个模块”原子完成。
- 所有唯一约束同时在本地和云端执行，云端为最终裁决者。
- 迁移不自动猜测跨设备归属。
- 使用 feature flag 分别切换新车库、新绑定、新路由，便于回退。
- 旧 Store 在验证期只读，不与新库双向写，避免冲突源增加。
- 删除旧代码前保留数据库迁移统计和失败恢复入口。

## 8. 验收标准

- TBOX-only 绑定后立即生成 A01 并能进入车控。
- BLE-only 绑定后立即生成 A01 并能进入对应厂商车控。
- A01 内绑定 TBOX 后不会创建 A02。
- A01 的蓝牙超时只允许回退到 A01 的 TBOX。
- A02 的状态不会出现在 A01 页面。
- 仪表可明确挂到 A01，并在 A01 内管理。
- 退出或切换账号不会展示上一账号的 TBOX/车辆缓存。
- APP 重启仍能恢复最后使用车辆和其模块。
- 删除模块不会自动删除仍含其他模块的车辆。
- 本地车辆绑定数据只存在 Room 单库，旧三个 Store 停止写入。

