# 交互整合与区间增强交付说明

> **分工 A 整改注（2026-12-28）**：以下为 r5 当时交付的历史记录。当前代码已由 A 的 `ModuleAAlarmRecorder` 接入 B 的 `AlarmRecorder` 落库、A 的 `AuxiliaryHealthStatsProvider` 接入单日/区间统计，并删除 `MockHealthStatsProvider`；实时判读/连续异常提醒只作运行期 UI/通知，不代替 alarm 表。当前状态与测试证据见 [A_INTEGRATION_REPORT.md](A_INTEGRATION_REPORT.md)。

日期：2026-12-27

工程：`D:\andorid projects\AS work\two-param-alarm-print-resubmit-r2-config-ui`

## 1. 完成摘要

- 主界面只保留“阈值与规则”“历史记录”两个按钮；独立报告按钮、`mReportButton`、对应布局/文案/监听/import 全部删除。趋势页、详情页的独立报告入口也一并移除，报告统一由历史页“生成报告”进入。
- 历史页改为：标题栏概览 + 可点击的起止日期范围筛选（仅筛选生效时显示“重置”）+ 按日分组列表 + 底栏“趋势分析 / 生成报告”两个主操作。
- 所有筛选、趋势、报告、统计统一使用本地日历日闭区间 `[startDay, endDay]`，查询采用 `[startDay 00:00:00, endDay 次日 00:00:00)`；结束日 23:59:59.999 必含、次日 00:00 不含。
- 趋势支持单日模式与跨度大于 1 天的区间模式。区间图按天聚合：每天均值折线 + 每天最低/最高细须线；横轴按天标注并按可用宽度抽稀；缺数据的日期不连线、不伪造点。图表下方显示区间分析卡片（统计 + 健康评估）。
- 报告支持单日与多日：多日标题为“NIBPMonitor 多日健康报告（yyyy-MM-dd 至 yyyy-MM-dd）”，含区间、覆盖天数、每日记录数概要、阈值快照、区间统计摘要、区间健康评估、按日期分组的全部测量明细、报警列表、波形摘要、生成时间、免责声明。
- 多日 PDF 的明细表新增日期列，每个有记录的日期前加整行日期分组头（日期 + 星期 + 当日条数 + 报警次数）；分组头也计入纯分页规划行数，跨页重复表头，页码/页眉页脚/续页标题保持正确。
- 单日报告行为保持不变：标题“NIBPMonitor 单日健康报告”，文件名 `report_yyyy-MM-dd_HHmmss.pdf`。
- 多日报告导出文件名：`report_yyyy-MM-dd_to_yyyy-MM-dd_HHmmss.pdf`；同秒冲突时由 `ReportFileStore` 自动加 `_2`、`_3`，不覆盖已有报告。
- 历史页左下角新增按需触发的“生成模拟记录”按钮：确认后一次性追加最近 3 个完整日的 18 条 `SIM-DEMO` 演示测量（含模拟报警、CUFF/TEMP 波形），供空库演示回顾/趋势/报告；不从启动、实时采集或蓝牙逻辑自动调用。

## 2. 改动文件清单

### 2.1 数据层

| 文件 / 类 | 改动 |
|---|---|
| `data/HealthRepository.java` | 新增 `loadRangeReview(start, end, callback)`、`loadRangeReportRawData(start, end, callback)`；查询 `[start 00:00, end 次日 00:00)`；单日旧方法委托区间方法；新增 `insertSessions(List<MeasurementBundle>)` 单事务批量写入模拟记录 |
| `data/ReportRawData.java` | 增加闭区间结束日字段及重载构造；旧单日构造兼容 |
| `data/MeasurementBundle.java`（新增） | 一条测量 + 其报警 + 其波形的不可变批量写入 DTO |
| `util/DateRanges.java` | 新增 `daysInclusive`、`formatMonthDay`、`formatRange`、`axisTickStep`（区间天数/轴刻度抽稀） |
| `util/CalendarDatePicker.java` | 新增 `showRange(...)`：依次弹出“选择开始日期”“选择结束日期”，结束早于开始时自动交换 |
| `recording/MockRecordGenerator.java`（新增） | 纯 Java 模拟数据生成：最近 3 个完整日、每日 6 条，标记患者 `SIM-DEMO`；按 ConfigManager 当前阈值快照调用 `ThresholdAlarmRecorder` 生成报警，并生成 CUFF 21 / TEMP1 13 / TEMP2（导联有效时）13 个波形点 |

### 2.2 统计 / 组装 / 评估

| 文件 / 类 | 改动 |
|---|---|
| `report/HealthStats.java` | 增加 `periodEndMillis`、`isMultiDayPeriod()`、`abnormalMeasurementCount`（有报警的测量条数）；旧构造默认结束=开始 |
| `report/HealthStatsProvider.java` | 保留单日抽象方法；新增带起止日的默认区间重载，旧单日 Provider 源码兼容，多日需覆写 |
| `report/MockHealthStatsProvider.java` | 实现区间统计，统一计算均值/极值/分级/异常事件、新增异常测量计数 |
| `report/HealthEvaluator.java` | 复用同一规则；区间统计结论用“所选区间共记录…”，单日仍用“当日…” |
| `report/DailyReportSummary.java`（新增） | 报告期内某日历日的记录数/报警数 + 星期/日期分组标签 |
| `report/RangeReportInput.java`（新增） | 区间报告不可变输入（起止日、测量、报警、波形摘要、阈值快照、生成时间） |
| `report/RangeReportAssembler.java`（新增） | 纯 Java 区间组装：半开查询边界、排序、Provider 区间统计、评估、每日概要、明细分组行数；空区间返回 NO_DATA，倒置区间返回 INVALID_INPUT |
| `report/DailyReportAssembler.java` | 单日逻辑保持不动 |
| `report/ReportData.java` | 增加起止日、`isRangeReport`、标题、覆盖天数、每日概要、`getDetailRowCount()`；旧单日构造保持兼容 |

### 2.3 PDF / 导出 / 预览

| 文件 / 类 | 改动 |
|---|---|
| `report/ReportPagination.java` | 新增 `RANGE_INTRO_HEIGHT=386` 和 `a4RangeLayout()`；多日分组头复用同一规划器 |
| `report/ReportPdfRenderer.java` | 多日标题/报告区间/每日概要、区间统计与评估标题、区间明细列与日期分组行、区间报警时间列、区间续页标题；单日输出保持原格式 |
| `report/ReportFileNames.java` | 新增 `finalRangeBase(start, end, now)`；单日仍 `report_日期_时间`，多日 `report_起始_to_结束_时间` |
| `report/ReportCoordinator.java` | 新增 `generatePreview(start, end, callback)`、`exportPreview(file, start, end, callback)`；单日旧重载保留并委托；区间走 RangeReportAssembler，后台线程/错误日志不变 |
| `report/ReportPreviewActivity.java` | 接收起止 extra；标题显示报告区间；生成/导出/打印传区间；多日打印作业名 `NIBP_range_report_...` |
| `report/ReportLauncher.java` | 删除 `chooseDateAndPreview`；只保留 `openPreview(日)` 与 `openPreview(start, end)`；不再由主界面调用 |

### 2.4 入口与历史页 / 趋势 / 详情

| 文件 / 类 | 改动 |
|---|---|
| `MainActivity.java` | 删除 `ReportLauncher` import、`mReportButton` 字段/绑定/监听逻辑；仅保留配置、历史入口 |
| `res/layout/activity_main.xml`、`res/values/strings.xml` | 删除 `btn_open_report` 布局及 `ui_main_report_entry` 文案 |
| `history/HistoryListActivity.java` | 单日 filterDay → `filterStartDay/filterEndDay`；区间筛选、状态保存、概览、重置、两个主操作；未筛选时操作范围取已加载数据的最早至最新日期；新增“生成模拟记录”确认/后台生成/进度文本/成功切回全部记录/失败提示 |
| `history/HistoryAdapter.java` | 组头改为“日期 + 星期 + 当日 N 条 + 报警 M 次”；提供最早/最新日期 |
| `res/layout/activity_history_list.xml` | 新三段式结构：标题+概览 / 日期范围+重置 / 列表 + 底栏左侧“生成模拟记录”与右侧两个主操作 |
| `res/layout/item_history_day_header.xml` | 增加组间留白 |
| `history/TrendActivity.java` | 支持单日/区间模式；区间遍历选择范围；后台加载并调用 RangeReportAssembler 生成统计评估；分析卡片填充；单日隐藏分析卡片 |
| `history/TrendChartView.java` | 区间模式按天聚合（均值线+min/max须线）、同天多条聚合、缺失日断线、区间范围横轴、刻度按宽度抽稀；单日折线逻辑保留 |
| `res/layout/activity_trend.xml` | 滚动内容：300dp 趋势图卡片 + “区间分析”卡片；移除 `btn_trend_report`；区间模式隐藏前一天/后一天 |
| `history/RecordDetailActivity.java`、`res/layout/activity_record_detail.xml` | 删除 `btn_detail_report`、`currentMeasurement`、ReportLauncher import 与点击逻辑；其余回放/报警逻辑不变 |

### 2.5 测试

| 文件 | 新增/更新内容 |
|---|---|
| `test/.../report/RangeReportAssemblerTest.java`（新增） | 结束日 23:59:59.999 含/次日 00:00 不含、区间统计与每日概要/分组行数、患者标签、评估“所选区间”、单日保持、空/倒置区间、复写区间 Provider 契约 |
| `test/.../report/MockHealthStatsProviderTest.java` | 异常测量计数、区间重载与起止日 |
| `test/.../report/HealthEvaluatorTest.java` | 区间措辞与规则 |
| `test/.../report/ReportPaginationTest.java` | 区间布局 + 分组行（133 行明细/48 条报警）完整分页覆盖 |
| `test/.../report/ReportFileStoreTest.java` | 区间文件名、单日旧文件名 |
| `test/.../util/DateRangesTest.java` | 闭区间天数、范围标签、月日格式、刻度抽稀 |
| `test/.../recording/MockRecordGeneratorTest.java`（新增） | 18 条/3 个过去完整日、`SIM-DEMO` 标记、28 条报警/12 条异常测量、833 个波形点、只使用传入配置快照、波形通道/偏移/回放数据 |
| `androidTest/.../data/HealthDaoInstrumentedTest.java` | 区间末毫秒包含、次日零点排除 |
| `androidTest/.../report/ReportPdfInstrumentedTest.java` | 单日使用 `getDetailRowCount()`；新增 5 天 40 条记录的真实多日 PdfDocument→PdfRenderer 冒烟 |

## 3. 历史页新结构

```text
┌──────────────────────────────────────────────────────────────────────┐
│ ‹ 返回   历史记录                         共 N 条 · 报警 M 次 / 暂无记录 │  标题栏
├──────────────────────────────────────────────────────────────────────┤
│ [ 全部记录 ▾ / 2026-12-24 至 2026-12-26 ▾ ]                 [重置]  │  筛选栏；重置仅筛选显示
├──────────────────────────────────────────────────────────────────────┤
│ 2026-12-26  周六  ·  当日 3 条  ·  报警 5 次                         │  分组头
│ ┌ 21:05:00  体温 T1/T2 · 血压/MAP/脉率 · 报警标签            › ┐     │  条目沿用
│ └ ...                                                          ┘     │
│ 2026-12-24  周四  ·  当日 2 条  ·  报警 0 次                         │
│ ...                                                                  │
├──────────────────────────────────────────────────────────────────────┤
│ [ 生成模拟记录 ]                         [ 趋势分析 ]  [ 生成报告 ]    │  底栏：演示数据 + 两个主操作
└──────────────────────────────────────────────────────────────────────┘
```

- 点击整个日期范围框依次弹出日历网格“选择开始日期”“选择结束日期”；若开始晚于结束自动交换为 `[min, max]`。
- 无结果：概览“暂无记录”，列表区“该日期范围内没有测量记录”，底部两个按钮 disabled 并降低透明度。
- `onSaveInstanceState` 保存 `filter_start_day` / `filter_end_day`，返回或配置重建后保留区间。
- 未筛选“全部记录”时，底部两个操作的生效范围是当前全部数据的最早记录日至最新记录日；筛选生效时严格使用所选起止日（即使区间内只有部分日期有数据）。
- 历史页不再有“查看日报”/独立报告按钮；“生成报告”直接对当前范围组装并进入同一个 ReportPreviewActivity，不再弹日期选择。
- 左下角“生成模拟记录”只在用户点击并确认后执行：写入最近 3 个完整日（今天-3 至 今天-1）的 18 条 `SIM-DEMO` 记录，按当前 `ConfigManager` 阈值快照生成占位报警；生成期间按钮显示“生成中…”并禁用，成功后自动切回“全部记录”、刷新概览/列表并 Toast；失败明确提示并 log.error。不会自动触发，不影响真实采集写入。

## 4. 区间口径与统计说明

- 半开查询：`measured_at >= startDay 00:00:00 AND measured_at < endDay 次日 00:00:00`。`alarm` 同样按 `alarm_at` 查询该范围；区间报告组装时再按选中测量 ID 过滤报警并关联。
- `HealthStats` 新增语义：
  - `periodEndMillis`：统计闭区间最后一天的本地零点；旧单日等于 `dayStartMillis`。
  - `abnormalEventCount`：报警条目总数（原语义）。
  - `abnormalMeasurementCount`：至少有一条报警的测量条数（区间分析卡片“异常次数”）。
  - 分级计数：相应 `sys_gradeX` / `dia_gradeX` 报警条目数，互不累计。
- 区间评估完全复用 `HealthEvaluator` 规则：3 级血压报警或报警条目数 ≥ `max(2, consecutiveAbnormalCount)` → 建议复测；其余有异常 → 需关注；否则正常。仅文案对多日使用“所选区间”。
- 区间图：按本地日把全部测量折叠为每日均值，同时保留每日最低/最高作为细须线；没有有效数据的系列/日期不画点，且不跨缺失日期连线。横轴天数多时用 `axisTickStep` 抽稀，最大标签数按图宽/70dp 估算。
- 区间分析卡片字段：测量次数、有效血压次数；收缩压/舒张压 平均/最高/最低；平均脉率；平均体温；报警次数（报警条目）；异常次数（有报警的测量条数）；评估分档、结论、建议。

## 5. 报告命名与内容

| 范围 | 标题 | 导出文件名基名 |
|---|---|---|
| 单日（start=end） | `NIBPMonitor 单日健康报告` | `report_yyyy-MM-dd_HHmmss` |
| 多日（end>start） | `NIBPMonitor 多日健康报告（yyyy-MM-dd 至 yyyy-MM-dd）` | `report_yyyy-MM-dd_to_yyyy-MM-dd_HHmmss` |

同名同秒不覆盖由 `ReportFileStore` 统一加 `_2`、`_3`；所有最终文件写入 `AppDirs.getReportsDir()`（应用私有 `files/reports`）。没有共享存储路径。

多日报告首页包含：

- 多日标题、报告区间、患者 ID 标签、生成时间；
- `覆盖 N 天 · 每日记录：MM-dd N 条；...` 概要（天数过多时尾部摘要，完整统计仍在数据模型/分组明细）；
- 阈值快照；
- 区间统计摘要（测量/有效血压/报警事件、均值/最低/最高、分级条数、体温/脉率/血压异常条数、波形摘要）；
- 区间健康评估；
- 按日期分组明细（日期列 + 每日整行分组头 + 全部测量行，自动分页续页）；
- 报警/异常列表（区间模式时间列带 `MM-dd HH:mm`）；
- 末页固定免责声明。

## 6. 验收步骤

### 6.1 自动验证

```bat
cd /d "D:\andorid projects\AS work\two-param-alarm-print-resubmit-r2-config-ui"
.\gradlew.bat assembleDebug --console=plain
.\gradlew.bat testDebugUnitTest --console=plain
.\gradlew.bat connectedDebugAndroidTest --console=plain
```

结果：`assembleDebug` 成功；JVM **110** 个通过；`Pixel_6_API_36` / Android 16 上仪器测试 **14** 个通过。

### 6.2 模拟器手工路径

1. 主界面：顶部只看到“阈值与规则”“历史记录”两个按钮，右侧无空位/无“日报 / 报告”。
2. 点“历史记录”：顶部右侧概览“共 35 条 · 报警 57 次”（种子库全量）；列表按日倒序，组头带当日条数/报警次数；底栏仅“趋势分析 / 生成报告”。
3. 点日期范围框 → 日历选开始日 → 日历选结束日。实测选 `2026-12-24` 与 `2026-12-26`：
   - 范围框显示 `2026-12-24 至 2026-12-26`，右侧出现“重置”；
   - 概览变为 `共 5 条 · 报警 5 次`；12-27 的 30 条被排除；
   - 组头：`2026-12-26 周六 · 当日 3 条 · 报警 5 次`、`2026-12-24 周四 · 当日 2 条 · 报警 0 次`。
4. 点“趋势分析”：进入“区间趋势分析”，日期 `2026-12-24 至 2026-12-26`，三条泳道为每日均值折线 + 最低/最高须线，横轴 `12-24 / 12-25 / 12-26`；向下滚出现“区间分析”卡片（5 次、有效血压 5、收缩压 137.6/168/124、舒张压 86.8/104/78、平均脉率 83.2、平均体温 36.6°C、报警 5、异常测量 2、建议复测）。12-25 无数据不画点/不跨日连线。
5. 返回历史页点“生成报告”：**不再弹选日期**，直接进入 ReportPreview，标题栏“报告区间：2026-12-24 至 2026-12-26”，共 2 页；首页有区间标题、覆盖 3 天每日概要、区间统计/评估和按日分组明细；第 2 页为续报警列表 + 免责声明。
6. 预览页点“导出 PDF”：实际生成 `files/reports/report_2026-12-24_to_2026-12-26_161302.pdf`；日志 `I/Report: multi-day report exported to ...`。
7. 点“打印”：系统打印服务显示 2 页 A4 缩略图，内容正常。
8. 筛选 `2026-12-25`：概览“暂无记录”、空态“该日期范围内没有测量记录”、两个主操作 disabled。“重置”后恢复全部记录与可用操作。
9. 再筛选单日 `2026-12-27`（开始=结束）：“趋势分析”进入单日“日维度趋势”，不显示区间分析卡片，保留前一天/后一天；“生成报告”预览标题“报告日期：2026-12-27”、显示“第 1 / 4 页”，首页为“NIBPMonitor 单日健康报告”，单日行为未回归。
10. 记录详情仍可进入，全部字段/关联报警/波形回放逻辑保持不变；详情与趋势页均无独立报告按钮。
11. 空库历史页左下角点“生成模拟记录”：弹确认框（说明 3 个完整日、18 条、患者 ID `SIM-DEMO`、仅用于演示、追加后切回全部记录）→ 点“生成”→ 实际结果 `共 18 条 · 报警 28 次`，三个日期组各 6 条，操作按钮恢复可用；数据库实际行数 measurement=18、alarm=28、waveform=833，患者全部 `SIM-DEMO`；点最新记录详情显示 `患者 ID：SIM-DEMO`、`采样点 CUFF 21 · T1 13 · T2 13`。验证后已清掉这份演示数据，模拟器历史页回到“暂无记录”，按钮保留待用户自行点击。

## 7. 已知限制与设计取舍

- 区间图采用“每日均值 + 最低/最高须线”，不是把同一天所有点全画；这样长区间更清晰，全天统计极值仍在分析卡片/报告摘要中。
- 区间概要行仅用于首页概览，超长区间会尾部截断显示“共 N 天”；完整每天记录数仍在 `ReportData.dailySummaries`，有记录的日期在明细分组头逐个显示（无记录日仅在概要/统计模型保留 0 条）。
- 未筛选“全部记录”时，“趋势分析/生成报告”的生效范围自动取当前数据的实际最早至最新日期；这是与“全部记录”语义联动的自然范围，并会在趋势页/报告头显示实际起止日期。
- 区间分析卡片只在跨度 >1 天时显示；单日仍沿用原日趋势图，不加卡片。
- 报告最终文件名规则不同：单日保留旧的 `report_yyyy-MM-dd_HHmmss.pdf`（兼容既有单日行为）；多日为 `report_yyyy-MM-dd_to_yyyy-MM-dd_HHmmss.pdf`。同秒重名均自动追加 `_2` 等。
- 区间报表的每日概要是概览，非完整逐日零记录清单；明细仅对有测量的日期加分组头。
- 模拟记录由用户手动点击“生成模拟记录”后追加，不做去重/清理；多次点击会多批追加。记录带 `patientId=SIM-DEMO` 可识别；如需清空可卸载/清除应用数据，或删除应用私有数据库。它们不是真实测量，也不代表传感器采集链路验证。
- 未连接真实蓝牙采集设备做硬件采集回归；采集/阈值/ConfigManager/AppDirs/AppLogger 约定未改动。实体打印机未出纸，仅验证系统打印服务接收与页面预览。
- 延续前轮：预览临时 PDF 在 app 私有 reports 目录，按 24 小时惰性清理；最终 `report_*.pdf` 不自动删除；`patient_id`/`acknowledged` 仍为预留；`lintDebug` 未作为必过项（此前因下载 lint 依赖网络重置未完成）。
- 本地仓库无 remote，未 push；需用户提供远端 URL、分支及凭据后再推送。

## 8. 本轮提交

- `be64877` 扩展统计、报告组装与 PDF 为日期区间
- `e6d16c1` 整合历史入口与区间筛选并增加区间趋势分析
- `ee9ed8c` 补充区间整合验收说明与历史页新结构文档
- 本次提交：增加按需生成模拟记录按钮与演示数据批量写入（含 README / 本报告更新）
