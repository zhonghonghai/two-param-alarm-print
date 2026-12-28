package com.leyutek.nibpmonitor.a.calc;

/**
 * 分工 A：显示 / 统计使用的 MAP 选定值及其来源。
 *
 * <p>设备结果包直接给出有效值时优先用设备值（DEVICE）；设备未给出或无效时回退到
 * 公式估算值（ESTIMATED）。两种来源都保留，避免把估算值冒充设备原值。</p>
 */
public final class MapValue {

    public enum Source {
        DEVICE,
        ESTIMATED
    }

    public final int valueMmHg;
    public final Source source;

    public MapValue(int valueMmHg, Source source) {
        this.valueMmHg = valueMmHg;
        this.source = source;
    }

    public boolean isFromDevice() {
        return source == Source.DEVICE;
    }

    @Override
    public String toString() {
        return "MapValue{" + valueMmHg + " mmHg, " + source + '}';
    }
}
