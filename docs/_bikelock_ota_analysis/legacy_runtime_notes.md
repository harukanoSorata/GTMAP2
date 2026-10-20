# 旧版 Uniapp 蓝牙 OTA 工具 —— 运行时行为级剖析笔记

> 用途：作为 GTMAP2「BLE OTA（DFU）移植」架构文档/代码评审的事实底稿。
> 分析对象（下称 **L / 目标版本**）：`D:\gt_tool-20251010d\gt_tool`（只读，全程未修改）。
> 唯一写入文件：本笔记（`docs\_bikelock_ota_analysis\legacy_runtime_notes.md`）。
> 作者：legacy-runtime-analyst（task-1）；Lead 提供的背景断言已逐条复核，出入见 §4.5。
> 方法：逐文件通读 + 精确行号 grep + `git diff --no-index` 跨代逐字节 diff；行号一律为**当前文件的物理行号**（源码为 CRLF，行号即编辑器行号）。

---

## 0. 证据缩写、结论速览

### 0.1 证据缩写（全文通用）

| 缩写 | 绝对路径 | 代际 | 关键文件 mtime |
|---|---|---|---|
| **L** | `D:\gt_tool-20251010d\gt_tool` | **目标版本（本文主角）** | `common/js/gmDFU.js` 2025-10-09 17:32 |
| **G0** | `D:\gt_tool-20251010d\gt_tool\旧版源代码` | 最早快照（只有 `common/js`） | `gmDFU.js` 2025-02-13 22:29 |
| **G2** | `C:\Users\Zhun\AppData\Local\Temp\gt_tool_251104E`（`D:\GTproj\ota_APP\gt_tool\gt_tool251104E.zip` 解压，只读参考） | 2025-11-04 包 | `gmDFU.js` 2025-11-04 14:45 |
| **G3** | `D:\GTproj\ota_APP\gt_tool187` | 2025-11-05（**实际最新内容**，详见 §6） | `gmDFU.js` 2025-11-05 10:16 |
| **G3'** | `D:\GTproj\ota_APP\gt_tool` | G3 同代副本（部分文件 2025-11-26） | 同上 |
| **W** | `D:\gt_tool-20251010d\gt_tool\unpackage\cache\wgt\__UNI__35CBC34` | L 的构建产物（默认固件资产真身） | — |

> 注：`G0` 就在 `L` 目录内（`L\旧版源代码\`），`G2` 的 zip 里也带同一份 `旧版源代码\`，可交叉校验（见 §6）。

### 0.2 结论速览（TL;DR，12 条）

1. **整条 DFU 是「8 步递归回调状态机」，不是可 await 的 Promise 链**：`checkDfuRecv`（100ms 轮询）验到设备通知后直接调 `dfuPress(cmd)`，下一步在 `dfuPress` 里继续；没有任何 `Promise` / 完成事件能等到「升级结束」。UI 只能轮询 `upProgress`（`pages/index/index.vue:197-213`）。→ 移植时最大的结构性陷阱。
2. **DFU 协议参数在三代工具中完全冻结**（`0x01`~`0x07` 帧、2048 分块、128B 分包、360/500/1200/2500ms），官方后续唯一实质时序改动是 **GAP max conn interval `0x18`(30ms) → `0x09`(11.25ms)**（`L:494` vs `G2:585`）。这是「时序敏感」的最强证据。
3. **`devInit` 的 `return resolve(res)` 是「必须存在的崩溃」**：`gmDFU.js:189` 引用未定义符号 → `devInit` 的 Promise reject → `index.vue:626` 的 `await` 抛异常 → `index.vue:627` 的 `this.gmDfu.startDfu()` **永远不执行**；而 `gmDFU.js:188` 已经先启动过一次。即：**靠 ReferenceError 截断才没有双启动**（详见 §4.2、§5.1）。
4. **「大端 DataView」不是 BUG 而是协议事实**：设备端按大端解析（`0x05` 的 len 若按小端解释会变成 `0x08000000`，流程必挂；旧工具实机可跑 ⇒ 设备端=大端）。移植必须复刻大端，**不要"修正"成小端**。
5. **`0x03` 固件信息帧的字段覆盖是"恰好能跑"**：`gmDFU.js:558-560` 后三次 `setUint32` 都写 offset 4，最终帧 = `APP1_SIZE(4B BE)` + `00000002` + `00000000` + `00000000`；设备只用 `APP1_SIZE` 和回包 `array[13]`（模式 1/2），其余字段是垃圾但被忽略。
6. **真 CRC 是 CRC-32/MPEG-2（非反射、poly 0x04C11DB7、init 0xFFFFFFFF、无最终异或）**，不是 zlib/`java.util.zip.CRC32`（`utils.js:33-78`）。用 Java 标准 CRC32 会整块校验失败。
7. **鉴权 HOTP 是"自造实现"**：HMAC-SHA1 的 message/key 都是**十进制数字符串**（`val.join('')` / `key.join('')`，`getKey.js:69`），固定 16B key（`getKey.js:63-65`），8B 时间戳用 `time/0xffffffff` 与 `time & 0xffffffff` 拆分（`getKey.js:14-18`），动态截断后 `%10^6`（`getKey.js:116-125`）。标准 TOTP/HOTP 实现会 100% 失败。
8. **`sendKey` 实际上不鉴权**：`CarDev.js:245-248` 两个分支都 `resolve(true)`；且 `CarDev.js:256-258` 的 `setTimeout(200)` 抢在 50ms×60 轮询之前无条件成功。设备拒绝鉴权时流程照样往下走，症状会表现为「后续查询/DFU 全无响应」。
9. **两次服务发现各有「找不到就永不 resolve」的死分支**：NUS 1521（`Bluetooth.js:361-369`）与 DFU `11110001`（`Bluetooth.js:608-617`）；且后者的空服务分支里还引用了未定义变量 `err`（`Bluetooth.js:604`），会抛 ReferenceError。
10. **版本查询函数名/命令/字段三者错位**：`getBleVer` 发 `0xa3`（`CarDev.js:305-311`，回包写 `hostPackVer`），`getHostVer` 发 `0xaa`（`CarDev.js:312-318`，回包写 `blePackVer`）；而 `0xaa` 分支把 `queryCmd` 写到了 `devList[i].queryCmd` 而不是 `bleInfo.queryCmd`（`CarDev.js:97`），导致 `getHostVer` 永远 3s 超时。UI 的 `dfuMode` 判据读的却是 `blePackVer`（`index.vue:403`），而连接后只调了 `getBleVer`（`index.vue:559`）→ **`dfuMode` 恒为 0，且只用于打日志**（`index.vue:422`）。
11. **帧格式速查**（全部大端、无长度字段，靠首字节 cmd 区分）：
    - 鉴权 `05 00 01 | 8B time(BE) | 4B HOTP(BE) | 0a`（16B，`getKey.js:36-41`）
    - 查询 `05 00 <cmd> 01 01 00 00 0a`（8B，`CarDev.js:332`）
    - DFU CC：`01`=9B GAP、`02`=3B MTU、`03`=17B 固件信息、`04`=5B 签名文件大小、`05`=13B 块头、`06`/`07`=1B（`gmDFU.js` 各 `data` 定义）
    - DFU 通知：`<cmd> <val>`，成功一律 `val==0`；`0x03` 额外用 `array[13]` 表达 1=APP1 / 2=APP2。
12. **默认固件包不在源码树里**：`L\static\` 只有 `logo.png`；真正的默认固件在构建产物 `W\static\file\` 下（`APP1.bin` 53116B / `APP2.bin` 53428B / `ImageUpdate.bin` 14964B / `dfu_setting.dat` 116B / `config.txt` 276B），清单与 SHA-256 前缀见 §6.5。

---

## 1. 端到端调用链时序图

### 1.1 角色与文件分工

| 层 | 文件 | 职责 |
|---|---|---|
| UI / 流程编排 | `pages/index/index.vue` | 扫描、选择设备、连接、鉴权、版本查询、选包、启动 DFU、进度环 |
| 业务设备层 | `common/js/CarDev.js` | NUS(0x1521) 连接、`sendKey` 鉴权、`getDevInfo`(0x10/0xa3/0xaa)、`recvData` 解帧 |
| GATT 适配层 | `common/js/Bluetooth.js` | 适配器、扫描、连接、服务/特征发现、notify 订阅、CC/RC 写、MTU |
| DFU 状态机 | `common/js/gmDFU.js` | 8 步状态机、分包、CRC、延时、超时、固件包解析 |
| 固件包 IO | `common/js/file.js` | zip 解压、`config.txt` 解析、二进制读 |
| 安全/工具 | `common/js/getKey.js` / `utils.js` | HOTP 鉴权帧 / CRC32 |

### 1.2 宏时序（扫描 → 连接 → 鉴权 → 版本 → 选包 → DFU）

```
 手机 (Uniapp/plus)                                    设备 DEV-xxxx (NUS 0x1521 + DFU 11110001)
 ================== 阶段 A：扫描（用户点"搜索设备"） ==================
[ui] startFindDev()                                        index.vue:481
  ├ uni.closeBluetoothAdapter() / openBluetoothAdapter()    index.vue:486-487
  ├ uni.startBluetoothDevicesDiscovery({                    index.vue:488-491
  │    services:['1521'], allowDuplicatesKey:true })             ↑ 注意：没有传 interval 参数
  ├ setInterval(120ms): 每条记录 status-=1，status>0 才保留    index.vue:493-503
  └ uni.onBluetoothDeviceFound:                              index.vue:504
       name.startsWith('DEV-') 且 首次发现时 RSSI>=-70         index.vue:509,515
       → devList.push({status:40})  // 40 ticks ×120ms ≈ 4.8s 存活期  index.vue:516

 ================== 阶段 B：连接（点选设备） ==================
[ui] chooseDev(i) → CCarDev.connect(deviceId)                index.vue:544-553
[dev] createBLEConnection({timeout:3500})                    Bluetooth.js:269-271
  ├ +500ms  getBLEDeviceServices(找 uuid.slice(4,8)=='1521') Bluetooth.js:347,362,379
  │          (errCode==1021 空服务 → 最多重试 5 次)            Bluetooth.js:275-298
  ├ +100ms  getBLEDeviceCharacteristics → notify/write 特征   Bluetooth.js:386,403-409
  ├ +100ms  notifyBLECharacteristicValueChange(notify 特征)   Bluetooth.js:450,411
  └ +1000ms connect() resolve                                 CarDev.js:208-213

 ================== 阶段 C：鉴权 ==================
[ui] await CCarDev.sendKey(deviceId)                         index.vue:555
[dev] sendKey: getKeyArray(6) → 16B 帧 → sendData(延迟20ms)    CarDev.js:238-239 / Bluetooth.js:514
      帧：05 00 01 | 8B time(BE) | 4B HOTP(BE) | 0a
      等待：setInterval(50ms) 看 bleInfo.queryCmd==0x01，最多 60 次(3s)  CarDev.js:242-255
      实际：setTimeout(200ms) 无条件 resolve(true) 先到先赢         CarDev.js:256-258  ⚠ 见 §4.1-B3

 ================== 阶段 D：版本查询 ==================
[ui] await CCarDev.getBleVer(deviceId)  → getDevInfo(0xa3)    index.vue:559 / CarDev.js:305-311,319
      帧：05 00 a3 01 01 00 00 0a
      等待：setInterval(50ms) 看 queryCmd==0xa3，最多 60 次(3s)   CarDev.js:337-347
      回包：case 0xa3 写 hostPackVer；随后 listenDecInfo 计算 dfuMode（死逻辑）index.vue:400-424

 ================== 阶段 E：选包（用户点"选择固件包"） ==================
[ui] importZipPackage() → gmDFU.importCustomPackage()         index.vue:577-580 / gmDFU.js:813
  选择(zip) → 复制到 _doc/dfu_import_<ts>.zip → 解压 _doc/dfu_file
  → 解析 5 个文件：config.txt(hex) / dfu_setting.dat(116B) /
    APP1.bin / APP2.bin / ImageUpdate.bin                     gmDFU.js:1003-1103
  → customPackageReady=true, customPackagePath='_doc/dfu_file'

 ================== 阶段 F：启动 DFU（用户点"开始升级"） ==================
[ui] startDfu(): dfuing=true; 状态清零                          index.vue:600-611
  └ analyze()：再解析一次固件包                                  index.vue:615-620
      → await gmDfu.devInit(CCarDev.blueTooth, 50)             index.vue:626
            ├ setDfuParent / setGmDfuRecvDataCallback          gmDFU.js:178-179
            ├ 状态清零                                          gmDFU.js:182-186
            ├ that.startDfu()  ← 第 1 次（也是唯一真正生效的一次）gmDFU.js:188
            └ return resolve(res) ← ReferenceError！             gmDFU.js:189
      → this.gmDfu.startDfu()  ← 第 2 次，被上一行的异常截断，永不执行 index.vue:627
```

### 1.3 DFU 阶段 8 步时序（含全部延时与轮询）

`gmDFU.startDfu()` 内部（`gmDFU.js:456-483`）：

```
startDfu()
  ├ reset: dfuCcCmd/Val/sendBinOffset/sendBinSelection/upProgress = 0     gmDFU:460-464
  ├ await gmDfuGetBLEDeviceServices()                                     gmDFU:473
  │    ├ (+500ms) getBLEDeviceServices，找 uuid.slice(0,8)=='11110001'    Bluetooth:596,609
  │    ├ (+200ms) getBLEDeviceCharacteristics → 选 CC(notify&&write)/RC(write&&!notify)  Bluetooth:632,645-655
  │    ├ (+200ms) notifyBLECharacteristicValueChange(CC)                  Bluetooth:675,680
  │    └ (+200ms) resolve(ret)                                            Bluetooth:613-615
  ├ if(!ret) closeConnect(); return                                        gmDFU:474-478
  └ setTimeout(2500ms) → dfuPress(0)                                       gmDFU:480-482
```

**每一步的实际时序（L 版本，实测语义而非注释）**：

```
dfuPress(0)                          dfuPress(1)                     ...
  |                                    |
  |-- CC 0x01 (9B) --------------->    |-- setBLEMTU(131) --> +1000ms --> CC 0x02 (3B) -->
  |   +25ms 后 Promise resolve         |   +25ms 后 resolve
  |-- checkDfuRecv(1,0) 每100ms轮询    |-- checkDfuRecv(2,0) 每100ms轮询
  |<-- notif 01 00 -----------------   |<-- notif 02 00 ----------------
  |-- dfuPress(1) (case 1) --------->  |-- dfuPress(2) (case 2) ------->

dfuPress(2)                          dfuPress(3)
  |-- CC 0x03 (17B) --------------->   |-- CC 0x04 (5B) -------------->
  |   +25ms                           |   +25ms 且【立即】resolve(true)   ⚠ 不看结果
  |-- checkDfuRecv(3,0)               |-- +500ms --> RC(116B) +35ms
  |<-- notif 03 ?? 00 ?? ... ??       |-- checkDfuRecv(4,0)
  |    array[13]=1|2 → val=0          |<-- notif 04 00 ----------------
  |    sendBinSelection=array[13]     |-- dfuPress(4) (case 4) ------->

dfuPress(4) / dfuPress(5)  ← 块循环（每块 ≤2048B）
  |-- CC 0x05 (13B: offset BE | len BE | crc BE)
  |   +25ms resolve
  |-- +360ms --> RC 第1包(128B) +35ms --> RC 第2包 ... 共 ceil(len/128) 包
  |                                               （每包 write 成功后再等 35ms）
  |-- checkDfuRecv(5,0) 与 RC 发送并发轮询
  |<-- notif 05 00 → sendBinOffset += 2048
  |-- dfuPress(5): offset < app_size ? 下一块 : dfuValidateBin()
  |
dfuPress(5) 的 else 分支 → dfuValidateBin()
  |-- +1200ms --> CC 0x06 (1B) --> +25ms
  |-- checkDfuRecv(6,0) → notif 06 00 → dfuPress(6)
dfuPress(6) → dfuActivateBin()
  |-- +1200ms --> CC 0x07 (1B) --> +25ms
  |-- checkDfuRecv(7,0) → notif 07 00 → dfuPress(7)
dfuPress(7) → upProgress=100; closeConnect(); （完成 toast 被 SUPPRESS 屏蔽）gmDFU:438-447
```

### 1.4 时间预算（用于判断"是不是慢了/被设备踢了"）

| 段 | 计算 | 量级 |
|---|---|---|
| 单块（2048B） | CC 25ms + 360ms + 16 包 ×（BLE 写响应 ≈ 1 个连接间隔 + 35ms 节流 ≈ 65~95ms） + 设备 ack ≤100ms 轮询粒度 | **≈ 1.6 ~ 2.0 s** |
| APP1（53116B = 25×2048 + 1916，共 26 块） | 26 × ≈1.6~2.0s | **≈ 42 ~ 52 s** |
| APP2（53428B = 26 块） | 同上 | **≈ 42 ~ 52 s** |
| 固定开销 | 2500 + 1000 + 500 + 1200 + 1200 + 8×25 | ≈ 6.6 s |
| 合计（单镜像） | — | **≈ 50 ~ 60 s**；GAP 改 11.25ms 后（G2/G3）可降 25~35% |

> 说明：单包耗时主要由「有响应写」的连接间隔 + 35ms 节流决定，故 GAP max 从 30ms 降到 11.25ms 对总量影响显著 —— 这正是官方后来唯一改它的原因（§3.2、§6）。

---

## 2. DFU 状态机（dfuPress(0..7)）

### 2.1 状态转移图

```
                    startDfu() 订阅CC成功 + 2500ms
                                 |
                                 v
   +------------------------> [0] set_gap   --CC 01-->  期望 notif 01 00
   |                             |                          |
   |                             v                          v
   |                          [1] set_mtu  --CC 02-->  期望 notif 02 00
   |                             |                          |
   |                             v                          v
   |                          [2] set_config --CC 03--> 期望 notif 03 ***（array[13]∈{1,2}）
   |                             |                          |
   |                             v                          v
   |                          [3] set_dfuset --CC 04--> 期望 notif 04 00（+500ms 后 RC 116B）
   |                             |                          |
   |                             v                          v
   |                          [4] send_bin(首块) --CC 05--> 期望 notif 05 00（offset+=2048）
   |                             |                          |
   |                             v                          v
   |                          [5] send_bin(续块/收尾) <-------+
   |                             | offset<app_size → 回 [5]
   |                             | offset>=app_size → 0x06（+1200ms）
   |                             v                          v
   |                          [6] validate --CC 06--> 期望 notif 06 00
   |                             |                          |
   |                             v                          v
   |                          [7] activate --CC 07--> 期望 notif 07 00
   |                             |                          |
   |                             v                          v
   |                          [8] 收尾：closeConnect + upProgress=100   （press 7 即收尾）
   |
   +-- 任一步 notif val!=0 → closeConnect + 失败文案（但**不会**中止已排队的定时器）
   +-- 任一步 20s 无 notif → 只弹"超时" toast，**不 closeConnect**（gmDFU:273-282）
```

> 注意编号：`dfu_press` 表里 `start:0 … activate_pack:7`（`gmDFU.js:117-126`），而 `dfuPress(press)` 的 case 0..7 与之一一对应；`checkDfuRecv(cmd, val)` 收到 cmd 后调 `dfuPress(cmd)`，即「设备 ack 的 cmd N → 执行第 N 步」，所以 case N 发的是「第 N 步命令」而不是第 N+1 步。

### 2.2 状态机表（逐 press）

| press | 触发（上一动作 + 设备通知） | 发送 | 帧字节（大端） | 发送前置延时 | 期望通知 | 状态变量变化 | 失败/超时动作 |
|---|---|---|---|---|---|---|---|
| **0** | `startDfu()` 订阅 + **2500ms**（`gmDFU:480-482`） | CC `0x01` GAP，9B（`gmDFU:491-497,505`） | `01 00 06 00 18 00 03 03 e8`（min 7.5ms / max 30ms / latency 3 / timeout 10s） | 2500（订阅回调 resolve 后） | `01 00` | `upProgress=5`（`gmDFU:296`） | 失败：`closeConnect`+文案（`gmDFU:300-308`）；超时：toast |
| **1** | notif `01 00` → `dfuPress(1)`（`gmDFU:257`） | `setBLEMTU(131)` 然后 CC `0x02`，3B（`gmDFU:521-544`） | `02 00 83`（=131） | MTU 成功后 **1000ms**（`gmDFU:535-544`） | `02 00` | `upProgress=8` | MTU `errCode!=0`→false；CC 失败→false |
| **2** | notif `02 00` | CC `0x03` 固件信息，17B（`gmDFU:555-584`） | `03` + `APP1_SIZE(4B BE)` + `00000002` + `00000000` + `00000000` ⚠（`gmDFU:557-560`，见 §4.2-B2） | 无 | `03 <mode…>` 且 `array[13]∈{1,2}`（`gmDFU:208-213`） | `upProgress=12`；`sendBinSelection = array[13]`（1=APP1 / 2=APP2） | `array[13]` 非 1/2 → `dfuCcVal=1` → 立即失败并断开 |
| **3** | notif `03 00` | CC `0x04`（5B）+ 500ms 后 RC `dfu_setting.dat`（116B）（`gmDFU:591-627`） | `04` + `size(4B BE)`=`04 00 00 00 74` | CC 后 **500ms** 再发 RC（`gmDFU:616-624`） | `04 00` | `upProgress=15`；本步 CC **无论成败都 resolve(true)**（`gmDFU:610-614`） | CC 失败只打日志；RC 失败只打日志（流程继续） |
| **4** | notif `04 00` | 首块：CC `0x05`（13B）+ 360ms 后 RC ×ceil(len/128)（`gmDFU:632-714`） | `05` + `offset(4B BE)` + `len(4B BE)` + `crc32(4B BE)` | CC 后 **360ms** 再发 RC（`gmDFU:686`） | `05 00` | `upProgress=20`；`sendBinOffset += 2048`（**由通知里执行**，`gmDFU:221-228`） | CC 失败→resolve(false)+断开；RC 包失败→`i=9999` 跳出并 toast（但不 reject） |
| **5** | notif `05 00` | `offset < app_size` → 下一块 CC `0x05`；否则 `0x06` 验证（`gmDFU:380-419`） | 同 step4 / `06` | 每块 CC 后 360ms；验证前 **1200ms**（`gmDFU:733`） | `05 00` 或 `06 00` | `upProgress += 3`（封顶 <90）；收尾时 `=90`；`sendBinOffset` 由 notif 推进 | 同上 |
| **6** | notif `06 00` | CC `0x07`（1B）`dfuActivateBin`（`gmDFU:748-772`） | `07` | **1200ms**（`gmDFU:762`） | `07 00` | `upProgress=95` | 失败→closeConnect+文案 |
| **7** | notif `07 00` | 无（收尾） | — | — | — | `upProgress=100`；`closeConnect()`；完成 toast（被 `SUPPRESS_NATIVE_LOADING_TOAST=true` 屏蔽，`gmDFU:83-87`） | — |

### 2.3 通知解析语义（`dfuRecvData`，`gmDFU.js:191-242`）

| 通知首字节 | 处理 | 写入的状态 |
|---|---|---|
| `0x01` | `dfuCcCmd=1; dfuCcVal=array[1]` | 等待方 `checkDfuRecv(1,0)` |
| `0x02` | 同上 → 2 | — |
| `0x03` | `dfuCcCmd=3`；`array[13]==1\|\|2` → `dfuCcVal=0; sendBinSelection=array[13]`；否则 `dfuCcVal=1` | 选择升级镜像 |
| `0x04` | `dfuCcCmd=4; dfuCcVal=array[1]` | — |
| `0x05` | 若 `array[1]==0` → `sendBinOffset += 2048`；`dfuCcCmd=5; dfuCcVal=array[1]` | **偏移推进在通知处理里，主机不自己加** |
| `0x06` / `0x07` | `dfuCcCmd=6/7; dfuCcVal=array[1]` | — |
| 其他 | 忽略 | — |

### 2.4 超时/错误处理矩阵

| 场景 | 代码位置 | 实际行为 | 后果 |
|---|---|---|---|
| 任一步 20s 内无通知 | `gmDFU:273-282`（200×100ms） | 只 `uni.showToast(超时)` + `console.log`，`clearInterval` | **连接不断开、流程不恢复**；UI 永远卡在"升级进行中" |
| 通知 val != 期望 | `gmDFU:259-266` | `closeConnect()` + toast，清 cmd/val | 流程静默中止（无 reject） |
| CC/RC 写失败 | `Bluetooth.js:717-721/746-750` | `closeConnect()` + `resolve(false)` | 上层多数情况只打日志（step3/step4 的 RC 失败甚至继续） |
| 订阅失败 | `gmDFU:474-478`；`Bluetooth.js:601-606` | `closeConnect()` + `return`（startDfu 不 reject） | 调用方无法感知 |
| 服务不存在（DFU/NUS） | `Bluetooth.js:608-617` / `361-369` | **Promise 永不 resolve** | 整个流程悬挂（startDfu 的 await 永远不返回） |
| 设备断开 | `index.vue:383-399` → `handleDisconnect` | 清 UI 状态，但**不停任何 interval/timeout**（`index.vue:464-480`） | 残留定时器可能在断开后继续 `writeBLECharacteristicValue` |

---

## 3. 隐式时序假设清单（哪些必需 / 哪些可压缩）

> 判定口径：
> **P=协议必需**（少一个就可能被设备拒绝/写坏，且没有任何 ack 能证明设备已准备好）；
> **E=平台兜底**（老 Android/uni-app 的"服务发现还没就绪"，原生可用回调替代）；
> **L=逻辑/交互装饰**（不影响正确性，可压/可删）；
> **S=敏感项**（有官方后续改动或跨代 diff 作为证据）。

| # | 延时/节奏 | 值 | 位置 | 作用（我的推断依据） | 分类 | 可否压缩 |
|---|---|---|---|---|---|---|
| 1 | DFU 服务订阅完成 → `dfuPress(0)` | **2500ms** | `gmDFU:480-482`（G2:(571-573)、G3 同） | 让设备从 NUS 业务态切到 DFU 服务就绪；**三代从未改过** | **P/S** | 不建议 <1500ms；无 ack 可替代 |
| 2 | `setBLEMTU(131)` 完成 → 发 CC `0x02` | **1000ms** | `gmDFU:531-544` | Android `setBLEMTU` 回调可能在 `onMtuChanged` 前返回；等协议栈真正生效 | **E/S** | 可到 300~500ms（需实测），但**不能删** |
| 3 | CC `0x02`(MTU) → CC `0x03` | 靠 ack（≤20s 轮询） | `gmDFU:329-344` | 等设备确认 MTU | P | 不可压（事件驱动可去掉 100ms 粒度） |
| 4 | CC `0x04`(签名文件大小) → RC(116B) | **500ms** | `gmDFU:616-624` | 给设备准备接收 116B 缓冲/擦页的时间 | **P/S** | 不建议压；<300ms 有失败风险 |
| 5 | 每块 CC `0x05` → 第 1 个 RC 包 | **360ms** | `gmDFU:686-711` | 等设备按 offset/len 擦除/准备 2048B 缓冲（块级握手的一部分） | **P/S** | **不可压**（实测敏感；三代未改） |
| 6 | 每个 RC 128B 包写成功 → 下一包 | **35ms** | `Bluetooth.js:740-745` | 节流：设备端 SPI Flash 页写 + 协议栈缓冲；**128B 与 35ms 是一对** | **P/S** | 可试 20~25ms；<15ms 掉包 |
| 7 | RC 单包载荷 | **128B** | `gmDFU:689-694` | 与 MTU 131（payload=128）严格对齐；2048/128=16 整包 | **P/S** | 不可改（除非设备端协议同步改） |
| 8 | 最后一块 RC → CC `0x06` 验证 | **1200ms** | `gmDFU:733-741` | 等最后一次 Flash 写完成 + 设备自校验准备 | **P/S** | 不可压 |
| 9 | 验证 ack → CC `0x07` 激活 | **1200ms** | `gmDFU:762-770` | 等校验/切换 bank 的时间窗 | **P/S** | 不可压 |
| 10 | `checkDfuRecv` 轮询 | **100ms × 200 = 20s** | `gmDFU:246,273,115` | 检测粒度；决定每步额外 0~100ms 延迟 | L | 事件驱动可替代（但要保留 20s 超时语义） |
| 11 | CC 写成功 → Promise resolve | **25ms** | `Bluetooth.js:711-716` | 两次 CC 写之间的最小间隔（每步都吃一次） | L/E | 可删（写响应本身已流控） |
| 12 | `connect()` 成功 → resolve | **1000ms** | `CarDev.js:208-213` | 老 plus 蓝牙栈连接后服务发现不稳 | E | 可压到 200~300ms |
| 13 | NUS 服务发现前 | **500ms** | `Bluetooth.js:347,379` | 同上（`connectTO` 内 5 次重试配套） | E | 原生可用 `discoverServices` 回调替代 |
| 14 | NUS 特征发现前 / notify 前 | **100ms / 100ms** | `Bluetooth.js:386,450` | 同上 | E | 可删 |
| 15 | DFU 服务发现前 / 特征前 / notify 前 | **500 / 200 / 200ms** | `Bluetooth.js:596,632,675` | 同上；另有 `+200ms` 再 resolve（`Bluetooth.js:613-615`） | E | 可删，但需保证顺序 |
| 16 | `sendData` 写前 | **20ms** | `Bluetooth.js:514` | 发送前缓冲（NUS） | L | 可删 |
| 17 | `sendKey` 结果等待 | **200ms 硬超时** | `CarDev.js:256-258` | 名为等待、实为"无条件成功" | L（BUG） | 见 §4 |
| 18 | 扫描列表清理 | **120ms × 40 = 4.8s** | `index.vue:493-503,516` | 设备列表久未刷新即移除 | L | 可任意调 |
| 19 | 完成提示 | 5400ms toast | `gmDFU:441-445` | 交互 | L | 实际被 `SUPPRESS_NATIVE_LOADING_TOAST` 屏蔽 |

### 3.1 依赖链（这些延时不是独立常量，而是互相咬合的）

```
MTU 131  ──(1000ms)──> CC 02 ──ack──> CC 03 ──ack──> CC 04 ──(500ms)──> RC 116B
                                                         │
                                     CC 05 块头 ──(360ms)──> 16×128B RC ──(35ms/包)──> 设备 ack 05 00
                                                         │                                    │
                                                         └──── sendBinOffset += 2048 <────────┘
最后一块 ack ──(1200ms)──> CC 06 ──ack──> (1200ms)──> CC 07 ──ack──> 收尾
```

### 3.2 「时序敏感」的最强证据：官方后来只改了连接间隔

- 目标版本 L：`gmDFU.js:493-494` → `0x00, 0x06` / **`0x00, 0x18`**(=24×1.25=30ms)
- 2025-11-04 的 G2：`gmDFU.js:585` → `0x00, 0x09`(=9×1.25=**11.25ms**)，≈ Android `CONNECTION_PRIORITY_HIGH`
- G3（2025-11-05）同 G2（与 G2 逐字节一致）
- **360/500/1200/2500 全部未改**：G2/G3 同值且同行号 —— 2500ms@573、MTU 后 1000ms@637、签名文件前 500ms@722、块数据前 360ms@813、验证前 1200ms@845、激活前 1200ms@876（`G2\common\js\gmDFU.js` = `G3\common\js\gmDFU.js`，两文件逐字节一致）
- 注释也没改（`/*max conn interval: 00 18 -> 24 x 1.25 = 30ms*/`，G2:585）—— 说明是**手工改数据**而不是重写逻辑；min interval 注释同样与数据不符（注释 `00 04 -> 5ms`，实际 `00 06` = 7.5ms，`gmDFU.js:493`）。

> 推论：这套流程对**连接间隔**敏感（块时间/写吞吐），对**魔法延时**不敏感但不许删。移植时优先保证「单包写响应 + 35ms 节流」和「360ms 块前等待」，再把连接间隔压到 11.25ms 提升速度。

### 3.3 每步"最少等多久"才算安全（移植基线建议）

| 环节 | 旧工具值 | 移植下限建议 | 依据 |
|---|---|---|---|
| DFU 订阅 → 第 1 条命令 | 2500ms | ≥2000ms（或改成"订阅后主动探测一次"） | 无 ack |
| setMTU → CC 02 | 1000ms | ≥300ms（用 `onMtuChanged` 回调触发更佳） | Android 协议栈异步 |
| CC 04 → RC 签名文件 | 500ms | ≥400ms | 无 ack |
| CC 05 → RC 数据 | 360ms | ≥300ms | 无 ack |
| RC 包间隔 | 35ms | ≥25ms | Flash 写入 |
| 最后一块 → CC 06 | 1200ms | ≥1000ms | Flash 完成 |
| CC 06 ack → CC 07 | 1200ms | ≥1000ms | bank 切换 |
| 单步 ack 超时 | 20s | 20s（保持） | 设备忙时验证/激活可能 >3s |

---

## 4. BUG / 坏味道清单

> 标签说明：**[真BUG]** 会造成错误行为；**[恰好能跑]** 看似 bug、但正是它让旧工具能正常工作（**移植时必须保留其效果**）；**[死代码]**；**[坏味道]**。

### 4.1 致命级（直接影响移植正确性）

| ID | 位置 | 描述 | 影响 / 标签 |
|---|---|---|---|
| A1 | `gmDFU.js:188-189` | `that.startDfu()` 后 `return resolve(res)`，`resolve` 是**未定义符号**（G0 是拼错成 `reslove`，`G0\gmDFU.js:132-133`） | async 函数抛 ReferenceError → 返回 rejected Promise。**[恰好能跑] + [真BUG]**：见 A2 |
| A2 | `index.vue:626-627` | `await this.gmDfu.devInit(...)` 之后又调 `this.gmDfu.startDfu()` | 因 A1 的 reject，L627 永不执行；**若"修好"A1，就会双启动**：两次订阅 CC、两个 2500ms 定时器、两套 dfuPress 交叉改写 `dfuCcCmd/sendBinOffset/sendBinSelection`。**[恰好能跑]**，且三代全部保留（G2 `index.vue:1195-1196`+`gmDFU.js:228-229`；G3 `index.vue:1336-1337`；G3' `index.vue:1249-1250`） |
| A3 | `gmDFU.js:558-560` | `setUint32(4, APP2_SIZE)`、`setUint32(4, IMAGE_UPDATE_SIZE)`、`setUint32(4, IMAGE_UPDATE_VERSION)` 三次写同一偏移 | 帧内 bytes 4-7 最终=`00000002`（IMAGE_UPDATE_VERSION 值），bytes 8-15 恒 0。设备只用 `APP1_SIZE` + 回包模式，故 **[恰好能跑]**；但"按字段语义修正"会改变线上字节，风险自负 |
| A4 | `gmDFU.js:555-560, 635-659, 593-596` | `DataView.setUint32(n, v)` 未传 `littleEndian` → **大端** | 设备端按大端解析（否则 `0x05` 的 len=2048 会被读成 `0x00080000`，必失败）。**[恰好能跑]/协议事实**，移植必须复刻大端 |
| A5 | `gmDFU.js:610-614` | `dfuSetDfuset`：CC 无论成功与否都 `resolve(true)`；随后 500ms 后**无条件**发 RC（`616-624`） | CC 失败也继续，错误被吞。**[恰好能跑]**（设备通常能容忍/或本来就成功） |
| A6 | `CarDev.js:245-248`（及重复实现 `gmDFU.js:788-791`） | `if(queryValue) resolve(true) else resolve(true)` | 鉴权失败与成功不可区分。**[真BUG]**，但旧工具靠它"永远能过" |
| A7 | `CarDev.js:256-258` | `setTimeout(200ms) → resolve(true)` 与 50ms×60 轮询竞争 | 设备 ack >200ms 时也返回 true（实际几乎总是 200ms 先到）。**[恰好能跑]** |
| A8 | `CarDev.js:235-238` | `if (devIndex == -1) resolve(false)` 后**没有 return**，紧接 `devList[devIndex].bleInfo` | 设备不在列表时抛 TypeError（`gmDFU.js:778-780` 同样）。**[真BUG]** |
| A9 | `Bluetooth.js:608-617` | `gmDfuGetBLEDeviceServices`：非空服务列表里找不到 uuid 前 8 位 `11110001` 时**循环结束也没有 resolve**（无 else） | startDfu 的 await 永久悬挂 → 卡"订阅 dfu CC 服务"。**[真BUG]**（同类：NUS `Bluetooth.js:361-369`） |
| A10 | `Bluetooth.js:601-606, 638-644` | 空服务/空特征分支里 `console.log(..., err)` 引用**未定义变量 `err`** | 回调内抛 ReferenceError，后面的 `resolve(false)` 不执行 → 同样悬挂。**[真BUG]** |
| A11 | `CarDev.js:97` | `0xaa` 分支写 `owner.devList[devIndex].queryCmd = array[1]`（应为 `bleInfo.queryCmd`） | `getDevInfo(0xaa)` 的 50ms 轮询永远看不到 → 3s 后 `resolve(false)`。**[真BUG]**（L 只查 0xa3 所以没暴露；G3/G3' 连接后同时查 0xa3+0xaa —— `G3:index.vue:754-755`、`G3':index.vue:677-678` —— 每次多等 3s） |
| A12 | `gmDFU.js:208-213` | `0x03` 通知用 `array[13]` 判成功/模式；若设备回包短于 14 字节 → `undefined==1` 为 false → 直接判失败并断连 | **[坏味道/脆弱]**；且 `array[13]` 一个字节承担"模式 1/2"，协议无文档 |
| A13 | `gmDFU.js:221-228` | `sendBinOffset += 2048` **在通知处理里**，且最后一块不足 2048 也 +2048 | 主机不自己推进（好事），但偏移会过冲；仅用于循环判断，**[恰好能跑]**；若设备重复发一次 `05 00` 会多跳一块 → 数据空洞、设备 CRC 失败 |
| A14 | `utils.js:33-78` | `getCrc32` 是 CRC-32/MPEG-2（poly 0x04C11DB7、非反射、init 0xFFFFFFFF、**无最终异或**） | 用 Java `CRC32`（反射/zlib）或漏 `Int32Array` 的符号语义 → 每块 CRC 校验失败。**[真BUG风险]**（移植头号数据类陷阱） |
| A15 | `gmDFU.js:689-694` | `packCnt = ceil(len/128)`，最后一包 `slice` 可能短于 128B | 设备必须接受"非 128 对齐的最后一包"。**[事实]**，移植别硬补零 |

### 4.2 看起来是 bug、但恰好让流程能跑（移植时必须保留"效果"）

| ID | 位置 | 看似 bug | 为什么能跑 | 移植对策 |
|---|---|---|---|---|
| B1 | `gmDFU.js:189` + `index.vue:626-627` | `devInit` 抛 ReferenceError，`await` 之后没有代码 | 抛错发生在 `startDfu()` 已启动之后；异常只是悄悄截断了"第二次启动"和后续 UI 收尾 | **只允许启动一次**；不要"顺手"修 devInit；删掉 A2 的第二次调用即可等价 |
| B2 | `gmDFU.js:557-560` | 三个 `setUint32` 写同一 offset | 设备只消费 `APP1_SIZE` + 回包模式，其余字段被忽略 | 逐字节复刻线上帧（含 `00000002` + 两个零块），不要按字段名"修正" |
| B3 | `CarDev.js:256-258` | 200ms 无条件成功 | 设备 ack 通常 <200ms 或根本不回；后续操作自带超时 | 若移植要"更严格"，必须先确认设备确实回 `05 00 01 ... 0a`，否则会从"永远通过"变成"永远失败" |
| B4 | `gmDFU.js:222-226` | 每收到 `05 00` 就 `+2048` | 设备每块只 ack 一次；最后一块过冲反而正好触发结束 | 保留"由 ack 驱动推进"，但换成 `offset += min(2048, len)` 更稳（需实机验证） |
| B5 | `gmDFU.js:610-614` | dfuset 无条件成功 | 设备在 0x04 上基本不回失败；真正失败会在 0x05 块握手暴露 | 可保留乐观策略，但**必须**把日志/失败上报补上 |
| B6 | `Bluetooth.js:645-655` | CC 取"notify && write"，RC 取"write && !notify" | 现设备特征属性正好如此 | 移植时先 dump 设备 GATT；若 RC 是 `writeNoResponse`，此筛选会选不到（见 §5.3） |
| B7 | `gmDFU.js:83-87` | `SUPPRESS_NATIVE_LOADING_TOAST=true` 让所有 `showNativeLoadingToast` 空转 | UI 用自绘 overlay，避免系统 toast 叠加 | 不是协议问题，可自由实现 |
| B8 | `gmDFU.js:57-73` | `SUPPRESS_LOADING_OVERLAY=true` 让 `showLoadingTip` 的 `uni.$emit` 全部不生效 | 同上，UI 层另有实现 | 同上 |

### 4.3 其它真 BUG（不阻塞主路径，但会咬人）

| ID | 位置 | 描述 |
|---|---|---|
| C1 | `gmDFU.js:273-282` | 20s 超时只 toast，**不 `closeConnect`、不重置流程** → UI 永久卡死 |
| C2 | `gmDFU.js:259-266` | 失败分支 `closeConnect` 但**不清理已排队的 setTimeout**（如 360ms 后的 RC 循环）→ 断开后仍可能写 |
| C3 | `index.vue:605-641` | `dfuing=true` 后只有"解析失败"分支会复位；成功后 `dfuing` 永远 true → 按钮永久"升级进行中"、`canStartDfu=false`（`index.vue:278-280`） |
| C4 | `index.vue:464-480` | `handleDisconnect` 不清理 `find_dev_timer_id` 以外的任何定时器，也不停 `checkDfuRecv` |
| C5 | `index.vue:504` | `uni.onBluetoothDeviceFound` 每次扫描都注册、从不 `off` → 监听器累积，多次扫描后同一设备被多次 push |
| C6 | `index.vue:525-529` | RSSI≥-70 只在"首次发现"时判断；已存在设备即使 RSSI 掉到 -100 仍保留 |
| C7 | `index.vue:420` | `name: hostInfo && hostInfo.devName` —— `devName` 字段**不存在**（结构体里是 `hostName`，`CarDev.js:161-168`） |
| C8 | `index.vue:626` | `devInit(..., 50)` 的 `bleVer=50` 毫无意义；`gmDFU.bleVer` 从未被读（`gmDFU.js:91,176`） |
| C9 | `index.vue:559` | 只查 `getBleVer`(0xa3)，从不查 0xaa → `hostInfo.blePackVer` 恒为 `''`，`listenDecInfo` 的 `dfuMode` 分支永不命中 |
| C10 | `gmDFU.js:396, 429` | 失败文案错位：step4 失败用 `set_dfuset`、step6 失败用 `validate_pack` |
| C11 | `gmDFU.js:638-654`（`dfuSendBin` 头部） | `sendBinSelection==0`（0x03 未回/模式非法）时 `sendLength=0`、CRC=0，仍会发 `0x05` 空块 |
| C12 | `getKey.js:14-15` | 时间戳按 `time/0xffffffff` 拆分（不是 `2^32`），重建 `q*0xffffffff+low = time-q`，比真实时间少 `q` ms（q≈0，无实际影响，但说明是抄来"凑字节"的） |
| C13 | `getKey.js:69` | HMAC 的 message/key 都是 `Array.join('')` 的**十进制字符串**（如 `key[0]=63` → 字符 `'63'`），非字节串/hex |
| C14 | `file.js:199-218` | `config.txt` 解析强制"9 行 + `:` 后 hex"，多一行空行/注释就会 `parseInt` NaN 且**静默**写入对象 |
| C15 | `gmDFU.js:474-478` | `startDfu` 失败时 `return`（不 reject），上层 `await` 得到 `undefined` 后继续 |

### 4.4 死代码/坏味道

| ID | 位置 | 描述 |
|---|---|---|
| D1 | `index.vue:400-424` + `gmDFU.js:91,176` | `dfuMode` 只在 `index.vue:422` 打日志，无人用于流程控制；`bleVer` 参数完全未用 |
| D2 | `gmDFU.js:54, 709` | `delay_ms` 导入但仅注释里出现（`// await delay_ms(25)`） |
| D3 | `Bluetooth.js:200-235` | `startBluetoothDevicesDiscovery`/`getBluetoothDevices` 是旧扫描实现，L 的 UI 直接用裸 `uni.*`，未调用 |
| D4 | `gmDFU.js:57-87` | loading 相关两套开关全为 `SUPPRESS_*`=true → 整段 UI 代码空转 |
| D5 | `gmDFU.js:774-807` | `gmDFU.sendKey` 是 `CarDev.sendKey` 的**整段复制**（且 `this.devList` 在 gmDFU 上恒为空 → 调用必 TypeError）；实际调用的是 `CarDev.sendKey` |
| D6 | `gmDFU.js:1105 行文件末尾` | `importCustomPackage`/`dfuInitPackUrl` 把"下载安装包"分支注释掉（`gmDFU:906-919`），只剩本地/自定义包路径 |
| D7 | `gmDFU.js:83-87, 441-445` | 完成提示被屏蔽，用户看不到"升级完成"（只剩进度环 100%） |
| D8 | `index.vue:324` | `id: ${now.getTime()}-${random}` 作为日志 key，偶发碰撞无所谓 |
| D9 | 全部 | 无 `try/catch` 包裹 `uni.*` 回调；无统一错误码；错误仅靠 console + toast |

### 4.5 与 Lead 背景断言的交叉核对（只列有出入/需精确化的）

| Lead 断言 | 核对结果 | 证据 |
|---|---|---|
| 连接后 `getBleVer(0xaa)` 查蓝牙固件版本 | **不准确**：`getBleVer` 发的是 **0xa3**；0xaa 是 `getHostVer` | `CarDev.js:305-311`（0xa3）/`312-318`（0xaa） |
| `dfuSetConfig` 三次 `setUint32` 都写 offset 4 | **需精确**：第 1 次写 offset 0（`APP1_SIZE`）是对的，后 3 次都写 offset 4 | `gmDFU.js:557-560` |
| `DataView.setUint32` 未传 littleEndian（大端）= bug | **建议改判**：是协议事实，设备端大端解析；"修正"会挂 | 见 §4.2-B2/A4 |
| `gmDFU.startDfu` 订阅后固定 2500ms | **正确**，但计时起点是"`gmDfuGetBLEDeviceServices` resolve 后"，而该 resolve 本身被 `+200ms` 延迟（`Bluetooth.js:613-615`）→ 实际 = notify 成功 + 200ms + 2500ms | `gmDFU.js:480-482` |
| 只收 `RSSI>=-70` | **需精确**：仅"首次发现"时过滤；已存在设备更新 RSSI 不过滤 | `index.vue:509-529` |
| 三代工具：`gt_tool187` 最老 | **相反**：按内容与 mtime，`gt_tool187` 是**最新**一代（2025-11-05），`20251010d` 是 2025-10-09，`旧版源代码` 才是最早（2025-02/03） | §6.1 |
| `dfuSetDfuset` 无论 CC 成功都 resolve(true) | **正确**；补充 RC 也在 500ms 后无条件发送 | `gmDFU.js:610-624` |
| `sendKey` 内 setTimeout(200) 无条件 resolve(true) | **正确**；补充 `devIndex==-1` 不 return 的 TypeError | `CarDev.js:235-238,256-258` |
| `sendBinOffset` 对最后一块也 +2048 | **正确** | `gmDFU.js:221-228` |
| `dfuRecvData` 里 0x03 用 `array[13]` 判成功 | **正确**；补充它同时表达 APP1/APP2 模式 | `gmDFU.js:208-213` |
| `getBLEDeviceServices` 找不到 1521 不 resolve | **正确**；同类问题也在 DFU 服务（`11110001`） | `Bluetooth.js:361-369` / `608-617` |
| `index.vue` 算出 `dfuMode` 后无人使用 | **正确**；补充其判据依赖只有 0xaa 才填的字段，连接只查了 0xa3 → 恒为 0 | `index.vue:403-417,422,559` |
| 20251104E 唯一实质改动 = GAP 30ms→11.25ms | **确认**（另加 UI 状态上报/权限/文件导入健壮性，协议参数零改动） | G2 `gmDFU.js:585` vs `L:494` |

---

## 5. 上一轮移植失败最可能的原因（排序假设）

> 说明：以下为**按可能性排序的假设**，每条给出旧工具侧代码证据 + 典型症状 + 验证/规避手段。顺序遵循 Lead 的判断（#1 为 devInit/startDfu 双启动陷阱），其余按我的证据强度排。
> 当前 GTMAP2 仓库里没有已落地的 DFU 实现（`app/src` 内无 `11110001`/`1521`/`sendKey` 命中），因此假设针对"照搬 JS 流程"的移植方式。

### #1 双启动陷阱：把 `devInit` "修好"反而必挂

**证据链**：
- `gmDFU.js:188` 先 `that.startDfu()`（不 await），`:189` 才 `return resolve(res)` → ReferenceError；
- `index.vue:626` `await devInit(...)` 因此 `reject` 抛异常，`index.vue:627` 的 `this.gmDfu.startDfu()` **从不执行**；
- 同样两行代码在 G2（`index.vue:1195-1196` + `gmDFU.js:228-229`）、G3（`index.vue:1336-1337`）、G3'（`index.vue:1249-1250`）**全部原样保留**，包括 2025-11-04/11-05 的最新构建。⇒ 生产环境从未运行过"devInit 正常返回"的分支。

**为什么"修好"就挂**：`devInit` 正常 resolve 后，L627 会执行第二次 `startDfu()`：
1. 第二次 `gmDfuGetBLEDeviceServices` 重新订阅 CC（Android 上重复 `setCharacteristicNotification`/重复 `onCharacteristicChanged` 注册）；
2. 两个 `setTimeout(2500)` 定时器 → `dfuPress(0)` 被跑两遍；
3. 两套 `checkDfuRecv` interval 共享同一个 `dfuCcCmd/dfuCcVal`（`gmDFU.js:93-94`）→ 谁先读到谁消费，另一套永远超时；
4. `sendBinOffset += 2048` 可能被执行两次 → 数据空洞 / offset 跳块；
5. 表现高度像"时序问题"：随机在某一步超时、块校验失败、`0x03` 模式判断错乱。

**移植正确做法**：整个 DFU 生命周期只启动一次；删掉 `index.vue:627` 那种"再兜底调一次"的代码；`devInit` 只做"注入回调 + 复位状态"，不自己启动流程。

### #2 MTU 131 的时机与写长度

**证据**：`gmDFU.js:521-544`（先 `setBLEMTU(131)`，等 **1000ms** 再发 CC `0x02 00 83`）；`gmDFU.js:610-624` 单包写 **116B**；`gmDFU.js:689-694` 单包写 **128B**；`Bluetooth.js:726-753` 直接 `writeBLECharacteristicValue(128B)`。
**失败症状**：Android 默认 ATT MTU 23（payload 20B）时，116/128B 写会被截断或直接 `GATT_INVALID_ATTRIBUTE_LENGTH`；`onCharacteristicWrite` 返回失败 → 旧代码 `closeConnect`。
**验证**：移植后打印 `onMtuChanged` 实际协商值；确认 131 生效（payload=128）后再发 `0x02`；不要把 128B 包拆成多包（设备端按 128B 包重组）。

### #3 写类型（有响应 / 无响应）与 128B×35ms 节流

**证据**：CC 选 `notify && write`、RC 选 `write && !notify`（`Bluetooth.js:645-655`）；两者都用 `writeBLECharacteristicValue` 并在 success 回调后延时（CC 25ms `Bluetooth.js:711-716`、RC 35ms `Bluetooth.js:740-745`）；失败即 `closeConnect`（`717-721/746-750`）。
**失败症状**：
- 若 RC 实际是 `WRITE_TYPE_NO_RESPONSE`：Android 上 `write` 回调立即成功、无流控 → 快速连发 16 包冲垮设备缓冲 → 设备 CRC/长度校验失败或直接断连；
- 若用 `writeNoResponse` 且自建节流小于 35ms → 掉包；
- 特性筛选若把"writeNoResponse"排除，`dfuRcChId` 为 `undefined` → 直接写失败。
**验证**：先 dump 设备 GATT 属性；按"有响应写 + 每包 ≥35ms"实现；若必须无响应写，用 `onCharacteristicWrite` 不可靠，需按连接间隔节流（≥1 个 interval，11.25ms 时可 2 个 interval）。

### #4 魔法延时被"优化"掉（2500 / 360 / 500 / 1200）

**证据**：`gmDFU.js:480-482`(2500)、`616-624`(500)、`686-711`(360)、`733-741`(1200)、`762-770`(1200)；三代未改（G2/G3 同位置同值，见 §3.2）。
**失败症状**：DFU 一启动就没反应（2500 被砍）、第一块必失败（360 被砍）、验证/激活无响应（1200 被砍）、签名文件写失败（500 被砍）。
**验证**：按 §3.3 的下限建议；用"逐步加延时"二分定位；**不要**用事件驱动替换这些"设备准备窗"（没有对应事件）。

### #5 ack 等待模型错误（先发命令→后注册监听会丢通知）

**证据**：`gmDFU.js:243-284` 的轮询是"发完 CC → `checkDfuRecv` 起 interval"；而 `gmDfuSendCC` 在写成功后固定 **25ms** 才 resolve（`Bluetooth.js:711-716`），块循环里还有 **360ms**（`gmDFU.js:686`）—— 这两个窗口恰好覆盖了"设备 ack 比主机开始轮询更早"的情况；状态变量 `dfuCcCmd/dfuCcVal` 是"粘性"的（不清零就不会丢）（`gmDFU.js:197-236`）。
**失败症状**：移植成 Kotlin `suspend fun awaitAck(cmd)` 后，若顺序写成 `写命令 → awaitAck`，而 `awaitAck` 里用的是 `StateFlow`/`Channel` 且没有"先把最后一条通知缓存下来" → 早到的 ack 丢失 → 每步 20s 超时（或刚好在慢设备上偶发）。
**正确做法**：`awaitAck` 必须**先建立等待（或用可重放的 `StateFlow`），再写命令**；或维护"最近一条通知"缓存并按 `cmd` 匹配消费。

### #6 CRC / 字节序 / `0x03` 帧布局"按规范修正"

**证据**：CRC 是 CRC-32/MPEG-2（`utils.js:71-77`）；所有 `setUint32` 大端（`gmDFU.js:557-560,657-659,595`）；`0x03` 帧因 A3 实际是 `APP1_SIZE | 00000002 | 00000000 | 00000000`。
**失败症状**：块握手失败（设备回 `05 01` → `dfuPress` 直接 closeConnect）；或 `0x03` 后设备回 `array[13]` 不在 {1,2} → 判失败。
**正确做法**：CRC 用非反射 32 位多项式逐字节复刻（Kotlin `Int` 运算 + `ushr`，最后 `toLong() and 0xFFFFFFFFL` 再按大端 4B）；帧字节 **逐字节对照旧工具抓包**，不要按字段名重排。

### #7 鉴权帧/HOTP 实现偏差

**证据**：`getKey.js:14-18,29-31,36-41`（8B 时间 + 4B HOTP，大端，`05 00 01 ... 0a`）；`getKey.js:63-65` 固定 16B key；`getKey.js:69,72-76` HMAC-SHA1 的 message/key 都是十进制字符串、摘要按 word 大端展开；`getKey.js:83-114` 动态截断；`116-125` 取模。
**失败症状**：设备不回 `05 00 01 ...`（`queryCmd` 永不等于 1）；旧工具因 A6/A7 照样往下走，但原生实现若严格等待就会卡在"鉴权失败"。
**验证**：把旧工具 `getKeyArray` 的输出在 Node/JS 里跑一遍，作为移植单测的黄金向量（同一毫秒时间戳下必须逐字节一致）。

### #8 GATT 服务/特征发现与"死分支"处理

**证据**：NUS 匹配 `uuid.slice(4,8)=='1521'`（`Bluetooth.js:362`）；DFU 匹配 `uuid.slice(0,8)=='11110001'`（`Bluetooth.js:609`）；notify 回调按 `serviceId.slice(0,8)`/`slice(4,8)` 分流（`Bluetooth.js:577,584`）；找不到服务时 Promise 永不 resolve（A9/A10）。
**失败症状**：订阅超时/悬挂；UI 卡"订阅 dfu CC 服务"；或把 NUS 通知当 DFU 通知解析。
**正确做法**：`discoverServices()` 完成后再 `getCharacteristic`；用 `ParcelUuid` 规范化 16-bit UUID；找不到就明确失败（不要复刻"悬挂"）。

### #9 块级 2048 语义与最后一块

**证据**：`gmDFU.js:642-654`（`sendLength = app_size - offset`，>2048 截 2048）；`689-694`（`ceil(len/128)`）；`221-228`（`offset += 2048` 由 ack 驱动）。
**失败症状**：最后一块写多/写少 → 设备 CRC 失败；或主机自己 `offset += len` 导致与设备期望偏移不一致。
**正确做法**：偏移只由 ack 推进（或严格按协议 `offset += 2048`，最后一块不足 2048 仍加 2048）；长度按剩余字节；最后一包不补零。

### #10 前置条件：扫描过滤 / 连接参数 / 权限

**证据**：扫描 `services:['1521']` + `name.startsWith('DEV-')` + 首次 `RSSI>=-70`（`index.vue:488-530`）；连接超时 3500ms（`Bluetooth.js:271`）；Android 12 需要 `BLUETOOTH_SCAN/CONNECT`（G2 才补上：`G2\common\js\Bluetooth.js` 的 `ensureBluetoothPermission`）。
**失败症状**：扫不到设备（UUID/过滤写错）；连上但服务发现为空（未等 `discoverServices`）；Android 12+ 直接扫描不到（缺权限）。
**正确做法**：按 16-bit UUID `00001521-0000-1000-8000-00805F9B34FB` 过滤；过滤条件与旧工具一致；Android 12+ 显式申请 `BLUETOOTH_SCAN`（带 `neverForLocation` 时注意厂商兼容）。

---

## 6. 版本考古结论（三代/四份代码）

### 6.1 时间线（按文件 mtime + zip 内时间戳，而非目录名）

```
2024-12-12  file.js 最早
2025-02-13  G0 旧版源代码\gmDFU.js        ← 【G0】真正最老
2025-02-15  G0 Bluetooth.js
2025-03-14  G0 CarDev.js
2025-10-04  L  file.js（自定义包 + JSZip）
2025-10-05  L  gmDFU.js.bak（`reslove` 拼错版，中间态）
2025-10-09  L  gmDFU.js / pages/index/index.vue   ← 【L】目标版本（10-09 17:3x）
2025-11-03  G2 Bluetooth.js / file.js
2025-11-04  G2 gmDFU.js 14:45 / index.vue 20:38  ← 【G2】251104E 包
2025-11-05  G3 gmDFU.js 10:16 / CarDev.js 17:21 / file.js 11:03 ← 【G3】实际最新
2025-11-26  G3' CarDev.js / file.js（GTproj 副本继续微调）
```

**关键证据**：`L` 目录里带 `旧版源代码\`（10-08 放入），而 G2 的 `gt_tool251104E.zip` 里**也**带同一份 `旧版源代码\`（6 个文件大小与 mtime 与 L 内完全一致：26429/15420/17615/24114/3767/4769）。⇒ **G2 包是从 L 同一条工作目录继续开发、并原样打包出来的**；`G3` 再在 G2 基础上改。目录名 `gt_tool187` 是历史遗留（187 = 机型），不代表代际。

### 6.2 逐文件差异表（`git diff --no-index` 实测）

| 文件 | G0 → L（目标） | L → G2（251104E） | G2 → G3（187） | G3 vs G3'（副本） |
|---|---|---|---|---|
| `common/js/gmDFU.js` | **+241 / -63**：新增 loading 开关 + 构造函数初始化 + 每步状态复位 + `importCustomPackage` + `dfuAnalyzeFile(customPath)`；`reslove`→`resolve`（仍 error）；日志 | **+271 / -23**：新增 `statusReporter/emit*` 事件体系（start/stage/progress/log/failure/success）、**GAP max `0x18`→`0x09`**、toast duration 3000→100/300、自定义包支持 Content-URI 复制 | **+74 / -26**：**只改 `importCustomPackage` 文件复制健壮性**（`grantUriPermission`/`takePersistableUriPermission`/流 close 封装/读取 0 字节检测） | **相同** |
| `common/js/Bluetooth.js` | **无差异** | **+114 / -2**：仅新增 Android 12 蓝牙权限（`ensureBluetoothPermission`/跳设置页）；GATT/延时零改动 | 相同（与 G2 一致） | 相同 |
| `common/js/CarDev.js` | **无差异** | 相同（与 L 一致，17615B） | **+8 / -2**：`0xa3` 回包版本串格式化（去 `\0`、距尾 7 位插 `-`） | 1 行注释差异 |
| `common/js/file.js` | **+133 / -21**：JSZip 解压 fallback、`openFileManager`（Android Intent 选文件 + Uri→路径） | **+130 / -67**：文件导入/解压更稳（后续 G3 小改） | 1 行差异 | 1 行空白 |
| `pages/index/index.vue` | 重写为 1258 行（扫描/连接/进度环/日志） | **+1144 / -138**：接入 `statusReporter`、新增 `pages/settings`、日志/弹层体系、`dfuMode` 补 `else` 分支；连接后仍只查 `getBleVer`(0xa3)（`G2:index.vue:1126`） | **+287 / -133**：改为「JC187 专用 OTA 工具」，内置 `static/firmware/JC187-250213a.zip`（`G3:index.vue:272-275`、81,555B），`showFirmwarePicker:false`；**连接后同时轮询 `0xa3`+`0xaa`**（`G3:index.vue:754-755`） | 同 G3 微调（`0xa3`/`0xaa` 双查在 `G3':index.vue:677-678`） |
| `common/js/getKey.js` / `utils.js` | 无差异 | 无差异 | 无差异 | 无差异 |

### 6.3 差异性质判定：哪些是"修 bug"、哪些是"改需求"

| 变更 | 性质 | 依据 |
|---|---|---|
| G0→L：`importCustomPackage` + `dfuAnalyzeFile(customPath)` | **改需求**（支持用户自选固件包） | 新增 5 个类属性 + 100 行 IO（`gmDFU.js:813-894,1003-1103`） |
| G0→L：loading 开关、状态复位、日志 | **修 bug/可诊断性** | 新增 `showLoadingTip` 等（`gmDFU.js:57-87`）、`dfuPress` 入口复位（`290-291`） |
| G0→L：`reslove`→`resolve` | **改 typo，但仍是同一种 bug** | `G0:133` vs `L:189` |
| L→G2：`statusReporter` 事件体系 | **改需求/可诊断性**（UI 状态上报） | 新增 `setStatusReporter/emit*`（G2 `gmDFU.js`，L 无） |
| **L→G2：GAP max 30ms → 11.25ms** | **时序调优（不是修 bug）** | 只改一个常量 `0x18`→`0x09`（G2:585），注释都留着；三代唯一协议参数改动 |
| L→G2：toast duration 3000→100/300 | 交互调整 | 多处 |
| L→G2：Android 12 权限 | **修 bug（系统兼容）** | G2 `Bluetooth.js` 新增 `ensureBluetoothPermission` |
| G2→G3：Content-URI 复制健壮性 | **修 bug**（Android 文件选择器返回 `content://` 时无法 `resolveLocalFileSystemURL`） | G3 `gmDFU.js` 新增 `grantUriPermission`/`takePersistableUriPermission`/`totalBytes<=0` 检测 |
| G2→G3：版本串格式化 | **修 bug**（`\0` 污染） | G3 `CarDev.js:79-85`（`replace(/\0/g,'')` + 距尾 7 位插 `-`） |
| G2→G3：内置固件包 + "JC187 专用" | **改需求（机型专用发行版）** | G3 `index.vue:65-66,272-275`；`static/firmware/JC187-250213a.zip` |

### 6.4 反向结论：DFU 协议层"冻结"

- G0（2025-02-13）→ G3（2025-11-05，9 个月）之间，**8 步命令字节、分块 2048、128B/35ms、360/500/1200/2500ms、CRC 算法全部未变**；连 A1/A3/A4/B3/B4 等"bug"也全部保留。
- 变化的只有：**GAP max 连接间隔（30ms→11.25ms）**、UI/状态上报、权限、文件导入、内置固件。
- ⇒ 说明旧工具的行为是**对着设备固件"调出来"的**，不是按协议规范实现的；任何"重构/清理"都可能破坏隐含时序。**移植哲学应当是"逐字节复刻 + 事件驱动化"**，而不是"按函数名重写"。

### 6.5 固件资产（默认包真身 = 构建产物 `W`）

| 文件 | 大小 | SHA-256 前缀 | 说明 |
|---|---|---|---|
| `W\static\file\APP1.bin` | 53,116 (0xCF7C) | `4709A0A3B7F8FD1A` | 与 `config.txt` 的 `APP1_SIZE` 一致 |
| `W\static\file\APP2.bin` | 53,428 (0xD0B4) | `C5F28E78CAAA6FE5` | 与 `APP2_SIZE` 一致 |
| `W\static\file\ImageUpdate.bin` | 14,964 (0x3A74) | `772CF277754E8CED` | 与 `IMAGE_UPDATE_SIZE` 一致 |
| `W\static\file\dfu_setting.dat` | 116 | `8F5530081BEF197C` | 签名/配置数据，RC 单包发送（`gmDFU.js:593-595` 用 `size=116`） |
| `W\static\file\config.txt` | 276 | `C7B72B37A1B33582` | 9 行 hex，`fileReadTxt` 解析（`file.js:199-218`） |

`config.txt` 实际内容（L 的默认包）：

```
APP1_START_ADDRESS : 0x01004000      APP1_VERSION : 0x00000002      APP1_SIZE : 0x0000cf7c
APP2_START_ADDRESS : 0x01020000      APP2_VERSION : 0x00000002      APP2_SIZE : 0x0000d0b4
IMAGE_UPDATE_START_ADDRESS : 0x0103c000   IMAGE_UPDATE_VERSION : 0x00000002   IMAGE_UPDATE_SIZE : 0x00003a74
```

> 注意：**L 的源码树 `static\` 下没有 `file\` 目录**（只有 `logo.png`）；默认固件只存在于构建产物/APK 内。移植时若需要"内置固件"，要从 `W`（或 release APK）取，或参考 G3 的做法把 zip 放进 `static/firmware/`。G3 内置 `JC187-250213a.zip` 的 `config.txt` 是另一版（`APP1_SIZE 0xb838`=47160、`IMAGE_UPDATE_VERSION 0x00000001`），与 L 默认包**不是同一固件**。

---

## 附录 A：帧格式速查（全部大端）

| 消息 | 方向 | 字节序列 | 长度 | 证据 |
|---|---|---|---|---|
| 鉴权 | 主机→设备 | `05 00 01` + 8B 时间(BE) + 4B HOTP(BE) + `0a` | 16 | `getKey.js:36-41` |
| 查询版本 | 主机→设备 | `05 00 <cmd> 01 01 00 00 0a`（cmd=0x10/0xa3/0xaa） | 8 | `CarDev.js:332` |
| NUS 回包 | 设备→主机 | `05 00 <cmd> <val…> … 0a`（必须以 `05` 开头、`0a` 结尾） | 变长 | `CarDev.js:50-52` |
| DFU GAP | 主机→设备(CC) | `01 00 06 00 18 00 03 03 e8`（L）；G2/G3 max=`00 09` | 9 | `gmDFU.js:491-497` |
| DFU MTU | CC | `02 00 83` = 131 | 3 | `gmDFU.js:521-524` |
| DFU 固件信息 | CC | `03` + `APP1_SIZE(4)` + `00000002` + `00000000` + `00000000` | 17 | `gmDFU.js:557-570` |
| DFU 签名大小 | CC | `04` + size(4)（L=116 → `00 00 00 74`） | 5 | `gmDFU.js:593-602` |
| DFU 块头 | CC | `05` + offset(4) + len(4) + crc32(4) | 13 | `gmDFU.js:657-669` |
| DFU 签名数据 | RC | `dfu_setting.dat` 116B 单包 | 116 | `gmDFU.js:617` |
| DFU 固件数据 | RC | 每包 128B，共 `ceil(len/128)` | 128 | `gmDFU.js:689-694` |
| DFU 验证 | CC | `06` | 1 | `gmDFU.js:722-724` |
| DFU 激活 | CC | `07` | 1 | `gmDFU.js:751-753` |
| DFU 通知 | 设备→主机(CC) | `<cmd> <val>`；成功 `val=0`；`0x03` 用 `array[13]` 表模式 | 2~n | `gmDFU.js:195-241` |

## 附录 B：关键常量速查

| 常量 | 值 | 位置 |
|---|---|---|
| NUS 服务 UUID（16-bit） | `0x1521`（匹配 `slice(4,8)`） | `Bluetooth.js:362`；订阅分流 `584` |
| DFU 服务 UUID 前缀 | `11110001`（匹配 `slice(0,8)`） | `Bluetooth.js:609`；通知分流 `577` |
| 设备名过滤 | `DEV-` 前缀 | `index.vue:509` |
| RSSI 门限 | `-70` | `index.vue:515` |
| 扫描列表 TTL | `120ms × 40` | `index.vue:493-503`/`516` |
| 连接超时 | 3500ms | `Bluetooth.js:271` |
| MTU | 131 | `gmDFU.js:523`/`531` |
| 块大小 | 2048 | `gmDFU.js:644-651` |
| RC 包大小 | 128 | `gmDFU.js:689-694` |
| RC 包间隔 | 35ms | `Bluetooth.js:740-745` |
| CC 后间隔 | 25ms | `Bluetooth.js:711-716` |
| DFU 启动等待 | 2500ms | `gmDFU.js:482` |
| 签名文件前等待 | 500ms | `gmDFU.js:624` |
| 块数据前等待 | 360ms | `gmDFU.js:711` |
| 验证前等待 | 1200ms | `gmDFU.js:741` |
| 激活前等待 | 1200ms | `gmDFU.js:770` |
| ack 轮询 | 100ms × 200 = 20s | `gmDFU.js:246,273,115` |
| HOTP 位数 | 6 | `CarDev.js:238`/`gmDFU.js:781` |
| HOTP 16B key | `3f5d3dd0 acfa50cb 61f8ef4a 109174fe` | `getKey.js:63-65` |

## 附录 C：证据索引（文件 → 关键行）

| 文件 | 关键行 |
|---|---|
| `L\common\js\gmDFU.js` | 115 超时基数；117-126 press 表；173-190 devInit；191-242 dfuRecvData；243-284 checkDfuRecv；285-451 dfuPress；456-483 startDfu；488-513 gap；518-548 mtu；553-586 config；591-627 dfuset；632-714 sendBin；719-743 validate；748-772 activate；774-807 sendKey 复制；813-894 导入包；1003-1103 解析包 |
| `L\common\js\Bluetooth.js` | 264-342 连接；344-381 NUS 服务；383-445 特征；447-477 notify；501-538 sendData；572-591 通知分流；593-627 DFU 服务；629-670 DFU 特征；672-695 DFU notify；697-724 CC；726-753 RC；755-777 MTU |
| `L\common\js\CarDev.js` | 30-40 devInit；41-115 recvData；148-217 connect；231-264 sendKey；295-318 版本查询；319-353 getDevInfo |
| `L\common\js\getKey.js` | 5-42 鉴权帧；56-81 HMAC；83-114 截断；116-125 取模 |
| `L\common\js\utils.js` | 26-32 delay_ms；33-78 CRC32/MPEG-2 |
| `L\common\js\file.js` | 121-139 解压；182-247 config 解析；253-312 二进制读；324-406 选文件 |
| `L\pages\index\index.vue` | 278-280 canStartDfu；282-290 onLoad；400-424 版本/dfuMode；481-531 扫描；544-576 连接；577-599 选包；600-642 startDfu（626-627 双启动陷阱） |
| `G0\common\js\gmDFU.js` | 132-133 `startDfu()` + `return reslove(res)`；412 2500；424 GAP 0x18；486-489 setUint32；553/649/678/706 延时 |
| `G2\common\js\gmDFU.js` | 228-229 同样双启动；571-573 2500；585 GAP 0x09；637/722/813/845/876 其余魔法延时；650-653 覆盖写 |
| `G2\pages\index\index.vue` | 1195-1196 `await devInit` + `startDfu()`（双启动陷阱）；1126 连接后仍只查 `getBleVer`(0xa3)（`0xaa` 双查是 G3 起才有） |
| `G3\pages\index\index.vue` | 272-275 内置固件常量；621 内置包解析；754-755 双查 0xa3/0xaa；1336-1337 双启动 |
| `G3'\pages\index\index.vue` | 677-678 双查 0xa3/0xaa；1249-1250 双启动 |
| `W\static\file\*` | 默认固件 5 件套（见 §6.5） |

---

### 附：与本笔记相关但未展开的素材
- `L\OTA界面.html`（20,786B）：静态 UI 原型稿，与运行时逻辑无关；`L\unpackage\release\apk\GTtool_250213*.apk` 等为历史发布包（未反编译）。
- `L\common\js\gmDFU.js.bak`（30,806B，2025-10-05）：L 的中间态（仍为 `reslove` 拼错、已含部分自定义包代码），可作"改写过程"证据，不影响结论。
- 本笔记未修改任何旧工具源码，也未构建 GTMAP2。
