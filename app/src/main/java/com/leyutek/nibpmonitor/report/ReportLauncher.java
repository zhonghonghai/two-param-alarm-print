package com.leyutek.nibpmonitor.report;

import android.app.Activity;

import com.leyutek.nibpmonitor.util.DateRanges;

/** Opens the shared report preview for an explicit date range. */
public final class ReportLauncher {
    private ReportLauncher() {
    }

    public static void openPreview(Activity activity, long dayStartMillis) {
        openPreview(activity, dayStartMillis, dayStartMillis);
    }

    public static void openPreview(Activity activity, long startDayMillis,
                                   long endDayMillis) {
        if (activity == null) throw new IllegalArgumentException("activity == null");
        long start = DateRanges.startOfDay(startDayMillis);
        long end = DateRanges.startOfDay(endDayMillis);
        activity.startActivity(ReportPreviewActivity.createIntent(activity, start, end));
    }
}
