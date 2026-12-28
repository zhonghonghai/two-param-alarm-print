package com.leyutek.nibpmonitor.history;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.support.v4.content.ContextCompat;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.leyutek.nibpmonitor.R;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.HealthRepository;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.data.RecordDetailData;
import com.leyutek.nibpmonitor.data.WaveformSample;
import com.leyutek.nibpmonitor.resource.AppLogger;
import com.leyutek.nibpmonitor.util.AlarmLabels;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.List;
import java.util.Locale;

/**
 * Full measurement record, associated alarms and custom waveform replay.
 * Replay timing is owned by this Activity (about 30 fps ticks); the custom
 * view only renders the curves/cursor and turns horizontal drags into seeking.
 */
public class RecordDetailActivity extends Activity {
    public static final String EXTRA_MEASUREMENT_ID = "measurement_id";
    private static final String STATE_POSITION = "playback_position";
    private static final String STATE_SPEED_INDEX = "playback_speed_index";
    private static final String STATE_MODE = "playback_mode";
    private static final float[] SPEEDS = {1f, 1.5f, 2f};
    private static final String[] SPEED_LABELS = {"1x", "1.5x", "2x"};

    private HealthRepository repository;
    private AppLogger logger;
    private long measurementId;
    private WaveformReplayView waveformView;
    private SeekBar seekBar;
    private Button channelCuff;
    private Button channelTemp;
    private Button playButton;
    private Button speedButton;
    private TextView timeView;
    private TextView alarmCountView;
    private LinearLayout alarmsContainer;
    private ScrollView scrollView;
    private ProgressBar progress;
    private TextView stateView;

    private boolean loaded;
    private boolean playing;
    private boolean wasPlayingBeforeScrub;
    private boolean suppressSeekCallback;
    private int mode = WaveformReplayView.MODE_CUFF;
    private int speedIndex;
    private long positionMs;
    private long lastTickMs;
    private long restoredPosition;
    private boolean hasRestoredState;

    private final Handler playbackHandler = new Handler(Looper.getMainLooper());
    private final Runnable playbackTick = new Runnable() {
        @Override
        public void run() {
            onPlaybackTick();
        }
    };

    public static Intent createIntent(Context context, long measurementId) {
        Intent intent = new Intent(context, RecordDetailActivity.class);
        intent.putExtra(EXTRA_MEASUREMENT_ID, measurementId);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_record_detail);
        repository = HealthRepository.getInstance(getApplicationContext());
        logger = AppLogger.getInstance(getApplicationContext());
        measurementId = getIntent().getLongExtra(EXTRA_MEASUREMENT_ID, 0L);
        if (savedInstanceState != null) {
            mode = savedInstanceState.getInt(STATE_MODE, WaveformReplayView.MODE_CUFF);
            speedIndex = savedInstanceState.getInt(STATE_SPEED_INDEX, 0);
            if (speedIndex < 0 || speedIndex >= SPEEDS.length) speedIndex = 0;
            restoredPosition = savedInstanceState.getLong(STATE_POSITION, 0L);
            hasRestoredState = true;
        }
        bindViews();
        bindActions();
        if (measurementId <= 0L) {
            showNotFound();
        } else {
            loadRecord();
        }
    }

    private void bindViews() {
        waveformView = (WaveformReplayView) findViewById(R.id.waveform_replay_view);
        seekBar = (SeekBar) findViewById(R.id.seek_waveform);
        channelCuff = (Button) findViewById(R.id.btn_channel_cuff);
        channelTemp = (Button) findViewById(R.id.btn_channel_temp);
        playButton = (Button) findViewById(R.id.btn_waveform_play);
        speedButton = (Button) findViewById(R.id.btn_waveform_speed);
        timeView = (TextView) findViewById(R.id.tv_waveform_time);
        alarmCountView = (TextView) findViewById(R.id.tv_detail_alarm_count);
        alarmsContainer = (LinearLayout) findViewById(R.id.ll_detail_alarms);
        scrollView = (ScrollView) findViewById(R.id.scroll_detail);
        progress = (ProgressBar) findViewById(R.id.progress_detail);
        stateView = (TextView) findViewById(R.id.tv_detail_state);
    }

    private void bindActions() {
        findViewById(R.id.btn_detail_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        stateView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (measurementId > 0L) loadRecord();
            }
        });
        channelCuff.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { selectMode(WaveformReplayView.MODE_CUFF); }
        });
        channelTemp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { selectMode(WaveformReplayView.MODE_TEMPERATURE); }
        });
        playButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { togglePlayback(); }
        });
        speedButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                speedIndex = (speedIndex + 1) % SPEEDS.length;
                if (playing) lastTickMs = SystemClock.elapsedRealtime();
                updatePlaybackUi();
            }
        });
        waveformView.setOnSeekListener(new WaveformReplayView.OnSeekListener() {
            @Override
            public void onSeekByTouch(long position, long duration) {
                if (playing) lastTickMs = SystemClock.elapsedRealtime();
                setPlaybackPosition(position);
            }
        });
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progressValue, boolean fromUser) {
                if (!fromUser || suppressSeekCallback) return;
                long duration = waveformView.getDurationMs();
                long target = duration <= 0L ? 0L
                        : Math.round(duration * (progressValue / 1000.0));
                if (playing) lastTickMs = SystemClock.elapsedRealtime();
                setPlaybackPosition(target);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                wasPlayingBeforeScrub = playing;
                if (playing) pausePlayback();
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (wasPlayingBeforeScrub && durationForPlayback() > 0L
                        && positionMs < waveformView.getDurationMs()) {
                    startPlayback();
                }
                wasPlayingBeforeScrub = false;
            }
        });
        updatePlaybackUi();
    }

    private void loadRecord() {
        showLoading();
        repository.loadRecordDetail(measurementId,
                new HealthRepository.Callback<RecordDetailData>() {
                    @Override
                    public void onSuccess(RecordDetailData value) {
                        if (isFinishing()) return;
                        if (value == null || value.getMeasurement() == null) {
                            showNotFound();
                        } else {
                            bindRecord(value);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (isFinishing()) return;
                        logger.error("RecordDetail", "load record detail failed", error);
                        progress.setVisibility(View.GONE);
                        scrollView.setVisibility(View.GONE);
                        stateView.setVisibility(View.VISIBLE);
                        stateView.setText("记录加载失败：" + describe(error) + "\n\n点击此处重试。");
                    }
                });
    }

    private void showLoading() {
        progress.setVisibility(View.VISIBLE);
        scrollView.setVisibility(View.GONE);
        stateView.setVisibility(View.VISIBLE);
        stateView.setText("正在加载…");
    }

    private void showNotFound() {
        loaded = false;
        progress.setVisibility(View.GONE);
        scrollView.setVisibility(View.GONE);
        stateView.setVisibility(View.VISIBLE);
        stateView.setText("记录不存在或已被删除。\n请返回历史记录列表。");
    }

    private void bindRecord(RecordDetailData data) {
        loaded = true;
        progress.setVisibility(View.GONE);
        stateView.setVisibility(View.GONE);
        scrollView.setVisibility(View.VISIBLE);
        Measurement m = data.getMeasurement();
        ((TextView) findViewById(R.id.tv_detail_identity)).setText(
                "记录 #" + m.getId() + "  ·  " + DateRanges.formatDateTime(m.getMeasuredAt()));
        ((TextView) findViewById(R.id.tv_detail_fields)).setText(formatMeasurementFields(m));
        renderAlarms(data.getAlarms());
        bindWaveforms(data.getWaveforms());
    }

    private String formatMeasurementFields(Measurement m) {
        return "记录 ID：" + m.getId() + "\n"
                + "患者 ID：" + (m.getPatientId() == null || m.getPatientId().trim().length() == 0
                ? "未登记（预留字段）" : m.getPatientId()) + "\n"
                + "测量时间：" + DateRanges.formatDateTime(m.getMeasuredAt()) + "\n"
                + "写入时间：" + DateRanges.formatDateTime(m.getCreatedAt()) + "\n"
                + "体温 T1：" + String.format(Locale.US, "%.1f °C", m.getTemp1())
                + "（导联状态：" + (m.isTemp1Lead() ? "正常" : "脱落") + "）\n"
                + "体温 T2：" + String.format(Locale.US, "%.1f °C", m.getTemp2())
                + "（导联状态：" + (m.isTemp2Lead() ? "正常" : "脱落") + "）\n"
                + "收缩压：" + m.getSys() + " mmHg    舒张压：" + m.getDia() + " mmHg\n"
                + "平均压：" + m.getMap() + " mmHg    脉率：" + m.getPulseRate() + " 次/分\n"
                + "血压有效结果：" + (m.hasNibp() ? "是" : "否（本次不参与血压统计与阈值分级）");
    }

    private void renderAlarms(List<AlarmRecord> alarms) {
        alarmsContainer.removeAllViews();
        alarmCountView.setText(alarms.size() + " 条");
        if (alarms.isEmpty()) {
            alarmsContainer.addView(messageView("本次记录没有关联报警。",
                    ContextCompat.getColor(this, R.color.ui_text_secondary)));
            return;
        }
        for (AlarmRecord alarm : alarms) {
            TextView item = new TextView(this);
            item.setTextSize(14f);
            item.setTextColor(ContextCompat.getColor(this, R.color.ui_text_primary));
            item.setLineSpacing(0f, 1.15f);
            item.setBackgroundResource(R.drawable.ui_input);
            item.setPadding(dp(10), dp(8), dp(10), dp(8));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(8);
            item.setLayoutParams(params);
            item.setText("报警 #" + alarm.getId() + "  ·  " + DateRanges.formatTime(alarm.getAlarmAt())
                    + "  ·  " + AlarmLabels.displayName(alarm.getAlarmType()) + "\n"
                    + "类型 " + alarm.getAlarmType() + "    分级 " + AlarmLabels.gradeLabel(alarm.getGrade())
                    + "    确认状态 " + (alarm.isAcknowledged() ? "已确认" : "未确认") + "\n"
                    + "参数 " + formatNumber(alarm.getParamValue()) + " " + alarm.getUnit()
                    + "    阈值 " + formatNumber(alarm.getThresholdValue()) + " " + alarm.getUnit() + "\n"
                    + "关联记录 #" + alarm.getMeasurementId() + "\n"
                    + alarm.getMessage());
            alarmsContainer.addView(item);
        }
    }

    private TextView messageView(String text, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(14f);
        view.setPadding(0, dp(8), 0, dp(6));
        return view;
    }

    private void bindWaveforms(List<WaveformSample> waveforms) {
        waveformView.setData(waveforms);
        int cuff = waveformView.getCuffCount();
        int temp1 = waveformView.getTemp1Count();
        int temp2 = waveformView.getTemp2Count();
        ((TextView) findViewById(R.id.tv_waveform_samples)).setText(
                "采样点  CUFF " + cuff + " · T1 " + temp1 + " · T2 " + temp2);

        boolean any = cuff + temp1 + temp2 > 0;
        channelCuff.setEnabled(cuff > 0);
        channelTemp.setEnabled(temp1 + temp2 > 0);
        boolean playable = any && waveformView.getDurationMs() > 0L;
        seekBar.setEnabled(playable);
        playButton.setEnabled(playable);
        speedButton.setEnabled(playable);

        int wanted = (hasRestoredState ? mode : (waveformView.hasCuffData()
                ? WaveformReplayView.MODE_CUFF : WaveformReplayView.MODE_TEMPERATURE));
        if (!waveformView.hasDataForMode(wanted)) {
            wanted = waveformView.hasCuffData()
                    ? WaveformReplayView.MODE_CUFF : WaveformReplayView.MODE_TEMPERATURE;
        }
        mode = wanted;
        waveformView.setMode(mode);
        styleChannelButtons();
        setPlaybackPosition(hasRestoredState ? restoredPosition : 0L);
        hasRestoredState = false;
    }

    private void selectMode(int selectedMode) {
        if (!loaded) return;
        if (!waveformView.hasDataForMode(selectedMode)) {
            Toast.makeText(this, selectedMode == WaveformReplayView.MODE_CUFF
                    ? "本次记录没有袖带压波形" : "本次记录没有双通道体温波形", Toast.LENGTH_SHORT).show();
            return;
        }
        mode = selectedMode;
        waveformView.setMode(mode);
        styleChannelButtons();
    }

    private void styleChannelButtons() {
        styleChannel(channelCuff, mode == WaveformReplayView.MODE_CUFF);
        styleChannel(channelTemp, mode == WaveformReplayView.MODE_TEMPERATURE);
    }

    private void styleChannel(Button button, boolean selected) {
        button.setBackgroundResource(selected
                ? R.drawable.ui_button_primary : R.drawable.ui_button_secondary);
        button.setTextColor(ContextCompat.getColor(this,
                selected ? R.color.ui_on_navy : R.color.ui_primary));
        button.setAlpha(button.isEnabled() ? 1f : 0.45f);
    }

    private long durationForPlayback() {
        return waveformView == null ? 0L : waveformView.getDurationMs();
    }

    private void setPlaybackPosition(long target) {
        waveformView.setPositionMs(target);
        positionMs = waveformView.getPositionMs();
        long duration = durationForPlayback();
        suppressSeekCallback = true;
        seekBar.setProgress(duration <= 0L ? 0
                : (int) Math.round(positionMs * 1000.0 / duration));
        suppressSeekCallback = false;
        updatePlaybackUi();
    }

    private void updatePlaybackUi() {
        if (playButton == null) return;
        playButton.setText(playing ? "暂停" : "播放");
        speedButton.setText("倍速 " + SPEED_LABELS[speedIndex]);
        timeView.setText(formatClock(positionMs) + " / " + formatClock(durationForPlayback()));
    }

    private void togglePlayback() {
        if (playing) {
            pausePlayback();
        } else if (durationForPlayback() > 0L) {
            startPlayback();
        }
    }

    private void startPlayback() {
        long duration = durationForPlayback();
        if (duration <= 0L) return;
        if (positionMs >= duration) setPlaybackPosition(0L);
        playing = true;
        lastTickMs = SystemClock.elapsedRealtime();
        playbackHandler.removeCallbacks(playbackTick);
        playbackHandler.postDelayed(playbackTick, 33L);
        updatePlaybackUi();
    }

    private void pausePlayback() {
        playbackHandler.removeCallbacks(playbackTick);
        playing = false;
        updatePlaybackUi();
    }

    private void onPlaybackTick() {
        if (!playing) return;
        long now = SystemClock.elapsedRealtime();
        long delta = Math.max(0L, now - lastTickMs);
        lastTickMs = now;
        long next = positionMs + Math.round(delta * SPEEDS[speedIndex]);
        long duration = durationForPlayback();
        if (next >= duration) {
            setPlaybackPosition(duration);
            playing = false;
            updatePlaybackUi();
            return;
        }
        setPlaybackPosition(next);
        playbackHandler.postDelayed(playbackTick, 33L);
    }

    @Override
    protected void onPause() {
        if (playing) pausePlayback();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putLong(STATE_POSITION, positionMs);
        outState.putInt(STATE_SPEED_INDEX, speedIndex);
        outState.putInt(STATE_MODE, mode);
    }

    @Override
    protected void onDestroy() {
        playbackHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private static String formatClock(long millis) {
        long totalSeconds = Math.max(0L, millis) / 1000L;
        return String.format(Locale.US, "%02d:%02d", totalSeconds / 60L, totalSeconds % 60L);
    }

    private static String formatNumber(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.0001) {
            return String.valueOf(Math.round(value));
        }
        return String.format(Locale.US, "%.1f", value);
    }

    private static String describe(Throwable error) {
        if (error == null) return "未知错误";
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
