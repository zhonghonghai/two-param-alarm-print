package com.leyutek.nibpmonitor.a.alarm;

/**
 * 分工 A 调用、B 实现的报警记录保存接口（B 的“数据存储与回顾模块”）。
 *
 * <p>A 在规则触发/复测提醒产生时组装 {@link AlarmEvent} 并调用本接口；
 * 数据库表设计、建表、主键、处理状态/备注字段、历史查询均由 B 负责。
 * R3 分支尚未包含 B 的正式持久化实现，因此 A 的集成演示暂配内存替身，
 * B 提供正式实现后替换即可，A 的调用点不变。</p>
 */
public interface AlarmRecordRepository {

    /**
     * 自动保存一条报警/提醒事件。
     *
     * @return B 的报警记录主键（演示替身可返回自增序号）
     */
    long save(AlarmEvent event);
}
