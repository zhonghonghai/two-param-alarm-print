package com.leyutek.nibpmonitor.report;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.leyutek.nibpmonitor.R;
import com.leyutek.nibpmonitor.resource.AppLogger;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.io.File;
import java.io.IOException;

/**
 * On-device PDF preview: the generated report PDF is opened with PdfRenderer
 * and each requested page is rendered to a Bitmap. Page buttons switch pages,
 * zoom re-renders the vector PDF at the requested scale (inside two scroll
 * views), export copies to a unique final PDF, and Print streams that PDF via
 * PrintManager + PrintDocumentAdapter.
 */
public class ReportPreviewActivity extends Activity {
    private static final String EXTRA_DAY_START = "day_start_millis";
    private static final String EXTRA_END_DAY_START = "end_day_start_millis";
    // 2.4x natural A4 points makes 100% readable on a landscape tablet while
    // the 150% ceiling keeps the largest ARGB bitmap at about 26 MB.
    private static final float BASE_RENDER_SCALE = 2.4f;
    private static final float MIN_ZOOM = 0.75f;
    private static final float MAX_ZOOM = 1.5f;
    private static final float ZOOM_STEP = 0.25f;

    private ReportCoordinator coordinator;
    private AppLogger logger;
    private long dayStart;
    private long endDayStart;
    private int generation;
    private boolean loading;
    private boolean exporting;

    private File previewFile;
    private ParcelFileDescriptor pdfFd;
    private PdfRenderer pdfRenderer;
    private Bitmap pageBitmap;
    private int pageCount;
    private int pageIndex;
    private float zoom = 1f;
    private boolean simulated;

    private ScrollView verticalScroll;
    private HorizontalScrollView horizontalScroll;
    private ImageView pageImage;
    private ProgressBar progress;
    private TextView messageView;
    private TextView dateView;
    private TextView pageView;
    private TextView zoomView;
    private Button prevButton;
    private Button nextButton;
    private Button zoomOutButton;
    private Button zoomInButton;
    private Button exportButton;
    private Button printButton;

    public static Intent createIntent(Context context, long dayStartMillis) {
        return createIntent(context, dayStartMillis, dayStartMillis);
    }

    public static Intent createIntent(Context context, long startDayMillis,
                                      long endDayMillis) {
        Intent intent = new Intent(context, ReportPreviewActivity.class);
        long start = DateRanges.startOfDay(startDayMillis);
        long end = DateRanges.startOfDay(endDayMillis);
        if (end < start) {
            long swap = start;
            start = end;
            end = swap;
        }
        intent.putExtra(EXTRA_DAY_START, start);
        intent.putExtra(EXTRA_END_DAY_START, end);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_report_preview);
        coordinator = ReportCoordinator.getInstance(getApplicationContext());
        logger = AppLogger.getInstance(getApplicationContext());
        dayStart = DateRanges.startOfDay(getIntent().getLongExtra(
                EXTRA_DAY_START, System.currentTimeMillis()));
        endDayStart = DateRanges.startOfDay(getIntent().getLongExtra(
                EXTRA_END_DAY_START, dayStart));
        if (endDayStart < dayStart) {
            long swap = dayStart;
            dayStart = endDayStart;
            endDayStart = swap;
        }
        bindViews();
        updateDateLabel();
        bindActions();
        loadPreview();
    }

    private void bindViews() {
        verticalScroll = (ScrollView) findViewById(R.id.scroll_preview_v);
        horizontalScroll = (HorizontalScrollView) findViewById(R.id.scroll_preview_h);
        pageImage = (ImageView) findViewById(R.id.iv_preview_page);
        progress = (ProgressBar) findViewById(R.id.progress_preview);
        messageView = (TextView) findViewById(R.id.tv_preview_message);
        dateView = (TextView) findViewById(R.id.tv_preview_date);
        pageView = (TextView) findViewById(R.id.tv_preview_page);
        zoomView = (TextView) findViewById(R.id.tv_preview_zoom);
        prevButton = (Button) findViewById(R.id.btn_preview_prev);
        nextButton = (Button) findViewById(R.id.btn_preview_next);
        zoomOutButton = (Button) findViewById(R.id.btn_preview_zoom_out);
        zoomInButton = (Button) findViewById(R.id.btn_preview_zoom_in);
        exportButton = (Button) findViewById(R.id.btn_preview_export);
        printButton = (Button) findViewById(R.id.btn_preview_print);
    }

    private void bindActions() {
        findViewById(R.id.btn_preview_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        messageView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!loading) loadPreview();
            }
        });
        prevButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goToPage(pageIndex - 1); }
        });
        nextButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goToPage(pageIndex + 1); }
        });
        zoomOutButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeZoom(-ZOOM_STEP); }
        });
        zoomInButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeZoom(ZOOM_STEP); }
        });
        exportButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { exportPdf(); }
        });
        printButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { printPdf(); }
        });
    }

    private void loadPreview() {
        if (loading) return;
        loading = true;
        exporting = false;
        final int requestGeneration = ++generation;
        closeDocument();
        previewFile = null;
        pageCount = 0;
        pageIndex = 0;
        zoom = 1f;
        progress.setVisibility(View.VISIBLE);
        verticalScroll.setVisibility(View.GONE);
        messageView.setVisibility(View.VISIBLE);
        messageView.setText("正在组装报告并生成 PDF…");
        updateControls();

        coordinator.generatePreview(dayStart, endDayStart,
                new ReportCoordinator.PreviewCallback() {
            @Override
            public void onSuccess(ReportCoordinator.PreviewArtifact artifact) {
                if (requestGeneration != generation || isFinishing()) return;
                if (artifact == null || artifact.getFile() == null
                        || !artifact.getFile().isFile()) {
                    showError("预览文件生成结果无效，请重试。");
                    return;
                }
                if (artifact.getLogWarning() != null) {
                    Toast.makeText(ReportPreviewActivity.this,
                            "预览已生成，但日志写入失败：" + artifact.getLogWarning(),
                            Toast.LENGTH_LONG).show();
                }
                simulated = artifact.isSimulated();
                updateDateLabel();
                showPreview(artifact.getFile());
            }

            @Override
            public void onError(String message) {
                if (requestGeneration != generation || isFinishing()) return;
                showError(message == null ? "报告生成失败，请稍后重试。" : message);
            }
        });
    }

    private void showPreview(File file) {
        try {
            ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            PdfRenderer renderer;
            try {
                renderer = new PdfRenderer(fd);
            } catch (IOException error) {
                fd.close();
                throw error;
            }
            pdfFd = fd;
            pdfRenderer = renderer;
            previewFile = file;
            pageCount = renderer.getPageCount();
            if (pageCount <= 0) throw new IOException("PDF 没有页面");
            pageIndex = 0;
            zoom = 1f;
            loading = false;
            exporting = false;
            progress.setVisibility(View.GONE);
            messageView.setVisibility(View.GONE);
            verticalScroll.setVisibility(View.VISIBLE);
            renderCurrentPage();
        } catch (Exception error) {
            logger.error("ReportPreview", "open generated PDF failed", error);
            showError("打开 PDF 预览失败：" + describe(error));
        }
    }

    private void updateDateLabel() {
        String label = dayStart == endDayStart
                ? "报告日期：" + DateRanges.formatDay(dayStart)
                : "报告区间：" + DateRanges.formatRange(dayStart, endDayStart);
        if (simulated) label += "  ·  模拟演示数据（非真实测量）";
        dateView.setText(label);
    }

    private void renderCurrentPage() {
        if (pdfRenderer == null || pageCount <= 0) return;
        PdfRenderer.Page page = null;
        Exception failure = null;
        OutOfMemoryError outOfMemory = null;
        try {
            page = pdfRenderer.openPage(pageIndex);
            int bitmapWidth = Math.max(1, Math.round(page.getWidth() * BASE_RENDER_SCALE * zoom));
            int bitmapHeight = Math.max(1, Math.round(page.getHeight() * BASE_RENDER_SCALE * zoom));
            Bitmap bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            Bitmap old = pageBitmap;
            pageBitmap = bitmap;
            pageImage.setImageBitmap(bitmap);
            if (old != null && !old.isRecycled()) old.recycle();
            verticalScroll.scrollTo(0, 0);
            horizontalScroll.scrollTo(0, 0);
            updateControls();
        } catch (Exception error) {
            failure = error;
        } catch (OutOfMemoryError error) {
            outOfMemory = error;
        } finally {
            if (page != null) {
                try {
                    page.close();
                } catch (RuntimeException ignored) {
                    // Page close is best effort during teardown; the primary
                    // failure (if any) is handled after the page is closed.
                }
            }
        }
        if (failure != null) {
            logger.error("ReportPreview", "render PDF page failed", failure);
            showError("PDF 页面渲染失败：" + describe(failure));
        } else if (outOfMemory != null) {
            logger.error("ReportPreview", "render PDF page ran out of memory", outOfMemory);
            showError("PDF 页面渲染内存不足，请尝试降低缩放比例后重试。");
        }
    }

    private void goToPage(int target) {
        if (pdfRenderer == null || target < 0 || target >= pageCount || target == pageIndex) return;
        pageIndex = target;
        renderCurrentPage();
    }

    private void changeZoom(float delta) {
        if (pdfRenderer == null) return;
        float target = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom + delta));
        if (Math.abs(target - zoom) < 0.001f) return;
        zoom = target;
        renderCurrentPage();
    }

    private void updateControls() {
        boolean ready = pdfRenderer != null && previewFile != null && pageCount > 0;
        prevButton.setEnabled(ready && pageIndex > 0);
        nextButton.setEnabled(ready && pageIndex < pageCount - 1);
        zoomOutButton.setEnabled(ready && zoom > MIN_ZOOM + 0.001f);
        zoomInButton.setEnabled(ready && zoom < MAX_ZOOM - 0.001f);
        boolean canExport = ready && !exporting && !loading;
        exportButton.setEnabled(canExport);
        printButton.setEnabled(canExport);
        prevButton.setAlpha(prevButton.isEnabled() ? 1f : 0.42f);
        nextButton.setAlpha(nextButton.isEnabled() ? 1f : 0.42f);
        zoomOutButton.setAlpha(zoomOutButton.isEnabled() ? 1f : 0.42f);
        zoomInButton.setAlpha(zoomInButton.isEnabled() ? 1f : 0.42f);
        exportButton.setAlpha(canExport ? 1f : 0.55f);
        printButton.setAlpha(canExport ? 1f : 0.42f);
        pageView.setText(ready ? "第 " + (pageIndex + 1) + " / " + pageCount + " 页"
                : "第 -- / -- 页");
        zoomView.setText(Math.round(zoom * 100f) + "%");
    }

    private void exportPdf() {
        if (previewFile == null || pdfRenderer == null || exporting) return;
        exporting = true;
        updateControls();
        coordinator.exportPreview(previewFile, dayStart, endDayStart,
                new ReportCoordinator.ExportCallback() {
            @Override
            public void onSuccess(ReportCoordinator.ExportOutcome outcome) {
                if (isFinishing()) return;
                exporting = false;
                updateControls();
                String message = "保存位置：\n" + outcome.getFile().getAbsolutePath()
                        + "\n\n再次导出会自动使用新文件名，不会覆盖已有报告。";
                if (outcome.getLogWarning() != null) {
                    message += "\n\n注意：PDF 已保存，但日志写入失败：" + outcome.getLogWarning();
                }
                new AlertDialog.Builder(ReportPreviewActivity.this)
                        .setTitle("PDF 已导出")
                        .setMessage(message)
                        .setPositiveButton("知道了", null)
                        .show();
            }

            @Override
            public void onError(String message) {
                if (isFinishing()) return;
                exporting = false;
                updateControls();
                new AlertDialog.Builder(ReportPreviewActivity.this)
                        .setTitle("导出失败")
                        .setMessage(message == null ? "PDF 导出失败，请稍后重试。" : message)
                        .setPositiveButton("知道了", null)
                        .show();
            }
        });
    }

    private void printPdf() {
        if (previewFile == null || pdfRenderer == null || pageCount <= 0) return;
        try {
            PrintManager printManager = (PrintManager) getSystemService(Context.PRINT_SERVICE);
            if (printManager == null) throw new IllegalStateException("系统打印服务不可用");
            PrintAttributes attributes = new PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                    .build();
            String date = DateRanges.formatDay(dayStart);
            boolean range = dayStart != endDayStart;
            String rangeLabel = range
                    ? DateRanges.formatDay(dayStart) + "_to_" + DateRanges.formatDay(endDayStart)
                    : date;
            printManager.print((range ? "NIBP区间报告_" : "NIBP日报_") + rangeLabel,
                    new ReportPrintDocumentAdapter(previewFile, pageCount,
                            (range ? "NIBP_range_report_" : "NIBP_daily_report_")
                                    + rangeLabel),
                    attributes);
        } catch (RuntimeException error) {
            logger.error("ReportPreview", "launch system print failed", error);
            new AlertDialog.Builder(this)
                    .setTitle("无法打印")
                    .setMessage("调用系统打印服务失败：" + describe(error)
                            + "\n\n可先导出 PDF，再使用系统打印。")
                    .setPositiveButton("知道了", null)
                    .show();
        }
    }

    private void showError(String message) {
        loading = false;
        exporting = false;
        closeDocument();
        previewFile = null;
        pageCount = 0;
        pageIndex = 0;
        progress.setVisibility(View.GONE);
        verticalScroll.setVisibility(View.GONE);
        messageView.setVisibility(View.VISIBLE);
        messageView.setText(message + "\n\n点击此处重试。");
        updateControls();
    }

    private void closeDocument() {
        if (pageBitmap != null) {
            pageImage.setImageDrawable(null);
            if (!pageBitmap.isRecycled()) pageBitmap.recycle();
            pageBitmap = null;
        }
        if (pdfRenderer != null) {
            try {
                pdfRenderer.close();
            } catch (RuntimeException ignored) {
                // Closing is best effort during teardown; the file itself is untouched.
            }
            pdfRenderer = null;
        }
        if (pdfFd != null) {
            try {
                pdfFd.close();
            } catch (IOException ignored) {
                // Closing is best effort during teardown.
            }
            pdfFd = null;
        }
    }

    @Override
    protected void onDestroy() {
        closeDocument();
        super.onDestroy();
    }

    private static String describe(Throwable error) {
        if (error == null) return "未知错误";
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }
}
