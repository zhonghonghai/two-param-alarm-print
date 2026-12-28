package com.leyutek.nibpmonitor.history;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.leyutek.nibpmonitor.R;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigManager;
import com.leyutek.nibpmonitor.data.DayReviewData;
import com.leyutek.nibpmonitor.data.HealthRepository;
import com.leyutek.nibpmonitor.data.WaveformSummary;
import com.leyutek.nibpmonitor.report.HealthAssessment;
import com.leyutek.nibpmonitor.report.HealthStats;
import com.leyutek.nibpmonitor.report.RangeReportAssembler;
import com.leyutek.nibpmonitor.report.RangeReportInput;
import com.leyutek.nibpmonitor.report.ReportAssemblyResult;
import com.leyutek.nibpmonitor.report.ReportData;
import com.leyutek.nibpmonitor.resource.AppLogger;
import com.leyutek.nibpmonitor.util.CalendarDatePicker;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Single-day trend (unchanged behavior) or range trend analysis. In range
 * mode the chart shows daily mean lines with min/max whiskers and the card
 * below shows range statistics + health evaluation built by the same
 * RangeReportAssembler/HealthStatsProvider/HealthEvaluator as reports.
 */
public class TrendActivity extends Activity {
    private static final String EXTRA_START_DAY = "start_day_millis";
    private static final String EXTRA_END_DAY = "end_day_millis";
    private static final String LEGACY_EXTRA_DAY = "day_start_millis";
    private static final String STATE_START_DAY = "state_start_day";
    private static final String STATE_END_DAY = "state_end_day";

    private HealthRepository repository;
    private AppLogger logger;
    private ExecutorService analysisExecutor;
    private Handler mainHandler;
    private TrendChartView chartView;
    private TextView dateView;
    private TextView titleView;
    private TextView stateView;
    private TextView metricsView;
    private TextView assessmentView;
    private TextView simulationNotice;
    private ScrollView scrollView;
    private View analysisCard;
    private ProgressBar progress;
    private Button prevButton;
    private Button nextButton;
    private Button pickButton;
    private long startDay;
    private long endDay;
    private boolean rangeMode;
    private int loadGeneration;

    public static Intent createIntent(Context context, long dayStartMillis) {
        return createIntent(context, dayStartMillis, dayStartMillis);
    }

    public static Intent createIntent(Context context, long startDayMillis,
                                      long endDayMillis) {
        Intent intent = new Intent(context, TrendActivity.class);
        long start = DateRanges.startOfDay(startDayMillis);
        long end = DateRanges.startOfDay(endDayMillis);
        if (end < start) {
            long swap = start;
            start = end;
            end = swap;
        }
        intent.putExtra(EXTRA_START_DAY, start);
        intent.putExtra(EXTRA_END_DAY, end);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_trend);
        repository = HealthRepository.getInstance(getApplicationContext());
        logger = AppLogger.getInstance(getApplicationContext());
        mainHandler = new Handler(Looper.getMainLooper());
        analysisExecutor = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "nibp-trend-analysis");
                thread.setDaemon(true);
                return thread;
            }
        });
        long initialStart = getIntent().getLongExtra(EXTRA_START_DAY,
                getIntent().getLongExtra(LEGACY_EXTRA_DAY, System.currentTimeMillis()));
        long initialEnd = getIntent().getLongExtra(EXTRA_END_DAY, initialStart);
        if (savedInstanceState != null) {
            initialStart = savedInstanceState.getLong(STATE_START_DAY, initialStart);
            initialEnd = savedInstanceState.getLong(STATE_END_DAY, initialEnd);
        }
        startDay = DateRanges.startOfDay(initialStart);
        endDay = DateRanges.startOfDay(initialEnd);
        if (endDay < startDay) {
            long swap = startDay;
            startDay = endDay;
            endDay = swap;
        }
        rangeMode = startDay != endDay;

        chartView = (TrendChartView) findViewById(R.id.trend_chart_view);
        dateView = (TextView) findViewById(R.id.tv_trend_date);
        titleView = (TextView) findViewById(R.id.tv_trend_title);
        stateView = (TextView) findViewById(R.id.tv_trend_state);
        metricsView = (TextView) findViewById(R.id.tv_trend_analysis_metrics);
        assessmentView = (TextView) findViewById(R.id.tv_trend_analysis_assessment);
        simulationNotice = (TextView) findViewById(R.id.tv_trend_sim_notice);
        scrollView = (ScrollView) findViewById(R.id.scroll_trend);
        analysisCard = findViewById(R.id.layout_trend_analysis_card);
        progress = (ProgressBar) findViewById(R.id.progress_trend);
        prevButton = (Button) findViewById(R.id.btn_trend_prev);
        nextButton = (Button) findViewById(R.id.btn_trend_next);
        pickButton = (Button) findViewById(R.id.btn_trend_pick_date);

        findViewById(R.id.btn_trend_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        prevButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeSingleDay(-1); }
        });
        nextButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeSingleDay(1); }
        });
        pickButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showDatePicker(); }
        });
        stateView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { loadRange(); }
        });
        updateModeUi();
        loadRange();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putLong(STATE_START_DAY, startDay);
        outState.putLong(STATE_END_DAY, endDay);
    }

    private void updateModeUi() {
        rangeMode = startDay != endDay;
        dateView.setText(rangeMode ? DateRanges.formatRange(startDay, endDay)
                : DateRanges.formatDay(startDay));
        titleView.setText(rangeMode ? "区间趋势分析" : "日维度趋势");
        prevButton.setVisibility(rangeMode ? View.GONE : View.VISIBLE);
        nextButton.setVisibility(rangeMode ? View.GONE : View.VISIBLE);
        pickButton.setText(rangeMode ? "选择范围" : "选择日期");
    }

    private void changeSingleDay(int delta) {
        if (rangeMode) return;
        startDay = DateRanges.addDays(startDay, delta);
        endDay = startDay;
        updateModeUi();
        loadRange();
    }

    private void loadRange() {
        final int generation = ++loadGeneration;
        progress.setVisibility(View.VISIBLE);
        stateView.setVisibility(View.VISIBLE);
        stateView.setText("正在加载…");
        scrollView.setVisibility(View.GONE);
        analysisCard.setVisibility(View.GONE);
        final long requestStart = startDay;
        final long requestEnd = endDay;
        repository.loadRangeReview(requestStart, requestEnd,
                new HealthRepository.Callback<DayReviewData>() {
                    @Override
                    public void onSuccess(DayReviewData value) {
                        if (generation != loadGeneration || isFinishing()) return;
                        if (value == null || value.getMeasurements().isEmpty()) {
                            showEmpty();
                        } else {
                            analyzeInBackground(generation, requestStart, requestEnd, value);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (generation != loadGeneration || isFinishing()) return;
                        logger.error("Trend", "load trend data failed", error);
                        showError("趋势数据加载失败：" + describe(error));
                    }
                });
    }

    private void analyzeInBackground(final int generation, final long requestStart,
                                     final long requestEnd, final DayReviewData value) {
        analysisExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    AppConfig config = ConfigManager.getInstance(getApplicationContext()).getConfig();
                    RangeReportAssembler assembler = new RangeReportAssembler();
                    ReportAssemblyResult result = assembler.assemble(new RangeReportInput(
                            requestStart, requestEnd, value.getMeasurements(), value.getAlarms(),
                            Collections.<WaveformSummary>emptyList(), config,
                            System.currentTimeMillis()));
                    final ReportData report = result.isSuccess() ? result.getReport() : null;
                    final String error = result.isSuccess() ? null : result.getMessage();
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (generation != loadGeneration || isFinishing()) return;
                            if (report == null) {
                                logger.error("Trend", "trend analysis assembly failed",
                                        new IllegalArgumentException(String.valueOf(error)));
                                showError("趋势分析失败：" + error);
                            } else {
                                renderReport(report);
                            }
                        }
                    });
                } catch (RuntimeException error) {
                    final String detail = describe(error);
                    logger.error("Trend", "trend analysis failed", error);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (generation != loadGeneration || isFinishing()) return;
                            showError("趋势分析异常：" + detail);
                        }
                    });
                }
            }
        });
    }

    private void renderReport(ReportData report) {
        progress.setVisibility(View.GONE);
        stateView.setVisibility(View.GONE);
        scrollView.setVisibility(View.VISIBLE);
        simulationNotice.setVisibility(report.isSimulatedData() ? View.VISIBLE : View.GONE);
        if (report.isRangeReport()) {
            chartView.setRangeMeasurements(report.getMeasurements(),
                    report.getDayStartMillis(), report.getEndDayStartMillis());
            populateAnalysis(report);
            analysisCard.setVisibility(View.VISIBLE);
        } else {
            chartView.setMeasurements(report.getMeasurements());
            analysisCard.setVisibility(View.GONE);
        }
        scrollView.scrollTo(0, 0);
    }

    private void populateAnalysis(ReportData report) {
        HealthStats s = report.getStats();
        HealthAssessment a = report.getAssessment();
        metricsView.setText(
                "测量次数：" + s.getMeasurementCount() + " 次    有效血压："
                        + s.getValidBloodPressureCount() + " 次\n"
                        + "收缩压：平均 " + oneDecimal(s.getAverageSystolic())
                        + " / 最高 " + integer(s.getMaxSystolic())
                        + " / 最低 " + integer(s.getMinSystolic()) + " mmHg\n"
                        + "舒张压：平均 " + oneDecimal(s.getAverageDiastolic())
                        + " / 最高 " + integer(s.getMaxDiastolic())
                        + " / 最低 " + integer(s.getMinDiastolic()) + " mmHg\n"
                        + "平均脉率：" + oneDecimal(s.getAveragePulseRate())
                        + " 次/分    平均体温：" + oneDecimal(s.getAverageTemperatureC()) + " °C\n"
                        + "报警次数：" + s.getAbnormalEventCount()
                        + " 次（报警条目）    异常次数：" + s.getAbnormalMeasurementCount()
                        + " 次（有报警的测量条数）");
        if (report.isSimulatedData()) {
            assessmentView.setText("模拟演示数据，不进行健康评估，不提供医疗建议。");
            assessmentView.setTextColor(getResources().getColor(R.color.ui_warning_text));
            return;
        }
        assessmentView.setText("评估分档：" + a.getLevel().getLabel() + "\n"
                + a.getConclusion() + "\n建议：" + a.getAdvice());
        int colorRes;
        if (a.getLevel() == HealthAssessment.Level.NORMAL) {
            colorRes = R.color.ui_success;
        } else if (a.getLevel() == HealthAssessment.Level.RETEST) {
            colorRes = R.color.ui_error;
        } else {
            colorRes = R.color.ui_warning_text;
        }
        assessmentView.setTextColor(getResources().getColor(colorRes));
    }

    private void showEmpty() {
        progress.setVisibility(View.GONE);
        scrollView.setVisibility(View.GONE);
        analysisCard.setVisibility(View.GONE);
        stateView.setVisibility(View.VISIBLE);
        stateView.setText(rangeMode
                ? "该日期范围内没有测量记录。\n可以选择其他日期范围，或先完成一次血压测量。"
                : "所选日期没有测量记录。\n可以选择其他日期，或先完成一次血压测量。");
    }

    private void showError(String message) {
        progress.setVisibility(View.GONE);
        scrollView.setVisibility(View.GONE);
        analysisCard.setVisibility(View.GONE);
        stateView.setVisibility(View.VISIBLE);
        stateView.setText(message + "\n\n点击此处重试。");
    }

    private void showDatePicker() {
        if (rangeMode) {
            CalendarDatePicker.showRange(this, startDay, endDay,
                    "选择开始日期", "选择结束日期",
                    new CalendarDatePicker.OnRangePickedListener() {
                        @Override
                        public void onRangePicked(long startDayMillis, long endDayMillis) {
                            startDay = startDayMillis;
                            endDay = endDayMillis;
                            updateModeUi();
                            loadRange();
                        }
                    });
            return;
        }
        CalendarDatePicker.show(this, startDay, "选择趋势日期",
                new DatePickerDialog.OnDateSetListener() {
                    @Override
                    public void onDateSet(android.widget.DatePicker view, int year,
                                          int monthOfYear, int dayOfMonth) {
                        startDay = DateRanges.fromPickerDate(year, monthOfYear, dayOfMonth);
                        endDay = startDay;
                        updateModeUi();
                        loadRange();
                    }
                });
    }

    @Override
    protected void onDestroy() {
        analysisExecutor.shutdownNow();
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private static String oneDecimal(Double value) {
        return value == null ? "--" : String.format(Locale.US, "%.1f", value);
    }

    private static String integer(Integer value) {
        return value == null ? "--" : String.valueOf(value);
    }

    private static String describe(Throwable error) {
        if (error == null) return "未知错误";
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }
}
