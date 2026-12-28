package com.leyutek.nibpmonitor.a.platform;

import android.content.Context;
import android.support.test.InstrumentationRegistry;
import android.support.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 验证用户提供的报警 MP3 已随 APK 打包且 Android MediaPlayer 能实际解码/启动；
 * 不依赖蓝牙、传感器或通知权限，也不写入任何测量/报警数据。
 */
@RunWith(AndroidJUnit4.class)
public class AlarmSoundInstrumentedTest {

    @Test
    public void bundledAlarmMp3LoopsUntilReleased() throws Exception {
        Context context = InstrumentationRegistry.getTargetContext();
        AlarmSoundPlayer player = new AlarmSoundPlayer(context);
        try {
            assertTrue("bundled alarm_sound.mp3 could not be created/started", player.play());
            Thread.sleep(200L);
            assertTrue("alarm sound should be playing", player.isPlaying());
            // 素材约 3.7 s；越过一遍时长后仍在播放，证明已循环而不是只响一次。
            Thread.sleep(4_500L);
            assertTrue("alarm sound should still be looping after one clip length", player.isPlaying());
        } finally {
            player.release();
        }
        assertFalse(player.isPlaying());
    }
}
