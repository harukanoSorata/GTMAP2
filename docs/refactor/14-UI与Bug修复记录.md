# 14 · UI 与 Bug 修复记录

> 阶段：界面流畅性/一致性 + 静态 bug 排查
> 日期：2026-10-17
> 基线：97 个 Kotlin 文件；`compileDebugKotlin` / `testDebugUnitTest` 绿。

---

## 1. 验收口径

每轮必须满足：

1. `:app:compileDebugKotlin` BUILD SUCCESSFUL
2. `:app:testDebugUnitTest` BUILD SUCCESSFUL
3. `:app:lintDebug` 0 error
4. 修改有明确证据（lint 前后、代码点、静态扫描）

---

## 2. Round 1（Batch 75）

### UI 流畅性

| 修复 | 说明 |
|---|---|
| `collectAsStateWithLifecycle` | `GtHtmlReplicaApp` / `MainActivityRoot` 的 14 处 StateFlow 收集改为 lifecycle-aware，后台不再持续重组 |
| `LocalLifecycleOwner` | 统一到 `androidx.lifecycle.compose`，移除 deprecated 引用 |
| QR 扫描 Shader 缓存 | `ScanCanvasOverlayView.onDraw` 不再每帧 `LinearGradient`/`intArrayOf`/`Color.parseColor`，改为尺寸变化时创建、每帧 translate，减少 GC 抖动 |
| LazyColumn key | 仪表搜索结果列表加稳定 key，减少重组/滚动错位 |

### Bug / 兼容

| 修复 | 说明 |
|---|---|
| API 26 热点关闭 | `LocalOnlyHotspotReservation.close()` 加 `SDK_INT >= O` 保护 |
| 车锁 bondState | `MainActivity` 直接读 `bondState` 改为 `runCatching` 兜底，权限被撤销时不再崩溃 |
| XML tint | `android:tint` → `app:tint`，补 `xmlns:app` |
| 权限 lint | 4 个设备文件加文件级 `@file:Suppress("MissingPermission")` + 说明：权限在入口统一申请、BLE 调用已 runCatching |

### 主题一致性

- `GTMAPTheme` 的 Material color scheme 从默认紫色改为品牌蓝 `HtmlReplicaColors.Primary`
- 同步 `background/surface/onSurface`，让 Dialog/Switch/Ripple 与页面一致

### Lint

| 指标 | Round 1 前 | Round 1 后 |
|---|---:|---:|
| error | **30** | **0** |
| warning | 288 | 278 |

---

## 3. Round 2（Batch 76）

| 修复 | 说明 |
|---|---|
| 数字格式化 Locale | 17 处 `String.format` 显式 `Locale.US`，避免阿拉伯语等区域数字格式错乱 |
| 字符串省略号 | `strings.xml` 的 `...` 统一为 `…`，排版一致 |
| 导航硬编码 | 布局里的 `GPS` / `00:00:00` 移到 string resource |
| 重复 import | 清理 Locale import 冲突 |

Lint：0 error；warning 278 → 251。

---

## 4. Round 3（Batch 77）

| 修复 | 说明 |
|---|---|
| 地图触摸无障碍 | `setOnTouchListener` 在 ACTION_UP 调 `performClick()` |
| 装饰图 contentDescription | 两处导航 `ImageView` 标记 `@null` |
| 配对文案资源化 | “正在配对/已在车库/无法获取设备”移到 strings.xml（带占位符） |
| 扫码手动输入文案 | 移到 `qr_manual_imei` |

Lint：0 error；warning 251 → **246**（最终复核）。

---

## 5. 仍未处理的 warning（下一轮）

| 规则 | 数量 | 处理建议 |
|---|---:|---|
| `UnusedResources` | 126 | 先做资源引用核对，再批量删，降低 APK |
| `UseKtx` | 56 | 机械替换 `ContextCompat`/`Bundle` 等 KTX，低风险 |
| `StaticFieldLeak` | 9 | 已确认存的是 `applicationContext`，加注释/定向抑制 |
| `InlinedApi` | 9 | 多为常量，确认调用点有版本/权限门禁后抑制 |
| `UseTomlInstead` | 7 | 依赖版本收口到 version catalog |
| `ObsoleteSdkInt` | 4 | 删除 minSdk 24 下恒真的版本判断 |
| `DiscouragedApi` | 4 | 固定方向是否产品要求；`getIdentifier` 用于厂商图标可保留 |
| `SetTextI18n` / `ContentDescription` / `ClickableViewAccessibility` | 0–3 | Round 3 已基本清零 |
| `ScopedStorage` / `IconDuplicates` / `RedundantLabel` / `OldTargetApi` | 各 1 | 逐项评估 |

---

## 6. 尚未做的验证

- `assembleDebug` 未跑
- 真机 UI 帧率/滑动/扫码动画未做 Perfetto/Systrace
- BLE/仪表/TBOX/投屏/厂商页真机冒烟未跑

---

## 7. 提交

| Batch | commit | 内容 |
|---|---|---|
| 75 | `251a8cb` | lifecycle/perf/lint 0 |
| 76 | `30cd6db` | Locale/strings/labels |
| 77 | `244ef47` | accessibility/localization |

对应 tag：`checkpoint-batch75-ui-bugfix`、`checkpoint-batch76-ui-consistency`、`checkpoint-batch77-accessibility`。
