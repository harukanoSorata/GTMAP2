# GTMAP 账户接入说明

## 当前行为

APP 的“注册/登录”现在调用 GT 后端，而不是只写本机设置：

- 注册：`POST /api/gt/app/auth/register`
- 登录：`POST /api/gt/app/auth/login`
- 地址由 Gradle 属性 `GT_API_BASE_URL` 或 `local.properties` 的 `gt.api.base.url` 配置，默认测试地址为 `http://124.222.196.154:8080`。
- 当前不发送短信验证码。用户名只能是 3-64 位 ASCII 字母、数字或下划线；手机号按中国大陆 11 位手机号校验；密码至少 8 位。
- 返回 token 保存在 Android 私有 SharedPreferences，后续 APP 接口应使用 `Authorization: Bearer <token>` 或 `X-GT-Token`。

## 后台删除账户

管理后台“普通用户”列表的操作是“永久删除”，对应：

`DELETE /api/gt/admin/users/{userId}`

删除在一个数据库事务中释放该用户的 Owner 绑定和共享关系，然后删除用户记录。设备资产不会删除，会回到等待重新绑定状态。操作会写入管理员审计日志。该操作不可恢复，后台必须二次确认。

## 后续

短信验证码、找回密码、刷新 token 和 APP 端设备列表接入应在此 API 层继续扩展，不应重新在 Android 本地保存账户密码。
