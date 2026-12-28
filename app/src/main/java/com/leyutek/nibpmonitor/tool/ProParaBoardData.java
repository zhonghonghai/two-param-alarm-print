package com.leyutek.nibpmonitor.tool;

/**
 * @author SZLY(COPYRIGHT 2018 - 2020 SZLY. All rights reserved.)
 * @abstract 处理接收解包后的数据
 * @version V1.0.0
 * @date 2020/09/01
 */
public class ProParaBoardData extends PackUnpack{

    private static final float TEMP_MAX = 500;
    private static final float TEMP_MIN = 0;

    /**
     * 体温参数 两个通道的体温值和导联状态
     */
    private float mTemp1;
    private float mTemp2;
    private boolean mTemp1Lead;
    private boolean mTemp2Lead;

    /**
     * 分工 A（新增只读序号，请 C 审）：体温数据包序号。每处理一帧新的体温解包数据加 1，
     * 供实时观察/报警识别“新的测量事件”，避免把每 1 s 的缓存轮询重复当成新一次测量。
     * 只增加只读序号，不改动原有解包值、导联判定或协议逻辑；proTempData 同步化保证
     * 读取“序号 + T1/T2 + 导联”时不会跨帧拼接。
     */
    private volatile long mTempDataSequence;

    /**
     * 血压参数 袖带压、收缩压、舒张压、平均圧和脉率
     */
    private int mNIBPCuffPres;
    private int mNIBPSysPres;
    private int mNIBPDiaPres;
    private int mNIBPMapPres;
    private int mNIBPPulseRate;

    /**
     * 血压测量结束标志位
     */
    private boolean mNIBPEnd;

    /**
     * @method 类的构造函数，初始化该模块
     */
    public ProParaBoardData() {
        //体温参数初始化
        mTemp1 = 0;
        mTemp2 = 0;
        mTemp1Lead = false;
        mTemp2Lead = false;

        //血压参数初始化
        mNIBPCuffPres = 0;
        mNIBPSysPres = 0;
        mNIBPDiaPres = 0;
        mNIBPMapPres = 0;
        mNIBPPulseRate = 0;
        mNIBPEnd = false;
    }

    /**
     * @method 获取体温通道1导联信息
     * @return mTemp1Lead 体温通道1导联信息
     */
    public boolean getTemp1Lead() {
        return (mTemp1Lead);
    }

    /**
     * @method 获取体温通道2导联信息
     * @return mTemp2Lead 体温通道2导联信息
     */
    public boolean getTemp2Lead() {
        return (mTemp2Lead);
    }

    /**
     * @method 获取体温通道1温度值
     * @return mTemp1 体温通道1温度值
     */
    public float getTemp1() {
        return (mTemp1);
    }

    /**
     * @method 获取体温通道2温度值
     * @return mTemp2 体温通道2温度值
     */
    public float getTemp2() {
        return (mTemp2);
    }

    /**
     * 分工 A：获取体温数据包序号（每收到一帧体温数据 +1）。
     * 与 getTemp1/getTemp2/getTemp1Lead/getTemp2Lead 属于同一份体温数据模型。
     */
    public long getTempDataSequence() {
        return mTempDataSequence;
    }

    /**
     * @method 获取袖带压
     * @return 袖带压
     */
    public int getNIBPCuffPres() {
        return (mNIBPCuffPres);
    }

    /**
     * @method 获取收缩压
     * @return 收缩压
     */
    public int getNIBPSysPres() {
        return (mNIBPSysPres);
    }

    /**
     * @method 获取舒张压
     * @return 舒张压
     */
    public int getNIBPDiaPres() {
        return (mNIBPDiaPres);
    }

    /**
     * @method 获取平均压
     * @return 平均圧
     */
    public int getNIBPMapPres() {
        return (mNIBPMapPres);
    }

    /**
     * @method 获取脉率
     * @return 脉率
     */
    public int getNIBPPulseRate() {
        return (mNIBPPulseRate);
    }

    /**
     * @method 获取血压测量结束标志位
     * @return 血压测量结束标志位
     */
    public boolean isNIBPEnd() {
        return mNIBPEnd;
    }

    /**
     * @method 设置血压测量标志位
     * @param isNIBPEnd 结束测量标志位
     */
    public void setIsNIBPEnd(boolean isNIBPEnd) {
        this.mNIBPEnd = isNIBPEnd;
    }
    /**
     * @method 体温数据处理
     * @param unpacked 已解包的体温数据包
     */
    private synchronized void proTempData(int[] unpacked) {
        int data;
        data = unpacked[2];

        mTemp1Lead = (data & 0x01) != 1;

        mTemp2Lead = ((data >> 1) & 0x01) != 1;

        data = (unpacked[3] << 8) | unpacked[4];
        mTemp1 = (float) (data / 10.0);

        if (mTemp1 < TEMP_MIN) {
            mTemp1 = TEMP_MIN;
        }
        if (mTemp1 > TEMP_MAX) {
            mTemp1 = TEMP_MAX;
        }

        data = (unpacked[5] << 8) | unpacked[6];
        mTemp2 = (float) (data / 10.0);

        if (mTemp2 < TEMP_MIN) {
            mTemp2 = TEMP_MIN;
        }
        if (mTemp2 > TEMP_MAX) {
            mTemp2 = TEMP_MAX;
        }
        // 分工 A：一帧新的体温解包数据完成，递增序号。
        mTempDataSequence++;
    }

    /**
     * @method 根据体温二级ID处理体温数据
     * @param unpacked 已解包的体温数据包
     */
    private void proTempPara(int[] unpacked) {
        if (unpacked[1] == DAT_TEMP_DATA) {
            proTempData(unpacked);
        }
    }

    /**
     * @method 处理袖带圧数据包
     * @param unpacked 已解包的袖带压数据包
     */
    private void proNIBPCuffPres(int[] unpacked) {
        mNIBPCuffPres = (unpacked[2] << 8) | unpacked[3];
    }

    /**
     * @method 处理血压测量结束标志位
     * @param unpacked 血压测量结束包
     */
    private void proNIBPEnd(int[] unpacked) {
        int data;
        data = unpacked[3];

        if (data != 0) {
            mNIBPEnd = true;
        }
    }

    /**
     * @method 处理无创血压测量结果1包
     * @param unpacked 无创血压测量结果1包
     */
    private void proNIBPRslt1(int[] unpacked) {
        mNIBPSysPres = (unpacked[2] << 8) | unpacked[3];
        mNIBPDiaPres = (unpacked[4] << 8) | unpacked[5];
        mNIBPMapPres = (unpacked[6] << 8) | unpacked[7];
    }

    /**
     * @method 处理无创血压测量结果2包
     * @param unpacked 无创血压测量结果2包
     */
    private void proNIBPRslt2(int[] unpacked) {
        mNIBPPulseRate = (unpacked[2] << 8) | unpacked[3];
        mNIBPEnd = true;
    }

    /**
     * @method 根据血压二级ID处理血压数据
     * @param unpacked 已解包的血压数据包
     */
    private void proNIBPPara(int[] unpacked) {
        switch (unpacked[1]) {
            case DAT_NIBP_CUFPRE:
                proNIBPCuffPres(unpacked);
                break;
            case DAT_NIBP_END:
                proNIBPEnd(unpacked);
                break;
            case DAT_NIBP_RSLT1:
                proNIBPRslt1(unpacked);
                break;
            case DAT_NIBP_RSLT2:
                proNIBPRslt2(unpacked);
                break;
            default:
                break;
        }
    }

    /**
     * @method 根据模块ID分别处理数据包
     * @param unpacked 已解包的数据包
     */
    public void proAllPara(int[] unpacked) {
        int recModID = unpacked[0];

        switch (recModID) {
            case MODULE_TEMP:
                proTempData(unpacked);
                break;
            case MODULE_NIBP:
                proNIBPPara(unpacked);
                break;
            default:
                break;
        }
    }
}
