# 第三阶段 TBOX 后端配套修改建议

本阶段 APP 已按本地车辆容器隔离 TBOX 目标，云端暂不改造。以下改动在服务端车辆模型上线前属于兼容性准备。

## 必须保持兼容

1. 保留 `GET /api/gt/app/devices`、`POST /api/gt/app/tbox/bind` 和命令查询接口。
2. 响应统一为 `code/message/data`，过渡期继续接受 APP 现有的 `ok/error` 判断。
3. 设备列表稳定返回 `id`、`moduleSn`、`displayName`、`online`、`lastMessageAt` 和位置字段。
4. `online` 由 MQTT 会话和服务端超时决定，APP 不再根据最后位置推断在线。

## 下一步后端改造

| 改动 | 目的 |
| --- | --- |
| 登录返回稳定 `userId`，增加 `/api/gt/app/me` | 让 APP 账号 scope 不依赖手机号或用户名。 |
| 增加 `/api/gt/app/devices/bind` 别名 | 兼容统一设备绑定入口，底层复用现有绑定逻辑。 |
| 命令请求接受 `clientRequestId` | APP 重试时保持幂等，避免重复下发。 |
| 命令记录增加 `vehicleId/moduleId`（可选字段） | 为后续车辆容器权限校验预留。 |
| ThingsBoard 适配层之外增加 GT 车辆/模块关系表 | 不再用设备平铺列表表达车辆归属。 |

## 当前不做

- 不修改 EG800K 串口帧、MQTT topic 和 ThingsBoard 设备接入。
- 不让 APP 直接访问 ThingsBoard 管理接口。
- 不在服务端根据蓝牙 MAC、TBOX SN 或仪表名称自动猜测同车关系。

## 本次只读核查结果

`D:\GT_EGTBOX\platform\server\thingspanel\gt-backend\app.py` 当前已经提供 `/api/gt/app/me`、`/api/gt/app/devices`、`/api/gt/app/tbox/bind`、`/api/gt/app/devices/{id}/commands` 和 `/api/gt/app/commands/{id}`，响应仍以 `ok/data/error` 为主；因此 APP 本轮保留了这些路径，并对未来 `code/message/data` 格式做了兼容解析。服务端当前仍以设备绑定表平铺返回 TBOX，尚未提供车辆容器关系，这与本阶段只做 APP 本地容器的边界一致。
