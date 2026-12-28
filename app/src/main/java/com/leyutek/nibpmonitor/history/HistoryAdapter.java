package com.leyutek.nibpmonitor.history;

import android.content.Context;
import android.support.v4.content.ContextCompat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import com.leyutek.nibpmonitor.R;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.DayReviewData;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Two view types: a date header and a measurement row. Measurements and groups
 * are newest first; alarm counts are joined in memory by measurement id, so
 * the list needs no per-row database query.
 */
public class HistoryAdapter extends BaseAdapter {
    public static final int TYPE_HEADER = 0;
    public static final int TYPE_RECORD = 1;
    private static final String[] WEEKDAYS = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};

    private final Context context;
    private final LayoutInflater inflater;
    private final List<Row> rows = new ArrayList<Row>();
    private long earliestDayStart = -1L;
    private long latestDayStart = -1L;

    public HistoryAdapter(Context context) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
    }

    public void setData(DayReviewData data) {
        rows.clear();
        earliestDayStart = -1L;
        latestDayStart = -1L;

        Map<Long, Integer> alarmCounts = new HashMap<Long, Integer>();
        for (AlarmRecord alarm : data.getAlarms()) {
            Long key = alarm.getMeasurementId();
            Integer old = alarmCounts.get(key);
            alarmCounts.put(key, old == null ? 1 : old + 1);
        }

        List<Measurement> sorted = new ArrayList<Measurement>(data.getMeasurements());
        Collections.sort(sorted, new Comparator<Measurement>() {
            @Override
            public int compare(Measurement left, Measurement right) {
                int byTime = Long.compare(right.getMeasuredAt(), left.getMeasuredAt());
                if (byTime != 0) return byTime;
                return Long.compare(right.getId(), left.getId());
            }
        });

        LinkedHashMap<Long, List<Measurement>> groups =
                new LinkedHashMap<Long, List<Measurement>>();
        for (Measurement measurement : sorted) {
            long day = DateRanges.startOfDay(measurement.getMeasuredAt());
            List<Measurement> group = groups.get(day);
            if (group == null) {
                group = new ArrayList<Measurement>();
                groups.put(day, group);
            }
            group.add(measurement);
        }

        for (Map.Entry<Long, List<Measurement>> entry : groups.entrySet()) {
            long day = entry.getKey();
            if (latestDayStart < 0L) latestDayStart = day;
            earliestDayStart = day;
            int groupAlarmCount = 0;
            for (Measurement measurement : entry.getValue()) {
                Integer count = alarmCounts.get(measurement.getId());
                if (count != null) groupAlarmCount += count;
            }
            rows.add(Row.header(day, DateRanges.formatDay(day) + "  " + weekday(day)
                    + "  ·  当日 " + entry.getValue().size() + " 条  ·  报警 "
                    + groupAlarmCount + " 次"));
            for (Measurement measurement : entry.getValue()) {
                Integer count = alarmCounts.get(measurement.getId());
                rows.add(Row.record(measurement, count == null ? 0 : count));
            }
        }
        notifyDataSetChanged();
    }

    public long getLatestDayStart() {
        return latestDayStart;
    }

    public long getEarliestDayStart() {
        return earliestDayStart;
    }

    @Override
    public int getCount() {
        return rows.size();
    }

    @Override
    public Row getItem(int position) {
        return rows.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).type;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Row row = rows.get(position);
        if (row.type == TYPE_HEADER) {
            TextView header;
            if (convertView == null) {
                header = (TextView) inflater.inflate(R.layout.item_history_day_header, parent, false);
            } else {
                header = (TextView) convertView;
            }
            header.setText(row.headerLabel);
            return header;
        }

        RecordHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_history_record, parent, false);
            holder = new RecordHolder();
            holder.time = (TextView) convertView.findViewById(R.id.tv_history_item_time);
            holder.simulated = (TextView) convertView.findViewById(
                    R.id.tv_history_item_simulated);
            holder.temp = (TextView) convertView.findViewById(R.id.tv_history_item_temp);
            holder.bp = (TextView) convertView.findViewById(R.id.tv_history_item_bp);
            holder.alarm = (TextView) convertView.findViewById(R.id.tv_history_item_alarm);
            convertView.setTag(holder);
        } else {
            holder = (RecordHolder) convertView.getTag();
        }

        Measurement m = row.measurement;
        holder.time.setText(DateRanges.formatTime(m.getMeasuredAt()));
        holder.simulated.setVisibility(m.isSimulated() ? View.VISIBLE : View.GONE);
        holder.temp.setText("体温  T1 " + temperature(m.getTemp1(), m.isTemp1Lead())
                + "  ·  T2 " + temperature(m.getTemp2(), m.isTemp2Lead()));
        if (m.hasNibp()) {
            holder.bp.setText("血压 " + m.getSys() + "/" + m.getDia() + " mmHg  ·  MAP "
                    + m.getMap() + "  ·  脉率 " + m.getPulseRate() + " 次/分");
        } else {
            holder.bp.setText("血压 --  ·  脉率 --  ·  本次无有效血压结果");
        }
        if (row.alarmCount > 0) {
            holder.alarm.setText("有报警 " + row.alarmCount);
            holder.alarm.setTextColor(ContextCompat.getColor(context, R.color.ui_error));
            holder.alarm.setBackgroundResource(R.drawable.ui_tag_alert);
        } else {
            holder.alarm.setText("未见报警");
            holder.alarm.setTextColor(ContextCompat.getColor(context, R.color.ui_success));
            holder.alarm.setBackgroundResource(R.drawable.ui_tag_ok);
        }
        return convertView;
    }

    private static String temperature(float value, boolean leadOn) {
        if (!leadOn) return "脱落";
        return String.format(Locale.US, "%.1f°C", value);
    }

    private static String weekday(long dayStart) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(dayStart);
        return WEEKDAYS[calendar.get(Calendar.DAY_OF_WEEK) - 1];
    }

    private static final class RecordHolder {
        TextView time;
        TextView simulated;
        TextView temp;
        TextView bp;
        TextView alarm;
    }

    /** One flattened list row: either a date header or a tappable record. */
    public static final class Row {
        public final int type;
        public final long dayStart;
        public final String headerLabel;
        public final Measurement measurement;
        public final int alarmCount;

        private Row(int type, long dayStart, String headerLabel,
                    Measurement measurement, int alarmCount) {
            this.type = type;
            this.dayStart = dayStart;
            this.headerLabel = headerLabel;
            this.measurement = measurement;
            this.alarmCount = alarmCount;
        }

        static Row header(long dayStart, String label) {
            return new Row(TYPE_HEADER, dayStart, label, null, 0);
        }

        static Row record(Measurement measurement, int alarmCount) {
            return new Row(TYPE_RECORD, DateRanges.startOfDay(measurement.getMeasuredAt()),
                    null, measurement, alarmCount);
        }
    }
}
