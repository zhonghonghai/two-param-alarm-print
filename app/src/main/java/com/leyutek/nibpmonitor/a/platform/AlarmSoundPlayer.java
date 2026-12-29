package com.leyutek.nibpmonitor.a.platform;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;

import com.leyutek.nibpmonitor.R;
import com.leyutek.nibpmonitor.resource.AppLogger;

/**
 * 分工 A：实时报警的本地提示音播放器。
 *
 * <p>音频来自用户提供的 {@code res/raw/alarm_sound.mp3}（未重新编码）。在报警提醒产生时
 * 完整播放两遍后自动停止；新的报警会从头重新播放，配置重置或页面销毁时也会停止；不写入 alarm 表，也不修改
 * B 的持久化/报告链路。使用
 * {@link AudioAttributes#USAGE_ALARM}，遵循系统“闹钟”音量通道；播放失败只记录日志并返回
 * false，应用内弹窗与状态栏通知仍可独立降级工作。</p>
 *
 * <p>所有方法应在主线程调用（MainActivity 的 Handler/生命周期均满足）。</p>
 */
public final class AlarmSoundPlayer {
    private static final String TAG = "A-Alarm";
    private static final int PLAY_COUNT = 2;

    private final Context appContext;
    private final AppLogger logger;
    private MediaPlayer player;
    private int playsRemaining;

    public AlarmSoundPlayer(Context context) {
        if (context == null) throw new IllegalArgumentException("context == null");
        Context application = context.getApplicationContext();
        this.appContext = application == null ? context : application;
        this.logger = AppLogger.getInstance(this.appContext);
    }

    /**
     * 停止上一段提示音并从头播放当前提示音，共完整播放两遍。同一批多条报警由调用方合并为一次调用。
     *
     * @return true 表示 MediaPlayer 已成功创建并开始播放；false 表示解码/播放失败或资源不可用。
     */
    public boolean play() {
        release();
        MediaPlayer next = null;
        try {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            // create() 已同步 prepare；资源是随 APK 打包的本地 MP3，无需网络或存储权限。
            next = MediaPlayer.create(appContext, R.raw.alarm_sound, attributes, 0);
            if (next == null) {
                logger.warn(TAG, "报警提示音资源不可用，已跳过音频播放");
                return false;
            }
            final MediaPlayer started = next;
            started.setLooping(false);
            started.setVolume(1.0f, 1.0f);
            started.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mediaPlayer) {
                    if (player != started) return;
                    if (playsRemaining > 1) {
                        playsRemaining--;
                        try {
                            started.seekTo(0);
                            started.start();
                        } catch (RuntimeException e) {
                            logger.error(TAG, "报警提示音第二遍播放失败", e);
                            releaseFinished(started);
                        }
                    } else {
                        releaseFinished(started);
                    }
                }
            });
            started.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mediaPlayer, int what, int extra) {
                    logger.warn(TAG, "报警提示音播放错误: what=" + what + ", extra=" + extra);
                    releaseFinished(started);
                    return true;
                }
            });
            player = started;
            playsRemaining = PLAY_COUNT;
            started.start();
            logger.info(TAG, "报警提示音开始播放，共 2 遍，播完自动停止（使用 USAGE_ALARM 通道）");
            return true;
        } catch (RuntimeException e) {
            if (next != null) {
                if (player == next) {
                    player = null;
                    playsRemaining = 0;
                }
                try {
                    next.release();
                } catch (RuntimeException ignored) {
                    // 清理失败不覆盖原始播放异常。
                }
            }
            logger.error(TAG, "报警提示音启动失败，继续使用应用内弹窗/状态栏通知", e);
            return false;
        }
    }

    /** 当前是否仍在播放（主要用于测试/诊断）。 */
    public boolean isPlaying() {
        MediaPlayer current = player;
        if (current == null) return false;
        try {
            return current.isPlaying();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 停止并释放当前 MediaPlayer；页面销毁时调用，重复调用安全。 */
    public void release() {
        MediaPlayer current = player;
        player = null;
        playsRemaining = 0;
        if (current == null) return;
        try {
            if (current.isPlaying()) current.stop();
        } catch (RuntimeException ignored) {
            // 已结束/已释放的 MediaPlayer 直接进入 release 清理。
        }
        try {
            current.release();
        } catch (RuntimeException ignored) {
            // release 失败不向生命周期抛异常。
        }
    }

    private void releaseFinished(MediaPlayer finished) {
        if (player == finished) {
            player = null;
            playsRemaining = 0;
        }
        try {
            finished.release();
        } catch (RuntimeException ignored) {
            // 播放自然结束/错误回调只负责释放一次，忽略重复释放异常。
        }
    }
}
