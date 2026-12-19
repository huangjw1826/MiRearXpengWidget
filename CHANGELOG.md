# 版本更新日志

## [1.1.2-dev] - 2026-12-19

本次开发版合并 1.1.0 至 1.1.2 的改动。版本代号为 10。

### 修复

- 解决熄屏后车控任务被系统背屏首页遮住的问题。1.1.1 的页面监听在较长待机后恢复不稳定，1.1.2 优先由 Shizuku 用户服务监听目标屏幕。
- 兼容 HyperOS 按显示器报告的 Resumed 记录。仅在同屏原任务仍存在且背屏首页占据前台时尝试恢复，不重新发送车控指令。
- 车控缺项不再顺移补位，读不到电量不再填入示例电量。普通刷新不再闪绿表示实车操作成功。

### 调整

- 主屏采用实时预览、单按钮启停和单独的设置页面。仅匹配小鹏官方 V2 组件，支持控制中心磁贴。
- 增加自动、仅原生和仅 Shizuku 三种启动选项。增加三档防误触，新安装默认跟随系统熄屏。
- 移除查询全部应用、唤醒锁权限和通用命令执行接口。关闭实车图时跳过图像处理。
- 增加隔离检测包、只读卡片检查和调试版示例选卡演练。未实现原生应用卡注册或股票行情替换。

### 升级注意

同签名升级可保留仍有效的 V2 绑定。旧版绑定其他类型组件的用户需要重新绑定。锁屏仍可操作车控，请先阅读[使用声明](NOTICE.md)。[本版验证范围](docs/DEV_1_1.md)包含已知限制。

---

## [1.0.6] - 2026-12-18

### 新增（Added）
- **主/背屏视觉全面重构**：主屏采用单屏暗夜玻璃卡片（`bg_main_card`）、顶部紧凑 Shizuku 状态胶囊（`bg_status_pill_ok` / `bg_status_pill_warn`）、钛金描边 `904:572` 拟真背屏预览框（`bg_rear_bezel`）与翡翠渐变主操作按钮（`bg_primary_cta`）。
- **跨屏迁移多轮确认机制**：`RearShellService` 新增 `isTaskOnDisplay()` 与 `isTaskTopResumedOnDisplay()` 校验；若任务已在目标背屏最顶层则直接唤醒，跨屏迁移后最多重试 3 次确认已落入 `Display #1`。
- **背屏实车图四边羽化融合**：`XpengWidgetDataExtractor.featherEdges()` 对 `img_widget_car` 提取的位图执行四边透明度渐变遮罩（上下 24%/26%、左右 24%/18%），消除原生图矩形边缘。

### 修复（Fixed）
- **根治「推送停留在主屏左上角」**：避免对已在背屏前台的 `RearWidgetActivity` 盲目迁回主屏，确保任务栈稳定停留在 `Display #1` 且 `Display #0` 无残留。
- **修复 `Bitmap.Config.HARDWARE` 羽化失效**：Android 8+ `RemoteViews` 解码的实车图可能为硬件位图，新增向 `Bitmap.Config.ARGB_8888` 转换后再执行软件画布混合。
- **修复车模下方聚光底衬矩形硬边**：将 `bg_car_spotlight` 的 `gradientRadius` 从 `120dp` 收敛为 `24dp`，在 `450dpi` 背屏下使光晕完全柔化消隐于车模容器内，彻底消除裁切矩形边界。
- **修复「右上角胶囊时钟」开关不立即生效**：在 `RearWidgetActivity.applyLayoutPreferences()` 中改为立即同步绑定 `RearStudioRenderer.bind()`。
- **优化右侧提示点视觉**：将 `pageDot` 替换为圆形白点样式 `bg_page_dot`。

### 移除（Removed）
- **彻底移除背屏打开完整小鹏 App 的入口与代码**：清理 `activity_main.xml`、`activity_rear_widget.xml`、`RearWidgetActivity.kt` 与 `ShizukuRearBridge.kt` 中的相关按钮及逻辑，背屏快捷浮层仅保留「重新同步车控」与「关闭背屏」。
- **移除「左侧双摄挖孔避让宽度」滑块**：移除 `seekLeftMargin` 与 `RearPrefs` 中的边距配置项；暗夜棚拍渐变背景（`bg_rear_studio_full`）100% 铺满整个 `904×572` 背屏，前景改由 `DisplayCutout.safeInsetLeft`（实测 `296px ≈ 32.7%`）自动避让。

---

## [1.0.5] - 2026-12-18

### 变更（Changed）
- **彻底去除原生小组件界面展示**：不再在主屏或背屏直接显示小鹏原始 `AppWidgetHostView`，将其完全下沉为 `alpha="0"` 的静默数据与点击代理通道。
- **主/背屏共用同一套暗夜极简 UI**：抽离共享布局 `view_rear_studio_card.xml` 与渲染器 `RearStudioRenderer.kt`，在 `WidgetHostHolder` 中维护全局 `latestCarState` 与 `onCarStateUpdated`，实现主屏预览与背屏显示的 100% 实时状态同步。
- **主屏精简控件**：仅保留核心状态展示、拟真双摄模组预览（`bg_camera_lens`）与常用配置开关。

---

## [1.0.4] - 2026-12-18

### 新增（Added）
- **功能按钮解耦与暗夜极简车控界面**：新增 `XpengWidgetDataExtractor.kt` 与 `ObservingAppWidgetHostView`，遍历提取小鹏原生 `RemoteViews` 的 `odometer_info`、`charge_seekbar`/`low_charge_seekbar`、`plate_number`、`calender`、`img_widget_car`，并将 `widget_refresh` 与 `ic_widget_1..4` 的原生点击通道解耦映射至定制按钮。
- **新增按钮操作动画链路**：点击刷新触发图标旋转，点击车控按钮触发缩放高亮与等待态，收到小鹏 `RemoteViews` 回包更新后闪绿确认（4 秒超时保护）。
- **新增内置暗夜轿跑剪影**：提供 `ic_xpeng_silhouette.xml`，支持切换原车图与内置剪影。

---

## [1.0.3] - 2026-12-18

### 修复（Fixed）
- **修复「按车控/刷新按钮无反应且画面不更新」**：解决 Android 原生 `AppWidgetHost` 单 `widgetId` 监听器抢占问题；引入 `isRearActive` / `isPushingToRear` 背屏独占标志，推送及背屏运行期间主屏不再创建竞争视图；并在 `RearWidgetActivity.onConfigurationChanged` / `onNewIntent` 中以背屏配置重新接管宿主视图。
- **修复「首次推送成功但重复点击推送失败」**：HyperOS 4 下对已位于 `Display #1` 后台的 `taskId` 直接执行 `am display move-stack <taskId> 1` 会抛出 `IllegalArgumentException`，改为先移回主屏 `Display #0` 再迁回 `Display #1` 并补发 `KEYCODE_WAKEUP`。
- **增强 Shizuku Binder 健壮性**：`ShizukuRearBridge` 新增 `RemoteException` 断连自动重绑重试机制。
- **新增非拦截式触控视觉反馈**：在 `RearWidgetActivity.dispatchTouchEvent` 中触发震动反馈与光晕圆点动画。

---

## [1.0.2] - 2026-12-18

### 修复（Fixed）
- **根治绑定小鹏组件后渲染报错「无法添加微件」**：定位到 `AppCompatActivity` 上下文注入 `AppCompatImageView` 导致 `RemoteViews$ActionException`（不支持 `setImageResource(int)`），在 `WidgetHostHolder.createBoundHostView()` 中改用 `context.createConfigurationContext(context.resources.configuration)` 绕过 AppCompat 视图替换；并在 `MiRearApp` 启动时调用 `cleanupOrphanIds()` 清理孤儿 widget ID。
- **区分 4 个同名小鹏小组件**：通过 `WidgetHostHolder.describeProvider()` 与 `xpengPriority()` 明确标注并置顶排序：`WidgetProviderWideV2`（推荐）、`WidgetProviderLarge`、`WidgetProviderWide`、`WidgetProviderSmall`。
- **修复「推送将整个应用主界面带入背屏」与 `am start` 参数错误**：
  - `RearWidgetActivity` 配置独立 `taskAffinity="com.mirear.xpengwidget.rear"` 与 `singleTask`。
  - `findTaskId()` 支持精确匹配 `"$pkgName/$shortClass"`，推送背屏组件时禁用包名兜底。
  - 将 `am start --activity-new-task` 替换为 HyperOS 4 兼容的 `am start -f 0x10000000 -n ...`。

---

## [1.0.1] - 2026-12-18

### 修复（Fixed）
- **绕过 HyperOS 3/4 副屏启动拦截**：实机验证 `am start --display 1` 会被小米 `ActivityStarterImpl` 拦截（`should not allow app show on rear display`），改为先主屏启动任务再通过 `am display move-stack <taskId> 1` 迁入背屏。
- **实机校准小米 17 Pro 背屏规格**：从实机读取物理分辨率 `904×572` 及左侧双摄物理挖孔宽度 `296px`（约 `33%`）。
- **完善 Shizuku 授权诊断与提示**：补充 Binder 接收/死亡监听及详细的授权引导提示文本。

---

## [1.0.0] - 2026-12-18

### 新增（Added）
- **初版工程落地**：完成免 Root `AppWidgetHost` 托管架构、Shizuku `UserService` AIDL 桥接、控制中心 `TileService` 快捷磁贴、初始背屏宿主页及 GitHub Actions 自动编译工作流。
