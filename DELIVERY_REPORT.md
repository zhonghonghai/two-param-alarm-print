# 交付报告：数据存储与回顾模块 / 报告打印模块

> **分工 A 整改注（2026-12-28）**：以下为 B 当时交付的历史记录。当前代码已用 A 的 `ModuleAAlarmRecorder` 替换占位报警评估器（`ThresholdAlarmRecorder` 仅保留委托兼容名），用 A 的 `AuxiliaryHealthStatsProvider` 替换 `MockHealthStatsProvider`（该类与测试已删除），并由 A 的实时判读接入 r5 的 `MainActivity`/配置/通知权限。当前状态、测试数字与待 C 确认事项见 [A_INTEGRATION_REPORT.md](A_INTEGRATION_REPORT.md)。

> 注：后续已完成“交互整合与区间增强”。主界面独立报告入口已移除，历史页改为起止日期区间筛选，趋势与报告已区间化；当前有效说明以 [RANGE_ENHANCEMENT_REPORT.md](RANGE_ENHANCEMENT_REPORT.md) 为准，以下保留上一轮基础模块的实现与 DDL/字段参考。

日期：2026-12-27

工程：`com.leyutek.nibpmonitor`

基线：AGP 8.4.2、Gradle 8.6、compileSdk/targetSdk 28、minSdk 24、Support Library 28（未迁移 AndroidX、未升级依赖）

## 1. 验证结果

| 检查 | 结果 |
|---|---|
| `.\gradlew.bat assembleDebug` | **通过**，APK 位于 `app/build/outputs/apk/debug/app-debug.apk` |
| `.\gradlew.bat testDebugUnitTest` | **通过，96 个测试，0 失败 / 0 错误 / 0 跳过** |
| `.\gradlew.bat connectedDebugAndroidTest` | **通过，12 个测试**，运行于 `Pixel_6_API_36(AVD)` / Android 16；包含 4 个 DAO CRUD 测试、1 个真实 PdfDocument→PdfRenderer 冒烟测试及原工程测试 |
| 模拟器手工验收 | 用仅存在于模拟器中的临时种子库（35 条测量、57 条报警、1606 个波形点；未入库）验证主界面入口、倒序分组历史、详情字段、回放/暂停/拖动/倍速、日趋势、4 页报告预览、翻页、缩放、导出、系统打印预览、无数据分支；并验证日历网格选日、日期回传及 6 周月份完整显示 |
| `.\gradlew.bat lintDebug` | 未完成：Gradle 下载 lint 所需的 `kotlin-compiler-31.4.2.jar` 时 `dl.google.com` 连接被重置。**不是代码 lint 报错**，不影响 assembleDebug/单测/仪器测试 |

手工验收额外证据：

- 导出后实际文件：`/data/user/0/com.leyutek.nibpmonitor/files/reports/report_2026-12-27_152355.pdf`。
- `files/logs/app.log` 实际记录：
  - `I/Report: preview report generated for ...`
  - `I/Report: single-day report exported to .../report_2026-12-27_152355.pdf`
  - 空日期：`W/Report: no measurements for the selected day`
- 空日期时界面显示“所选日期没有测量记录，无法生成日报。”，导出/打印按钮禁用，`files/reports` 不新增 PDF。
- 4 页 PDF 用系统打印服务打开后，打印预览显示 4 页缩略图（页眉、重复表头、页码、末页免责声明均在）。
- 日期选择器为日历网格：在日历点选 12 月 26 日后确认，报告预览显示“报告日期：2026-12-26”；切换到需 6 行日期的 2027 年 10 月，最后一行与“取消/确定”按钮完整可见、不遮挡。
- 未连接真实蓝牙采集设备，也未向实体打印机出纸；见第 7 节。

## 2. 新增 / 修改文件与类职责

### 2.1 数据层（新增）

| 文件 / 类 | 职责 |
|---|---|
| `data/AppDatabase.java` | `SQLiteOpenHelper`：`nibpmonitor.db` v1，建 measurement/alarm/waveform 及索引，外键约束，版本迁移骨架 |
| `data/Measurement.java` | 不可变测量记录模型（ID、预留患者 ID、测量/写入时间、体温/导联、血压/脉率、有效血压标记） |
| `data/AlarmRecord.java` | 不可变报警记录模型及 10 个稳定 `alarm_type` 常量 |
| `data/WaveformSample.java` | 不可变波形点模型（通道、采样序号、相对起始偏移毫秒、值）及 `TEMP1/TEMP2/CUFF` 常量 |
| `data/WaveformSummary.java` | 单条测量的各通道采样点数与最长回放时长摘要 |
| `data/DayReviewData.java` | 历史列表一日的测量 + 报警只读 DTO |
| `data/RecordDetailData.java` | 详情页的测量、关联报警、波形只读 DTO（测量不存在时为 null，不属于 DB 异常） |
| `data/ReportRawData.java` | 报告用的一日数据库原始快照 DTO（测量、报警、波形摘要） |
| `data/MeasurementDao.java` | 测量表同步 CRUD：insert/insertBatch/update/delete/queryById/queryAll/queryByRange/queryByDay/count |
| `data/AlarmDao.java` | 报警表同步 CRUD、按测量 ID/日期/区间查询、计数；失败抛 SQLite 异常 |
| `data/WaveformDao.java` | 波形表同步 CRUD、按测量/通道有序查询、按测量汇总各通道计数与时长 |
| `data/HealthRepository.java` | 进程单例数据网关：唯一 `nibp-db` 单线程 Executor，所有 CRUD 回调主线程；`insertSession` 事务写入测量+报警+波形；提供日回顾、详情、报告原始数据加载 |

### 2.2 采集旁路记录（新增）

| 文件 / 类 | 职责 |
|---|---|
| `recording/MeasurementSnapshot.java` | 测量完成瞬间的不可变字段快照，并判定是否存在有效血压结果 |
| `recording/MeasurementSession.java` | 线程安全的 Android-free 会话采集器：累加 CUFF/TEMP1/TEMP2 波形，独立通道 sample_index、相对起始 offset，完成后产不可变 Result，重复完成返回 null |
| `recording/AlarmRecorder.java` | 可替换报警分级输出接口，隔离模块 A |
| `recording/ThresholdAlarmRecorder.java` | **占位**报警判定：按传入 AppConfig 快照判 temp_high/low、sys_grade1~3、dia_grade1~3、pulse_high/low；源码注释标注“待模块 A 接入后替换” |
| `recording/MeasurementRecorder.java` | 主界面旁路协调器：开始/取消/采集/完成；完成时经 `ConfigManager.getConfig()` 取快照、调用 AlarmRecorder、交 Repository 原子落库；成功/失败回调与 AppLogger |

### 2.3 历史回顾界面（新增）

| 文件 / 类 | 职责 |
|---|---|
| `history/HistoryListActivity.java` | 倒序历史列表：全部/指定日期筛选、加载/空态/错误重试、条目进详情、趋势和日报入口 |
| `history/HistoryAdapter.java` | ListView 两种 view type：日期分组头 + 记录行；在内存中按 measurement_id 关联报警数，无逐行查询 |
| `history/RecordDetailActivity.java` | 展示测量全部字段、关联报警完整条目；控制回放播放/暂停、SeekBar 与曲线拖动、1x/1.5x/2x 倍速、通道切换、本日日报入口 |
| `history/WaveformReplayView.java` | 自定义 View：CUFF 单曲线与双通道体温双曲线；淡色全曲线 + 当前进度高亮 + 光标；横向拖动/点击 seek，纵向手势交还 ScrollView |
| `history/TrendActivity.java` | 选择日期/前一天/后一天，加载当日测量，空态与错误处理，查看当日日报 |
| `history/TrendChartView.java` | 自定义 View：三泳道共享时间轴——体温 T1/T2（°C）、收缩压/舒张压（mmHg）、脉率（次/分）折线 |

### 2.4 报告统计 / 评估 / PDF / 预览（新增）

| 文件 / 类 | 职责 |
|---|---|
| `report/HealthStats.java` | 不可变统计模型（Builder），包含摘要、极值、分级与异常事件计数 |
| `report/HealthStatsProvider.java` | 统计契约：报告只依赖该接口，接收日期、当日原始行、阈值快照，返回 HealthStats |
| `report/MockHealthStatsProvider.java` | 并行期 Mock：从输入行确定性算出合理、自洽的统计值，后续可替换为真实实现 |
| `report/HealthAssessment.java` | 不可变评估模型：Level（正常/需关注/建议复测）、结论、建议、规则依据 |
| `report/HealthEvaluator.java` | 纯规则分档：3 级血压报警或报警条目达到 max(2, 配置连续异常次数) → 建议复测；其余任何异常 → 需关注；否则正常；不下诊断 |
| `report/WaveformDaySummary.java` | 当日各通道波形点数、涉及测量数、最长时长聚合 |
| `report/DailyReportInput.java` | 不可变组装输入：日期、DB 原始行、ConfigManager 阈值快照、生成时间 |
| `report/ReportData.java` | 不可变单日报告模型 + 固定免责声明常量 |
| `report/ReportAssemblyResult.java` | 明确结果：SUCCESS / NO_DATA / INVALID_INPUT，携带 ReportData 或原因 |
| `report/DailyReportAssembler.java` | 纯 Java 组装：按本地日过滤、按时间排序、调用 HealthStatsProvider 与 HealthEvaluator、冻结快照；空日返回 NO_DATA；校验统计接口日期/次数契约 |
| `report/ReportPagination.java` | 纯 Java 分页规划器：A4 几何常量，测量续页重复表头、报警跨页、免责声明落末页与页码总数，不依赖 Android |
| `report/ReportPdfRenderer.java` | `PdfDocument` 自绘 4 页及任意页：中文 sans-serif 回退、页眉页脚/页码、阈值、统计、评估、明细表、报警表、免责声明 |
| `report/ReportPdfGenerator.java` | 背景 PDF 写文件：先写唯一 `.part`、flush/fsync，再 rename；目标已存在拒绝覆盖，失败清理临时文件并抛 IOException |
| `report/ReportFileNames.java` | 生成 `report_yyyy-MM-dd_HHmmss` 与 `preview_report_...` 基名 |
| `report/ReportFileStore.java` | 纯 Java 文件操作：唯一文件名（`_2`、`_3`…）、导出拷贝并 fsync、失败清理、24h 过期预览清理（绝不动最终报告） |
| `report/ReportCoordinator.java` | 报告流程协调：DB 异步读 → 单线程 `nibp-report` 组装/写 PDF → 主线程回调；显式处理无数据、目录不可用、写失败、异常；记录日志并等待后读 `getLastError()`，将日志写失败附入提示 |
| `report/ReportLauncher.java` | 共享日期选择弹窗与打开预览入口 |
| `report/ReportPreviewActivity.java` | PdfRenderer 逐页渲染 Bitmap；上一页/下一页、75%–150% 缩放、导出、系统打印、错误/重试与内存回收 |
| `report/ReportPrintDocumentAdapter.java` | `PrintDocumentAdapter`：把已生成 PDF 流式写入 Android 打印服务，报告页数与实际 PDF 一致 |

### 2.5 工具类（新增）

| 文件 / 类 | 职责 |
|---|---|
| `util/DateRanges.java` | API 24 可用的 Calendar/SimpleDateFormat 日期工具：本地日起止、加减日、DatePicker 转换、格式化 |
| `util/AlarmLabels.java` | 报警类型、分级、摘要的中文展示名（不参与临床判定） |
| `util/CalendarDatePicker.java` | 统一日历网格日期选择弹窗（`datePickerMode="calendar"`、无滚轮区），供日报、历史筛选、趋势复用；点“确定”回传所选日期 |

### 2.6 修改的现有文件

| 文件 | 修改 |
|---|---|
| `MainActivity.java` | 旁路实例化 MeasurementRecorder；NIBP 开始/取消/完成接入；500ms CUFF 与 1s 体温旁路采样；历史记录、日报/报告入口；保持原实时显示逻辑 |
| `AndroidManifest.xml` | 注册 HistoryListActivity、RecordDetailActivity、TrendActivity、ReportPreviewActivity，全部 `landscape` |
| `res/layout/activity_main.xml` | 阈值配置右侧增加“历史记录”“日报 / 报告”，收紧按钮/标题避免 2400×1080 横屏重叠 |
| `res/values/colors.xml` | 新增报警标签底色/边框颜色 |
| `res/values/strings.xml` | 新增主界面“历史记录”“日报 / 报告”文案 |

### 2.7 新增资源

| 文件 | 用途 |
|---|---|
| `res/layout/activity_history_list.xml` | 历史列表页 |
| `res/layout/item_history_day_header.xml` | 日期分组头 |
| `res/layout/item_history_record.xml` | 测量记录卡片 |
| `res/layout/activity_record_detail.xml` | 详情、波形回放、关联报警 |
| `res/layout/activity_trend.xml` | 趋势页 |
| `res/layout/activity_report_preview.xml` | 报告预览与工具栏 |
| `res/layout/dialog_calendar_date_picker.xml` | 日历网格日期选择弹窗：标题、DatePicker 日历、取消/确定按钮 |
| `res/drawable/ui_tag_alert.xml` | 有报警标签背景 |
| `res/drawable/ui_tag_ok.xml` | 无报警标签背景 |

### 2.8 测试文件

| 文件 | 用例职责 |
|---|---|
| `test/.../recording/MeasurementSessionTest.java` | 4 用例：通道/序号/偏移/完成快照、重复完成忽略、取消与负偏移钳制、无效血压标记 |
| `test/.../recording/ThresholdAlarmRecorderTest.java` | 4 用例：全部占位报警类型、边界值、无效血压/脱落不判、使用配置快照 |
| `test/.../util/DateRangesTest.java` | 2 用例：本地日起止与日期选择转换 |
| `test/.../report/MockHealthStatsProviderTest.java` | 2 用例：计数/均值/极值/分级统计、无有效样本时 null 指标 |
| `test/.../report/HealthEvaluatorTest.java` | 5 用例：正常/需关注/建议复测、3 级与重复阈值、空日拒绝 |
| `test/.../report/DailyReportAssemblerTest.java` | 6 用例：空日 NO_DATA、完整组装与排序/阈值/波形摘要、跨日过滤、Provider 注入、不一致契约、缺少配置/时间 |
| `test/.../report/ReportPaginationTest.java` | 6 用例：单页、100 行+35 报警不丢不重、超长报警续页、自定义几何、非法行数拒绝 |
| `test/.../report/ReportFileStoreTest.java` | 4 用例：同秒文件名不覆盖、拷贝隔离/保留原文件、缺失源失败、过期预览清理不影响最终报告 |
| `androidTest/.../data/HealthDaoInstrumentedTest.java` | 4 用例：measurement CRUD/范围/排序/计数；alarm CRUD/级联；waveform 批量/排序/汇总/CRUD；缺失行返回 |
| `androidTest/.../report/ReportPdfInstrumentedTest.java` | 真实 Android：35 条数据 → 多页 PdfDocument → PdfRenderer 打开并渲染首页确认有内容 |

## 3. 表结构 DDL

数据库名 `nibpmonitor.db`，`PRAGMA user_version = 1`；`onConfigure` 开启外键，`onUpgrade` 为逐版本迁移循环骨架，遇到未定义版本明确抛异常。

```sql
CREATE TABLE measurement (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    patient_id TEXT,
    measured_at INTEGER NOT NULL,
    temp1 REAL NOT NULL,
    temp2 REAL NOT NULL,
    temp1_lead INTEGER NOT NULL DEFAULT 0,
    temp2_lead INTEGER NOT NULL DEFAULT 0,
    sys INTEGER NOT NULL DEFAULT 0,
    dia INTEGER NOT NULL DEFAULT 0,
    map INTEGER NOT NULL DEFAULT 0,
    pulse_rate INTEGER NOT NULL DEFAULT 0,
    has_nibp INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL
);

CREATE TABLE alarm (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    measurement_id INTEGER NOT NULL,
    patient_id TEXT,
    alarm_type TEXT NOT NULL,
    grade INTEGER NOT NULL DEFAULT 0,
    param_value REAL NOT NULL,
    threshold_value REAL NOT NULL,
    unit TEXT NOT NULL,
    message TEXT NOT NULL,
    alarm_at INTEGER NOT NULL,
    acknowledged INTEGER NOT NULL DEFAULT 0,
    FOREIGN KEY(measurement_id) REFERENCES measurement(id) ON DELETE CASCADE
);

CREATE TABLE waveform (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    measurement_id INTEGER NOT NULL,
    channel TEXT NOT NULL,
    sample_index INTEGER NOT NULL,
    offset_ms INTEGER NOT NULL,
    value REAL NOT NULL,
    FOREIGN KEY(measurement_id) REFERENCES measurement(id) ON DELETE CASCADE
);

CREATE INDEX idx_measurement_measured_at ON measurement(measured_at);
CREATE INDEX idx_measurement_patient_id ON measurement(patient_id);
CREATE INDEX idx_alarm_measurement_id ON alarm(measurement_id);
CREATE INDEX idx_alarm_alarm_at ON alarm(alarm_at);
CREATE INDEX idx_waveform_measurement_channel_sample
    ON waveform(measurement_id, channel, sample_index);
```

`patient_id` 当前写入 null（未登记），为后续患者绑定预留；`acknowledged` 默认 0，事实表字段已具备但本轮无确认操作 UI。

## 4. 统计接口字段定义

```java
public interface HealthStatsProvider {
    HealthStats getStats(long dayStartMillis,
                         List<Measurement> measurements,
                         List<AlarmRecord> alarms,
                         AppConfig configSnapshot);
}
```

返回的 `HealthStats` 不可变（`final` 字段 + Builder），字段如下：

| 字段 | 类型 / 可空 | 定义 |
|---|---|---|
| `dayStartMillis` | long | 统计所属本地日零点，须等于请求日期 |
| `measurementCount` | int | 当日测量记录条数，须等于传入 measurements 条数 |
| `validBloodPressureCount` | int | `hasNibp` 且收缩/舒张/平均压/脉率有效的结果条数 |
| `abnormalEventCount` | int | 当日报警条目总数（一次测量可对应多条） |
| `systolicGrade1Count` / `Grade2Count` / `Grade3Count` | int | 收缩压各级报警条目计数，互不累计 |
| `diastolicGrade1Count` / `Grade2Count` / `Grade3Count` | int | 舒张压各级报警条目计数，互不累计 |
| `bloodPressureAbnormalCount` | int | 收缩压+舒张压报警条目合计 |
| `temperatureAbnormalCount` | int | temp_high / temp_low 条目数 |
| `pulseAbnormalCount` | int | pulse_high / pulse_low 条目数 |
| `temperatureSampleCount` | int | 双侧导联有效体温样本数（通道分别计入） |
| `averageSystolic` / `averageDiastolic` / `averagePulseRate` | Double，可空 | 有效血压样本均值 |
| `maxSystolic` / `minSystolic` | Integer，可空 | 有效收缩压最高/最低 |
| `maxDiastolic` / `minDiastolic` | Integer，可空 | 有效舒张压最高/最低 |
| `maxPulseRate` / `minPulseRate` | Integer，可空 | 有效脉率最高/最低 |
| `averageTemperatureC` | Double，可空 | 有效体温样本（两通道合并）均值 |
| `maxTemperatureC` / `minTemperatureC` | Double，可空 | 有效体温最高/最低 |

`MockHealthStatsProvider` 当前从传入的当日测量/报警行确定性派生上述字段，不返回与明细无关的随机数据；替换真实实现时 `DailyReportAssembler`、PDF 与 UI 不变。报告组装对 Provider 返回的日期和测量次数做契约校验，不一致返回 `INVALID_INPUT`，不生成假报告。

健康评估规则：任何 3 级收缩压/舒张压报警 → `RETEST`（建议复测）；无 3 级但报警条目总数 ≥ `max(2, AppConfig.consecutiveAbnormalCount)` → `RETEST`；其余有任意异常 → `ATTENTION`（需关注）；否则 `NORMAL`（正常）。每条结论附简短健康管理建议，不出现诊断结论。

## 5. 验收操作路径

### 5.1 构建与自动测试

```bat
cd /d "D:\andorid projects\AS work\two-param-alarm-print-resubmit-r2-config-ui"
.\gradlew.bat assembleDebug --console=plain
.\gradlew.bat testDebugUnitTest --console=plain
.\gradlew.bat connectedDebugAndroidTest --console=plain
```

### 5.2 真机/模拟器功能路径

1. **采集落库**：连接蓝牙设备 → 主界面“启动”→ 点击 NIBP“启动”开始测量 → 完成并获得结果。应弹出“本次测量已保存，可在历史记录中查看”；测量期间每 500ms 的袖带压与 1s 的体温（导联有效时）进入 `waveform`，完成时以事务写 `measurement` + `alarm` + `waveform`。手动停止测量会取消本次未完成会话，不写半条记录。
2. **历史列表**：主界面“历史记录”→ 倒序、按日期分组（例：`2026-12-27 周日 · 30 条记录`）→ 每行显示时间、T1/T2、血压/MAP/脉率、报警状态 → “按日期筛选”在日历网格点选日期、“全部记录”恢复；“日趋势”“查看日报”。
3. **详情与回放**：点任意测量卡片 → 查看全部测量字段和关联报警 → 滚动到“波形回放” → 在“袖带压 CUFF”/“双通道体温 TEMP1/TEMP2”间切换 → 播放/暂停、SeekBar 拖动、直接在曲线上横向拖动或点击定位、倍速在 1x→1.5x→2x 间循环。
4. **日趋势**：历史页“日趋势”或趋势页“选择日期/前一天/后一天”——“选择日期”使用日历网格，点日期后“确定”→ 有数据显示三泳道折线，无测量显示空态；“查看当日日报”直接进入该日报告。
5. **报告主流程**：主界面“日报 / 报告”→ 在日历网格点选日期并“确定”（或历史页“查看日报”、趋势页“查看当日日报”、详情页“本日日报”）→ 后台组装并生成预览 PDF → PdfRenderer 预览 → “上一页/下一页”、减号/加号缩放 → “导出 PDF”。
6. **导出**：点“导出 PDF”弹出成功对话框，给出应用私有绝对路径；文件写入 `files/reports/report_yyyy-MM-dd_HHmmss.pdf`，同秒重复导出自动使用 `_2`、`_3` 后缀，不覆盖已有文件。日志记录 `single-day report exported to <绝对路径>`。
7. **打印**：预览页“打印”→ 系统打印服务打开，页面缩略图 4 页（本验收种子数据下），纸张为 ISO A4；选择打印机后可继续系统打印流程。打印失败会显示对话框并可退回“先导出 PDF”。
8. **无数据分支**：在没有任何测量的日期走报告入口 → 界面明确显示“所选日期没有测量记录，无法生成日报。”，操作按钮禁用，`files/reports` 不新增文件，`logs/app.log` 记录 `W/Report: no measurements for the selected day`，没有假报告或静默成功。
9. **目录/IO 失败分支**：代码先 `AppDirs.ensureBaseDirs()`，失败时返回明确原因并以 `E/Report: pdf generation failed` 或 `report export failed` 记录；UI 用错误态/对话框展示。`ReportCoordinator` 在写日志后用 `readRecent(1)` 等待落盘并读取 `getLastError()`，若日志自身写入失败，会附加“日志写入失败：…”到用户提示。

模拟器手工验收使用的种子数据仅写入模拟器应用的私有数据库，**未加入工程、未提交**。自动仪器测试使用隔离数据库（`nibpmonitor_dao_test.db`）或应用 cache 临时 PDF，不写生产库。

## 6. 逐条验收清单

| 需求 | 状态 | 说明 / 证据 |
|---|---|---|
| 不迁移 AndroidX、不升 target、不升级现有依赖、不引入第三方库 | ✅ | 依赖与 SDK 版本均未改；仅 Java、原生 SQLite、自定义 View、PdfDocument、PdfRenderer、PrintManager |
| minSdk 24 不使用 java.time | ✅ | `DateRanges` 使用 Calendar/SimpleDateFormat；静态检索确认 |
| 新页面均横屏 | ✅ | Manifest 4 个新 Activity 全为 `screenOrientation="landscape"` |
| SQLiteOpenHelper，库名/版本/onUpgrade 骨架 | ✅ | `AppDatabase`：`nibpmonitor.db` v1，逐版本迁移循环 |
| measurement / alarm / waveform 字段和外键 | ✅ | 第 3 节 DDL；外键 `ON DELETE CASCADE`，`onConfigure` 开启 |
| 指定索引 | ✅ | `idx_measurement_measured_at`、`idx_measurement_patient_id`、`idx_alarm_measurement_id`、`idx_alarm_alarm_at`、`idx_waveform_measurement_channel_sample` |
| 三 DAO 通用 CRUD | ✅ | insert/insertBatch/update/delete/queryById/queryAll/queryByDay/queryByRange/count/queryByMeasurementId；返回值/异常可区分；4 个 DAO 仪器测试通过 |
| Repository 单例、单线程 Executor、回调主线程 | ✅ | `HealthRepository` 唯一 `nibp-db` 后台线程 + `Handler(Looper.getMainLooper())`，DAO 不在 UI 直接调用 |
| 血压完成写入测量+双通道体温+CUFF/TEMP 波形 | ✅ | `MainActivity` mNIBPEndSts 分支 → `MeasurementRecorder.finishSession` → `insertSession` 原子事务；波形样本数有单测/界面回放验证 |
| 报警占位判定 + 可替换 AlarmRecorder | ✅ | `AlarmRecorder` 接口、`ThresholdAlarmRecorder` 源码注释标注待模块 A 替换，阈值仅经 ConfigManager 快照传入 |
| 历史列表倒序/按日分组/字段/点详情/日期筛选/空态/横屏 | ✅ | 截图与 UI 树验证主路径；日期筛选/空态在 `HistoryListActivity` 实现 |
| 详情全部字段 + 关联报警列表 | ✅ | 模拟器验证 10 个测量字段、报警 id/时间/类型/分级/参数/阈值/单位/确认状态/关联记录/消息 |
| 波形回放自定义 View + 播放/暂停/拖动/倍速 + 双通道体温/CUFF | ✅ | 模拟器验证回放、倍速 2x、曲线横向拖动，双通道图与 CUFF 图可切换；纵向滚动不被图表劫持 |
| 日维度趋势自定义 View + 选日期 + 空态 | ✅ | 模拟器 30 条数据渲染三泳道；空态/数据切换代码路径 |
| 主界面历史入口、列表/趋势日报入口 | ✅ | 主界面三按钮不重叠（模拟器截图）；历史/趋势/详情均有报告入口 |
| 日期选择为日历网格、方便点选 | ✅ | `CalendarDatePicker` 统一用于日报/历史筛选/趋势；模拟器确认无滚轮区、日期可点选并回传，6 周月份完整显示 |
| HealthStatsProvider 接口 + Mock + 不可变模型 | ✅ | 第 4 节；Mock/评估/组装 JVM 测试 |
| ReportData / DailyReportAssembler 输入日期、汇总 DB 原始数据+统计+配置+评估 | ✅ | `ReportCoordinator` 读取 `loadReportRawData`，`DailyReportAssembler` 纯 Java 组装；配置仅在生成时经 `ConfigManager.getConfig()` 取快照 |
| 无数据明确失败、不生成假报告 | ✅ | JVM NO_DATA 用例 + 模拟器空日期验证：提示、按钮禁用、无新 PDF、warn 日志 |
| 健康评估规则分档与固定免责声明 | ✅ | `HealthEvaluator` 5 个 JVM 用例；`ReportData.DISCLAIMER` 原样输出到 PDF 末页 |
| PDF 自绘、中文、后台线程 | ✅ | `ReportPdfRenderer`+`PdfDocument` 在 `nibp-report` 线程；Android 仪器测试 + 真实 4 页打印预览 |
| 测量记录无上限、跨页表头、页眉页脚、页码 | ✅ | 纯分页 100 行/35 报警和 60 报警用例；实际 30 行 52 报警生成 4 页，续页“四、测量明细（续）”、重复表头、末页免责声明、页码 |
| 报告内容完整 | ✅ | 标题/日期、患者 ID 标签（未登记/具体/多个）、阈值快照、统计摘要、评估、测量明细、报警列表、生成时间、波形摘要、免责声明；pypdf 抽取文本核对 |
| 导出到 AppDirs.getReportsDir，`report_yyyy-MM-dd_HHmmss.pdf`，同秒不覆盖 | ✅ | 真实导出文件 + `ReportFileStoreTest` 后缀用例；最终文件仅 `report_` 前缀 |
| 失败可见 + 日志 warn/error + 检查 getLastError | ✅ | 目录、无数据、查询、组装、生成、导出均有显式错误回调/提示；`ReportCoordinator` 等待日志队列后读 `getLastError()` 并附注 |
| PdfRenderer 应用内预览、翻页/缩放、导出、打印 | ✅ | 模拟器验证 4 页、翻到 2/4、125%→75% 缩放、导出成功对话框、系统打印 4 页缩略图 |
| JVM 单测：报告组装/评估规则/Mock/分页纯逻辑 | ✅ | 新增 23 个报告 JVM 用例（连同采集/日期工具共新增 33 个）；全量 96 个通过 |
| androidTest：DAO CRUD | ✅ | `HealthDaoInstrumentedTest` 4 个用例；另加真实 PDF 渲染冒烟测试，共 12 个仪器测试通过 |
| `assembleDebug`、`testDebugUnitTest` 通过 | ✅ | 见第 1 节；最终状态见提交后复跑 |
| Git init、忽略规则正确、至少 3 个阶段提交、中文提交信息、不提交敏感/产物 | ✅ | 见第 8 节；未配置远端、未 push |

## 7. 未完成项与已知限制

1. **未做真实蓝牙硬件联调**：模拟器无蓝牙采集设备，无法用真实传感器测量出 `mNIBPEndSts`；已做 `MeasurementSession`/`ThresholdAlarmRecorder` 单测、字节码/源码接入核对，并用临时种子库验证数据库到回顾/报告的完整下游。首次接真实设备时建议现场核对一次：开始测量→完成提示→历史出现新记录、波形点数与 playback 时长。
2. **模块 A 未交付**：`ThresholdAlarmRecorder` 是明确标注的占位阈值判定，不是临床分级；接入模块 A 时只需替换 `AlarmRecorder` 实现并传入测量即可，写库/展示/报告无需改。异常计数为报警条目数（一次测量可多个条目）。
3. **真实辅助统计模块未交付**：`MockHealthStatsProvider` 从当日行确定性派生，仅作为并行期 Mock；真实提供方须遵守日期和 measurementCount 契约。报告中的统计不来自未来模块 A。
4. **患者 ID 未绑定**：`patient_id` 可空且当前写 null，界面显示“未登记（预留字段）”；报告顶部显示“未登记”/单一 ID/“多个（N 个）”。
5. **`acknowledged` 仅预留**：字段已建、默认 0、详情显示“未确认”；本轮无报警确认/消警 UI。
6. **数据库迁移仅骨架**：v1 全新建表；`onUpgrade` 有逐版本循环和未定义版本抛错，后续加版本必须补迁移 SQL，未做实际 v1→v2 数据迁移。
7. **预览临时文件**：`files/reports/preview_report_*.pdf` 是应用私有预览文件，下一次生成预览时惰性清理超过 24 小时的预览；最终 `report_*.pdf` 不自动删除。打印/导出使用同一预览文件，不写共享存储，不需要存储权限。
8. **未做实机纸质打印**：模拟器系统打印服务成功接收 PDF 并展示 4 页 A4 缩略图，但没有连接实体打印机/纸张输出，也没有特定厂商打印驱动验证。
9. **Lint 未完成**：见第 1 节，下载 lint 运行时依赖网络重置导致，不是代码告警；不影响任务要求的 assembleDebug / 单测 / 仪器测试。
10. **未推送远端**：本地仓库没有 remote；需要提供 GitHub 仓库 URL、分支，以及认证（SSH key 或 PAT/凭据）后才可 push。若还要 release 签名，需另行提供 keystore/密码且绝不提交仓库。

## 8. Git 与交付状态

本地仓库已 `git init`，`.gitignore` 已核对：`local.properties`、`.idea/`、`.gradle/`、`app/build/`、`build/`、`*.jks`、`*.keystore` 等均被忽略；`git status --ignored` 核对未被跟踪。未提交任何签名文件、构建产物、local.properties。

阶段提交（中文）：

1. `faac30b` 初始化基线：导入现有 Android 工程
2. `d9b5ec8` 实现测量数据库、单线程仓储与采集旁路落库
3. `edd5a12` 实现历史记录、记录详情波形回放与日趋势界面
4. `e86a72e` 实现统计契约、健康评估、PDF 分页导出与报告预览打印
5. `e5d8493` 依据模拟器验收完善回放交互、趋势图与报告预览
6. `b844b1f` 补充交付验收报告与 README 验证说明
7. `61b4501` 将日报、历史筛选与趋势日期选择改为日历网格
8. 本次文档更新：同步日历选择器的文件清单、验收路径和验证证据

## 9. push 前还需要你提供

- 目标 GitHub 仓库地址（HTTPS 或 SSH）；
- 目标分支名（默认已有 `master`）；
- 可用认证：HTTPS 的 GitHub PAT/凭据，或本机已登记并授权的 SSH key；
- 如需要 release 包：keystore 文件路径、别名与密码（只在本机使用，不入库）。

收到以上信息后，只需添加 remote、核对远端、再 push 本地 `master`（或指定分支）；当前没有编造远端，也没有 push。
