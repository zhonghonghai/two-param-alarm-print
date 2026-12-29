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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.ScaleGestureDetector;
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
 * views). Pinch gestures scale a temporary preview around their focal point
 * and commit to a fresh vector render when the gesture ends; single-finger
 * scrolling and toolbar buttons remain unchanged. Export copies to a unique
 * final PDF, and Print streams that PDF via PrintManager + PrintDocumentAdapter.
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

    /** Pinch state: a lightweight preview transform followed by one vector re-render. */
    private ScaleGestureDetector scaleDetector;
    private boolean previewGestureStarted;
    private boolean pinchCaptureActive;
    private boolean pinchScalingActive;
    private float pinchRenderedZoom = 1f;
    private float pinchLogicalZoom = 1f;
    private int pinchRenderedWidth;
    private int pinchRenderedHeight;
    private float pinchAnchorFractionX = 0.5f;
    private float pinchAnchorFractionY = 0.5f;
    private float pinchFocusViewportX;
    private float pinchFocusViewportY;
    private int pinchImageTopContent;

    /** Scroll offset to apply after the resized preview/final bitmap has been laid out. */
    private boolean pendingScrollApply;
    private int pendingScrollImageWidth;
    private int pendingScrollImageHeight;
    private int pendingScrollX;
    private int pendingScrollY;
    private ViewTreeObserver.OnPreDrawListener pendingScrollListener;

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
        // The page bounds are managed explicitly at each zoom/preview step, so
        // a preview scale can stretch the existing bitmap without re-decoding PDF.
        pageImage.setAdjustViewBounds(false);
        pageImage.setScaleType(ImageView.ScaleType.FIT_XY);
        scaleDetector = new ScaleGestureDetector(this, new PreviewScaleListener());
        scaleDetector.setQuickScaleEnabled(false);
        scaleDetector.setStylusScaleEnabled(false);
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

    /**
     * Feeds pinch events to ScaleGestureDetector before the child scroll views
     * see them. A stream that starts inside the preview is captured as soon as
     * a second pointer arrives: children get ACTION_CANCEL and the rest of the
     * multi-touch stream is consumed here. Pure single-finger streams are
     * forwarded unchanged, so scrolling and toolbar clicks keep their behavior.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (scaleDetector == null || !isPreviewGestureReady()) {
            return super.dispatchTouchEvent(ev);
        }
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            previewGestureStarted = isInsidePreview(ev.getX(), ev.getY());
            pinchCaptureActive = false;
        }
        if (!previewGestureStarted) {
            return super.dispatchTouchEvent(ev);
        }
        if (!pinchCaptureActive && ev.getPointerCount() >= 2) {
            pinchCaptureActive = true;
            // Belt and braces: stop parents intercepting, then cancel the
            // existing single-finger scroll stream of the child scroll views.
            verticalScroll.requestDisallowInterceptTouchEvent(true);
            horizontalScroll.requestDisallowInterceptTouchEvent(true);
            cancelChildTouchStream(ev);
        }
        feedScaleDetector(ev);
        if (action == MotionEvent.ACTION_CANCEL) {
            finishPinchScalingIfNeeded();
        }
        if (pinchCaptureActive) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                finishPinchCapture();
            }
            return true;
        }
        boolean handled = super.dispatchTouchEvent(ev);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            previewGestureStarted = false;
        }
        return handled;
    }

    private boolean isPreviewGestureReady() {
        return !loading && pdfRenderer != null && pageBitmap != null
                && !pageBitmap.isRecycled() && verticalScroll != null
                && verticalScroll.getVisibility() == View.VISIBLE
                && pageImage.getWidth() > 0 && pageImage.getHeight() > 0;
    }

    private boolean isInsidePreview(float windowX, float windowY) {
        int[] location = new int[2];
        verticalScroll.getLocationInWindow(location);
        return windowX >= location[0] && windowX < location[0] + verticalScroll.getWidth()
                && windowY >= location[1] && windowY < location[1] + verticalScroll.getHeight();
    }

    /** Convert window event coordinates to verticalScroll-local coordinates for focal math. */
    private void feedScaleDetector(MotionEvent ev) {
        int[] location = new int[2];
        verticalScroll.getLocationInWindow(location);
        MotionEvent localEvent = MotionEvent.obtain(ev);
        localEvent.offsetLocation(-location[0], -location[1]);
        scaleDetector.onTouchEvent(localEvent);
        localEvent.recycle();
    }

    /** Cancels the already-running single-finger scroll when pinch capture starts. */
    private void cancelChildTouchStream(MotionEvent ev) {
        MotionEvent cancel = MotionEvent.obtain(ev);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
    }

    private void finishPinchCapture() {
        // Defensive: normally onScaleEnd already committed the final zoom.
        if (pinchScalingActive) finishPinchScalingIfNeeded();
        pinchCaptureActive = false;
        previewGestureStarted = false;
        if (verticalScroll != null) verticalScroll.requestDisallowInterceptTouchEvent(false);
        if (horizontalScroll != null) horizontalScroll.requestDisallowInterceptTouchEvent(false);
    }

    private final class PreviewScaleListener
            extends ScaleGestureDetector.SimpleOnScaleGestureListener {
        @Override
        public boolean onScaleBegin(ScaleGestureDetector detector) {
            if (!isPreviewGestureReady() || pageBitmap == null) return false;
            pinchScalingActive = true;
            pinchRenderedZoom = zoom;
            pinchLogicalZoom = zoom;
            pinchRenderedWidth = pageImage.getWidth();
            pinchRenderedHeight = pageImage.getHeight();
            if (pinchRenderedWidth <= 0 || pinchRenderedHeight <= 0) {
                pinchScalingActive = false;
                return false;
            }
            pinchImageTopContent = horizontalScroll.getTop() + pageImage.getTop();
            pinchFocusViewportX = detector.getFocusX() - horizontalScroll.getLeft();
            pinchFocusViewportY = detector.getFocusY();
            float imageLocalX = horizontalScroll.getScrollX()
                    + pinchFocusViewportX - pageImage.getLeft();
            float imageLocalY = verticalScroll.getScrollY()
                    + pinchFocusViewportY - pinchImageTopContent;
            pinchAnchorFractionX = imageLocalX >= 0f && imageLocalX <= pinchRenderedWidth
                    ? imageLocalX / pinchRenderedWidth : 0.5f;
            pinchAnchorFractionY = imageLocalY >= 0f && imageLocalY <= pinchRenderedHeight
                    ? imageLocalY / pinchRenderedHeight : 0.5f;
            return true;
        }

        @Override
        public boolean onScale(ScaleGestureDetector detector) {
            if (!pinchScalingActive || pdfRenderer == null || pageBitmap == null) return false;
            float targetZoom = clampZoom(pinchLogicalZoom * detector.getScaleFactor());
            if (Math.abs(targetZoom - pinchLogicalZoom) < 0.00001f) return true;
            pinchLogicalZoom = targetZoom;
            zoom = targetZoom;
            float previewScale = targetZoom / pinchRenderedZoom;
            int width = Math.max(1, Math.round(pinchRenderedWidth * previewScale));
            int height = Math.max(1, Math.round(pinchRenderedHeight * previewScale));
            applyPreviewSize(width, height);
            updateControls();
            return true;
        }

        @Override
        public void onScaleEnd(ScaleGestureDetector detector) {
            finishPinchScalingIfNeeded();
        }
    }

    private static float clampZoom(float value) {
        return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, value));
    }

    /** Resizes the existing bitmap view (no new bitmap) around the pinch focal point. */
    private void applyPreviewSize(int newWidth, int newHeight) {
        int maxX = Math.max(0, newWidth - horizontalScroll.getWidth());
        int targetX = Math.round(pinchAnchorFractionX * newWidth
                + pageImage.getLeft() - pinchFocusViewportX);
        targetX = Math.max(0, Math.min(maxX, targetX));
        int maxY = Math.max(0, pinchImageTopContent + newHeight
                + verticalScroll.getPaddingBottom() - verticalScroll.getHeight());
        int targetY = Math.round(pinchImageTopContent
                + pinchAnchorFractionY * newHeight - pinchFocusViewportY);
        targetY = Math.max(0, Math.min(maxY, targetY));
        ViewGroup.LayoutParams params = pageImage.getLayoutParams();
        if (params.width != newWidth || params.height != newHeight) {
            params.width = newWidth;
            params.height = newHeight;
            pageImage.setLayoutParams(params);
        }
        scheduleScrollAfterLayout(newWidth, newHeight, targetX, targetY);
    }

    /**
     * Re-renders once the pinch ends. While fingers are moving only the view
     * bounds change; the final crisp bitmap comes from PdfRenderer at this
     * exact zoom, and the old bitmap is recycled in renderCurrentPage().
     */
    private void finishPinchScalingIfNeeded() {
        if (!pinchScalingActive) return;
        pinchScalingActive = false;
        if (pdfRenderer != null && pageBitmap != null) {
            renderCurrentPage(true);
        }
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
        renderCurrentPage(false);
    }

    private void renderCurrentPage(boolean preservePinchFocus) {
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
            ViewGroup.LayoutParams params = pageImage.getLayoutParams();
            params.width = bitmapWidth;
            params.height = bitmapHeight;
            pageImage.setLayoutParams(params);
            if (old != null && !old.isRecycled()) old.recycle();
            if (preservePinchFocus) {
                int maxX = Math.max(0, bitmapWidth - horizontalScroll.getWidth());
                int targetX = Math.round(pinchAnchorFractionX * bitmapWidth
                        + pageImage.getLeft() - pinchFocusViewportX);
                targetX = Math.max(0, Math.min(maxX, targetX));
                int maxY = Math.max(0, pinchImageTopContent + bitmapHeight
                        + verticalScroll.getPaddingBottom() - verticalScroll.getHeight());
                int targetY = Math.round(pinchImageTopContent
                        + pinchAnchorFractionY * bitmapHeight - pinchFocusViewportY);
                targetY = Math.max(0, Math.min(maxY, targetY));
                scheduleScrollAfterLayout(bitmapWidth, bitmapHeight, targetX, targetY);
            } else {
                cancelPendingScrollAfterLayout();
                verticalScroll.scrollTo(0, 0);
                horizontalScroll.scrollTo(0, 0);
            }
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

    /**
     * Applies a focal scroll offset on the first pre-draw after the page view
     * has been measured at the requested width/height. ScrollTo before layout
     * would be clamped by the old bounds, causing the focal point to jump.
     */
    private void scheduleScrollAfterLayout(final int imageWidth, final int imageHeight,
                                           int scrollX, int scrollY) {
        pendingScrollImageWidth = imageWidth;
        pendingScrollImageHeight = imageHeight;
        pendingScrollX = scrollX;
        pendingScrollY = scrollY;
        pendingScrollApply = true;
        if (pendingScrollListener != null) return;
        pendingScrollListener = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (!pendingScrollApply) {
                    removePendingScrollListener();
                    return true;
                }
                if (pageImage.getWidth() != pendingScrollImageWidth
                        || pageImage.getHeight() != pendingScrollImageHeight) {
                    return true;
                }
                horizontalScroll.scrollTo(pendingScrollX, 0);
                verticalScroll.scrollTo(0, pendingScrollY);
                pendingScrollApply = false;
                removePendingScrollListener();
                return true;
            }
        };
        pageImage.getViewTreeObserver().addOnPreDrawListener(pendingScrollListener);
    }

    private void removePendingScrollListener() {
        if (pendingScrollListener == null) return;
        ViewTreeObserver observer = pageImage.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnPreDrawListener(pendingScrollListener);
        }
        pendingScrollListener = null;
    }

    private void cancelPendingScrollAfterLayout() {
        pendingScrollApply = false;
        removePendingScrollListener();
    }

    private void goToPage(int target) {
        if (pdfRenderer == null || target < 0 || target >= pageCount || target == pageIndex) return;
        pageIndex = target;
        zoom = 1f;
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
        cancelPendingScrollAfterLayout();
        pinchCaptureActive = false;
        pinchScalingActive = false;
        previewGestureStarted = false;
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
