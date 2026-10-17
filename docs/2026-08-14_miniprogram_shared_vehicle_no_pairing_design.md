# 小程序“分享车辆无需系统配对即可控制”代码级原理说明

> 文档日期：2026-08-14  
> 分析对象：`C:\Users\Zhun\Desktop\GT_Project\小程序\wensheng\GT_v2.0.1`  
> 当前云环境：`cloud1-d1g9q6vky73f23a20`  
> 文档性质：基于当前源码的静态代码审计。本文描述“代码现在实际如何工作”，并将设计意图与当前实现偏差分开说明。

## 1. 结论先行

这个小程序对车辆存在两类蓝牙使用方式。

### 1.1 系统层配对方式

自有车辆通常先在手机系统蓝牙中完成配对。系统保存配对关系，并把设备放入已连接设备或历史设备列表。小程序随后通过微信 BLE API 找到这个系统已经认可的设备，打开 GATT 服务、写特征和通知特征，最后进行车辆控制。

这条路径的核心特点是：

- 身份和配对关系首先由手机操作系统与车辆建立。
- 小程序主要消费系统已经建立或记住的蓝牙关系。
- 小程序普通车辆详情页不会在每次连接时主动发送分享用的动态认证 key。
- 车辆是否可用主要由系统配对状态、系统连接列表、车辆数据库记录和 `canUse/connection` 状态共同决定。

### 1.2 应用层免系统配对方式

被分享车辆不要求接收分享的人先进入手机系统蓝牙设置完成配对。分享页会：

1. 从云数据库读取有效的 `shareCar` 分享记录。
2. 判断当前微信用户是否是允许使用该分享的人。
3. 根据分享记录中的 `bleName` 在附近扫描目标车辆。
4. 直接调用 `wx.createBLEConnection()` 建立应用层 BLE/GATT 连接。
5. 获取服务和特征，并打开 notify。
6. 根据当前时间和小程序内置密钥生成动态认证帧。
7. 将动态认证帧写入车辆。
8. 写入成功后把页面状态 `bleCanUse` 设置为 `true`。
9. 用户点击控制按钮时，直接向车辆写入开锁、关锁、上电、下电等控制帧。

因此，“无需配对”的准确含义不是“不需要建立任何蓝牙连接”，而是：

- 不建立或不依赖系统蓝牙配对关系；
- 仍然要在小程序进程中完成 BLE 扫描、GATT 连接、服务发现、特征发现、notify 订阅和应用层认证；
- 页面退出后会关闭该 BLE 连接；
- 下一次使用需要重新扫描、连接和认证。

## 2. 相关源码总览

| 模块 | 源文件 | 主要职责 |
| --- | --- | --- |
| 应用全局配置 | `miniprogram/app.js` | 定义 BLE 服务 UUID、普通固定握手帧、控制帧模板以及全局数据 |
| 车主创建分享 | `miniprogram/pages/myCar/carInfo/share/index.js` | 选择分享期限、生成分享记录、生成分享页面路径 |
| 旧版详情页直接分享 | `miniprogram/pages/myCar/carInfo/index.js` | 也能创建 `shareCar` 记录并返回分享卡片 |
| 被分享人使用页面 | `miniprogram/pages/share/index.js` | 校验分享、扫描车辆、免系统配对连接、动态认证和控制 |
| BLE 通用封装 | `miniprogram/api/ble.js` | 连接、发现服务、发现特征、开启 notify、写入数据 |
| 动态认证 key | `miniprogram/api/hmac_sha1/getKey.js` | 用时间戳、HMAC-SHA1 和固定密钥生成认证帧 |
| 云数据库封装 | `miniprogram/api/db.js` | 车辆和分享记录的数据库访问封装 |
| 分享管理 | `miniprogram/pages/myCar/carInfo/manageShare/index.js` | 车主查看和删除已创建的分享 |
| 分享管理卡片 | `miniprogram/pages/myCar/components/msCarCard/index.js` | 显示分享状态、操作日志、删除或编辑分享 |
| 自有车辆发现 | `miniprogram/pages/myCar/index.js` | 读取系统已连接/历史设备，识别并添加自有车辆 |
| 自有车辆详情 | `miniprogram/pages/myCar/carInfo/index.js` | 使用系统可见设备进行普通车辆控制 |

## 3. 三层授权模型

当前实现实际上有三层不同性质的“允许”。必须把它们区分开，否则很容易误以为数据库授权等于车辆授权。

### 3.1 云端分享授权

`shareCar` 文档表示车主是否创建了分享、分享给谁、分享何时到期。它属于业务层授权。

### 3.2 小程序页面授权

`pages/share/index.js` 根据当前 `openid`、分享打开场景 `scene`、接收人列表 `who` 和有效期决定页面是否显示，以及是否把 `bleCanUse` 标记为可用。

### 3.3 车辆端应用层认证

小程序和车辆建立 GATT 连接后，还会发送 `getKeyArray()` 生成的动态认证帧。车辆固件只有接受这条认证帧，后续控制命令才应被执行。

这三层中，真正阻止陌生手机控制车辆的最后一道边界应该是车辆固件的认证校验。仅靠分享页 UI 或云数据库记录并不足以防止重放、篡改或自行编写 BLE 客户端。

## 4. 分享记录是如何生成的

主要入口位于：

`miniprogram/pages/myCar/carInfo/share/index.js`

### 4.1 车主进入分享页面

车辆详情页通过 `eventChannel` 将当前车辆对象传入分享页面。分享页面在 `onLoad()` 中接收 `data.message` 并保存到页面的 `message`。

这个车辆对象至少提供：

- `brands`：车型、版本和固件版本信息；
- `bleName`：广播名称，用来让接收方扫描并锁定目标设备；
- `deviceId`：车主手机环境下记录的 BLE 设备标识；
- `carSetMessage`：车辆可用的控制或配置列表；
- `local_image`：车辆图片的本地文件名。

### 4.2 分享期限计算

`updateShareDays()` 使用：

```js
const days = idx[0] * 360 + idx[1] * 30 + idx[2]
const safeDays = Math.min(Math.max(days, 1), 365)
```

也就是说：

- 一年按 360 天换算；
- 一个月按 30 天换算；
- 最短 1 天；
- 最长 365 天。

生成分享时：

```js
const nowDate = Date.now()
const endDate = nowDate + days * 24 * 60 * 60 * 1000
```

`shareDate` 既是创建时间，也被当成分享记录的查询标识。

### 4.3 分享链接结构

分享路径为：

```text
/pages/share/index?deviceId=<车辆设备ID>&shareDate=<创建时间戳>
```

代码：

```js
const url = `/pages/share/index?deviceId=${message.deviceId}&shareDate=${nowDate}`
```

注意：链接没有独立的随机分享 token。实际查询主要依赖毫秒时间戳 `shareDate`。

### 4.4 `shareCar` 文档结构

车主点击分享按钮时，客户端直接向云数据库 `shareCar` 集合新增记录：

```js
{
  brand: message.brands,
  bleName: message.bleName,
  deviceId: message.deviceId,
  scene: 0,
  who: [],
  shareDate: nowDate,
  message: note,
  endDate: endDate,
  endDateStr: "",
  log: [],
  carCtrMessage: message.carSetMessage,
  local_image: message.local_image
}
```

云数据库会自动附带创建者的 `_openid`。这个 `_openid` 即车主身份。

各字段的含义如下：

| 字段 | 含义 | 后续使用位置 |
| --- | --- | --- |
| `_id` | 云数据库记录 ID | 控制结果写日志时用于更新记录 |
| `_openid` | 创建分享的车主 | 判断打开者是否为车主、分享管理查询 |
| `brand` | 车辆品牌与版本 | 选择车辆模板和控制能力 |
| `bleName` | 目标车辆 BLE 广播名 | 被分享页精确匹配扫描结果 |
| `deviceId` | 分享创建端保存的设备 ID | 写入链接和记录，但接收端会用自己扫描到的 ID覆盖页面字段 |
| `scene` | 首次使用场景状态 | `0` 未领取，`1007` 个人聊天，`1044` 群聊 |
| `who` | 使用者列表 | 记录 `_openid` 和首次打开时间 |
| `shareDate` | 创建毫秒时间戳 | 分享链接参数和数据库查询条件 |
| `endDate` | 失效毫秒时间戳 | 分享页倒计时和超时状态 |
| `message` | 车主备注 | 分享管理和接收页面信息 |
| `log` | 使用日志 | 每次控制结果插入数组头部 |
| `carCtrMessage` | 分享时的车辆控制配置 | 描述允许显示的控制项 |
| `local_image` | 车辆图片名 | 车辆图片展示 |

## 5. 被分享人打开链接后的业务授权流程

入口位于：

`miniprogram/pages/share/index.js` 的 `onLoad(options)`。

### 5.1 解析链接参数

```js
const deviceIdRaw = options.deviceId
  ? decodeURIComponent(options.deviceId)
  : options.deviceId
const shareDateRaw = options.shareDate
  ? decodeURIComponent(options.shareDate)
  : options.shareDate

that.deviceId = deviceIdRaw
that.shareDate = parseInt(shareDateRaw)
```

随后调用 `api.getOpenid()` 取得当前微信用户的 `openid`。

### 5.2 查询分享记录

当前查询条件只有：

```js
dbShareCar.where({
  shareDate: that.shareDate
}).get()
```

链接中的 `deviceId` 没有参与数据库过滤。代码默认 `shareDate` 唯一，并直接取 `res.data[0]`。

### 5.3 第一次打开

新分享初始状态是：

```js
scene: 0,
who: []
```

第一个非车主打开后，代码构造：

```js
const who = {
  _openid: currentOpenid,
  openDate: Date.now()
}
```

然后将分享记录更新为：

```js
{
  scene: app.globalData.scene,
  who: [who]
}
```

`app.globalData.scene` 来源于小程序启动参数 `e.scene`。当前代码明确处理：

- `1007`：个人会话分享卡片；
- `1044`：群聊分享卡片。

### 5.4 个人聊天分享

当 `scene == 1007` 时，代码只允许 `who[0]._openid` 对应的第一个领取人继续使用：

```js
if (carMessage.who[0]._openid != currentOpenid) {
  // 没有权限
} else {
  canIUse = true
}
```

设计效果是：个人分享链接第一次被某个微信用户领取后，其他用户即使拿到同一个链接也不应继续使用。

### 5.5 群聊分享

当 `scene == 1044` 时，代码在 `who` 中查找当前用户。理论设计应当是：

- 已在 `who` 中：直接允许；
- 不在 `who` 中：追加当前用户后允许；
- 群成员可以分别拥有使用记录；
- 群外转发不应自然继承授权。

但当前实现的条件和注释相反：

```js
const index = who.findIndex(x => x._openid == currentOpenid)
if (index != -1) { // 注释却写“没有打开过”
  // 覆盖更新 who: [currentUser]
} else {
  canIUse = true
}
```

这意味着当前代码没有可靠地实现“群成员名单追加”。它还会用 `who: [who]` 覆盖数组，而不是追加数组。

### 5.6 页面显示开关

WXML 使用：

```xml
<view wx:if="{{canIUse == true}}">
  <!-- 分享车辆控制页面 -->
</view>
```

但是 `data.canIUse` 的初始值就是 `true`。因此它目前并不是一个严格的默认拒绝门禁。正确的权限门禁应当默认 `false`，只有完成云端授权判断后才能变为 `true`。

## 6. 为什么接收方不需要系统配对

系统配对与 BLE GATT 连接是两个不同层次。

### 6.1 系统配对路径

系统配对通常完成长期密钥交换和绑定信息保存。后续设备可能直接出现在系统已连接设备列表中。自有车辆代码大量使用：

```js
wx.getConnectedBluetoothDevices(...)
wx.getBluetoothDevices()
```

自有车辆详情页先等系统返回目标设备，再调用 `connectBleOpenNotify()`。

### 6.2 分享路径

分享页不先要求目标设备存在于系统配对列表，而是主动扫描广播：

```js
wx.startBluetoothDevicesDiscovery({
  services: ['1521'],
  allowDuplicatesKey: true
})
```

收到设备后，`foundBle()` 使用广播名定位目标：

```js
if (res.devices[0].localName == carMessage.bleName) {
  deviceId = res.devices[0].deviceId
  connection()
}
```

这里扫描得到的 `deviceId` 会覆盖分享链接带来的旧 `deviceId`。这很重要，因为：

- Android 上 `deviceId` 经常是 MAC 地址；
- iOS/微信环境可能返回平台生成的 UUID；
- 同一台物理设备在不同手机上不保证拥有相同的 `deviceId`；
- 所以跨手机分享时真正稳定的查找依据是广播名 `bleName` 和服务 UUID，而不是车主手机保存的 `deviceId`。

找到目标广播后，代码直接调用：

```js
wx.createBLEConnection({ deviceId })
```

只要车辆固件允许未绑定中心设备建立 GATT 连接，微信 BLE API 就能完成这一步。系统层没有保存永久配对关系，但当前小程序进程已经拥有一条临时 GATT 会话。

## 7. `connectBleOpenNotify()` 的完整连接过程

实现位置：`miniprogram/api/ble.js`。

### 7.1 停止扫描

连接前首先调用：

```js
await wx.stopBluetoothDevicesDiscovery()
```

原因是部分手机在扫描和连接并发时，`getBLEDeviceServices()` 容易失败。

### 7.2 建立 BLE 连接

```js
await wx.createBLEConnection({
  deviceId,
  timeout: 10000
})
```

代码最多尝试两次。失败后会先关闭旧连接、等待约 400 ms，再重新连接。

`errCode == -1` 被视为“已经连接”，因此不作为失败。

### 7.3 获取 GATT 服务

连接后调用 `getBleServices(deviceId)`。目标服务来自：

```text
6E401521-B5A3-F393-E0A9-E50E24DCCA9E
```

扫描时使用的短服务标识是 `1521`。

代码会标准化 UUID，按完整 UUID或短标识选择目标服务。

### 7.4 获取读写特征

目标特征为：

```text
写特征：6E401522-B5A3-F393-E0A9-E50E24DCCA9E
通知特征：6E401523-B5A3-F393-E0A9-E50E24DCCA9E
```

代码先从 `wx.getBLEDeviceCharacteristics()` 返回值中寻找可写和可通知特征。

如果某些手机无法正常枚举服务或特征，代码会尝试固定 UUID；再失败时会遍历所有服务，寻找同时具备 write 和 notify 能力的组合。

### 7.5 打开 notify

代码按以下顺序尝试：

1. 标准 `notifyBLECharacteristicValueChange` 调用；
2. 增加 `type: "notification"`；
3. 增加 `type: "indication"`。

成功后返回的数据结构大致为：

```js
{
  errCode: true,
  errNo: 0,
  errMsg: "",
  data: {
    deviceId,
    serviceId,
    characteristicId: {
      write,
      notify
    },
    notify: true
  }
}
```

这个对象被分享页保存为 `that.bleInfo`，后续所有认证帧和控制帧都通过它找到写特征。

## 8. 应用层动态认证帧

分享页连接成功后没有使用系统配对密钥，而是调用：

```js
const newKey = getKeyArray()
await api.sendDataToBle(newKey, bleInfo)
```

实现位置：`miniprogram/api/hmac_sha1/getKey.js`。

### 8.1 帧总体结构

最终生成的数组为：

```text
[0x05, 0x00, 0x01, <12字节认证载荷>, 0x0A]
```

总长度为 16 字节：

| 偏移 | 长度 | 内容 |
| --- | ---: | --- |
| 0 | 1 | 帧头 `0x05` |
| 1 | 1 | 协议/方向字段 `0x00` |
| 2 | 1 | 命令字 `0x01`，表示认证/连接 key |
| 3 | 8 | 当前毫秒时间戳拆分结果 |
| 11 | 4 | HMAC-SHA1 派生后的六位 HOTP 数值，按无符号 32 位写入 |
| 15 | 1 | 帧尾 `0x0A` |

### 8.2 时间戳编码

代码取得：

```js
const time = Date.parse(new Date())
```

然后将其写入 8 字节：

```js
dataView.setUint32(0, parseInt(time / 0xffffffff))
dataView.setUint32(4, parseInt(time & 0xffffffff))
```

`DataView.setUint32()` 未显式传入 `littleEndian`，所以使用大端序。

需要注意，JavaScript 的按位运算会先转成 32 位有符号整数。`time & 0xffffffff` 的行为与数学意义上的 64 位取低 32 位并不完全等价，但只要车辆固件用同一约定实现，就能一致计算。

### 8.3 HMAC-SHA1 固定密钥

小程序内置 16 字节密钥：

```text
3F 5D 3D D0 AC FA 50 CB 61 F8 EF 4A 10 91 74 FE
```

代码把时间戳字节数组拼接成字符串，再调用：

```js
CryptoJS.HmacSHA1(val.join(''), key.join(''))
```

这里不是把原始字节直接交给标准 HMAC API，而是把十进制数字拼成字符串后参与 HMAC。车辆固件必须采用完全相同的字符串化规则。

### 8.4 动态截断与六位数

HMAC-SHA1 结果是 20 字节。代码使用标准 HOTP 风格的动态截断：

```js
offset = hash[19] & 0x0f
```

从 `offset` 起取 4 字节，清除最高符号位后组成 31 位整数，再计算：

```js
otp = code % 1000000
```

最后将这个六位范围的整数写为 4 字节无符号整数。

### 8.5 车辆端为什么能验证

从协议逻辑推断，车辆固件也保存了同一份固定密钥，并拥有自己的时间基准或允许时间窗口。车辆收到认证帧后应当：

1. 验证帧头、命令字和帧尾；
2. 读取帧中的时间戳；
3. 判断时间戳是否在允许窗口内；
4. 用固定密钥和完全相同的字符串化规则计算 HMAC-SHA1；
5. 执行动态截断和模 `1000000`；
6. 对比帧中的 4 字节 OTP；
7. 成功后为当前 GATT 会话打开控制权限；
8. 失败则拒绝后续控制指令或返回失败。

车辆端固件不在本小程序源码中，因此第 3 至第 8 步属于根据客户端协议作出的必要推断。

## 9. 认证成功在当前客户端是如何判断的

当前分享页的判断并不严格。

代码执行：

```js
await api.sendDataToBle(newKey, res).then(() => {
  bleCanUse = true
})
```

而 `sendDataToBle()` 的 `true` 仅表示微信的 `writeBLECharacteristicValue` 调用成功，即数据被交给 BLE 写特征。它不表示车辆固件已经验证并接受动态 key。

分享连接阶段没有等待认证专用 notify 回包，也没有检查认证返回码。因此当前客户端的状态含义更准确地说是：

```text
bleCanUse == true
= GATT 建立成功 + notify 开启成功 + 认证帧写入 API 成功
!= 已确认车辆端认证成功
```

真正的认证失败可能要等用户发送控制命令后，通过车辆拒绝执行或控制回包体现。

## 10. 控制指令的组装与发送

分享页的控制入口是 `carCtl(e)`。

### 10.1 前置检查

目前只检查：

```js
if (bleCanUse == false) {
  // 显示“蓝牙未连接”并返回
}
```

没有在此函数中重新检查：

- 当前 `openid` 是否仍在授权名单；
- 分享记录是否已被删除；
- `endDate` 是否过期；
- 当前连接是否完成车辆端认证。

### 10.2 基础帧模板

全局控制模板在 `app.js`：

```js
ctrCarDat: [0x05, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x0a]
```

控制时复制该数组：

```js
let sendBleDat = [...app.globalData.ctrCarDat]
```

然后根据控制项写入：

```js
sendBleDat[2] = control.commVal
sendBleDat[3] = control.ctrVal
```

例如开锁、关锁、上电、下电的命令码和参数来自云数据库 `devBrandsTemp` 中的 `generalControlList`，并非全部硬编码在分享页中。

### 10.3 写入 BLE

`api.sendDataToBle()` 做三件事：

1. 按数组长度创建 `ArrayBuffer`；
2. 用 `DataView.setUint8()` 逐字节写入；
3. 调用 `wx.writeBLECharacteristicValue()` 写入 `bleInfo.data.characteristicId.write`。

写调用成功只代表传输层接收写请求，业务结果由 notify 回包判断。

## 11. 控制回包和操作日志

发送控制指令前，分享页注册 `wx.onBLECharacteristicValueChange(notifyListen)`。

### 11.1 回包基本校验

代码检查：

```js
array[0] == 0x05
array[array[2] + 3] == 0x0a
array[1] == sendBleDat[2]
```

含义是：

- 帧头正确；
- 按长度字段推算的帧尾为 `0x0A`；
- 回包命令字与刚才发送的控制命令一致。

### 11.2 成功与拒绝

代码使用：

```js
if (array[3] == 1) {
  results = "成功"
} else {
  results = "拒绝"
}
```

收到匹配回包后会注销本次监听器并取消 3 秒超时计时器。

### 11.3 超时

写入控制帧后启动 3 秒计时器。3 秒内没有匹配回包，就将结果标记为“超时”。

### 11.4 日志写入

每次操作会记录：

```js
{
  operation: "开" + 控制名称,
  results: "成功" | "拒绝" | "超时",
  time: Date.now()
}
```

随后更新对应 `shareCar` 文档：

```js
log: _.push({
  each: [operationData],
  position: 0
})
```

因此最新日志位于数组开头，车主可在分享管理页面查看使用记录。

## 12. 分享有效期的运行方式

分享页 `onShow()` 每秒执行一次：

```js
if (nowDate >= carMessage.endDate) {
  bleCanUse = false
  timeOut = true
} else {
  time = timedifference(nowDate, endDate)
}
```

页面显示“已失效”或剩余月、天、时、分、秒。

但是当前有效期限制只实现到了页面状态层：

- `connect()` 没有在开始扫描前判断 `endDate`；
- `connection()` 没有在发送动态 key 前判断 `endDate`；
- `carCtl()` 没有在每次控制前判断 `endDate`；
- 计时器把 `bleCanUse` 设为 `false`，但用户点击车辆后仍可能再次调用 `connect()`，连接成功后又设回 `true`；
- 云数据库没有在每次控制时参与授权；
- 车辆端动态 key 帧里没有携带该分享的 `endDate` 或分享 ID。

所以，按当前代码，分享期限不是车辆端强制执行的权限。它主要是小程序 UI 约束。

## 13. 页面隐藏和卸载时的清理

分享页在 `onHide()` 和 `onUnload()` 中尝试：

- 清除倒计时 `interId`；
- `wx.closeBLEConnection({ deviceId })`；
- 注销设备发现监听；
- 注销连接状态监听；
- 注销特征值监听。

设计目的很明确：分享使用是临时会话，离开页面就断开，不在系统中保存长期配对关系。

当前代码存在一个作用域问题：`notifyListen` 定义在 `carCtl()` 函数内部，但 `onHide()` 和 `onUnload()` 直接引用 `notifyListen`。该名称在生命周期函数作用域中不可见，可能抛出 `ReferenceError`，导致后续清理没有完整执行。

## 14. 与自有车辆系统配对流程的代码级比较

| 阶段 | 自有车辆 | 被分享车辆 |
| --- | --- | --- |
| 业务数据来源 | `car` 集合，按车主 `_openid` 查询 | `shareCar` 集合，按 `shareDate` 查询 |
| 设备发现 | 优先 `getConnectedBluetoothDevices()` 和历史设备列表 | 主动扫描服务 `1521` |
| 设备匹配 | `deviceId`、`bleName`、服务 UUID和名称前缀 | 主要精确匹配 `localName == bleName` |
| 系统配对要求 | 设计上要求 | 设计上不要求 |
| GATT 连接 | `connectBleOpenNotify()` | 同样使用 `connectBleOpenNotify()` |
| 应用层动态 key | 普通连接流程未主动发送 | 每次分享连接都发送 `getKeyArray()` |
| 可使用状态 | `canUse`、系统连接状态、车辆记录 | `canIUse`、`bleCanUse`、分享记录 |
| 使用期限 | 无分享期限 | `shareCar.endDate` 页面倒计时 |
| 操作日志 | 写入车辆日志集合 | 写入对应 `shareCar.log` |
| 会话结束 | 详情页可能保留系统连接关系 | 分享页退出时主动关闭临时 BLE 连接 |

两条路径共享相同的 GATT 服务和控制协议。真正不同的是“设备怎么获得控制资格”：

- 自有车辆依赖系统配对/系统连接状态；
- 分享车辆依赖临时 GATT 会话和应用层动态 key。

## 15. 当前实现与“只有分享车辆可以免配对”的偏差

这是本次审计中最重要的实现偏差。

### 15.1 添加车辆页面也能主动扫描未配对设备

`pages/myCar/addCar/index.js` 会主动执行无服务限制的附近设备扫描，再按名称前缀或服务 UUID筛选车辆：

```js
return prefixHit(name) || serviceHit(dev)
```

它没有先确认该设备来自系统配对列表。

### 15.2 `newCarCard` 也直接建立 BLE 连接

用户点击扫描结果后，`pages/myCar/components/newCarCard/index.js` 调用：

```js
const bleInfo = await api.connectBleOpenNotify(deviceId)
```

这和分享车辆使用的是同一个应用层直连函数。

### 15.3 添加车辆使用固定后门握手

该组件发送：

```js
const connKey = [...app.globalData.connKey]
await api.sendDataToBle(connKey, bleInfo)
```

全局固定帧是：

```text
05 00 01 66 75 63 6B 0A
```

中间四个字节是 ASCII 字符。发送后继续读取 `0x10` 车型信息，并调用 `api.addNewCar()` 将设备写入用户车库。

因此，当前源码不能严格保证“只有被分享车辆才能走应用层免配对”。添加车辆入口也暴露了应用层直连和固定握手能力。

### 15.4 影响

只要车辆固件接受固定握手帧，普通用户可能绕过系统配对流程，将附近车辆直接添加到自己的云端车库。能否最终控制取决于固件对后续命令的校验，但客户端层面已经没有“必须是分享身份”的约束。

## 16. 当前代码中与分享安全有关的具体问题

以下内容是代码事实，不等同于已确认可被利用的漏洞；实际影响还取决于云数据库权限和车辆固件实现。

### 16.1 动态认证密钥硬编码在客户端

HMAC 密钥位于小程序包内。任何获得小程序代码的人都可以复现 `getKeyArray()`。因此它不能被视为不可提取的设备秘密。

### 16.2 所有车辆似乎共用同一密钥

客户端没有从分享记录或车辆记录读取每车独立密钥。按当前代码推断，所有兼容车辆使用相同 HMAC 密钥和算法。一台设备的协议被分析后，可能影响整个车系。

### 16.3 认证成功没有等待车辆确认

`bleCanUse = true` 建立在 BLE 写调用成功上，不是车辆回包成功上。

### 16.4 分享链接没有高熵 token

链接使用 `shareDate` 毫秒时间戳作为主要查询标识。它可预测、信息量有限，也没有签名。

### 16.5 查询没有同时校验 `deviceId`

分享页解析了 `deviceId`，但数据库查询只使用 `shareDate`。至少应该同时匹配 `_id/token/deviceId/shareDate` 中的多个强约束字段。

### 16.6 默认权限状态不是拒绝

`canIUse` 初始为 `true`，权限检查失败前页面可能已经进入可显示状态。

### 16.7 到期限制不是强制门禁

到期后没有在 `connect()`、`connection()` 和 `carCtl()` 中同步拒绝，也没有车辆端分享到期证明。

### 16.8 分享被删除后，已打开页面不会持续复核

页面加载时查询一次 `shareCar`。连接和每次控制前没有重新确认记录仍存在。

### 16.9 群聊成员逻辑方向错误

`findIndex() != -1` 代表用户已经存在，但代码注释和更新动作按“没有打开过”处理；并且会覆盖 `who` 数组。

### 16.10 空查询结果先被解引用

代码先执行：

```js
message: res.data[0]
```

随后才判断 `res.data.length == 0`。无记录时可能先产生异常状态。

### 16.11 断开监听字段名疑似错误

分享页连接状态回调判断 `result.devicesId` 和 `that.devicesId`，微信 API 通常使用 `deviceId`。这可能导致断开状态无法被正确识别。

### 16.12 notify 清理变量超出作用域

生命周期函数引用 `carCtl()` 内部的 `notifyListen`，可能在隐藏或卸载页面时抛异常。

### 16.13 客户端可直接更新分享记录和日志

分享领取和日志写入都由客户端直接操作云数据库。最终安全性高度依赖云数据库安全规则。如果规则允许过宽，客户端可能伪造 `who`、`scene`、`endDate` 或日志。

## 17. 理想的“仅分享车辆免配对”状态机

建议把分享权限明确建模为以下状态：

```text
UNINITIALIZED
  -> LOADING_SHARE
  -> SHARE_NOT_FOUND / SHARE_REVOKED / SHARE_EXPIRED
  -> CLAIMING_SHARE
  -> AUTHORIZED
  -> SCANNING
  -> BLE_CONNECTED
  -> VEHICLE_AUTHENTICATING
  -> VEHICLE_AUTHENTICATED
  -> CONTROLLABLE
  -> DISCONNECTED / EXPIRED / REVOKED
```

只有 `CONTROLLABLE` 状态可以发送控制命令。

每一次状态变化都应具有明确条件：

- `AUTHORIZED`：服务端确认当前用户拥有当前分享；
- `BLE_CONNECTED`：GATT 连接、服务发现和 notify 成功；
- `VEHICLE_AUTHENTICATED`：收到车辆端认证成功回包；
- `CONTROLLABLE`：分享仍有效且车辆认证成功；
- 任意时刻发现到期、撤销或断连，立即离开 `CONTROLLABLE`。

## 18. 建议的安全改造方向

本文主要解释现状，以下是基于现状直接推导出的改造方向。

### 18.1 业务授权服务端化

- 分享记录应由云函数创建，而不是客户端直接写数据库。
- 分享领取应由云函数校验场景、分享状态、接收人和次数。
- 使用高熵随机 token，不使用时间戳充当分享凭证。
- 数据库安全规则禁止普通客户端任意修改 `_openid`、`who`、`scene`、`endDate`。

### 18.2 使用短期会话凭证

接收人通过云函数领取分享后，云函数签发短期、绑定以下字段的凭证：

- 分享记录 ID；
- 车辆唯一 ID；
- 接收人 openid；
- 权限集合；
- 生效和失效时间；
- 随机 nonce。

车辆认证应验证该凭证或由车主设备安全转授每车独立密钥。

### 18.3 每车独立密钥

- 不要让全部车辆共享客户端硬编码密钥；
- 使用每车独立密钥；
- 小程序包不保存可直接生成所有车辆认证码的主密钥；
- 固件验证 nonce 和单调计数，避免重放。

### 18.4 认证必须有明确回包

分享页发送认证帧后应等待专用回包：

```text
AUTH_OK / AUTH_EXPIRED / AUTH_REPLAY / AUTH_DENIED
```

只有 `AUTH_OK` 才能设置 `bleCanUse = true`。

### 18.5 每次控制前重新检查本地状态

`carCtl()` 至少检查：

```text
shareLoaded
&& authorized
&& !expired
&& !revoked
&& bleConnected
&& vehicleAuthenticated
```

### 18.6 隔离添加车辆入口

普通添加车辆流程不应发送分享/后门握手帧。应只接受系统已配对设备，或者要求车辆进入物理配对模式，并完成所有权证明。

## 19. 建议测试用例

### 19.1 正常分享

1. 车主创建 1 天分享。
2. 接收人从个人聊天首次打开。
3. 确认 `scene` 变为 `1007`，`who[0]` 是接收人。
4. 不进行系统蓝牙配对。
5. 扫描到指定 `bleName`。
6. 建立 GATT、打开 notify、发送动态认证帧。
7. 车辆返回认证成功。
8. 控制开锁并确认日志为“成功”。

### 19.2 个人链接二次转发

1. 用户 A 领取个人分享。
2. A 将链接转发给 B。
3. B 打开后必须被拒绝。
4. B 不得开始 BLE 扫描，更不得发送动态认证帧。

### 19.3 到期

1. 在连接前使 `endDate` 到期。
2. 页面不得扫描或连接。
3. 已连接状态下到期，应立即断开 BLE。
4. 再点击车辆不能重新把 `bleCanUse` 设为 `true`。

### 19.4 车主撤销

1. 接收人打开分享但暂不连接。
2. 车主删除 `shareCar`。
3. 接收人连接前必须重新校验并拒绝。
4. 已连接情况下应通过短轮询、推送或短期凭证到期终止权限。

### 19.5 认证失败

1. 手机时间偏差超出窗口。
2. 车辆应返回明确的认证失败。
3. 页面必须保持 `bleCanUse = false`。
4. 不允许发送控制帧。

### 19.6 未分享车辆

1. 附近存在目标服务和合法 `bleName` 的车辆。
2. 当前用户没有 `shareCar` 授权。
3. 普通“添加车辆”入口不能使用固定 key 绕过系统配对。

### 19.7 重放

1. 捕获一条有效动态认证帧。
2. 在允许时间窗口外重放。
3. 车辆必须拒绝。
4. 在窗口内重复 nonce 或同一时间戳也应拒绝。

## 20. 完整时序图

```mermaid
sequenceDiagram
    participant O as 车主小程序
    participant DB as 云数据库/云函数
    participant W as 微信分享系统
    participant G as 被分享人小程序
    participant BLE as 微信BLE接口
    participant C as 车辆固件

    O->>DB: 创建shareCar(车辆、期限、权限、分享标识)
    O->>W: 分享 /pages/share/index?... 
    W->>G: 被分享人打开卡片
    G->>DB: 查询并领取分享
    DB-->>G: 返回车辆bleName、权限、endDate
    G->>BLE: openBluetoothAdapter
    G->>BLE: startBluetoothDevicesDiscovery(1521)
    BLE-->>G: onBluetoothDeviceFound
    G->>G: 精确匹配bleName
    G->>BLE: createBLEConnection
    BLE->>C: 建立临时GATT连接
    G->>BLE: getBLEDeviceServices / Characteristics
    G->>BLE: notifyBLECharacteristicValueChange
    G->>G: 时间戳 + HMAC-SHA1 -> 动态认证帧
    G->>BLE: writeBLECharacteristicValue(认证帧)
    BLE->>C: 发送认证帧
    C->>C: 校验时间、HMAC和防重放
    C-->>G: 理想情况返回AUTH_OK
    G->>G: 设置vehicleAuthenticated
    G->>BLE: 写入控制帧
    BLE->>C: 开锁/关锁/上电/下电
    C-->>G: notify控制结果
    G->>DB: 写入成功/拒绝/超时日志
    G->>BLE: 页面退出时closeBLEConnection
```

## 21. 最终总结

当前“分享车辆无需配对”的技术核心不是绕过蓝牙连接，而是把授权从“系统保存的蓝牙配对关系”转移到“小程序临时 GATT 会话中的应用层动态认证”。

完整链路是：

```text
云端分享授权
-> 微信身份领取
-> 按广播名扫描车辆
-> 临时GATT连接
-> 获取固定服务/特征
-> 开启notify
-> 时间戳+HMAC动态认证
-> 控制帧写入
-> notify确认结果
-> 云端记录日志
-> 页面退出断开连接
```

该方案在产品体验上达到了“接收分享后，无需进入系统设置配对即可控制”的效果。但当前代码的授权状态、到期校验、动态认证确认、群聊领取逻辑、密钥管理和普通添加车辆隔离都还不够严密。尤其是 `newCarCard` 的固定握手直连，使“应用层免配对只允许被分享车辆使用”在当前客户端中并未真正成立。

后续如果要把这个机制作为正式安全边界，应当同时改造云端授权、客户端状态机和车辆固件认证，而不能只在分享页面增加 UI 判断。
