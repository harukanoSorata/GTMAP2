## 2026-05-11 APP 回退隔离记录

### 结论摘要
- APP 仓库存在明确提交历史。
- 最新提交为：
  - `9c3aafa feat: remember pairing devices and stabilize reconnect flow`
- 该提交主要影响：
  - `MainActivity.kt`
  - `DevicePairingCoordinator.kt`
  - 记住设备 / 重连流程 / 配网入口
- 该提交 **没有直接修改** `ScreencastSender.kt` 和 `ScreenCaptureService.kt` 的已提交历史。

### 重要补充
- 当前主工作区 `C:\Users\Zhun\AndroidStudioProjects\GTMAP2`
  不是干净状态，存在大量 **未提交本地修改**。
- 这些本地修改中，已经涉及：
  - `ScreenCaptureService.kt`
  - `ScreencastSender.kt`
  - `DevicePairingCoordinator.kt`
  - `MainActivity.kt`
- 因此如果直接说“APP 有没有问题”，结论会被当前脏工作区污染。

### 已创建的非破坏性回退快照
为了不破坏当前工作区，已创建两个 `git worktree`：

1. 干净当前提交（无本地未提交改动）
   - `C:\Users\Zhun\AndroidStudioProjects\GTMAP2_clean_9c3aafa`

2. 回退到上一个提交（回退掉 remember pairing / reconnect flow）
   - `C:\Users\Zhun\AndroidStudioProjects\GTMAP2_rollback_6308483`

### 推荐测试顺序
1. 先编译 `GTMAP2_clean_9c3aafa`
   - 用来判断当前主工作区里的未提交改动是否引入了问题。

2. 再编译 `GTMAP2_rollback_6308483`
   - 用来判断 `9c3aafa` 这次“记住设备/重连”提交是否引入了连接行为回归。

### 如何解读结果
- 如果 `clean_9c3aafa` 正常，而当前主工作区异常：
  - 问题来自 APP 当前未提交本地修改。

- 如果 `rollback_6308483` 正常，而 `clean_9c3aafa` 异常：
  - 问题大概率来自提交 `9c3aafa` 的 remember pairing / reconnect 逻辑。

- 如果两个 APP 快照在旧版 ESP 固件上都正常、在当前 ESP 固件上都异常：
  - 根因仍然更偏向 ESP 侧。

### 清理方法
后续若不再需要这些快照，可在主仓库目录执行：

- `git worktree remove C:\Users\Zhun\AndroidStudioProjects\GTMAP2_clean_9c3aafa`
- `git worktree remove C:\Users\Zhun\AndroidStudioProjects\GTMAP2_rollback_6308483`
