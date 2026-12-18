# 开发、构建与实机调试指南

本文档记录 **MiRearXpengWidget** 的构建工具链配置、GitHub Actions 流水线、ADB 双屏调试方法，以及在 **小米 17 Pro（HyperOS 3 / HyperOS 4）** 实机联调过程中定位并解决的全部系统级踩坑纪录。

---

## 1. 构建环境与依赖规格

| 配置项 | 实际版本 / 数值 | 配置文件 |
| :--- | :--- | :--- |
| Android Gradle Plugin (AGP) | `8.13.0` | [build.gradle.kts](file:///c:/Users/13318/Documents/MiRearXpengWidget/build.gradle.kts) |
| Kotlin 插件 | `2.1.10` | [build.gradle.kts](file:///c:/Users/13318/Documents/MiRearXpengWidget/build.gradle.kts) |
| Gradle | `8.13` | [.github/workflows/build-apk.yml](file:///c:/Users/13318/Documents/MiRearXpengWidget/.github/workflows/build-apk.yml) |
| Java / JVM Target | `JDK 17`（本地实测 JDK 21 兼容） | [app/build.gradle.kts](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/build.gradle.kts) |
| `compileSdk` / `targetSdk` / `minSdk` | `36` / `35` / `31` | [app/build.gradle.kts](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/build.gradle.kts) |
| 核心库 | `androidx.core:core-ktx:1.13.1`、`appcompat:1.7.0`、`material:1.12.0`、`constraintlayout:2.1.4`、`lifecycle-runtime-ktx:2.8.6` | [app/build.gradle.kts](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/build.gradle.kts) |
| Shizuku SDK | `dev.rikka.shizuku:api:13.1.5`、`provider:13.1.5` | [app/build.gradle.kts](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/build.gradle.kts) |
| Maven 加速源 | 阿里云 `gradle-plugin` / `google` / `public` 镜像 + `jitpack.io` | [settings.gradle.kts](file:///c:/Users/13318/Documents/MiRearXpengWidget/settings.gradle.kts) |

### 本地命令行编译

```powershell
# 在项目根目录执行（确保 local.properties 指向本机 Android SDK 或已设置 ANDROID_HOME）
gradle assembleDebug
```

若本机未配置全局 `gradle` Wrapper，可直接使用本地 Gradle `8.13` 或 Android Studio 自带的 Gradle 执行 `assembleDebug`。

---

## 2. ADB 双屏调试常用命令集

连接小米 17 Pro 并开启 USB 调试后，以下命令在定位 HyperOS 副屏调度、小组件绑定与视觉渲染问题时极为关键：

```bash
# 1. 查看所有物理屏幕参数与当前活动 DisplayId（确认背屏是否为 Display 1 及 904x572 分辨率）
adb shell dumpsys display | grep -E "DisplayDeviceInfo|mDisplayId="

# 2. 查看各屏幕当前任务栈及 topResumedActivity（排查是否停留在主屏 Display #0）
adb shell dumpsys activity activities | grep -E "Display #|\* Task\{|topResumedActivity="

# 3. 查看已安装的小鹏小组件 Provider 与当前绑定的 widgetId
adb shell dumpsys appwidget | grep -A 25 -i "xiaopeng"

# 4. 分别抓取主屏 (Display 0) 与背屏 (Display 1) 实机截屏用于视觉验收
adb shell screencap -d 0 -p /sdcard/d0.png && adb pull /sdcard/d0.png
adb shell screencap -d 1 -p /sdcard/d1.png && adb pull /sdcard/d1.png

# 5. 手动模拟将指定 taskId 迁移到背屏并唤醒背屏
adb shell am display move-stack <taskId> 1
adb shell input -d 1 keyevent KEYCODE_WAKEUP

# 6. 过滤本应用与系统小组件调度关键日志
adb logcat -s ShizukuRearBridge AppWidgetHostView AppWidgetServiceImpl ActivityStarterImpl
```

---

## 3. HyperOS 3 / 4 实机踩坑全纪录（v1.0.0 ~ v1.0.6）

下表总结了开发与实机联调期间捕获的全部 9 个核心问题、底层根因及最终代码落地位置：

| # | 实机现象 | 定位根因 | 最终解决方案 | 相关文件 |
| :-: | :--- | :--- | :--- | :--- |
| 1 | `am start --display 1` 直接失败 | 小米 `ActivityStarterImpl` 拦截第三方应用直启副屏（`should not allow app show on rear display`） | 先在主屏以 `am start -f 0x10000000` 创建独立任务栈，再通过 `am display move-stack <taskId> 1` 迁入背屏 | [RearShellService.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) |
| 2 | `am start --activity-new-task` 报错 | HyperOS 4 `am start` 不识别 `--activity-new-task` 参数（抛出 `Unknown option`） | 改用标准 Intent Flag `-f 0x10000000`（`FLAG_ACTIVITY_NEW_TASK`） | [RearShellService.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) |
| 3 | 绑定后提示「无法添加微件」 | 传入 `AppCompatActivity` Context 给 `AppWidgetHost.createView()`，导致 `ImageView` 被替换为 `AppCompatImageView`，触发 `RemoteViews$ActionException` | 使用 `context.createConfigurationContext(context.resources.configuration)` 剥离 AppCompat 注入；启动时清理孤儿 `widgetId` | [WidgetHostHolder.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/WidgetHostHolder.kt) |
| 4 | 推送把主界面 `MainActivity` 带进背屏 | 同包名共用 `taskAffinity` 且 `findTaskId` 按包名兜底匹配，导致错移主屏任务栈 | `RearWidgetActivity` 设为 `singleTask` + 独立 `taskAffinity`；`findTaskId` 强制精确匹配 `"$pkgName/$shortClass"` | [AndroidManifest.xml](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/AndroidManifest.xml)、[RearShellService.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) |
| 5 | 首次推送有效，重复推送失败 | 任务已在 `Display #1` 后台时，HyperOS 4 对同屏 `move-stack` 抛出 `Trying to move rootTask to its current taskDisplayArea` | 检测到任务已在 `Display #1` 但非顶层时，先 `move-stack <taskId> 0` 再迁回 `Display #1` 并唤醒 | [RearShellService.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) |
| 6 | 推送后窗口停留在主屏左上角 | 若已在 `Display #1` 最顶层仍执行 `move-stack 0 -> 1`，切换瞬态易被系统卡在主屏左上角 | 新增 `isTaskTopResumedOnDisplay()`（已置顶直接唤醒）与跨屏 3 次 `isTaskOnDisplay()` 校验循环 | [RearShellService.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/RearShellService.kt) |
| 7 | 点击车控或刷新按钮无动画、不更新 | `AppWidgetHost` 同 `widgetId` 仅绑定唯一监听器，主屏预览视图抢占了系统 `RemoteViews` 更新回调 | 引入 `isRearOwningWidget()` 独占机制，推送/背屏运行时清空主屏 `hiddenDataHostContainer`，背屏退出后恢复 | [WidgetHostHolder.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/WidgetHostHolder.kt)、[MainActivity.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/MainActivity.kt) |
| 8 | 实车图羽化遮罩在背屏不生效 | Android 8+ `RemoteViews` 解码出的 `Bitmap` 为 `Bitmap.Config.HARDWARE`，无法直接被软件画布 `PorterDuff.DST_IN` 混合 | 羽化前先通过 `src.copy(Bitmap.Config.ARGB_8888, false)` 转为软件位图 | [XpengWidgetDataExtractor.kt](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/java/com/mirear/xpengwidget/XpengWidgetDataExtractor.kt) |
| 9 | 车模区出现矩形硬切边界 | `bg_car_spotlight` 原 `120dp` 半径在 `450dpi` 背屏上换算高达 `337px`，超出约 `150px` 高的车模区而被硬裁切 | 将 `gradientRadius` 调整为 `24dp`，确保光晕在容器边界内平滑消隐至全透明 | [bg_car_spotlight.xml](file:///c:/Users/13318/Documents/MiRearXpengWidget/app/src/main/res/drawable/bg_car_spotlight.xml) |
