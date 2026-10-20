# 14 · 蓝牙模组 OTA（NS-IUS DFU）移植

> 建立：2026-10-20。状态：**进行中**（M0 协议/包解析层）。
> 分支：`feature/ble-ota`（基线 commit `4483db9`，tag `checkpoint-ble-ota-baseline`，起点即 `refactor/baseline`）。
> 相关文档：`docs/2026-10-20_蓝牙OTA_旧版工具架构分析.md`、`docs/2026-10-20_蓝牙OTA_原生模块移植计划.md`、
> `docs/2026-10-20_蓝牙OTA_实施记录.md`（实现日志）、`docs/_ota_analysis/`（原始证据笔记）。

## 0. 一句话

在 App 内实现"蓝牙模组固件升级"，协议与旧 Uniapp 工具 `gt_tool` 逐字节兼容：
国民技术 N32WB03x 的 **NS-IUS** DFU（GATT 服务 `11110001`）。**不是**汇顶 Goodix，别按 Goodix 查资料。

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
device/ota/
  protocol/   OtaCrc32.kt  OtaProtocol.kt  OtaNotification.kt   ← M0（本次）
  packagefmt/ OtaPackage.kt  OtaPackageParser.kt              ← M0（本次）
  transport/  OtaGattTransport.kt  BikeLockOtaTransport.kt    ← M1
  engine/     OtaStep.kt  OtaTimingConfig.kt  OtaProgress.kt  OtaSession.kt  ← M2
  OtaCoordinator.kt  OtaPackageStore.kt  OtaUiState.kt        ← M3
feature/ota/  FirmwareOtaScreen.kt …                          ← M3
```

现有栈改造（M1/M3，**高风险，需单独确认**）：
`BikeLockGattClient.Session` 暴露 gatt / 新增 `requestMtu` / `discoverService(prefix)` / `writeRaw`；
`BikeLockCoordinator` 增加 `beginOtaLease/endOtaLease`（停轮询、拒命令、屏蔽自动重连、预期重启）。
**当前全仓没有 BLE MTU 协商**（默认 23/20B），这是第一堵墙。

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

- M0：`OtaCrc32` / `OtaProtocol` / `OtaPackageParser` + 单测（当前正在做）。
- M1：传输层（MTU 131、CC/RC、粘性通知）+ 真机 PREPARE 冒烟。
- 之后按《移植计划》§10 里程碑推进；每个里程碑更新 `docs/2026-10-20_蓝牙OTA_实施记录.md` 并 commit。
