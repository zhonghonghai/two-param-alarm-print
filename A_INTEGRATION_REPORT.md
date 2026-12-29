# 分工 A（PR #12）复审整改与 r5 集成说明

日期：2026-12-28；2026-12-29 追加报警音频（Asia/Shanghai）

## 0. 基线、范围与当前 Git 状态

- 本整改基于用户提供的 `two-param-alarm-print-resubmit-r5-range-features` 快照代码整理，并已整理为 Git 提交推送到 Fork 分支 `ZichouWang:resubmit/a-realtime-alarm`（PR #12）；提交的父提交是当前上游 r5 `resubmit/r5-range-features @ 5fdfdc6`（#15）。
- 当前 PR #12 为 **r5 堆叠 PR**：base 临时为 `resubmit/r5-range-features`，避免在 #15 尚未合入 `main` 时把 r5 的 9 个 B/C 提交混入 A 的 diff。**base=main 尚未完成**；#15 合入后需立即把 PR base 改成 `main`，按最新 main 复核/rebase 并重跑验证。当前不宣称该复审项已完成。
- **2026-12-29 晚最新要求（仅本地，未推送）**：用户要求取消“连续 3 次/15 分钟复测”，改为每个异常周期内首次有效异常立即报警一次，提示语为“某某数据异常，数据仅供参考，请结合临床诊断。”，音频改为每次报警完整播放两遍。真机实测发现持续异常会反复弹窗，因此进一步改为：T1/T2/血压/脉搏各自在异常周期内只弹一次；持续异常不重复弹窗/通知/音频；某类别的有效正常读数结束其周期后，下一次异常才重新报警。T1/T2 首次同时异常仍会各入队一条并依次弹出。该批改动只保留在本地 `main` 与本地 A 分支，远端 PR #12 仍是此前的 `4c61c6d`（连续次数/复测+循环音频版本），暂不推送。
- **2026-12-29 晚追加的写库修复（仅本地，未推送）**：真机只监测体温、没有完成 NIBP 测量时，数据库没有任何异常记录。现在温度异常周期首次报警时，`MainActivity` 同时调用 B `MeasurementRecorder.saveTemperatureAlert(...)`：构造一条 `hasNibp=false` 的 Measurement，由同一个 `ModuleAAlarmRecorder` 评估，再经 `HealthRepository.insertSession` 原子写入 measurement + alarm。一次温度报警批次（例如 T1/T2 首次同时异常）写一条体温测量记录，并在该 measurementId 下关联当前异常的 T1/T2 `temp_low/high` 行；NIBP 测量完成仍按原路径单独保存。
- 本轮没有提交本机 `local.properties`、构建产物或 SDK 路径；验证命令与数字见第 5 节。

## 1. 复审问题闭环

| 复审要求（文档 A-01~A-07 对应的内容） | 本包状态与实现 |
|---|---|
| 1. 拉回最新基线并 rebase，PR base 改 `main`，保留 B 的 `MeasurementRecorder` | **已从旧 r3 迁到最新 r5 `5fdfdc6` 并推送新提交**；`MainActivity` 保留 `startSession/cancelSession/recordCuff/recordTemperatures/finishSession`，1 s 轮询在 `mMonitorRun=false` 但 recording 有效时仍采体温。**PR base 当前临时为 r5（堆叠 #15），`main` 待 #15 合入后完成**（见第 0 节）。 |
| 2. 共享文件“同时保留”，1 s 轮询里 B 采体温与 A 序号判读都在；`ProParaBoardData` 序号请 C 审 | 已保留 r5 的 `activity_main.xml` 既有入口/布局与全部 B/C 代码，只追加 A 判读面板与资源；`MainActivity` 同一轮询先给 B `recordTemperatures`，再以 `ProParaBoardData` 新序号触发 A，未开启监测但会话有效也处理。`ProParaBoardData` 只新增只读 `mTempDataSequence/getTempDataSequence()` 并使 `proTempData` 同步，不改解包值/公式，**待 C 书面审签**。 |
| 3. 报警从内存替身换成 B 的 SQLite 契约 | 删除 A 的 `InMemoryAlarmRecordRepository/AlarmEvent/AlarmType` 等内存交付链路。新增 `ModuleAAlarmRecorder implements recording.AlarmRecorder`，`MeasurementRecorder` 与 `MockRecordGenerator` 均改用它；`ThresholdAlarmRecorder` 保留为委托兼容入口。A 只返回 `List<AlarmRecord>`（T1/T2：`temp_high/low`；SYS/DIA 各自 `sys_grade1..3`/`dia_grade1..3`；脉搏：`pulse_high/low`，含 grade/实测/阈值/单位/消息/时间/ack=false），由 `HealthRepository.insertSession` 同事务回填 `measurementId/patientId`。实时报警在每个类别进入异常周期时立即产生一次运行期 `RealtimeAlert`（不冒充已入库）；持续异常不重复弹窗/通知/音频，正常后下一异常周期重新触发。**体温异常即使没有 NIBP 测量也会写库**：同一报警批次由 `MeasurementRecorder.saveTemperatureAlert` 写一条 `hasNibp=false` 测量及关联 alarm；NIBP 测量结束仍按原路径保存全部异常项。 |
| 4. 统计唯一口径、删 Mock/默认兜底、支持区间 | 删除 `report/MockHealthStatsProvider`；新增 `AuxiliaryHealthStatsProvider implements HealthStatsProvider`，同时实现单日 `getStats(day,...)` 和 r5 区间 `getStats(startDay,endDay,...)`，统一委托 `AuxiliaryCalculator.summarizeHealth`。`ReportCoordinator`、`DailyReportAssembler()`、`RangeReportAssembler()` 全部改用该类，不再有 Mock 默认兜底。T1/T2、有效血压、分级/分类异常计数、均值和极值与 B 契约字段一致；报警计数直接来自传入的 B `AlarmRecord`。 |
| 5. C 书面裁定范围缺口 | **已实现且与 r5 B/C 已有字段/类型一致**：T2 实时判读及落库、SYS/DIA 分通道分级、脉搏/PR 显示与 `pulse_low/high`、报告脉搏统计。**未自造**：C 的 `AppConfig` 没有体温危急、血压低限、正常高值字段，`AlarmRecord` 也没有对应稳定类型，因此不加这些阈值/类型；需 C 书面确认裁剪或后续补配置。**仍待裁定**：A 分工原蓝牙职责未在本包交付，需 C/A 确认继续由 A 改造或书面豁免。 |
| 6. 跨模块测试、质量清理 | 新增 A 计算/规则/评估/统计/解析器 JVM 测试，真实 SQLite 仪器测试（关联 ID、重启重开库可读、仅体温异常也写入 measurement+alarm），以及报警 MP3 解码/两遍播放后停止的仪器测试。A 新增的 5 个 lint warning（HardcodedText×3、RtlHardcoded×2）已不再出现；`a_panel_title` 仅“实时判读”，无“实时判读 · 分工 A”开发标记；文档无本机 SDK 路径。 |
| 7. PR 逐条回复与说明整改 | **已推送新提交并把 PR #12 标题/正文更新为逐项状态（含测试数字、限制、依赖）**。base=main 需等 #15；reviewer 指派、C/B 书面回复仍待后续（见第 0 节）。 |

## 2. 主要代码文件

### 2.1 A 新增/正式实现

| 文件 | 作用 |
|---|---|
| `app/src/main/java/com/leyutek/nibpmonitor/a/alarm/ModuleAAlarmRecorder.java` | 实现 B `AlarmRecorder`；按 C `AppConfig` 快照输出 T1/T2、SYS、DIA、脉搏的结构化 `AlarmRecord`，不自行持久化。 |
| `app/src/main/java/com/leyutek/nibpmonitor/a/report/AuxiliaryHealthStatsProvider.java` | 实现 B `HealthStatsProvider` 单日+区间重载；报告统计唯一正式来源。 |
| `app/src/main/java/com/leyutek/nibpmonitor/a/calc/AuxiliaryCalculator.java` | 直接消费 B `Measurement/AlarmRecord/HealthStats`；PP/MAP 衍生、有效性、体温/血压/脉搏分级与统计口径。 |
| `app/src/main/java/com/leyutek/nibpmonitor/a/alarm/AlarmRuleEngine.java` | 纯 Java 实时报警引擎：T1/T2、整体血压（SYS/DIA 取重）、脉搏各自判定并各自维护异常周期；周期首次异常立即报警一次，持续异常不重复，有效正常结束周期后下一次异常重新报警。不累计次数、不复测。输出仅用于实时 UI/通知的 `RealtimeAlert`。 |
| `app/src/main/java/com/leyutek/nibpmonitor/a/alarm/RealtimeAlert.java` | 运行期提醒模型（明确不落 alarm 表）。替换被删除的 A 内存 `AlarmEvent/AlarmType`。 |
| `app/src/main/java/com/leyutek/nibpmonitor/a/model/TemperatureReading.java`、`NibpReading.java` | 实时链路输入；`patientId` 改为与 B 一致的可空 `String`，`NibpReading` 包含脉率。 |
| `app/src/main/java/com/leyutek/nibpmonitor/a/platform/AlarmNotificationPublisher.java` | 只负责状态栏通知，权限/日志走 C 的 `PermissionHelper/AppLogger`；使用 `FLAG_IMMUTABLE`，不新增权限。 |
| `app/src/main/java/com/leyutek/nibpmonitor/a/platform/AlarmSoundPlayer.java` | 播放用户提供的本地报警 MP3（`USAGE_ALARM`），每次报警完整播放两遍后自动停止；新的报警重新播放两遍；播放失败只记 AppLogger，不影响弹窗/通知/落库。 |
| `app/src/main/res/raw/alarm_sound.mp3` | 用户提供的 `12月28日.mp3` 原样拷入（89,075 字节，约 3.7 s，44.1 kHz / 192 kbps，未重新编码）；SHA-256 `793B02FCB7590A5B3FF47877C0AD7C4C28C52E234A704216CCC2C3D6B9DAC028`。 |
| `a/calc/{DerivedMetrics,GradeLevel,GradeResult,MapValue}.java` | 辅助计算结果/等级语义模型。 |

### 2.2 共享文件改动（需 B/C 知悉）

| 文件 | A 改动 |
|---|---|
| `recording/MeasurementRecorder.java` | 把 `alarmRecorder` 实例由占位 `ThresholdAlarmRecorder` 换成 `ModuleAAlarmRecorder`；保留开始/取消/采集体温/袖带/完成与事务调用，并新增 `saveTemperatureAlert(...)` 供无 NIBP 的体温异常自动落一条 `hasNibp=false` measurement+alarm。 |
| `recording/MockRecordGenerator.java` | 仅把显式模拟数据使用的评估器换成同一 `ModuleAAlarmRecorder`，使真实/演示口径一致。 |
| `recording/ThresholdAlarmRecorder.java` | 保留旧类名作为兼容包装，委托 A 正式实现；不再含占位逻辑。 |
| `report/ReportCoordinator.java`、`DailyReportAssembler.java`、`RangeReportAssembler.java` | 统计提供方改为 `AuxiliaryHealthStatsProvider`；删除 Mock 引用。 |
| `MainActivity.java` | 接入 A 配置/实时判读/通知/弹窗；完整保留 B 的 `MeasurementRecorder` 调用和 r5 既有入口；温度报警批次同时调用 `saveTemperatureAlert` 写库。 |
| `tool/ProParaBoardData.java` | **仅**新增只读体温帧序号及 `proTempData` 同步，请 C 审。 |
| `res/layout/activity_main.xml`、`values/colors.xml`、`values/strings.xml`、`drawable/bg_a_*.xml`、`drawable/ic_stat_vital_alarm.xml` | 追加 A 判读面板、4 个分级标签/报警条及语义色/字符串/图标；r5 既有资源保留。 |
| `report/MockHealthStatsProvider.java` | 删除。 |

### 2.3 删除的 A 旧交付模型

`a/calc/PeriodStatistics.java`、`a/calc/BasicStats.java`、`a/model/MeasurementRecord.java`、`a/alarm/AlarmEvent.java`、`a/alarm/AlarmType.java`、`a/alarm/AlarmRecordRepository.java`、`a/demo/InMemoryAlarmRecordRepository.java`，以及旧 `MockHealthStatsProviderTest`。A 不再有与 B 并行的测量/统计/报警落库模型。

## 3. 关键语义说明

### 3.1 实时提醒 vs 落库报警

- **实时**：`AlarmRuleEngine` 对每个新体温帧的 T1/T2、一次完整 NIBP 的血压/脉搏分别判定；**每个类别进入异常周期时，第一次有效异常立即产生一次 `RealtimeAlert`**，不等待连续 N 次，也没有 15 分钟复测。之后同一类别持续异常不再重复弹窗/通知/音频，避免关闭后又弹；某类别的有效正常读数结束该类别周期，下一次异常才重新报警。T1/T2 等类别各自独立，首次同时异常会产生多条提示并依次显示。有效正常读数清除对应类别的最新提示；无效/导联脱落不报警。提示文案为“某某数据异常，数据仅供参考，请结合临床诊断。”，具体测量值/偏高偏低/分级保留在标题中。
- **落库**：`ModuleAAlarmRecorder` 是“每次测量判出的异常项”，一次测量可输出多行；NIBP 完成时在 `MeasurementRecorder.finishSession → HealthRepository.insertSession` 事务里保存并关联。另有一条独立体温异常路径：温度报警批次触发时 `MainActivity → MeasurementRecorder.saveTemperatureAlert → HealthRepository.insertSession`，写一条 `hasNibp=false` 的测量以及该时刻所有异常体温通道的 alarm 行（T1/T2 同时异常时一条测量、两条 alarm）。这样不启动/未完成 NIBP 时也有数据库异常记录。实时报警自身不直接写 `alarm` 表；两条落库路径都由 B 的 measurementId/patientId 回填，且不存在复测提醒报警类型。

### 3.2 边界口径

- 体温：有效样本 `0 < T < 500`（与 B 报告/占位一致）；分级为 `< temperatureLowC` 偏低、`> temperatureHighC` 偏高，等于边界正常，无 CRITICAL 体温类型。
- SYS/DIA：达到各自 1/2/3 级起算值（`>=`）即对应级，3 级最高；落库分两行，实时整体取更重一档。SYS/DIA 都异常仍是 1 条异常测量、2 条报警项。
- 脉搏：`< pulseLowBpm` 低、`> pulseHighBpm` 高，等于边界正常；有效要求 `>0`。
- 血压有效样本（统计）：`hasNibp && sys>0 && dia>0 && sys>dia && pulse>0`，与 B r5 报告契约一致。

### 3.3 报警音频

- 每次 `dispatchAlerts` 收到非空 `RealtimeAlert` 批次时调用一次 `AlarmSoundPlayer.play()`：每条有效异常立即触发；同一批 T1/T2 或多类别同时异常只启动一次音频，避免叠音。
- 使用 `MediaPlayer` 本地资源源和 `AudioAttributes.USAGE_ALARM`，音量/静音遵循系统“闹钟”通道；关闭无限循环（`setLooping(false)`），通过完成回调把同一素材从头再播一遍，**共完整播放两遍后自动释放**。新的报警会中断旧音频并重新播放两遍；配置快照重置或 `MainActivity.onDestroy()` 也会立即释放。
- 音频失败（资源不可用/解码/启动异常）只记录 `AppLogger` 并返回 false，**不阻断**应用内弹窗、状态栏通知或 B 的旁路落库。该提示音不是报警入库/提醒计数的一部分，也不新增任何权限。

## 4. 已知限制与待协作事项

1. **Git/PR**：见第 0 节。代码已推送到 PR #12，但 r5（#15）仍 open，当前 PR #12 是 r5 堆叠 PR、base 尚未改 `main`；#15 合入后必须完成 main 对齐、重跑验证并再请求复审，否则“base=main”这一复审项仍未闭环。
2. **C 审序号**：`ProParaBoardData` 的序号字段/同步化虽不改解包逻辑，但属 C 解析器文件，需在 PR 中 @C 书面确认。
3. **配置范围缺口**：AppConfig 无体温危急、血压低限、正常高值字段；A 没有编造字段/报警类型，需 C 明确裁剪或扩展后再由 A/B 消费。
4. **蓝牙职责**：A 原分工中的蓝牙改造未交付；需 C/A 书面确认继续交付还是豁免，不能以沉默当作完成。
5. **实机**：本轮完成了 API 34 模拟器真实 SQLite 仪器测试；未做真机蓝牙/传感器/权限拒绝端到端测试（缺少设备/人员操作），需按团队《实机测试流程》补 A 对应步骤，或由 C 明确豁免范围。
6. **历史文档**：`DELIVERY_REPORT.md`、`RANGE_ENHANCEMENT_REPORT.md` 保留 B 当时交付的历史描述，顶部已加 A 整改注记；当前实现以本说明和代码为准。
7. **报警音频边界**：每次实时异常报警播放两遍（约 7.4 秒素材时长）后自动停止；新的异常报警会重新播放两遍；配置重置或页面销毁会提前停止。若系统闹钟音量为 0/静音，可能听不到（状态栏通知仍按系统策略）。进程被系统杀掉或 Activity 不存在时不会播放，不在本会话方案内。
8. **C 配置兼容**：`AppConfig` 里既有的 `consecutiveAbnormalCount` / `retestIntervalMinutes` 字段与配置页控件暂保留用于旧配置/B 报告契约兼容；A 的实时报警已不再读取它们作为触发条件。是否隐藏/清理 C 配置页字段以及 B 报告里的“建议复测”评估口径，需 C/B 决定；本次没有改动 C 配置模型或 B 报告评估规则。
9. **独立体温异常记录的统计影响**：新的 `saveTemperatureAlert` 会写入 `hasNibp=false` 的 measurement。B 的历史/报告会把这类记录计入 measurement 总数和温度样本，但不会计入有效血压数（仍要求 hasNibp）；这是“体温异常可追踪”的预期结果，需要 C/B 知悉报告 measurementCount 会包含无血压的体温异常事件。

## 5. 本轮验证

环境：Windows、AGP 8.4.2、Gradle 8.6、JDK 17、compile/target SDK 28、min SDK 24；本机 SDK 通过不提交的 `local.properties` 指向（本说明不记录本机绝对路径）。

| 检查 | 结果 |
|---|---|
| `testDebugUnitTest` | **132/132 通过**（原 r5 113，其中删除旧 MockHealthStatsProviderTest 3 个，新增 A/解析器测试 22 个）。 |
| `assembleDebug` | 成功（debug APK 已生成；测试/构建最终复跑 BUILD SUCCESSFUL）。 |
| `connectedDebugAndroidTest` | **17/17 通过**（原 14 + `AAlarmPersistenceInstrumentedTest` 2 + `AAlarmSoundInstrumentedTest` 1）；AVD：`A_R5_Test`，API 34。 |
| 新增 A SQLite 仪器测试 | NIBP 路径：A 评估出 5 条报警 → B `insertSession` 自动回填 id/patientId → 按 measurementId 查回 5 条 → 新建 `AppDatabase` 连接模拟重启仍读到 5 条。仅体温路径：调用 `saveTemperatureAlert` 后查回 1 条 `hasNibp=false` 测量，二者 T1/T2 温度低于低限，并查到 2 条关联 `temp_low` alarm；tearDown 删除测试测量并级联清理。 |
| 新增 A 报警音频仪器测试 | 从打包后的 `res/raw/alarm_sound.mp3` 创建 `MediaPlayer`、启动；等待超过一遍时长后确认第二遍仍在播放，两遍总时长后确认自动停止；证明是“两遍后停止”而不是无限循环，不依赖通知权限或蓝牙。 |
| lintDebug | 原始 r5 与整改后均为 **1 error / 246 warnings**；唯一 error 是既有 `app/build.gradle` targetSdk28 的 `ExpiredTargetSdkVersion`（Google Play 目标 API 要求，复审已注明为原项目问题）。按 warning 的 `issue|message` 分组对比无新增项；A 新增 5 个 warning 已清除。 |
| 组件测试证据 | JVM：T1/T2/脉率/分级/衍生计算/边界/统计单日区间/默认报告对账/解析器序号，以及异常周期首次立即报警、持续异常去重、某通道正常只解除该通道、全部正常后再次报警/提示语断言；仪器：真实 SQLite 关联与重开库仍存在、仅体温异常的一条 measurement+两条 alarm 写入、报警 MP3 完整播放两遍后自动停止。 |

最终复跑命令（结果以最终日志为准）：

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon --console=plain
.\gradlew.bat connectedDebugAndroidTest --no-daemon --console=plain
.\gradlew.bat lintDebug --no-daemon --console=plain
```

## 6. 提交前待办（非本快照可独立完成）

- [x] 以最新 r5 `5fdfdc6` 为父提交建立新提交并推送到 PR #12（不再沿用旧 `842b941`）；保留 B/C 全部文件与历史。
- [x] 更新 PR #12 标题/正文为“已实现/未实现/依赖谁/测试数字/限制”，并逐项回应复审条目。
- [x] 按用户 2026-12-29 最新要求，把异常周期首次立即报警、同周期不重复弹窗、提示语和音频两遍等改动提交到**本地 `main` 与本地 A 分支**（不推送）。
- [ ] 用户确认后，把本地版本推送到 PR #12，并更新远端 PR 正文/数字；远端当前仍是循环版。
- [ ] #15 合入 main 后，把 PR #12 base 改成 `main`，按最新 main 复核/rebase 并重跑全部测试。
- [ ] 指派 reviewer、@B/@C 并取得所需的书面确认。
- [ ] 取得 C 对序号改动、配置范围缺口、蓝牙职责的书面结论。
- [ ] 按团队设备流程补真机 A 步骤，或记录豁免。
