# GTMAP 车辆容器目标形态、逻辑与云端契约

日期：2026-08-28

## 1. 用户最终看到什么

车库展示账号名下的车辆容器：

```text
A01  DW01A  蓝牙已连接 / TBOX 在线
A02  通用    仅 TBOX 在线
A03  通用    仅投屏仪表已添加
[添加新车]
```

硬件名称不再直接充当车辆 ID。A01 是稳定车辆编号，DEV 名称、SN、IMEI、MAC 都是 A01 内部的模块信息。

### 1.1 TBOX-only 车辆

页面包含：

- 定位卡片。
- TBOX 支持的车控卡片。
- 通用设置和 TBOX 独有设置。
- “为 A01 绑定蓝牙车锁”提示卡片。
- “为 A01 绑定投屏仪表”入口。

没有蓝牙也能进入车控。

### 1.2 蓝牙-only 车辆

页面包含：

- 车型专属车控卡片，例如 DW01A。
- 通用设置和蓝牙独有设置。
- “为 A01 绑定 TBOX”提示卡片。
- “为 A01 绑定投屏仪表”入口。

没有 TBOX 时不显示定位卡片。

### 1.3 蓝牙 + TBOX + 仪表

页面展示三套模块能力的并集，但每一项仍知道自己的提供者：

- 定位来自 A01 的 TBOX。
- DW01A 控制模板来自 A01 的蓝牙车型身份。
- 控制动作由同车路由器选择蓝牙或 TBOX。
- 投屏和仪表设置只操作 A01 的仪表。
- 模块诊断页面分别展示三套连接状态。

## 2. 领域对象

```text
Vehicle
  id
  accountId
  code = A01
  name
  profile
  modules[]

VehicleModule
  id
  vehicleId
  type
  hardwareKey
  capabilities
  persistedMetadata
  runtimeState
```

模块类型：

```text
BIKE_LOCK
TBOX
INSTRUMENT
```

车辆 Profile 规则：

1. 已确认蓝牙车型时，以明确车型页面为主，例如 `DW01 -> DW01A`。
2. 没有蓝牙车型时，使用通用车辆页面。
3. Profile 改变只切换 UI 模板，不改变车辆 ID 和设备归属。
4. 未知车型不发送猜测命令，只显示已确认的通用/TBOX 能力。

## 3. 绑定逻辑

### 3.1 从车库添加新车

```text
点击“添加新车”
  -> 选择扫码或蓝牙搜索
  -> 成功验证一个模块
  -> 云端/本地事务创建下一车辆编号
  -> 挂载该模块
  -> 返回新车辆页面
```

首次 TBOX 绑定创建 A01；首次蓝牙绑定也创建 A01；首次仪表绑定同样可以创建 A01。

### 3.2 从 A01 内添加模块

```text
进入 A01
  -> 点击“绑定 TBOX/蓝牙/仪表”
  -> 添加页面携带 targetVehicleId=A01.id
  -> 验证模块
  -> 挂载到 A01
  -> 不创建新车辆
```

### 3.3 重复与冲突

- 模块已在 A01：提示已绑定，不重复写入。
- 模块已在 A02：阻止静默移动，要求用户确认“移动到 A01”。
- 一个车辆已有同类型模块：进入“替换模块”流程，不直接覆盖。
- TBOX 云端绑定失败：车辆和模块关系不落为成功。
- 本地 BLE 验证成功但云同步失败：记录 `PENDING`，可本地使用并持续重试；界面明确同步状态。

## 4. 启动和选择逻辑

```text
APP 启动
  -> 恢复账号会话
  -> 打开单一车辆数据库
  -> 立即显示本地车辆缓存
  -> 与云端同步车辆及模块关系
  -> 恢复 lastUsedVehicleId
  -> 只恢复该车辆必要的模块会话
       -> 蓝牙积极连接该车车锁
       -> TBOX 查询该车设备状态和位置
       -> 仪表按既有策略恢复
```

切换 A01 到 A02 时：

- 选中车辆 ID 先改变。
- 页面只订阅 A02 的聚合状态。
- 蓝牙按资源策略切换到 A02 的车锁。
- TBOX 命令目标直接使用 A02 的 TBOX ID，不依赖全局第一项。
- A01 的后台结果即使晚到，也只能更新 A01，不能更新当前 A02 页面。

## 5. 控制逻辑

UI 使用领域动作，不使用 BLE command byte：

```text
Lock
Unlock
PowerOn
PowerOff
OpenTailgate
QueryState
```

### 5.1 路由算法

```text
execute(vehicleId, action)
  -> 查询 vehicleId 的模块集合
  -> 校验动作能力
  -> 同车蓝牙 Ready？
       是：发送，等待最多 2 秒明确回执
           成功 -> 完成
           失败/超时 -> 检查同车 TBOX
       否：检查同车 TBOX
  -> 同车 TBOX 可用？
       是：发送并等待最终回执
       否：返回 NoAvailableTransport
```

蓝牙和 TBOX 可以先后收到重复动作，但只能是同一辆车的两个模块。禁止使用账号级任意 TBOX 兜底。

### 5.2 设置路由

设置不是统一回退命令：

- 蓝牙灵敏度只发给蓝牙。
- TBOX 网络/定位设置只发给 TBOX。
- 仪表主题/投屏只发给仪表。
- 通用设置必须定义明确的模块实现，不支持时隐藏。

## 6. 状态逻辑

每个状态值带来源和时间：

```kotlin
data class SourcedValue<T>(
    val value: T,
    val source: ModuleType,
    val receivedAt: Long,
    val confirmed: Boolean
)
```

聚合规则：

1. 只聚合同一 `vehicleId` 的模块状态。
2. 明确回执高于命令提交结果。
3. 新状态高于旧状态。
4. 蓝牙 Ready 且有新鲜回执时优先展示蓝牙实车状态。
5. 蓝牙无新鲜状态时可展示 TBOX 状态，但保留来源。
6. 不以“命令已发送”直接当成车辆已完成动作。
7. 模块断开只改变该模块状态，不把整辆车判定为不存在。

车辆整体连接摘要可以是：

```text
蓝牙已连接 · TBOX 在线
蓝牙未连接 · TBOX 在线
蓝牙已连接 · 未绑定 TBOX
当前无可用控制通道
```

## 7. 能力和页面逻辑

`VehicleCapabilities` 由模块能力并集生成：

```text
Location       <- TBOX
RemoteControl  <- TBOX
NearControl    <- BIKE_LOCK
ScreenCast     <- INSTRUMENT
VehicleProfile <- confirmed BIKE_LOCK identity
```

页面卡片按能力显示，而不是按某个 Store 是否非空显示。

DW01 的真实识别值以已保存的 `vehicleModelCode=DW01` 为准，页面标记为 DW01A。原始 `version/hostsUpVersion` 仅作为协议信息保存，不能再次代替完整型号判断。

## 8. 云端数据模型

后端建议新增以下表。命名可适配现有数据库规范。

### 8.1 `gt_vehicles`

```text
id UUID PK
owner_user_id FK
display_code VARCHAR       -- A01
display_name VARCHAR NULL
profile_key VARCHAR NULL
ordinal INT                -- 1 -> A01
version BIGINT             -- 乐观锁
created_at
updated_at
deleted_at NULL
```

约束：

- `UNIQUE(owner_user_id, ordinal)`。
- `UNIQUE(owner_user_id, display_code)`。
- A01 编号必须在事务内生成，不能由客户端用列表长度计算。

### 8.2 `gt_vehicle_modules`

```text
id UUID PK
vehicle_id FK
module_type ENUM
asset_id FK NULL
hardware_key VARCHAR
display_name VARCHAR NULL
binding_role ENUM
verified_at NULL
created_at
detached_at NULL
```

约束：

- 活跃记录 `UNIQUE(module_type, hardware_key)`，防止一件硬件挂两辆车。
- 首期活跃记录 `UNIQUE(vehicle_id, module_type)`，一车同类型一个模块。
- 所有挂载、移动、解绑必须事务化并写审计日志。

### 8.3 模块元数据

TBOX 继续关联现有 `gt_device_assets`。蓝牙和仪表如果目前没有云端资产，可新增轻量模块登记表，或在 `gt_vehicle_modules` 保存经过规范化的公开元数据。不得保存车锁动态口令、HMAC 密钥、MQTT 密码。

### 8.4 审计和命令

- `gt_vehicle_binding_audit`：创建车辆、挂载、移动、替换、解绑、删除。
- 命令表增加 `vehicle_id` 和 `module_id`。
- 后端提交 TBOX 命令前必须校验：用户有车辆权限、TBOX 当前挂在该车辆、动作被允许。

## 9. 云端 API

### 9.1 账号

登录/注册响应补充稳定用户 ID：

```json
{
  "ok": true,
  "token": "...",
  "user": {
    "id": "user-uuid",
    "username": "kayJoe",
    "phone": "166..."
  }
}
```

增加：

```text
GET /api/gt/app/me
```

用于验证 token 和恢复账号 scope。

### 9.2 车辆

```text
GET    /api/gt/app/vehicles
POST   /api/gt/app/vehicles
GET    /api/gt/app/vehicles/{vehicleId}
PATCH  /api/gt/app/vehicles/{vehicleId}
DELETE /api/gt/app/vehicles/{vehicleId}
```

车辆列表直接返回模块摘要和能力，避免 APP 再将三份列表猜成车辆。

### 9.3 挂载模块

```text
POST   /api/gt/app/vehicles/{vehicleId}/modules/tbox
POST   /api/gt/app/vehicles/{vehicleId}/modules/bike-lock
POST   /api/gt/app/vehicles/{vehicleId}/modules/instrument
DELETE /api/gt/app/vehicles/{vehicleId}/modules/{moduleId}
POST   /api/gt/app/vehicles/{vehicleId}/modules/{moduleId}/move
```

TBOX 请求可接受 SN 或未来 IMEI：

```json
{
  "identifierType": "SN",
  "identifier": "MPN25LJ0P0643170P"
}
```

蓝牙/仪表挂载应在本地协议验证成功后提交。首期服务器可记录 APP 验证信息；后续如需强安全归属，应由固件挑战响应提供可验证证明，不能只相信客户端传 MAC。

### 9.4 车辆命令

推荐接口：

```text
POST /api/gt/app/vehicles/{vehicleId}/commands
GET  /api/gt/app/commands/{commandId}
```

请求：

```json
{
  "action": "unlock",
  "preferredModuleId": "tbox-module-id",
  "clientRequestId": "uuid"
}
```

云端只负责可经云端到达的模块，当前主要是 TBOX。本地 BLE 回执仍由 APP 处理。

## 10. 云端返回示例

```json
{
  "ok": true,
  "data": [
    {
      "id": "vehicle-uuid",
      "code": "A01",
      "name": "",
      "profile": "DW01A",
      "version": 7,
      "modules": [
        {
          "id": "module-ble",
          "type": "BIKE_LOCK",
          "hardwareKey": "08:59:01:0A:31:39",
          "modelCode": "DW01"
        },
        {
          "id": "module-tbox",
          "type": "TBOX",
          "assetId": "asset-uuid",
          "moduleSn": "MPN25LJ0P0643170P",
          "online": true
        }
      ]
    }
  ]
}
```

## 11. 本地与云端真相边界

| 数据 | 权威来源 |
| --- | --- |
| 账号车辆列表、A01 编号 | 云端；本地缓存 |
| TBOX 所有权和车辆归属 | 云端 |
| 蓝牙当前连接/回执 | 本机 BLE |
| 仪表当前连接/地址 | 本机局域网/仪表协议 |
| 本机模块到车辆的离线缓存 | Room |
| 当前选中车辆 | Room 本地状态 |
| 车辆实时聚合状态 | APP 运行时，不作为永久真相 |
| 主题和普通应用设置 | SettingsStore |
| 登录 token | 安全会话存储 |

## 12. 解绑、删除和退出账号

- 移除蓝牙：解除 A01 与蓝牙模块的关联；是否取消系统 Bond 由用户单独确认。
- 移除 TBOX：云端解除车辆模块关联和账号权限，不删除资产。
- 移除仪表：解除车辆关联并停止该仪表会话。
- 车辆仍有其他模块时，不因移除一个模块而删除车辆。
- 删除空车辆需要单独确认。
- 退出账号后清除内存中的车辆会话、TBOX 缓存视图和选中车辆；不得显示上一个账号数据。
- 本地游客车辆必须有明确 scope，不能自动混进另一个登录账号。

## 13. 目标架构的关键保证

重构完成后，任何控制调用都必须能够回答三个问题：

1. 用户正在控制哪一个 `vehicleId`？
2. 命令具体发给该车辆的哪一个 `moduleId`？
3. 状态回执属于哪一个 `vehicleId/moduleId`？

如果代码无法明确回答其中任何一个问题，就不得发送控制命令。

