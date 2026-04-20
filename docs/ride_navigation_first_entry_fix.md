# 首次进入骑行导航异常问题修复记录

## 问题现象

在首页搜索目的地后，第一次点击“导航”会进入异常的导航页：

- 页面会出现北京底图
- 语音播报是正常的
- 但导航地图、路线或跟随表现不正常
- 退出回首页后再次点击“导航”，功能又恢复正常

## 根因分析

这次问题最终确认有两个关键原因叠加：

### 1. 首次进入导航时错误地把首页地图位置作为骑行导航起点兜底

原实现里，`MainActivity` 会把首页 `MapView` 拿到的 `lastLocation` 作为起点传给 `RideNaviActivity`。

`RideNaviActivity` 在高德导航 SDK 还没有给出稳定 `AMapNaviLocation` 时，会在回退逻辑中使用这个首页位置强行算路。

这会带来两个风险：

- 首页地图定位和导航 SDK 定位不是同一条链路
- 首次进入时首页位置可能还是缓存位置、网络位置或未稳定位置

一旦用这个不稳定起点算路成功，后续即使导航 SDK 自己拿到了更准确的位置，也不会重新纠正首条路线，表现出来就是“有播报，但导航页面异常”。

### 2. 骑行视图模式设置顺序不符合高德官方要求

高德导航官方文档明确要求：

- 如果使用骑行/步行模式，必须在初始化 `AMapNaviView` 之前先调用 `AMapNavi.setIsNaviTravelView(true)`

项目原来的顺序是：

1. `setContentView`
2. `naviView.onCreate(...)`
3. `initNavi()`
4. `setIsNaviTravelView(true)`

这个顺序会让首次进入页面时，`AMapNaviView` 先按默认视图完成初始化，再切换为骑行视图，容易出现首进状态错误、二次进入恢复正常的问题。

高德 Demo 的骑行示例使用的是正确顺序：

1. 先拿到 `AMapNavi`
2. 先调用 `setIsNaviTravelView(true)`
3. 再初始化 `AMapNaviView`

## 修复方案

### 1. 去掉首页地图坐标传入导航页的起点兜底

调整后：

- `MainActivity` 启动导航时只传终点
- 不再把首页 `Location` 作为起点传给 `RideNaviActivity`

这样导航页的起点完全交给高德导航 SDK 自己确定。

### 2. 删除导航页中的首页起点回退算路逻辑

调整后：

- `RideNaviActivity` 不再使用首页传入起点算路
- 不再使用延时回退的起点兜底策略
- 只有在收到可用的 `AMapNaviLocation` 后，才调用 `calculateRideRoute(end)`

### 3. 收紧导航定位可用性判断

导航页现在只会在以下条件满足时才发起骑行算路：

- 坐标不为 `0,0`
- 纬度范围在导航 SDK 支持范围内
- 定位时间不超过 15 秒
- 定位精度不大于 80 米

这样可以避免把过旧或过粗的定位当成首条导航起点。

### 4. 按官方要求提前设置骑行视图模式

调整后顺序变为：

1. `readIntentConfig()`
2. `initNavi()`
3. `aMapNavi.setIsNaviTravelView(true)`
4. `setContentView(...)`
5. `naviView.onCreate(...)`

这一步是本次真正解决“第一次异常、第二次正常”的关键修复点。

## 涉及文件

- `app/src/main/java/com/gtapp/gtmap/MainActivity.kt`
- `app/src/main/java/com/gtapp/gtmap/RideNaviActivity.kt`

## 验证结果

本次修复后已完成以下验证：

- `:app:compileDebugKotlin` 通过
- `:app:assembleDebug` 通过
- 真机复测确认首次进入骑行导航问题已解决

## 参考资料

- 高德官方文档 `AMapNaviViewOptions`
  - 骑行/步行模式需在初始化 `AMapNaviView` 前设置 `setIsNaviTravelView(true)`
- 高德官方 Demo `RideRouteCalculateActivity`
  - 先设置骑行视图，再初始化导航页面

## 结论

这次问题本质上不是语音播报问题，而是“首次进入导航页面时的视图初始化顺序和起点来源都不稳定”。

修复后，骑行导航的首进流程已经统一为：

- 首页只负责选择终点
- 导航页只依赖高德导航 SDK 自己的导航定位
- 骑行视图在 `AMapNaviView` 初始化前完成设置

因此首次进入和再次进入的行为现在已经一致。
