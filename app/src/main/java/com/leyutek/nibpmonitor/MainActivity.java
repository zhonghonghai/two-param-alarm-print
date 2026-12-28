package com.leyutek.nibpmonitor;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.support.v4.content.ContextCompat;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.leyutek.nibpmonitor.config.ConfigActivity;
import com.leyutek.nibpmonitor.history.HistoryListActivity;
import com.leyutek.nibpmonitor.recording.MeasurementRecorder;
import com.leyutek.nibpmonitor.recording.MeasurementSnapshot;
import com.leyutek.nibpmonitor.tool.PackUnpack;

import java.util.Objects;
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

    private static final String TAG = "MainActivity";
    private static final boolean D = true;
    private static final int MAX_TEMP_DATA = 50;

    private Button mStartBluetoothButton;
    private Button mStartButton;
    private Button mBackButton;
    private Button mConfigButton;
    private Button mHistoryButton;
    private MeasurementRecorder mMeasurementRecorder;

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
        mHistoryButton = (Button) findViewById(R.id.btn_open_history);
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

                //标志位为开始测量
                if(!mNIBPStartMeas) {
                    // Start a fresh recording window before the first poll can run.
                    mMeasurementRecorder.startSession();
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
                } else {
                    //停止测量
                    mNIBPStartMeas = false;
                    //发送血压结束测量命令
                    mChatService.write(mNIBPStopCmd);
                    // A manually stopped measurement has no completed result to persist.
                    mMeasurementRecorder.cancelSession();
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
                        if (mTemp1Lead) {
                            mT1LeadTextView.setText(R.string.temp_lead1_on);
                            mT1LeadTextView.setTextColor(ContextCompat.getColor(MainActivity.this,R.color.color_white));

                            if (mTemp1Data < MAX_TEMP_DATA) {
                                mT1ValTextView.setText(String.valueOf(mTemp1Data));
                            } else {
                                mT1ValTextView.setText("--");
                            }
                        } else {
                            mT1LeadTextView.setText(R.string.temp_lead1_off);
                            mT1LeadTextView.setTextColor(ContextCompat.getColor(MainActivity.this,R.color.color_red));
                            mT1ValTextView.setText("--");
                        }

                        if (mTemp2Lead) {
                            mT2LeadTextView.setText(R.string.temp_lead2_on);
                            mT2LeadTextView.setTextColor(ContextCompat.getColor(MainActivity.this,R.color.color_white));

                            if (mTemp2Data < MAX_TEMP_DATA) {
                                mT2ValTextView.setText(String.valueOf(mTemp2Data));
                            } else {
                                mT2ValTextView.setText("--");
                            }
                        } else {
                            mT2LeadTextView.setText(R.string.temp_lead2_off);
                            mT2ValTextView.setText("--");
                            mT2LeadTextView.setTextColor(ContextCompat.getColor(MainActivity.this,R.color.color_red));
                        }
                        break;
                    //处理血压数据
                    case 2:
                        //袖带压实时显示
                        mNIBPCPText.setText(String.valueOf(mNIBPCuffPres));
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
                    float temp1 = mChatService.proParaBoardData.getTemp1();
                    float temp2 = mChatService.proParaBoardData.getTemp2();
                    boolean temp1Lead = mChatService.proParaBoardData.getTemp1Lead();
                    boolean temp2Lead = mChatService.proParaBoardData.getTemp2Lead();
                    if (recording) {
                        mMeasurementRecorder.recordTemperatures(temp1, temp1Lead, temp2, temp2Lead);
                    }
                    if (mMonitorRun) {
                        mTemp1Data = temp1;
                        mTemp2Data = temp2;
                        mTemp1Lead = temp1Lead;
                        mTemp2Lead = temp2Lead;
                        mMonitorHandler.sendEmptyMessage(1);
                    }
                }
            }
        }, 0, 1000, TimeUnit.MILLISECONDS);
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
     * @method Activity销毁执行函数
     */
    @Override
    public void onDestroy() {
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
