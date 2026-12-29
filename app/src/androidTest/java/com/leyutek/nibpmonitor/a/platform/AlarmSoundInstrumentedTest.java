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
    public void bundledAlarmMp3PlaysExactlyTwiceThenStops() throws Exception {
        Context context = InstrumentationRegistry.getTargetContext();
        AlarmSoundPlayer player = new AlarmSoundPlayer(context);
        try {
            assertTrue("bundled alarm_sound.mp3 could not be created/started", player.play());
            Thread.sleep(200L);
            assertTrue("alarm sound should be playing", player.isPlaying());
            // 素材约 3.7 s：一遍结束后应自动开始第二遍。
            Thread.sleep(4_000L);
            assertTrue("alarm sound should still be playing its second pass", player.isPlaying());
            // 两遍总时长约 7.4 s；再等 4 s 后应停止并释放，证明不是无限循环。
            Thread.sleep(4_000L);
            assertFalse("alarm sound should stop after two complete plays", player.isPlaying());
        } finally {
            player.release();
        }
        assertFalse(player.isPlaying());
    }
}
