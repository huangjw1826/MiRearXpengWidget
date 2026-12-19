# 1.1.2-dev 架构与边界

## 数据和操作

小鹏汽车官方 V2 组件 → Android AppWidgetHost → WidgetFrame → 主屏预览与独立背屏页面。

- `WidgetHostHolder` 识别 `com.xiaopeng.mycarinfo` 中的 `com.xiaopeng.common.car.widget.provider.WidgetProviderWideV2`。背屏接管时，主屏释放隐藏视图，避免争用更新。
- `XpengWidgetDataExtractor` 从视图读取里程、电量、车牌或车型、时间及可选图像。全局缓存只保留 `XpengCarState`，当前宿主持有可点击视图。隐藏宿主不接收直接触摸。
- `RearStudioRenderer` 供两屏复用。背屏优先读取系统镜头避让区域，无法读取时使用宽度比例估计。
- `ControlPolicy` 检查四个固定槽位。缺失或重复时禁止转发，非加载状态持续约 8 秒仍不完整则退出背屏。相同资源 ID 下的语义变化无法仅靠槽位检查识别。
- `RearWidgetActivity` 通过当前宿主视图触发官方组件的点击入口。反馈只反映本地交互，组件更新不作为车辆动作回执。

## 启动与恢复

首页与磁贴共用 `ShizukuRearBridge.toggle`。显示器按非主屏、物理分辨率及已保存的选择筛选。自动模式在同一系统版本下记忆可用路径。系统拒绝直接启动或页面确认落在主屏时尝试 Shizuku。结果未知时等待显示确认，超时退出，不并发投放。

`RearShellService` 通过受限的 AIDL 方法执行本应用任务迁移、只读候选检查和恢复监听。启动成功以目标页面确认显示编号为准。仅检查 Android 跨屏权限不能证明可注册系统卡片。

亮屏恢复流程如下。

1. 页面到达目标屏后注册显示监听。已授权且支持时由 Shizuku 用户服务监听，注册不可用时保留页面监听。
2. 目标屏从熄屏或低功耗状态转到亮屏，短暂等待系统任务稳定。
3. `DisplayTasks` 只解析目标显示器对应的任务段。原车控任务仍在且前台为系统背屏首页时，通过 `am task focus` 恢复焦点。相机或其他应用在前台时跳过。
4. 页面销毁时注销监听。恢复不创建新车控任务、不重发车辆指令。进程清理、服务停止和重启不保证自动恢复。

## 卡片边界

`CardInventory` 只列出本地候选卡片编号。调试版 `CardRehearsal` 使用应用私有示例数据调用 `CardBridge`，检查选择、备份、冲突和还原。未实现真实系统卡片写入。详见[验证记录](DEV_1_1.md)。
