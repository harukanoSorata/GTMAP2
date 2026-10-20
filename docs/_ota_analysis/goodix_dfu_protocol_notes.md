# 旧工具 OTA/DFU 协议与固件包格式考据笔记

> 文件名沿用任务约定的 `goodix_dfu_protocol_notes.md`，但**核心结论是：这套 OTA 并不是汇顶（Goodix）GR5xx 的 DFU 协议，而是国民技术（Nationstech）N32WB03x 的 NS-IUS（Image Update Service）+ `ns_dfu_ble` 组件协议**。证据见第 2 节，可信度：**高**（设备端 C 源码 + 打包工具 + 真实固件包字节级吻合 + ECDSA 签名实测验证通过）。
>
> 适用范围：旧 UniApp 工具 `D:\gt_tool-20251010d\gt_tool\common\js\gmDFU.js`（以及更新版 `D:\GTproj\ota_APP\gt_tool187\common\js\gmDFU.js`）对 `JC187`/`GTMAP2` 这一代设备的 OTA。若 GTMAP2 实机芯片确实是 GR5xx，则本协议不适用，详见第 2.4 节的自查方法。
>
> 记号约定：`XX` 十六进制字节；`u32 BE` = 大端 32 位；`u32 LE` = 小端 32 位；行号均指当前磁盘上的文件。

---

## 0. 速查结论（TL;DR）

| # | 结论 | 可信度 | 依据 |
|---|---|---|---|
| 1 | 协议族 = Nationstech N32WB03x `ns_dfu_ble` + `ns_ius`（NATIONS IMAGE UPDATE Service），**不是** Goodix GR5xx | 高 | `ns_dfu_ble.c/.h`、`app_ns_ius.h/.c`、`ns_dfu_boot.h`（第 2 节） |
| 2 | Service UUID = `11110001-1111-1111-1111-111111111111`；RC = `11110002-…`（Write Without Response，max 247B）；CC = `11110003-…`（Write With Response + Notify，max 20B） | 高 | `app_ns_ius.h:49-51`、`app_ns_ius.c:70-81` |
| 3 | 命令 0x01–0x07 与代码一致；另有未使用的 **0x08 = JUMP_IMAGE_UPDATE** | 高 | `ns_dfu_ble.c:68-75` |
| 4 | CC 帧内多字节字段一律 **大端**（设备 `input[1]<<24|…` 解析）；`dfu_setting.dat`/`bootsetting` 结构体是 **小端**（ARM 原生） | 高 | `ns_dfu_ble.c:128-131,245-247`；`ns_dfu_boot.h:54-72` |
| 5 | 0x03 回复固定 **14 字节**：`cmd + app1.version(4) + app2.version(4) + image_update.version(4) + ota_selection(1)`；`array[13]` = **目标 bank 选择**（1=写 APP1、2=写 APP2、3=写 ImageUpdate、4=不需要升级），不是"当前运行 image id" | 高 | `ns_dfu_ble.c:196-210` |
| 6 | `gmDFU.js` 的 0x03 请求有缺陷：`setUint32` 三次都写到 offset 4，实际只发出 `APP1_SIZE + IMAGE_UPDATE_VERSION(1) + 8×00`；但因设备只用 size 做 bank 选择，常规包**结果不受影响**（已按设备算法逐条推演） | 高 | `gmDFU.js:553-586`（新版 `:646-680`） |
| 7 | `dfu_setting.dat` = 4B 头部 CRC + 3×16B 镜像条目 + 64B ECDSA P-256 签名 = 116B；头 4B = 其后 112B 的 CRC32/MPEG-2（LE 存放） | 高 | `ns_dfu_ble.h:52-66`；Python 实测 |
| 8 | CRC 变体 = **CRC-32/MPEG-2**（poly `0x04C11DB7`，init `0xFFFFFFFF`，refin=false，refout=false，xorout=`0x00000000`） | 高 | `dfu_crc.c` + 器件硬件 CRC 等价性反推 + 全文件 CRC 命中 |
| 9 | 块 2048B (= 设备 `m_buffer[2048]`、半个 4096B flash 扇区)；单包 128B (= MTU 131 − 3) | 高 | `ns_dfu_ble.c:84`、`FLASH_SECTOR_SIZE 0x1000`、MTU 命令 |
| 10 | 公开互联网上**未检索到**描述本 BLE 协议的官方文档；Goodix 官方文档描述的是另一套 DFU Master 协议（帧头 `0x474F4F44`），与本协议无关 | 高（检索结论） | 第 15 节 |

---

## 1. 证据链：为什么能确定这不是"代码反推"，而是源码级事实

| 证据 | 位置 | 说明 |
|---|---|---|
| 设备端协议实现 | `D:\JC187_蓝牙NFC串口-国民_250213a\JC187_蓝牙NFC串口-国民_250213a\middlewares\Nationstech\ble_library\ns_library\dfu\ns_dfu_ble.c` | 0x01–0x08 命令、RC 数据聚合、dfu_setting 解析、CRC/签名校验、bootsetting 写入、复位 |
| 结构体定义 | 同目录 `ns_dfu_ble.h:52-66` | `Dfu_setting_t` = `crc + app1 + app2 + image_update + signature[64]`，与 116B 完全一致 |
| Bootloader 语义 | 同目录 `ns_dfu_boot.h:54-93`；`projects\n32wb03x_EVAL\dfu\masterboot\src\main.c:55-108` | Flash 布局宏、`NS_Bootsetting_t`、启动选 bank 逻辑 |
| GATT 服务定义 | `projects\n32wb03x_EVAL\dfu\app_ota\inc\app_profile\app_ns_ius.h:49-63`；`…\src\app_profile\app_ns_ius.c:70-155` | 128-bit UUID、CC/RC 属性与最大长度、CC 通知发送 |
| CRC 实现 | `projects\n32wb03x_EVAL\dfu\common\dfu_crc.c:60-106` | 硬件 CRC32 + 非 4 字节对齐的预置魔数 |
| 真实固件包 | `D:\GTproj\ota_APP\gt_tool187\JC187-250213a.zip`，解压后 5 个文件 | 与 `config.txt`/`dfu_setting.dat`/`APP1.bin`/`APP2.bin`/`ImageUpdate.bin` 逐字节对上 |
| 打包工具 | `utilities\dfu\NSUtil\NSUtil.exe` + `utilities\dfu\GenerateUpdateImage.bat:20-30` | `NSUtil pack otawithsigning` 生成 `config.txt` + `dfu_setting.dat` + bin |
| 签名公私钥 | `utilities\dfu\keys\private_key.pem`、`public_key.bin`(64B) | `public_key.bin` = 器件 `ns_bootsetting.public_key`；**实测能验签 `dfu_setting.dat`** |

交叉验证结果（全部通过）：

| 校验项 | 结果 |
|---|---|
| `config.txt` 9 字段 ↔ `dfu_setting.dat` 3 条目 | start/size/version 全部相等 |
| 3 个 bin 实际长度 ↔ `config.txt` SIZE 字段 | APP1 `47160`、APP2 `47496`、ImageUpdate `16300` 全等 |
| `dfu_setting.dat` 条目里的整包 CRC ↔ 用 CRC-32/MPEG-2 复算 | `APP1=0xF49E9838`、`APP2=0x53EC7F43`、`ImageUpdate=0xD6292419` 全等 |
| `dfu_setting.dat[0:4]` ↔ 其后 112B 的 CRC-32/MPEG-2（LE） | `0xD8A133FD` 全等 |
| `dfu_setting.dat[0x34:0x74]` 签名 ↔ ECDSA P-256 / SHA-256(48B 镜像表) | 用 `keys/public_key.bin` 验签 **PASS** |

---

## 2. 关于"汇顶 GR5xx"的来源与纠正

### 2.1 检索到的是另一套协议

顺着"Goodix GR5xx DFU / GR551x / GRToolbox"检索，能拿到这些官方资料（均可打开）：

- [GR5xx 固件升级开发指南（docs.goodix.com）](https://docs.goodix.com/zh/online/firmware_upgrade_bl)：有"DFU 通讯方式 / DFU 工作模式 / 附录：DFU 通信协议（基础帧定义、DFU 命令集、典型流程）"章节。
- [汇顶 BLE 知识库：DFU 应用介绍](https://goodix-ble-wiki.readthedocs.io/zh-cn/latest/%E5%BA%94%E7%94%A8%E7%AC%94%E8%AE%B0/%E8%93%9D%E7%89%99/DFU/DFU%E5%BA%94%E7%94%A8%E7%AC%94%E8%AE%B0.html)：讲后台双区（拷贝升级）/非后台单区（小升大）概念、App Bootloader、DFU Info、Image Info。
- [GR551x Fast DFU Example Application](https://www.goodix.com/en/docview/GR551x%20Fast%20DFU%20Example%20Application?objectId=90&objectType=document&version=223)：其"boot information setting command"表格里 **帧头固定 `0x474F4F44`（ASCII "GOOD"）**、带 CRC16 字段。
- [GR5xx DFU Development Application Note](https://www.goodix.com/en/docview/GR5xx%20DFU%20Development%20Application%20Note?objectId=206&objectType=document&version=533)。

这些文档描述的 DFU 帧结构（`0x474F4F44` 帧头、CRC16、命令集）与旧工具的 `0x01..0x07`、服务 `11110001`、CC/RC 特征**完全对不上**。也就是说：**用"Goodix"作关键词检索，永远检索不到本协议**。

### 2.2 本协议的真实出处

旧工具代码、真实固件包、以及设备端 C 源码三者在**项目名、文件命名、结构体、常量**上一一对应：

- 项目目录名：`D:\JC187_蓝牙NFC串口-国民_250213a`（"国民" = Nationstech）。
- 固件包 `JC187-250213a.zip` 与工程内 `utilities\dfu\Image\DualBankProgrammingDemo\Image\ota_dual_bank.zip` 同为 **81555 字节**（同一份）。
- 服务名 `NS_IUS` = **N**ations **I**mage **U**pdate **S**ervice；发送函数 `ns_ble_ius_app_cc_send()` 正对应工具的 `gmDfuSendCC` 写 CC 特征。
- 工具里 `dfu_setting.dat` 的 116 字节 = `Dfu_setting_t` 结构体大小（4 + 3×16 + 64 = 116），逐字段全部命中。

### 2.3 对移植的影响（重要）

1. 不要把 Goodix 的 DFU 文档/开源实现当成参考，会跑偏。
2. 官方没有公开这套 BLE 协议的文档 → **以本笔记 + 设备端源码 + 抓包为准**。
3. 相反，设备端源码就是"协议规范"，本笔记第 4–8 节基本是它的逐行翻译。

### 2.4 如何确认 GTMAP2 实机确实是 N32WB03x（30 秒自查）

- nRF Connect 连上设备后，若存在 **`11110001-1111-1111-1111-111111111111`** 服务，即命中本协议（Goodix 方案不会用这个 UUID）。
- 或抓一包 OTA，看 CC 特征第一包是否 `01 00 06 …`。
- 若没有该服务、而是别的私有服务 → 本笔记不适用，需要按新 GATT 表重新分析（第 15 节的方法同样适用）。

> 结论：**"汇顶 GR5xx" 是把 Nationstech 方案误记成了 Goodix**（两者都有"双区/单区 + Bootloader + 签名"概念，容易混淆）。可信度：高（源码级），但对"GTMAP2 实机芯片"这一层为 **中**（工作区内没有任何芯片线索，见第 2.4 节）。

---

## 3. GATT 层

### 3.1 服务与特征

| 项 | UUID / 值 | 属性 | 最大属性长度 | 设备端定义 |
|---|---|---|---|---|
| Service | `11110001-1111-1111-1111-111111111111` | Primary | — | `app_ns_ius.h:49` |
| RC（数据通道） | `11110002-1111-1111-1111-111111111111` | **Write Without Response**（`PERM(WRITE_COMMAND)`） | 247 | `app_ns_ius.h:50`、`app_ns_ius.c:75` |
| CC（命令/通知） | `11110003-1111-1111-1111-111111111111` | **Write With Response + Notify** | 20 | `app_ns_ius.h:51`、`app_ns_ius.c:79` |
| CC CCCD | `0x2902` | Read/Write | 2 | `app_ns_ius.c:80` |

UUID 的宏定义（数组是 BLE 链路字节序，即小端）：
```c
#define SERVICE_NS_IUS  {0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11, 0x01,0x00, 0x11,0x11}
#define CHAR_NS_IUS_RC  {0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11, 0x02,0x00, 0x11,0x11}
#define CHAR_NS_IUS_CC  {0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11,0x11, 0x03,0x00, 0x11,0x11}
```
> 旧工具用 `serviceId.slice(0,8) == '11110001'` 匹配（`Bluetooth.js:577,609`），并**按属性**（notify+write → CC；write 且非 notify → RC）选特征（`Bluetooth.js:645-656`），不依赖特征 UUID，稳。

### 3.2 写类型（移植时必看）

| 通道 | 设备端权限 | Android 应用层应该用 |
|---|---|---|
| RC `11110002` | `PERM(WRITE_COMMAND)` = 无响应写 | `WRITE_TYPE_NO_RESPONSE`（**不能**用带响应写，会 `GATT_WRITE_NOT_PERMITTED`） |
| CC `11110003` | `PERM(WRITE_REQ)` = 带响应写 + `PERM(NTF)` | `WRITE_TYPE_DEFAULT`（带响应） |

旧 UniApp 用的是 `uni.writeBLECharacteristicValue`，没有显式指定写类型（`Bluetooth.js:697-753`），依赖 uni-app/Android 按特征属性自行选择——**这一层是黑盒，原生移植时要显式指定并实测**（列入第 14 节未知项）。

### 3.3 MTU / 连接参数

- 手机侧先 `setBLEMTU(131)`（`gmDFU.js:531` / 新版 `:623`）。
- 再发 CC 命令 `0x02`，让设备侧主动发起一次 MTU 交换，设备以 `02 00` 通知回报结果（`ns_dfu_ble.c:117-122,373-378`；`ns_ble.c:741-753` 中 `gapm_env.max_mtu = mtu` 后发 `GATTC_MTU_EXCH`）。
- 结果：ATT MTU = 131，ATT 有效载荷 = 128 = 131 − 3。
- 连接参数由 CC `0x01` 下发，设备用 `gapc_param_update_cmd` 请求（`ns_ble.c:666-704`）。设备的合法性校验（同函数）：

| 规则 | 说明 |
|---|---|
| `intv_max*(latency+1) <= 3200` | ≤ 4 s |
| `intv_max >= 6` | ≥ 7.5 ms |
| `intv_max >= intv_min` | — |
| `time_out <= 1000` | ≤ 10 s |
| `intv_max*(latency+1)*3 < time_out*8` | 监督超时约束 |

工具下发 `min=0x0006, max=0x0018, latency=3, timeout=0x03E8`：`24*4=96≤3200`、`24≥6`、`1000≤1000`、`96*3=288 < 8000` —— **全部合法**。

> 注：`gmDFU.js:493` 注释"00 04 -> 4 x 1.25 = 5ms"是错的（实际字节是 `00 06` → 7.5 ms）；`max` 的注释写 `00 18 -> 30ms` 在旧版成立，但**新版工具把 max 改成了 `00 09`（11.25 ms）**（`D:\GTproj\ota_APP\gt_tool187\common\js\gmDFU.js:585`），见 4.1 节。

---

## 4. 命令帧总表

### 4.1 CC 命令帧（写 CC 特征；多字节字段全部**大端**）

| Cmd | 名称（源码枚举） | 请求负载 | 总长 | 通知 | 通知长度 | 成功判定 |
|---|---|---|---|---|---|---|
| `0x01` | `OTA_CMD_CONN_PARAM_UPDATE` | `min(2) max(2) latency(2) timeout(2)` | 9 | `01 status` | 2 | `array[1]==0`（=`GAP_ERR_NO_ERROR`；非 0 即失败，工具直接断链） |
| `0x02` | `OTA_CMD_MTU_UPDATE` | `mtu(2)` | 3 | `02 status` | 2 | `array[1]==0`（GATTC 操作状态） |
| `0x03` | `OTA_CMD_VERSION` | `app1_size(4) app2_size(4) image_update_size(4) image_update_version(4)` | 17 | `03 v_app1(4) v_app2(4) v_iu(4) selection(1)` | **14** | `array[13] ∈ {1,2}`（工具）；设备语义见 4.3 |
| `0x04` | `OTA_CMD_CREATE_OTA_SETTING` | `setting_size(4)` | 5 | `04 err` | 2 | `err==0`；`2`=CRC 错、`3`=签名校验错 |
| `0x05` | `OTA_CMD_CREATE_OTA_IMAGE` | `offset(4) size(4) crc32(4)` | 13 | `05 err` | 2 | `err==0`；`2`=主机 CRC 与数据不符、`3`=写入后回读 CRC 不符 |
| `0x06` | `OTA_CMD_VALIDATE_OTA_IMAGE` | 无 | 1 | `06 err` | 2 | `err==0`；`2`=整包 CRC 不符 |
| `0x07` | `OTA_CMD_ACTIVATE_OTA_IMAGE` | 无 | 1 | `07 err` | 2 | `err==0`；`2`=bootsetting 写入/回读失败。成功后 **1 s 复位** |
| `0x08` | `OTA_CMD_JUMP_IMAGE_UPDATE` | 无 | 1 | `08 err` | 2 | `err==0` 后 1 s 复位进 ImageUpdate（旧工具未用） |

每条 CC 命令在 `ns_dfu_ble.c:101-342` 的 `switch` 里都有对应 `case`；`0x01/0x02` 的通知来自异步回调（`ns_dfu_ble.c:362-378`，`ns_ble_task.c:142-145,1053-1056`）。

### 4.2 RC 数据（写 RC 特征；无响应写；纯字节流，无帧头）

| 场景 | 时序 | 数据量 | 设备行为 |
|---|---|---|---|
| 紧随 `0x04` | 收齐 `setting_size` 字节后触发 | `dfu_setting.dat` 全部 116B（可分多包） | 拼进 `m_buffer`，解析、CRC 校验、签名校验，然后 `04 err` |
| 紧随 `0x05` | 收齐 `size` 字节后触发 | `ceil(size/128)` 个包，每包 ≤128B | 拼进 `m_buffer`，CRC 校验 → 条件擦除 → 写 Flash → 回读 CRC → `05 err` |

约束（设备实现导致，移植时需遵行）：
- 设备 `static uint8_t m_buffer[2048]`（`ns_dfu_ble.c:84`）且 `ns_dfu_ble_handler_rc()` **没有做边界检查**（`:395-396,437-438`）→ 单次 `0x04`/`0x05` 声明的总长必须 ≤ 2048，且实际 RC 字节数必须**恰好等于**声明长度，多一个字节就会溢出。
- 116B 的 `dfu_setting.dat` 一次 RC 写完即可，但要求 MTU ≥ 119（116+3）→ 这也是"必须先做 MTU 131"的原因之一。

### 4.3 0x03 通知 14 字节布局（重点）

| 偏移 | 长度 | 含义 | 来源 |
|---|---|---|---|
| 0 | 1 | cmd 回显 `0x03` | `ns_dfu_ble.c:196` |
| 1–4 | 4 | **设备当前** APP1 版本（BE） | `:197-200` |
| 5–8 | 4 | **设备当前** APP2 版本（BE） | `:201-204` |
| 9–12 | 4 | **设备当前** ImageUpdate 版本（BE） | `:205-208` |
| 13 | 1 | **`ota_selection` 目标选择** | `:209` |

`ota_selection` 取值（`ns_dfu_ble.c:134-185,188-193`）：

| 值 | 含义 | 随后应做的事 |
|---|---|---|
| `1` | 写 **APP1**（当前从 APP2 启动） | 发 `APP1.bin`，offset 相对 APP1 基址 |
| `2` | 写 **APP2**（当前从 APP1 启动） | 发 `APP2.bin` |
| `3` | 写 **ImageUpdate**（"小升大"/恢复路径） | 发 `ImageUpdate.bin`（旧工具不支持） |
| `4` | **不需要升级**（ImageUpdate 版本不比设备新） | 终止流程（旧工具会报失败，行为正确但不友好） |
| `0` | 当前固件基址既不是 APP1 也不是 APP2（异常/自定义链接） | 终止 |

> 所以 `array[13]` **不是**"当前运行 image id"，而是**设备算出来的目标 bank**。不过 1/2 正好与"当前运行 bank"互补（运行 APP1 → 回 2；运行 APP2 → 回 1），所以从工程角度两者等价。任务描述里"1/2 恰好是双 bank 里非运行区"的猜测 —— **正确**，可信度高（源码）。

### 4.4 设备端 bank 选择算法（伪代码，APPLICATION 构建）

```c
// 输入：A1 = 新 app1_size, A2 = 新 app2_size, Siu = 新 image_update_size, Viu = 新 image_update_version
// boot = 设备 bootsetting（0x01002000）
if (运行地址 == 0x01004000 /*APP1*/) {
    cond = (boot.app1.size > 0x1C000) || (A1 > 0x1C000) || (A2 == 0);
    if (cond) {                       // 需要 ImageUpdate
        if (boot.ImageUpdate 区 CRC 有效) {
            if (Viu > boot.ImageUpdate.version) sel = 3; else sel = 4;
        } else sel = 3;               // 区域无效 → 无条件重刷 ImageUpdate
    } else sel = 2;                   // 写 APP2
} else if (运行地址 == 0x01020000 /*APP2*/) {
    if (A1 > 0x1C000) { /* 同上 ImageUpdate 分支 */ }
    else sel = 1;                     // 写 APP1
}
// 若编译为 IMAGE_UPDATE 工程（#ifdef IMAGE_UPDATE）：一律 sel=1，写 APP1
```

代入本包**正确**负载（`A1=0x0000B838`、`A2=0x0000B988`、`Siu=0x00003FAC`、`Viu=1`）：

| 当前运行 | cond / 分支 | selection | 工具应发 |
|---|---|---|---|
| APP1 | `47160>114688`? 否；`47496==0`? 否 → false | **2** | `APP2.bin` |
| APP2 | `47160>114688`? 否 | **1** | `APP1.bin` |

代入旧工具**实际**发送的负载（见 4.5）：`A1=B838`、`A2=0x00000001`、`Siu=0`、`Viu=0` → 上表结果**完全相同**（`A2=1≠0`、`A1` 仍 ≤ 0x1C000）。这就是"0x03 有 bug 但一直没人发现"的原因。

### 4.5 0x03 请求：工具实际发送 vs 正确值（重要缺陷）

`gmDFU.js:553-560`（新版 `:646-653`）：

```js
let buffer = new ArrayBuffer(16)
let dataView = new DataView(buffer)           // DataView 默认大端 ✔
dataView.setUint32(0, that.config_text.APP1_SIZE)            // 0..3
dataView.setUint32(4, that.config_text.APP2_SIZE)            // ← 应为 4..7
dataView.setUint32(4, that.config_text.IMAGE_UPDATE_SIZE)    // ← 应为 8..11，覆盖了上一行
dataView.setUint32(4, that.config_text.IMAGE_UPDATE_VERSION) // ← 应为 12..15，又覆盖
```

| 字节 | 工具**实际**发出 | 本应发出 |
|---|---|---|
| 0 | `03` | `03` |
| 1–4 | `00 00 B8 38`（APP1_SIZE=47160） | `00 00 B8 38` |
| 5–8 | `00 00 00 01`（被 IMAGE_UPDATE_VERSION 覆盖！） | `00 00 B9 88`（APP2_SIZE=47496） |
| 9–12 | `00 00 00 00`（从未写入） | `00 00 3F AC`（IMAGE_UPDATE_SIZE=16300） |
| 13–16 | `00 00 00 00`（从未写入） | `00 00 00 01`（IMAGE_UPDATE_VERSION=1） |

- 实际整帧：`03 00 00 B8 38 00 00 00 01 00 00 00 00 00 00 00 00`
- 正确整帧：`03 00 00 B8 38 00 00 B9 88 00 00 3F AC 00 00 00 01`

结论（回应 Lead 的提问）：**"设备根本不用 0x03 的 size 字段"这个假设不成立** —— 设备确实用 `A1/A2/Aiu/Viu` 做 bank 选择与地址选择（`ns_dfu_ble.c:128-179`）。但 **"0x03 只用来触发设备返回目标 selection"在效果上成立**，因为：
1. 常规包（≤0x1C000）的选择结果不受被覆盖字段影响（4.4 节已逐条推演）；
2. 设备后续写 Flash 的 `offset/size/crc` 来自 `0x05`，整包校验的 `size/crc` 来自 `dfu_setting.dat`（`0x04`），`m_ota_image.total_size` 在 `ns_dfu_ble.c` 里**从未被读取**（只赋值）。
- 因此：**移植时应发送"正确帧"**（16B 全填），既修复缺陷，又让 `3`（ImageUpdate）/`4`（不需升级）语义可用；不要照抄 bug。
- 副作用风险：如果将来设备固件开始使用 `total_size` 限制写入范围，旧工具的 `total_size=1` 会直接失败 —— 这也是必须发正确帧的原因。

---

## 5. 逐命令细节（含实机行为）

### 5.1 `0x01` 改连接参数

| 版本 | 帧（hex） | 说明 |
|---|---|---|
| 旧（32454B 版） | `01 00 06 00 18 00 03 03 E8` | min 7.5ms / max 30ms / latency 3 / timeout 10s |
| 新（43764B 版，2025-11-05） | `01 00 06 00 09 00 03 03 E8` | max 改为 **11.25ms**（`gmDFU.js:585`） |

- 设备解析：`intv_min=input[1]<<8|input[2]` …（`ns_dfu_ble.c:109-112`），全部大端。
- 通知：`01 status`，`status` 为 GAP 连接参数更新结果（0 成功）。
- 移植建议：**采用新版 `00 09`**（更短间隔 → 吞吐更高）；若手机侧拒绝更新，`status≠0`，应视为可降级继续（不要像旧工具一样直接断链）。

### 5.2 `0x02` 改 MTU

- 帧：`02 00 83`（3 字节）。
- 设备：`ns_ble_mtu_set(131)` → 设备主动发起 MTU 交换，完成后通知 `02 status`。
- 手机侧同时已 `requestMtu(131)`；两条路径都指向 131，最终 ATT 载荷 128。
- 移植：等 `onMtuChanged(mtu>=131)` 后再发 `0x02`；若设备不回通知，20 s 超时。

### 5.3 `0x04` 传输签名文件（dfu_setting.dat）

- 先发 CC：`04 00 00 00 74`（116 = `00 00 00 74`）。
- 设备：`m_ota_setting_size=116`，`m_rc_state = DFU_SETTING`（`ns_dfu_ble.c:237-242`）。
- 然后向 RC 写 116B 原始文件内容（工具 500 ms 后一次写完，`gmDFU.js:616-624`）。
- 设备收齐后（`:394-431`）：
  1. `memcpy(&m_dfu_setting, m_buffer, 116)`；
  2. `crc = dfu_crc32(&dat.crc+4, 112)`，与头部 4B 比较；不等 → `04 02`；
  3. `sha256(48B 镜像表)` → `ns_lib_ecc_ecdsa_verify(bootsetting.public_key, digest, signature)`；失败 → `04 03`；
  4. 全通过 → `04 00`。
- **注意**：`OTA_ECC_ECDSA_SHA256_ENABLE` 在源码中硬编码为 `1`（`ns_dfu_ble.c:62`）→ 设备只接受 `NSUtil pack otawithsigning` 打出的签名包；未签名包会在这一步返回 `3`。

### 5.4 `0x05` 传输固件块

- 帧：`05 | offset(4BE) | size(4BE) | crc32(4BE)`，共 13B。
  - `offset`：**相对目标 bank 基址**的偏移（APP1 基址 `0x01004000` / APP2 基址 `0x01020000`），不是绝对地址。
  - `size`：本块字节数（最后一块可能不足 2048）。
  - `crc32`：本块数据的 CRC-32/MPEG-2。
- 设备（`ns_dfu_ble.c:244-256,436-478`）：设置 `m_rc_state=DFU_IMAGE`，把后续 RC 字节拼进 `m_buffer`；收齐 `size` 后：
  1. `crc = dfu_crc32(m_buffer, size)`，与主机给的 crc 比较；不等 → `05 02`（不写 Flash）；
  2. 若 `(address+offset) % FLASH_SECTOR_SIZE(0x1000) == 0` → 先擦除 4096B 扇区；
  3. `Qflash_Write(address+offset, m_buffer, size)`；
  4. 回读 `dfu_crc32(flash 区, size)` 再比；不等 → `05 03`；
  5. 全通过 → `05 00`。
- 工具：收到 `05 00` 后 `sendBinOffset += 2048`（`gmDFU.js:221-228`）；**通知里没有 offset**，主机必须自己累加（且只在 `array[1]==0` 时加，`gmDFU.js:222-224`）。
- 主机每块发 `ceil(size/128)` 个 RC 包（`gmDFU.js:689-691`），每包 128B，最后一包按实际余数截断。
- 移植要点：2048/128 都不可改大（设备 buffer 与 MTU 限制），但**可以改发送节奏**（旧工具每包 ~35 ms 且串行等待，见第 6 节）。

### 5.5 `0x06` 验证

- 帧：`06`。
- 设备（`ns_dfu_ble.c:259-289`）：按当前 `ota_selection` 取 `m_dfu_setting.app1/app2/image_update` 的 `start_address`、`size`，对 Flash 现算 CRC 与 `dat` 中的值比较；不等 → `06 02`；通过 → `06 00`。
- 因此 **`dfu_setting.dat` 里的 size/crc 必须与实际烧入内容一致**，否则这一关必挂。

### 5.6 `0x07` 激活并重启

- 帧：`07`。
- 设备（`ns_dfu_ble.c:291-335`）：
  - 从 `ns_bootsetting` 拷贝一份；
  - 先把 `app1/app2/ImageUpdate` 的 activation 全部置 `NO(0xFFFFFFFF)`，`master_boot_force_update=NO`；
  - 按 `ota_selection` 把 `dfu_setting` 对应的 `start/size/version/crc` 写入 bootsetting，并把该 bank 的 `activation=YES(1)`；
  - 重算 bootsetting 头部 CRC，擦除 `0x01002000` 扇区、写入 192B、回读校验；
  - 通知 `07 err`（0 成功 / 2 失败）；
  - 成功则 `ke_timer_set(APP_DFU_BLE_RESET_TIMER, 1000)` → **1 秒后 `NVIC_SystemReset()`**。
- 工具收到 `07 00` 即断链并提示"升级完成"（`gmDFU.js:438-446`）。
- 移植：若通知丢失但连接断开，**大概率是设备已复位**，应判成功（再重连读版本确认），不要报失败。

### 5.7 `0x08` 跳转 ImageUpdate（旧工具未用）

- 帧：`08`。
- 设备（`ns_dfu_ble.c:213-234`）：置 `ImageUpdate.activation=YES`、其它 `NO`，写 bootsetting，通知 `08 err`，成功则 1 s 复位 → masterboot 进入 ImageUpdate 小固件。
- 用途：单区"小升大"升级、或主应用损坏时的恢复入口。

---

## 6. 传输时序与分块

### 6.1 旧工具的实际时序（`gmDFU.js`）

| 阶段 | 动作 | 等待/超时 |
|---|---|---|
| 订阅后 | `startDfu` 成功后 **2500 ms** 再发 `0x01` | `gmDFU.js:480-482` |
| 每步 | 轮询 `dfuCcCmd/dfuCcVal`，间隔 **100 ms**，最多 **200 次 = 20 s** | `gmDFU.js:115,243-284` |
| `0x02` 前 | 先 `setBLEMTU(131)`，成功后 **1000 ms** 再发 CC | `:531-544` |
| `0x04` 后 | CC 写成功后 **500 ms** 再写 RC（116B） | `:616-624` |
| `0x05` 后 | CC 写成功后 **360 ms** 再开始 16×128B | `:686-711` |
| 每个 RC 包 | 写成功回调后再 **35 ms** 才 resolve，串行 `await` | `Bluetooth.js:735-745` |
| `0x06` 前 | **1200 ms** 延迟 | `:733-741` |
| `0x07` 前 | **1200 ms** 延迟 | `:762-770` |

单块耗时 ≈ 16×(写耗时+35ms) + 360ms ≈ 1 s；APP1 共 24 块 → **约 25–40 s**。这也解释了旧工具"很慢"的体感（主要是人为 delay 与 2048B/块）。

### 6.2 为什么是 2048 和 128

| 常量 | 由来 | 证据 |
|---|---|---|
| 128 B/包 | ATT 载荷上限 = MTU 131 − 3（ATT 头） | `0x02` 命令值 131；`ceil(size/128)` |
| 2048 B/块 | 设备 `m_buffer[2048]`（`ns_dfu_ble.c:84`），且恰好是 Flash 扇区 4096 的一半；`0x05` 一次擦/写单位与之对齐 | `ns_dfu_ble.c:84`、`FLASH_SECTOR_SIZE 0x1000` |
| 16 包/块 | 2048/128 = 16 | — |

> 是否可以把块改成 4096 或 1024？**不行**（2048 是设备端硬编码缓冲）。是否可以把包改成 244（MTU 247）？**不行**：MTU 命令固定 131，且设备 CC/RC 逻辑依赖 128 分包假设；旧工具也固定 128。

### 6.3 块数与最后一包（本包实测）

| 镜像 | 总长 | 块数 | 最后一块 offset | 最后一块 len |
|---|---|---|---|---|
| APP1.bin | 47160 | 24 | 47104 (`0xB800`) | 56 |
| APP2.bin | 47496 | 24 | 47104 (`0xB800`) | 392 |
| ImageUpdate.bin | 16300 | 8 | 14336 (`0x3800`) | 1964 |

> 本包所有块长都是 4 的倍数（见第 10.3 节硬件 CRC 的非对齐注意事项）。

---

## 7. `dfu_setting.dat`（116B）结构 —— 已由 C 结构体确认

### 7.1 结构体定义（`ns_dfu_ble.h:52-66`）

```c
typedef struct {
    uint32_t start_address;
    uint32_t size;
    uint32_t crc;
    uint32_t version;
} Dfu_setting_bank_t;          // 16 B

typedef struct {
    uint32_t crc;               // 0x00  头部 CRC
    Dfu_setting_bank_t app1;    // 0x04
    Dfu_setting_bank_t app2;    // 0x14
    Dfu_setting_bank_t image_update; // 0x24
    uint8_t signature[64];      // 0x34  ECDSA P-256 原始 r||s
} Dfu_setting_t;                // 4 + 48 + 64 = 116 B ✔
```

### 7.2 逐字段表（本包实测值）

| 偏移 | 长度 | 字段 | 实测（hex） | 解释 |
|---|---|---|---|---|
| `0x00` | 4 | `crc` | `FD 33 A1 D8` | **u32 LE = `0xD8A133FD` = 其后 112 字节的 CRC-32/MPEG-2**（已实测） |
| `0x04` | 4 | app1.start | `00 40 00 01` | LE `0x01004000` |
| `0x08` | 4 | app1.size | `38 B8 00 00` | `47160` |
| `0x0C` | 4 | app1.crc | `38 98 9E F4` | LE `0xF49E9838` = APP1.bin 整包 CRC ✔ |
| `0x10` | 4 | app1.version | `02 00 00 00` | `2` |
| `0x14` | 4 | app2.start | `00 00 02 01` | `0x01020000` |
| `0x18` | 4 | app2.size | `88 B9 00 00` | `47496` |
| `0x1C` | 4 | app2.crc | `43 7F EC 53` | LE `0x53EC7F43` = APP2.bin 整包 CRC ✔ |
| `0x20` | 4 | app2.version | `02 00 00 00` | `2` |
| `0x24` | 4 | image_update.start | `00 C0 03 01` | `0x0103C000` |
| `0x28` | 4 | image_update.size | `AC 3F 00 00` | `16300` |
| `0x2C` | 4 | image_update.crc | `19 24 29 D6` | LE `0xD6292419` = ImageUpdate.bin 整包 CRC ✔ |
| `0x30` | 4 | image_update.version | `01 00 00 00` | `1` |
| `0x34` | 64 | signature | `6D 55 9A C0 … 74 6E 95 D6 97 6C 16 BF` | ECDSA P-256（r‖s，各 32B 大端） |

### 7.3 两个"CRC"的区分（回应任务里的疑问）

- 任务给出的"结尾 4 字节 `97 6C 16 BF`"**不是**整体 CRC，而是 **64B 签名块的最后 4 字节**。
- `dfu_setting.dat` 的**头部** 4B（`FD 33 A1 D8`）才是校验值：**u32 LE = `0xD8A133FD` = CRC-32/MPEG-2(bytes[4:116])**；设备在 `ns_dfu_ble.c:401` 用 `dfu_crc32(&dat.crc+4, 116-4)` 校验。
- 实测"前 112B 的 CRC"= `0xC7171336`（用 `dat[:112]` 算），与尾部 4B 不等 —— 所以"尾部 4B = 前 112B 的 CRC"这个假设**错误**；正确关系是"头部 4B = 其后 112B 的 CRC"。

### 7.4 签名语义（实测验证）

设备端（`ns_dfu_ble.c:405-418`）：

```c
uint8_t raw_data[48];                       // app1 + app2 + image_update 三个 16B 条目（0x04..0x33）
memcpy(raw_data, &m_dfu_setting.app1, 16);  // ...
sha256(raw_data, 48, digest);
ns_lib_ecc_ecdsa_verify(bootsetting.public_key, digest, 32, m_dfu_setting.signature);
```

即：**签名 = ECDSA-P256( SHA-256(0x04..0x33 共 48B) )**，签名格式为原始 `r||s`（64B）。

用 `utilities\dfu\keys\public_key.bin`（`AE 1C 41 A5 …`）实测：

| 项 | 值 |
|---|---|
| SHA-256(48B 镜像表) | `402abcf526ddcdc252716376a54b1ec55c27f2558b5e3f400bf017a2b5da86e8` |
| 验签结果 | **PASS**（对 48B 表）；对 112B body / 116B 全文验签均 FAIL |

> 因此"116B 里 4 段 24B/32B 签名块"的猜测**不成立**：是 **1 个 64B 签名**。可信度：高。

### 7.5 与 `config.txt` 对照

| config.txt 字段 | 值 | dat 中对应 | 一致 |
|---|---|---|---|
| `APP1_START_ADDRESS` | `0x01004000` | `0x04` | ✔ |
| `APP1_VERSION` | `2` | `0x10` | ✔ |
| `APP1_SIZE` | `0x0000B838` (47160) | `0x08` | ✔ |
| `APP2_START_ADDRESS` | `0x01020000` | `0x14` | ✔ |
| `APP2_VERSION` | `2` | `0x20` | ✔ |
| `APP2_SIZE` | `0x0000B988` (47496) | `0x18` | ✔ |
| `IMAGE_UPDATE_START_ADDRESS` | `0x0103C000` | `0x24` | ✔ |
| `IMAGE_UPDATE_VERSION` | `1` | `0x30` | ✔ |
| `IMAGE_UPDATE_SIZE` | `0x00003FAC` (16300) | `0x28` | ✔ |

---

## 8. 固件包格式

### 8.1 包内 5 个文件

| 文件 | 大小 | 作用 | 旧工具是否上传 |
|---|---|---|---|
| `config.txt` | 276 B | 9 个 `0x` 十六进制字段，供上位机解析 | 不上传（仅本地解析） |
| `dfu_setting.dat` | 116 B | 镜像表 + CRC + ECDSA 签名，经 `0x04`+RC 上传 | ✔ |
| `APP1.bin` | 47160 B | APP1 应用镜像；`selection=1` 时上传 | 视 selection |
| `APP2.bin` | 47496 B | APP2 应用镜像；`selection=2` 时上传 | 视 selection |
| `ImageUpdate.bin` | 16300 B | 小固件（单区升级器/恢复镜像） | ✘（旧工具无此路径） |

### 8.2 `config.txt` 原文与解析

```
APP1_START_ADDRESS : 0x01004000
APP1_VERSION : 0x00000002
APP1_SIZE : 0x0000b838
APP2_START_ADDRESS : 0x01020000
APP2_VERSION : 0x00000002
APP2_SIZE : 0x0000b988
IMAGE_UPDATE_START_ADDRESS : 0x0103c000
IMAGE_UPDATE_VERSION : 0x00000001
IMAGE_UPDATE_SIZE : 0x00003fac
```

解析代码 `file.js:182-247`：去掉空格、`\r`/`\n` 变逗号、按 `:` 取后半、`parseInt(num,16)`；键顺序硬编码为 `APP1_START_ADDRESS, APP1_VERSION, APP1_SIZE, APP2_START_ADDRESS, APP2_VERSION, APP2_SIZE, IMAGE_UPDATE_START_ADDRESS, IMAGE_UPDATE_VERSION, IMAGE_UPDATE_SIZE`（`file.js:201-211`）。

> 注意：解析器**不校验** 9 个字段是否存在/是否合法；缺字段会得到 `NaN` → `DataView.setUint32(NaN)` 抛异常。原生实现应先做严格校验（字段数、前缀、范围）。

### 8.3 生成方式（`NSUtil.exe`）

`utilities\dfu\GenerateUpdateImage.bat:20-30`：

```
NSUtil.exe pack otawithsigning ota ^
  --private_key keys\private_key.pem ^
  --app1_start_address 0x01004000 --app1_version 0x00000002 --app1_bin Image\APP1.bin ^
  --app2_start_address 0x01020000 --app2_version 0x00000002 --app2_bin Image\APP2.bin ^
  --image_update_start_address 0x0103C000 --image_update_version 0x00000001 --image_update_bin Image\ImageUpdate.bin
```
- `otawithsigning` → 生成带 ECDSA 签名的 `dfu_setting.dat`；`ota` → 不签名（会被本设备 `04 03` 拒绝）。
- 输出内容 = `config.txt` + `dfu_setting.dat` + 各 bin + `ImageUpdate.bin`，与 `JC187-250213a.zip` 完全一致。

### 8.4 `bootsetting.bin`（192B，不在 OTA 包里，但理解语义需要）

`masterboot` 工程里带 `bootsetting.bin`（192B），结构 = `NS_Bootsetting_t`（`ns_dfu_boot.h:64-72`）：

| 偏移 | 长度 | 字段 |
|---|---|---|
| `0x00` | 4 | `crc`（其后 188B 的 CRC-32/MPEG-2） |
| `0x04` | 4 | `master_boot_force_update`（1=强制串口升级；`0xFFFFFFFF`=否） |
| `0x08` | 40 | `app1`：start/size/crc/version/activation + `reserve[5]` |
| `0x30` | 40 | `app2`：同上 |
| `0x58` | 40 | `ImageUpdate`：同上 |
| `0x80` | 64 | `public_key[64]`（ECDSA P-256，用于校验 `dfu_setting.dat` 签名） |

`activation`：`1`=可启动，`0xFFFFFFFF`=不可（擦除态也是 0xFFFFFFFF）。设备升级后由 `0x07` 写这份数据。

---

## 9. 双 bank / ImageUpdate 语义

### 9.1 Flash 布局（`ns_dfu_boot.h:77-93`）

| 区域 | 起始 | 大小 | 说明 |
|---|---|---|---|
| MasterBoot | `0x01000000` | `0x2000` | 一级引导（选 bank、串口 DFU） |
| Bootsetting | `0x01002000` | `0x1000` | 192B 启动参数（CRC/版本/激活标志/公钥） |
| App data | `0x01003000` | `0x1000` | 应用数据 |
| APP1 | `0x01004000` | `0x1C000` (114688) | 应用 bank1 |
| APP2 | `0x01020000` | `0x1C000` (114688) | 应用 bank2 |
| ImageUpdate | `0x0103C000` | `0x4000` (16384) | 单区升级器/恢复小固件 |
| 合计 | — | 256 KB (`0x40000`) | — |

### 9.2 masterboot 启动流程（`masterboot\src\main.c:55-108`）

1. `bootsetting.crc` 有效 且 非 force_update：
   - 若 `app1.activation==YES && app1.start==APP1` 且 Flash 现算 CRC 与 `app1.crc` 相符 → 跳 APP1；
   - 否则若 `app2.activation==YES …` → 跳 APP2；
   - 否则若 `ImageUpdate.activation==YES …` → 跳 ImageUpdate；
   - 否则（全部未激活）→ 依次检查 app1/app2/ImageUpdate 的 CRC，跳第一个有效的；
2. 都不行 → 停在 masterboot（可走串口 DFU）。

> **关键语义：没有"bank 拷贝"步骤**。`0x07` 只是把 bootsetting 的 activation 指向目标 bank，重启后 masterboot **直接从目标 bank 启动**。所以双 bank 是"交替运行"式：运行 APP1 时写 APP2 → 激活 APP2；下次运行时写 APP1 → 激活 APP1。
>
> （任务里"后台双区/拷贝升级"是 Goodix 的说法；本方案不是拷贝式。）

### 9.3 为什么 `0x03` 要下发两个 app size

设备需要在新固件到达前决定**"写哪个 bank、写到哪个地址、是不是走 ImageUpdate 路径"**：
1. 由当前运行地址确定"另一个 bank"（APP1↔APP2）；
2. 两个新 size 用来判断：
   - 目标 bank 是否装得下（> `0x1C000` 时不能双 bank）；
   - `A2==0`（或 `A1==0`）表示"这个包没有该 app 镜像" → 走 ImageUpdate 路径；
   - `A1 > 0x1C000` 表示新包是"大固件" → 必须走单区路径（先刷 ImageUpdate 小固件再升级）；
3. `image_update_size/version` 用于 ImageUpdate 路径的**版本门禁**（`Viu > boot.ImageUpdate.version` 才允许）。
4. 客户端则用通知里的 `selection` 决定上传 `APP1.bin` 还是 `APP2.bin`。

### 9.4 ImageUpdate.bin 的作用（"小升大" / 恢复）

- 位于 `0x0103C000`（16KB），是一个**独立的、带 IUS 服务的最小固件**（`projects\n32wb03x_EVAL\dfu\image_update` 工程）。
- 编译为 `#ifdef IMAGE_UPDATE` 时，`ns_dfu_ble.c:188-193` 让 `0x03` 永远选 `selection=1`（写 APP1）→ 它可以在"APP1 正在被覆盖"的情况下安全执行（自己不在 APP1 区）。
- 触发条件：`boot.app1.size > 0x1C000`（当前应用已占满单区布局）或新包 `A1 > 0x1C000`。
- 流程：`0x03` → `selection=3` → 上传 `ImageUpdate.bin` → `0x06` → 必要时 `0x08` 跳入 ImageUpdate → 在该小固件里再次 `0x03`（此时 sel=1）→ 上传 `APP1.bin` 覆盖主应用。
- 旧 `gmDFU` 工具**完全不支持**这条路径（只认 `array[13]==1|2`，也不上传 `ImageUpdate.bin`）。

### 9.5 版本校验与风险

| 场景 | 设备是否校验版本 | 后果 |
|---|---|---|
| 双 bank 升级 APP1/APP2 | **不校验**（只看 size 与 CRC） | 允许降级、允许同版本重刷；版本门禁只能由手机端做 |
| ImageUpdate 路径 | 校验 `Viu > boot.ImageUpdate.version` | 版本不升则 `selection=4`（拒绝） |
| masterboot 启动 | 不校验版本，只校验 CRC | 激活哪个 bank 就启动哪个 |

旧工具的风险（`gmDFU.js:206-215` 只取 `array[13]`）：
- 丢弃了通知里 3 个版本号（`array[1..12]`）→ 无法提示"设备当前版本"、无法阻止降级、无法在"已是新版本"时跳过；
- 相同版本重复升级 = 白写一次 Flash（有寿命成本）；
- 降级到旧固件后若旧固件有 bug，现场无法察觉（没有版本记录）。

原生移植建议：解析 `array[1..12]` 得到设备当前 APP1/APP2/ImageUpdate 版本，与包内 `config.txt` 的版本比较；默认"仅允许升级到更高版本"，提供"强制降级"开关并提示风险。

---

## 10. CRC32 变体与实现

### 10.1 标准参数（结论）

| 参数 | 值 |
|---|---|
| 名称（reveng catalogue） | **CRC-32/MPEG-2**（check 值 `0x0376E6E7`） |
| poly | `0x04C11DB7` |
| init | `0xFFFFFFFF` |
| refin / refout | **false / false**（MSB-first，非反射） |
| xorout | `0x00000000` |
| 结果处理 | 取 32 位无符号（JS `>>> 0`） |

旧工具实现：`utils.js:33-78`（表 `0x00000000, 0x04C11DB7, 0x09823B6E, …`；`crc=0xFFFFFFFF`；`crc=(crc<<8)^TABLE[((crc>>24)^byte)&0xFF]`；`return crc>>>0`）。**不是** `java.util.zip.CRC32`（那是反射式 `0xEDB88320`，同一文件会得到 `0xCEE4AF79` 而不是 `0xF49E9838`）——Kotlin 里必须自己实现查表版（或 `CRC32` 手动反射后再反转，不推荐）。

### 10.2 与设备硬件 CRC 的等价性（已反推验证）

设备 `dfu_crc.c:60-106` 用 N32 硬件 CRC 单元：`CRC32CTRL=RESET`（init `0xFFFFFFFF`）后逐 32 位字写入（MSB-first）。对非 4 字节对齐的尾部，它先写一个"魔数"预置状态：

| len%4 | 预置值 | 随后写入的字 |
|---|---|---|
| 1 | `0x6AA59E9D` | `0x000000XX` |
| 2 | `0x9746CD0A` | `0x0000XXXX` |
| 3 | `0xCC6021D0` | `0x00XXXXXX` |

我用同一套 CRC-32/MPEG-2 算法模拟"硬件按 32 位字处理"验证：`crc(magic_bytes + 补零字节) == 0xFFFFFFFF`，因此**任意长度下硬件 CRC 与 CRC-32/MPEG-2 完全等价**（三种对齐情况全部 PASS）。

### 10.3 4 字节对齐的注意事项

- 设备对每块数据算 CRC 时走上述硬件路径；本包所有块长均为 4 的倍数（56/392/1964/2048 全部 %4==0），不触发魔数分支。
- 若将来打包出非 4 字节对齐的镜像/块，**Kotlin 侧直接按字节算标准 CRC-32/MPEG-2 即可**（等价，已验证），不要照搬魔数。

### 10.4 Kotlin 建议

```kotlin
// CRC-32/MPEG-2，MSB-first，init 0xFFFFFFFF，xorout 0
private val TABLE = IntArray(256) { i ->
    var c = i shl 24
    repeat(8) { c = if (c and 0x80000000.toInt() != 0) (c shl 1) xor 0x04C11DB7 else c shl 1 }
    c
}
fun crc32Mpeg2(data: ByteArray, off: Int = 0, len: Int = data.size): Long {
    var crc = 0xFFFFFFFFL
    for (i in off until off + len) {
        crc = ((crc shl 8) xor (TABLE[(((crc ushr 24) xor data[i].toLong()) and 0xFF).toInt()].toLong() and 0xFFFFFFFFL)) and 0xFFFFFFFFL
    }
    return crc
}
fun Int.toHex(): String = "%08X".format(this)
```

---

## 11. 基准测试向量（供 Kotlin 单元测试）

> 以下全部由 Python 按 CRC-32/MPEG-2（十进 10.1）复算，并用 `dfu_setting.dat` 内已存的整包 CRC 反向验证过（三条全部命中），可作为金标准。

### 11.1 CRC 向量

| 输入 | 长度 | 期望 CRC（hex） |
|---|---|---|
| `"123456789"`（ASCII） | 9 | `0x0376E6E7` |
| 空数组 | 0 | `0xFFFFFFFF` |
| `00` | 1 | `0x4E08BFB4` |
| `00` ×112 | 112 | `0x424A8227` |
| `00` ×2048 | 2048 | `0x86A2E870` |
| `FF` ×2048 | 2048 | `0x01745503` |
| `00..FF` 重复 8 次 | 2048 | `0x45412E64` |
| **APP1.bin 整包** | 47160 | `0xF49E9838` |
| APP1.bin 块0 | 2048 | `0x11C8AD43` |
| APP1.bin 块1 | 2048 | `0xE50EBE0F` |
| APP1.bin 块2 | 2048 | `0x3770A151` |
| APP1.bin 最后一块（off 47104） | 56 | `0x5F1AA59C` |
| **APP2.bin 整包** | 47496 | `0x53EC7F43` |
| APP2.bin 块0 | 2048 | `0xCC55CD61` |
| APP2.bin 块1 | 2048 | `0xFA442891` |
| APP2.bin 最后一块（off 47104） | 392 | `0x7C92F13A` |
| **ImageUpdate.bin 整包** | 16300 | `0xD6292419` |
| ImageUpdate.bin 块0 | 2048 | `0x75CFEC3C` |
| ImageUpdate.bin 最后一块（off 14336） | 1964 | `0x4798C61E` |
| `dfu_setting.dat[4:116]`（112B） | 112 | `0xD8A133FD` |
| `dfu_setting.dat` 全文 | 116 | `0xA6E7A583` |

附（可用于 fixture 完整性自检）：`APP1.bin` MD5 `3e79eabd888ea21ae8ff4296330e94b8`、`APP2.bin` `db5ff6696ac344926387d2c1e0352766`、`ImageUpdate.bin` `d1f3c823c937f4a0f9b5743eaad951a4`、`dfu_setting.dat` `28ebb17878defc9a2c64100598323159`。

### 11.2 完整帧向量

| 帧用途 | 十六进制 |
|---|---|
| CC `0x01`（旧版） | `01 00 06 00 18 00 03 03 E8` |
| CC `0x01`（新版建议值） | `01 00 06 00 09 00 03 03 E8` |
| CC `0x02` | `02 00 83` |
| CC `0x03`（旧工具实际） | `03 00 00 B8 38 00 00 00 01 00 00 00 00 00 00 00 00` |
| CC `0x03`（**建议发送的正确帧**） | `03 00 00 B8 38 00 00 B9 88 00 00 3F AC 00 00 00 01` |
| CC `0x04`（setting size=116） | `04 00 00 00 74` |
| CC `0x05` 块0（APP1，len 2048，crc 0x11C8AD43） | `05 00 00 00 00 00 00 08 00 11 C8 AD 43` |
| CC `0x05` 块1（offset 2048，crc 0xE50EBE0F） | `05 00 00 08 00 00 00 08 00 E5 0E BE 0F` |
| CC `0x05` APP1 末块（offset 0xB800，len 56，crc 0x5F1AA59C） | `05 00 00 B8 00 00 00 00 38 5F 1A A5 9C` |
| CC `0x05` APP2 块0（crc 0xCC55CD61） | `05 00 00 00 00 00 00 08 00 CC 55 CD 61` |
| CC `0x05` APP2 末块（offset 0xB800，len 392=0x188，crc 0x7C92F13A） | `05 00 00 B8 00 00 00 01 88 7C 92 F1 3A` |
| CC `0x06` | `06` |
| CC `0x07` | `07` |
| CC `0x08`（未用） | `08` |
| 通知 `0x03`（推演示例：v1=2,v2=2,viu=1,sel=1） | `03 00 00 00 02 00 00 00 02 00 00 00 01 01` |
| 通知 `0x05` 成功 | `05 00` |
| 通知 `0x04` 成功 | `04 00` |
| 通知 `0x06`/`0x07` 成功 | `06 00` / `07 00` |

> 说明：帧里 `offset/size/crc` 的字节序为**大端**（工具用 `DataView` 默认大端，设备用 `<<24|<<16|…` 解析，二者一致）。

### 11.3 `dfu_setting.dat` 可离线做的自检（建议放进 Kotlin 单测）

1. 文件长度必须 = 116；
2. `le32(0) == crc32Mpeg2(bytes[4..115])`（本包：`0xD8A133FD`）；
3. `le32(8) == config.APP1_SIZE`、`le32(0x18) == APP2_SIZE`、`le32(0x28) == IMAGE_UPDATE_SIZE`；
4. `le32(0x0C) == crc32Mpeg2(APP1.bin 全量)` 等；
5. （可选）用内置公钥验 ECDSA 签名，防止被篡改的包（公钥可硬编码；本包公钥见 7.4）。

---

## 12. Kotlin 原生移植要点清单

| 项 | 建议 |
|---|---|
| 连接/服务发现 | 连接后先找 `11110001-…` 服务；CC=带 notify+write 的特征，RC=只写特征；按属性判定，不要硬编码特征 UUID（兼容变体） |
| 通知订阅 | 必须写 CC 的 CCCD（`0x2902` = `01 00`）；未订阅成功就发命令会 20s 超时 |
| MTU | `requestMtu(131)`，`onMtuChanged` 后再发 `0x02`；断言 `mtu>=131`，否则中止 |
| 写类型 | RC 显式 `WRITE_TYPE_NO_RESPONSE`；CC `WRITE_TYPE_DEFAULT`（见 3.2，需实测确认） |
| GATT 串行化 | Android 同一时刻只允许一个 GATT 操作：用回调队列串行发 RC 包；不要像旧工具那样靠 sleep |
| 状态机 | 用 `expect(cmd, okValue)` + 超时（建议每步 10–20s；块完成可 5s）；收到通知按 `cmd` 分发 |
| 0x05 offset | 通知里没有 offset，主机本地累加（仅当 `err==0`）；建议额外校验"已发字节数 == 块数×2048"；
| 包完整性 | 开始前校验：5 个文件存在、config 9 字段、size 与 bin 一致、`dfu_setting` 头部 CRC、三个整包 CRC 与 bin 一致（**建议强制**） |
| 0x03 帧 | 发**正确** 16B（4 个字段都填），不要照抄旧工具的覆盖 bug |
| selection 处理 | 1→APP1、2→APP2、3→ImageUpdate（若不做该路径则明确报"需专用小固件升级"）、4→提示"已是最新/不需要升级" |
| 版本门禁 | 解析 `array[1..12]`，默认只升不降；提供强制降级开关 |
| 0x07 收尾 | 收到 `07 00` 后主动 `close`；若断链也判成功，重连后读版本确认 |
| 进度 | 不要用旧工具的"3% 步进"；用 `已发字节/总字节` 映射到 20%–90% 区间 |
| 失败恢复 | 任何一步失败 → 断开重连即可（未激活前设备仍从原 bank 启动，安全）；不要在原连接上重试 |
| 校验算法 | 自己实现 CRC-32/MPEG-2（见 10.4）；**禁用** `java.util.zip.CRC32` |
| 数据序 | CC 帧大端（`ByteBuffer.BIG_ENDIAN`）；`dfu_setting.dat` 字段小端（`LITTLE_ENDIAN`） |

---

## 13. 旧代码缺陷清单（带行号，移植时勿复制）

| # | 位置 | 问题 | 影响 |
|---|---|---|---|
| 1 | `gmDFU.js:557-560`（新版 `:650-653`） | `setUint32` 三次都写 offset 4 | 0x03 的 APP2_SIZE / IMAGE_UPDATE_SIZE / VERSION 丢失；ImageUpdate 路径不可用；大包路径异常（见 4.4/4.5） |
| 2 | `gmDFU.js:493-494` | 注释 "00 04 -> 5ms"/"00 18 -> 30ms" 与实际字节不符 | 误导移植（实际 min 7.5ms；新版 max 改 11.25ms） |
| 3 | `gmDFU.js:206-215` | 0x03 只取 `array[13]`，丢掉 3 个版本号 | 无版本显示/无降级保护/无法跳过同版本 |
| 4 | `gmDFU.js:273-282` | 超时只 toast，**不断链**、不清理状态 | 卡死；下次操作状态错乱 |
| 5 | `gmDFU.js:191-242` | 通知处理无长度校验（`array[13]`、`array[1]` 可能越界读） | 异常帧导致行为不可预期 |
| 6 | `gmDFU.js:553-586` | 未校验 `config_text` 字段（`NaN` 时 `setUint32` 抛异常） | 坏包直接崩 |
| 7 | `gmDFU.js:689-711` | 每包 35ms 串行等待 + 360ms 前置延迟 | 慢（约 25–40s/包） |
| 8 | `gmDFU.js:221-228` | 任何 `05 00` 通知都 `offset+=2048` | 重复/迟到通知会导致跳块（原生实现要用状态机去重） |
| 9 | `Bluetooth.js:697-753` | 未显式指定写类型 | 依赖 uni-app 黑盒行为；原生需显式指定 |
| 10 | `gmDFU.js:642-654` | `sendBinSelection` 非 1/2 时不发数据但流程继续检查 | 死等超时（现已由 `array[13]` 判定规避） |
| 11 | `gmDFU.js:553-586` | 用 `IMAGE_UPDATE_VERSION` 覆盖 APP2_SIZE 后 `new_app2_size=1` | 设备 `A2==0` 的 ImageUpdate 判定永远不成立 |

---

## 14. "未知待实测"清单

| # | 问题 | 当前推断（可信度） | 验证方法 |
|---|---|---|---|
| 1 | 实机固件是否为 `application` 构建（含 IUS）还是 `image_update` 构建 | application（高） | 抓 0x03 回复 `selection`；或读 bootsetting/固件版本 |
| 2 | 实机编译时 `OTA_ECC_ECDSA_SHA256_ENABLE` 是否为 1（只收签名包） | 1（中高，源码硬编码） | 用未签名包测试，看 `04 err` 是否=3 |
| 3 | 通知 `0x03` 的实际 14 字节内容与版本值 | 按 4.3 的布局（高） | 抓包/`adb logcat`（第 15 节） |
| 4 | 设备当前运行 bank（首次连接时 `selection` 是 1 还是 2） | 随机（取决于上次升级） | 读 0x03 回复 |
| 5 | 0x01 连接参数是否被手机接受（Android 各家策略不同） | 可能被拒（中） | 看 `01 status`；nRF Connect 看实际 interval |
| 6 | RC 无响应写在 Android 上是否需要显式 `WRITE_TYPE_NO_RESPONSE` | 需要（高） | 原生 demo 实测；抓 HCI 看 Write Command(0x52) |
| 7 | 每块 2048B 的实际耗时（Flash 擦写+回读 CRC） | 300–700 ms（中） | 抓包测 `05`→`05 00` 间隔 |
| 8 | RC 包间最小间隔（能否去掉 35ms） | 可压缩到 ~10ms（中） | 逐步压测；观察设备是否丢包/CRC 错 |
| 9 | 设备是否要求 `0x02`（设备侧 MTU 交换），还是手机 `requestMtu` 已足够 | 需要（高，否则无通知导致超时） | 跳过 0x02 试跑 |
| 10 | 0x07 后设备复位时间 | 1 s（高，源码） | 抓断开时间 |
| 11 | `ImageUpdate` 路径（0x08/selection=3）是否在用 | 旧工具不用；厂商另有工具（中） | 用 NSUtil 包 + NSAndroidUtil 测 |
| 12 | 旧包 `APP1_VERSION=APP2_VERSION=2` 是否与实机一致 | 包内为准（高） | 实机 0x03 回复版本对比 |
| 13 | 设备是否接受降级（无版本校验） | 接受（高，源码） | 用低版本包实测（有风险，需设备可刷回） |
| 14 | CC 特征最大长度 20 是否限制 0x03 请求（17B） | 不限制（高） | — |

---

## 15. 抓包 / 实测方案

### 15.1 方案 A：旧 APK + Android HCI Snoop Log（最完整）

- APK（旧工具，已在本机）：
  - `D:\GTproj\ota_APP\gt_tool187\unpackage\release\apk\gttool251105a.apk`（2025-11-05，27,635,417 B）← 任务提到的版本
  - 备选：`D:\gt_tool-20251010d\gt_tool\unpackage\release\apk\GTtool(186gn)_250314a.apk`、`…\GTtool_250213h.apk`
- adb：`C:\Users\Zhun\AppData\Local\Android\Sdk\platform-tools\adb.exe`（已确认存在）
- 步骤：
  1. 手机 → 开发者选项 → 打开 **"启用蓝牙 HCI 信息收集日志"**；
  2. 关闭再打开蓝牙（重启日志）；
  3. `adb install -r "…\gttool251105a.apk"`；连接设备，跑一次完整 OTA（记录起止时间）；
  4. 取日志：
     - Android 7–10：`adb pull /sdcard/btsnoop_hci.log`
     - Android 11+：`adb bugreport bugreport.zip`，解压取 `FS/data/misc/bluetooth/logs/btsnoop_hci.log`（或 root 后直接 pull）
  5. Wireshark 打开 `.log`：
     - 过滤 `btatt`（ATT 层）→ 右键任意包 "Follow → ATT"；
     - 关键 opcode：`btatt.opcode == 0x12`（Write Request/CC）、`0x52`（Write Command/RC）、`0x1b`（Handle Value Notification）；
     - 用 `btatt.value` 列导出 CSV，可直接与第 11.2 节帧表对照；
     - 同时可验证：MTU 交换（`bthci_cmd`/`btl2cap`）、连接参数（`bthci_evt`）。
- 需要重点确认的 5 件事：`0x03` 的 14B 回复、`0x04/0x05` 的 err 值、每块耗时、`0x07` 后断开时间、MTU/连接参数实际值。

### 15.2 方案 B：`adb logcat`（最省事，无需 HCI）

旧工具把每个 CC/RC 帧都 `console.log` 出来了（`gmDFU.js:194`、`Bluetooth.js:699`）：
```
adb logcat -v time | findstr /C:"gmDFU" /C:"gmDfu"
```
可直接看到 `[gmDFU dfuRecvData] 收到数据,length: 14 array: [...]`、`[CBlueTooth gmDfuSendCC] senddata: [...]`、`[CBlueTooth gmDfuSendRC] senddata: [...]`，足以还原全部帧与 `array[13]`。

### 15.3 方案 C：nRF Connect 手动复现（不用旧 APK）

1. 连接设备，找到服务 `11110001-1111-1111-1111-111111111111`；
2. 订阅 `11110003-…`（CC）的 Notify；
3. 按顺序对 CC 写（Write with response）：`01…`、`02 00 83`、`0x03`；
4. 读 `0x03` 的 14B 通知（hex 视图）；
5. 对 CC 写 `04 00 00 00 74`，再对 `11110002-…`（RC）用 **Write without response** 写 116B `dfu_setting.dat`；
6. 观察 `04 00`；再逐块 `0x05` + 16×128B；
7. 保存 log（nRF Connect 右上角 "Log" → 导出）。
- 注意：nRF Connect 的 MTU 请求设为 131；否则 116B 写不进去。

---

## 16. 检索记录（"官方文档"结论）

| 关键词 / 目标 | 结果 |
|---|---|
| `Goodix GR551x DFU protocol BLE 0x11110001` | 未检索到任何提到 `11110001` 的 Goodix 文档或开源实现 |
| `GR5xx DFU GATT CC RC` / `gr5xx_dfu_protocol` | 未检索到与 CC/RC 对应的 Goodix 资料 |
| `Goodix DFU 2048 chunk 128` | 未检索到；Goodix Fast DFU 是 UART/帧协议（`0x474F4F44`），非本协议 |
| `Goodix GR5xx 固件升级开发指南` | 检索到官方文档，但内容是另一套 DFU Master 协议（帧头 `0x474F4F44`、CRC16），**不适用** |
| `dfu_setting.dat` / `11110001` Nationstech | 未检索到公开文档；但本机 `D:\JC187_…` 工程内有完整设备端源码与打包工具（等效于官方规范） |
| N32WB03x DFU / NS IUS 公开文档 | 未检索到（厂商 SDK 随包提供，未公开） |

**结论**：本协议**没有公开可引用的官方文档**；本笔记所有协议行为均来自**设备端源码**（可信度：高）+ **真实固件包实测**（CRC/签名均已复算命中）。Goodix 相关链接仅用于说明"为什么不是 Goodix"，不应作为实现依据。

---

## 17. 参考链接与本地文件索引

### 17.1 外部链接（Goodix，仅作排除说明）

- [GR5xx 固件升级开发指南 V1.7](https://docs.goodix.com/zh/online/firmware_upgrade_bl)
- [汇顶 BLE 知识库 · DFU 应用介绍](https://goodix-ble-wiki.readthedocs.io/zh-cn/latest/%E5%BA%94%E7%94%A8%E7%AC%94%E8%AE%B0/%E8%93%9D%E7%89%99/DFU/DFU%E5%BA%94%E7%94%A8%E7%AC%94%E8%AE%B0.html)
- [GR551x Fast DFU Example Application（帧头 0x474F4F44）](https://www.goodix.com/en/docview/GR551x%20Fast%20DFU%20Example%20Application?objectId=90&objectType=document&version=223)
- [GR5xx DFU Development Application Note](https://www.goodix.com/en/docview/GR5xx%20DFU%20Development%20Application%20Note?objectId=206&objectType=document&version=533)

### 17.2 本地文件索引

| 文件 | 关键行 | 内容 |
|---|---|---|
| `D:\gt_tool-20251010d\gt_tool\common\js\gmDFU.js` | 191-242、285-451、488-586、591-772 | 通知分发、流程状态机、各命令组帧 |
| `…\common\js\utils.js` | 33-78 | CRC-32/MPEG-2 查表实现 |
| `…\common\js\Bluetooth.js` | 572-591、593-695、697-777 | 服务/特征发现、CC 订阅、CC/RC 写、MTU |
| `…\common\js\file.js` | 182-247、253-312 | `config.txt` 解析、二进制读取（含 CRC） |
| `D:\GTproj\ota_APP\gt_tool187\common\js\gmDFU.js`（新版 2025-11-05） | 583-588、613-616、646-680、730-813 | 0x01 的 max 改 `00 09`；0x03 bug 相同 |
| `…\ns_library\dfu\ns_dfu_ble.c` | 68-75、101-342、390-481 | 命令集、CC 处理、RC 聚合、校验、激活 |
| `…\ns_library\dfu\ns_dfu_ble.h` | 52-66 | `Dfu_setting_t` = 116B |
| `…\ns_library\dfu\ns_dfu_boot.h` | 54-93 | `NS_Bootsetting_t`、Flash 布局、激活常量 |
| `…\ns_library\dfu\ns_dfu_boot.c` | 60-96 | 跳转、强制串口升级 |
| `…\dfu\masterboot\src\main.c` | 55-108 | 启动选 bank 逻辑 |
| `…\dfu\common\dfu_crc.c` | 60-106 | 硬件 CRC32 + 对齐魔数 |
| `…\dfu\app_ota\inc\app_profile\app_ns_ius.h` | 49-63 | 服务/特征 UUID 宏、属性索引 |
| `…\dfu\app_ota\src\app_profile\app_ns_ius.c` | 70-81、93-155 | ATT 表（CC/RC 属性、长度）、CC 通知发送 |
| `…\middlewares\…\ble\ns_ble.c` | 666-704、741-753 | 连接参数校验、MTU 交换 |
| `…\middlewares\…\ble\ns_ble_task.c` | 142-145、1053-1056 | `0x01/0x02` 结果通知 |
| `…\utilities\dfu\GenerateUpdateImage.bat` | 20-30 | `NSUtil pack otawithsigning` 打包命令 |
| `…\utilities\dfu\keys\public_key.bin` | — | 64B ECDSA P-256 公钥（验签用） |
| `D:\GTproj\ota_APP\gt_tool187\JC187-250213a.zip` | — | 真实固件包（= 工程内 `ota_dual_bank.zip`，81555B） |

---

## 附：一句话给实现者

> 这是 **Nationstech N32WB03x 的双 bank OTA**：CC 发命令（大端）、RC 送数据（无响应写，128B/包）、`dfu_setting.dat` 提供镜像表 + ECDSA 签名，设备按 `0x03` 返回的 `selection` 让你写"非运行的那个 bank"，`0x07` 激活后 1s 重启。CRC 用 **CRC-32/MPEG-2**。旧工具能用，但 0x03 有字段覆盖 bug、忽略版本、无失败重试 —— 原生实现请按本笔记第 12/13 节重写，不要逐行翻译旧 JS。
