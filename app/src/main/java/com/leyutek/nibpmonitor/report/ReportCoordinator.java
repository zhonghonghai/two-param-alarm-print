package com.leyutek.nibpmonitor.report;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.leyutek.nibpmonitor.a.report.AuxiliaryHealthStatsProvider;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigManager;
import com.leyutek.nibpmonitor.data.HealthRepository;
import com.leyutek.nibpmonitor.data.ReportRawData;
import com.leyutek.nibpmonitor.resource.AppDirs;
import com.leyutek.nibpmonitor.resource.AppLogger;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Report workflow owner: DB read (HealthRepository's single DB thread) ->
 * pure assembly + background PDF render (one report worker) -> main-thread
 * callback. Directory failures, no-data, write failures and exceptions are
 * explicit results; every failure is logged and the log's own lastError is
 * folded into the message so a failed log write cannot be silent either.
 */
public final class ReportCoordinator {
    private static final long PREVIEW_MAX_AGE_MS = 24L * 60L * 60L * 1000L;
    private static volatile ReportCoordinator instance;

    public interface PreviewCallback {
        void onSuccess(PreviewArtifact artifact);
        void onError(String message);
    }

    public interface ExportCallback {
        void onSuccess(ExportOutcome outcome);
        void onError(String message);
    }

    public static final class PreviewArtifact {
        private final File file;
        private final String logWarning;
        private final boolean simulated;

        private PreviewArtifact(File file, String logWarning, boolean simulated) {
            this.file = file;
            this.logWarning = logWarning;
            this.simulated = simulated;
        }

        public File getFile() { return file; }
        public String getLogWarning() { return logWarning; }
        public boolean isSimulated() { return simulated; }
    }

    public static final class ExportOutcome {
        private final File file;
        private final String logWarning;

        private ExportOutcome(File file, String logWarning) {
            this.file = file;
            this.logWarning = logWarning;
        }

        public File getFile() { return file; }
        public String getLogWarning() { return logWarning; }
    }

    private final HealthRepository repository;
    private final ConfigManager configManager;
    private final AppDirs dirs;
    private final AppLogger logger;
    private final DailyReportAssembler dailyAssembler;
    private final RangeReportAssembler rangeAssembler;
    private final ExecutorService worker;
    private final Handler mainHandler;

    private ReportCoordinator(Context context) {
        Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        this.repository = HealthRepository.getInstance(app);
        this.configManager = ConfigManager.getInstance(app);
        this.dirs = AppDirs.from(app);
        this.logger = AppLogger.getInstance(app);
        // 分工 A 整改：报告统计唯一来源改为 A 的 AuxiliaryHealthStatsProvider（内部走 AuxiliaryCalculator.summarizeHealth）。
        HealthStatsProvider statsProvider = new AuxiliaryHealthStatsProvider();
        HealthEvaluator evaluator = new HealthEvaluator();
        this.dailyAssembler = new DailyReportAssembler(statsProvider, evaluator);
        this.rangeAssembler = new RangeReportAssembler(statsProvider, evaluator);
        this.worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "nibp-report");
                thread.setDaemon(true);
                return thread;
            }
        });
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    public static ReportCoordinator getInstance(Context context) {
        if (context == null) throw new IllegalArgumentException("context == null");
        if (instance == null) {
            synchronized (ReportCoordinator.class) {
                if (instance == null) instance = new ReportCoordinator(context);
            }
        }
        return instance;
    }

    /** Loads the selected day, assembles the report and generates a preview PDF. */
    public void generatePreview(final long dayStartMillis, final PreviewCallback callback) {
        generatePreview(dayStartMillis, dayStartMillis, callback);
    }

    /** Loads an inclusive day range and generates one single-day or multi-day PDF. */
    public void generatePreview(final long startDayInclusive, final long endDayInclusive,
                                final PreviewCallback callback) {
        if (callback == null) throw new IllegalArgumentException("callback == null");
        long start = DateRanges.startOfDay(startDayInclusive);
        long end = DateRanges.startOfDay(endDayInclusive);
        if (end < start) {
            long swap = start;
            start = end;
            end = swap;
        }
        final long startDay = start;
        final long endDay = end;
        repository.loadRangeReportRawData(startDay, endDay,
                new HealthRepository.Callback<ReportRawData>() {
            @Override
            public void onSuccess(final ReportRawData raw) {
                worker.execute(new Runnable() {
                    @Override
                    public void run() {
                        buildPreview(raw, startDay, endDay, callback);
                    }
                });
            }

            @Override
            public void onError(final Throwable error) {
                worker.execute(new Runnable() {
                    @Override
                    public void run() {
                        String logError = logErrorAndFlush("report data query failed", error);
                        deliverPreviewError(callback, withLogNote(
                                "读取报告数据失败：" + describe(error), logError));
                    }
                });
            }
        });
    }

    private void buildPreview(ReportRawData raw, long startDay, long endDay,
                              PreviewCallback callback) {
        File target = null;
        boolean range = startDay != endDay;
        try {
            AppConfig configSnapshot = configManager.getConfig();
            ReportAssemblyResult result;
            if (range) {
                result = rangeAssembler.assemble(new RangeReportInput(startDay, endDay,
                        raw.getMeasurements(), raw.getAlarms(), raw.getWaveformSummaries(),
                        configSnapshot, System.currentTimeMillis()));
            } else {
                result = dailyAssembler.assemble(new DailyReportInput(startDay,
                        raw.getMeasurements(), raw.getAlarms(), raw.getWaveformSummaries(),
                        configSnapshot, System.currentTimeMillis()));
            }
            if (result.getStatus() == ReportAssemblyResult.Status.NO_DATA) {
                String logError = logWarnAndFlush(range
                        ? "no measurements for the selected date range"
                        : "no measurements for the selected day");
                deliverPreviewError(callback, withLogNote(
                        range ? "所选日期范围内没有测量记录，无法生成报告。"
                                : "所选日期没有测量记录，无法生成日报。", logError));
                return;
            }
            if (!result.isSuccess()) {
                String logError = logErrorAndFlush("report assembly failed",
                        new IllegalArgumentException(String.valueOf(result.getMessage())));
                deliverPreviewError(callback, withLogNote(
                        "报告组装失败：" + result.getMessage(), logError));
                return;
            }
            ReportData data = result.getReport();

            if (!dirs.ensureBaseDirs()) {
                String logError = logErrorAndFlush("pdf generation failed",
                        new IOException("app-private report directories are unavailable: "
                                + dirs.getReportsDir().getAbsolutePath()));
                deliverPreviewError(callback, withLogNote(
                        "应用私有报告目录不可用，无法生成 PDF，请检查设备存储。", logError));
                return;
            }

            long now = System.currentTimeMillis();
            ReportFileStore.deleteOldPreviews(dirs.getReportsDir(), PREVIEW_MAX_AGE_MS, now);
            target = ReportFileStore.nextAvailableFile(dirs.getReportsDir(),
                    ReportFileNames.previewBase(startDay, now));
            ReportPdfGenerator.write(data, target);
            String logError = logInfoAndFlush("preview report generated for "
                    + (range ? DateRanges.formatRange(startDay, endDay)
                    : DateRanges.formatDay(startDay))
                    + " at " + target.getAbsolutePath());
            deliverPreviewSuccess(callback,
                    new PreviewArtifact(target, logError, data.isSimulatedData()));
        } catch (Exception error) {
            if (target != null && target.exists()) target.delete();
            String logError = logErrorAndFlush("pdf generation failed", error);
            deliverPreviewError(callback, withLogNote(
                    "PDF 生成失败：" + describe(error), logError));
        }
    }

    /**
     * Copies the preview PDF to a new final report_yyyy-MM-dd_HHmmss.pdf in the
     * app-private reports directory. Existing files are never overwritten.
     */
    public void exportPreview(final File previewFile, final long dayStartMillis,
                              final ExportCallback callback) {
        exportPreview(previewFile, dayStartMillis, dayStartMillis, callback);
    }

    /** Copies the preview to a unique single-day or range final report filename. */
    public void exportPreview(final File previewFile, final long startDayInclusive,
                              final long endDayInclusive, final ExportCallback callback) {
        if (callback == null) throw new IllegalArgumentException("callback == null");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                File target = null;
                try {
                    if (previewFile == null || !previewFile.isFile()) {
                        throw new IOException("预览 PDF 已不存在，请重新生成预览");
                    }
                    if (!dirs.ensureBaseDirs()) {
                        String logError = logErrorAndFlush("report export failed",
                                new IOException("app-private report directories are unavailable"));
                        deliverExportError(callback, withLogNote(
                                "应用私有报告目录不可用，无法导出 PDF，请检查设备存储。", logError));
                        return;
                    }
                    long now = System.currentTimeMillis();
                    long start = DateRanges.startOfDay(startDayInclusive);
                    long end = DateRanges.startOfDay(endDayInclusive);
                    if (end < start) {
                        long swap = start;
                        start = end;
                        end = swap;
                    }
                    String base = ReportFileNames.finalRangeBase(start, end, now);
                    target = ReportFileStore.copyToUnique(previewFile, dirs.getReportsDir(), base);
                    String logError = logInfoAndFlush(
                            (start == end ? "single-day report exported to "
                                    : "multi-day report exported to ")
                                    + target.getAbsolutePath());
                    deliverExportSuccess(callback, new ExportOutcome(target, logError));
                } catch (Exception error) {
                    String logError = logErrorAndFlush("report export failed", error);
                    deliverExportError(callback, withLogNote(
                            "PDF 导出失败：" + describe(error), logError));
                }
            }
        });
    }

    // ---- logging helpers deliberately wait for the queued logger write ----

    private String logInfoAndFlush(String message) {
        logger.info("Report", message);
        logger.readRecent(1);
        return logger.getLastError();
    }

    private String logWarnAndFlush(String message) {
        logger.warn("Report", message);
        logger.readRecent(1);
        return logger.getLastError();
    }

    private String logErrorAndFlush(String message, Throwable error) {
        logger.error("Report", message, error);
        logger.readRecent(1);
        return logger.getLastError();
    }

    private static String withLogNote(String message, String logError) {
        if (logError == null) return message;
        return message + "（日志写入失败：" + logError + "）";
    }

    private void deliverPreviewSuccess(final PreviewCallback callback,
                                       final PreviewArtifact artifact) {
        mainHandler.post(new Runnable() {
            @Override public void run() { callback.onSuccess(artifact); }
        });
    }

    private void deliverPreviewError(final PreviewCallback callback, final String message) {
        mainHandler.post(new Runnable() {
            @Override public void run() { callback.onError(message); }
        });
    }

    private void deliverExportSuccess(final ExportCallback callback,
                                      final ExportOutcome outcome) {
        mainHandler.post(new Runnable() {
            @Override public void run() { callback.onSuccess(outcome); }
        });
    }

    private void deliverExportError(final ExportCallback callback, final String message) {
        mainHandler.post(new Runnable() {
            @Override public void run() { callback.onError(message); }
        });
    }

    private static String describe(Throwable error) {
        if (error == null) return "未知错误";
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }
}
