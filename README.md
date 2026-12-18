# 小米 17 Pro 背屏 · 小鹏汽车车控小组件（免 Root）

[![Android CI](https://img.shields.io/badge/Build-Gradle%208.13%20%7C%20AGP%208.13.0-3DDC84?logo=android)](.github/workflows/build-apk.yml)
[![Target](https://img.shields.io/badge/Target-Xiaomi%2017%20Pro%20(HyperOS%203%2F4)-FF6900)](docs/USER_GUIDE.md)
[![Root](https://img.shields.io/badge/Root-Not%20Required%20(Shizuku)-blue)](docs/ARCHITECTURE.md)
[![Version](https://img.shields.io/badge/Version-v1.0.6-brightgreen)](CHANGELOG.md)

面向 **小米 17 Pro 妙享背屏（`904×572` / `450dpi`）** 的**免 Root**小鹏汽车车控组件宿主应用。通过 Android 原生 `AppWidgetHost` 静默托管官方小鹏桌面小组件、解耦提取车辆实时状态与原生 `PendingIntent`，并结合 **Shizuku** 跨屏调度将定制的「暗夜车库棚拍极简车控界面」无缝呈现至手机背屏。

---

## 核心特性（v1.0.6）

- **全程免 Root，官方原生车控通道**
  - 基于 Android 原生 `AppWidgetManager` + `AppWidgetHost` 绑定已安装的「小鹏汽车」桌面小组件，**无需逆向车控 API、无需输入小鹏账号密码**。
  - 解闭锁、空调、后备箱、寻车/哨兵及车辆状态刷新均直接透传触发小鹏官方 `RemoteViews` 内保留的真实 `PendingIntent`。
- **暗夜棚拍极简 UI（主/背屏 100% 实时同步）**
  - 主屏预览与背屏共享同一套 `view_rear_studio_card.xml` 与 `RearStudioRenderer`：大字续航里程、动态绿/红电量条、车牌/车型与更新时间、四边渐变羽化融合的小鹏实车图（可切换暗夜轿跑剪影）、底部 4 枚高对比线条车控按钮。
  - 暗夜渐变背景 **100% 铺满整个 `904×572` 背屏**（含左侧徕卡双摄模组后方区域），前景内容自动读取系统 `DisplayCutout.safeInsetLeft`（实测 `296px ≈ 32.7%`）精确避让双摄挖孔与右上圆角。
- **HyperOS 3 / 4 实机深度适配**
  - 通过 Shizuku `UserService`（`shell` UID 2000）执行 `am start -f 0x10000000` 与 `am display move-stack <taskId> <displayId>` 绕过 HyperOS 副屏白名单拦截。
  - 内置背屏独占 `AppWidgetHost` 监听器隔离（防止主屏预览抢走 `RemoteViews` 更新）、同屏重复推送校验、防残留回弹（3 次重试确认落入 `Display #1`）与控制中心快捷磁贴（`TileService`）。
- **轻量、纯净的背屏交互**
  - 触控即震动并带有非拦截式光晕反馈；点击车控按钮缩放高亮、刷新图标旋转等待，收到小鹏回包后闪绿确认。
  - 右上角可选磨砂胶囊时钟（主屏开关实时联动）；点击右侧边缘小圆点、时钟或左滑可呼出快捷浮层，支持「重新同步车控」与「关闭背屏」。

---

## 核心技术架构

```mermaid
flowchart LR
    XP["小鹏汽车 App<br/>(官方桌面小组件 Provider)"] -->|"RemoteViews 更新<br/>PendingIntent 通道"| HOST["ObservingAppWidgetHostView<br/>(静默宿主容器)"]
    HOST -->|"解耦提取数据与点击事件"| EXT["XpengWidgetDataExtractor<br/>(续航/电量/车图/按钮引用)"]
    EXT -->|"全局状态 & 回调"| HOLDER["WidgetHostHolder<br/>(主/背屏监听隔离)"]
    HOLDER -->|"未推送时同步预览"| MAIN["MainActivity<br/>(904:572 拟真预览)"]
    HOLDER -->|"推送后独占渲染"| REAR["RearWidgetActivity<br/>(Display #1 暗夜极简界面)"]
    MAIN -->|"一键推送 / 快捷磁贴"| BRIDGE["ShizukuRearBridge"]
    BRIDGE -->|"Binder IPC"| SHELL["RearShellService<br/>(am display move-stack)"]
    SHELL -->|"迁移并校验落位 + 唤醒"| REAR
```

> 详细架构设计、AIDL 接口、HyperOS 跨屏任务栈状态机与图像处理原理请阅读 [系统架构与实现原理](docs/ARCHITECTURE.md)。

---

## 快速开始

### 1. 环境准备
- **设备**：小米 17 Pro（已验证 HyperOS 3 / HyperOS 4，Android 12+ / `minSdk = 31`）
- **必需应用**：
  1. [小鹏汽车 App](https://www.xiaopeng.com/)（已登录并绑定车辆，确保其桌面小组件可正常刷新）
  2. [Shizuku](https://shizuku.rikka.app/)（建议 `v13.6.0+`，通过系统「无线调试」免 Root 启动）

### 2. 编译安装

- **方式一：本地 Gradle / Android Studio 编译**
  ```bash
  # 在项目根目录执行（需 JDK 17+ 与 Android SDK Platform 36）
  ./gradlew assembleDebug
  # 生成的 APK 位于 app/build/outputs/apk/debug/app-debug.apk
  ```
- **方式二：GitHub Actions 云端自动构建**
  - 仓库已内置 [.github/workflows/build-apk.yml](.github/workflows/build-apk.yml)，推送至 `main` / `master` 或手动触发 `workflow_dispatch` 即可在 Actions Artifacts 下载 `MiRearXpengWidget-debug-apk`。

### 3. 手机端配置与推送
1. 启动 **Shizuku**（开发者选项 → 无线调试 → 配对并启动服务）。
2. 为 **本应用** 与 **小鹏汽车 App** 开启 HyperOS 保活权限：省电策略设为 **无限制**，开启 **自启动**、**锁屏显示**、**后台弹出界面**。
3. 打开「小鹏背屏车控」：
   - 点击右上角状态胶囊 **「点击授权 Shizuku」** 完成授权。
   - 点击「车控数据源」右侧的 **「更换」**，选择置顶的 **「★ [小鹏] 车控卡片 V2 (4×2，含车模与4个车控键) ★推荐背屏」**。
   - 按需切换「右上角胶囊时钟」「背屏保持常亮」「使用小鹏原车图」开关，在上方 `904:572` 拟真预览框确认效果。
   - 点击底部 **「推送到小米 17 Pro 背屏」**（或下拉控制中心添加 **「背屏小鹏车控」** 快捷磁贴一键拉起）。

> 完整操作指南、4 个小鹏小组件区别及常见问题排查请参阅 [用户使用指南](docs/USER_GUIDE.md)。

---

## 目录结构

```text
MiRearXpengWidget/
├── .github/workflows/
│   └── build-apk.yml                  # GitHub Actions 自动编译 Debug APK
├── docs/
│   ├── ARCHITECTURE.md                # 系统架构、模块职责与核心技术方案
│   ├── USER_GUIDE.md                  # 手机端配置、使用与故障排查手册
│   └── DEV_AND_DEBUG.md               # 构建环境、ADB 实机调试与 HyperOS 踩坑记录
├── app/
│   ├── build.gradle.kts               # 模块构建配置 (compileSdk 36 / targetSdk 35 / v1.0.6)
│   └── src/main/
│       ├── AndroidManifest.xml        # 主/背屏 Activity (taskAffinity 隔离)、TileService 与 Shizuku Provider
│       ├── aidl/com/mirear/xpengwidget/
│       │   └── IRearShellService.aidl # Shizuku UserService 跨进程接口
│       ├── java/com/mirear/xpengwidget/
│       │   ├── MiRearApp.kt           # Application 入口，初始化宿主与清理孤儿 widgetId
│       │   ├── MainActivity.kt        # 主屏控制台与 904:572 拟真背屏预览
│       │   ├── RearWidgetActivity.kt  # 背屏专用全屏宿主 Activity
│       │   ├── RearWidgetTileService.kt # 下拉控制中心快捷磁贴
│       │   ├── WidgetHostHolder.kt    # 全局 AppWidgetHost 生命周期与监听独占隔离
│       │   ├── XpengWidgetDataExtractor.kt # RemoteViews 数据解耦提取与图像羽化
│       │   ├── RearStudioRenderer.kt  # 主/背屏共享暗夜极简 UI 渲染器
│       │   ├── ShizukuRearBridge.kt   # Shizuku 权限、UserService 绑定与任务重连重推
│       │   ├── RearShellService.kt    # 运行于 shell UID 的跨屏启动与校验服务
│       │   └── RearPrefs.kt           # SharedPreferences 持久化配置
│       └── res/
│           ├── drawable/              # 暗夜棚拍背景、聚光灯、图标、状态胶囊与拟真双摄环
│           ├── layout/                # activity_main、activity_rear_widget、view_rear_studio_card
│           └── values/                # 字符串与主题样式
├── build.gradle.kts                   # AGP 8.13.0 / Kotlin 2.1.10
├── settings.gradle.kts                # Maven 镜像与仓库配置
├── gradle.properties                  # Gradle JVM 与 AndroidX 配置
├── CHANGELOG.md                       # v1.0.0 ~ v1.0.6 完整演进记录
└── README.md                          # 项目说明文档
```

---

## 文档导航

| 文档 | 内容说明 |
| :--- | :--- |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 硬件规格、模块清单、数据解耦与控制流、`RearShellService` 跨屏状态机及核心工程难点 |
| [docs/USER_GUIDE.md](docs/USER_GUIDE.md) | 权限配置、Shizuku 指引、数据源选型、背屏手势与高频 FAQ |
| [docs/DEV_AND_DEBUG.md](docs/DEV_AND_DEBUG.md) | 本地与 CI 编译说明、ADB 双屏调试指令集、HyperOS 3/4 实机 9 大踩坑全纪录 |
| [CHANGELOG.md](CHANGELOG.md) | 从 `v1.0.0` 到 `v1.0.6` 的完整版本变更历史 |

---

## 安全与免责声明

- 本项目**不存储、不读取、不上传**任何小鹏账号凭证或车辆隐私数据，亦不对小鹏汽车客户端做任何反编译或接口逆向；所有车辆信息与控制动作均通过 Android 系统标准 `AppWidgetHost` 机制由官方小鹏小组件直接提供。
- 跨屏投送仅依赖用户主动授权的 Shizuku 调试权限调用系统 `am` / `dumpsys` / `input` 命令，无任何 Root 或系统分区修改。
- 本项目与小米公司（Xiaomi）及小鹏汽车（XPENG）无任何官方关联，仅作个人学习与车机互联体验探索之用。
