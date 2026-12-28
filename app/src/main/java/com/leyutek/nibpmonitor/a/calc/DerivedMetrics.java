package com.leyutek.nibpmonitor.a.calc;

/**
 * 分工 A：一次血压测量的衍生计算结果。
 */
public final class DerivedMetrics {

    /** 脉压 PP = SYS − DIA，单位 mmHg。 */
    public final int pulsePressureMmHg;

    /** 平均动脉压估算：MAP估 = DIA + 1/3 ×（SYS − DIA），单位 mmHg，未四舍五入。 */
    public final double meanArterialPressureEstimateMmHg;

    public DerivedMetrics(int pulsePressureMmHg, double meanArterialPressureEstimateMmHg) {
        this.pulsePressureMmHg = pulsePressureMmHg;
        this.meanArterialPressureEstimateMmHg = meanArterialPressureEstimateMmHg;
    }

    /** 显示 / 导出用的整数 mmHg 估算值（四舍五入到最接近整数）。 */
    public int roundedMapEstimateMmHg() {
        return (int) Math.round(meanArterialPressureEstimateMmHg);
    }

    @Override
    public String toString() {
        return "DerivedMetrics{PP=" + pulsePressureMmHg
                + " mmHg, MAP估算=" + meanArterialPressureEstimateMmHg + " mmHg}";
    }
}
