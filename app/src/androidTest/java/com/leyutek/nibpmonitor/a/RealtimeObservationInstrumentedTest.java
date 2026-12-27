package com.leyutek.nibpmonitor.a;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.service.notification.StatusBarNotification;
import android.support.test.InstrumentationRegistry;
import android.support.test.runner.AndroidJUnit4;
import android.support.v4.content.ContextCompat;
import android.widget.TextView;

import com.leyutek.nibpmonitor.MainActivity;
import com.leyutek.nibpmonitor.R;
import com.leyutek.nibpmonitor.a.model.NibpReading;
import com.leyutek.nibpmonitor.a.model.TemperatureReading;
import com.leyutek.nibpmonitor.resource.AppLogger;
import com.leyutek.nibpmonitor.resource.PermissionHelper;
import com.leyutek.nibpmonitor.resource.PermissionKind;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 分工 A：在真实 Activity 上的仪器测试。
 *
 * <p>不连接蓝牙设备，直接调用 A 对外入口 handleNewTemperatureReading/handleNewNibpReading
 * 注入标准化读数，验证“辅助计算 → 实时观察色标/分级文字 → 报警弹窗/通知/入库调用”的
 * 真实 Android 视图与通知服务。需要已连接的模拟器/真机运行 connectedDebugAndroidTest。</p>
 */
@RunWith(AndroidJUnit4.class)
public class RealtimeObservationInstrumentedTest {

    private MainActivity activity;

    @Before
    public void setUp() throws Exception {
        NotificationManager oldNm = (NotificationManager) InstrumentationRegistry
                .getTargetContext().getSystemService(Context.NOTIFICATION_SERVICE);
        if (oldNm != null) {
            oldNm.cancelAll(); // 清掉上一个测试用例留下的状态栏通知，避免遮挡截图/干扰断言
        }
        Intent intent = new Intent(InstrumentationRegistry.getTargetContext(), MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity = (MainActivity) InstrumentationRegistry.getInstrumentation().startActivitySync(intent);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        Thread.sleep(600); // 等首帧绘制完成，否则 UiAutomation 截图可能拿到启动前的桌面残帧
        if (Build.VERSION.SDK_INT >= 33
                && !PermissionHelper.isGranted(activity, PermissionKind.NOTIFICATION)) {
            // POST_NOTIFICATIONS 运行时权限：测试环境用 UiAutomation 授予，使系统通知路径可验证。
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .grantRuntimePermission(activity.getPackageName(),
                            "android.permission.POST_NOTIFICATIONS");
            Thread.sleep(500);
        }
    }

    @After
    public void tearDown() throws Exception {
        if (activity != null) {
            final MainActivity toFinish = activity;
            InstrumentationRegistry.getInstrumentation().runOnMainSync(new Runnable() {
                @Override public void run() {
                    toFinish.finish();
                }
            });
            activity = null;
        }
        NotificationManager nm = (NotificationManager) InstrumentationRegistry
                .getTargetContext().getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancelAll();
        }
        Thread.sleep(300);
    }

    private void feedTemperature(final double t1, final double t2,
                                 final boolean lead1, final boolean lead2, final long atMs) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(new Runnable() {
            @Override public void run() {
                activity.handleNewTemperatureReading(new TemperatureReading(
                        1L, atMs, t1, t2, lead1, lead2));
            }
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private void feedNibp(final int sys, final int dia, final int map, final long atMs) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(new Runnable() {
            @Override public void run() {
                activity.handleNewNibpReading(new NibpReading(1L, atMs, sys, dia, map, true));
            }
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private TextView text(int id) {
        return (TextView) activity.findViewById(id);
    }

    private void saveScreenshot(String name) throws Exception {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        Thread.sleep(500);
        // 丢弃一张可能滞后的帧，再取当前画面。
        InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        Thread.sleep(200);
        Bitmap bitmap = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull("screenshot bitmap", bitmap);
        File dir = activity.getExternalFilesDir(null);
        if (dir == null) {
            dir = activity.getFilesDir();
        }
        File out = new File(dir, name);
        FileOutputStream fos = new FileOutputStream(out);
        try {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos);
        } finally {
            fos.close();
        }
        assertTrue("screenshot saved", out.length() > 0);
    }

    @Test
    public void realtimeView_rendersGradeTextColorsAndFormulaFallback() throws Exception {
        int normal = ContextCompat.getColor(activity, R.color.a_grade_normal);
        int high = ContextCompat.getColor(activity, R.color.a_grade_high);
        int critical = ContextCompat.getColor(activity, R.color.a_grade_critical);
        int neutral = ContextCompat.getColor(activity, R.color.a_grade_neutral);

        // 正常体温 + 正常血压（设备 MAP=90）
        feedTemperature(36.5, 36.4, true, true, 1000);
        feedNibp(118, 76, 90, 2000);
        assertEquals("36.5", text(R.id.text_t1).getText().toString());
        assertEquals("36.4", text(R.id.text_t2).getText().toString());
        assertEquals("T1  体温正常", text(R.id.a_text_t1_grade).getText().toString());
        assertEquals(normal, text(R.id.text_t1).getCurrentTextColor());
        assertEquals(normal, text(R.id.a_text_t1_grade).getCurrentTextColor());
        assertEquals("血压  血压正常", text(R.id.a_text_bp_grade).getText().toString());
        assertEquals("118", text(R.id.text_sys).getText().toString());
        assertEquals("76", text(R.id.text_dia).getText().toString());
        assertEquals("90", text(R.id.text_map).getText().toString());
        assertEquals(normal, text(R.id.text_sys).getCurrentTextColor());
        assertEquals(normal, text(R.id.text_dia).getCurrentTextColor());
        assertEquals(normal, text(R.id.text_map).getCurrentTextColor());
        saveScreenshot("a_it_normal.png");

        // 白色示例原色已按等级改变：高血压2级橙色 + 温度偏高橙色。
        feedTemperature(38.2, 36.4, true, true, 3000);
        feedNibp(165, 102, 123, 4000);
        assertEquals("38.2", text(R.id.text_t1).getText().toString());
        assertEquals("T1  体温偏高", text(R.id.a_text_t1_grade).getText().toString());
        assertEquals(high, text(R.id.text_t1).getCurrentTextColor());
        assertEquals(high, text(R.id.a_text_t1_grade).getCurrentTextColor());
        // T2 仍按示例并行显示正常值，不参与判读。
        assertEquals("36.4", text(R.id.text_t2).getText().toString());
        assertEquals("血压  高血压2级", text(R.id.a_text_bp_grade).getText().toString());
        assertEquals("165", text(R.id.text_sys).getText().toString());
        assertEquals("102", text(R.id.text_dia).getText().toString());
        assertEquals("123", text(R.id.text_map).getText().toString());
        assertEquals(high, text(R.id.text_sys).getCurrentTextColor());
        assertEquals(high, text(R.id.text_dia).getCurrentTextColor());
        assertEquals(high, text(R.id.text_map).getCurrentTextColor());
        saveScreenshot("a_it_high_grade.png");

        // 高血压3级 → CRITICAL 红色/危重文字。
        feedNibp(185, 112, 134, 5000);
        assertEquals("血压  高血压3级（危重）", text(R.id.a_text_bp_grade).getText().toString());
        assertEquals(critical, text(R.id.text_sys).getCurrentTextColor());
        assertEquals(critical, text(R.id.a_text_bp_grade).getCurrentTextColor());
        assertEquals("185", text(R.id.text_sys).getText().toString());
        assertEquals("112", text(R.id.text_dia).getText().toString());
        assertEquals("134", text(R.id.text_map).getText().toString());

        // 设备没有给 MAP（0）：实时显示回退公式估算：120/80 → 80+(120-80)/3=93。
        feedNibp(120, 80, 0, 6000);
        assertEquals("93", text(R.id.text_map).getText().toString());
        assertEquals("血压  血压正常", text(R.id.a_text_bp_grade).getText().toString());

        // T1 导联脱落：无效、不保留旧分级色标；T2 仍正常显示。
        feedTemperature(0.0, 36.4, false, true, 7000);
        assertEquals("--", text(R.id.text_t1).getText().toString());
        assertEquals("T1  无有效读数", text(R.id.a_text_t1_grade).getText().toString());
        assertEquals(neutral, text(R.id.text_t1).getCurrentTextColor());
        assertEquals(neutral, text(R.id.a_text_t1_grade).getCurrentTextColor());
        assertEquals("36.4", text(R.id.text_t2).getText().toString());
        assertEquals(activity.getString(R.string.temp_lead2_on),
                text(R.id.text_temp2_lead).getText().toString());
        saveScreenshot("a_it_lead_off.png");
    }

    @Test
    public void threeConsecutiveHighTemperatures_triggerDialogNotificationAndAutoSave() throws Exception {
        // 确保通知权限已授予（若设备组合无法弹授权框，测试环境直接授权以验证系统通知路径）。
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .grantRuntimePermission(activity.getPackageName(),
                            "android.permission.POST_NOTIFICATIONS");
            Thread.sleep(500);
        }
        assertTrue(PermissionHelper.isGranted(activity, PermissionKind.NOTIFICATION));

        // 用贴近当前系统时间的 measuredAt；否则引擎会把“很久以前”的触发立即补发复测提醒。
        final long base = System.currentTimeMillis();
        feedTemperature(38.2, 36.4, true, true, base + 1000);
        feedTemperature(38.2, 36.4, true, true, base + 2000);
        assertEquals("T1  体温偏高", text(R.id.a_text_t1_grade).getText().toString());
        assertEquals(android.view.View.GONE, text(R.id.a_text_alarm_banner).getVisibility());

        feedTemperature(38.2, 36.4, true, true, base + 3000);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        Thread.sleep(500);

        // 实时页持续报警条出现，包含触发原因与连续次数。
        assertEquals(android.view.View.VISIBLE, text(R.id.a_text_alarm_banner).getVisibility());
        String banner = text(R.id.a_text_alarm_banner).getText().toString();
        assertTrue(banner.contains("体温报警"));
        assertTrue(banner.contains("38.2"));
        assertTrue(banner.contains("已连续 3 次异常"));
        saveScreenshot("a_it_alarm_dialog_high_temp.png");

        // 应用内弹窗由 AlertDialog 队列显示（通过 Window 标题/窗口泄漏工具不可直接读，用窗口状态反射确认）。
        Field dialogField = MainActivity.class.getDeclaredField("mActiveAlarmDialog");
        dialogField.setAccessible(true);
        Object dialog = dialogField.get(activity);
        assertNotNull("应用内报警弹窗应已显示", dialog);
        Method isShowing = dialog.getClass().getMethod("isShowing");
        assertTrue("应用内报警弹窗应处于显示状态", Boolean.TRUE.equals(isShowing.invoke(dialog)));

        // 状态栏系统通知已通过 C 的 PermissionHelper 授权后发出。
        NotificationManager nm = (NotificationManager) activity.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean foundNotification = false;
        StringBuilder titles = new StringBuilder();
        for (StatusBarNotification sbn : nm.getActiveNotifications()) {
            Notification n = sbn.getNotification();
            CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
            titles.append(title).append("; ");
            if (title != null && title.toString().contains("体温报警")) {
                foundNotification = true;
                assertTrue(n.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("38.2"));
            }
        }
        assertTrue("应在状态栏通知中找到体温报警，实际: " + titles, foundNotification);

        // AppLogger 记录报警事件；入库接口被调用并返回 recordId=1（内存替身仅验证调用，不是正式存储）。
        String log = AppLogger.getInstance(activity).readRecent(80);
        assertTrue("日志应记录报警事件", log.contains("TEMPERATURE_HIGH"));
        assertTrue("日志应记录自动保存 recordId=1", log.contains("recordId=1"));
        assertTrue("日志应记录 type=TEMPERATURE_HIGH", log.contains("type=TEMPERATURE_HIGH"));

        // 正常读数：异常周期解除，持续报警条消失。
        feedTemperature(36.5, 36.4, true, true, base + 4000);
        assertEquals(android.view.View.GONE, text(R.id.a_text_alarm_banner).getVisibility());
        assertEquals("T1  体温正常", text(R.id.a_text_t1_grade).getText().toString());

        // 关闭应用内弹窗。
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        Thread.sleep(300);
    }

    @Test
    public void highBloodPressureGradeAndConfigChangeRerender() throws Exception {
        int lowTempColor = ContextCompat.getColor(activity, R.color.a_grade_low);
        feedTemperature(35.5, 36.4, true, true, 1000);
        assertEquals("T1  体温偏低", text(R.id.a_text_t1_grade).getText().toString());
        assertEquals(lowTempColor, text(R.id.text_t1).getCurrentTextColor());

        feedNibp(165, 102, 123, 2000);
        assertEquals("血压  高血压2级", text(R.id.a_text_bp_grade).getText().toString());

        // 通过 C 的 ConfigManager 保存一份自定义阈值快照，再回实时页触发 onResume 重算。
        com.leyutek.nibpmonitor.config.ConfigManager manager =
                com.leyutek.nibpmonitor.config.ConfigManager.getInstance(activity);
        com.leyutek.nibpmonitor.config.AppConfig original = manager.getConfig();
        com.leyutek.nibpmonitor.config.AppConfig custom = original.toBuilder()
                .temperatureLowC(34.0)
                .temperatureHighC(38.0)
                .systolicGrade1MinMmHg(170).systolicGrade2MinMmHg(180).systolicGrade3MinMmHg(190)
                .diastolicGrade1MinMmHg(110).diastolicGrade2MinMmHg(115).diastolicGrade3MinMmHg(120)
                .consecutiveAbnormalCount(2)
                .retestIntervalMinutes(2)
                .build();
        try {
            assertTrue(manager.validateConfig(custom).isValid());
            assertTrue(manager.saveConfig(custom).isSuccess());
            final Method refresh = MainActivity.class.getDeclaredMethod("refreshConfigIfChanged");
            refresh.setAccessible(true);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(new Runnable() {
                @Override public void run() {
                    try {
                        refresh.invoke(activity);
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            // 已有 35.5℃ 现在高于自定义低限34.0 → 原偏低立即按新快照重算为正常。
            assertEquals("T1  体温正常", text(R.id.a_text_t1_grade).getText().toString());
            assertEquals(ContextCompat.getColor(activity, R.color.a_grade_normal),
                    text(R.id.text_t1).getCurrentTextColor());
            // 已有 165/102 未达自定义1级线170/110 → 正常。
            assertEquals("血压  血压正常", text(R.id.a_text_bp_grade).getText().toString());
        } finally {
            manager.saveConfig(original);
        }
    }
}
