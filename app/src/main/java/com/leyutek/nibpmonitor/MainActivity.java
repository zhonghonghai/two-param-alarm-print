package com.leyutek.nibpmonitor;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.support.v4.content.ContextCompat;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.leyutek.nibpmonitor.a.alarm.AlarmCategory;
import com.leyutek.nibpmonitor.a.alarm.AlarmEvent;
import com.leyutek.nibpmonitor.a.alarm.AlarmRecordRepository;
import com.leyutek.nibpmonitor.a.alarm.AlarmRuleEngine;
import com.leyutek.nibpmonitor.a.calc.AuxiliaryCalculator;
import com.leyutek.nibpmonitor.a.calc.DerivedMetrics;
import com.leyutek.nibpmonitor.a.calc.GradeLevel;
import com.leyutek.nibpmonitor.a.calc.GradeResult;
import com.leyutek.nibpmonitor.a.calc.MapValue;
import com.leyutek.nibpmonitor.a.demo.InMemoryAlarmRecordRepository;
import com.leyutek.nibpmonitor.a.model.NibpReading;
import com.leyutek.nibpmonitor.a.model.TemperatureReading;
import com.leyutek.nibpmonitor.a.platform.AlarmNotificationPublisher;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigActivity;
import com.leyutek.nibpmonitor.config.ConfigManager;
import com.leyutek.nibpmonitor.resource.AppLogger;
import com.leyutek.nibpmonitor.resource.PermissionHelper;
import com.leyutek.nibpmonitor.resource.PermissionKind;
import com.leyutek.nibpmonitor.tool.PackUnpack;
import com.leyutek.nibpmonitor.tool.ProParaBoardData;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * @author SZLY(COPYRIGHT 2018 - 2020 SZLY. All rights reserved.)
 * @abstract 主界面设计
 * @version V1.0.0
 * @date 2020/09/01
 */
public class MainActivity extends Activity {
    public static final String DEVICE_NAME = "device_name";
    public static final String TOAST = "toast";
    public static final int MESSAGE_DEVICE_NAME = 1;
    public static final int MESSAGE_TOAST_FAIL = 2;
    public static final int MESSAGE_TOAST_LOST = 3;
    private static final int REQUEST_CONNECT_DEVICE_SECURE = 1;
    private static final int REQUEST_ENABLE_BT = 2;
    /** 分工A：统一经 C 的 PermissionHelper 申请通知权限时使用的请求码。 */
    private static final int REQUEST_NOTIFICATION_PERMISSION = 5201;
    private static final long DEFAULT_PATIENT_ID = 1L;

    private static final String TAG = "MainActivity";
    private static final String TAG_ALARM = "A-Alarm";
    private static final boolean D = true;
    private static final int MAX_TEMP_DATA = 50;

    private Button mStartBluetoothButton;
    private Button mStartButton;
    private Button mBackButton;
    private Button mConfigButton;

    private TextView mT1ValTextView;
    private TextView mT2ValTextView;
    private TextView mT1LeadTextView;
    private TextView mT2LeadTextView;

    private TextView mNIBPPRText;
    private TextView mNIBPCPText;
    private TextView mNIBPSysPresText;
    private TextView mNIBPDiaPresText;
    private TextView mNIBPMapPresText;
    private Button mNIBPStartButton;

    // 分工A：实时判读与报警持续提示（原布局右下判读面板）
    private TextView mT1GradeTextView;
    private TextView mBpGradeTextView;
    private TextView mAlarmBannerTextView;

    /**
     * 分工A：统一从 C 的 ConfigManager 读取的不可变快照。
     * A 不再保存自己的阈值默认值；每次判定前都从 ConfigManager 取最新快照并检测变化。
     */
    private AppConfig mAppConfig;
    private AlarmRuleEngine mAlarmEngine;
    /** 接口归 A 调用，正式实现由 B 提供；R3 尚未含 B 的持久化，演示暂用内存替身。 */
    private AlarmRecordRepository mAlarmRepository;
    private AppLogger mAppLogger;

    /** 分工A：主线程复测提醒计时与报警弹窗队列。 */
    private final Handler mReminderHandler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<AlarmEvent> mAlarmDialogQueue = new ArrayDeque<AlarmEvent>();
    private AlertDialog mActiveAlarmDialog;
    private boolean mIsResumed = false;
    private boolean mNotificationFallbackToastShown = false;

    /** 最近一次显示的有效读数，仅用于配置变化后按新快照重算色标/结论。 */
    private boolean mHasTemperatureReading = false;
    private TemperatureReading mLastTemperatureReading;
    private boolean mHasNibpReading = false;
    private NibpReading mLastNibpReading;

    /** 实时页持续报警条文案（按类别保存，异常周期解除后清除）。 */
    private String mTemperatureAlarmMessage;
    private String mBloodPressureAlarmMessage;

    /** 体温包序号：轮询读到新序号才视为一次新的体温测量事件。 */
    private long mTempSequence;
    private long mLastProcessedTempSequence = -1L;

    private final Runnable mReminderTicker = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            dispatchAlarmEvents(mAlarmEngine.pollDue(now));
            scheduleNextReminder();
        }
    };

    private BluetoothService mChatService;
    private BluetoothAdapter mBluetoothAdapter;

    /**
     * 处理体温、血压、呼吸、血氧、心电的消息
     */
    private Handler mMonitorHandler;

    /**
     * 处理体温、血压、呼吸、血氧、心电数据标志位，任务标志位
     */
    private boolean mMonitorRun = false;

    /**
     * 体温数据参数
     */
    private float mTemp1Data;
    private float mTemp2Data;
    private boolean mTemp1Lead = false;
    private boolean mTemp2Lead = false;

    /**
     * 血压数据参数
     */
    private int mNIBPCuffPres;
    private int mNIBPPulseRate;
    private int mNIBPSysPres;
    private int mNIBPDiaPres;
    private int mNIBPMapPres;

    private boolean mNIBPRun = false;
    private boolean mNIBPStartMeas = false;
    private boolean mNIBPEndSts = false;

    /**
     * 血压开始测量和停止测量命令包
     */
    private byte[] mNIBPStartCmd;
    private byte[] mNIBPStopCmd;
    private PackUnpack mPackUnpack;

    /**
     * 建立线程池，核心任务7个
     */
    private ScheduledExecutorService mExecutorService = new ScheduledThreadPoolExecutor(7);

    private static Context sContext;

    private BlueToothHandler mHandler = new BlueToothHandler();

    /**
     * @method 定义一个内部静态类，继承Handler
     */
    private class BlueToothHandler extends Handler{
        @Override
        public void handleMessage(Message msg){
            switch (msg.what) {
                //连接成功，显示连接到的蓝牙设备名
                case MESSAGE_DEVICE_NAME:
                    String mConnectedDeviceName
                            = msg.getData().getString(DEVICE_NAME);
                    Toast.makeText(sContext,
                            "Connected to " + mConnectedDeviceName,
                            Toast.LENGTH_SHORT).show();
                    mStartBluetoothButton.setBackground(ContextCompat.getDrawable(MainActivity.this,R.drawable.bt_connect));
                    break;
                case MESSAGE_TOAST_FAIL:
                    //客户端连接失败
                    Toast.makeText(MainActivity.sContext,
                            msg.getData().getString(TOAST), Toast.LENGTH_SHORT)
                            .show();
                    mStartBluetoothButton.setBackground(ContextCompat.getDrawable(MainActivity.this,R.drawable.bt));
                    break;
                case MESSAGE_TOAST_LOST:
                    //连接失败或断掉信息
                    Toast.makeText(MainActivity.sContext,
                            msg.getData().getString(TOAST), Toast.LENGTH_SHORT)
                            .show();
                    mStartBluetoothButton.setBackground(ContextCompat.getDrawable(MainActivity.this,R.drawable.bt));
                    break;
                default:
                    break;
            }
        }
    }

    /**
     * @method 初始化血压启动停止测量命令包
     */
    private void initNIBPCmd(){
        int[] cmdBuffer = new int[10] ;
        cmdBuffer[0] = 0x14;
        cmdBuffer[1] = 0x80;

        try {
            mPackUnpack.packData(cmdBuffer);
            mNIBPStartCmd = new byte[cmdBuffer.length];

            for (int i = 0; i < cmdBuffer.length; i++) {
                mNIBPStartCmd[i] = (byte)cmdBuffer[i];
            }

            cmdBuffer = new int[10];
            cmdBuffer[0] = 0x14;
            cmdBuffer[1] = 0x81;

            mPackUnpack.packData(cmdBuffer);

            mNIBPStopCmd = new byte[cmdBuffer.length];

            for (int i = 0; i < cmdBuffer.length; i++) {
                mNIBPStopCmd[i] = (byte)cmdBuffer[i];
            }
        } catch (Exception e) {
            Log.e(TAG, "packSuccess: ", e);
        }
    }

    /**
     * @method onCreate方法
     * @param savedInstanceState 用户按到home键，退出了界面，使用
     * Bundle savedInstanceState就可以用户再次打开应用的时候恢复的原来的状态。
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        mStartButton = (Button) findViewById(R.id.btn_start);
        mStartBluetoothButton = (Button) findViewById(R.id.btn_start_bt);
        mBackButton = (Button) findViewById(R.id.btn_back);
        mConfigButton = (Button) findViewById(R.id.btn_open_config);
        mT1ValTextView = (TextView) findViewById(R.id.text_t1);
        mT2ValTextView = (TextView) findViewById(R.id.text_t2);
        mT1LeadTextView = (TextView) findViewById(R.id.text_temp1_lead);
        mT2LeadTextView = (TextView) findViewById(R.id.text_temp2_lead);

        mNIBPStartButton = findViewById(R.id.btn_nibp_start);
        mNIBPSysPresText = findViewById(R.id.text_sys);
        mNIBPMapPresText = findViewById(R.id.text_map);
        mNIBPDiaPresText = findViewById(R.id.text_dia);
        mNIBPCPText = findViewById( R.id.text_cp);
        mNIBPPRText = findViewById(R.id.text_nibp_pr);
        mT1GradeTextView = (TextView) findViewById(R.id.a_text_t1_grade);
        mBpGradeTextView = (TextView) findViewById(R.id.a_text_bp_grade);
        mAlarmBannerTextView = (TextView) findViewById(R.id.a_text_alarm_banner);

        sContext = getApplicationContext();

        // 分工A：配置/日志/通知权限统一入口全部使用 C 的公共能力，不自建默认阈值或权限判断。
        mAppLogger = AppLogger.getInstance(getApplicationContext());
        mAppConfig = ConfigManager.getInstance(getApplicationContext()).getConfig();
        mAlarmEngine = new AlarmRuleEngine(mAppConfig);
        mAlarmRepository = new InMemoryAlarmRecordRepository(); // B 接入正式持久化后在此替换
        AlarmNotificationPublisher.ensureChannel(getApplicationContext());
        prepareRealtimeJudgementUi();
        requestNotificationPermissionThroughHelper();

        //获取本地蓝牙设备
        mBluetoothAdapter = BluetoothAdapter.getDefaultAdapter();

        if (mBluetoothAdapter == null) {
            Toast.makeText(this, "Bluetooth is not available",
                    Toast.LENGTH_LONG).show();
            finish();
        }

        mPackUnpack = new PackUnpack();

        initNIBPCmd(); //初始化启动停止测量血压命令包
        //开启蓝牙按键的监听函数
        mStartBluetoothButton.setOnClickListener(new View.OnClickListener(){
            @Override
            public void onClick(View v) {
                Intent serverIntent = new Intent(MainActivity.this,BluetoothListActivity.class);
                startActivityForResult(serverIntent, REQUEST_CONNECT_DEVICE_SECURE);
            }
        });

        //第2轮：阈值与报警规则配置入口（由 C 提议、经用户授权接入）
        mConfigButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ConfigActivity.class));
            }
        });

        //返回按键的监听函数
        mBackButton.setOnClickListener(new View.OnClickListener(){
            @Override
            public void onClick(View v) {
                //停止解包
                mChatService.setStatus(false);
                //停止更新显示
                mMonitorRun = false;
                //关闭蓝牙服务
                if (mChatService != null) {
                    mChatService.stop();
                }
                //停止线程
                mExecutorService.shutdown();
                //退出界面
                finish();
            }
        });

        //开始按键的监听函数
        mStartButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                //任务只创建一次
                if(!mMonitorRun) {
                    mChatService.setStatus(true);
                    mMonitorRun = true;
                }
            }
        });

        //开始测量血压按键的监听函数
        mNIBPStartButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                //开始和结束测量血压参数显示为"---"
                mNIBPPRText.setText("--");
                mNIBPSysPresText.setText("--");
                mNIBPMapPresText.setText("--");
                mNIBPDiaPresText.setText("--");
                clearNibpGradeForNewMeasurement();

                //标志位为开始测量
                if(!mNIBPStartMeas) {
                    //发送血压测量命令
                    mChatService.write(mNIBPStartCmd);
                    //这个任务只开启一次
                    if(!mNIBPRun) {
                        mChatService.setStatus(true);
                        //500ms任务：获取血压信息
                        mExecutorService.scheduleAtFixedRate(new Runnable() {
                            @Override
                            public void run() {
                                mNIBPCuffPres = mChatService.proParaBoardData.getNIBPCuffPres();
                                mNIBPPulseRate = mChatService.proParaBoardData.getNIBPPulseRate();
                                mNIBPSysPres = mChatService.proParaBoardData.getNIBPSysPres();
                                mNIBPDiaPres = mChatService.proParaBoardData.getNIBPDiaPres();
                                mNIBPMapPres = mChatService.proParaBoardData.getNIBPMapPres();
                                mNIBPEndSts = mChatService.proParaBoardData.isNIBPEnd();
                                mMonitorHandler.sendEmptyMessage(2);
                            }
                        }, 0, 500, TimeUnit.MILLISECONDS);
                        mNIBPRun = true;
                    }
                    mNIBPStartMeas = true;
                } else {
                    //停止测量
                    mNIBPStartMeas = false;
                    //发送血压结束测量命令
                    mChatService.write(mNIBPStopCmd);
                }
            }
        });

        //处理实时数据消息
        mMonitorHandler = new Handler() {
            @Override
            public void handleMessage(Message msg){
                super.handleMessage(msg);
                switch (msg.what) {
                    case 1:
                        // 分工A：体温缓存每1s被轮询读取，但只有解析器收到一帧新的体温数据（序号变化）
                        // 才算一次新的测量事件，避免同一缓存被重复计入“连续N次异常”。
                        if (mTempSequence != mLastProcessedTempSequence) {
                            mLastProcessedTempSequence = mTempSequence;
                            handleNewTemperatureReading(new TemperatureReading(
                                    DEFAULT_PATIENT_ID,
                                    System.currentTimeMillis(),
                                    mTemp1Data,
                                    mTemp2Data,
                                    mTemp1Lead,
                                    mTemp2Lead));
                        }
                        break;
                    //处理血压数据
                    case 2:
                        //袖带压实时显示
                        mNIBPCPText.setText(String.valueOf(mNIBPCuffPres));
                        //当测量结束才显示收缩压和脉率等信息
                        if(mNIBPEndSts){
                            mNIBPPRText.setText(String.valueOf(mNIBPPulseRate));
                            mChatService.proParaBoardData.setIsNIBPEnd(false);
                            mNIBPStartMeas = false;
                            mNIBPEndSts = false;
                            // 分工A：测量结束标志有效且收到成套结果，才作为一次完整血压事件交判读/报警。
                            handleNewNibpReading(new NibpReading(
                                    DEFAULT_PATIENT_ID,
                                    System.currentTimeMillis(),
                                    mNIBPSysPres,
                                    mNIBPDiaPres,
                                    mNIBPMapPres,
                                    true));
                        }
                        break;
                    default:
                        break;
                }
            }
        };

        //1s更新显示
        mExecutorService.scheduleAtFixedRate(new Runnable() {
            @Override
            public void run() {
                if (mMonitorRun) {
                    // 分工A：与解析器的 synchronized(proTempData) 共用同一把锁，读取一致的
                    // “序号 + T1/T2 + 导联”快照，避免轮询跨帧拼接。
                    ProParaBoardData data = mChatService.proParaBoardData;
                    synchronized (data) {
                        mTempSequence = data.getTempDataSequence();
                        mTemp1Data = data.getTemp1();
                        mTemp2Data = data.getTemp2();
                        mTemp1Lead = data.getTemp1Lead();
                        mTemp2Lead = data.getTemp2Lead();
                    }
                    mMonitorHandler.sendEmptyMessage(1);
                }
            }
        }, 0, 1000, TimeUnit.MILLISECONDS);
    }

    // =====================================================================
    // 分工A：实时观察改造（辅助计算 → 分级色标/文字）+ 报警事件处理
    // =====================================================================

    private void prepareRealtimeJudgementUi() {
        applyGradePill(mT1GradeTextView, "T1  等待测量", null);
        applyGradePill(mBpGradeTextView, "血压  等待测量", null);
        mAlarmBannerTextView.setVisibility(View.GONE);
    }

    /**
     * 通知权限统一走 C 的 PermissionHelper：不满足才 request，回调后重新用同一入口判断。
     * 指南提示 targetSdk28 在 API33+ 真机上可能不弹框并保持未授权，因此发送通知前还会
     * 再检查 isGranted，并保留应用内弹窗 + Toast 降级提示。
     */
    private void requestNotificationPermissionThroughHelper() {
        if (PermissionHelper.isGranted(this, PermissionKind.NOTIFICATION)) {
            return;
        }
        boolean requested = PermissionHelper.request(
                this, PermissionKind.NOTIFICATION, REQUEST_NOTIFICATION_PERMISSION);
        mAppLogger.info(TAG_ALARM, "通知权限未授予，经 PermissionHelper 发起申请: requested=" + requested);
    }

    /**
     * 每一条“新的有效体温包”进入这里：先取 C 的最新配置快照，再做实时判读/报警。
     * 只有 ProParaBoardData 的体温包序号变化时才会被调用，不会按 1 s 轮询重复计数。
     */
    public void handleNewTemperatureReading(TemperatureReading reading) {
        refreshConfigIfChanged();
        mLastTemperatureReading = reading;
        mHasTemperatureReading = true;
        renderTemperature(reading);
        List<AlarmEvent> events = mAlarmEngine.onTemperatureReading(reading);
        if (!mAlarmEngine.isAlarmActive(AlarmCategory.TEMPERATURE)) {
            mTemperatureAlarmMessage = null;
        }
        dispatchAlarmEvents(events);
        refreshAlarmBanner();
        scheduleNextReminder();
    }

    /**
     * 每一条“测量结束标志有效后的完整血压结果”进入这里：判读/色标/报警。
     */
    public void handleNewNibpReading(NibpReading reading) {
        refreshConfigIfChanged();
        mLastNibpReading = reading;
        mHasNibpReading = true;
        renderBloodPressure(reading);
        List<AlarmEvent> events = mAlarmEngine.onBloodPressureReading(reading);
        if (!mAlarmEngine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE)) {
            mBloodPressureAlarmMessage = null;
        }
        dispatchAlarmEvents(events);
        refreshAlarmBanner();
        scheduleNextReminder();
    }

    /**
     * 配置管理属 C：A 不保存默认阈值，每次判定/回到页面时都向 ConfigManager 取最新不可变快照。
     * 发现快照变化时，用新阈值重算已显示的结论，并清空报警引擎在途的连续计数与复测计时。
     */
    private void refreshConfigIfChanged() {
        if (mAlarmEngine == null) {
            return;
        }
        AppConfig latest = ConfigManager.getInstance(getApplicationContext()).getConfig();
        if (latest.equals(mAppConfig)) {
            return;
        }
        mAppConfig = latest;
        mAlarmEngine.updateConfig(latest);
        mTemperatureAlarmMessage = null;
        mBloodPressureAlarmMessage = null;
        refreshAlarmBanner();
        if (mHasTemperatureReading) {
            renderTemperature(mLastTemperatureReading);
        }
        if (mHasNibpReading) {
            renderBloodPressure(mLastNibpReading);
        }
        mAppLogger.info(TAG_ALARM, "检测到 C 配置快照变化，报警计数/复测计时已重置：N="
                + latest.getConsecutiveAbnormalCount()
                + "，复测间隔=" + latest.getRetestIntervalMinutes() + " 分钟");
    }

    /**
     * 实时观察：体温两路显示沿用示例；T1 为主判读口径，按 AppConfig 体温低/高限着色标与结论，
     * T2 按示例照常显示并提示导联脱落，不参与当前判读/报警。
     */
    private void renderTemperature(TemperatureReading reading) {
        if (reading == null || mAppConfig == null) {
            return;
        }
        boolean t1Valid = reading.t1LeadConnected
                && AuxiliaryCalculator.isValidTemperature(reading.t1Celsius);
        if (t1Valid) {
            GradeResult grade = AuxiliaryCalculator.gradeTemperature(reading.t1Celsius, mAppConfig);
            mT1LeadTextView.setText(R.string.temp_lead1_on);
            mT1LeadTextView.setTextColor(color(R.color.color_white));
            mT1ValTextView.setText(formatTemperature(reading.t1Celsius));
            mT1ValTextView.setTextColor(colorFor(grade.level));
            applyGradePill(mT1GradeTextView, "T1  " + grade.label, grade.level);
        } else {
            mT1LeadTextView.setText(reading.t1LeadConnected
                    ? "T1无效" : getString(R.string.temp_lead1_off));
            mT1LeadTextView.setTextColor(color(R.color.color_red));
            mT1ValTextView.setText("--");
            mT1ValTextView.setTextColor(color(R.color.a_grade_neutral));
            applyGradePill(mT1GradeTextView, "T1  无有效读数", null);
        }

        boolean t2Valid = reading.t2LeadConnected
                && AuxiliaryCalculator.isValidTemperature(reading.t2Celsius);
        if (t2Valid) {
            mT2LeadTextView.setText(R.string.temp_lead2_on);
            mT2LeadTextView.setTextColor(color(R.color.color_white));
            mT2ValTextView.setText(formatTemperature(reading.t2Celsius));
            mT2ValTextView.setTextColor(color(R.color.color_white));
        } else {
            mT2LeadTextView.setText(reading.t2LeadConnected
                    ? "T2无效" : getString(R.string.temp_lead2_off));
            mT2LeadTextView.setTextColor(color(R.color.color_red));
            mT2ValTextView.setText("--");
            mT2ValTextView.setTextColor(color(R.color.color_white));
        }
    }

    /**
     * 实时观察：血压只在测量结束成套结果时刷新 SYS/DIA/MAP，并以辅助计算的分级结论着色。
     * MAP 优先设备结果包原值，缺失时回退公式估算，界面显示的是同一套“选定 MAP”。
     */
    private void renderBloodPressure(NibpReading reading) {
        if (reading == null || mAppConfig == null) {
            return;
        }
        Optional<DerivedMetrics> derived = AuxiliaryCalculator.deriveBloodPressureMetrics(
                reading.systolicMmHg, reading.diastolicMmHg);
        if (!reading.complete || !derived.isPresent()) {
            mNIBPSysPresText.setText("--");
            mNIBPDiaPresText.setText("--");
            mNIBPMapPresText.setText("--");
            mNIBPSysPresText.setTextColor(color(R.color.color_purple));
            mNIBPDiaPresText.setTextColor(color(R.color.color_purple));
            mNIBPMapPresText.setTextColor(color(R.color.color_purple));
            applyGradePill(mBpGradeTextView, "血压  无有效读数", null);
            return;
        }
        GradeResult grade = AuxiliaryCalculator.gradeBloodPressure(
                reading.systolicMmHg, reading.diastolicMmHg, mAppConfig);
        MapValue selectedMap = AuxiliaryCalculator.selectMap(
                reading.deviceMapMmHg, derived.get().meanArterialPressureEstimateMmHg);
        int levelColor = colorFor(grade.level);
        mNIBPSysPresText.setText(String.valueOf(reading.systolicMmHg));
        mNIBPDiaPresText.setText(String.valueOf(reading.diastolicMmHg));
        mNIBPMapPresText.setText(String.valueOf(selectedMap.valueMmHg));
        mNIBPSysPresText.setTextColor(levelColor);
        mNIBPDiaPresText.setTextColor(levelColor);
        mNIBPMapPresText.setTextColor(levelColor);
        applyGradePill(mBpGradeTextView, "血压  " + grade.label, grade.level);
    }

    /** 原有面板点击启动/停止清空血压显示时，同步清空上一轮的分级色标与缓存。 */
    private void clearNibpGradeForNewMeasurement() {
        mHasNibpReading = false;
        mLastNibpReading = null;
        mNIBPSysPresText.setTextColor(color(R.color.color_purple));
        mNIBPDiaPresText.setTextColor(color(R.color.color_purple));
        mNIBPMapPresText.setTextColor(color(R.color.color_purple));
        applyGradePill(mBpGradeTextView, "血压  测量中…", null);
    }

    private int color(int colorResId) {
        return ContextCompat.getColor(MainActivity.this, colorResId);
    }

    private int colorFor(GradeLevel level) {
        if (level == null) {
            return color(R.color.a_grade_neutral);
        }
        switch (level) {
            case NORMAL:
                return color(R.color.a_grade_normal);
            case LOW:
                return color(R.color.a_grade_low);
            case HIGH:
                return color(R.color.a_grade_high);
            case CRITICAL:
            default:
                return color(R.color.a_grade_critical);
        }
    }

    private int backgroundFor(GradeLevel level) {
        if (level == null) {
            return color(R.color.a_grade_neutral_bg);
        }
        switch (level) {
            case NORMAL:
                return color(R.color.a_grade_normal_bg);
            case LOW:
                return color(R.color.a_grade_low_bg);
            case HIGH:
                return color(R.color.a_grade_high_bg);
            case CRITICAL:
            default:
                return color(R.color.a_grade_critical_bg);
        }
    }

    /** 只负责“等级语义 → 样式”的映射；阈值比较和文字结论完全来自辅助计算 GradeResult。 */
    private void applyGradePill(TextView view, String text, GradeLevel level) {
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.RECTANGLE);
        background.setCornerRadius(dp(7));
        background.setColor(backgroundFor(level));
        view.setBackground(background);
        view.setText(text);
        view.setTextColor(colorFor(level));
        view.setPadding(dp(8), dp(2), dp(8), dp(3));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String formatTemperature(double celsius) {
        return String.format(Locale.ROOT, "%.1f", celsius);
    }

    // ---------------------------------------------------------------------
    // 报警事件消费：应用内弹窗、状态栏通知（PermissionHelper）、自动入库调用（B 接口）
    // ---------------------------------------------------------------------

    private void dispatchAlarmEvents(List<AlarmEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        for (AlarmEvent event : events) {
            mAppLogger.info(TAG_ALARM, "报警事件: " + event);
            String bannerText = "【" + event.title + "】" + event.message;
            if (event.type.category == AlarmCategory.TEMPERATURE) {
                mTemperatureAlarmMessage = bannerText;
            } else {
                mBloodPressureAlarmMessage = bannerText;
            }

            // 1) 状态栏系统通知（权限统一由 C 的 PermissionHelper 判断）。
            try {
                boolean posted = AlarmNotificationPublisher.publish(getApplicationContext(), event);
                if (!posted) {
                    mAppLogger.warn(TAG_ALARM, "状态栏通知未发送（未授权或服务不可用），仅保留应用内提示");
                    if (mIsResumed) {
                        showNotificationFallbackHintOnce();
                    }
                }
            } catch (RuntimeException e) {
                mAppLogger.error(TAG_ALARM, "状态栏通知发送异常", e);
            }

            // 2) 报警记录自动入库：只调用 B 的保存接口，A 不直接写数据库。
            try {
                long recordId = mAlarmRepository.save(event);
                mAppLogger.info(TAG_ALARM, "报警记录已自动保存，recordId=" + recordId
                        + "，type=" + event.type + "，eventTime=" + event.eventTimeMs);
            } catch (RuntimeException e) {
                mAppLogger.error(TAG_ALARM, "报警记录保存失败（应用内提示/通知不受影响）", e);
            }

            // 3) 应用内弹窗：仅前台可见时入队；同一事件只入队一次，关闭后自动显示下一条。
            if (mIsResumed) {
                enqueueAlarmDialog(event);
            }
            refreshAlarmBanner();
        }
    }

    private void showNotificationFallbackHintOnce() {
        if (mNotificationFallbackToastShown) {
            return;
        }
        mNotificationFallbackToastShown = true;
        Toast.makeText(this,
                "通知权限未开启：报警仍会应用内弹窗，状态栏通知需到系统设置开启。",
                Toast.LENGTH_LONG).show();
    }

    /** 实时页持续报警条：触发主报警或复测提醒后在原页面一直显示，直到有效正常测量解除。 */
    private void refreshAlarmBanner() {
        if (mAlarmBannerTextView == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (mTemperatureAlarmMessage != null) {
            sb.append(mTemperatureAlarmMessage);
        }
        if (mBloodPressureAlarmMessage != null) {
            if (sb.length() > 0) {
                sb.append("\n\n");
            }
            sb.append(mBloodPressureAlarmMessage);
        }
        if (sb.length() == 0) {
            mAlarmBannerTextView.setVisibility(View.GONE);
        } else {
            mAlarmBannerTextView.setText(sb.toString());
            mAlarmBannerTextView.setVisibility(View.VISIBLE);
        }
    }

    private void enqueueAlarmDialog(AlarmEvent event) {
        mAlarmDialogQueue.addLast(event);
        showNextAlarmDialogIfPossible();
    }

    private void showNextAlarmDialogIfPossible() {
        if (!mIsResumed || isFinishing() || isDestroyed()) {
            return;
        }
        if (mActiveAlarmDialog != null && mActiveAlarmDialog.isShowing()) {
            return;
        }
        if (mAlarmDialogQueue.isEmpty()) {
            return;
        }
        AlarmEvent event = mAlarmDialogQueue.removeFirst();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(event.title)
                .setMessage(event.message)
                .setPositiveButton("关闭", null)
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override
                    public void onDismiss(DialogInterface dialogInterface) {
                        mActiveAlarmDialog = null;
                        showNextAlarmDialogIfPossible();
                    }
                })
                .create();
        mActiveAlarmDialog = dialog;
        dialog.show();
    }

    /** 主线程 Handler 计时；规则判定/时间口径仍在纯 Java AlarmRuleEngine（AppConfig 分钟 → ms）。 */
    private void scheduleNextReminder() {
        mReminderHandler.removeCallbacks(mReminderTicker);
        if (mAlarmEngine == null) {
            return;
        }
        long due = mAlarmEngine.earliestReminderDueMs();
        if (due == AlarmRuleEngine.NO_REMINDER) {
            return;
        }
        long delay = Math.max(0L, due - System.currentTimeMillis());
        mReminderHandler.postDelayed(mReminderTicker, delay);
    }

    /**
     * @method Activity执行完onCreate后执行onStart
     */
    @Override
    public void onStart() {
        super.onStart();
        if (D) {
            Log.d(TAG, "On Start");
        }
        //监测蓝牙设备是否打开
        if (!mBluetoothAdapter.isEnabled()) {
            Intent enableIntent = new Intent(
                    BluetoothAdapter.ACTION_REQUEST_ENABLE);
            startActivityForResult(enableIntent, REQUEST_ENABLE_BT);
            //已打开，就启动蓝牙服务
        } else {
            if (mChatService == null) {
                Log.d(TAG, "mChatService is null");

                mChatService = new BluetoothService(this, mHandler);
            }
        }
    }

    /**
     * @method 打开的蓝牙list关闭后
     * @param requestCode 标识请求的来源
     * @param resultCode 标识返回的数据来自的Activity
     * @param data BlueToothListActivity返回的数据
     */
    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        switch (requestCode) {
            //连接设备
            case REQUEST_CONNECT_DEVICE_SECURE:
                if (resultCode == Activity.RESULT_OK) {
                    String address = Objects.requireNonNull(data.getExtras()).getString(
                            BluetoothListActivity.DEVICE_ADDRESS);
                    //获取此蓝牙设备
                    BluetoothDevice device = mBluetoothAdapter.getRemoteDevice(address);
                    //连接待连接蓝牙设备
                    mChatService.connect(device);
                }
                break;
            //打开蓝牙
            case REQUEST_ENABLE_BT:
                if (resultCode == Activity.RESULT_OK) {
                    mChatService = new BluetoothService(this, mHandler);
                } else {
                    if (D) {
                        Log.d(TAG, "BT not enabled");
                    }
                    //用户不允许打开蓝牙，退出界面
                    Toast.makeText(this, R.string.bt_not_enabled_leaving,
                            Toast.LENGTH_SHORT).show();
                    finish();
                }
                break;
            default:
                break;
        }
    }

    /**
     * 分工A：回到实时页时（例如从 C 的「阈值与规则」页返回）重新读取 ConfigManager 最新快照，
     * 让显示结论立即按新阈值重算；若是从系统设置授权返回，PermissionHelper 也能立即读到新状态。
     */
    @Override
    protected void onResume() {
        super.onResume();
        mIsResumed = true;
        refreshConfigIfChanged();
        showNextAlarmDialogIfPossible();
    }

    @Override
    protected void onPause() {
        mIsResumed = false;
        super.onPause();
    }

    /**
     * 分工A：通知权限回调——不直接解析 grantResults，按 C 的指南回调后重新用
     * PermissionHelper.isGranted 判断；targetSdk28 在 API33+ 真机可能保持未授权，
     * 因此这里准备降级提示（应用内弹窗仍可用）。
     */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_NOTIFICATION_PERMISSION) {
            return;
        }
        if (PermissionHelper.isGranted(this, PermissionKind.NOTIFICATION)) {
            mNotificationFallbackToastShown = false;
            mAppLogger.info(TAG_ALARM, "通知权限已授权，状态栏报警通知可用");
        } else {
            mAppLogger.warn(TAG_ALARM, "通知权限未授予：状态栏通知降级为仅应用内弹窗与实时页提示");
            showNotificationFallbackHintOnce();
        }
    }

    /**
     * @method Activity销毁执行函数
     */
    @Override
    public void onDestroy() {
        mIsResumed = false;
        mReminderHandler.removeCallbacks(mReminderTicker);
        mAlarmDialogQueue.clear();
        if (mActiveAlarmDialog != null && mActiveAlarmDialog.isShowing()) {
            mActiveAlarmDialog.dismiss();
        }
        mActiveAlarmDialog = null;
        super.onDestroy();
        mMonitorHandler.removeCallbacksAndMessages(null);
        mHandler.removeCallbacksAndMessages(null);
    }

    /**
     * @method 手机返回键执行函数
     */
    @Override
    public void onBackPressed() {
        //停止解包
        mChatService.setStatus(false);
        //关闭蓝牙服务
        if (mChatService != null) {
            mChatService.stop();
        }
        mMonitorRun = false;
        //停止线程
        mExecutorService.shutdown();
        //退出界面
        finish();
    }
}
