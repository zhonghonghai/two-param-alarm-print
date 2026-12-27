package com.leyutek.nibpmonitor.a.demo;

import com.leyutek.nibpmonitor.a.alarm.AlarmEvent;
import com.leyutek.nibpmonitor.a.alarm.AlarmRecordRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 分工 A：仅供 R3 集成演示/自测使用的内存报警记录替身。
 *
 * <p>这不是 B 的正式存储：应用重启后数据丢失，也不写 SQLite/SharedPreferences。
 * B 接入正式 {@link AlarmRecordRepository} 实现后，在 MainActivity 的装配点替换即可。</p>
 */
public final class InMemoryAlarmRecordRepository implements AlarmRecordRepository {

    private final List<AlarmEvent> records = new ArrayList<AlarmEvent>();
    private long nextId = 1L;

    @Override
    public synchronized long save(AlarmEvent event) {
        long id = nextId++;
        records.add(event);
        return id;
    }

    public synchronized int size() {
        return records.size();
    }

    public synchronized List<AlarmEvent> snapshot() {
        return Collections.unmodifiableList(new ArrayList<AlarmEvent>(records));
    }
}
