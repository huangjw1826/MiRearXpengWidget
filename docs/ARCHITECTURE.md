# 系统架构与实现原理

本文档面向开发者与高级用户，详细阐述 **MiRearXpengWidget（v1.0.6）** 在 **小米 17 Pro（HyperOS 3/4）** 上实现免 Root 背屏小鹏车控的技术架构、模块职责、跨屏调度状态机及实机工程解决方案。

---

## 1. 目标硬件与系统环境规格

经小米 17 Pro 实机 `dumpsys display`、`dumpsys window` 与 `DisplayCutout` 实测确认：

| 参数项 | 实测规格 | 说明 |
| :--- | :--- | :--- |
| 背屏逻辑标识 | `Display #1`（非默认副屏） | 由 `ShizukuRearBridge.detectRearDisplayId()` 自动匹配宽高范围 `800..1100 × 450..700` |
| 物理分辨率 | `904 × 572` px | 宽高比 `904:572`，主屏预览框 `previewFrame` 严格按此比例约束 |
| 屏幕密度 | `450 dpi` | 需注意部分 `dp` 资源（如 `bg_car_spotlight`）在 `450dpi` 下会放大约 `2.8125×` |
| 左侧双摄挖孔 | `296 px`（`296 / 904 ≈ 32.7%`） | 通过 `WindowInsets.displayCutout.safeInsetLeft` 动态读取，默认兜底 `0.327f` |
| 背屏背景策略 | 100% 满屏铺满 | `bg_rear_studio_full` 铺满整个 `904×572` 屏幕（含左侧双摄后方区域），仅前景安全区做 `paddingStart` 避让 |
| 系统限制 | HyperOS 3 / HyperOS 4 副屏白名单 | `ActivityStarterImpl` 直接拦截 `am start --display 1`，必须通过任务栈迁移实现 |

---

## 2. 模块清单与职责划分

### 2.1 清单与跨进程接口

| 文件 | 关键配置 / 接口定义 | 职责说明 |
| :--- | :--- | :--- |
| [AndroidManifest.xml](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/AndroidManifest.xml) | `QUERY_ALL_PACKAGES`、`WAKE_LOCK`；`MainActivity`（`singleTop`）；`RearWidgetActivity`（`singleTask`、`taskAffinity="com.mirear.xpengwidget.rear"`、`excludeFromRecents="true"`、`showWhenLocked="true"`、`turnScreenOn="true"`）；`RearWidgetTileService`；`ShizukuProvider` | 隔离主屏与背屏任务栈，声明锁屏亮屏展示、快捷磁贴与 Shizuku 权限接收 |
| [IRearShellService.aidl](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/aidl/com/mirear/xpengwidget/IRearShellService.aidl) | `destroy() = 16777114`、`launchAndMoveToDisplay(componentFlatName, displayId, allowPackageFallback) = 1`、`execShell(command) = 2` | 定义主进程与 Shizuku `UserService`（`shell` UID 2000）之间的跨进程接口 |

### 2.2 核心 Kotlin 类职责

| 类 / 单例 | 所在文件 | 核心职责 |
| :--- | :--- | :--- |
| `MiRearApp` | [MiRearApp.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/MiRearApp.kt) | `Application` 入口；初始化 `WidgetHostHolder` 并调用 `cleanupOrphanIds()` 清理未绑定残余 `widgetId` |
| `WidgetHostHolder` | [WidgetHostHolder.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/WidgetHostHolder.kt) | 全局 `AppWidgetHost`（`HOST_ID = 0x17A0`）管理器；封装 `ObservingAppWidgetHost` / `ObservingAppWidgetHostView`、维护 `isRearActive`/`isPushingToRear` 监听器独占标志、全局 `latestCarState` 同步与小鹏小组件排序识别 |
| `XpengWidgetDataExtractor` | [XpengWidgetDataExtractor.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/XpengWidgetDataExtractor.kt) | 遍历小鹏原生 `AppWidgetHostView` 树，解耦提取 `XpengCarState`（续航、电量、车名/车牌、更新时间、车模图、刷新状态、刷新 View 与 4 枚车控 View 引用），并对原生车模图做四边透明羽化 |
| `RearStudioRenderer` | [RearStudioRenderer.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/RearStudioRenderer.kt) | 主/背屏共用的暗夜极简 UI 渲染器；绑定 `ViewRearStudioCardBinding`，处理挖孔 `contentSafeArea` 左边距、胶囊时钟显隐、电量条动态比例及未绑定/等待同步占位态 |
| `MainActivity` | [MainActivity.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/MainActivity.kt) | 主屏控制台；管理 Shizuku 状态、小组件系统绑定（`ACTION_APPWIDGET_BIND` / `ACTION_APPWIDGET_CONFIGURE`）、`hiddenDataHostContainer` 静默数据采集、实时渲染 `904:572` 拟真背屏预览与触发推送 |
| `RearWidgetActivity` | [RearWidgetActivity.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/RearWidgetActivity.kt) | 背屏专用全屏宿主；配置 `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`、隐藏系统栏、接管独占 `AppWidgetHostView`、代理点击动画与震动光晕反馈、响应左滑/边缘点击快捷菜单 |
| `RearWidgetTileService` | [RearWidgetTileService.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/RearWidgetTileService.kt) | 下拉控制中心 `TileService`，检测 Shizuku 权限状态并支持一键触发 `launchRearWidgetActivity()` |
| `ShizukuRearBridge` | [ShizukuRearBridge.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/ShizukuRearBridge.kt) | 封装 Shizuku 可用性与授权检查、`UserService`（后缀 `rear_shell`）异步绑定、背屏 `DisplayId` 自动探测与 `RemoteException` 自动重连重推 |
| `RearShellService` | [RearShellService.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) | 运行于 Shizuku `shell` 进程；解析 `am stack list` 与 `dumpsys activity activities`，执行精准启动、同屏重推前置与跨屏 3 次确认迁移 |
| `RearPrefs` | [RearPrefs.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/RearPrefs.kt) | `SharedPreferences`（`mi_rear_xpeng_prefs`）持久化：绑定 `widgetId`、标签、目标 `rearDisplayId`、胶囊时钟开关、常亮开关、原车图开关 |

---

## 3. 数据解耦与控制流

本项目不直接展示小鹏自带的桌面小组件 UI，而是将其作为**底层透明数据与事件代理通道**（`alpha="0"`、`clickable="false"`、`focusable="false"`），上层叠加共享的 `view_rear_studio_card.xml`：

```mermaid
sequenceDiagram
    autonumber
    participant XP as 小鹏汽车 App (WidgetProvider)
    participant SYS as Android AppWidgetService
    participant HV as ObservingAppWidgetHostView
    participant EXT as XpengWidgetDataExtractor
    participant UI as RearStudioRenderer (主屏/背屏)

    Note over HV,UI: 用户在背屏点击「解闭锁 / 空调 / 后备箱 / 寻车 / 刷新」
    UI->>UI: triggerButtonPulse() / startRefreshSpin()<br/>震动 + 蓝光缩放或旋转等待 (4s 超时)
    UI->>HV: targetView.performClick()
    HV->>SYS: 触发原生 PendingIntent
    SYS->>XP: 下发真实车控指令 (蓝牙 / 云端)
    XP-->>SYS: 指令回包，更新 RemoteViews
    SYS-->>HV: updateAppWidget(remoteViews)
    HV-->>EXT: post { onRemoteViewsUpdated(this) }
    EXT->>EXT: 遍历视图树提取最新数据并羽化车图
    EXT->>UI: WidgetHostHolder.updateCarState(state)<br/>-> RearStudioRenderer.bind()
    UI->>UI: clearPendingFeedback(flashSuccess = true)<br/>按钮闪绿确认 / 停止旋转
```

### 提取的关键资源 Entry Name 映射

`XpengWidgetDataExtractor.extract()` 通过 `view.resources.getResourceEntryName(id)` 匹配小鹏组件内部节点（不依赖固定整型 ID，兼容小鹏版本升级）：

| 小鹏内部资源名 | 控件类型 | 提取内容 / 用途 |
| :--- | :--- | :--- |
| `odometer_info` | `TextView` | 当前纯电/综合续航数值 |
| `charge_seekbar` | `ProgressBar` | 正常电量百分比（`progress * 100f / max`） |
| `low_charge_seekbar` | `ProgressBar` | 低电量状态百分比（同步标记 `isLowBattery = true`，进度条切红） |
| `charge_soc` | `TextView` | 电量百分比文本兜底正则提取 |
| `plate_number` | `TextView` | 车牌号或车辆名称 |
| `calender` | `TextView` | 车辆状态最后更新时间 |
| `img_widget_car` | `ImageView` | 小鹏官方实时车模位图（经 `featherEdges` 羽化后显示） |
| `img_reload` | `View` | 同步中加载指示状态（`visibility == VISIBLE` 时视为 `isReloading`） |
| `widget_refresh` | `View` | 刷新按钮引用，绑定至 `llMetaRefresh` 点击事件 |
| `ic_widget_1` ~ `ic_widget_4` | `View` | 4 枚底部车控按钮引用，按序绑定至 `btnCarLock`、`btnCarAc`、`btnCarTrunk`、`btnCarFind`（若未命中则降级读取 `widget_control_buttons` 下可点击子 View） |

---

## 4. HyperOS 跨屏启动与任务栈状态机

在小米 17 Pro（HyperOS 3/4）上，系统 `ActivityStarterImpl` 会拦截常规的 `am start --display 1` 请求。同时，为了防止主界面 `MainActivity` 被误迁移或推送后窗口停留在主屏左上角，系统采用 **`taskAffinity` 隔离 + `RearShellService` 状态机**：

```mermaid
flowchart TD
    START(["launchAndMoveToDisplay(component, displayId)"]) --> FIND["am stack list 精准匹配<br/>pkgName/shortClass 查找 taskId"]
    FIND --> EXIST{"taskId 是否已存在?"}
    EXIST -- "是" --> TOP{"isTaskTopResumedOnDisplay<br/>(taskId, displayId)?"}
    TOP -- "是: 已在背屏最顶层" --> WAKE1["input -d displayId keyevent KEYCODE_WAKEUP"]
    WAKE1 --> OK1(["返回 OK:already_top"])
    TOP -- "否" --> OND{"isTaskOnDisplay<br/>(taskId, displayId)?"}
    OND -- "是: 在背屏后台<br/>(如被背屏桌面盖住)" --> M0["am display move-stack taskId 0<br/>先移回主屏重置层级"]
    M0 --> MOVE
    OND -- "否: 在主屏或其他屏" --> MOVE
    EXIST -- "否: 首次启动" --> AMSTART["am start -f 0x10000000 -n component<br/>轮询最多 3s 等待 taskId 生成"]
    AMSTART --> MOVE["循环最多 3 次:<br/>am display move-stack taskId displayId<br/>-> isTaskOnDisplay() 校验"]
    MOVE --> WAKE2["input -d displayId keyevent KEYCODE_WAKEUP"]
    WAKE2 --> CONF{"isTaskOnDisplay 确认落入?"}
    CONF -- "是" --> OK2(["返回 OK:task=...,display=..."])
    CONF -- "否" --> ERR(["返回 ERR:move_not_confirmed"])
```

---

## 5. 关键工程问题与技术方案

### 5.1 单 `AppWidgetHost` 监听器隔离（解决按钮点击后画面不刷新）
- **问题**：Android 系统 `AppWidgetHost` 对同一个 `appWidgetId` 在同一进程内只维护最后一个调用 `createView()` 的 `AppWidgetHostView` 回调。如果背屏启动后主屏的 `hiddenDataHostContainer` 仍然保留宿主视图，系统下发的 `RemoteViews` 更新会被主屏视图抢走。
- **方案**：`WidgetHostHolder` 引入 `@Volatile var isRearActive` 与 `isPushingToRear`（通过 `isRearOwningWidget()` 聚合）。开始推送时即清空主屏 `hiddenDataHostContainer`，仅允许 `RearWidgetActivity` 以 `forRear = true` 创建宿主视图；在 `RearWidgetActivity.onDestroy()` 退出后才恢复主屏静默监听，并通过 `latestCarState` 无缝延续状态。

### 5.2 绕过 AppCompat 视图注入（解决 `RemoteViews$ActionException`）
- **问题**：将 `AppCompatActivity` 作为 Context 传入 `appWidgetHost.createView()` 时，AppCompat 的自定义 `LayoutInflater` 会把 `RemoteViews` 里的原生 `ImageView` 替换为 `AppCompatImageView`，引发 `RemoteViews$ActionException: view: androidx.appcompat.widget.AppCompatImageView can't use method with RemoteViews: setImageResource(int)`。
- **方案**：在 `WidgetHostHolder.createBoundHostView()` 中使用 `context.createConfigurationContext(context.resources.configuration)` 生成既保留当前屏幕 DPI/尺寸配置、又剥离 AppCompat `LayoutInflater` 拦截的纯系统配置上下文来构建 `AppWidgetHostView`。

### 5.3 `HARDWARE` 位图转 `ARGB_8888` 四边渐变羽化
- **问题**：小鹏 `RemoteViews` 解码的实车图在 Android 8+ 上可能使用 `Bitmap.Config.HARDWARE` 存储，无法直接在软件 `Canvas` 上执行 `PorterDuff.Mode.DST_IN` 遮罩混合，导致实车图边缘硬裁切并出现矩形色块。
- **方案**：在 `XpengWidgetDataExtractor.featherEdges()` 中检测到 `Bitmap.Config.HARDWARE` 时，先调用 `src.copy(Bitmap.Config.ARGB_8888, false)` 转为软件可变通道，再分别沿垂直（顶部 `24%`、底部 `26%`）与水平（左侧 `24%`、右侧 `18%`）施加双向 `LinearGradient` 透明羽化。

### 5.4 `450dpi` 背屏下聚光底衬圆角裁切修正
- **问题**：在背屏中部的 `ivStudioCar` 区域（高约 `150px`），原 `bg_car_spotlight.xml` 设置了 `gradientRadius="120dp"`，在小米 17 Pro `450dpi` 背屏换算后达到 `337px`（直径超 `670px`），超出车模容器边界形成明显的矩形色块硬边。
- **方案**：将 `gradientRadius` 收敛至 `24dp`，使径向光晕在到达车模区边缘之前衰减至 `#00000000` 完全消隐，实车图呈现无接缝悬浮棚拍效果。
