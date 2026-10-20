# 旧 Uniapp OTA 工具 —— App 侧实现细节深挖笔记（UI / Android 配置 / 文件 / 帧格式）

> 定位：本笔记只补「运行时/协议主流分析之外」的 **App 侧事实**，与已有三份笔记互补：
> - `docs/_bikelock_ota_analysis/legacy_runtime_notes.md`（运行时行为、8 步时序、双启动陷阱）
> - `docs/_bikelock_ota_analysis/ns_ius_protocol_notes.md`（CC/RC 帧、dfu_setting、CRC、固件包）
> - `docs/_bikelock_ota_analysis/gtmap2_integration_notes.md`（GTMAP2 落点）
>
> 与已有笔记重叠处会显式标注「见 legacy_runtime_notes §x」，本笔记重点在 **index.vue 的 UI/全分支、manifest/打包、file.js 选文件与解压、CarDev.recvData 的字节布局**。
> 所有结论给出 `file:line`；凭代码推断而非实测的，标「按代码推导」/「推断」。
> 全程只读：未修改工具源码、未构建、未安装 APK；仅读取 APK/WGT 为 zip 条目并调用本机 `aapt2 dump badging`（只读）。

## 0. 证据缩写与对象

| 缩写 | 绝对路径 | 说明 |
|---|---|---|
| **L**（主对象） | `D:\gt_tool-20251010d\gt_tool` | 2025-10-10 版源码；`file.js` 2025-10-04、`index.vue` 1258 行、`gmDFU.js` 32454B / 1105 行 |
| **G3** | `D:\GTproj\ota_APP\gt_tool` | 2025-11-05 版源码；`index.vue` 2331 行、`gmDFU.js` 43764B、`Bluetooth.js` 27869B，多 `pages/settings` |
| **G2** | `C:\Users\Zhun\AppData\Local\Temp\gt_tool_251104E` | 2025-11-04 分包（只有 `common/js`、`pages`、`App.vue`、`manifest.json`、`pages.json`），`index.vue` 2264 行 |
| **APK-L** | `L\unpackage\release\apk\GTtool(186gn)_250314a.apk` | **2025-03-14 构建**的发布 APK，`assets/apps/__UNI__35CBC34/www/` 内含 `static/file/` 5 个固件文件 |
| **WGT** | `L\unpackage\cache\wgt\__UNI__35CBC34\` | 与 APK-L 同一次构建（10-04 前）的 WGT 产物 |
| **DEV-DIST** | `L\unpackage\dist\dev\app-plus\` | 2025-10-05 的 dev 构建产物（有 JSZip 代码、无固件文件） |

**重要前提**：L 的源码 mtime（2025-10-04/10-09）晚于仓库里唯一的发布 APK（2025-03-14）。`WGT\app-service.js` 里 **没有** `JSZip`/`dfu_import` 字样（0 次），而 `DEV-DIST\app-service.js` 里有（JSZip 12 次、jszip 2 次、dfu_import 1 次）——说明**仓库内 APK-L 是用 3 月份的旧 App 打的，和 10 月源码不是同一版本**。引用「发布 APK 行为」时要小心，见 §2.4。

---

## 1. `L\pages\index\index.vue` 全量：UI 状态机、进度、连接/扫描/断开/失败恢复

### 1.1 页面骨架与数据字段

模板三段式：`toast`（4-23）→ `currentPage==='main'`（24-106）→ `v-else` 即扫描页（108-144）→ 全局 `loadingOverlay`（147-155）。**没有成功页/结果页**。

`data()`（167-194）：

| 字段 | 初值 | 真实用途 | 结论 |
|---|---|---|---|
| `gmDfu` | `new gmDFU()` | 页面持有 DFU 单例，computed 直接读它的 `upProgress` | 活 |
| `devList` | `[]` | 扫描列表；元素是 `uni.onBluetoothDeviceFound` 的原始设备对象（`name/deviceId/RSSI/status`） | 活 |
| `devInfo` | `''`（字符串！） | 连接成功后替换为设备对象；模板与逻辑用 truthy 判断 | 活，但类型前后不一致 |
| `hostInfo` | `''` | 仅在 `listenDecInfo` 内写/清（418、473），**模板与流程均不读** | **死字段** |
| `dfuing` | `false` | 唯一控制「升级进行中」与 `canStartDfu` | 活 |
| `dfuMode` | `0` | 只在 407/411/414 赋值、422 打日志；**没有任何流程读它** | **死字段**（另见 legacy_runtime_notes §4.4） |
| `showList` | `false` | 只在 483/536 赋值，**模板未引用** | **死字段** |
| `customPackageImported` | `false` | 影响选择包按钮文案（236）与 `startDfu` 的判断（616 处读的是 `gmDfu.customPackageReady`） | 半活 |
| `firmwareFile` | `null` | 按钮文案（233-234） | 活 |
| `isScanning` | `false` | 扫描页雷达动画 + 顶部状态 chip | 活 |
| `currentPage` | `'main'` | 主/扫描页切换 | 活 |
| `toast/toastTimer/logs/logScrollTop/loadingOverlay` | — | 自绘 toast、日志浮层、加载浮层 | 活（加载浮层实际不可见，见 §1.3） |

`onLoad`（282-290）注册 3 个回调 + `CCarDev.devInit()` + `uni.$on('loading:show'/'hide')`；`onUnload`（291-303）只清 `find_dev_timer_id`、`toastTimer` 并 `uni.$off`。

### 1.2 computed 映射、进度环数学、成功态真相

- `progressPercent`（196-201）= `gmDfu.upProgress` 截断到 0..100 后四舍五入；`otaProgress` 直接转发（202-204）。
- `otaState`（205-213）：**先判 `>=100 → 'success'`，再判 `dfuing → 'uploading'`，否则 `'idle'`**。
- `progressRingOffset`（247-250）：`339.29 - pct/100*339.29`。`339.29 = 2π×54`（模板 `r="54"`，37 行），`stroke-dasharray="339.29"`、SVG `rotate(-90deg)`（929-933）、`transition: stroke-dashoffset .3s linear`（944）。
- 步进值（来自 `gmDFU.js`，非本文件）：`5→8→12→15→20`，之后每 2048B 块 `+3` 且 `<90` 才加（388-389），发完置 `90→95→100`（404/422/439）。
- **成功态不可达（真 bug）**：模板只有 `v-if="otaState==='uploading'"`（34）与 `v-else-if="devInfo"`（42）两个分支。当进度到 100，`otaState` 立即变 `'success'` → 进度环整块被移除；若 `devInfo` 仍存在则显示 `READY`，若已断开则显示空态上传图标。因此：
  - `progressStatusText` 里的 `'升级成功！设备即将重启。'`（258-260）**永不显示**；
  - `progressRingColor`/`progressTextColor` 的 `success` 分支（251-256）**永不生效**；
  - 连 `progressStatusText` 的 `'准备中...'`（264）也只在 uploading 分支内被调用，即永不显示。
- 反过来，`dfuing` 在成功/失败时**没有任何回调复位**（见 §1.7），所以「100%」通常维持不到一帧就被断连事件清零（`handleDisconnect` 475-476 把 `upProgress=0`），UI 观感是「进度环闪一下 → 直接回未连接/READY」。

**移植提醒**：GTMAP2 的状态机不能照抄「upProgress 既当传输进度又当成功标志」，必须由 DFU 引擎显式上报 `success/failure`（G3 的 `setStatusReporter` 就是补这个，见 §2.5）。

### 1.3 模板分支的三个「看起来有、实际没有」

1. **loading 浮层实际不可见**：模板 `v-if="loadingOverlay.show"` 只挂静态 class `loading-overlay`（147），而 CSS 里该 class 固定 `visibility: hidden; opacity: 0;`（1190-1205，关键 1203-1204），**没有任何 `.show`/动态 class 把它改成 visible**。→ `showLoadingOverlay('连接蓝牙'…)`（552）、`('导入固件包')`（578）、`('升级固件')`（614）全都白调；G3 同款 CSS（`G3\pages\index\index.vue:2263-2278`，同样 `visibility:hidden`）说明这不是 L 独有。用户实际只能看到自绘 toast 和日志浮层。
2. **「开始升级」按钮的 disabled 是 CSS 级、不是逻辑级**：`!canStartDfu` 时挂 `is-disabled`（85），CSS 为 `opacity:.55; pointer-events:none`（1013-1016）。→ `handleStartDfu`（444-453）里两条防御性 toast（"请先连接设备"/"正在升级，请稍候"）**点不出来**，属于不可达分支。
3. **浮层不挡操作**：容器 `pointer-events:none`（1200），只有小盒子 `pointer-events:auto`（1218）；且浮层出现时三个 action 按钮没有任何禁用。→ 连接/导入/解析期间用户仍可点「搜索设备」「选择固件包」「开始升级」，出现并发流程（`importZipPackage` 与 `startDfu` 同时跑、两次 `openFileManager` 覆盖同一个 `onActivityResult`，见 §3.1）。

### 1.4 扫描（startFindDev / closeDevList / chooseDev 的分支与真实行为）

`startFindDev`（481-531）逐行事实：

- 置 `isScanning=true; showList=true; devList=[]`（482-484；`showList` 无人读）；
- **直接调 `uni.closeBluetoothAdapter()` 再 `uni.openBluetoothAdapter()`**（486-487）——绕过了 `CBlueTooth.openBluetoothAdapter()`。这一步会断开当前连接、并使 `CBlueTooth` 里注册的全局回调（`onBLECharacteristicValueChange` 等）处于「可能已被运行时清空」的状态，但页面**没有重新订阅**；`CBlueTooth.startListenBleRecvData()` 只在 `openBluetoothAdapter` 成功分支里调（`Bluetooth.js:57`）。→ 见 §6 风险 R8（标「推断，需实测」）。
- `uni.startBluetoothDevicesDiscovery({ services: ['1521'], allowDuplicatesKey: true })`（488-491）：服务过滤用的是 **4 位短 UUID 字符串**，且未设 `interval`；uni-app/Android 对短 UUID 的展开行为未见保证（推断：能扫到说明运行时做了兼容；移植不能照抄，应用完整 128 位 UUID 或干脆不过滤）。
- **TTL 机制**：`find_dev_timer_id = setInterval(..., 120)`（493-503）每 120ms 遍历 `devList`，`status = (status||0)-1`，`status<=0` 即删。新设备入列时 `status=40`（516）→ **TTL≈40×120ms=4.8s**；已有设备再次上报只刷新 `status=40` 与 `RSSI`（526-528）。
- 过滤（506-524）：`result.devices[0]` 只取第一个；`!devices.name` 丢弃；`name.startsWith('DEV-')` 才收；**首次入列要求 `RSSI >= -70`**（515），之后即使更弱也会保留（只更新 RSSI）。→ 弱信号设备「永远不出现」，且列表会在 4.8s 后自己消失，UI 没有任何「扫描完成」态（`scanStatusText` 恒为「正在扫描…」，`deviceEmptyHint` 275-277 同理）。
- **监听器累积**：每次 `startFindDev` 都 `uni.onBluetoothDeviceFound(...)`（504），全文件没有 `uni.offBluetoothDeviceFound`。→ 反复进出扫描页会挂多个回调（每个都改 `this.devList`），表现为重复日志/偶发列表抖动；这是真泄漏。
- `closeDevList`（532-543）：`showList=false; isScanning=false; stopBluetoothDevicesDiscovery(); clearInterval(find_dev_timer_id)`。**不注销 `onBluetoothDeviceFound`**，也不清 `devList`。
- `chooseDev`（544-576）：`closeDevList()` → toast「正在连接设备」→ `showLoadingOverlay('连接蓝牙', name)`（实际不可见）→ `CCarDev.connect(deviceId).then(...)`。
  - 成功分支：`await CCarDev.sendKey(deviceId)`（555）→ `hideLoadingOverlay()` → toast「连接成功」→ **`this.devInfo = devInfo`（558）** → `await CCarDev.getBleVer(deviceId)`（559，即 0xa3，最长 3s 超时，见 §4）→ `currentPage='main'`。
  - 失败分支：toast「连接失败，请重试」（2600ms, error）+ 日志（566-573）。
  - 无 `.catch()`；`CCarDev.connect` 内部对失败也 `resolve`（`CarDev.js:197-200`），所以不会挂 pending；但 `sendKey`/`getBleVer` 抛错会变成未处理 rejection，`loadingOverlay.show` 可能残留（虽然不可见）。
- **时序副作用**：`devInfo` 在 555-558 之后才赋值，而 `listenConnect`（383-399）只在 `this.devInfo && info.deviceId===this.devInfo.deviceId` 时才响应。→ 建立连接期间的 `onBLEConnectionStateChange(connected=true)` 到达时 `devInfo` 还是 `''`，**「设备连接成功」toast 分支（394-397）在首连路径上永远不触发**（只有 chooseDev 自己的 toast）；同一窗口内若掉线也不会走 `handleDisconnect(false)`，状态残留。

### 1.5 `listenConnect` / `listenDecInfo` / 蓝牙适配器

- `listenConnect`（383-399）：任何设备的连接状态变化都进来；判断 `this.devInfo.deviceId` 相等后：断开 → 日志 + `handleDisconnect(false)` + toast「蓝牙连接已断开」（warning, 2600ms）；连上 → toast「设备连接成功」（1800ms）。**这是 DFU 成功/失败后 UI 复位的唯一入口**（见 §1.7）。
- `listenDecInfo`（400-424）：
  - `let hostInfo = info.hostInfo` → `blePackVer = hostInfo.blePackVer` → **无 null/类型保护**。正常路径里 `CCarDev.connect` 已把 `hostInfo.blePackVer` 初始化为 `''`（`CarDev.js:161-168`），所以不崩；但任何非 CarDev 来源的 devInfo（或 0xaa 先到）都会因 `undefined.slice` 抛 TypeError（推断：L 只发 0xa3，且 0xaa 分支写错字段，所以当前版本恰好不触发）。
  - 版本映射：`type = blePackVer.slice(0,4)`；`'nRF5'→dfuMode=-1`、`'gmjs-250213a'→2`、其它 `gmjs→1`；同时把 `hostInfo.blePackVer` **改写**成 `jc187_25_000153a / jc187_25_000021a / jc187_25_000005a`（406-416）。→ 这些 `jc187_*` 是给「固件包版本匹配」用的假名，但 L 中 `gmDFU` 完全没读这个字段（§4 会看到 L 只按 0x03 回包选 bank），故改写无消费者。
  - **L 里该回调实际只收到 0xa3 回包**，而 0xa3 只写 `hostInfo.hostPackVer`（`CarDev.js:79`），`blePackVer` 永远是 `''` → 三个分支全部不命中，`dfuMode` 恒 0，日志里 `firmware` 恒空。
  - G3 修了这些：`if (!info) return`、`incomingHostInfo || {}`、`...merge`、`else dfuMode=0`、保留 `blePackVerRaw/hostPackVerRaw`（`G3\pages\index\index.vue:880-941`）。移植应以 G3 为基线。
- `listenBlueAdap`（372-382）只打日志。

### 1.6 断开按钮的真实行为（`CarDev.disConnect` 的 findIndex 错误 → 实际不断开）

**代码**：

- 页面：`scanButtonText`（241-243）在已连接时显示「断开连接」；`scanButtonClass`（244-246）给红色 `scan-danger`；点击走 `handleScanButtonClick`（425-432）→ `handleDisconnect()`（464-480）。
- `handleDisconnect`（464-480）：`CCarDev.disConnect(currentDevice.deviceId)`（471）→ 本地 `devInfo=''`、`hostInfo=''`、`dfuing=false`、`gmDfu.downProgress=0`、`gmDfu.upProgress=0`（472-476）→ toast「已断开连接」（2200ms, info）。**不返回值、不校验 disConnect 结果、不清 `find_dev_timer_id`、不停任何 gmDFU 定时器**。
- `CarDev.disConnect`（`CarDev.js:218-230`）：
  ```js
  let devList = this.devList
  let devIndex = devList.findIndex(x => x.deviceId == deviceId)   // CarDev.js:220
  if (devIndex == -1) return false
  let bleInfo = devList[devIndex]
  if (bleInfo.bleConnect == false) return {errCode:0,...}
  let res = await this.blueTooth.closeConnect()
  ```
  `CCarDev.devList` 的元素结构是 `{ bleInfo:{...}, hostInfo:{...} }`（`CarDev.js:151-169`、`connect` 里 `devList[devIndex]=devInfo`），**顶层没有 `deviceId`**，所以 `devIndex` 恒为 `-1` → **直接 `return false`，永远不会执行 `closeConnect()`**。

**影响（移植必看）**：

1. 「断开连接」按钮**只改 UI 状态，不真正断开 BLE**。设备侧连接、NUS 订阅、以及（若在升级中）DFU CC 订阅全部残留。
2. 直到下一次点「搜索设备」→ `startFindDev` 里的 `uni.closeBluetoothAdapter()`（486）才把链路真正关掉。所以「断开→搜索」能恢复，但「只断开、不搜索」时手机与设备一直连着（耗电、设备可能停在 DFU/不可广播状态）。
3. 本地已 `devInfo=''`，此后 `listenConnect` 的保护条件不成立 → **被动断开事件被忽略**，不会再有「蓝牙连接已断开」toast，也不会二次复位。
4. 因为 `dfuing/upProgress` 被本地清零，而 `gmDFU` 的内部循环/定时器仍在跑（§1.7），`canStartDfu`（278-280）立刻变 true → 用户可以**在旧 DFU 未结束时再点「开始升级」**，`devInit` 重新注入回调并再起一套流程 → 两套状态机同时写同一个 `gmDFU` 实例（`dfuCcCmd/sendBinOffset/dfuing`），必乱。
5. `gmDFU` 自身失败分支是直接 `blueTooth.closeConnect()`（`gmDFU.js:259/301/318/...`），**不经过 `CCarDev.disConnect`**，所以 DFU 内部断开是有效的；坏掉的只有「UI 手动断开」这一条路径。这也解释了为什么工具日常能用、但手动断开像失灵。

### 1.7 失败/重试：`dfuing` 的复位点、loading 开关、toast 文案

**`dfuing` 全生命周期**（全文件仅 6 处）：

| 行 | 动作 | 备注 |
|---|---|---|
| 605 | `startDfu` 内置 true | 入口 |
| 630 | 固件解析失败置 false | **唯一主动失败复位** |
| 474 | `handleDisconnect` 置 false | 依赖断连事件或用户点断开 |
| 601-604 | `startDfu` 内 `if (this.dfuing) return` | 防重入，但会被 §1.6-4 绕过 |

**没有** `gmDFU → 页面` 的成功/失败回调：L 的 `gmDFU` 没有 `setStatusReporter`/事件订阅，页面只能靠 `gmDfu.upProgress` 变化和 **BLE 断连事件**反推。而 `gmDFU` 在：
- 每一步失败：`blueTooth.closeConnect()` + 被禁用（`SUPPRESS_NATIVE_LOADING_TOAST=true`）的原生 toast（`gmDFU.js:258-267/301/318/335/352/369/394/409/427/440`）；
- 成功：`upProgress=100; blueTooth.closeConnect(); 原生toast(5400ms)`（`gmDFU.js:438-446`）；
- 每一步超时（20s，`dfu_recv_dat_time_out=200` × 100ms）：只 `uni.showToast`（**没被 suppress**，`gmDFU.js:273-282`）并 `clearInterval`，**既不 closeConnect 也不复位进度**。

→ UI 的实际失败表现是：进度停住 → 若 `closeConnect` 触发 `onBLEConnectionStateChange(false)` → `listenConnect` 走 `handleDisconnect(false)`，toast 是**通用**「蓝牙连接已断开」（warning），**看不到「修改 gap 失败/同步固件信息失败」等真正原因**；若某次 `closeConnect` 没有回调（例如链路已断、或状态事件被 §1.4 的 adapter close 影响），`dfuing` 永远 true，按钮 CSS 禁用，只能靠手动断开（而它又不断开，见 §1.6）或杀进程恢复——这就是「失败后像卡死」的机制。

**loading overlay 的真实开关**（虽然不可见）：`importZipPackage` 578→583/592；`chooseDev` 552→556/566；`startDfu` 614→623/631。全部配对，无泄漏（`onUnload` 302 也兜底 hide）。

**toast 文案/时长速查**（移植时可对齐文案，不建议照抄时长）：

| 触发 | 文案 | 时长/类型 | 行 |
|---|---|---|---|
| 扫描/连接中 | 正在连接设备 | 2000 info | 551 |
| 连接成功 | 连接成功 | 1800 success | 557 |
| 连接失败 | 连接失败，请重试 | 2600 error | 567 |
| 导入成功 | 固件包导入成功 | 2000 success | 587 |
| 导入失败 | `导入失败: <errMsg>` | 3200 error | 593 |
| 解析成功 | 固件解析成功 | 2000 success | 624 |
| 解析失败 | 固件解析失败 | 3200 error | 632 |
| 手动断开 | 已断开连接 | 2200 info | 478 |
| 被动断开 | 蓝牙连接已断开 | 2600 warning | 393 |
| 连接成功（事件路径，实际不触发） | 设备连接成功 | 1800 success | 396 |
| 版本/固件名 | 无 | — | 日志里 firmware 恒空（§1.5） |

日志：`appendLog`（305-334）内存 80 行（164）、`logScrollTop = logs.length*28`（332）但实际行高约 `11px×1.4≈15.4`（886-896）→ 滚动位置超调（无害，但说明这块没实测过）；`.log-overlay` 为 `pointer-events:none`（873）。**没有任何持久化日志/文件日志**，现场排障只能看控制台。

### 1.8 `startDfu`（600-642）细节（页面侧）

- 进入即复位 `upProgress/downProgress/sendBinOffset/dfuCcCmd/dfuCcVal`（606-611）+ `showLoadingOverlay('升级固件','正在解析固件包')`（614，实际不可见）。
- 选择包：`gmDfu.customPackageReady ? dfuAnalyzeFile(customPackagePath) : dfuAnalyzeFile()`（615-620）。
- 成功：toast「固件解析成功」→ `await gmDfu.devInit(CCarDev.blueTooth, 50)`（626）→ `gmDfu.startDfu()`（627）→ 日志「DFU 升级已启动」（628）。
  - **注意**：`gmDFU.devInit` 内部第 188 行已经调了一次 `startDfu()`，第 189 行 `return resolve(res)` 引用未定义符号 → `await` 抛 ReferenceError → **627/628 永不执行**。这正是 legacy_runtime_notes 的「双启动陷阱」；本笔记补充 App 侧视角：`devInit(..., 50)` 的 `50` 是 `bleVer` 形参（`gmDFU.js:173/176`），而 `gmDFU.bleVer` 全文件只赋值不读取 → 传 50 无意义（死参数）。
- 解析失败：`dfuing=false` + toast「固件解析失败」+ 日志 + `if (this.devInfo) CCarDev.disConnect(...)`（637-639）。由于 §1.6 的 findIndex bug，**这次 disConnect 也是空操作** → 页面仍显示已连接（`devInfo` 未清），但实际链路可能仍正常（因为只解析失败，未连设备操作），下次升级会重进 `devInit`（会重新注入回调，问题不大）。

### 1.9 死字段/死方法清单（全量）

| 符号 | 位置 | 证据 |
|---|---|---|
| `showList` | 177 定义、483/536 赋值 | 模板无引用 → 改名「死状态」 |
| `dfuMode` | 174 定义、407/411/414 赋值、422 打日志 | 无任何条件/流程读取（G2/G3 也基本只用于日志/设置页） |
| `hostInfo`（页面 data） | 172 定义、418 赋值、473 清空 | 模板/流程不读（`listenDecInfo` 内部用的是局部变量同名字段） |
| `progressDescription` | 266-274 | 仅定义，模板无引用 |
| `stopgetrssi` / `getrssi` | 364-371 | 仅定义，无 `@click`、无内部调用（发送 `0xfa 00/01`；G3 同款也是死代码，`G3:index.vue:846/850`） |
| `handleExternalLoadingShow/Hide` + `uni.$on('loading:show')` | 287-288、335-348 | `gmDFU` 里 `SUPPRESS_LOADING_OVERLAY=true`（`gmDFU.js:58`）→ 事件永不发出 → 死链路 |
| `onUnload` 里的 `uni.$off` | 300-301 | 同上，注册了但事件源不存在 |
| `readyText` | 223-225 | 恒返回 `'READY'`（常量），模板 42 行使用 → 活着但无信息量 |

---

## 2. Android 侧真实配置：manifest.json / pages.json / App.vue / main.js / launch.json

### 2.1 源码 `manifest.json`（L，120 行）

| 项 | 值 / 行号 | 说明 |
|---|---|---|
| 应用名 | `gt_tool`（2） | G3 改为 `gtota工具`（`G3\manifest.json:2`），G2 为 `gt_tool251026beta` |
| appid | `__UNI__35CBC34`（3） | G3/G2 为 `__UNI__4E1911C` |
| versionName/versionCode | `1.0.0` / `100`（5-6） | APK 实测一致 |
| transformPx | `false`（7） | px 不转 rpx，多屏缩放靠 CSS |
| app-plus.compilerVersion | `3`（12） | uni-app 编译器 3 |
| modules | `Bluetooth`、`Geolocation`（20-23） | **Geolocation 完全没用到**（全源码无 `uni.getLocation`）；多申请权限/模块 |
| android.permissions | 28-44，15 条 | **没有 BLUETOOTH/BLUETOOTH_SCAN/BLUETOOTH_CONNECT/ACCESS_FINE_LOCATION**；全是默认模板权限（CAMERA/READ_PHONE_STATE/READ_LOGS/GET_ACCOUNTS/WRITE_SETTINGS…） |
| abiFilters | `armeabi-v7a, arm64-v8a, x86`（45） | 无 `x86_64` |
| **minSdkVersion / targetSdkVersion / packagename** | **不存在** | 源码 manifest 不携带这些；由 HBuilderX 打包/云证书配置决定（见 §2.2） |
| 其它 | splash、icons、geolocation sdkConfigs、uniStatistics=false、vueVersion=3（119） | — |

`androidPrivacy.json`：`{"prompt":"template"}`（3 行）——隐私弹窗用模板默认，未定制。

`.hbuilderx/launch.json`（15 行）：内容是 **uniCloud（aliyun）启动配置**，与 Android 启动参数无关（`type:"uniCloud"`, `provider:"aliyun"`）→ 不要试图从这里找 package/SDK。

`pages.json`（22 行）：唯一路由 `pages/index/index`（3-13），`navigationStyle:custom`、`bounce:none`、`scrollIndicator:none`；globalStyle 标题 `GTtool`（17）。**L 没有 settings 页**；G3 增加 `pages/settings/settings`（`G3\pages.json:15`）。

`App.vue`（29 行）只有 launch/show/hide 三个 console.log；`main.js`（22 行）Vue3 `createSSRApp` 分支；`uni.promisify.adaptor.js`（13 行）把 uni 回调改成 Promise（`res[0] ? reject : resolve(res[1])`）——注意：**这让 `uni.closeBluetoothAdapter()` 等在失败时 reject**，而 `startFindDev` 486-487 直接 `await` 无 try/catch（见 §6 R9）。

### 2.2 APK-L 实测（`aapt2 dump badging/xmltree`，只读）

| 项 | 实测值 |
|---|---|
| package | **`com.gt.ble.tool`** |
| versionCode/Name | `100` / `1.0.0` |
| minSdkVersion / targetSdkVersion | **21 / 28** |
| compileSdkVersion | **23**（manifest 属性），但 `platformBuildVersionCode=35, platformBuildVersionName=15`（工具链声明与实际编译 SDK 不一致，DCloud 5+ 壳的常见现象） |
| native-code | `arm64-v8a armeabi-v7a x86` |
| application-label | `gt_tool` |
| 权限（节选，共 30+） | `BLUETOOTH`、`BLUETOOTH_ADMIN`、**`BLUETOOTH_SCAN`、`BLUETOOTH_CONNECT`**、`ACCESS_FINE_LOCATION`、`ACCESS_COARSE_LOCATION`、`READ/WRITE_EXTERNAL_STORAGE`、`READ_MEDIA_IMAGES/VIDEO/VISUAL_USER_SELECTED`、`INTERNET`、`INSTALL_PACKAGES`、`REQUEST_INSTALL_PACKAGES`、`WAKE_LOCK`、`READ_LOGS`…（15 条源码权限 + DCloud 5+ 模块自动注入） |
| uses-feature | `bluetooth`、`location`、`camera`、`faketouch`、`wifi`、`screen.portrait` |
| www 资产 | `assets/apps/__UNI__35CBC34/www/`：`app-service.js`(208277B)、`manifest.json`(3607B)、**`static/file/{config.txt,dfu_setting.dat,APP1.bin,APP2.bin,ImageUpdate.bin}`** |

**结论/影响**：
1. **源码 `manifest.json` 的权限列表不能当作「App 需要哪些权限」的依据**——BLE/定位权限是 DCloud 5+ Bluetooth 模块在打包时注入的。移植到 GTMAP2（原生 Kotlin）必须显式声明并在运行时申请 `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT`（API 31+）或 `ACCESS_FINE_LOCATION`（API ≤30）。
2. **包名 `com.gt.ble.tool` 不在源码里**，是 HBuilderX 云打包时填的（`unpackage/cache/apk/cmManifestCache.json` 里有一份加密的清单缓存，无法明文解析；`WGT\manifest.json` 里能读到 `"packagename":"com.gt.ble.tool"`）。→ 换机/换壳时包名由打包机决定，不能从 git 里追溯。
3. `targetSdk=28` 意味着：Android 9/10 上不需要 `BLUETOOTH_SCAN`；Android 12+ 由于 targetSdk<31 会走兼容路径，扫描仍依赖定位权限。老工具之所以「不申请蓝牙权限也能用」，靠的是 targetSdk 28 + HBuilderX 运行时自动申请定位权限（推断）；GTMAP2 若 targetSdk≥31 必须重做权限流程。
4. APK 里 `static/file/` 的 5 个文件 = 内置固件包，与 `gmDFU.dfuAnalyzeFile` 的默认路径 `_www/static/file`（`gmDFU.js:1007` → 运行期即 `_www/static/file`）完全对应。

### 2.3 打包工具链版本（时间线证据）

- `WGT\manifest.json`（单行 JSON，2025-03-14）：`"compilerVersion":"4.45"`、`"control":"uni-v3"`、`"vueVersion":"3"`、`"packagename":"com.gt.ble.tool"`、`adid:128870240408`。
- `DEV-DIST\manifest.json`（2025-10-05）：`"compilerVersion":"4.76"`（第 138 行）。**同一份源码用 4.45 和 4.76 各打过一次包**，说明仓库里既有旧 APK 也有新 dev 构建；对照行为时以 mtime 区分。
- `WGT\app-service.js` 无 JSZip/dfu_import 字样（0 次）→ **发布 APK 不含 10 月才加的「自定义固件包导入」功能**；`DEV-DIST\app-service.js` 有 JSZip(12)/jszip(2)/dfu_import(1) → 10-05 的 dev 构建才有。

### 2.4 G3（11-05）Android 配置差异（交叉核对）

- `G3\manifest.json` 与 L **除 name/appid 外逐行相同**（permissions/abiFilters/modules 完全一样）。
- G3 APK `G3\unpackage\release\apk\gttool251105a.apk`（11-05）实测：**package=`uni.app.UNI4E1911C`**（DCloud 默认包名，说明 11-05 打包时未填自定义包名，相对 L 是**回退**）、minSdk 21 / targetSdk 28（未升级）、compileSdkVersion 35、3 ABI、**`www/` 里没有 `static/file/`**（但 `G3\APP-SERVICE` 编译产物仍引用 `_www/static/file` 1 次）→ **G3 的 11-05 发布 APK 若直接走「默认固件包」会解析失败**（除非它把固件放到了别处/改用内置 zip；legacy_runtime_notes 提到 G3 分支有 `static/firmware/JC187-250213a.zip` 的另一个副本，我这份 11-05 树里 `static/` 只有 `logo.png`，二者需 Lead 统一口径）。移植时不要把「内置固件」当作必然存在，必须自带资产并做缺失兜底。
- G3 的 `Bluetooth.js` 增加了 Android 运行时权限流程（L 完全没有）：
  - `ensureBluetoothPermission()`（`G3\common\js\Bluetooth.js:112-151`）：`Build.VERSION.SDK_INT>=31` → 申请 `BLUETOOTH_SCAN + BLUETOOTH_CONNECT + ACCESS_FINE_LOCATION`，否则申请 `ACCESS_FINE_LOCATION + ACCESS_COARSE_LOCATION`（124-134）；
  - 失败/拒绝 → `promptBluetoothPermissionSettings()`（153-173）弹「去设置」→ `openSystemBluetoothSettings()`（175-206）跳 `ACTION_APPLICATION_DETAILS_SETTINGS` / `ACTION_BLUETOOTH_SETTINGS`；
  - `openBluetoothAdapter` 入口先 `await ensureBluetoothPermission()`（31），错误码 10005/auth 时提示（91-98）。
  - **这是移植时最值得直接参考的一段 App 侧逻辑**（L 没有，GTMAP2 必须自己写对）。
- G3 的 `gmDFU` 增加 `setStatusReporter/emitStatus/emitProgress/emitStage/emitLog/emitFailure/emitSuccess`（`G3\common\js\gmDFU.js:163-199`），页面 `handleDfuEvent` 消费（`G3\pages\index\index.vue:724-784`，注册在 521 行）→ 这才是「成功/失败 UI」的正确接线方式；L 完全没有这层。

---

## 3. `L\common\js\file.js`：选文件、读文件、解压、默认固件包

> 任务指定范围 320-636，但为说明 base64/解压链路，前面 1-320 也一并核对。

### 3.1 `openFileManager()`（324-406）：Android 文件选择器到底做了什么

逐段事实：

1. 先 `await requestPermission()`（327）→ 只申请 **`android.permission.READ_EXTERNAL_STORAGE`**（597-598），用 `plus.android.requestPermissions`；`deniedAlways` → reject `{code:2,'未授权且不再询问'}`（600-608），`deniedPresent` → reject `{code:1,'未授权'}`（609-618）。**没有任何 catch**：`openFileManager` 外层只有 `try{...}catch(e){reject(e)}`（402-404）→ 调用方 `gmDFU.importCustomPackage` 的 `try/catch` 会吞掉（`gmDFU.js:832-893`），返回 `errCode:-1,"发生异常: ..."`。
2. 通过 `plus.android.runtimeMainActivity()` 拿主 Activity（330），`plus.android.importClass('android.content.Intent')`（333），构造 **`Intent.ACTION_GET_CONTENT`**（337；注释 334-336 说明「OPEN_DOCUMENT 更适合频繁访问」但**实际用的是 GET_CONTENT**）、`addCategory(CATEGORY_OPENABLE)`（339）、`setType('*/*')`（341）、`putExtra(EXTRA_ALLOW_MULTIPLE, true)`（343）、**固定 `REQUEST_CODE = 1`**（345）。
3. **覆盖 `main.onActivityResult`**（347-396）：这是全局单例回调，`startActivityForResult` 之后整个 App 只有这一个处理器；任何其它插件/后续调用都会互相覆盖（推断：现有代码没有别的 onActivityResult 消费者，所以能用）。
4. 返回处理（357-379）：`code===RESULT_OK && requestCode===1` 才取文件；`data.getData()` 为空时走 `ClipData`（361-375，多选），否则单条 `getFilePath(main, Uri)`（377）。**取消（code≠RESULT_OK）时 `filePathList` 保持 `[]` 并照样 `resolve([])`**（381）→ 调用方必须处理空数组。
5. `getFilePath()`（413-476）：`DocumentsContract.isDocumentUri` 分支按 authority 分派 `getExternalDocument`(491-507)/`getMediaDocument`(512-528)/`getDownloadDocument`(533-552)，`content://` 走 `getDataColumn`(561-583) 查 `_data` 列，`file://` 直接 `Uri.getPath()`。
6. `startActivityForResult(intent, 1)`（400）。

**移植会踩的点**：

- 选择器是 **GET_CONTENT（不是 OpenDocument）**，返回 `content://`，然后靠 `_data` 列转真实路径。`_data` 在 **Android 10+ 分区存储** 下可能为 `null`/空串，云盘（Drive/OneDrive）provider 更是必然为空 → 得到 `''`。老 App 能工作是因为 `targetSdk=28`（10/11 上仍走 legacy 存储，`_data` 可用）；**GTMAP2 targetSdk 35 上必须改成 `ACTION_OPEN_DOCUMENT` + `ContentResolver.openInputStream` 拷贝到 App 私有目录**，不能再用 `_data`。
- `getDownloadDocument` 的 `if (id) return id`（540-542）：下载 provider 的 docId 形如 `msf:123`，split 后 `id='123'`，直接返回 `"123"` 作为路径 → **错路径**（边缘 case）。
- `getExternalDocument` 非 primary 分区用 `System.getenv('SECONDARY_STORAGE')`（503-505），该值常为 `null` → 拼出 `"null/xxx"`。
- `getFilePath` 在 API<19 的 `else` 分支引用未定义变量 `contentResolver`（466-468）→ 死代码（minSdk 21 不会走）。
- 多选虽然打开了，但 `gmDFU.importCustomPackage` **只取 `filePaths[0]`**（`gmDFU.js:842`）→ 多余选择被丢弃；UI 也没有多选提示。
- 固定 requestCode=1 + 覆盖 onActivityResult：如果用户在选文件时二次点击「选择固件包」（§1.3 已说明浮层不挡操作），第二次 `startActivityForResult` 会替换掉第一个回调；第一次的 Promise 永远 pending（`openFileManager` 的 resolve 只在 onActivityResult 里）→ `importZipPackage` 的 `await` 卡死、`loadingOverlay` 一直 show（虽然不可见）。**移植要加「选择器已打开」互斥锁**。

### 3.2 `fileReadTxt()`（182-247）：config.txt 的解析前提

- `plus.io.resolveLocalFileSystemURL(path)` → `entry.file` → `plus.io.FileReader.readAsText`（184-225）。
- 解析：`str.replace(/\ +/g,"").replace(/[\r]/g,"").replace(/[\n]/g,",")`（199）→ 去空格、去 `\r`、`\n` 变逗号 → `split(',')` → **硬编码取前 9 行**（201-218），每行 `split(':')[1]` 后 `parseInt(num,16)`。
- 含义：**config.txt 必须是「恰好 9 行、顺序固定、无注释、无空行、冒号后是 0xHEX」**。任何格式偏差（多一行注释/空行、tab 缩进、十进制值）→ `arry[i]` 越界或 `parseInt(undefined,16)=NaN` → 后续 `DataView.setUint32(NaN)` 静默写 0（`gmDFU.js:557-560`）→ 0x03 帧尺寸全错。移植时建议改成宽容解析（按 key 查表 + 校验）。
- `fileReadTxt` 返回 `{errCode, errMsg, data}`，`data` 是 `{APP1_START_ADDRESS: decimal, ...}` 9 个键。

### 3.3 `fileReadBinary()`（253-312）：base64 → Uint8Array 的真实细节

- `plus.io.FileReader.readAsDataURL(file)`（290）→ `e.target.result` 形如 `data:application/octet-stream;base64,AAAA...`。
- 解码：`arr = result.split(',')`；`mime = arr[0].match(/:(.*?);/)[1]`（270，**结果未使用**）；`bstr = atob(arr[1])`（271）；`u8arr = new Uint8Array(bstr.length)`；`while(n--) u8arr[n]=bstr.charCodeAt(n)`（272-276）。
- **返回值是嵌套对象**：`{errCode:0, errMsg, data:{fileName, size, data:u8arr, crc32}}`（279-288），`crc32 = getCrc32(u8arr)`（278）。
- 下游用法（`gmDFU.js`）：`that.app1_bin = ret.data`（1070）→ 后面 `app1_bin.size`、`app1_bin.data.slice()`（`gmDFU.js:643-653`）**正好对应这个嵌套结构**；`dfuset_dat.size`（595）/`dfuset_dat.data`（617）同理。**移植时不要误以为 `data` 是 `Uint8Array`**。
- `crc32` 字段算了但**没人用**（gmDFU 对整包不做 CRC 校验，只在 0x05 块级用 `getCrc32(sendBin)` 重算，`gmDFU.js:655`）。
- 大文件：`atob` 对 53KB 没问题；`readAsDataURL` 会把整文件编码成 base64（内存 ≈1.37×），两份固件 ~110KB，可接受。移植到 Kotlin 用 `File.readBytes()` 即可，注意 **CRC 变体必须与 `utils.js:getCrc32` 完全一致**（CRC-32/MPEG-2：poly 0x04C11DB7、init 0xFFFFFFFF、不反射、xorout 0，`utils.js:33-78`）。

### 3.4 解压：`plus.zip.decompress` vs JSZip 回退（真实可用性）

- `fileUnZip(zipPath, targetPath)`（121-139）：`plus.zip.decompress(zipPath, targetPath, success, fail)`；成功 `resolve({errCode:0})`；失败时 `console.warn` + **回退 `fileUnZipWithJSZip`**（129-137）；回退自身再失败 → `resolve({errCode:-1, errMsg:e})`（132-135，`errMsg` 是 native 错误对象而不是字符串）。
- `fileUnZipWithJSZip`（40-113）/`loadJSZip`（13-32）：动态插入 `<script src="./jszip/jszip.min.js">`（22-30），在 App 的 webview 里 `./` 相对 `_www/` → 解析为 **`_www/jszip/jszip.min.js`**。
- **JSZip 库在整棵 L 源码/依赖/产物中都不存在**：
  - `L\common`、`L\pages`、`L\static` 无 `jszip*` 文件；
  - `L\node_modules` 只有 `crypto-js`（`package.json` 也只有 `crypto-js`，`package-lock.json` 同）；
  - 源码树、WGT、APK 都没有 `jszip/` 目录。
  → `script.onerror` 必触发 → `loadJSZip` reject → `fileUnZipWithJSZip` 返回 `errCode:-1`。**JSZip 回退是死代码**；Android 上唯一可用的是 `plus.zip.decompress`。
- 另外回退实现本身也不可靠（即使补上库）：`targetPath` 目录创建分支写死 `_doc/` 前缀（70-73），写文件时用 `new Blob([fileData])` + `plus.io`（92-93），不处理 zip 内子目录（`getFile(fileName)` 不支持 `a/b.bin`，83/88），路径分隔符混用 `/`。**移植时直接忽略它**。
- `dfuAnalyzeFile` 的解压路径：`basePath.endsWith('.zip')` → `dfuUnZipFile(basePath)` → 固定解压到 **`_doc/dfu_file`**（`gmDFU.js:975`、`1025-1034`）。→ **zip 必须是「平铺 5 个文件在根目录」**；若 zip 里多一层文件夹（`firmware/config.txt`），解压后读 `_doc/dfu_file/config.txt` 会失败（`gmDFU.js:1038-1045`）。导入自定义包时 `clearDocDir('_doc/dfu_file')` 先清空（`gmDFU.js:825-831/863`），但**清空是 `removeRecursively` 且失败也 resolve(true)**（828-830）→ 旧文件可能残留，出现「新包解析出旧值」的脏读风险（推断）。

### 3.5 默认固件包 `_www/static/file`：源码树没有、APK 里有

- 源码：`L\static\` **只有 `logo.png`**（4023B）；`L\旧版源代码\` 也没有；全源码无 `.gitignore` 可解释。
- 构建产物：
  - `WGT\static\file\`：`APP1.bin`(53116B)、`APP2.bin`(53428B)、`ImageUpdate.bin`(14964B)、`config.txt`(276B)、`dfu_setting.dat`(116B)；
  - `APK-L` 内 `assets/apps/__UNI__35CBC34/www/static/file/` 同样 5 个文件，字节数一致；
  - `WGT\app-service.js` 中 `_www/static/file` 出现 **5 次**（5 个文件路径），`DEV-DIST\app-service.js` 出现 1 次（新版是 `basePath + "/config.txt"` 拼接，字面量只剩 base）。
- **`DEV-DIST`（10-05）的 `app-plus/static/` 只有 `logo.png`** → 用当前源码重新打包，**内置固件包不会存在**，`dfuAnalyzeFile()` 默认路径会在读 `config.txt` 时失败（`gmDFU.js:1038-1044`，返回「解析文件 config.txt 失败」）。
- 内容事实（`WGT\static\file` 实测）：
  - `config.txt`（9 行，`K : 0xV` 格式）：`APP1_START_ADDRESS=0x01004000, APP1_VERSION=2, APP1_SIZE=0xcf7c(=53116)`；`APP2_START_ADDRESS=0x01020000, APP2_VERSION=2, APP2_SIZE=0xd0b4(=53428)`；`IMAGE_UPDATE_START_ADDRESS=0x0103c000, IMAGE_UPDATE_VERSION=2, IMAGE_UPDATE_SIZE=0x3a74(=14964)`；**SIZE 与文件字节数逐一吻合**。
  - `dfu_setting.dat` 116B，HEX 头：`58 04 95 35 00 40 00 01 7c cf 00 00 95 fb c4 87 02 00 00 00 ...`（结构体语义见 ns_ius_protocol_notes §7）。
  - `APP1.bin` 头 32B：`38 78 00 20 e5 40 00 01 ed 40 00 01 ef 40 00 01 00*16`（ARM Cortex-M 向量表：初始 SP=0x20007838，Reset=0x010040e5，与 `APP1_START_ADDRESS=0x01004000` 自洽）。
  - `ImageUpdate.bin` 头 32B：`10 56 00 20 e9 c0 03 01 f1 c0 03 01 f3 c0 03 01 ...`（SP=0x20005610，Reset=0x0103c0e9，与 `IMAGE_UPDATE_START_ADDRESS=0x0103c000` 自洽）。
  - 指纹（供移植做内置包一致性校验；CRC 为 `utils.js` 同款 CRC-32/MPEG-2）：

    | 文件 | size | CRC32/MPEG-2 | SHA-256 前 32 hex |
    |---|---|---|---|
    | `config.txt` | 276 | `0xCB35A71A` | `c7b72b37a1b33582d1f1b05c5aef962c` |
    | `dfu_setting.dat` | 116 | `0xC176CF37` | `8f5530081bef197c7097c3fe4d1c4cc6` |
    | `APP1.bin` | 53116 | `0x87C4FB95` | `4709a0a3b7f8fd1ada032d265c09e35f` |
    | `APP2.bin` | 53428 | `0xEE2EF947` | `c5f28e78caaa6fe539d8b86dfa75a866` |
    | `ImageUpdate.bin` | 14964 | `0x6A6404AF` | `772cf277754e8ced6f2d1805d0d41fcd` |

  - `dfu_setting.dat` 里 `7c cf 00 00`（=53116）也出现在 `APP1_SIZE` 位置附近，可交叉校验包一致性（详见协议笔记 §7）。
- **导入自定义包的落地路径**（`gmDFU.js:813-894`）：选择 → 校验扩展名 `.zip`（844-849，**在「转换后的路径」上做 `toLowerCase().endsWith('.zip')`**，若 `_data` 为空串/内容路径不含扩展名会直接返回「请选择zip格式的固件包」；若 `sourcePath` 为 `undefined` 则 844 行直接抛异常，被 887 catch 成 `errCode:-1`）→ 复制到 `_doc/dfu_import_<ts>.zip`（850-857）→ `clearDocDir('_doc/dfu_file')` → `dfuAnalyzeFile(targetPath)`（解压到 `_doc/dfu_file` 再解析）→ 成功置 `customPackageReady=true`、`customPackagePath='_doc/dfu_file'`、`customPackageBaseDir='_doc/dfu_file'`（875-877）→ 返回 `{data:{path,name:fileName,baseDir}}`。
- **UI 显示的是重命名后的包名**：`index.vue:585-586` 取 `res.data.name`（= `dfu_import_<ts>.zip`），不是用户原文件名 → 用户看到一串时间戳命名（移植时应显示原文件名）。

---

## 4. `L\common\js\CarDev.js` / `Bluetooth.js`：recvData 字节布局与 0x10 / 0xa3 / 0xaa 帧格式

> CC/RC 的 DFU 命令帧（0x01-0x07）与 0x03 响应布局见 `ns_ius_protocol_notes.md` §4；本节只做 **NUS 通道（0x1521，串口透传服务）上「版本查询」这一族帧**的字节级整理，以及 App 侧解析的真实索引。

### 4.1 通道与回调接线

- NUS 服务识别：`services[i].uuid.slice(4,8)=='1521'`（`Bluetooth.js:362`）；特征选择：`properties.notify` → `notifyNusChId`，`properties.write` → `writeNusChId`（403-410），然后 `notifyBLECharacteristicValueChange(...notifyNusChId)`（411）。
- 统一接收：`uni.onBLECharacteristicValueChange` 全局唯一入口（`Bluetooth.js:576-590`）：
  - `res.serviceId.slice(0,8)=='11110001'` → DFU 回调 `_gmDfuRecvCallback(that.dfuParent, res.value, strHex)`（577-583）；
  - `res.serviceId.slice(4,8)=='1521'` → NUS 回调 `_recvCallback(that.devParent, res)`（584-589）。
  - 即：**DFU 服务（11110001-…）与 NUS（…-1521-…）靠 serviceId 子串区分**，写特征分别是 `dfuCcChId`（notify+write 合一的 CC）与 `dfuRcChId`（只 write 的 RC），见 `gmDfuGetBLEDeviceCharacteristics`（645-655）。
- 回调参数链：`owner` 是第一个参数 = `devParent`(CCarDev) 或 `dfuParent`(gmDFU)（`Bluetooth.js:581/587`）；`CarDev.recvData(owner,result)` 里 `owner.devList` 就是 `CCarDev.devList`（`CarDev.js:41-48`）。

### 4.2 `recvData` 解析门与各 case 的真实索引

解析前置门（`CarDev.js:50`）：`array[0]==0x05 && array[array.length-1]==0x0a`；不满足直接丢弃（含 `array[0]==67`('C') 的帧，45 行）。
`array[2]` 被当作**负载长度 L**使用（0x10/0xa3/0xaa 三个 case 内部按下标 3 起算，见下）。

| case | 代码行 | 字段写入 | 索引（按代码推导） |
|---|---|---|---|
| `0x10` | 53-69 | `bleVer=array[3]`、`upHostVer=array[4]`、`hostVer=array[5]`、`hostName=从 array[6] 起 len-3 个 ASCII`（56-61）、`bleInfo.queryCmd=array[1]` | 负载 = `[3]=bleVer, [4]=upHostVer, [5]=hostVer, [6..L+2]=hostName` |
| `0xa3` | 70-86 | `hostPackVer = xpstr+'-'+bbstr`（79）；`xpstr` 从 `array[3]` 起 `L-7` 字节（73-75）；`bbstr` 从 `array[L-4]` 起 7 字节（76-78）；`bleInfo.queryCmd=array[1]` | 负载 = `[3..L-5]` 版本段 + `[L-4..L+2]` 7 字节构建号 |
| `0xaa` | 87-103 | `blePackVer = xpstr+'-'+bbstr`（96）**同一套布局**；但第 97 行写的是 `owner.devList[devIndex].queryCmd = array[1]`（**漏了 `.bleInfo.`**） | 同 0xa3；**`bleInfo.queryCmd` 永远不更新** |
| default | 104-112 | `bleInfo.queryCmd=array[1]`、`bleInfo.queryValue=array[3]`、调 `_recvDataCallback` | 鉴权 ack（cmd=0x01）走这里 |

### 4.3 请求帧（App → 设备，NUS write 特征）

| 命令 | 代码 | 字节（按代码推导） | 长度 |
|---|---|---|---|
| 版本查询 `getDevInfo(cmd)`（cmd=0x10/0xa3/0xaa 通用） | `CarDev.js:332` | `05 00 <cmd> 01 01 00 00 0a` | **8** |
| 通用设置 `sendDat(cmd,val)`（RSSI 0xfa、锁 0x21、寻车 0x29 等） | `CarDev.js:365` | `05 00 <cmd> <val> 0a` | **5** |
| 配对 `bondBle`（iOS 蓝牙配对） | `CarDev.js:407` | `05 00 ab 01 0a` | **5** |
| 鉴权 `sendKey`（`getKeyArray(6)`） | `getKey.js:36-41` | `05 00 01` + `[time_hi(4) time_lo(4) otp(4)]` + `0a` | **16** |

**注意**：版本查询请求是 8 字节且**没有长度字段**，与 5 字节的 `sendDat` 结构不同（多出来的 `01 01 00 00`），不要按「统一 5 字节帧」移植（GTMAP2 现有帧若固定 5 字节，必须为查询命令单独建帧）。请求帧的 `05…0a` 外形与回包一致，设备若回显，`recvData` 会把它当回包解析（推断：实际设备不回声）。

### 4.4 回包帧（设备 → App）

统一外形（按代码推导）：

```
[0]=0x05   [1]=cmd   [2]=L   [3 .. L+2]=payload(L 字节)   [L+3]=0x0a
总长 = L + 4
```

- 代码只校验 **首字节 0x05、末字节 0x0a**，并用 `L=array[2]` 定位 payload；**不校验总长**（`CarDev.js:50-52`）。
- `L` 的定义由解析下标反推：0x10 校验 `L-3` 个名称字节（56）、0xa3/0xaa 校验 `L-7`+7（73/76、90/93），两者都要求 payload 从 3 到 `L+2` 共 L 字节 → 与「L=payload 长度」自洽。

**0x10 回包字段表**

| 偏移 | 字段 | 类型/长度 | 代码 |
|---|---|---|---|
| `[0]` | 帧头 0x05 | u8 | 50 |
| `[1]` | 命令 0x10 | u8 | 52 |
| `[2]` | 负载长度 L | u8 | 51 |
| `[3]` | `bleVer`（蓝牙版本） | u8 | 59 |
| `[4]` | `upHostVer`（升级主机版本） | u8 | 62 |
| `[5]` | `hostVer`（主机版本） | u8 | 61 |
| `[6..L+2]` | `hostName`，ASCII，长度 `L-3` | bytes | 56-58 |
| `[L+3]` | 帧尾 0x0a | u8 | 50 |

按代码推导示例（**非实测**，仅演示索引自洽）：`bleVer=1, upHostVer=2, hostVer=3, hostName="DEV-GT"` → L=3+6=9 →
`05 10 09 01 02 03 44 45 56 2D 47 54 0A`（13B = L+4），解析出 `hostName="DEV-GT"`。

**0xa3 / 0xaa 回包字段表（同构）**

| 偏移 | 字段 | 类型/长度 | 代码 |
|---|---|---|---|
| `[0]` | 0x05 | u8 | 50 |
| `[1]` | 0xa3（主机固件）或 0xaa（蓝牙固件） | u8 | 52 |
| `[2]` | L | u8 | 51 |
| `[3 .. L-5]` | 版本段（`xpstr`），ASCII，长度 `L-7` | bytes | 73-75 / 90-92 |
| `[L-4 .. L+2]` | 构建号段（`bbstr`），ASCII，**固定 7 字节** | bytes | 76-78 / 93-95 |
| `[L+3]` | 0x0a | u8 | 50 |

解析后 App **自己插入一个 `-`**：`hostPackVer = xpstr + '-' + bbstr`（79）/ `blePackVer = xpstr + '-' + bbstr`（96）。因此设备原始串里**不带连字符**（否则会变双 `--`），`index.vue` 才能用 `blePackVer === 'gmjs-250213a'` 精确比较（410）。

按代码推导示例（**非实测**）：若 0xa3 返回 `xpstr="gmjs"`, `bbstr="250213a"` → L=4+7=11=0x0B →
`05 A3 0B 67 6D 6A 73 32 35 30 32 31 33 61 0A`（15B = L+4）→ 解析 `hostPackVer="gmjs-250213a"`。
0xaa 同构（把 `[1]` 换成 `AA`，解析 `blePackVer`；device 侧若是 `"nRF5"+"250213a"` 则得 `nRF5-250213a`，`slice(0,4)=='nRF5'` 命中 `dfuMode=-1`）。
0x01 鉴权 ack 走 default 分支：`05 01 01 01 0A`（按 `sendDat` 外形推导，`queryValue=array[3]`）→ 只置 `queryCmd/queryValue`，`sendKey` 的轮询因此能看到 `0x01`。

### 4.5 读/写语义与等待模型（App 侧关键事实）

- `getDevInfo`（`CarDev.js:319-353`）：先 `bleInfo.queryCmd=0`（331），`sendData` 后 **50ms 轮询、最多 60 次（3s）**（337-347）；命中 `queryCmd==cmd` → `resolve(devList[devIndex])`；超时 `resolve(false)`。**`recvData` 对任何 `05…0a` 帧都会改写 `queryCmd`**（含 default），所以等待期间若来了一条无关帧（cmd 相同概率低），会误判成功。
- `getBleVer`（305-311）→ 0xa3；`getHostVer`（312-318）→ 0xaa；`getDevVersion`（295-304）→ 0x10。
  - **L 的 UI 只在连接后调 `getBleVer`（`index.vue:559`），0x10/0xaa 从不发送**；0x10 的 `hostName/bleVer` 因此永远是空（`CarDev.connect` 初始化值，161-168）。
  - G3 改为连续查三条（`G3\pages\index\index.vue:676-678`），其中 0xaa 因 §4.2 的 `queryCmd` 写错字段**必然 3s 超时**（legacy_runtime_notes §4.3-A11 已记录，此处给出字段级根因）。
- `sendKey`（231-264）：`sendData` 成功后启动 50ms×60 轮询 + **额外 200ms 定时器无条件 `resolve(true)`**（256-258）；两个「value 真/假」分支都 `resolve(true)`（245-248）→ **鉴权 ack 永远不影响结果**，200ms 后必返回 true；`devIndex==-1` 时 `resolve(false)` 后**没有 return**（236-237）→ 继续 `devList[-1].bleInfo` → TypeError（Promise reject，调用方 `chooseDev` 无 catch → 未处理 rejection）。→ 移植时**不能把 sendKey 的 resolve 当鉴权结果**，必须校验 ack 的 `queryValue`/设备行为。
- `connect`（148-217）：**成功时 `setTimeout(...,1000)` 才 resolve**（208-213）→ 连接 + 服务发现 + 订阅本身已耗 ~1.6s（500ms svc + 100ms char + 100ms notify + 1s），UI 的「正在连接」至少 1.6s。`fail` 分支 `err.code==-1`（已连接）按成功继续（`Bluetooth.js:302-338`）→ 这是「断开无效后再次连接仍能成功」的原因。
- `closeConnect`（`Bluetooth.js:540-555`）：用 `that.connectedDeviceId` 而不是入参 deviceId → 任何一次 `closeConnect` 都关「最后一次 connectTO 的设备」；对单设备场景无碍，但多设备/重连场景有风险。
- `disConnect`（218-230）：见 §1.6（恒 false）。
- 写节流：`sendData` 固定 20ms 延迟后写（`Bluetooth.js:514-535`）；DFU CC 25ms、RC 35ms（`Bluetooth.js:713-715/742-744`）；服务/特征/订阅各有 500/100/100ms 延迟（`Bluetooth.js:379/442/475`）；DFU 服务发现另加 500+200+200ms（`Bluetooth.js:625/668/692`）。这些都是「按经验凑的魔法延时」，移植到原生回调链后应改为事件驱动，但要保留物理上必要的「写完成→等待通知」间隔。

---

## 5. `L\OTA界面.html` 是否纯静态原型：**是**（给出证据）

文件 452 行、20,786B，与运行时 `pages/index/index.vue` 不同源（类名/文案/结构均不同）。证据：

1. **BLE 全是 mock**：`const MockAndroid = {...}`（166-218），内部 `mockDevices` 硬编码 4 台设备（169-174，`DEV-GT-Bike-01` 等，RSSI -45/-58/-80/-62）；`startScan` 用 `setInterval` 每 800ms 吐一台假设备（181-197）；`connect` 1.5s 后直接回调 `onConnectionStateChange(...,'connected')`（204-214）；`disconnect` 只 `console.log`（215-217）。**全文件没有 `uni.`/`plus.` 任何真实 API 调用**。
2. **OTA 进度是动画**：`handleStartDfu`（379-406）用 `requestAnimationFrame` 在 **4000ms** 内把 `otaProgress` 从 0 跑到 100，然后 `otaState='success'`（396），3s 后 `handleDisconnect(false)` 并复位（397-402）。没有任何协议/帧代码。
3. **选文件是假的**：`handleSelectFile` 直接 `firmwareFile.value={name:"firmware_v1.2.zip",size:123456}`（373-377）。
4. **依赖 CDN**：`<script src="https://cdn.tailwindcss.com">`（7）、`https://unpkg.com/vue@3/dist/vue.global.js`（8）、Google Fonts（9）——离线 Android 里不可用，只是浏览器里能跑的设计稿。
5. **但含 3 条「设计意图」线索**（移植可参考，不是协议证据）：
   - 权限清单：`['BLUETOOTH_SCAN','BLUETOOTH_CONNECT','ACCESS_FINE_LOCATION']`（298）——与 APK 实际注入的权限一致，说明**设计者知道新版 Android 权限模型**，但 L 的正式 `Bluetooth.js` 没有实现申请流程（G3 才补，见 §2.4）。
   - 成功流程：`success → 3s 后断开并复位`（396-402）——正式 `index.vue` 恰恰缺这个成功态/结果页（§1.2）。
   - 文案/布局差异：原型 `readyText` 会根据「是否选固件包」显示「升級準備就緒/請選擇固件包」（249-254），正式版恒为 `READY`（`index.vue:223-225`）。
6. 结论：**纯静态 UI 原型，不含任何运行时协议线索**（协议只在 `common/js` 里）；可作 UI 交互/文案参考，不能作为实现依据；另外它证明了 L 的 `index.vue` 是「原型 → 正式版」过程中丢了成功态。

---

## 6. 「文档没写、但移植会踩」的细节清单（24 条，含证据与影响）

> 标 ⚠ 的是 L 独有、已有笔记未覆盖或仅一笔带过的点；标 ♻ 的是与 legacy_runtime_notes 重叠但 App 侧补充了行号/影响面的点。
> 表内「影响」= 移植到 GTMAP2（原生 Kotlin）时的直接对策。

| # | 现象（App 侧事实） | 源码位置 | 对移植的影响 / 对策 |
|---|---|---|---|
| R1 ⚠ | **loading 浮层 CSS 写死 `visibility:hidden; opacity:0`，永远不可见** | `index.vue:147`、`1190-1205`（1203-1204）；G3 同款 `G3:index.vue:2263-2278` | 别把「有 loading UI」写进设计；L 的实际反馈只有 toast+日志。GTMAP2 的「解析/连接/升级」进度必须自己实现并真正可见 |
| R2 ⚠ | **成功态不可达**：`otaState==='success'` 没有对应模板分支，100% 时进度环直接消失；`'升级成功！设备即将重启。'` 永不显示 | `index.vue:34/42`（分支）、`205-213`（computed）、`257-260`（文案） | 必须由 OTA 引擎显式上报 success 并渲染结果页；不能照抄「upProgress=100 即成功」 |
| R3 ⚠ | **「开始升级」是 CSS 禁用**：`pointer-events:none`，导致 `handleStartDfu` 的两条防御 toast 不可达 | `index.vue:85`、`1013-1016`、`444-453` | 原生实现请用真实 disabled 状态 + 守卫，并把「未连接/升级中」作为可见状态而非静默拦截 |
| R4 ⚠ | **浮层不挡点击**：`pointer-events:none` 只在小盒子 auto；连接/导入/解析期间按钮仍可点 → 可并发 | `index.vue:1190-1220`（1200/1218）；`552/578/614` 与按钮 `@click` `76/85/94` | GTMAP2 必须有「进行中」互斥锁（连接/选文件/解析/DFU 各一个），否则复现双流程 |
| R5 ⚠ | **「断开连接」不真断开**：`disConnect` 用 `findIndex(x=>x.deviceId)`，但 devList 元素是 `{bleInfo,hostInfo}` → 恒 -1 → `return false`，`closeConnect()` 永不执行 | `CarDev.js:218-230`（220）；`index.vue:464-480`（471） | 移植时必须用「连接管理器持有 GATT 实例」直接 `close`；并区分「用户主动断开」与「DFU 内部断开」两条路径 |
| R6 ⚠ | 断开后的状态脱节：页面本地清 `devInfo/dfuing/upProgress` 但链路仍在；此后 `listenConnect` 因 `devInfo==''` 忽略被动断连 | `index.vue:472-476`、`383-399` | 断开必须等待 `onConnectionStateChange(false)` 再更新 UI，或显式置「disconnecting」状态 |
| R7 ⚠ | **升级中手动断开 → `dfuing=false` 但 gmDFU 循环仍在跑**；`canStartDfu` 立即变 true → 可二次启动，两套状态机共用同一实例 | `index.vue:464-480`、`600-604`、`605-611`；`gmDFU.js:456-483` | 需要 session/generation id + cancel 语义；「开始升级」必须绑定会话而非布尔量 |
| R8 ⚠ | **扫描用页面级 `uni.closeBluetoothAdapter/openBluetoothAdapter`**，绕过 `CBlueTooth`，且不重订阅 `onBLECharacteristicValueChange`；每次扫描都新增 `onBluetoothDeviceFound` 且从不 `off` | `index.vue:486-491`、`504`、`540-542`；`Bluetooth.js:57/576` | 原生实现应「扫描与连接解耦」：扫描只开 ScanCallback，不关闭 GATT；监听器生命周期与页面/会话绑定 |
| R9 ⚠ | `startFindDev` 的 `await uni.closeBluetoothAdapter()`/`openBluetoothAdapter()` **无 try/catch**；`uni.promisify.adaptor.js` 会把失败转成 reject（`res[0] ? reject`） | `index.vue:486-487`；`uni.promisify.adaptor.js:6-10` | 原生实现要处理蓝牙关闭/未授权/正在关闭三类异常，别留 unhandled rejection |
| R10 ⚠ | 扫描 TTL：`status=40`、120ms tick → **4.8s 消失**；仅首次入列校验 `RSSI>=-70`；无「扫描完成」态；只取 `devices[0]` | `index.vue:493-530`（515/516/526） | UI 需要「持续扫描/已发现列表/超时提示」；RSSI 过滤策略要重新设计（列表 TTl 4.8s 太短） |
| R11 ⚠ | `services:['1521']` 4 位短 UUID + `allowDuplicatesKey:true`，且未设 `interval` | `index.vue:488-491` | 原生用完整 UUID（`00001521-…`）或按名字过滤；`allowDuplicatesKey` 对应 Android ScanSettings 的重复上报策略 |
| R12 ⚠ | `chooseDev` 顺序：先 `await sendKey` 再 `devInfo=...`（558），再 `await getBleVer`（559）后才切页；连接成功的 state 事件在 `devInfo` 赋值前到达 → 事件路径的「设备连接成功」toast 永不触发，断连事件被忽略 | `index.vue:553-575` | 原生以「连接状态机」为准，UI 文案只由状态机驱动；不要在回调依赖尚未赋值的字段 |
| R13 ⚠ | `sendKey` 的 resolve **不代表鉴权成功**：200ms 定时器无条件 `resolve(true)`，ack 值两个分支都 true；`devIndex==-1` 分支缺 return 会 TypeError | `CarDev.js:231-264`（236-237/245-248/256-258） | 原生必须解析 0x01 ack 的 value 并做超时/错误码；鉴权失败不能继续 DFU |
| R14 ⚠ | 版本查询请求是 **8 字节** `05 00 cmd 01 01 00 00 0a`，与 `sendDat` 的 5 字节不同；等待 3s/50ms 轮询，任何 `05…0a` 帧都能改 `queryCmd` | `CarDev.js:332`、`337-347`；`CarDev.js:41-115` | GTMAP2 若已有固定 5 字节帧层，需要为「版本查询」单独编码；用一次一等待的请求队列而不是全局 `queryCmd` 标志 |
| R15 ♻ | `0xaa` 分支把 `queryCmd` 写到 `devList[i].queryCmd`（漏 `.bleInfo.`）→ `getHostVer` 必 3s 超时；L 不发 0xaa 所以没暴露，G3 起每次连接多等 3s | `CarDev.js:97`；`G3:index.vue:676-678` | 移植时 0xaa/0xa3 的回包处理要共用正确的 session；别按 G3 的「串行三条查询」实现 |
| R16 ⚠ | 回包解析**不校验总长、不做分片重组**，只要求首 0x05/末 0x0a；`String.fromCharCode` 只支持 ASCII；版本串由 App 自己插 `-` | `CarDev.js:50-52`、56-58、73-79、90-96 | 原生要处理 MTU 分片/粘包（BLE 默认 23B 时 8~16B 帧也会被拆）；版本串格式应以设备原始字节为准 |
| R17 ⚠ | 选文件：GET_CONTENT + `_data` 转路径（Android 10+ 可能为空）；固定 requestCode=1；`main.onActivityResult` 全局覆盖；取消时 `resolve([])`；多选只取第一个；扩展名校验作用在转换后的路径上 | `file.js:324-406`（337/345/347/381/400）、`413-476`、`561-583`；`gmDFU.js:834-849` | GTMAP2 用 `ACTION_OPEN_DOCUMENT` + `openInputStream` 拷贝到 cacheDir；加「选择器单飞」锁；用原文件名而不是生成名（见 R18） |
| R18 ⚠ | 导入后 UI 显示的是 `dfu_import_<timestamp>.zip`（重命名后），不是用户文件名；取消选择被当成错误 toast「导入失败: 未选择文件」 | `gmDFU.js:850-886`（883）；`index.vue:585-593` | 原生保留原文件名显示；取消 ≠ 失败，应静默返回 |
| R19 ⚠ | **JSZip 回退是死代码**：整棵树无 `jszip.min.js`，`package.json` 只有 `crypto-js`；回退路径 `./jszip/jszip.min.js` 在 App 内解析为 `_www/jszip/…` 不存在；`plus.zip.decompress` 是唯一可用解压 | `file.js:13-32`（23）、`121-139`、`40-113`；`package.json`；`node_modules` 只有 crypto-js | 原生直接用 `java.util.zip.ZipInputStream`；错误处理不要依赖 `fileUnZip` 的「失败也 resolve」语义 |
| R20 ⚠ | **默认固件包不在源码树**（`static/` 只有 logo.png），只存在于 WGT/APK 产物；用当前源码重新打包会缺 5 个文件 → 默认升级必失败 | `L\static\`（仅 logo.png）；`WGT\static\file\*`；`APK-L assets/.../www/static/file/*`；`gmDFU.js:1007`、`1038-1044` | GTMAP2 必须把固件包作为受管资产（assets/ 或下载）并做完整性校验；给出 R20 指纹表（§3.5）用于 CI 校验；G3 的 11-05 APK 也缺这些文件（§2.4）→ 不要假设「新版本一定带包」 |
| R21 ⚠ | `config.txt` 解析**强依赖 9 行固定顺序/格式**，无容错；`dfu_setting.dat`/bin 读取返回嵌套对象（`.size`/`.data`），别当裸 `Uint8Array` | `file.js:199-218`；`file.js:279-288`；`gmDFU.js:643-653/595/617` | 原生改 key-value 解析 + 校验（SIZE 与文件长度、版本、CRC）；定义清晰的数据类 |
| R22 ⚠ | 包校验偏弱：`dfu_setting.dat` 只按文件大小下发（`0x04`），`dfuAnalyzeFile` 不比对 `config.txt` 的 SIZE/VERSION；自定义包只校验扩展名 | `gmDFU.js:591-627`（595）、`1038-1095`；`844-849` | 原生在解析阶段就校验：5 文件齐全、SIZE 匹配、config 版本、dfu_setting 长度 116，否则直接拒绝 |
| R23 ⚠ | 资源/字体外链：`index.vue` scoped style 里 `@import url('https://fonts.googleapis.com/...')`；原型依赖 tailwind/vue CDN | `index.vue:648`；`OTA界面.html:7-9` | 原生 App 离线场景要去掉网络字体；GTMAP2 用本地字体/系统字体 |
| R24 ⚠ | 包名/SDK/权限**不在源码**：`manifest.json` 无 `packagename/minSdk/targetSdk`；BLE/定位权限由 DCloud 模块注入（APK 实测 30+ 权限）；L APK 是 `com.gt.ble.tool`+min21/target28，G3 APK 退化为 `uni.app.UNI4E1911C` | `manifest.json`（全文无相关键，§2.1）；APK-L aapt；G3 APK aapt | GTMAP2 独立声明清单与权限；按 targetSdk≥31 做 `BLUETOOTH_SCAN/CONNECT` 运行时申请（可直接参考 `G3\common\js\Bluetooth.js:112-206` 的流程逻辑）；不要从 L 的 `manifest.json` 推断权限 |

补充两条（不占上表编号，但值得写进设计）：

- **R25（日志）**：L 只有内存 80 行日志、无文件日志、无错误码回传（`index.vue:305-334/164`）；现场排障全靠 console。GTMAP2 应把 DFU 每步/每包/每错误写入可导出的日志。
- **R26（模拟器）**：APK 只有 `armeabi-v7a/arm64-v8a/x86`（无 `x86_64`），老工具在 64 位 x86 模拟器上装不上/跑不了；GTMAP2 如需模拟器验证，需自己保证 x86_64 支持（原生 BLE 在模拟器上本就受限，建议真机）。

---

## 7. 不确定 / 待实测（不要当结论用）

| # | 待验证点 | 为什么不确定 | 建议验证方式 |
|---|---|---|---|
| U1 | `closeBluetoothAdapter` 后 `CBlueTooth` 的 `onBLECharacteristicValueChange` 是否仍有效 | uni-app 运行时是否清空全局回调无源码证据；影响「扫描后 0xa3 是否还能收到」 | 旧 APK + `adb logcat` 看 `[CCarDev recvData]` 是否在扫描后仍打印；或 HCI snoop 抓 0xa3 回包 |
| U2 | 0x10/0xa3/0xaa 回包的**总长**是否严格 `L+4` | 代码只校验首尾，未校验总长；`L` 的语义由下标反推 | 抓一次真实 0xa3 回包（最稳） |
| U3 | `services:['1521']` 短 UUID 在 Android 扫描层的实际语义 | 取决于 DCloud 运行时实现与厂商 ROM | 抓 `onBluetoothDeviceFound` 原始结果/看 HCI |
| U4 | 设备是否回显请求帧、是否会在 `queryCmd` 等待期插入其它 0x05 帧 | 无实测抓包 | 同上 |
| U5 | `plus.zip.decompress` 对「zip 内带子目录/中文名」的行为 | DCloud 文档不细 | 用 3 种 zip 布局实测 |
| U6 | G3 11-05 内置固件到底放在哪里（`static/firmware` 说法与我这棵树的 `static/` 只有 logo.png 不一致） | 源码副本可能不是同一份；见 legacy_runtime_notes §6.5 的另一种口径 | Lead 统一 G3 目录口径后核对 `G3\static` 与 APK 资产 |
| U7 | 失败后「必须杀进程」的真实条件 | 取决于断连事件是否必达；代码存在「事件未达 → dfuing 卡死」路径 | 制造 DFU 中途失败，观察是否出现断连 toast 与按钮恢复 |

---

## 8. 与已有笔记的边界（避免重复）

- DFU 8 步、延时（2500/360/500/1200）、CC/RC 帧、0x03 字段布局、CRC 变体、dfu_setting 结构、双启动陷阱：见 `ns_ius_protocol_notes.md` §4-§10、`legacy_runtime_notes.md` §1.3/§2/§4/§5。
- 本笔记只展开：**UI 状态机/分支与不可达路径、loading/toast/日志、扫描/连接/断开真实行为、manifest/APK 打包事实、file.js 选文件与解压、CarDev 版本帧字节表**。
- 与 `legacy_runtime_notes.md` 的显式交叉：0xaa `queryCmd` 写错字段（其 §4.3-A11）、`devInit` 的 `return resolve(res)`（其 §4.2/B1）、`getBleVer` 发 0xa3（其 §4.5）— 本笔记给出「App 侧为什么没暴露/为什么 G3 多等 3s」的完整链路。

---

## 9. 证据索引（文件 → 关键行）

| 文件 | 关键行（本笔记引用） |
|---|---|
| `L\pages\index\index.vue` | 4-23 toast；24-106 主页；34-48 进度/READY/空态；75-105 按钮；108-144 扫描页；147-155 loading；163 模块级 timer；167-194 data；195-281 computed；282-303 生命周期；305-334 日志；335-348 外部 loading；349-363 toast；364-371 死方法；372-399 回调；400-424 listenDecInfo；425-453 按钮入口；454-480 断开；481-543 扫描；544-576 连接；577-599 导入；600-642 升级；1013-1016 disabled CSS；1190-1247 loading CSS；648 网络字体 |
| `L\common\js\CarDev.js` | 41-115 recvData（53-69 0x10、70-86 0xa3、87-103 0xaa、104-112 default、97 字段写错）；116-131 connectState；132-147 blueAdapterState；148-217 connect（208-213 1s）；218-230 disConnect（220 findIndex）；231-264 sendKey（236-237/245-248/256-258）；295-318 版本查询；319-353 getDevInfo（332 请求帧、337-347 轮询）；354-390 sendDat（365 帧）；391-444 bondBle（407 帧） |
| `L\common\js\Bluetooth.js` | 27-94 openBluetoothAdapter（34/42/57 注册、62-76 already opened）；344-381 服务发现（362 1521）；383-445 特征（403-410/411）；447-477 notify；501-538 sendData（514-535）；540-555 closeConnect（544）；572-591 收包分流（577/584）；593-627 DFU 服务（609）；629-670 DFU 特征（646-655）；672-695 DFU notify；697-724 SendCC；726-753 SendRC；755-777 setMtu |
| `L\common\js\file.js` | 13-32 loadJSZip；40-113 JSZip 解压；121-139 fileUnZip；147-175 fileDownload（150 注释掉的历史 CDN URL）；182-247 fileReadTxt（199/201-218）；253-312 fileReadBinary（269-288）；324-406 openFileManager（337/345/347/357-381/400）；413-476 getFilePath；491-583 路径分派；585-635 权限 |
| `L\common\js\gmDFU.js` | 36-55 imports；57-87 SUPPRESS/loading 函数；88-159 字段/8 步表；161-172 构造；173-190 devInit（188/189）；191-242 dfuRecvData；243-284 checkDfuRecv（258-282）；285-451 dfuPress（进度 296/313/330/347/364/389/404/422/439，失败 closeConnect）；456-483 startDfu（480-482）；488-513 gap；518-548 mtu；553-586 config（557-560）；591-627 dfuset（595/614-624）；632-714 sendBin（643-659/686-711）；719-743 validate；748-772 activate；813-894 importCustomPackage；972-997 dfuUnZipFile（975）；1003-1103 dfuAnalyzeFile（1007/1025-1034/1038/1050/1062/1074/1086） |
| `L\common\js\getKey.js` | 5-42 getKeyArray（14-15 时间拆分、36-41 帧）；45-54 getKey；56-81 getHash（63-65 硬编码 key、69 HMAC）；83-114 DT；116-125 mod_hotp |
| `L\common\js\utils.js` | 33-78 getCrc32（CRC-32/MPEG-2）；26-32 delay_ms |
| `L\manifest.json` | 2/3/5/6/7/12/20-23/27-45（§2.1） |
| `L\pages.json` | 3-13 路由；15-20 globalStyle |
| `L\App.vue`、`L\main.js`、`L\uni.promisify.adaptor.js`、`L\.hbuilderx\launch.json`、`L\androidPrivacy.json` | 全文（§2.1） |
| `L\OTA界面.html` | 7-9 CDN；161-163 Vue 全局构建；166-218 MockAndroid；298 权限清单；373-377 假选包；379-406 动画进度 |
| `L\unpackage\cache\wgt\__UNI__35CBC34\manifest.json` | 单行：compilerVersion 4.45、packagename、adid |
| `L\unpackage\cache\wgt\__UNI__35CBC34\static\file\{config.txt,dfu_setting.dat,APP1.bin,APP2.bin,ImageUpdate.bin}` | 内容与指纹（§3.5） |
| `L\unpackage\release\apk\GTtool(186gn)_250314a.apk` | aapt2 badging/xmltree：package/min21/target28/compile23/ABI/权限；assets/www/static/file |
| `G3\pages\index\index.vue` | 676-678 三查询；720-784 handleDfuEvent；880-941 listenDecInfo（merge） |
| `G3\common\js\Bluetooth.js` | 31/91-98/112-206 权限流程 |
| `G3\common\js\gmDFU.js` | 163-199 setStatusReporter；213-230 devInit（229 仍为 `return resolve(res)`） |
| `G3\unpackage\release\apk\gttool251105a.apk` | aapt2：package=`uni.app.UNI4E1911C`、min21/target28、compile35；www 无 static/file |
