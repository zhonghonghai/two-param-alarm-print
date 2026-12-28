package com.leyutek.nibpmonitor.report;

import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * PrintDocumentAdapter that streams the already-generated report PDF bytes to
 * the Android print framework. Page count comes from PdfRenderer in the
 * preview screen, so attributes and the actual PDF agree.
 */
public final class ReportPrintDocumentAdapter extends PrintDocumentAdapter {
    private final File pdfFile;
    private final int pageCount;
    private final String jobName;

    public ReportPrintDocumentAdapter(File pdfFile, int pageCount, String jobName) {
        if (pdfFile == null) throw new IllegalArgumentException("pdfFile == null");
        if (pageCount <= 0) throw new IllegalArgumentException("pageCount must be > 0");
        this.pdfFile = pdfFile;
        this.pageCount = pageCount;
        this.jobName = jobName == null || jobName.length() == 0 ? "NIBP daily report" : jobName;
    }

    @Override
    public void onLayout(PrintAttributes oldAttributes, PrintAttributes newAttributes,
                         CancellationSignal cancellationSignal, LayoutResultCallback callback,
                         Bundle extras) {
        if (cancellationSignal != null && cancellationSignal.isCanceled()) {
            callback.onLayoutCancelled();
            return;
        }
        PrintDocumentInfo info = new PrintDocumentInfo.Builder(jobName + ".pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(pageCount)
                .build();
        callback.onLayoutFinished(info, oldAttributes == null
                || !newAttributes.equals(oldAttributes));
    }

    @Override
    public void onWrite(PageRange[] pages, ParcelFileDescriptor destination,
                        CancellationSignal cancellationSignal, WriteResultCallback callback) {
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(pdfFile);
            out = new FileOutputStream(destination.getFileDescriptor());
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) > 0) {
                if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                    callback.onWriteCancelled();
                    return;
                }
                out.write(buffer, 0, count);
            }
            out.flush();
            callback.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
        } catch (IOException error) {
            callback.onWriteFailed(error.getMessage() == null
                    ? "PDF 写入打印服务失败" : error.getMessage());
        } finally {
            closeQuietly(out);
            closeQuietly(in);
        }
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (IOException ignored) {
            // The print callback above already reports the primary I/O result.
        }
    }
}
