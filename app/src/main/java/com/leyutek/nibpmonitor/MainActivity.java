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
import android.os.Message;
import android.os.SystemClock;
import android.support.v4.content.ContextCompat;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.leyutek.nibpmonitor.a.alarm.AlarmCategory;
import com.leyutek.nibpmonitor.a.alarm.AlarmRuleEngine;
import com.leyutek.nibpmonitor.a.alarm.RealtimeAlert;
import com.leyutek.nibpmonitor.a.calc.AuxiliaryCalculator;
import com.leyutek.nibpmonitor.a.calc.DerivedMetrics;
import com.leyutek.nibpmonitor.a.calc.GradeLevel;
import com.leyutek.nibpmonitor.a.calc.GradeResult;
import com.leyutek.nibpmonitor.a.calc.MapValue;
import com.leyutek.nibpmonitor.a.model.NibpReading;
import com.leyutek.nibpmonitor.a.model.TemperatureReading;
import com.leyutek.nibpmonitor.a.platform.AlarmNotificationPublisher;
import com.leyutek.nibpmonitor.a.platform.AlarmSoundPlayer;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigActivity;
import com.leyutek.nibpmonitor.config.ConfigManager;
import com.leyutek.nibpmonitor.history.HistoryListActivity;
import com.leyutek.nibpmonitor.recording.MeasurementRecorder;
import com.leyutek.nibpmonitor.recording.MeasurementSnapshot;
import com.leyutek.nibpmonitor.resource.AppLogger;
import com.leyutek.nibpmonitor.resource.PermissionHelper;
import com.leyutek.nibpmonitor.resource.PermissionKind;
import com.leyutek.nibpmonitor.tool.PackUnpack;
import com.leyutek.nibpmonitor.tool.ProParaBoardData;
import com.leyutek.nibpmonitor.widget.RealtimeWaveformView;

import java.util.ArrayDeque;
import java.util.EnumMap;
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
    /** 分工 A：统一经 C 的 PermissionHelper 申请通知权限时使用的请求码。 */
    private static final int REQUEST_NOTIFICATION_PERMISSION = 5201;

    private static final String TAG = "MainActivity";
    private static final String TAG_ALARM = "A-Alarm";
    private static final boolean D = true;

    private Button mStartBluetoothButton;
    private Button mStartButton;
    private Button mBackButton;
    private Button mConfigButton;
    private Button mHistoryButton;
    private MeasurementRecorder mMeasurementRecorder;

    // 分工 A：实时判读面板（T1/T2 体温、整体血压、脉率）与持续报警条。
    private TextView mT1GradeTextView;
    private TextView mT2GradeTextView;
    private TextView mBpGradeTextView;
    private TextView mPrGradeTextView;
    private TextView mAlarmBannerTextView;
    private RealtimeWaveformView mRealtimeWaveformView;
    private TextView mMainStatusTextView;
    private boolean mDeviceConnected = false;

    /**
     * 分工 A：阈值只来自 C 的 ConfigManager 不可变快照；不在 A 保存默认值。
     * 每次新测量、配置切换或返回本页时比较快照；变化后立即按新阈值重算显示。
     */
    private AppConfig mAppConfig;
    private AlarmRuleEngine mAlarmEngine;
    /** 分工 A：用户提供的本地 MP3 报警提示音；每次报警播放两遍后停止。 */
    private AlarmSoundPlayer mAlarmSoundPlayer;
    private AppLogger mAppLogger;

    /** 分工 A：应用内报警弹窗队列（瞬时提醒，不写 alarm 表）。 */
    private final ArrayDeque<RealtimeAlert> mAlarmDialogQueue = new ArrayDeque<RealtimeAlert>();
    private final EnumMap<AlarmCategory, String> mAlarmMessages =
            new EnumMap<AlarmCategory, String>(AlarmCategory.class);
    private AlertDialog mActiveAlarmDialog;
    private boolean mIsResumed = false;
    private boolean mNotificationFallbackToastShown = false;

    /** 最近一次读到的有效格式输入，仅用于配置变化后按新快照重算显示。 */
    private boolean mHasTemperatureReading = false;
    private TemperatureReading mLastTemperatureReading;
    private boolean mHasNibpReading = false;
    private NibpReading mLastNibpReading;

    /** 体温帧序号：只有解析器收到新帧（序号变化）才计为一次新事件。 */
    private long mTempSequence;
    /** 解析器序号从 0 起，0 表示尚未收到体温帧；不要把它误当成一次空读数报警事件。 */
    private long mLastProcessedTempSequence = 0L;
    /** 保护“序号 + T1/T2 + 导联”快照，避免每秒轮询跨帧拼接。 */
    private final Object mTemperatureSnapshotLock = new Object();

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
    private View mBpSysDiaRow;
    private View mBpCuffRow;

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
                    mDeviceConnected = true;
                    updateMonitorUiState();
                    break;
                case MESSAGE_TOAST_FAIL:
                    //客户端连接失败
                    Toast.makeText(MainActivity.sContext,
                            msg.getData().getString(TOAST), Toast.LENGTH_SHORT)
                            .show();
                    mDeviceConnected = false;
                    if (mRealtimeWaveformView != null) mRealtimeWaveformView.clearSamples();
                    updateMonitorUiState();
                    break;
                case MESSAGE_TOAST_LOST:
                    //连接失败或断掉信息
                    Toast.makeText(MainActivity.sContext,
                            msg.getData().getString(TOAST), Toast.LENGTH_SHORT)
                            .show();
                    mDeviceConnected = false;
                    if (mRealtimeWaveformView != null) mRealtimeWaveformView.clearSamples();
                    updateMonitorUiState();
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
        configureMainPageForScreenHeight();

        mStartButton = (Button) findViewById(R.id.btn_start);
        mStartBluetoothButton = (Button) findViewById(R.id.btn_start_bt);
        mBackButton = (Button) findViewById(R.id.btn_back);
        mConfigButton = (Button) findViewById(R.id.btn_open_config);
        mHistoryButton = (Button) findViewById(R.id.btn_open_history);
        mRealtimeWaveformView = (RealtimeWaveformView) findViewById(
                R.id.realtime_waveform_view);
        mMainStatusTextView = (TextView) findViewById(R.id.tv_main_status);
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
        mBpSysDiaRow = findViewById(R.id.layout_bp_sys_dia_row);
        mBpCuffRow = findViewById(R.id.layout_bp_cuff_row);
        mT1GradeTextView = findViewById(R.id.a_text_t1_grade);
        mT2GradeTextView = findViewById(R.id.a_text_t2_grade);
        mBpGradeTextView = findViewById(R.id.a_text_bp_grade);
        mPrGradeTextView = findViewById(R.id.a_text_pr_grade);
        mAlarmBannerTextView = findViewById(R.id.a_text_alarm_banner);

        sContext = getApplicationContext();

        //获取本地蓝牙设备
        mBluetoothAdapter = BluetoothAdapter.getDefaultAdapter();

        if (mBluetoothAdapter == null) {
            Toast.makeText(this, "Bluetooth is not available",
                    Toast.LENGTH_LONG).show();
            finish();
        }

        mPackUnpack = new PackUnpack();
        mMeasurementRecorder = new MeasurementRecorder(getApplicationContext());
        mMeasurementRecorder.setListener(new MeasurementRecorder.Listener() {
            @Override
            public void onMeasurementSaved(long measurementId) {
                if (!isFinishing()) {
                    Toast.makeText(MainActivity.this,
                            "本次测量已保存，可在历史记录中查看", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onMeasurementSaveFailed(String message) {
                if (!isFinishing()) {
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                }
            }
        });

        // 分工 A：实时判读只用 B/C 的正式配置、日志与通知权限入口。
        mAppLogger = AppLogger.getInstance(getApplicationContext());
        mAppConfig = ConfigManager.getInstance(getApplicationContext()).getConfig();
        mAlarmEngine = new AlarmRuleEngine(mAppConfig);
        mAlarmSoundPlayer = new AlarmSoundPlayer(getApplicationContext());
        AlarmNotificationPublisher.ensureChannel(getApplicationContext());
        prepareRealtimeJudgementUi();
        updateMonitorUiState();
        requestNotificationPermissionThroughHelper();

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

        //数据存储与回顾模块入口：放在阈值设置按钮旁，沿用同一主按钮样式
        mHistoryButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, HistoryListActivity.class));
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
                    mRealtimeWaveformView.setMonitoring(true);
                    updateMonitorUiState();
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
                mNIBPCPText.setText("--");
                mNIBPCPText.setTextColor(color(R.color.ui_text_secondary));
                clearNibpGradeForNewMeasurement();

                //标志位为开始测量
                if(!mNIBPStartMeas) {
                    // Start a fresh recording window before the first poll can run.
                    mMeasurementRecorder.startSession();
                    mRealtimeWaveformView.beginNibpMeasurement();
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
                                // Side-channel observation only; live UI below is unchanged.
                                mMeasurementRecorder.recordCuff(mNIBPCuffPres);
                                mMonitorHandler.sendEmptyMessage(2);
                            }
                        }, 0, 500, TimeUnit.MILLISECONDS);
                        mNIBPRun = true;
                    }
                    mNIBPStartMeas = true;
                    showBloodPressureCuffDisplay();
                    mNIBPStartButton.setText(R.string.main_nibp_stop);
                    updateMonitorUiState();
                } else {
                    //停止测量
                    mNIBPStartMeas = false;
                    //发送血压结束测量命令
                    mChatService.write(mNIBPStopCmd);
                    // A manually stopped measurement has no completed result to persist.
                    mMeasurementRecorder.cancelSession();
                    mRealtimeWaveformView.endNibpMeasurement();
                    resetCuffPressureAfterMeasurement();
                    showBloodPressureSysDiaDisplay();
                    applyGradePill(mBpGradeTextView, getString(R.string.a_bp_waiting), null);
                    applyGradePill(mPrGradeTextView, getString(R.string.a_pr_waiting), null);
                    mNIBPStartButton.setText(R.string.main_nibp_start);
                    updateMonitorUiState();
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
                        // 分工 A：只有解析器收到新体温帧（序号变化）才进入实时判读；一次异常立即报警；
                        // B 的 session 体温采样在 1 s 轮询里独立执行，不在此处替代或删除。
                        TemperatureReading temperatureReading = null;
                        float waveTemp1;
                        float waveTemp2;
                        boolean waveLead1;
                        boolean waveLead2;
                        synchronized (mTemperatureSnapshotLock) {
                            waveTemp1 = mTemp1Data;
                            waveTemp2 = mTemp2Data;
                            waveLead1 = mTemp1Lead;
                            waveLead2 = mTemp2Lead;
                            if (mTempSequence != mLastProcessedTempSequence) {
                                mLastProcessedTempSequence = mTempSequence;
                                temperatureReading = new TemperatureReading(
                                        null, System.currentTimeMillis(),
                                        mTemp1Data, mTemp2Data, mTemp1Lead, mTemp2Lead);
                            }
                        }
                        // Same 1 s poll values feeding A/B also feed the live curve; invalid
                        // or disconnected channels are NaN gaps, never invented zeros.
                        mRealtimeWaveformView.addTemperatureSample(
                                SystemClock.elapsedRealtime(),
                                waveLead1 && AuxiliaryCalculator.isValidTemperature(waveTemp1)
                                        ? waveTemp1 : Float.NaN,
                                waveLead2 && AuxiliaryCalculator.isValidTemperature(waveTemp2)
                                        ? waveTemp2 : Float.NaN);
                        if (temperatureReading != null) {
                            handleNewTemperatureReading(temperatureReading);
                        }
                        break;
                    //处理血压数据
                    case 2:
                        // 袖带压与脉搏只在测量窗口内实时显示/进入波形，空闲保持 "--"。
                        boolean nibpUiActive = mNIBPStartMeas || mNIBPEndSts;
                        if (nibpUiActive) {
                            mNIBPCPText.setTextColor(color(R.color.ui_text_primary));
                            mNIBPCPText.setText(String.valueOf(mNIBPCuffPres));
                            long waveTimeMs = SystemClock.elapsedRealtime();
                            mRealtimeWaveformView.addCuffSample(waveTimeMs, mNIBPCuffPres);
                            mRealtimeWaveformView.addPulseSample(waveTimeMs,
                                    AuxiliaryCalculator.isValidPulse(mNIBPPulseRate)
                                            ? mNIBPPulseRate : Float.NaN);
                        }
                        //当测量结束才显示收缩压和脉率等信息
                        if(mNIBPEndSts){
                            mNIBPSysPresText.setText(String.valueOf(mNIBPSysPres));
                            mNIBPMapPresText.setText(String.valueOf(mNIBPMapPres));
                            mNIBPDiaPresText.setText(String.valueOf(mNIBPDiaPres));
                            mNIBPPRText.setText(String.valueOf(mNIBPPulseRate));
                            // Persist the completed session before the live state is reset.
                            mMeasurementRecorder.finishSession(MeasurementSnapshot.capture(
                                    mNIBPSysPres, mNIBPDiaPres, mNIBPMapPres, mNIBPPulseRate));
                            mChatService.proParaBoardData.setIsNIBPEnd(false);
                            mNIBPStartMeas = false;
                            mNIBPEndSts = false;
                            // 分工 A：完整 NIBP 结果同时进入实时判读；血压或脉搏异常立即报警一次。
                            handleNewNibpReading(new NibpReading(
                                    null, System.currentTimeMillis(),
                                    mNIBPSysPres, mNIBPDiaPres, mNIBPMapPres,
                                    mNIBPPulseRate, true));
                            mRealtimeWaveformView.endNibpMeasurement();
                            resetCuffPressureAfterMeasurement();
                            showBloodPressureSysDiaDisplay();
                            mNIBPStartButton.setText(R.string.main_nibp_start);
                            updateMonitorUiState();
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
                // Recording is an independent side channel: temperature samples
                // must still be captured during a NIBP session even when the
                // original live-display "start" flag is off.
                boolean recording = mMeasurementRecorder.isSessionActive();
                if ((mMonitorRun || recording) && mChatService != null) {
                    ProParaBoardData data = mChatService.proParaBoardData;
                    float temp1;
                    float temp2;
                    boolean temp1Lead;
                    boolean temp2Lead;
                    long sequence;
                    // 分工 A（待 C 审）：只读序号与解析器的 synchronized(proTempData) 共用锁，
                    // 读出同一帧的序号/T1/T2/导联；不改解包值、公式或协议。
                    synchronized (data) {
                        temp1 = data.getTemp1();
                        temp2 = data.getTemp2();
                        temp1Lead = data.getTemp1Lead();
                        temp2Lead = data.getTemp2Lead();
                        sequence = data.getTempDataSequence();
                    }
                    // B 的旁路采集先保存同一份读数；mMonitorRun=false 的 NIBP-only 会话也必须采集。
                    if (recording) {
                        mMeasurementRecorder.recordTemperatures(temp1, temp1Lead, temp2, temp2Lead);
                    }
                    synchronized (mTemperatureSnapshotLock) {
                        mTempSequence = sequence;
                        mTemp1Data = temp1;
                        mTemp2Data = temp2;
                        mTemp1Lead = temp1Lead;
                        mTemp2Lead = temp2Lead;
                    }
                    // A 判读与 B 会话采样并存：会话进行中即使未点“开始监测”，也把新帧交给判读引擎。
                    if (mMonitorRun || recording) {
                        mMonitorHandler.sendEmptyMessage(1);
                    }
                }
            }
        }, 0, 1000, TimeUnit.MILLISECONDS);
    }

    // =====================================================================
    // 分工 A：实时观察判读与单次异常报警
    // =====================================================================

    private void prepareRealtimeJudgementUi() {
        applyGradePill(mT1GradeTextView, getString(R.string.a_t1_waiting), null);
        applyGradePill(mT2GradeTextView, getString(R.string.a_t2_waiting), null);
        applyGradePill(mBpGradeTextView, getString(R.string.a_bp_waiting), null);
        applyGradePill(mPrGradeTextView, getString(R.string.a_pr_waiting), null);
        mAlarmBannerTextView.setVisibility(View.GONE);
    }

    /** Keeps the live waveform empty-state and bottom status strip in sync with the original flags. */
    private void updateMonitorUiState() {
        if (mRealtimeWaveformView != null) {
            mRealtimeWaveformView.setDeviceConnected(mDeviceConnected);
            mRealtimeWaveformView.setMonitoring(mMonitorRun);
        }
        if (mMainStatusTextView != null) {
            int statusRes;
            if (mNIBPStartMeas) {
                statusRes = R.string.main_status_nibp_measuring;
            } else if (!mDeviceConnected) {
                statusRes = R.string.main_status_disconnected;
            } else if (mMonitorRun) {
                statusRes = R.string.main_status_monitoring;
            } else {
                statusRes = R.string.main_status_connected;
            }
            mMainStatusTextView.setText(statusRes);
        }
    }

    /**
     * 通知权限统一走 C 的 PermissionHelper；targetSdk28 在 API33+ 真机上可能不弹框并保持
     * 未授权，因此发送通知前仍用 isGranted 判断，并保留应用内弹窗与 Toast 降级提示。
     */
    private void requestNotificationPermissionThroughHelper() {
        if (PermissionHelper.isGranted(this, PermissionKind.NOTIFICATION)) {
            return;
        }
        boolean requested = PermissionHelper.request(
                this, PermissionKind.NOTIFICATION, REQUEST_NOTIFICATION_PERMISSION);
        mAppLogger.info(TAG_ALARM, "通知权限未授予，经 PermissionHelper 发起申请: requested=" + requested);
    }

    /** 一条新的有效体温包：T1/T2 分别判读；每路进入异常周期时只报警一次。 */
    public void handleNewTemperatureReading(TemperatureReading reading) {
        refreshConfigIfChanged();
        mLastTemperatureReading = reading;
        mHasTemperatureReading = true;
        renderTemperature(reading);
        List<RealtimeAlert> alerts = mAlarmEngine.onTemperatureReading(reading);
        boolean t1Valid = reading.t1LeadConnected
                && AuxiliaryCalculator.isValidTemperature(reading.t1Celsius);
        boolean t2Valid = reading.t2LeadConnected
                && AuxiliaryCalculator.isValidTemperature(reading.t2Celsius);
        if (t1Valid && !mAlarmEngine.isAlarmActive(AlarmCategory.TEMPERATURE_T1)) {
            mAlarmMessages.remove(AlarmCategory.TEMPERATURE_T1);
        }
        if (t2Valid && !mAlarmEngine.isAlarmActive(AlarmCategory.TEMPERATURE_T2)) {
            mAlarmMessages.remove(AlarmCategory.TEMPERATURE_T2);
        }
        // 每个类别首次进入异常周期都会产生一次报警；同一次报警同时落一条体温异常记录。
        // 体温异常不依赖 NIBP 是否已经开始/完成，否则只有体温报警时数据库中不会有记录。
        boolean temperatureAlert = false;
        for (RealtimeAlert alert : alerts) {
            if (alert.category == AlarmCategory.TEMPERATURE_T1
                    || alert.category == AlarmCategory.TEMPERATURE_T2) {
                temperatureAlert = true;
                break;
            }
        }
        if (temperatureAlert) {
            mMeasurementRecorder.saveTemperatureAlert(
                    (float) reading.t1Celsius, reading.t1LeadConnected,
                    (float) reading.t2Celsius, reading.t2LeadConnected);
        }
        dispatchAlerts(alerts);
        refreshAlarmBanner();
    }

    /** 一次测量结束的完整 NIBP 结果：血压与脉率各自进入异常周期时只报警一次。 */
    public void handleNewNibpReading(NibpReading reading) {
        refreshConfigIfChanged();
        mLastNibpReading = reading;
        mHasNibpReading = true;
        renderBloodPressure(reading);
        List<RealtimeAlert> alerts = mAlarmEngine.onBloodPressureReading(reading);
        boolean validBloodPressure = reading.complete
                && AuxiliaryCalculator.isValidBloodPressure(
                        reading.systolicMmHg, reading.diastolicMmHg);
        if (validBloodPressure) {
            if (!mAlarmEngine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE)) {
                mAlarmMessages.remove(AlarmCategory.BLOOD_PRESSURE);
            }
            if (AuxiliaryCalculator.isValidPulse(reading.pulseRateBpm)
                    && !mAlarmEngine.isAlarmActive(AlarmCategory.PULSE)) {
                mAlarmMessages.remove(AlarmCategory.PULSE);
            }
        }
        dispatchAlerts(alerts);
        refreshAlarmBanner();
    }

    /**
     * A 不保存阈值默认值，每次判定/回到页面都向 C 的 ConfigManager 取最新快照。
     * 快照变化时切换报警引擎阈值、停止当前提示音，并用新阈值重算已显示结论。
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
        if (mAlarmSoundPlayer != null) {
            mAlarmSoundPlayer.release();
        }
        mAlarmMessages.clear();
        refreshAlarmBanner();
        if (mHasTemperatureReading) {
            renderTemperature(mLastTemperatureReading);
        }
        if (mHasNibpReading) {
            renderBloodPressure(mLastNibpReading);
        }
        mAppLogger.info(TAG_ALARM, "检测到 C 配置快照变化，实时报警已改用新阈值；旧提示已清除");
    }

    /** T1/T2 双通道分别着色/结论；有效性口径与 B 统计、A 落库评估器一致。 */
    private void renderTemperature(TemperatureReading reading) {
        if (reading == null || mAppConfig == null) {
            return;
        }
        boolean t1Valid = reading.t1LeadConnected
                && AuxiliaryCalculator.isValidTemperature(reading.t1Celsius);
        if (t1Valid) {
            GradeResult grade = AuxiliaryCalculator.gradeTemperature(reading.t1Celsius, mAppConfig);
            mT1LeadTextView.setText(R.string.temp_lead1_on);
            mT1LeadTextView.setTextColor(color(R.color.ui_success));
            mT1ValTextView.setText(formatTemperature(reading.t1Celsius));
            mT1ValTextView.setTextColor(color(R.color.ui_text_primary));
            applyGradePill(mT1GradeTextView, getString(R.string.a_format_t1, grade.label), grade.level);
        } else {
            mT1LeadTextView.setText(reading.t1LeadConnected
                    ? getString(R.string.a_t1_invalid) : getString(R.string.temp_lead1_off));
            mT1LeadTextView.setTextColor(color(R.color.ui_error));
            mT1ValTextView.setText("--");
            mT1ValTextView.setTextColor(color(R.color.ui_text_secondary));
            applyGradePill(mT1GradeTextView,
                    getString(R.string.a_format_t1, getString(R.string.a_no_valid_reading)), null);
        }

        boolean t2Valid = reading.t2LeadConnected
                && AuxiliaryCalculator.isValidTemperature(reading.t2Celsius);
        if (t2Valid) {
            GradeResult grade = AuxiliaryCalculator.gradeTemperature(reading.t2Celsius, mAppConfig);
            mT2LeadTextView.setText(R.string.temp_lead2_on);
            mT2LeadTextView.setTextColor(color(R.color.ui_success));
            mT2ValTextView.setText(formatTemperature(reading.t2Celsius));
            mT2ValTextView.setTextColor(color(R.color.ui_text_primary));
            applyGradePill(mT2GradeTextView, getString(R.string.a_format_t2, grade.label), grade.level);
        } else {
            mT2LeadTextView.setText(reading.t2LeadConnected
                    ? getString(R.string.a_t2_invalid) : getString(R.string.temp_lead2_off));
            mT2LeadTextView.setTextColor(color(R.color.ui_error));
            mT2ValTextView.setText("--");
            mT2ValTextView.setTextColor(color(R.color.ui_text_secondary));
            applyGradePill(mT2GradeTextView,
                    getString(R.string.a_format_t2, getString(R.string.a_no_valid_reading)), null);
        }
    }

    /**
     * 成套 NIBP 结果：MAP 优先设备值，缺失时回退公式估算；血压与脉率分别着色/结论。
     */
    private void renderBloodPressure(NibpReading reading) {
        if (reading == null || mAppConfig == null) {
            return;
        }
        showBloodPressureSysDiaDisplay();
        Optional<DerivedMetrics> derived = AuxiliaryCalculator.deriveBloodPressureMetrics(
                reading.systolicMmHg, reading.diastolicMmHg);
        if (!reading.complete || !derived.isPresent()) {
            resetCuffPressureAfterMeasurement();
            mNIBPSysPresText.setText("--");
            mNIBPDiaPresText.setText("--");
            mNIBPMapPresText.setText("--");
            mNIBPPRText.setText("--");
            mNIBPSysPresText.setTextColor(color(R.color.ui_text_secondary));
            mNIBPDiaPresText.setTextColor(color(R.color.ui_text_secondary));
            mNIBPMapPresText.setTextColor(color(R.color.ui_text_secondary));
            mNIBPPRText.setTextColor(color(R.color.ui_text_secondary));
            applyGradePill(mBpGradeTextView,
                    getString(R.string.a_format_bp, getString(R.string.a_no_valid_reading)), null);
            applyGradePill(mPrGradeTextView,
                    getString(R.string.a_format_pr, getString(R.string.a_no_valid_reading)), null);
            return;
        }

        GradeResult bpGrade = AuxiliaryCalculator.gradeBloodPressure(
                reading.systolicMmHg, reading.diastolicMmHg, mAppConfig);
        MapValue selectedMap = AuxiliaryCalculator.selectMap(
                reading.deviceMapMmHg, derived.get().meanArterialPressureEstimateMmHg);
        // List numbers stay dark for readability on white cards; the A-grade
        // colors remain unchanged and are carried by the per-card grade pills.
        int bpColor = color(R.color.ui_text_primary);
        mNIBPSysPresText.setText(String.valueOf(reading.systolicMmHg));
        mNIBPDiaPresText.setText(String.valueOf(reading.diastolicMmHg));
        mNIBPMapPresText.setText(String.valueOf(selectedMap.valueMmHg));
        mNIBPSysPresText.setTextColor(bpColor);
        mNIBPDiaPresText.setTextColor(bpColor);
        mNIBPMapPresText.setTextColor(bpColor);
        applyGradePill(mBpGradeTextView, getString(R.string.a_format_bp, bpGrade.label), bpGrade.level);

        if (AuxiliaryCalculator.isValidPulse(reading.pulseRateBpm)) {
            GradeResult pulseGrade = AuxiliaryCalculator.gradePulse(reading.pulseRateBpm, mAppConfig);
            mNIBPPRText.setText(String.valueOf(reading.pulseRateBpm));
            mNIBPPRText.setTextColor(color(R.color.ui_text_primary));
            applyGradePill(mPrGradeTextView,
                    getString(R.string.a_format_pr, pulseGrade.label), pulseGrade.level);
        } else {
            mNIBPPRText.setText("--");
            mNIBPPRText.setTextColor(color(R.color.ui_text_secondary));
            applyGradePill(mPrGradeTextView,
                    getString(R.string.a_format_pr, getString(R.string.a_no_valid_reading)), null);
        }
    }

    /** Card display only: completed/idle values return to SYS/DIA, live cuff uses its own row. */
    private void showBloodPressureSysDiaDisplay() {
        if (mBpSysDiaRow != null) mBpSysDiaRow.setVisibility(View.VISIBLE);
        if (mBpCuffRow != null) mBpCuffRow.setVisibility(View.GONE);
    }

    /** Card display only: while NIBP is running the large slot shows live cuff pressure. */
    private void showBloodPressureCuffDisplay() {
        if (mBpSysDiaRow != null) mBpSysDiaRow.setVisibility(View.GONE);
        if (mBpCuffRow != null) mBpCuffRow.setVisibility(View.VISIBLE);
    }

    /** UI reset after completion/cancel/failure; does not change measurement or alarm flow. */
    private void resetCuffPressureAfterMeasurement() {
        mNIBPCuffPres = 0;
        mNIBPCPText.setText("0");
        mNIBPCPText.setTextColor(color(R.color.ui_text_secondary));
    }

    /** 启动一轮新的血压显示时清空上一轮判读色标与缓存；不结束尚在持续的报警周期。 */
    private void clearNibpGradeForNewMeasurement() {
        mHasNibpReading = false;
        mLastNibpReading = null;
        mNIBPSysPresText.setTextColor(color(R.color.ui_text_secondary));
        mNIBPDiaPresText.setTextColor(color(R.color.ui_text_secondary));
        mNIBPMapPresText.setTextColor(color(R.color.ui_text_secondary));
        mNIBPPRText.setTextColor(color(R.color.ui_text_secondary));
        applyGradePill(mBpGradeTextView, getString(R.string.a_bp_measuring), null);
        applyGradePill(mPrGradeTextView, getString(R.string.a_pr_measuring), null);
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

    /** 只做“等级语义 → 样式”映射；阈值/结论全部来自 AuxiliaryCalculator.GradeResult。 */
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

    /**
     * Tall/tablet windows keep the root LinearLayout fixed: the waveform card is
     * a direct weighted child and fills the remaining height. Short landscape
     * windows put the whole page in an outer ScrollView and freeze the waveform
     * at its 220dp minimum so cards and bottom actions remain reachable.
     */
    private void configureMainPageForScreenHeight() {
        if (getResources().getConfiguration().screenHeightDp >= 520) return;
        View root = findViewById(R.id.main_root);
        View waveCard = findViewById(R.id.main_wave_card);
        if (root == null || waveCard == null || !(root.getParent() instanceof ViewGroup)) {
            return;
        }
        ViewGroup.LayoutParams params = waveCard.getLayoutParams();
        if (params instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams waveParams = (LinearLayout.LayoutParams) params;
            waveParams.height = dp(220);
            waveParams.weight = 0f;
            waveCard.setLayoutParams(waveParams);
        }
        ViewGroup parent = (ViewGroup) root.getParent();
        int index = parent.indexOfChild(root);
        parent.removeView(root);
        ScrollView pageScroll = new ScrollView(this);
        pageScroll.setFillViewport(false);
        pageScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        pageScroll.setBackgroundColor(ContextCompat.getColor(this, R.color.ui_background));
        pageScroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pageScroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(pageScroll, index);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String formatTemperature(double celsius) {
        return String.format(Locale.ROOT, "%.1f", celsius);
    }

    // ---------------------------------------------------------------------
    // 瞬时提醒消费：应用内弹窗 + 状态栏通知 + 本地提示音（不充当报警入库）
    // ---------------------------------------------------------------------

    /**
     * 实时引擎产生的只是运行期提醒；结构化异常行由 ModuleAAlarmRecorder 输出、
     * 在 MeasurementRecorder.finishSession → HealthRepository.insertSession 的事务里
     * 关联 measurementId 后写入 alarm 表，这里不再调用任何内存仓库冒充入库。
     */
    private void dispatchAlerts(List<RealtimeAlert> alerts) {
        if (alerts == null || alerts.isEmpty()) {
            return;
        }
        // 同一批（例如 T1/T2 同时异常）只启动一次提示音；AlarmSoundPlayer 会完整播放两遍。
        // 音频失败由 AlarmSoundPlayer 记录并降级，不阻断下面的弹窗/通知/入库旁路线。
        if (mAlarmSoundPlayer != null) {
            mAlarmSoundPlayer.play();
        }
        for (RealtimeAlert alert : alerts) {
            mAppLogger.info(TAG_ALARM, "实时提醒: " + alert);
            mAlarmMessages.put(alert.category, "【" + alert.title + "】" + alert.message);

            try {
                boolean posted = AlarmNotificationPublisher.publish(getApplicationContext(), alert);
                if (!posted) {
                    mAppLogger.warn(TAG_ALARM, "状态栏通知未发送（未授权或服务不可用），仅保留应用内提示");
                    if (mIsResumed) {
                        showNotificationFallbackHintOnce();
                    }
                }
            } catch (RuntimeException e) {
                mAppLogger.error(TAG_ALARM, "状态栏通知发送异常", e);
            }

            if (mIsResumed) {
                enqueueAlarmDialog(alert);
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

    /** 按 T1、T2、血压、脉搏顺序显示最新一条异常提示；对应类别恢复有效正常时清除。 */
    private void refreshAlarmBanner() {
        if (mAlarmBannerTextView == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (AlarmCategory category : AlarmCategory.values()) {
            String message = mAlarmMessages.get(category);
            if (message == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("\n\n");
            }
            sb.append(message);
        }
        if (sb.length() == 0) {
            mAlarmBannerTextView.setVisibility(View.GONE);
        } else {
            mAlarmBannerTextView.setText(sb.toString());
            mAlarmBannerTextView.setVisibility(View.VISIBLE);
        }
    }

    private void enqueueAlarmDialog(RealtimeAlert alert) {
        mAlarmDialogQueue.addLast(alert);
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
        RealtimeAlert alert = mAlarmDialogQueue.removeFirst();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(alert.title)
                .setMessage(alert.message)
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
     * 回到实时页（例如从 C 的「阈值与规则」页返回）重新读取 ConfigManager 快照，
     * 让显示结论按最新阈值重算；从系统设置授权返回时 PermissionHelper 也读到新状态。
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
     * 通知权限回调：不直接解析 grantResults，回调后仍用 C 的 PermissionHelper.isGranted
     * 判断；targetSdk28 在 API33+ 真机可能保持未授权，因此保留降级提示。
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
        if (mRealtimeWaveformView != null) {
            mRealtimeWaveformView.setMonitoring(false);
            mRealtimeWaveformView.endNibpMeasurement();
            mRealtimeWaveformView.clearSamples();
        }
        if (mAlarmSoundPlayer != null) {
            mAlarmSoundPlayer.release();
        }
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
