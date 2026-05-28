# 2026-05-28 800x480 二级投屏适配微调

## 背景

这次改动前已经先打了 checkpoint commit：

- `04d2d56 Checkpoint Android screencast transport work`

旧稳定路径是：二级虚拟屏按 `1600x960` 渲染，然后 APP 每帧 copy 大图、缩放到 `800x480`，再 JPEG 编码发送。

这个路径的优点是高德导航看到的逻辑显示尺寸比较大，布局相对稳定；缺点是每帧都有 `1600x960 -> 800x480` 的 copy/downscale 成本，影响 24fps 目标。

## 当前问题

直接改成 `800x480` 原生渲染后，如果仍然使用手机自己的 `densityDpi`，高德看到的逻辑尺寸会被压得很小。

例如当前测试机读到 `Override density: 560`：

- 旧路径：`1600 / (560 / 160) = 457dp`
- 直接 800 原生：`800 / (560 / 160) = 229dp`

这会让高德 SDK 和二级 UI 进入更小屏的布局状态，容易出现地图比例不舒服、组件看不清、画面视觉中心偏右等问题。

## 本次改了什么

1. `MainActivity.buildScreencastConfig()`
   - 保留 `renderWidth = 800`、`renderHeight = 480` 的原生渲染实验。
   - 增加中文注释，说明旧路径是 `1600x960` 渲染后缩放，新路径是 `800x480` 原生渲染，并依赖服务侧 density 补偿。

2. `ScreenCaptureService.startSecondaryCapturePipeline()`
   - 原来：二级虚拟屏直接使用 `resources.displayMetrics.densityDpi`。
   - 现在：增加 `resolveSecondaryDisplayDensityDpi()`，按旧 `1600x960` 逻辑尺寸等效计算 density。
   - 当前 `800x480` 会把 density 约减半。比如测试机 `560dpi` 会变成约 `280dpi`，让高德看到的 dp 尺寸接近旧路径。
   - 增加日志：`secondary display render=800x480 density=280 baseDensity=560`，方便实机确认。

3. `RideNaviViewHost.applySecondaryUiTweaks()`
   - 原来：高德导航定位点 X 使用 `width / 2`。
   - 现在：定位点 X 微调到 `width * 0.48`。
   - 目的：针对 800 原生渲染后实机画面偏右的问题，先轻微向左校正，后续根据截图/日志再继续收敛。

4. `AmapBrandingController`
   - 背景：800x480 原生渲染后，右上角高德地图 logo/水印在面板上显得过大，遮挡导航有效区域。
   - 前提：项目侧已取得高德授权，允许在该二级投屏产品形态里去掉高德标志。
   - 处理方式：优先反射调用 SDK 内部已有的 `UiSettings.setLogoEnable(false)`；如果未来 SDK 结构变化导致该方法不可用，再递归扫描二级地图/导航视图内资源名、文本或描述明显匹配 `logo/copyright/watermark/高德/amap/autonavi` 的子视图并隐藏。
   - 生效范围：只在 `RideNaviViewHost` 和 `SecondaryLocationViewHost` 里调用，也就是二级投屏的导航态和待机地图态；主手机端地图不处理。
   - 不采用遮挡黑块或裁剪 JPEG，因为那会污染画面内容，也会影响 ROI 差分判断。

## 边界

- 这不是网络优化，不影响 UDP/KCP 分片逻辑。
- 这不是 ROI 改动，不改变 ROI 坐标体系。
- 只影响 `SECONDARY_NAV_DISPLAY` 二级导航投屏路径。
- 如果高德 SDK 内部同时依赖 raw pixel 宽度和 density，这个方案仍然需要实机观察。

## 验证点

1. logcat 里确认：
   - `secondary display render=800x480 density=... baseDensity=...`
   - `CAST perf` 的 `scale` 应接近 0，因为原生渲染尺寸和编码尺寸一致。

2. 画面观察：
   - 地图主体是否比直接 800 原生更接近旧 `1600x960` 方案。
   - 导航箭头/路线是否仍然偏右。
   - 高德内部面板、路名、转向提示是否可读。
   - 右上角高德 logo/水印是否消失；如果仍出现，说明当前 SDK 没走 `setLogoEnable(false)` 或 logo 视图标记发生变化，需要抓一次视图树再补匹配点。

3. 性能观察：
   - 重点看 `CAST perf fps/copy/scale/enc/total/noImage`。
   - 如果 `scale=0` 但 fps 仍不到 24fps，继续看 `copy`、`enc`、`noImage` 分别是谁在卡。

## 回退方式

如果 800 原生适配仍然不理想，优先回退本次微调，再回到 `1600x960` 稳定路径。回退点是本次改动前的 checkpoint：

- `04d2d56 Checkpoint Android screencast transport work`
