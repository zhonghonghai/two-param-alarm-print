>  最后更新：2026-12-29

固定版本：AGP 8.4.2 + Gradle 8.6 + Gradle JDK 17

> **分工 A 整改状态（2026-12-29 晚更新）**：本工程已接入 A 的正式 `AlarmRecorder` / `HealthStatsProvider`，报警经 B `HealthRepository.insertSession` 落 SQLite，报告统计不再使用 Mock。实时报警改为每个异常周期首次有效异常立即报警一次，同周期持续异常不重复弹窗，不再连续计数或 15 分钟复测；提示音完整播放两遍后停止。T1/T2/血压/脉搏各自维护周期，T1、T2 首次同时异常会各弹一次并依次显示。体温异常即使没有启动/完成 NIBP 测量，也会由 `MeasurementRecorder.saveTemperatureAlert` 写一条 `hasNibp=false` 测量及关联 alarm；T1/T2 同时异常是一条体温测量记录、两条 `temp_low/high` 报警。此前循环版已推送到 PR #12，但本次本地改动按用户要求**仅保留在本地 `main` 与 A 分支，尚未推送**。完整清单、验证数字、仍待 C 确认的配置/蓝牙/解析器事项见 [A_INTEGRATION_REPORT.md](A_INTEGRATION_REPORT.md)。第 5 节保留 r5 交付时的历史描述。
## 1\. 项目简介
NIBPMonitor 是一个 Android 医疗信号采集应用：通过蓝牙连接采集设备，读取并显示双通道体温、无创血压（袖带压、收缩压、舒张压、平均压、脉率）等数据。
仓库描述里的项目目标是“两参（BloodPressure \& Temperature）信号处理、参数超限报警与报警记录打印系统”；当前源码以采集显示链路为主，具体功能以代码为准。
### 1.1 主要源码

|文件|作用|
|-|-|
|`app/src/main/java/com/leyutek/nibpmonitor/MainActivity.java`|主界面入口：显示数据、界面逻辑|
|`app/src/main/java/com/leyutek/nibpmonitor/BluetoothListActivity.java`|蓝牙扫描、配对和选择设备|
|`app/src/main/java/com/leyutek/nibpmonitor/BluetoothService.java`|蓝牙连接、收发线程和连接状态管理|
|`app/src/main/java/com/leyutek/nibpmonitor/tool/PackUnpack.java`|数据协议常量、打包与解包|
|`app/src/main/java/com/leyutek/nibpmonitor/tool/ProParaBoardData.java`|体温、血压参数模型和解析结果|
|`app/src/main/res/`|布局、图片、颜色、字符串等资源|
|`app/src/test/`、`app/src/androidTest/`|示例单元测试、仪器测试|
```text
NIBPMonitor/
├─ app/
│  ├─ build.gradle              # app 模块配置
│  ├─ proguard-rules.pro
│  └─ src/main/                 # 源码、资源、AndroidManifest.xml
├─ gradle/wrapper/             # Gradle Wrapper（必须提交）
├─ build.gradle                # 根配置：AGP 版本、仓库
├─ gradle.properties           # 团队共享的 Gradle 参数
├─ settings.gradle
├─ gradlew / gradlew.bat       # 用 Wrapper 构建的入口
├─ local.properties            # 本机 SDK 路径（不提交）
└─ .gitignore
```

## 2\. 项目概述
### 2.1 准备环境

* 安装 Android Studio 能支持 AGP 8.4.2 的版本。
* 安装 **JDK 17**。2023.3.1 通常自带 JDK 17；2026.1.3 要在 Gradle JDK 里另外选择 JDK 17。
* 在 SDK Manager 安装：**Android SDK Platform 28**、**Android SDK Build-Tools 34.0.0**、**Platform-Tools**。

### 2.2 旧项目副本与本机文件

* 已经有旧项目副本、并且 Sync 报错的：先关闭 Android Studio，删除项目根目录的 `.idea` 文件夹和所有 `\\\*.iml` 文件，再重新打开根目录。
* 如果提示 `SDK location not found`：在 SDK Manager 装好 Platform 28，然后让 Android Studio 重新设置本机 SDK 路径。`local.properties` 不要提交。

## 3\. 当前已知限制

* 项目还在使用 `compileSdk / targetSdk 28`、Android Support Library 28 和旧版依赖。这是旧项目遗留，不是本次版本升级造成的。
* 暂时没有配置正式版签名；做 release 前需要另建签名配置，并且签名文件/密码绝不能进仓库。
* 没有强制 CI；每次提交前至少自己跑 `assembleDebug` 和 `testDebugUnitTest`。
* 如果要做 targetSdk 升级、AndroidX 迁移或大批依赖升级，请单独开任务，不要顺手和普通功能改动混在一起。

## 4\. 参考资料

* [Android Studio 版本与 AGP 兼容表](https://developer.android.com/studio/releases)
* [Android Gradle plugin 8.4 发行说明](https://developer.android.com/build/releases/agp-8-4-0-release-notes)
* [Gradle 8.6 兼容性说明](https://docs.gradle.org/8.6/userguide/compatibility.html)
* [GitHub 官方 Android `.gitignore` 模板](https://github.com/github/gitignore/blob/main/Android.gitignore)
* [Git 中文入门](https://git-scm.com/book/zh/v2)

## 5\. 数据存储与回顾、报告打印模块（2026-12-27 新增）

本轮在不升级 SDK/依赖、不引入第三方库、不迁移 AndroidX 的前提下新增：

* **数据层**：`nibpmonitor.db` v1（`measurement` / `alarm` / `waveform`），`MeasurementDao` / `AlarmDao` / `WaveformDao`，单线程 `HealthRepository`；血压测量完成时旁路写入测量，报警由 A 的 `ModuleAAlarmRecorder` 按配置快照评估后交 `insertSession` 原子关联落库，并写入 CUFF/TEMP1/TEMP2 波形。独立体温异常也会写一条 `hasNibp=false` 的测量及关联 alarm，不再依赖 NIBP 会话完成。
* **回顾 UI**：`HistoryListActivity`（倒序按日分组、**起止日期区间**筛选、顶部概览、空态、底部“趋势分析 / 生成报告”两个主操作）；`RecordDetailActivity`（全部字段、关联报警、自定义波形回放）；`TrendActivity`（单日趋势 + 区间总趋势与“区间分析”卡片）。空态历史页左下角另提供按需触发的“生成模拟记录”按钮（确认后追加最近 3 个完整日 18 条 `SIM-DEMO` 演示数据，不参与自动采集）。
* **报告**：`HealthStatsProvider` + A 的 `AuxiliaryHealthStatsProvider`（单日/区间唯一正式实现，原 Mock 已删除）、`HealthEvaluator`、`DailyReportAssembler`（单日）、`RangeReportAssembler`（单日/区间）、`PdfDocument` 分页 PDF（`ReportPdfRenderer` / `ReportPagination`）、`PdfRenderer` 在线预览、`AppDirs.getReportsDir()` 唯一文件导出及显式失败/日志。区间 PDF 按日期分组明细、重复表头、页眉页脚与页码，标题为“多日健康报告（起 至 止）”。
* **实时报警与提示音**：每个异常周期首次有效异常立即报警一次（不再累计 3 次、不再 15 分钟复测）；同周期持续异常不重复弹窗/通知/音频，某类别恢复正常后下一次异常才重新报警。提示文案为“某某数据异常，数据仅供参考，请结合临床诊断。”；`AlarmSoundPlayer` 通过系统“闹钟”音频通道把用户提供的 `res/raw/alarm_sound.mp3`（约 3.7 s）完整播放两遍后自动停止。同一批 T1/T2/多类别首次异常只触发一次音频；T1、T2 首次同时异常会各弹一次并依次显示；音频失败不阻断弹窗、状态栏通知或 B 的落库链路。温度报警批次同时经 `MeasurementRecorder.saveTemperatureAlert` 写库；无 NIBP 时也有一条体温测量及对应 alarm，写入失败只记日志并提示，不影响弹窗/通知/音频。
* **入口**：主界面只保留“阈值与规则”“历史记录”两个按钮；报告统一从历史页“生成报告”进入，趋势/详情不再放独立报告入口。
* **日期选择**：历史筛选与趋势统一使用 `CalendarDatePicker` 日历网格；区间筛选依次选择“开始日期”“结束日期”，开始晚于结束时自动交换。

验证命令：

```bat
.\gradlew.bat assembleDebug --console=plain
.\gradlew.bat testDebugUnitTest --console=plain
.\gradlew.bat connectedDebugAndroidTest --console=plain
```

分工 A 整改后的本地验证：JVM 单测 **132** 个通过；API 34 模拟器 `A_R5_Test` 仪器测试 **17** 个通过（DAO CRUD、区间边界、单日/区间真实 PDF 渲染冒烟、A 报警经 B 事务落 SQLite 并按 measurementId 重开库可读、仅体温异常也写入一条 measurement+两条 alarm，以及报警 MP3 解码/两遍播放/停止）。A 的整改清单/已知限制见 [A_INTEGRATION_REPORT.md](A_INTEGRATION_REPORT.md)；区间整合历史见 [RANGE_ENHANCEMENT_REPORT.md](RANGE_ENHANCEMENT_REPORT.md)；基础模块 DDL、统计字段和职责历史见 [DELIVERY_REPORT.md](DELIVERY_REPORT.md)。
