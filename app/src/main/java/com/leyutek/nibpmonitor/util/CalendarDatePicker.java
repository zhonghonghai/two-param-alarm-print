package com.leyutek.nibpmonitor.util;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.DatePicker;
import android.widget.TextView;

import com.leyutek.nibpmonitor.R;

import java.util.Calendar;

/**
 * Shows the app's date dialogs in calendar-grid mode instead of the
 * spinner/wheel mode. Used by history-range and trend date pickers so
 * selecting a day is a single calendar tap.
 *
 * <p>A standalone XML-inflated DatePicker with datePickerMode="calendar" is
 * used instead of DatePickerDialog because the latter keeps its spinner
 * section visible on some Android versions when only setCalendarViewShown is
 * available in the public SDK.
 */
public final class CalendarDatePicker {
    public interface OnRangePickedListener {
        void onRangePicked(long startDayMillis, long endDayMillis);
    }

    private CalendarDatePicker() {
    }

    public static AlertDialog show(Activity activity, long initialDayMillis,
                                   String title,
                                   final DatePickerDialog.OnDateSetListener listener) {
        if (activity == null) throw new IllegalArgumentException("activity == null");
        if (listener == null) throw new IllegalArgumentException("listener == null");
        Calendar initial = Calendar.getInstance();
        initial.setTimeInMillis(initialDayMillis > 0L
                ? initialDayMillis : System.currentTimeMillis());
        View content = LayoutInflater.from(activity)
                .inflate(R.layout.dialog_calendar_date_picker, null, false);
        ((TextView) content.findViewById(R.id.tv_calendar_picker_title)).setText(title);
        final DatePicker picker = (DatePicker) content.findViewById(R.id.date_picker_calendar);
        picker.updateDate(initial.get(Calendar.YEAR), initial.get(Calendar.MONTH),
                initial.get(Calendar.DAY_OF_MONTH));
        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(content)
                .create();
        Button cancel = (Button) content.findViewById(R.id.btn_calendar_picker_cancel);
        Button ok = (Button) content.findViewById(R.id.btn_calendar_picker_ok);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listener.onDateSet(picker, picker.getYear(), picker.getMonth(),
                        picker.getDayOfMonth());
                dialog.dismiss();
            }
        });
        dialog.show();
        return dialog;
    }

    /**
     * Shows the start calendar, then the end calendar. If the chosen end is
     * earlier than the chosen start the two dates are swapped before the
     * callback, so the range is always an inclusive [start, end] pair.
     */
    public static void showRange(final Activity activity, long initialStartDayMillis,
                                 long initialEndDayMillis, final String startTitle,
                                 final String endTitle,
                                 final OnRangePickedListener listener) {
        if (activity == null) throw new IllegalArgumentException("activity == null");
        if (listener == null) throw new IllegalArgumentException("listener == null");
        final long initialStart = DateRanges.startOfDay(initialStartDayMillis > 0L
                ? initialStartDayMillis : System.currentTimeMillis());
        long rawEnd = initialEndDayMillis > 0L
                ? DateRanges.startOfDay(initialEndDayMillis) : initialStart;
        final long initialEnd = Math.max(initialStart, rawEnd);
        show(activity, initialStart, startTitle, new DatePickerDialog.OnDateSetListener() {
            @Override
            public void onDateSet(DatePicker view, int year, int monthOfYear, int dayOfMonth) {
                final long start = DateRanges.fromPickerDate(year, monthOfYear, dayOfMonth);
                final long endInitial = Math.max(start, initialEnd);
                activity.getWindow().getDecorView().post(new Runnable() {
                    @Override
                    public void run() {
                        show(activity, endInitial, endTitle,
                                new DatePickerDialog.OnDateSetListener() {
                                    @Override
                                    public void onDateSet(DatePicker view, int year,
                                                          int monthOfYear, int dayOfMonth) {
                                        long end = DateRanges.fromPickerDate(
                                                year, monthOfYear, dayOfMonth);
                                        long actualStart = Math.min(start, end);
                                        long actualEnd = Math.max(start, end);
                                        listener.onRangePicked(actualStart, actualEnd);
                                    }
                                });
                    }
                });
            }
        });
    }
}
