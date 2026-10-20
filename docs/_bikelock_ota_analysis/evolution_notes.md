# GTMAP2 · 旧 OTA 工具四代演化细节笔记（版本查询 / 内置包 / 状态上报 / 设置页）

> 任务：task-5。分析人：evolution-detail-analyst（teammate）。
> 方法：只读源码/zip 条目 + `git diff --no-index` 逐代对比（`-U0` 存到 `%TEMP%\evo_diffs\*.diff`），未构建、未安装、未改任何旧工具源码。
> G1 仅用 `System.IO.Compression.ZipFile` 读取目标条目（未整包解压），临时抽取到 `C:\Users\Zhun\AppData\Local\Temp\evo_g1_extract\`（只读副本）。
> 行号约定：`file:line`；G1 标注「zip 内」。mtime 取自文件系统（zip 内条目取 zip entry 时间戳）。

---

## 0. 版本台账与读法

| 代号 | 绝对位置（基点） | 形态 | 关键源文件 mtime（本笔记证据） |
|---|---|---|---|
| **G0** | `D:\gt_tool-20251010d\gt_tool\旧版源代码\` | **只有 `common/js/`（6 个 js）**，无 `pages/`、无 `manifest.json`/`pages.json` | gmDFU.js 26,429B `2025-02-13 22:29:56`；CarDev.js 17,615B `2025-03-14 12:29:17`；file.js 15,420B `2024-12-12 20:37:11`；Bluetooth.js 24,114B `2025-02-15 13:22:56` |
| **L** | `D:\gt_tool-20251010d\gt_tool\` | uniapp 源码树（appid `__UNI__35CBC34`），含 `pages/index/index.vue` | gmDFU.js 32,454B `2025-10-09 17:32:27`；index.vue 34,164B `2025-10-09 17:31:59`；file.js 18,724B `2025-10-04 16:13:34`；CarDev/Bluetooth 与 G0 逐字节相同；manifest.json `2025-03-14 12:35:40` |
| **G1** | `D:\GTproj\ota_APP\gt_tool\gt_tool20251103c.zip` 内（402,102,410B，zip 本身 `2025-11-03 19:31:24`） | zip 内为 uniapp 源码树（appid `__UNI__4E1911C`），**无 settings 页** | gmDFU.js 37,139B `2025-10-23 20:11:36`；pages/index/index.vue 45,965B `2025-10-26 14:38:32`；CarDev/Bluetooth/file/getKey/utils **与 L 逐字节相同**；pages.json 626B `2025-10-05 17:17:40` |
| **G2** | `C:\Users\Zhun\AppData\Local\Temp\gt_tool_251104E\`（= `gt_tool\gt_tool251104E.zip` 55,327,806B 的解压） | uniapp 源码树（appid `__UNI__4E1911C`），首次出现 settings 页 | gmDFU.js 41,887B `2025-11-04 14:45:44`；index.vue 64,378B `2025-11-04 20:38:36`；settings.vue 6,738B `2025-11-04 19:20:46`；Bluetooth.js 27,869B `2025-11-03 19:40:40`；file.js 19,984B `2025-11-03 19:37:16`；CarDev.js 与 L 相同；manifest name `gt_tool251026beta` |
| **G3a** | `D:\GTproj\ota_APP\gt_tool\`（「GT OTA 工具 20251105a」通用版） | 源码树 + 历代快照 zip（`gt_tool-20251009c.zip` 348MB≈L 前身、`gt_tool20251103c.zip`=G1、`gt_tool251104E.zip`=G2） | gmDFU.js 43,764B `2025-11-05 10:16:16`；index.vue 65,986B `2025-11-05 17:36:50`；settings.vue 6,738B `2025-11-05 17:30:04`；CarDev.js 17,629B `2025-11-26 09:38:24`；file.js 18,732B `2025-11-26 09:38:27`；manifest name `gtota工具` |
| **G3b** | `D:\GTproj\ota_APP\gt_tool187\`（「JC187专用OTA工具 / app版本号 JC187-250213a 专用版本」） | 源码树（appid `__UNI__4E1911C`），**唯一含内置固件包**的版本 | gmDFU.js 43,764B `2025-11-05 10:16:16`（与 G3a **逐字节相同**）；index.vue 69,853B `2025-11-26 10:14:00`；settings.vue 6,738B `2025-11-05 17:30:04`；CarDev.js 17,912B `2025-11-05 17:21:00`；file.js 19,996B `2025-11-05 11:03:40`；manifest name `JC187-250213a`；`JC187-250213a.zip` 81,555B `2025-11-25 17:29:14` |

### 0.1 三处必须修正/校准的既有认知

| # | 既有说法 | 实测结论 | 证据 |
|---|---|---|---|
| R1 | G0 有 index.vue 且可作 UI 基线 | **G0 只有 `common/js/`**；`旧版源代码\` 下无 `pages/`、`manifest.json`、`pages.json`。UI 演化基线实际是 **L** | `Get-ChildItem -Recurse D:\gt_tool-20251010d\gt_tool\旧版源代码` 仅 6 个 js；G1 zip 内 `旧版源代码/common/js/*` 同样只有 js |
| R2 | GAP max interval `0x18→0x09` 自 **G2** 起 | **自 G1 起**（L 仍 0x18） | L `common/js/gmDFU.js:494` 为 `0x00, 0x18`（mtime 10-09 17:32）；G1「zip 内 `common/js/gmDFU.js:585`」为 `0x00, 0x09`（mtime 10-23 20:11）；G2/G3a/G3b 同为 `:585` 的 `0x09`。注释 `/*max conn interval: 00 18 -> 24 x 1.25 = 30ms*/` 未同步更新（stale），实际变为 9×1.25=11.25ms |
| R3 | G3 是一个整体 | **G3 分两支**：G3a（`gt_tool\`，通用版）与 **G3b**（`gt_tool187\`，JC187 专用版，11-26 更新）。内置固件、0xa3 解析修复、选择器限 zip、`firmwareReady` 门控**只存在于 G3b**；`file.js` 在 G3a 还回退到了 L 版（见 §3.4） | 见 §1.4、§3.3、§3.4 |

> 分发关系：G1=`gt_tool20251103c.zip`、G2=`gt_tool251104E.zip` 均由 `gt_tool\` 目录保存；`gt_tool\gt_tool-20251009c.zip` 内的 `gt_tool/common/js/gmDFU.js` 为 31,991B@2025-10-08 14:56、`index.vue` 33,965B@2025-10-09 15:10，早于 L（32,454B@10-09 17:32 / 34,164B@10-09 17:31），即 L 是同日更晚的 `20251010d` 快照。

---

## 1. index.vue 演化

### 1.1 连接成功后的版本查询序列

| 代 | 连接成功后查询 | 发起位置 | 说明 |
|---|---|---|---|
| G0 | 无 index.vue（流程入口在 gmDFU：`dfuInitPackUrl` 解析包 → `devInit`） | `旧版源代码\common\js\gmDFU.js:750`、`:125` | G0 无 0x10/0xa3/0xaa 的“元数据查询”概念 |
| L | **仅** `await CCarDev.getBleVer(id)`（0xa3） | `pages/index/index.vue:559`（chooseDev 内） | 未查 0x10/0xaa |
| G1 | **仅** 0xa3 | zip 内 `pages/index/index.vue:794` | 同 L（G1 的 6 个 common/js 与 L 逐字节相同，只有 gmDFU/index.vue 变） |
| G2 | **仅** 0xa3 | `pages/index/index.vue:1126` | 同 L |
| G3a | `queryDeviceMetadata()`：**0x10 → 0xa3 → 0xaa** | 方法 `pages/index/index.vue:673-697`；调用点 `:1180`（chooseDev 内，未 `await`） | 为新增的“设备元信息”UI 服务 |
| G3b | 同 G3a | 方法 `pages/index/index.vue:750-773`；调用点 `:1267` | 同 G3a |

**queryDeviceMetadata 完整序列（G3a/G3b 一致）**

| # | 命令 | runner | 实际发送帧（`CCarDev.getDevInfo`） | 应答解析（`CCarDev.recvData`） | 成功/失败判定 |
|---|---|---|---|---|---|
| 1 | `0x10` 产品版本号 | `CCarDev.getDevVersion(id)` | `[05 00 10 01 01 00 00 0A]`（L/G3a `CarDev.js:332`；G3b `:338`） | 写 `bleVer=array[3]`、`upHostVer=array[4]`、`hostVer=array[5]`、`hostName=array[6..]`（`CarDev.js:53-68`），并正确写 `bleInfo.queryCmd=array[1]`（`:63`） | 轮询到 `queryCmd==cmd` → resolve(devList[idx]) |
| 2 | `0xa3` 主机固件 | `CCarDev.getBleVer(id)` | `[05 00 A3 01 01 00 00 0A]` | 写 `hostInfo.hostPackVer`（`CarDev.js:70-91`），`queryCmd` 正确（`:80`） | 同上 |
| 3 | `0xaa` 蓝牙固件 | `CCarDev.getHostVer(id)` | `[05 00 AA 01 01 00 00 0A]` | 写 `hostInfo.blePackVer`（`CarDev.js:93-109`），**但 `queryCmd` 写错对象**（见 §3.1 B1） | 轮询永远匹配不到 → 3s 后 resolve(false) |

| 机制项 | 实测值 | 证据 |
|---|---|---|
| 命令间间隔 | **无固定 sleep**；上一命令 promise resolve 后立即发下一条（串行 `for...await`） | G3a `index.vue:680-696`（G3b `:757-772` 同构） |
| 单命令应答等待 | `setInterval` **50ms** 轮询、最多 **60** 次 → **3000ms 超时** | G3a `CarDev.js:338/342`；G3b `:344/348` |
| 重试次数 | **0**（单次） | 同上（超时直接 resolve(false)，无重发） |
| 失败表现 | 仅日志：成功 `已请求设备信息{success:true/false}`；异常 `设备信息请求失败{error}`；**无 toast、不阻断连接** | `index.vue:750-773`（G3b） |
| 实际观感 | 0x10/0xa3 基本即时；**0xaa 固定多等 ≈3s** 并打印 `success:false` | B1 + 帧分析 |
| 数据仍然到达 | 0xaa 分支在轮询失败前已执行 `_devInfoChangeCallback`（`CarDev.js:105-107` G3b），因此 `blePackVer` 仍会进 `listenDecInfo` —— **这是 G3a/G3b 的 dfuMode 映射能生效的真正原因** | 同上 |

> 影响面：L/G1/G2 从不发 0x10/0xaa ⇒ ①`hostInfo.hostName/devName/bleVer/upHostVer/hostVer` 恒为空；②`blePackVer` 恒为 `''` ⇒ `listenDecInfo` 里的 dfuMode 映射**在 L/G1/G2 实际是死代码**；③因此 G3a 才必须补全三条查询来喂新 UI。

### 1.2 0xaa / 0xa3 版本串解析规则（长度推导）

接收帧布局（`CarDev.recvData`，`CarDev.js:41-121`）：`array[0]==0x05`，`array[1]==cmd`，**`array[2]==payload 长度 L`**，payload 从 `array[3]` 开始，末字节 `0x0a`。因此：
- `xpstr` = payload 前 `L-7` 字节（`array[3 .. 3+L-7)`）
- `bbstr` = payload **最后 7 字节**（`array[L-4 .. L+2]`，因为起点 `array[2]-7+3 = L-4`）
- `0xaa`：`blePackVer = xpstr + '-' + bbstr`（L `CarDev.js:96`；G3b `:102`）

以设备返回 payload `gmjs250213a`（11 字节，`L=11`）为例：

| 段 | 字节数 | 取值 | 计算 |
|---|---|---|---|
| payload | 11 | `g m j s 2 5 0 2 1 3 a` | 索引 3..13 |
| xpstr | `L-7 = 4` | `gmjs` | 索引 3..6 |
| bbstr | `7` | `250213a` | 索引 7..13 |
| 结果 | — | **`gmjs-250213a`** | `xpstr + '-' + bbstr` |

`0xa3`（主机固件）的**三次解析口径**：

| 代 | 代码 | 行为 |
|---|---|---|
| G0/L/G1/G2/G3a | `hostPackVer = xpstr + '-' + bbstr`（L/G3a `CarDev.js:79`；G0/G1/G2 同位置） | 若设备原始 payload **自带 `-`**（如 `gmjs-250213a`，12B）：xpstr=`gmjs-`、bbstr=`250213a` ⇒ 结果 **`gmjs--250213a`（双横线）** |
| G3b | `CarDev.js:79-85`：`rawHostVersion = (xpstr+bbstr).replace(/\0/g,'')`；若长度>7，去掉全部 `-` 后在 `len-7` 处插一个 `-` ⇒ `formattedHostVersion`（`:85` 赋值） | 两种原始格式（带/不带 `-`）都归一为 `gmjs-250213a`；**这是 G3b 对 0xaa/0xa3 两处里唯一改动的一处（0xa3）** |
| 旁证（UI 层防御） | G3a 起 `deviceHostFirmwareDisplay` 对 `hostPackVerRaw` 做同样“去 `-` 再按 len-7 插回” | `gt_tool\pages\index\index.vue:380-400`；G3b `:389-400` |

> 0xaa 解析在**所有代**都保持“朴素拼接”，因此若 0xaa 原始串自带 `-` 也会出双横线 —— 但 `dfuMode` 映射要求精确等于 `gmjs-250213a`，说明现场 0xaa 的原始串是**不带** `-` 的（`gmjs250213a`）；G3b 对 0xa3 的修复则反过来说明 0xa3 的原始串**可能带** `-`（否则不会有双横线问题需要修）。
> 迁移提醒：解析规则应实现为 `trim(raw)` → `raw.replace(/-/g,'')` → 长度 >7 时在 `len-7` 处插入单个 `-`，**不要**用固定的 `slice(0,4)`；0xaa/0xa3 统一口径最稳。

### 1.3 listenDecInfo 的 merge 与 dfuMode 映射

| 代 | listenDecInfo 位置 | merge 行为 |
|---|---|---|
| L | `pages/index/index.vue:400-424` | **无 merge**：直接改 `info.hostInfo`（即 `CCarDev.devList[i].hostInfo` 本体），先存 `originalVersion` 再覆盖 `blePackVer` |
| G1 | zip 内 `pages/index/index.vue:629-653` | 同 L（直接改本体） |
| G2 | `pages/index/index.vue:865-889` | 同 L |
| G3a | `pages/index/index.vue:880-940` | **改为 merge**：`mergedHostInfo = {...(this.hostInfo||{}), ...incomingHostInfo}`，新增 `blePackVerRaw`/`hostPackVerRaw` 保存原始串（避免被映射值覆盖）；首行加 `if (!info) return`；显式补齐 `devName/hostName/bleVer/upHostVer/hostVer` |
| G3b | `pages/index/index.vue:957-1018` | 同 G3a |

**dfuMode 映射表（L 起存在，G3a 起才真正会触发）**

| `blePackVer`（0xaa 原始串）匹配 | dfuMode | 覆盖后的 host 包名 | 备注 |
|---|---|---|---|
| 前 4 字节 = `nRF5` | **-1** | `jc187_25_000153a` | L:407 / G1:636 / G2:872 / G3a:896 / G3b:973 |
| 全等 `gmjs-250213a` | **2** | `jc187_25_000021a` | L:411 / G1:640 / G2:876 / G3a:900 / G3b:977 |
| 前 4 字节 = `gmjs`（其它） | **1** | `jc187_25_000005a` | L:414 / G1:643 / G2:879 / G3a:903 / G3b:980 |
| 其它 / 空串 | **0**（仅 G3a/G3b 显式置 0；L/G1/G2 不重置，保持初值 0） | 保持原值（G3a/G3b 也会写回原串） | G3a:907 / G3b:984 |

**dfuMode 到底用没用：没用（死代码）。** 全工程（排除 node_modules/unpackage） grep `dfuMode` 只命中以下 6 类位置：`data.dfuMode:0`、4 处赋值、`appendLog({mode: this.dfuMode})` 日志。**没有任何 OTA/DFU 分支读取它**：`startDfu()` 里传给 gmDFU 的是硬编码 `CCarDev.blueTooth, 50`（见 §2），而 `gmDFU.devInit(blueTooth, bleVer)` 把 `50` 存进 `this.bleVer` 后再无使用（G3b `gmDFU.js:91,213-216`；全文件仅 3 次出现）。
⇒ 映射表/nRF5 判据**对实际升级流程零影响**；真正决定升级的是“本地包内容 + 固定协议”。

### 1.4 内置固件流程（只有 G3b 有）

| 步骤 | G3b 位置 | 行为 |
|---|---|---|
| 常量 | `pages/index/index.vue:272-276` | `name='JC187-250213a.zip'`；源 `_www/static/firmware/JC187-250213a.zip`；目标目录 `_doc/firmware`；目标 `_doc/firmware/JC187-250213a.zip`；解压目录 `_doc/dfu_file` |
| 触发 | `:534`（onLoad 内） | 进入页面即准备，不等连接 |
| plus 未就绪 | `:576-586` | 记日志 + 监听 `document` 的 `plusready` 后重试 |
| 复制 | `:616-619` | `resolveLocalFileSystemURL(源)` → `ensureDir('_doc/firmware')`（不存在则 `_doc/` 下 `getDirectory(create:true)`）→ `removeIfExists(目标)` → `copyTo(目标目录, 'JC187-250213a.zip')` |
| 清解压目录 | `:620` | `removeIfExists('_doc/dfu_file')`（递归删除） |
| 解析 | `:621-624` | `await this.gmDfu.dfuAnalyzeFile('_doc/firmware/JC187-250213a.zip')`；`errCode!==0` → `throw` |
| 赋值 | `:625-629` | `gmDfu.customPackagePath = '_doc/firmware/JC187-250213a.zip'`；`customPackageReady = true`；页面态 `firmwareReady=true`、`customPackageImported=true`、`firmwareFile={name}` |
| 失败 | `:634-640` | `customPackageReady=false`、`firmwareReady=false`、`firmwareError=err.message`、日志，toast「内置固件准备失败，请重启应用」 |
| 启动门控 | `:500-502` | `canStartDfu = !!devInfo && !dfuing && firmwareReady`（G3a 及以前**没有** `firmwareReady`） |
| startDfu 分支 | `:1326-1329` | `if (gmDfu.customPackageReady) return await dfuAnalyzeFile(gmDfu.customPackagePath); else await dfuAnalyzeFile()` ⇒ 走「zip 路径 → 解压到 `_doc/dfu_file` → 解析 5 文件」 |
| 选择器 | `:128` `v-if="showFirmwarePicker"`；`:293` `showFirmwarePicker:false` 且**全文件无任何地方置 true** | 「选择固件包」按钮永不显示 |
| 旧入口 | `:1082-1084` handleSelectFile 只剩 toast「已内置固件，无需选择」；`:1285-1307` importZipPackage **保留但不可达（死代码）** | 对比 G3a `:1198` 仍可导入用户 zip |

`gmDFU.dfuAnalyzeFile` 的公共逻辑（G3b `gmDFU.js:1299-1391`）：默认路径 `_www/static/file`（`:1303`）；若路径以 `.zip` 结尾 → `dfuUnZipFile`（`fileUnZip(zip,'_doc/dfu_file')`，`gmDFU.js:1268-1293`）→ basePath 改为 `_doc/dfu_file`（`:1329`）→ 依次读 `config.txt`/`dfu_setting.dat`/`APP1.bin`/`APP2.bin`/`ImageUpdate.bin`，任一失败返回 `errCode:1`。
⇒ 内置流程 = **复制 1 次 + 开机解析（含解压）1 次 + 点升级时再解析（再解压）1 次**，共 2 次解压（可优化点，非 bug）。

历代“包来源”对照：

| 代 | 包来源 | 证据 |
|---|---|---|
| G0 | **硬编码 `_www/static/file/*`**（随包内置）；`dfuUnZipFile` 存在但调用被注释 | `旧版源代码\common\js\gmDFU.js:857,870,...`（`fileReadTxt("_www/static/file/config.txt")`）、`:762` 注释掉的 unzip |
| L | 默认 `_www/static/file` + **用户选 zip**（`importCustomPackage`→`_doc/…zip`→解压 `_doc/dfu_file`）；但 L 源码 `static/` 只剩 `logo.png` | L `gmDFU.js:1003-1035`；L `file.js` 新增 JSZip 兜底；源码 static 清单仅 logo |
| G1 | 同 L（无内置包；zip 内 `static/` 只有 logo.png） | zip 内 `static/logo.png` |
| G2 | 同 L（G2 解压目录无 static，用户选包 + content URI 兼容） | `gmDFU.js:916-1191` importCustomPackage |
| G3a | 同 L/G2（用户选 zip；`static/` 只有 logo.png） | G3a index.vue:1198；static 清单仅 logo |
| G3b | **仅内置 zip**（`static/firmware/JC187-250213a.zip`），选择器隐藏 | 见上表 |

### 1.5 statusReporter 事件 → UI 映射（G1 引入，G2/G3a/G3b 沿用）

- 引入代：**G1**。`gmDFU.js:110`（字段）、`:163-199`（setStatusReporter/emitStatus/emitProgress/emitStage/emitLog/emitFailure/emitSuccess）；G2/G3a/G3b 逐字节相同（`gmDFU.js:110,163-199`）。
- 挂接：`onLoad` 中 `this.gmDfu.setStatusReporter((event,payload)=>this.handleDfuEvent(event,payload))`（G1 `index.vue:351`、G2 `:456`、G3a `:521`、G3b `:530`）；`onUnload` 置 null（G3b `:553`）。
- `handleDfuEvent`：G1 `index.vue:473-533`、G2 `:709-769`、G3a `:724-784`、G3b `:801-861`（四代同构）。

| 事件 | payload | UI 动作（G3b `:801-861` 为准） | gmDFU 发射点（G3b `gmDFU.js`） |
|---|---|---|---|
| `start` | `{code:'subscribe', message, progress?}` | `dfuing=true`；清结果覆盖层；进度 0；`upgradeActionMessage='正在准备升级'` | `:551`（startDfu 订阅前） |
| `stage` | `{message, code?}` | 更新进度（若带 progress）；`upgradeActionMessage=message`；写日志 | `:344,365,386,407,428,455,479,501,522`（set_gap/set_mtu/sync_config/send_signature/send_package/validate/activate/finish） |
| `progress` | `{progress, code?}` | 只更新进度 + 文案 | `:345,366,387,408,429,460,478,500,521,553` |
| `log` | `{message, detail?}` | `appendLog(message, detail)`（日志滚动区） | 多处（如 `:570`、`dfuRecvData` `:235-237`） |
| `success` | `{code:'finish',...}` | `dfuing=false`；进度 100；文案「升级成功」；日志「升级完成」；toast success 2200ms；**结果覆盖层 success** | `:529`（激活成功后） |
| `failure` | `{reason, stage?, timeout?}` | `dfuing=false`；`upgradeFailureReason=reason`；日志「升级失败」；toast error 3200ms；**结果覆盖层 failure（显示原因）** | `:311,326,357,378,399,420,441,472,491,513,566`（各阶段失败/超时/订阅失败） |
| 其它 | — | 忽略 | — |

结果覆盖层自身（G3b `index.vue:33-61`）：绝对定位整屏白底 `z-index:40`；图标 `uploading→doing.svg`（旋转）/`success→succeed.svg`/失败→`error.svg`；标题「升级成功/升级失败」；失败时显示 `upgradeFailureReason`；「返回」按钮 → `handleResultOverlayBack`（`:798-800`，G3a 起点击即关）。
代际差异：**G1/G2 有 5 秒禁返回倒计时**（`showUpgradeResult` G1 `:384-432`、G2 `:620-668`；`resultDismissEnabled/resultDismissCountdown`；按钮 `is-disabled`；文案「请稍候 N 秒后可返回」）→ **G3a 起删除**（`clearUpgradeResultOverlay` 简化为 `G3a:714-719`，模板 `G3a:57`）。

各代“DFU 过程反馈”通道对照：

| 代 | 进度来源 | 提示来源 | 结果展示 |
|---|---|---|---|
| G0 | 无 index.vue；gmDFU 内部直接 `uni.showToast({icon:'loading'})` / `uni.hideLoading()` | 库内 uni toast | 库内 toast |
| L | index `progressPercent` **轮询** `this.gmDfu.upProgress`（`index.vue:196-201`）+ 进度环 | gmDFU 的 `showLoadingTip/showNativeLoadingToast`，但 **L 起被 `SUPPRESS_LOADING_OVERLAY=true` / `SUPPRESS_NATIVE_LOADING_TOAST=true` 全局静音**（`gmDFU.js:58,83`）⇒ index 里的 `uni.$on('loading:show'/'loading:hide')`（L `:287-288`）实际收不到 | 仅 toast + 进度环，无结果覆盖层 |
| G1 | 事件 `progress/stage` → `upgradeProgress`（`setUpgradeProgress` `:376-382`） | 事件 `log`→日志栏；`stage` 文案 | **新增结果覆盖层**（5s 倒计时） |
| G2 | 同 G1 | 同 G1（+ 蓝牙断连自动失败，见 §3.1） | 同 G1 |
| G3a/G3b | 同 G1 | 同 G1 | 覆盖层改为可立即返回 |

> 移植注意：G1 起 UI 的真正数据源是 **reporter 事件**；但 gmDFU 内部 `showNativeLoadingToast/showLoadingTip` 仍被调用且被静音（G1~G3b 全部保留 `SUPPRESS_*=true`，`gmDFU.js:58,83`）——两个 UI 通道并存，移植时只需保留 reporter 通道。

### 1.6 settings 页面（G2 引入，G3 两支持平）

| 项 | 结论 | 证据 |
|---|---|---|
| 出现代 | **G2**（L/G1 的 `pages.json` 626B 只有 index；G2 起 820B 增加 `pages/settings/settings`） | G1 zip `pages.json`；G2 `pages.json:20-27`；G3a/G3b 同 |
| 文件 | 6,738B，`2025-11-04 19:20:46`（G2）/ `2025-11-05 17:30:04`（G3a、G3b，三者内容一致，仅 max 由 52→80 在 G3 改） | `pages/settings/settings.vue:1-275` |
| 功能1 | 「显示所有搜索到的设备」开关 → storage `gt_tool.showAllDevices`（`settings.vue:48`） | 只影响扫描列表过滤（`index.vue:503-522` displayDevList） |
| 功能2 | 「蓝色高亮 RSSI 阈值」35~80（G2 为 35~52）→ storage `gt_tool.highlight_threshold`（`settings.vue:49,52`） | 只影响设备高亮与“近/远”判定（`index.vue:1195-1197` 等） |
| 通行 | 主界面「设置」按钮 → 先弹密码框，`input.toUpperCase()==='ADMIN'` 才 `uni.navigateTo('/pages/settings/settings')` | G2 `index.vue:592-604`；G3a `:653-665`；G3b `:730-742` |
| 与 OTA 的关系 | **完全无关**。settings 只写两个显示用 storage key 并 `uni.$emit('settings:update')`；index 的 `handleSettingsUpdate` 只更新 `settings.showAllDevices/highlightThreshold`（G3b `:705-712`）。**没有任何 settings 项参与固件包选择、dfuMode、GAP/MTU、启动条件** | 全文件检索 `settings:update`/两个 key 的消费点 |

---

## 2. DFU 启动路径：“双启动”结构与 `reslove`/`resolve`

| 代 | gmDFU.devInit 定义 | devInit 内部自启动 startDfu | devInit 末尾 return | 调用方 index.vue「await devInit + 再 startDfu」 |
|---|---|---|---|---|
| G0 | `旧版源代码\common\js\gmDFU.js:125-134` | **`:132` `that.startDfu()`** | **`:133` `return reslove(res)`（`reslove` 未定义；无 index.vue 可考）** | G0 无 index.vue（入口未知） |
| L | `common/js/gmDFU.js:173-190` | **`:188`** | **`:189` `return resolve(res)`** | `pages/index/index.vue:626-627` |
| G1 | zip 内 `common/js/gmDFU.js:213-230` | **`:228`** | **`:229` `return resolve(res)`** | zip 内 `pages/index/index.vue:863-864` |
| G2 | `common/js/gmDFU.js:213-230` | **`:228`** | **`:229` `return resolve(res)`** | `pages/index/index.vue:1195-1196` |
| G3a | `common/js/gmDFU.js:213-230` | **`:228`** | **`:229` `return resolve(res)`** | `pages/index/index.vue:1249-1250` |
| G3b | `common/js/gmDFU.js:213-230` | **`:228`** | **`:229` `return resolve(res)`** | `pages/index/index.vue:1336-1337` |

结论：
1. **结构上确实是“双启动”**：`gmDFU.devInit()` 内部先调 `startDfu()`；index.vue 在 `await devInit(...)` 之后**又**调一次 `startDfu()`。G0 的 gmDFU 内部自启动从 `2025-02-13` 版本就存在。
2. **`reslove` 拼写只在 G0 的 gmDFU 出现**（`:133`），L 改成 `resolve`（`:189`），G1/G2/G3a/G3b **始终保留 `return resolve(res)` 未修复**。
3. **但两处都跑不通，且拼写修复没有功能意义**：`devInit` 是普通 `async` 函数，作用域内既无 `reslove` 也无 `resolve`/`res`，`return resolve(res)` 必定抛 `ReferenceError` ⇒ 返回的 Promise **reject** ⇒ 调用方 `await` 处抛错，**`await` 之后那句 `this.gmDfu.startDfu()` 永远不会执行**。DFU 实际由 devInit **内部**那一次 `startDfu()` 启动（它先于报错行同步执行）。
   - 可观测症状：日志停在「固件解析成功，准备开始升级」，**看不到「DFU 升级已启动」**（index.vue 中该日志在第二次 startDfu 之后）；同时会产生一个未处理的 Promise rejection。
   - 风险：若移植时“顺手修好” `return resolve(res)`，**双启动会变成真的两次 startDfu**——G3b `startDfu()` 无重入保护（`gmDFU.js:540-574` 只重置状态再订阅），会导致重复订阅 DFU 服务/流程竞态。**正确做法：删掉内部自启动（或删掉外部那次），只保留一处**。
4. `CarDev.devInit()` 也用了同名拼写 `reslove`，但它是 **Promise executor 的形参**（`CarDev.js:32` `new Promise(async (reslove, reject)=>…`，`:38` `return reslove(res)`），拼写自洽、功能正常；**G0/L/G1/G2/G3a/G3b 六份 CarDev 全部保留该拼写**。不要把两处混为一谈。

---

## 3. CarDev / Bluetooth / file 演化与 bug 分布

### 3.1 Bug 存在性矩阵（含“最终版是否仍存在”）

| # | Bug | G0 | L | G1 | G2 | G3a | G3b | 后果 |
|---|---|---|---|---|---|---|---|---|
| **B1** | 0xaa 回包把 `queryCmd` 写到**设备对象**而非 `bleInfo`：`owner.devList[devIndex].queryCmd = array[1]`（漏 `.bleInfo`） | ✅ `CarDev.js:97` | ✅ `:97` | ✅ `:97` | ✅ `:97` | ✅ `:97` | ✅ **`:103`** | `getDevInfo` 对 0xaa 的轮询（比对 `bleInfo.queryCmd`）永远不成立 → `getHostVer()` **固定 3s 超时返回 false**；但 0xaa 数据已通过 `_devInfoChangeCallback` 送达，UI 仍能更新（见 §1.1） |
| **B2** | `disConnect` 用 `x.deviceId` 查 `devList`，而条目只有 `x.bleInfo.deviceId` | ✅ `CarDev.js:220` | ✅ `:220` | ✅ `:220` | ✅ `:220` | ✅ `:220` | ✅ **`:226`** | `devIndex` 恒为 -1 → `disConnect()` 直接 `return false`，**从不调用 `blueTooth.closeConnect()`**；“断开连接”按钮只清本地 UI（`devInfo=''`），**BLE 实际仍连着**；升级中点断开还会被 G2+ 判成“蓝牙连接中断，升级失败”（`index.vue:996-1002` G2 / `:1046-1052` G3a / `:1135-1140` G3b），而后台 DFU 仍在跑 |
| B3 | gmDFU `devInit` 的 `return resolve(res)` 未定义标识符（G0 为 `reslove`） | ✅ `gmDFU.js:133` | ✅ `:189` | ✅ `:229` | ✅ `:229` | ✅ `:229` | ✅ `:229` | 见 §2（掩盖了双启动） |
| B4 | `dfuMode` 映射结果无人消费 | ✅（无 index.vue） | ✅ 设置但无效 | ✅ 无效 | ✅ 无效 | ✅ 设置且**首次触发**，仍无人消费 | 同 G3a | 见 §1.3（死代码） |
| B5 | gmDFU 的 loading 提示全局静音（SUPPRESS 常量 hardcode true） | —（G0 无此封装） | ✅ `gmDFU.js:58,83` | ✅ | ✅ | ✅ | ✅ | index.vue 的 `loading:show/hide` 监听变成死代码；过程提示只剩 reporter/log |
| B6 | JSZip 兜底引用不存在的资源 | —（G0 无 JSZip 分支） | ✅ `file.js` 内 `script.src='./jszip/jszip.min.js'` | ✅ 同 L | ✅ 同 L | ✅ 同 L | ✅ 同 G2 | 工程内**找不到 `jszip.min.js`**（全仓无该文件）⇒ 仅当 `plus.zip.decompress` 失败时兜底也必失败（不影响正常机） |
| B7 | G3a `file.js` 回退掉 content-URI 兼容 | — | 基线 | 同 L | G2 已修 | ❌ **回退**（file.js = L + 1 空行） | ✅ 保留 G2 | 在 Android 11+ 选 zip 时若只给 content:// 可能读不到（G3a 分支风险） |
| B8 | G3b 选择器入口不可达 | — | 可用 | 可用 | 可用 | 可用 | `showFirmwarePicker` 恒 false | 死代码 `importZipPackage`（无害，但移植时不要照抄状态机） |

### 3.2 CarDev.js 演化（17,615B → 17,629B → 17,912B）

| 代 | 大小/mtime | 与上一代差异 |
|---|---|---|
| G0 | 17,615B `2025-03-14 12:29:17` | 基线 |
| L | 17,615B（**与 G0 逐字节相同**，SHA256 `173DBE2E0DD5…`） | 无 |
| G1 | 17,615B（与 L 逐字节相同） | 无（G1 的演进只在 gmDFU/index.vue） |
| G2 | 17,615B（与 L 逐字节相同） | 无 |
| G3a | 17,629B `2025-11-26 09:38:24` | 仅末尾注释：空行 → `//测试使用`（`git diff --numstat` 1+1-） |
| G3b | 17,912B `2025-11-05 17:21:00` | **仅 `0xa3` 解析块**（`:79-85`，见 §1.2）+ 去掉 `//测试使用` + 文件末尾补换行；B1/B2 未修 |

其余能力（`connect/sendKey/getDevInfo/sendDat/getDevVersion(0x10)/getBleVer(0xa3)/getHostVer(0xaa)/bondBle/ctrLock…`）六代完全相同；`recvData` 的帧头判定 `array[0]==0x05 && last==0x0a`（`CarDev.js:50`）也六代相同。

### 3.3 Bluetooth.js 演化（24,114B → 27,869B，仅 G2 一次跃迁）

| 代 | 大小/mtime | 说明 |
|---|---|---|
| G0/L/G1 | 24,114B `2025-02-15 13:22:56`（三者逐字节相同） | 无运行时权限逻辑 |
| G2/G3a/G3b | 27,869B `2025-11-03 19:40:40/39`（**三者逐字节相同**，SHA256 `84AD594EABC8…`） | G2 引入权限体系，G3 未再改 |

G2 新增（`common/js/Bluetooth.js`）：

| 方法 | 位置 | 细节 |
|---|---|---|
| `ensureBluetoothPermission()` | `:112-151`（G2 版行号；G3b 同文件同位置） | 仅 Android 生效（iOS/无 plus 直接 true）。`SDK_INT>=31`：申请 `BLUETOOTH_SCAN`+`BLUETOOTH_CONNECT`+`ACCESS_FINE_LOCATION`；`<31`：`ACCESS_FINE_LOCATION`+`ACCESS_COARSE_LOCATION`。`plus.android.requestPermissions` 全部 granted 才 true；否则弹设置引导并 resolve(false) |
| `promptBluetoothPermissionSettings(isAdapterOff)` | `:153-173` | `uni.showModal`（“去设置/稍后”），`permissionPromptVisible` 防重入；文案区分“适配器未开/权限受限”与“需系统设置授权” |
| `openSystemBluetoothSettings(isAdapterOff)` | `:175-206` | Android：`ACTION_BLUETOOTH_SETTINGS` 或 `ACTION_APPLICATION_DETAILS_SETTINGS`（`package:<包名>`）；iOS：`App-Prefs:root=Bluetooth` / `app-settings:` |
| `openBluetoothAdapter()` 改造 | `:30-40` | 先 `ensureBluetoothPermission()`，失败 toast「请先开启蓝牙权限」并 resolve(false) |
| 错误分支 | `:91-99` | `errCode==10005` 或 `errMsg` 含 `auth` → toast「需要蓝牙权限」+ 打开设置 |

> 对 GTMAP2 的意义：这套 `plus.android` 运行时权限 + 跳系统设置的做法是传统 Native 权限模型的补丁；GTMAP2 走原生 Android 时用 `ActivityResultContracts.RequestMultiplePermissions` 即可，无需照抄；但**权限清单**（Android 12+ SCAN/CONNECT，≤11 定位）与**拒绝后的降级文案**可复用。

### 3.4 file.js 演化（15,420B → 18,724B → 19,984B；两条 G3 分支不一致）

| 代 | 大小/mtime | 关键变化 |
|---|---|---|
| G0 | 15,420B `2024-12-12 20:37:11` | `fileDownload` / `fileUnZip`（仅 `plus.zip.decompress`）/ `fileReadTxt` / `fileReadBinary` / `openFileManager`（`Intent.ACTION_GET_CONTENT`，返回 path 列表） |
| L | 18,724B `2025-10-04 16:13:34` | **新增 `fileUnZipWithJSZip` + `loadJSZip`**（动态 `<script src='./jszip/jszip.min.js'>`）；`fileUnZip` 改为“原生优先、失败回落 JSZip”。选择器未变（仍是 `ACTION_GET_CONTENT`、只回 path） |
| G1 | 18,724B（**与 L 逐字节相同**，`CBE540BB0F0C…`） | 无 |
| G2 | 19,984B `2025-11-03 19:37:16` | **选择器安全改造**：`SDK_INT>=19 ? ACTION_OPEN_DOCUMENT : ACTION_GET_CONTENT`；`addFlags(FLAG_GRANT_READ_URI_PERMISSION)`；`ACTION_OPEN_DOCUMENT` 时再加 `FLAG_GRANT_PERSISTABLE_URI_PERMISSION` 且回调里逐个 `takePersistableUriPermission`；返回值由 `string[]` 改为 `[{path,uri,name}]`（`name` 来自 `OpenableColumns.DISPLAY_NAME`，新增 `getFileDisplayName`）；`getDownloadDocument` 增加 `raw:`/`raw%3A`/`file://` 兼容与 `ContentUris.parseId` 容错（G2 `file.js:349-400,542-589,623-647`） |
| G3a | 18,732B `2025-11-26 09:38:27` | **回退**到 L 版（= L + 1 个空行；`git diff` 仅 `file.js:224` 加空白）——content URI/持久化权限/显示名全丢 |
| G3b | 19,996B `2025-11-05 11:03:40` | G2 版 + **`intent.setType('application/zip')`**（G2 为 `*/*`；G3b `file.js:338`）→ 系统文件选择器只列 zip |

> 结论：`file.js` 在 G3 出现**分支分裂**——真正在演进的是 G3b（JC187 专用）；G3a 的 11-26 09:38 时间戳反而对应一次“旧版回填”。移植/取证时**以 G3b 的 file.js + G2 的 gmDFU importCustomPackage 为准**（G3a 若作参考会丢 content URI 兼容）。

---

## 4. 固件包演化：L 默认包 vs G3b 内置包

### 4.1 实物与出处

| 包 | 出处 | 文件 mtime | 大小/形态 |
|---|---|---|---|
| **L 默认包** | `D:\gt_tool-20251010d\gt_tool\unpackage\cache\wgt\__UNI__35CBC34\static\file\`（旧 appid 的 2025-03 构建缓存；**L 源码 `static/` 已无 `file/`，只剩 logo.png**） | 全部 `2025-03-14 12:35:53` | APP1.bin 53,116；APP2.bin 53,428；ImageUpdate.bin 14,964；config.txt 276；dfu_setting.dat 116 |
| **G3b 内置包** | `D:\GTproj\ota_APP\gt_tool187\static\firmware\JC187-250213a.zip`（另：工程根同名 zip 与其 SHA256 相同 `9EE8448160F32AD6…`，构建产物 `unpackage/dist/{dev,build}/app-plus/static/firmware/` 内同文件） | 包内 5 文件 `2025-11-25 17:21:24`；zip 本身 `2025-11-25 17:29:14` | 81,555B zip（5 个条目） |

### 4.2 config.txt / dfu_setting.dat 逐项对比

| 字段 | L 默认包 | G3b `JC187-250213a.zip` | 差异 |
|---|---|---|---|
| `APP1_START_ADDRESS` | `0x01004000` | `0x01004000` | 同 |
| `APP1_SIZE` | `0x0000cf7c` = 53,116 | `0x0000b838` = 47,160 | **−5,956B**（与 APP1.bin 实际大小一致） |
| `APP1_VERSION` | `0x00000002` | `0x00000002` | 同 |
| `APP2_START_ADDRESS` | `0x01020000` | `0x01020000` | 同 |
| `APP2_SIZE` | `0x0000d0b4` = 53,428 | `0x0000b988` = 47,496 | **−5,932B** |
| `APP2_VERSION` | `0x00000002` | `0x00000002` | 同 |
| `IMAGE_UPDATE_START_ADDRESS` | `0x0103c000` | `0x0103c000` | 同 |
| `IMAGE_UPDATE_SIZE` | `0x00003a74` = 14,964 | `0x00003fac` = 16,300 | **+1,336B** |
| `IMAGE_UPDATE_VERSION` | `0x00000002` | **`0x00000001`** | **版本回退 1 级（不同分支，不能据此判新旧）** |
| config.txt | 276B | 276B（内容不同） | — |
| dfu_setting.dat | 116B，MD5 `954A53BC…`，前 4 字节 `58 04 95 35`，内嵌 APP1=53116 / APP2=53428 / IMG=14964 与 CRC | 116B，前 4 字节 `fd 33 a1 d8`，内嵌 APP1=47160 / APP2=47496 / IMG=16300 | **必随包替换**：dfu_setting.dat 是每包专属（含地址/长度/校验），换 bin 不换 dat 必失败 |

### 4.3 “哪个是当前量产包”的判断依据

| 依据 | 指向 |
|---|---|
| **随包发布** | 只有 **G3b** 在 `static/firmware/` 内置 zip、构建产物里也带它，且 `prepareBundledFirmware` 开机强制使用、选择器隐藏（§1.4） |
| 时间戳 | 包内 bin `2025-11-25 17:21` > L 默认包 `2025-03-14 12:35`；G3b app 构建 `2025-11-26 11:12` |
| 应用命名 | G3b 应用名 = `JC187-250213a`，主界面「app版本号 JC187-250213a 专用版本」（`index.vue:65-66`）；`manifest.json` name `JC187-250213a`；与 zip 同名 |
| 版本串互证 | 0x10 主机名/0xaa `gmjs-250213a` 与 `JC187-250213a` 命名同源；G3b 才把 0xa3 双横线问题修掉（说明在拿真实 250213a 设备联调） |
| 反向证据 | L 的 `static/file` 已从源码移除（只剩 logo.png），默认路径 `_www/static/file` 在 L/G1/G2/G3a 下**不可用**，必须用户选包 ⇒ L 默认包只是 2025-03 构建残留，不是当前量产包 |
| 注意 | `IMAGE_UPDATE_VERSION` 1 < 2，说明内置包 ≠ L 默认包的简单升级（APP1/APP2 更小、ImageUpdate 更大），**不能**用“版本号大小/二进制大小”判断新旧；只能以“随包 + 联调命名”为准 |

> 结论：**当前量产包 = `gt_tool187\static\firmware\JC187-250213a.zip`（81,555B，SHA256 9EE84481…）**；L 的 `__UNI__35CBC34/static/file/*`（2025-03-14）是历史内置包残留，仅作对照。移植时若需兼容“外部选包”，仍应保留 G2/G3b 的 content-URI 读取与 `dfu_setting.dat` 同包校验。

---

## 5. 结论清单

### 5.1 改动性质分类

| 类别 | 改动 | 证据 |
|---|---|---|
| **修 bug** | ①G0→L：gmDFU 拼写 `reslove`→`resolve`（**实际未修好**，两处都 ReferenceError）；②G2→G3a：hostInfo 由“就地改写”改为 merge（避免污染 CarDev.devList 内的原始对象，并保留 `*Raw`）；③G3b：0xa3 版本串去重横线；④G2：file.js `ACTION_OPEN_DOCUMENT`+持久化权限（修 Android 11+ 读不到）；⑤G3b：选择器限 `application/zip`；⑥G0→L：解压增加 JSZip 兜底（修部分机型 `plus.zip` 失败） | §1.2、§1.3、§3.4、§2 |
| **加保护/防呆** | ①G2：蓝牙运行时权限 + 跳系统设置（Bluetooth.js）；②G2：RSSI 过滤/远设备二次确认/断连自动判失败；③G2：settings 密码 ADMIN；④G3a：设备元信息展示（MAC/版本编号/主机固件/蓝牙固件）；⑤G3a：去掉结果页 5s 倒计时；⑥G3b：`firmwareReady` 门控 + 内置包开机自检 + 失败 toast“请重启应用”；⑦G1：reporter 事件化（替代静音的 loading 提示）；⑧G1：GAP max 30ms→11.25ms | §1.5、§3.3、§1.1 |
| **改需求** | ①G0（下载/static 内置）→ L（本地选包）→ G3b（固定内置 JC187 专用包）；②G1 起 app 改名 `gt_tool251026beta`、G3a `gtota工具`、G3b `JC187-250213a`；③0xa3/0xaa 的“只有 0xa3” → G3a 三连查询；④设置项阈值上限 52→80 | 台账、§1.1、§1.6 |
| **纯 UI** | ①G1 结果覆盖层（5s 倒计时）；②G2 设备列表高亮/雷达图/品牌图标（succeed/error/doing/warn/Back/IC_Ble.svg）；③G3a 主标题+副标题、进度环配色、日志横滑；④G3b 标题改 JC187 | 各代 diff（样式段） |
| **未修的遗留** | B1 0xaa `queryCmd`（六代全在）、B2 `disConnect`（六代全在）、B3 devInit return、B4 dfuMode 死代码、B5 loading 静音、B6 jszip 缺失、B7 G3a file.js 回退 | §3.1 |

### 5.2 对 GTMAP2 移植的直接影响清单

1. **版本查询：按 0x10→0xa3→0xaa 三条查，但必须修掉 0xaa 的 `queryCmd` 写入对象**；否则每条 0xaa 查询固定 3s 超时。原生实现建议：写特征前建立 `cmd→CompletableDeferred` 表，按 `(cmd, 序号)` 精确完成，超时 2~3s，**0 重试**（与旧工具一致）。
2. **版本串解析统一成“去 `-` 后按 `len-7` 插回”**：兼容 `gmjs250213a` 与 `gmjs-250213a` 两种原始格式；不要依赖 `slice(0,4)` 硬编码。0xaa 结果用于“当前 BLE 固件版本”，0xa3 用于“主机固件版本”，展示时保留 raw。
3. **dfuMode 不要移植**：映射表（nRF5→-1 / gmjs-250213a→2 / 其它 gmjs→1）在旧工具里**没有任何消费者**；`devInit` 的 `bleVer=50` 参数同样无消费者。GTMAP2 若要“按机型选升级策略”，应显式建模而不是复制这张死表。
4. **启动链路只保留一次 startDfu**：旧结构是 `devInit()` 内部自启动 + index.vue 外部再启动，靠 `return resolve(res)` 的 ReferenceError 意外“去重”。移植时把 `devInit` 改成纯初始化，由调用方 `await init()` 后调用一次 `start()`；不要照抄 `reslove/resolve`。
5. **升级结果 UI 状态机**：移植所需最小状态 = `{state: idle|uploading|success|failure, progress:0-100, actionMessage, failureReason, overlayVisible}`，事件映射见 §1.5；G1/G2 的 5s 禁返回可在原生端用“返回键拦截 + 最小展示时长”实现，G3a 的“可立即返回”建议作为默认。
6. **内置固件策略**：旧工具最终形态是“APK 内置 zip → 复制到 `_doc/firmware` → 解压 `_doc/dfu_file` → 解析 5 文件 → 固定使用”。GTMAP2 应把 `JC187-250213a.zip`（SHA256 9EE84481…）放进 `assets/`，首次启动复制到 `filesDir/firmware/`、`filesDir/dfu_file/`，并做**解析失败即禁用升级按钮 + 明确错误文案**（不要像旧工具只 toast“请重启”）。
7. **固件包一致性校验**：`config.txt` 声明尺寸必须与 `APP1.bin/APP2.bin/ImageUpdate.bin` 实际长度一致，且 `dfu_setting.dat` 与同一包配套（L 与 G3b 两包的 dfu_setting.dat 内容不同、都与其自身 bin 匹配）。替换 bin 必须替换 dat。
8. **“用户选包”能力如保留**：按 G3b 的 `file.js` 实现（`ACTION_OPEN_DOCUMENT` + `FLAG_GRANT_READ_URI_PERMISSION` + `takePersistableUriPermission` + `OpenableColumns.DISPLAY_NAME`），并把选择器限定 zip；**不要**照抄 G3a 的文件选择器（丢失 content-URI 兼容）。
9. **断开连接必须真正断**：旧工具 `disConnect` 恒失败（B2），只用 `devInfo=''` 假装断开，导致“假断开 + 后台继续 DFU”。GTMAP2 直接调用 GATT `close()` 并等待回调，同时取消 DFU 协程。
10. **升级中掉线要显式失败**：G2 的 `handleDisconnect` 逻辑（`wasUpgrading && 被动断开 → 结果覆盖层 failure，原因“蓝牙连接中断，升级失败”）可保留，但前提是 DFU 任务真的被取消（旧工具没有取消，DFU 在后台跑完）。
11. **设置页不必移植**：密码 ADMIN + 两个显示项（showAllDevices / highlightThreshold 35~80，storage key `gt_tool.showAllDevices`、`gt_tool.highlight_threshold`）**与 OTA 完全无关**；GTMAP2 若不需要“扫描列表只显示近设备/信号高亮”，可整体砍掉。
12. **GAP 参数取 0x09**：迁移时用 `min 0x0006 (7.5ms) / max 0x0009 (11.25ms) / slave 0x0003 / timeout 0x03e8 (10s)`；注意旧代码注释仍写“max 30ms”，不要被注释误导（G1 起实测已是 11.25ms）。
13. **不要复用旧工程的 `loading:show/hide` 事件通道**：G1~G3b 的 gmDFU 把它们硬静音（SUPPRESS 常量），index.vue 的监听是死代码；统一用 reporter/直接回调。
14. **蓝牙权限**：Android 12+ 需 `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT`，≤11 需定位权限；旧工具 G2 的申请集合可直接作为 manifest/运行时清单参考（§3.3），但实现范式换原生。

### 5.3 关键“别抄”清单（负向结论）

- 别抄 `return resolve(res)` / `return reslove(res)`（两处都错）。
- 别抄 0xaa 的 `owner.devList[i].queryCmd`（漏 `.bleInfo`）。
- 别抄 `disConnect` 的 `x.deviceId`。
- 别抄 `showFirmwarePicker:false` 却保留 `importZipPackage` 的死状态机。
- 别抄 G3a 的 `file.js`（丢了 G2 的 content URI 修复）。
- 别用 L 的 `__UNI__35CBC34/static/file/*` 当量产包；量产包是 G3b 的 `JC187-250213a.zip`。

---

### 附：本文证据生成方式

- 文件清单/尺寸/mtime：`Get-ChildItem -Recurse -File`（G1 用 `ZipFile.OpenRead(...).Entries`，只读条目，不整包解压）。
- 代际差异：`git diff --no-index -U0 <old> <new>`（CarDev/Bluetooth/file/gmDFU/index.vue/settings.vue 两两相邻代）。
- 哈希：`Get-FileHash -Algorithm SHA256`（用于判定“逐字节相同/不同”）。
- 固件包：`ZipFile` 读 `config.txt`/`dfu_setting.dat` 条目 + 文件系统读 L 的 `static/file/*`。
- 只读约束：未修改任何旧工具源码；G1 目标条目仅抽取到 `%TEMP%\evo_g1_extract\` 作只读副本。
