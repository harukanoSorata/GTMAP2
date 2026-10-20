# 14 · 车锁 BLE 模组 OTA（NS-IUS DFU）移植

> 建立：2026-10-20。状态：**真机升级成功并验收**（用户 2026-10-20 18:38「可以了」；M0~M5 完成）。
> **连接定案（M3.6）**：OTA 连接**只复用 App 现成的「无配对控车」**（`BikeLockCoordinator.connectForOta`，
> 同一套 GATT + 静态/动态 HOTP），不自己连、不自己鉴权；扫描仍保留旧工具过滤（`DEV-`/RSSI≥-70/4.8s TTL）。
> 免系统配对/Bond，也不要求设备在车库。旧 `OtaStandaloneTransport` 已删除。
> 分支：`feature/ble-ota`（基线 commit `4483db9`，tag `checkpoint-ble-ota-baseline`，起点即 `refactor/baseline`）。
> 相关文档：`docs/2026-10-20_车锁BLE模组OTA_成功记录.md`（**真机成功验收**）、
> `docs/2026-10-20_车锁BLE模组OTA_旧版工具架构分析.md`、`docs/2026-10-20_车锁BLE模组OTA_原生移植计划.md`、
> `docs/2026-10-20_车锁BLE模组OTA_实施记录.md`（实现日志）、`docs/_bikelock_ota_analysis/`（原始证据笔记）。

## 0. 一句话

在 App 内实现**车锁蓝牙模组**（国民技术 N32WB03x）的固件升级，协议与旧 Uniapp 工具 `gt_tool` 逐字节兼容：
**NS-IUS** DFU（GATT 服务 `11110001`）。**不是**汇顶 Goodix；也**不是** App/仪表 HTTP OTA（根 `ota/`）或 TBOX 升级。
代码统一在 `device/bikelock/ota/` 与 `feature/bikelockota/`。

## 1. 回退方式（随时可用）

```powershell
cd C:\Users\Zhun\AndroidStudioProjects\GTMAP2
git switch feature/ble-ota          # 当前工作分支
git log --oneline -5               # 每个里程碑一个 commit
git switch refactor/baseline       # 回到移植前分支（干净）
# 或：git reset --hard checkpoint-ble-ota-baseline   # 丢弃 OTA 分支全部改动
```
约定：每完成一个里程碑（M0/M1/…）提交一次，commit message 用 `feat(ota): Mx ...`；不动 `refactor/baseline`。

## 2. 协议核心事实（全部有设备端源码佐证）

| 项 | 值 |
|---|---|
| 厂商/芯片 | Nations N32WB03x，NS-IUS 服务 |
| 服务 UUID | `11110001-1111-1111-1111-111111111111` |
| RC 特征 | `…11110002`（**Write Without Response**，单包≤247） |
| CC 特征 | `…11110003`（Write Request + Notify，单包≤20） |
| MTU | **131**（ATT 载荷 128）；拿不到 131 不可升级 |
| 块 / 包 | 2048B / 128B；每包间隔 ≥35ms；块头后 360ms |
| 魔法延时 | 订阅后 2500ms；MTU 后 1000ms；签名前 500ms；验证/激活前各 1200ms |
| 单步超时 | 20s（旧工具 200×100ms） |
| CRC | **CRC-32/MPEG-2**：poly `0x04C11DB7`、init `0xFFFFFFFF`、不反射、xorout 0 |
| 字节序 | CC 帧**大端**；`dfu_setting.dat`/bootsetting 结构体**小端** |

命令（CC，首字节 cmd）：

| cmd | 负载 | 设备回包 |
|---|---|---|
| `01` | intv_min(2) intv_max(2) latency(2) timeout(2)，大端。新值 `0006 0009 0003 03E8` | `01 status`（GAP 完成后**异步**发） |
| `02` | mtu(2)=`0083` | `02 status`（MTU 交换完成后异步发） |
| `03` | A1(4) A2(4) Siu(4) Viu(4) = 17B | 14B：`03 app1v(4) app2v(4) iuv(4) selection(1)` |
| `04` | size(4)=116 | `04 err`（0 成功 / 2 头部 CRC 错 / 3 验签失败） |
| `05` | offset(4) size(4) crc(4) = 13B | `05 err`（0 / 2 块 CRC / 3 回读错） |
| `06` | 无 | `06 err`（0 / 2 整包 CRC） |
| `07` | 无 | `07 err`（0 / 2），成功后设备 **1000ms 复位** |
| `08` | 无（Jump ImageUpdate，v1 不用） | `08 err` |

`selection`：1=写 APP1，2=写 APP2，3=写 ImageUpdate，4=无需升级。**3/4 不是错误**。
`selection` 由设备按"当前运行 bank 的另一个 bank"决定；APP1/APP2 升级**不比较版本**（可降级）。

`dfu_setting.dat` = `Dfu_setting_t`（116B，小端）：
`crc(4) + app1{start,size,crc,version} + app2{...} + image_update{...} + signature[64]`；
头部 crc = CRC32/MPEG-2(后 112B)；签名 = ECDSA P-256 over SHA-256(48B 镜像表)，设备验签。

Flash：MasterBoot `0x01000000/0x2000`、Bootsetting `0x01002000/0x1000`、AppData `0x01003000/0x1000`、
APP1 `0x01004000/0x1C000`、APP2 `0x01020000/0x1C000`、ImageUpdate `0x0103C000/0x4000`；无 bank 拷贝。

## 3. 旧工具"必须跑在 bug 上"的三个点（移植时别踩）

1. `gmDFU.devInit()` 里先 `startDfu()`，再 `return resolve(res)`（未定义变量）抛错，
   截断了 `index.vue` 的第二次 `startDfu()`。**新实现只允许启动一次**（这是上一轮移植失败第一嫌疑）。
2. `0x03` 帧旧工具是畸形的（三次 `setUint32(4, …)`），实际发 `A1, Viu, 0, 0`；
   设备靠 `new_app2_size==0` 分支和 `Viu≠0` 兜住。**新实现发正确帧**。
3. `0x04/0x05` 的 ack 是"校验+写 Flash+回读通过"后才发，不是"收到数据"。

其他坑：`CarDev.disConnect` 的 `findIndex(x => x.deviceId)` 判断错 → 手动断连实际不断开；
`0xaa` 回包把 `queryCmd` 写到 `devList[i]`（L 不查 0xaa 所以没暴露）；超时只 toast 不断连；
`dfuing` 成功路径永不复位（失败后必须杀进程）。

## 4. 本仓库落点与状态

```text
device/bikelock/ota/
  protocol/   OtaCrc32.kt  OtaProtocol.kt  OtaNotification.kt   ← M0 ✅
  packagefmt/ OtaPackage.kt  OtaPackageParser.kt              ← M0 ✅
  engine/     OtaStep.kt  OtaTimingConfig.kt  OtaProgress.kt  OtaSession.kt  ← M2 ✅
  transport/  OtaGattTransport.kt（接口） + BikeLockOtaTransport.kt（复用已认证会话）
  batch/      OtaBatchHistory.kt（记录+判重+TSV 编解码） OtaBatchStore.kt（原子落盘）  ← M6 ✅
  OtaScanner.kt（扫描列表，沿用旧工具过滤）
  OtaCoordinator.kt  OtaPackageStore.kt  OtaUiState.kt        ← M3/M3.6/M6 ✅
feature/bikelockota/  BluetoothAdvancedOptionsScreen.kt        ← M3 ✅（入口：应用全局设置 → 蓝牙高级选项）
```

- 已提交：`4483db9`（基线）→ `2ec7c8f`（M0）→ `3f2289c`（改名+M2）→ `01a5d49`（M1）→ `3a81900`（M3）→ M3.5 → M3.6。
- 单测：`:app:testDebugUnitTest` **102 个全绿**（OTA 43 + 批量记录 7 + 既有 52；真实包回归需设 `GT_OTA_TEST_PACKAGE`）。
- M1 给既有栈加的能力（全部在用）：
  - `BikeLockGattClient.Session`：`findService/rediscoverServices/requestMtu/writeRaw/enableNotifications/onCharacteristicNotification`；
  - `BikeLockCoordinator`：`OtaLease` 与租约闸门、`connectForOta`（OTA 专用连接入口）；
  - 通知隔离：只有 NUS 通知进业务 `Channel`，DFU ack 走 `onCharacteristicNotification`。
  **全仓原本没有 BLE MTU 协商**（默认 23/20B），M1 补上了 `requestMtu`。
- 连接定案（M3.6，当前生效）——**只复用无配对控车，不自建连接**：
  - **设备过滤对齐旧工具**：名称必须 `DEV-` 开头、RSSI ≥ -70dBm、约 4.8s 未再广播即移除；
    不加 16-bit service filter（旧工具 1521 过滤会漏自定义 128-bit NUS 服务）；
  - 点设备 → `BikeLockCoordinator.connectForOta(BikeLockDevice)` → 既有 `connect(requireBond=false)`：
    同一套 GATT、服务发现、NUS 通知、`BikeLockProtocol.authenticationFrames()` 静态+动态 HOTP；
    仅 OTA 专属差异：`probeVehicleState=false`（不查整车状态、不启轮询/身份刷新）、
    `automaticReconnect=false`（失败即报错，不后台死循环）；
  - 连接就绪（Coordinator `Ready`）→ 页面显示 **当前已连接设备：<name>（<address>）** →
    `beginOtaLease` 独占这条已认证会话 → `BikeLockOtaTransport` → 8 步 DFU；
  - **已删 `OtaStandaloneTransport.kt`**：自写 `connectGatt` + 手写 `authenticate()` 实测"设备未响应鉴权帧"，
    设备要的是完整车控握手序列，不是孤立一帧；
  - 升级结束 `endOtaLease` 恢复车控；`0x07` 后按预期复位延迟 5s 重连。

- 批量循环（M6，产线 200~300 台；文档 `docs/2026-10-20_车锁BLE模组OTA_批量循环与记录.md`）：
  - 两个开关：**自动循环 OTA**（自动扫描→抓取→刷入→记录→下一台）+ **每台人工确认**（刷前弹窗
    确认/跳过/停止循环）；
  - **60 秒内扫不到下一台就中止自动升级**（工位电源座子有限，工人刷完拔掉插下一台，需重新打开开关）；
  - 记录落 `filesDir/ota_batch_history.tsv`（原子写），判重 = **MAC + 固件包 SHA-256** 且必须是成功记录；
    换新包允许重刷；失败记录不跳过；界面有"本批成功/失败/跳过 + 已记录 + 最近 8 条 + 清空"；
  - 「当前已连接设备」右侧红色 ✕：连错设备时取消（单台=断开重扫；循环=取消当前台并停止循环，按跳过不记失败），随后手动换一台；
  - 失败自动重试 1 次；本轮放弃的设备本轮不再抓；连续 3 台失败自动暂停；人工确认 5 分钟超时按跳过；
    离开页面自动停止循环；循环中禁止换包/手动连接/清空记录。

## 4.5 版本查询 / 固件包（移植必须知道的补充）

- 版本查询 G3 起是串行三连 `0x10 → 0xa3 → 0xaa`，每条 3s 超时、0 重试、失败只记日志；L/G1/G2 只查 `0xa3`。
- `0xaa` 回包解析：`L = array[2]`，前缀 `L-7` 字节 + 后 7 字节，用 `-` 拼接（`gmjs250213a` → `gmjs-250213a`）。
  旧工具六代都有 bug：`queryCmd` 写到设备对象（漏 `.bleInfo`）→ `getHostVer` 固定 3s 超时。
- **当前量产包** = `D:\GTproj\ota_APP\gt_tool187\static\firmware\JC187-250213a.zip`
  （81,555B，SHA-256 `9EE84481…`；APP1 `0xb838/47160`、APP2 `0xb988/47496`、ImageUpdate `0x3fac/16300`）。
  `dfu_setting.dat` 必须与 bin 同批替换；L 的 `unpackage/.../static/file` 是 2025-03 构建残留，不是量产包。
- `dfuMode` 映射（nRF5/gmjs）在旧工具里是死代码，**不要移植**；`devInit(..., 50)` 的 `bleVer` 也无消费者。
- `0x03` 的 `selection`：1=写 APP1、2=写 APP2、3=ImageUpdate、4=无需升级；**3/4 不是错误**。

## 5. 测试基准（已用 Python 独立复算）

| 向量 | 值 |
|---|---|
| CRC32/MPEG-2("123456789") | `0x0376E6E7` |
| CRC32/MPEG-2(0x00..0xFF) | `0x494A116A` |
| CRC32/MPEG-2((i*7+3)&0xFF, 2048B) | `0x3230548D` |
| 真包 APP1 整包 / 块0 / 末块(0xB800,56B) | `F49E9838` / `11C8AD43` / `5F1AA59C` |
| `dfu_setting.dat[4..]`（112B） | `0xD8A133FD` |

真包样本（不入库）：`D:\GTproj\ota_APP\gt_tool187\static\firmware\JC187-250213a.zip`。
设备端源码：`D:\JC187_蓝牙NFC串口-国民_250213a\JC187_蓝牙NFC串口-国民_250213a\middlewares\Nationstech\ble_library\ns_library\dfu\`。

## 6. 下一步

- ✅ M0：`OtaCrc32` / `OtaProtocol` / `OtaPackageParser` + 单测（31 个）。
- ✅ M2：`OtaSession` 8 步状态机 + FakeTransport 单测（12 个）；`OtaGattTransport` 接口。
- ✅ M1/M2：传输层 + 租约 + 8 步状态机；单测 95 个全绿。
- ✅ M3/M3.5：`OtaCoordinator` + `OtaPackageStore` + `BluetoothAdvancedOptionsScreen`；
  车厂模式：扫描 → 选中 → 连接（MTU/特征/订阅）→ 选包 → 升级。
- ⏳ M4（当前）：真机安装 `app/build/outputs/apk/debug/app-debug.apk` → 扫描连接 → 真实升级；
  日志 tag `BikeLockOta`；必要时抓 HCI log 与旧 APK 对照。
- ⏳ M5：失败恢复/文案/日志导出/验收。
- 每个里程碑更新 `docs/2026-10-20_车锁BLE模组OTA_实施记录.md` 并 commit（`feat(lockota): Mx ...`）。
