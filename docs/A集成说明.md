# 分工 A 接入说明（基于 C 的 `resubmit/r3-resources`）

> 本次只实现分工 A 的非蓝牙部分：**实时观察改造 + 辅助计算 + 报警**。  
> 未修改 C 的 `config/`、`resource/`、`ConfigActivity`、`ResourceCenterActivity`；保留了顶部「阈值与规则」入口与 `BluetoothListActivity` 的 `PermissionHelper` 迁移。

## 1. 对齐 C 接口的落点

| 对端接口 | A 的接入位置 | 说明 |
|---|---|---|
| `ConfigManager.getInstance(ctx).getConfig()` → 不可变 `AppConfig` | `MainActivity.mAppConfig`、`AuxiliaryCalculator`、`AlarmRuleEngine` | 每次新测量判定前及 `onResume` 都重新读取；与上次快照 `equals` 不同时调用 `mAlarmEngine.updateConfig(latest)` 清空在途计数/计时，并用新阈值重算当前已显示读数。A 不再持有自己的阈值默认值或读 SharedPreferences。 |
| `AppConfig` 体温 `temperatureLowC / temperatureHighC` | `AuxiliaryCalculator.gradeTemperature` | 低于低限 → `LOW`/“体温偏低”；高于高限 → `HIGH`/“体温偏高”；其余正常。**AppConfig 没有体温危急阈值，所以温度不输出 CRITICAL**。 |
| `AppConfig` 收缩压/舒张压 `grade1/2/3MinMmHg` | `AuxiliaryCalculator.gradeBloodPressure` | SYS、DIA 各自逐级匹配取更重一档：达3级 → `CRITICAL`/“高血压3级（危重）”；1、2级 → `HIGH`；未达1级 → “血压正常”。**AppConfig 没有血压低限或正常高值字段，A 不自行补写**。 |
| `AppConfig.getConsecutiveAbnormalCount()` | `AlarmRuleEngine` | 连续 N 次有效异常测量才触发一次主报警。 |
| `AppConfig.getRetestIntervalMinutes()` | `AlarmRuleEngine`、`MainActivity.mReminderTicker` | 统一按 C 的**分钟**单位读取，换算 `× 60000 ms` 后用主线程 Handler 调度；默认15分钟，测试用1分钟配置。 |
| `PermissionHelper` / `PermissionKind.NOTIFICATION` | `MainActivity.requestNotificationPermissionThroughHelper()`、`onRequestPermissionsResult`、`AlarmNotificationPublisher.publish` | 申请前 `isGranted`，不满足才 `request`，回调后重新 `isGranted`；发通知前再次检查。未授权时保留应用内弹窗 + 实时页报警条 + Toast 降级提示，不崩溃。 |
| `AppLogger` | 全部 A 关键日志 | 报警事件、自动保存 recordId、通知未授权/异常、配置快照变化均写 C 的 `AppLogger`（`A-Alarm` tag），不再只依赖 logcat。 |
| `AppDirs` | 间接受益于 `AppLogger` | A 不直接写文件路径；日志由 C 的 `AppLogger` 管理。 |

## 2. A 新增/修改的文件

### 新增（`com.leyutek.nibpmonitor.a.*`）

- `a/calc/`：`AuxiliaryCalculator`、`DerivedMetrics`、`MapValue`、`GradeLevel`、`GradeResult`、`BasicStats`、`PeriodStatistics`
  - PP = SYS − DIA；MAP估 = DIA + 1/3 ×（SYS − DIA）；内部 double，显示四舍五入到整数 mmHg。
  - MAP 选定：设备结果包原值 `deviceMap>0` 优先 → 来源 DEVICE；缺失/无效回退公式估算 → ESTIMATED。
  - 自动分级判读、基础周期统计（均值/最大/最小/超阈值次数、单时间段、批量）。
- `a/model/`：`TemperatureReading`、`NibpReading`、`MeasurementRecord`
- `a/alarm/`：`AlarmRuleEngine`、`AlarmEvent`、`AlarmType`、`AlarmCategory`、`AlarmRecordRepository`
  - 阈值报警、连续 N 次防抖、单次主报警去重、复测提醒到期/重复/重新计时/正常取消、体温/血压独立计数。
- `a/platform/AlarmNotificationPublisher`：状态栏通知（API26+ 创建 NotificationChannel；API24/25 走旧 Builder；`POST_NOTIFICATIONS` 权限统一经 `PermissionHelper`）。
- `a/demo/InMemoryAlarmRecordRepository`：R3 尚无 B 的正式持久化，仅作 A 集成演示/测试的内存替身；**不是正式存储**。
- 资源：`res/drawable/bg_a_judgement_panel.xml`、`bg_a_alarm_banner.xml`、`ic_stat_vital_alarm.xml`；`colors.xml` 增加 `a_grade_*`、`a_panel_title` 等 A 判读配色。
- 测试：
  - `app/src/test/java/.../a/calc/AuxiliaryCalculatorTest.java`：11 个 JVM 单测。
  - `app/src/test/java/.../a/alarm/AlarmRuleEngineTest.java`：17 个 JVM 单测。
  - `app/src/androidTest/java/.../a/RealtimeObservationInstrumentedTest.java`：3 个真 Activity 仪器测试（注入标准化读数验证视图/颜色/弹窗/通知/入库调用/配置重算）。

### 修改的原有文件（4 个）

1. `MainActivity.java`
   - `onCreate`：绑定新判读面板视图；用 `AppLogger.getInstance`、`ConfigManager.getConfig()` 初始化；装配 `AlarmRuleEngine` 与报警保存接口；请求通知权限经 `PermissionHelper`。
   - 原有 1 s 体温轮询：改为读取 `ProParaBoardData` 的**一致的序号+体温快照**；仅当体温包序号变化才调用 `handleNewTemperatureReading`（新公开入口）；不再每 1 s 把同一缓存重复算新测量。
   - 原有 500 ms 血压轮询：仍只认 `mNIBPEndSts` 测量结束标志，有效结束才调用新公开入口 `handleNewNibpReading`；等价的 `NibpReading(..., complete=true)` 进判读/报警。
   - 判读：T1 按 `gradeTemperature` 着色与 `T1  体温正常/偏低/偏高/无有效读数` 胶囊；血压按 `gradeBloodPressure` 给 SYS/DIA/MAP 同色，并显示 `血压  血压正常/高血压1级/2级/3级（危重）/测量中…`。T2 保持示例的并行显示与导联脱落提示，不参与当前判读/报警主口径。
   - 报警消费：`AlertDialog` 应用内弹窗队列（同一事件只弹一次）、实时页持续报警条、`AlarmNotificationPublisher` 状态栏通知、`AlarmRecordRepository.save` 调用、主线程复测提醒计时。有效正常测量解除对应类别报警/提醒；通知/入库失败不阻断其他步骤。
   - 生命周期：`onResume` 重新读取 C 配置快照并重算；`onPause` 标记前后台；`onDestroy` 移除提醒回调、清空弹窗队列；新增通知权限回调（统一用 `PermissionHelper.isGranted` 复查并降级提示）。
2. `tool/ProParaBoardData.java`
   - 仅新增 `mTempDataSequence` 只读序号 + `getTempDataSequence()`，`proTempData` 加 `synchronized` 并在完成一帧解包后 `++`。  
   - 没有改任何原有解包公式/数值/导联位/打包逻辑；这是为了在现有 1 s 缓存轮询下正确识别“新体温帧”，避免同一数值被重复计为连续异常次数。`BluetoothService`、`PackUnpack` 未改。
3. `res/layout/activity_main.xml`
   - 新增 `a_judgement_panel`（固定放于原黑底波形区底部，x=196dp、宽300dp）及 `a_text_t1_grade`、`a_text_bp_grade`、`a_text_alarm_banner`；用于显示分级文字/持续报警条，不遮挡右侧原面板。  
   - 修正原血压 DIA 文本 `layout_marginLeft="18sp"` → `4dp`：原值在三位数 `SYS=165/DIA=102/MAP=123` 时 `102` 与 `123` 会粘在一起，已用模拟器截图验证修复后三者分开。  
   - 原 T1/T2、SYS/DIA/MAP/PR/袖带压等 id 与控件均保留；C 的「阈值与规则」按钮保留。
4. `res/values/colors.xml`
   - 仅追加 A 的深色监控面板判读色（正常绿、偏低蓝、偏高黄、危重红及各自深色胶囊底、中性灰）；未改 C 的 `ui_*` 调色板。

另外创建了本机 `local.properties`（指向 `D:\Android2.0\SDK`，已被 .gitignore 忽略，不提交）；为构建 `compileSdk28` 在本机 SDK 安装了 Android Platform 28。

## 3. 验证结果（2026-12-27）

- `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon`：**BUILD SUCCESSFUL**。
- JVM 单元测试：**91/91 通过** = C 原有 **63** + A 新增 **28**（AuxiliaryCalculatorTest 11 + AlarmRuleEngineTest 17）。
- `am instrument com.leyutek.nibpmonitor.test/android.support.test.runner.AndroidJUnitRunner`（Android 14 / API 34 x86_64 模拟器）：**OK (10 tests)** = C 原有 7 + A 新增 3。
- A 的 3 个仪器测试实际检查：正常/偏高/临界/导联脱落文字与颜色、T2 独立、MAP 设备值/公式回退；三次连续体温偏高触发应用内 `AlertDialog`、状态栏通知在 `NotificationManager.getActiveNotifications()` 可见、`AppLogger` 记录自动保存 `recordId=1`、正常读数后实时页报警条消失；用 `ConfigManager.saveConfig` 写自定义阈值快照后原有显示结论按新阈值重算。
- 手工冒烟：主界面「阈值与规则」仍可进入 `ConfigActivity`，返回后 `MainActivity` 正常恢复。
- 模拟器真实截图见 `docs/A_screenshots/`。
- `lintDebug`：仍出现 1 个 **既有** Fatal `ExpiredTargetSdkVersion`（项目固定 `targetSdkVersion 28` 的 Play 政策提示，C README 已说明不升级 target；非本次引入）。A 相关只新增 HardcodedText/RtlHardcoded 等 warning，无新增 Error；本次不修改 targetSdk/依赖版本，避免越过 C 的版本约束。

## 4. 边界与待确认

- **未接入真实蓝牙设备**：本次没有改蓝牙扫描/连接/收发；仪器测试通过 A 的两个公开标准化入口注入读数。
- **B 的正式持久化未包含在 R3**：`AlarmRecordRepository` 接口就绪，R3 演示仍用内存替身（重启/Debug清理后清空）；B 合并后替换 `MainActivity.onCreate` 中的装配即可。周期统计 API 已可供 B 调用。
- **C 配置字段限制**：`AppConfig` 只有体温低/高限、血压1/2/3级阈值、脉搏阈值、N、复测分钟。因此当前 A 的温度不产生“危重”档（只有偏低/正常/偏高），血压不产生“偏低/正常高值”档（未达1级起算值归正常）。如需扩展，须由 C 在 `AppConfig`/校验/配置页补字段，A 不在本地复制默认值或自造阈值。
- 脉搏阈值/PR 未纳入 A 的分级（按用户“血压关注 SYS/DIA/MAP，体温参考示例”的聚焦）；原面板 PR/袖带压数值显示未改动。
- 复测间隔采用 C 默认15分钟（演示/体验时可到配置页设1分钟）。引擎的到期、重复、重新计时、正常取消有 JVM 单测覆盖；15分钟实际等待未在仪器测试里空等验证。
- 编译/测试环境已加 `local.properties` 和 SDK Platform28；若提交 Git，不要提交 `local.properties`、`build/`、`.gradle/`。
