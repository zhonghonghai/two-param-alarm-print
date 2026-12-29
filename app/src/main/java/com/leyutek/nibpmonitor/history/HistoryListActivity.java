package com.leyutek.nibpmonitor.history;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.leyutek.nibpmonitor.R;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigManager;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.DayReviewData;
import com.leyutek.nibpmonitor.data.HealthRepository;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.data.MeasurementBundle;
import com.leyutek.nibpmonitor.recording.MockRecordGenerator;
import com.leyutek.nibpmonitor.report.ReportLauncher;
import com.leyutek.nibpmonitor.resource.AppLogger;
import com.leyutek.nibpmonitor.util.CalendarDatePicker;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * History overview and the single entry for reports. It shows a reverse
 * chronological, day-grouped list, filters an inclusive local-day range
 * [startDay, endDay], and sends that same range to trend analysis or report
 * generation. All database work goes through HealthRepository.
 */
public class HistoryListActivity extends Activity {
    private static final String STATE_START_DAY = "filter_start_day";
    private static final String STATE_END_DAY = "filter_end_day";
    private static final long NO_DAY = -1L;

    private HealthRepository repository;
    private AppLogger logger;
    private HistoryAdapter adapter;
    private ListView listView;
    private TextView filterLabel;
    private TextView overviewView;
    private TextView stateView;
    private TextView simulationBanner;
    private ProgressBar progress;
    private Button resetButton;
    private Button trendButton;
    private Button reportButton;
    private Button mockButton;
    private ExecutorService generatorExecutor;
    private Handler mainHandler;
    private boolean generatingMock;
    private long filterStartDay = NO_DAY;
    private long filterEndDay = NO_DAY;
    private DayReviewData currentData;
    private int loadGeneration;
    private int totalRecordCount = -1;
    private boolean deleteInProgress;
    private AlertDialog pendingDeleteDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history_list);
        repository = HealthRepository.getInstance(getApplicationContext());
        logger = AppLogger.getInstance(getApplicationContext());
        mainHandler = new Handler(Looper.getMainLooper());
        generatorExecutor = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "nibp-mock-generator");
                thread.setDaemon(true);
                return thread;
            }
        });
        if (savedInstanceState != null) {
            filterStartDay = savedInstanceState.getLong(STATE_START_DAY, NO_DAY);
            filterEndDay = savedInstanceState.getLong(STATE_END_DAY, NO_DAY);
            if (filterStartDay >= 0L && filterEndDay >= 0L && filterEndDay < filterStartDay) {
                long swap = filterStartDay;
                filterStartDay = filterEndDay;
                filterEndDay = swap;
            }
        }

        listView = (ListView) findViewById(R.id.list_history);
        filterLabel = (TextView) findViewById(R.id.tv_history_filter);
        overviewView = (TextView) findViewById(R.id.tv_history_overview);
        stateView = (TextView) findViewById(R.id.tv_history_state);
        simulationBanner = (TextView) findViewById(R.id.tv_history_sim_banner);
        progress = (ProgressBar) findViewById(R.id.progress_history);
        resetButton = (Button) findViewById(R.id.btn_history_reset);
        trendButton = (Button) findViewById(R.id.btn_history_trend);
        reportButton = (Button) findViewById(R.id.btn_history_report);
        mockButton = (Button) findViewById(R.id.btn_history_generate_mock);
        adapter = new HistoryAdapter(this);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                HistoryAdapter.Row row = adapter.getItem(position);
                if (row.type == HistoryAdapter.TYPE_RECORD) {
                    startActivity(RecordDetailActivity.createIntent(
                            HistoryListActivity.this, row.measurement.getId()));
                }
            }
        });
        listView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view,
                                           int position, long id) {
                HistoryAdapter.Row row = adapter.getItem(position);
                if (row.type != HistoryAdapter.TYPE_RECORD) return false;
                confirmDeleteMeasurement(row.measurement);
                return true;
            }
        });
        stateView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (currentData == null) loadData();
            }
        });
        findViewById(R.id.btn_history_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        findViewById(R.id.layout_history_range_filter).setOnClickListener(
                new View.OnClickListener() {
                    @Override public void onClick(View v) { showRangePicker(); }
                });
        resetButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                filterStartDay = NO_DAY;
                filterEndDay = NO_DAY;
                updateFilterLabel();
                loadData();
            }
        });
        trendButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openTrend(); }
        });
        reportButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { generateReport(); }
        });
        mockButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmGenerateMockRecords(); }
        });
        updateFilterLabel();
        updateActionButtons(false);
        updateMockButton();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadData();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putLong(STATE_START_DAY, filterStartDay);
        outState.putLong(STATE_END_DAY, filterEndDay);
    }

    /** Long-press a TYPE_RECORD row only; day headers are never deletable. */
    private void confirmDeleteMeasurement(final Measurement measurement) {
        if (deleteInProgress) {
            Toast.makeText(this, R.string.history_delete_in_progress,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (pendingDeleteDialog != null && pendingDeleteDialog.isShowing()) return;
        String message = getString(R.string.history_delete_message,
                DateRanges.formatDateTime(measurement.getMeasuredAt()));
        pendingDeleteDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.history_delete_title)
                .setMessage(message)
                .setNegativeButton(R.string.history_delete_cancel, null)
                .setPositiveButton(R.string.history_delete_confirm,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                performDeleteMeasurement(measurement.getId());
                            }
                        })
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override
                    public void onDismiss(DialogInterface dialog) {
                        pendingDeleteDialog = null;
                    }
                })
                .create();
        pendingDeleteDialog.show();
    }

    private void performDeleteMeasurement(final long measurementId) {
        if (deleteInProgress) return;
        deleteInProgress = true;
        repository.deleteMeasurement(measurementId,
                new HealthRepository.Callback<Integer>() {
                    @Override
                    public void onSuccess(Integer changedRows) {
                        deleteInProgress = false;
                        if (isFinishing()) return;
                        if (changedRows != null && changedRows > 0) {
                            logger.info("History", "measurement " + measurementId
                                    + " deleted; alarms/waveforms removed by cascade");
                            Toast.makeText(HistoryListActivity.this,
                                    R.string.history_delete_success,
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            logger.warn("History", "measurement " + measurementId
                                    + " was already absent when deleting");
                            Toast.makeText(HistoryListActivity.this,
                                    R.string.history_delete_already_gone,
                                    Toast.LENGTH_SHORT).show();
                        }
                        // Keep filterStartDay/filterEndDay untouched: reload same range.
                        loadData();
                    }

                    @Override
                    public void onError(Throwable error) {
                        deleteInProgress = false;
                        logger.error("History", "delete measurement " + measurementId
                                + " failed", error);
                        if (isFinishing()) return;
                        Toast.makeText(HistoryListActivity.this,
                                getString(R.string.history_delete_failed, describe(error)),
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void confirmGenerateMockRecords() {
        if (generatingMock || totalRecordCount != 0) return;
        String message = "将向空的历史库写入最近 3 个完整日的 "
                + MockRecordGenerator.TOTAL_RECORDS + " 条模拟测量（含模拟报警与波形），"
                + "患者 ID 标记为 " + MockRecordGenerator.PATIENT_ID + "。\n\n"
                + "这些数据仅用于功能演示，不代表真实测量，不进行健康评估。"
                + "此按钮只在历史库没有任何记录时可用；生成后会隐藏，不能重复追加。";
        new AlertDialog.Builder(this)
                .setTitle("生成模拟记录？")
                .setMessage(message)
                .setNegativeButton("取消", null)
                .setPositiveButton("生成", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        generateMockRecords();
                    }
                })
                .show();
    }

    private void generateMockRecords() {
        if (generatingMock || totalRecordCount != 0) return;
        generatingMock = true;
        updateMockButton();
        final Context app = getApplicationContext();
        final AppConfig configSnapshot = ConfigManager.getInstance(app).getConfig();
        final long nowMillis = System.currentTimeMillis();
        generatorExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<MeasurementBundle> bundles =
                            MockRecordGenerator.generate(nowMillis, configSnapshot);
                    repository.insertSessionsIfHistoryEmpty(bundles,
                            new HealthRepository.Callback<Boolean>() {
                                @Override
                                public void onSuccess(Boolean inserted) {
                                    generatingMock = false;
                                    if (isFinishing()) return;
                                    if (Boolean.TRUE.equals(inserted)) {
                                        logger.info("History", "generated "
                                                + MockRecordGenerator.TOTAL_RECORDS
                                                + " simulated records");
                                        Toast.makeText(HistoryListActivity.this,
                                                "已生成 " + MockRecordGenerator.TOTAL_RECORDS
                                                        + " 条模拟记录",
                                                Toast.LENGTH_SHORT).show();
                                        totalRecordCount = MockRecordGenerator.TOTAL_RECORDS;
                                        filterStartDay = NO_DAY;
                                        filterEndDay = NO_DAY;
                                        updateFilterLabel();
                                    } else {
                                        logger.info("History",
                                                "skipped simulated records: history is not empty");
                                        Toast.makeText(HistoryListActivity.this,
                                                "历史库已有记录，已取消生成模拟记录",
                                                Toast.LENGTH_LONG).show();
                                        totalRecordCount = -1;
                                    }
                                    loadData();
                                }

                                @Override
                                public void onError(Throwable error) {
                                    generatingMock = false;
                                    logger.error("History",
                                            "insert simulated records failed", error);
                                    if (isFinishing()) return;
                                    updateMockButton();
                                    Toast.makeText(HistoryListActivity.this,
                                            "模拟记录生成失败：" + describe(error),
                                            Toast.LENGTH_LONG).show();
                                }
                            });
                } catch (final RuntimeException error) {
                    logger.error("History", "generate simulated records failed", error);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            generatingMock = false;
                            if (isFinishing()) return;
                            updateMockButton();
                            Toast.makeText(HistoryListActivity.this,
                                    "模拟记录生成失败：" + describe(error),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    private void updateMockButton() {
        boolean canGenerate = totalRecordCount == 0;
        mockButton.setVisibility(canGenerate ? View.VISIBLE : View.GONE);
        mockButton.setEnabled(canGenerate && !generatingMock);
        mockButton.setText(generatingMock ? "生成中…" : "生成模拟记录");
        mockButton.setAlpha(canGenerate && !generatingMock ? 1f : 0.55f);
    }

    @Override
    protected void onDestroy() {
        if (pendingDeleteDialog != null && pendingDeleteDialog.isShowing()) {
            pendingDeleteDialog.dismiss();
        }
        pendingDeleteDialog = null;
        deleteInProgress = false;
        generatorExecutor.shutdownNow();
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private boolean isFilterActive() {
        return filterStartDay >= 0L && filterEndDay >= 0L;
    }

    private void updateFilterLabel() {
        if (isFilterActive()) {
            filterLabel.setText(DateRanges.formatRange(filterStartDay, filterEndDay));
            resetButton.setVisibility(View.VISIBLE);
        } else {
            filterLabel.setText("全部记录");
            resetButton.setVisibility(View.GONE);
        }
    }

    private void loadData() {
        final int generation = ++loadGeneration;
        currentData = null;
        totalRecordCount = -1;
        simulationBanner.setVisibility(View.GONE);
        updateMockButton();
        progress.setVisibility(View.VISIBLE);
        listView.setVisibility(View.GONE);
        stateView.setVisibility(View.VISIBLE);
        stateView.setText("正在加载…");
        overviewView.setText("正在加载…");
        updateActionButtons(false);
        HealthRepository.Callback<DayReviewData> callback =
                new HealthRepository.Callback<DayReviewData>() {
                    @Override
                    public void onSuccess(DayReviewData value) {
                        if (generation != loadGeneration || isFinishing()) return;
                        render(value == null ? new DayReviewData(
                                Collections.<Measurement>emptyList(),
                                Collections.<AlarmRecord>emptyList()) : value);
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (generation != loadGeneration || isFinishing()) return;
                        currentData = null;
                        logger.error("History", "load measurement history failed", error);
                        progress.setVisibility(View.GONE);
                        listView.setVisibility(View.GONE);
                        stateView.setVisibility(View.VISIBLE);
                        stateView.setText("历史记录加载失败：" + describe(error)
                                + "\n\n点击此处重试。");
                        overviewView.setText("加载失败");
                        updateActionButtons(false);
                    }
                };
        if (isFilterActive()) {
            repository.loadRangeReview(filterStartDay, filterEndDay, callback);
        } else {
            repository.loadAllReview(callback);
        }
        repository.countMeasurements(new HealthRepository.Callback<Long>() {
            @Override
            public void onSuccess(Long count) {
                if (generation != loadGeneration || isFinishing()) return;
                totalRecordCount = count == null ? -1 : (int) Math.min(count, Integer.MAX_VALUE);
                updateMockButton();
            }

            @Override
            public void onError(Throwable error) {
                if (generation != loadGeneration || isFinishing()) return;
                totalRecordCount = -1;
                logger.error("History", "count measurement history failed", error);
                updateMockButton();
            }
        });
    }

    private void render(DayReviewData data) {
        currentData = data;
        adapter.setData(data);
        progress.setVisibility(View.GONE);
        boolean empty = data.getMeasurements().isEmpty();
        boolean hasSimulated = false;
        for (Measurement measurement : data.getMeasurements()) {
            if (measurement.isSimulated()) {
                hasSimulated = true;
                break;
            }
        }
        simulationBanner.setVisibility(hasSimulated ? View.VISIBLE : View.GONE);
        if (empty) {
            overviewView.setText("暂无记录");
        } else if (hasSimulated) {
            overviewView.setText(getString(R.string.history_simulated_overview,
                    data.getMeasurements().size(), data.getAlarms().size()));
        } else {
            overviewView.setText("共 " + data.getMeasurements().size() + " 条 · 报警 "
                    + data.getAlarms().size() + " 次");
        }
        if (empty) {
            listView.setVisibility(View.GONE);
            stateView.setVisibility(View.VISIBLE);
            stateView.setText(isFilterActive()
                    ? "该日期范围内没有测量记录"
                    : "暂无测量记录。\n完成一次血压测量后，可在这里按日回顾。");
        } else {
            stateView.setVisibility(View.GONE);
            listView.setVisibility(View.VISIBLE);
        }
        updateActionButtons(!empty);
    }

    private void updateActionButtons(boolean enabled) {
        trendButton.setEnabled(enabled);
        reportButton.setEnabled(enabled);
        trendButton.setAlpha(enabled ? 1f : 0.42f);
        reportButton.setAlpha(enabled ? 1f : 0.55f);
    }

    private void showRangePicker() {
        long initialStart;
        long initialEnd;
        if (isFilterActive()) {
            initialStart = filterStartDay;
            initialEnd = filterEndDay;
        } else {
            initialStart = adapter.getLatestDayStart() > 0L
                    ? adapter.getLatestDayStart()
                    : DateRanges.startOfDay(System.currentTimeMillis());
            initialEnd = initialStart;
        }
        CalendarDatePicker.showRange(this, initialStart, initialEnd,
                "选择开始日期", "选择结束日期",
                new CalendarDatePicker.OnRangePickedListener() {
                    @Override
                    public void onRangePicked(long startDayMillis, long endDayMillis) {
                        filterStartDay = startDayMillis;
                        filterEndDay = endDayMillis;
                        updateFilterLabel();
                        loadData();
                    }
                });
    }

    /** Current filter, or the actual data span when the list is unfiltered. */
    private long[] actionRange() {
        if (currentData == null || currentData.getMeasurements().isEmpty()) return null;
        if (isFilterActive()) return new long[]{filterStartDay, filterEndDay};
        if (adapter.getEarliestDayStart() > 0L && adapter.getLatestDayStart() > 0L) {
            return new long[]{adapter.getEarliestDayStart(), adapter.getLatestDayStart()};
        }
        return null;
    }

    private void openTrend() {
        long[] range = actionRange();
        if (range == null) {
            Toast.makeText(this, "当前筛选范围内没有测量记录，无法进行趋势分析",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        startActivity(TrendActivity.createIntent(this, range[0], range[1]));
    }

    private void generateReport() {
        long[] range = actionRange();
        if (range == null) {
            Toast.makeText(this, "当前筛选范围内没有测量记录，无法生成报告",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        ReportLauncher.openPreview(this, range[0], range[1]);
    }

    private static String describe(Throwable error) {
        if (error == null) return "未知错误";
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }
}
