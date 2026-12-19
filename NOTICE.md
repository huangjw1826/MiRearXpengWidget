# 使用声明、隐私与第三方致谢

适用于 MiRearXpengWidget 1.1.2-dev。请在绑定组件、授予 Shizuku 权限或允许他人使用手机前阅读。

## 项目关系与授权

本项目是独立的第三方 Android 工具，用于个人学习及设备互联实验。项目未获小米、小鹏汽车或 Shizuku 官方背书。品牌名称用于说明兼容性。车图、标识、商标及官方应用内容的权利归各自权利人所有，仓库不分发小鹏官方客户端。

本仓库尚未为项目自身代码指定开源许可证。下列第三方许可仅适用于相应组件。若要复制、修改或分发项目代码，请先与维护者确认授权范围。

## 车控风险

- 应用通过小鹏汽车 V2 桌面组件现有的点击入口转发操作。请只绑定自己有权使用的账号和车辆。不得借此操作未经授权的车辆。
- 锁屏上仍可显示车辆信息和控制入口。应用不另设 PIN、指纹或人脸验证。系统与小鹏官方的验证要求仍然生效，但不能假设每项操作都需要再次验证。
- 组件布局、按钮含义和车辆状态可能因版本或车型而变化。即使资源编号不变，官方也可能调整对应动作。发现异常请立即关闭背屏、解绑组件，并通过官方应用核实。
- 点按、振动、颜色变化、刷新完成和页面恢复都不代表车辆执行成功。结果不明时请先检查车辆，不要连续重试。请勿在驾驶中操作手机。
- 本项目按现状提供，不承诺服务持续可用、显示实时准确或操作一定成功。请勿将它作为确认车门锁闭、车辆安全或应急处置的唯一依据。

## 数据与权限

| 范围 | 实际用途和保存方式 |
| --- | --- |
| 账号 | 登录由小鹏汽车官方应用完成。本应用不要求输入或保存小鹏账号、密码或令牌 |
| 车况 | 在本机读取官方桌面组件视图，包括续航、电量、车牌或车型、车辆图像及更新时间。在进程内缓存供两屏显示，未建立车况历史数据库 |
| 本地配置 | 应用偏好保存组件 ID 和标签、显示器选择、外观、启动方式、最近成功方式及系统版本标识、防误触选项。调试版模拟选卡还保存示例内容和恢复记录 |
| 系统备份 | 当前清单允许 Android 系统备份。偏好是否备份或迁移取决于设备与系统设置 |
| 网络 | 本版应用未声明互联网权限，未接入分析或广告服务。小鹏官方应用、系统和 Shizuku 的数据处理分别由各自提供方负责 |
| Shizuku | 经用户授权后通过系统调试权限查询任务、启动或迁移本应用页面、确认显示位置、唤醒目标屏幕或恢复已有任务焦点。只读卡片检查按需列出候选编号，不读取卡片正文或改写系统卡片 |

无需 Root。Shizuku 的调试权限高于普通应用权限，请仅向可信构建授权。不使用时可关闭车控、在应用设置中解绑、在 Shizuku 中撤销授权，并按需关闭无线调试和 USB 安装。卸载前请确认自己能通过官方应用独立操作车辆。

反馈问题请提供版本、复现步骤和脱敏日志。请勿公开车牌、车辆识别码、位置、账号、调试地址、配对码、密钥或包含上述内容的截图。

## 依赖与参考

| 组件 | 用途 | 上游许可 |
| --- | --- | --- |
| [Shizuku API 与 Provider](https://github.com/RikkaApps/Shizuku-API) 13.1.5 | 授权和用户服务 | [MIT，Copyright (c) 2021 RikkaW](docs/licenses/Shizuku-API-MIT.txt) |
| [AndroidX](https://developer.android.com/jetpack/androidx) 和 [Material Components](https://github.com/material-components/material-components-android) | Android 兼容库和界面组件 | [Apache License 2.0](docs/licenses/Apache-2.0.txt) |
| [Kotlin 标准库](https://github.com/JetBrains/kotlin) | Kotlin 运行时 | [Apache License 2.0](docs/licenses/Apache-2.0.txt) |
| [JUnit 4](https://github.com/junit-team/junit4) 4.13.2 | 仅本地单元测试 | [EPL 1.0](https://www.eclipse.org/legal/epl-v10.html) |

感谢 [MiRearScreenSwitcher](https://github.com/AntiOblivionis/MiRearScreenSwitcher)、[ReMRSS](https://github.com/lhly/ReMRSS) 和 [RearCharge](https://github.com/NiToot/RearCharge) 提供的背屏使用与兼容性参考。卡片研究参考了[背屏卡片桥](https://github.com/finall1008/rear-card-bridge)和[九号背屏桥](https://github.com/finall1008/ninebot-rear-card)的公开资料。这些项目没有作为本版运行依赖引入。请遵守各项目自己的许可和署名要求。
