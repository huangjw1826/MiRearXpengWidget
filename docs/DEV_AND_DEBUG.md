# 构建与调试

## 构建 1.1.2-dev

使用 JDK 17、Gradle 8.13、Android SDK 36 和 Android Gradle Plugin 8.13.0。最低 API 31，目标 API 35。设置 ANDROID_HOME 或在未跟踪的 local.properties 中配置 sdk.dir。仓库没有 Gradle Wrapper，请使用已安装的 Gradle。

```sh
gradle assembleDebug testDebugUnitTest lintDebug
```

普通调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。单元测试和 Lint 报告位于 `app/build/reports/`。调试密钥、local.properties、设备日志和安装包不提交到 Git。

[GitHub Actions](../.github/workflows/build-apk.yml) 在推送到 main、master 或手动触发时运行 assembleDebug，上传 MiRearXpengWidget-debug-apk。该工作流不运行本地完整测试。不同环境或不同运行生成的调试签名可能不同。安装前检查包名、来源和签名，避免为覆盖安装而误删原有绑定。

## 隔离测试直接启动能力

```sh
gradle -PrearProbe=true assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.mirear.xpengwidget.probe/com.mirear.xpengwidget.ProbeActivity
adb logcat -d -s MiRearCheck:I
adb uninstall com.mirear.xpengwidget.probe
```

检测包使用独立包名，不含车控页面和 Shizuku 授权入口。输出路径与普通调试包相同，分发前务必重新构建普通版并确认包名为 `com.mirear.xpengwidget`。仅在自己的测试设备上运行，连接多台设备时使用 adb -s 指定目标。

## 排查亮屏后消失

```sh
adb shell am stack list
adb shell dumpsys activity activities
adb logcat -d -s RearWake:I
```

依次记录熄屏前、系统首页遮盖时、重新点亮后的显示编号、车控任务编号和可见状态。查看目标显示器段中的 Resumed 记录，避免误用全局摘要。正常恢复应复用原任务，关闭车控后不应恢复。测试无需向车辆发送指令。系统转储可能包含其他应用和设备信息，请勿公开原始输出。

## 历史调试记录

以下仅记录 1.0.x 的排查过程。当前行为以[架构文档](ARCHITECTURE.md)和[真机记录](DEV_1_1.md)为准。

## 3. HyperOS 3 / 4 实机踩坑全纪录（v1.0.0 ~ v1.0.6）

下表总结了开发与实机联调期间捕获的全部 9 个核心问题、底层根因及最终代码落地位置：

| # | 实机现象 | 定位根因 | 最终解决方案 | 相关文件 |
| :-: | :--- | :--- | :--- | :--- |
| 1 | `am start --display 1` 直接失败 | 小米 `ActivityStarterImpl` 拦截第三方应用直启副屏（`should not allow app show on rear display`） | 先在主屏以 `am start -f 0x10000000` 创建独立任务栈，再通过 `am display move-stack <taskId> 1` 迁入背屏 | [RearShellService.kt](../app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) |
| 2 | `am start --activity-new-task` 报错 | HyperOS 4 `am start` 不识别 `--activity-new-task` 参数（抛出 `Unknown option`） | 改用标准 Intent Flag `-f 0x10000000`（`FLAG_ACTIVITY_NEW_TASK`） | [RearShellService.kt](../app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) |
| 3 | 绑定后提示「无法添加微件」 | 传入 `AppCompatActivity` Context 给 `AppWidgetHost.createView()`，导致 `ImageView` 被替换为 `AppCompatImageView`，触发 `RemoteViews$ActionException` | 使用 `context.createConfigurationContext(context.resources.configuration)` 剥离 AppCompat 注入；启动时清理孤儿 `widgetId` | [WidgetHostHolder.kt](../app/src/main/java/com/mirear/xpengwidget/WidgetHostHolder.kt) |
| 4 | 推送把主界面 `MainActivity` 带进背屏 | 同包名共用 `taskAffinity` 且 `findTaskId` 按包名兜底匹配，导致错移主屏任务栈 | `RearWidgetActivity` 设为 `singleTask` + 独立 `taskAffinity`；`findTaskId` 强制精确匹配 `"$pkgName/$shortClass"` | [AndroidManifest.xml](../app/src/main/AndroidManifest.xml)、[RearShellService.kt](../app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) |
| 5 | 首次推送有效，重复推送失败 | 任务已在 `Display #1` 后台时，HyperOS 4 对同屏 `move-stack` 抛出 `Trying to move rootTask to its current taskDisplayArea` | 检测到任务已在 `Display #1` 但非顶层时，先 `move-stack <taskId> 0` 再迁回 `Display #1` 并唤醒 | [RearShellService.kt](../app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) |
| 6 | 推送后窗口停留在主屏左上角 | 若已在 `Display #1` 最顶层仍执行 `move-stack 0 -> 1`，切换瞬态易被系统卡在主屏左上角 | 新增 `isTaskTopResumedOnDisplay()`（已置顶直接唤醒）与跨屏 3 次 `isTaskOnDisplay()` 校验循环 | [RearShellService.kt](../app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) |
| 7 | 点击车控或刷新按钮无动画、不更新 | `AppWidgetHost` 同 `widgetId` 仅绑定唯一监听器，主屏预览视图抢占了系统 `RemoteViews` 更新回调 | 引入 `isRearOwningWidget()` 独占机制，推送/背屏运行时清空主屏 `hiddenDataHostContainer`，背屏退出后恢复 | [WidgetHostHolder.kt](../app/src/main/java/com/mirear/xpengwidget/WidgetHostHolder.kt)、[MainActivity.kt](../app/src/main/java/com/mirear/xpengwidget/MainActivity.kt) |
| 8 | 实车图羽化遮罩在背屏不生效 | Android 8+ `RemoteViews` 解码出的 `Bitmap` 为 `Bitmap.Config.HARDWARE`，无法直接被软件画布 `PorterDuff.DST_IN` 混合 | 羽化前先通过 `src.copy(Bitmap.Config.ARGB_8888, false)` 转为软件位图 | [XpengWidgetDataExtractor.kt](../app/src/main/java/com/mirear/xpengwidget/XpengWidgetDataExtractor.kt) |
| 9 | 车模区出现矩形硬切边界 | `bg_car_spotlight` 原 `120dp` 半径在 `450dpi` 背屏上换算高达 `337px`，超出约 `150px` 高的车模区而被硬裁切 | 将 `gradientRadius` 调整为 `24dp`，确保光晕在容器边界内平滑消隐至全透明 | [bg_car_spotlight.xml](../app/src/main/res/drawable/bg_car_spotlight.xml) |
