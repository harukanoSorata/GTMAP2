# TBOX 服务端车辆容器改造说明

日期：2026-08-29  
定位：配合 APP 第三阶段的后端说明。本文件只提出兼容和后续改造要求，不直接修改 `D:\GT_EGTBOX` 服务端或 ThingsBoard。

## 1. 当前服务端事实

`D:\GT_EGTBOX` 同时包含 EG800K 设备端、ThingsBoard 适配资料和 GT 用户平台文档。设备端已经拆分出 MQTT、GNSS、串口协议、命令执行和身份服务；服务端文档已经定义普通 APP 用户、设备资产、绑定、共享、命令和审计概念。

当前主要问题是接口和数据模型尚未完全统一：

| 现状 | 风险 | APP 阶段三处理 |
| --- | --- | --- |
| 文档使用 `/api/gt/app/devices`，现有 APP TBOX 绑定使用 `/api/gt/app/tbox/bind` | 路径漂移导致绑定流程不稳定 | APP 保留兼容解析；后端增加兼容别名 |
| 文档返回 `code/message/data`，APP 部分逻辑读取 `ok/error` | 成功和错误判断不一致 | 服务端统一返回，过渡期 APP 同时兼容两种格式 |
| TBOX 列表和命令以全局活动设备为中心 | 多车辆时可能串车 | APP 先用车辆模块 ID 解析目标；后端后续增加车辆归属校验 |
| 在线状态来自 ThingsBoard/MQTT 与前端推断混用 | 离线状态不可信 | 服务端以 MQTT 会话为权威，APP 只展示服务端状态 |
| 设备资产、用户绑定和车辆容器尚未统一 | TBOX、蓝牙、仪表无法安全挂载到同一车辆 | 后续增加车辆与模块关系表 |

## 2. 第三阶段必须支持的最小兼容能力

### 账号

- 登录和注册响应返回稳定 `userId`，字段同时兼容 `data.userId` 和 `data.user.id`。
- `GET /api/gt/app/me` 返回当前用户 ID、用户名和手机号。
- 普通 APP token 与 ThingsBoard 管理员 token 严格隔离。

### TBOX 设备列表

继续支持：

```text
GET /api/gt/app/devices
```

每个设备至少返回：

```json
{
  "id": "server-device-id",
  "moduleSn": "MPN...",
  "displayName": "车辆名称",
  "online": true,
  "latitude": 23.3,
  "longitude": 113.3,
  "lastMessageAt": "2026-08-29T10:00:00Z"
}
```

`online` 必须由服务端根据 MQTT 会话确定，不能由 APP 根据最后位置或最后命令自行猜测。

### TBOX 绑定

短期同时保留两个入口并指向同一业务实现：

```text
POST /api/gt/app/tbox/bind
POST /api/gt/app/devices/bind
```

请求至少接受：

```json
{
  "moduleSn": "MPN25LJ0P0643170P",
  "bindCode": "可选二维码绑定码"
}
```

绑定成功必须返回服务器设备 ID、SN、型号和当前绑定状态。重复绑定需要返回明确业务错误，不返回模糊的 ThingsBoard 原始错误。

### TBOX 命令

保留：

```text
POST /api/gt/app/devices/{deviceId}/commands
GET  /api/gt/app/commands/{commandId}
```

命令响应必须包含：

- `commandId`
- `submitted` 或最终状态
- 人类可读 `message`
- 设备回执时间（如已有）

服务端应支持 `clientRequestId` 幂等键，避免 APP 重试造成重复命令。当前车控动作至少覆盖位置查询、锁车、解锁、上电、下电和尾门控制所需的既有映射。

## 3. 后续正式车辆容器模型

服务端最终需要在 ThingsBoard 之外增加 GT 业务表，不能继续把设备平铺列表当成车辆：

| 表 | 作用 |
| --- | --- |
| `gt_vehicles` | 用户名下的 A01/A02 车辆容器 |
| `gt_vehicle_modules` | 车辆与 TBOX、蓝牙、仪表的挂载关系 |
| `gt_device_assets` | SN、IMEI、型号、固件和 ThingsBoard 设备映射 |
| `gt_device_bindings` | 用户与设备资产的所有权/共享权限 |
| `gt_vehicle_binding_audit` | 创建、挂载、移动、解绑和删除审计 |
| `gt_command_records` | 带 vehicleId/moduleId 的命令幂等与结果 |

必须具备以下唯一约束：

- 一个活跃硬件只能挂到一辆车。
- 一辆车同一模块类型最多一个。
- 一个用户对同一设备不能有重复活跃绑定。
- A01/A02 编号在服务端事务内生成，不能由客户端列表长度计算。

## 4. ThingsBoard 兼容边界

ThingsBoard 继续负责设备接入、MQTT、遥测和基础设备运维；GT 后端负责用户、车辆、模块归属、权限、命令审计和 APP API。APP 不应获得 ThingsBoard 管理员凭据，也不应直接读取 ThingsBoard 内部表。

在线状态规则：

1. MQTT 建连、断连和会话超时是在线状态权威来源。
2. 普通遥测只能更新最后消息时间，不能单独宣布在线。
3. 位置查询没有新有效定位时返回失败，不得用旧坐标冒充成功。
4. 命令超时和设备离线要转换为稳定的 GT 错误码。

## 5. 后端改造顺序

1. 先统一 APP 认证返回中的 `userId` 和错误格式。
2. 增加 TBOX 绑定路径兼容别名，统一设备列表字段。
3. 增加命令幂等键和稳定状态查询。
4. 在 ThingsBoard 适配层外新增 GT 车辆/模块关系表。
5. 将设备命令增加 `vehicleId/moduleId` 权限校验。
6. APP 完成车辆容器切换后，再关闭旧的平铺设备接口写入路径。

## 6. 明确不做的事

- 本阶段不重写 ThingsBoard。
- 不修改 EG800K 串口帧和 MQTT 设备协议。
- 不让 APP 直接操作 ThingsBoard。
- 不在后端根据蓝牙 MAC、TBOX SN 或仪表名称猜测车辆归属。
- 不因为增加车辆表而删除现有设备资产和历史遥测。

