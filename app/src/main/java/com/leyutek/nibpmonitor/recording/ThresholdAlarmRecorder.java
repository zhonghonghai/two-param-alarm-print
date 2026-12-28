package com.leyutek.nibpmonitor.recording;

import com.leyutek.nibpmonitor.a.alarm.ModuleAAlarmRecorder;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;

import java.util.List;

/**
 * 分工 A 接入后的兼容入口：原占位阈值判断已替换为 A 的正式分级实现
 * {@link ModuleAAlarmRecorder}（仍遵守 {@link AlarmRecorder} 契约，不自行落库）。
 *
 * <p>保留该名称只为了兼容旧的调用/测试；正式装配（MeasurementRecorder / MockRecordGenerator）
 * 已直接使用 ModuleAAlarmRecorder。输出按 B 的 AlarmRecord 稳定类型拆分 SYS/DIA 通道与
 * T1/T2 通道，并补上脉率阈值结果。</p>
 */
public final class ThresholdAlarmRecorder implements AlarmRecorder {
    private final ModuleAAlarmRecorder delegate = new ModuleAAlarmRecorder();

    @Override
    public List<AlarmRecord> evaluate(Measurement m, AppConfig config) {
        return delegate.evaluate(m, config);
    }
}
