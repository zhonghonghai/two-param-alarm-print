package com.leyutek.nibpmonitor.a.calc;

/**
 * 分工 A：单个指标的基础统计——有效样本数、平均值、最大值、最小值。
 * 空样本时 mean/min/max 为 NaN，用 {@link #count} 判断是否为空。
 */
public final class BasicStats {

    public final int count;
    public final double mean;
    public final double min;
    public final double max;

    private BasicStats(int count, double mean, double min, double max) {
        this.count = count;
        this.mean = mean;
        this.min = min;
        this.max = max;
    }

    public static BasicStats empty() {
        return new BasicStats(0, Double.NaN, Double.NaN, Double.NaN);
    }

    static BasicStats of(int count, double sum, double min, double max) {
        if (count == 0) {
            return empty();
        }
        return new BasicStats(count, sum / count, min, max);
    }

    public boolean isEmpty() {
        return count == 0;
    }
}
