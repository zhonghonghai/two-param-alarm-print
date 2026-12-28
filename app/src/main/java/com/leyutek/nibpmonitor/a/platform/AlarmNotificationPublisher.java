package com.leyutek.nibpmonitor.a.platform;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.leyutek.nibpmonitor.MainActivity;
import com.leyutek.nibpmonitor.R;
import com.leyutek.nibpmonitor.a.alarm.RealtimeAlert;
import com.leyutek.nibpmonitor.resource.AppLogger;
import com.leyutek.nibpmonitor.resource.PermissionHelper;
import com.leyutek.nibpmonitor.resource.PermissionKind;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 分工 A：实时提醒（连续 N 次/复测提醒）的状态栏系统通知。
 * 权限经 C 的 PermissionHelper/PermissionKind.NOTIFICATION 判断，日志写 AppLogger。
 * 这里只负责通知展示，不是 B 的报警表落库；持久化由 ModuleAAlarmRecorder → insertSession 完成。
 */
public final class AlarmNotificationPublisher {

    public static final String CHANNEL_ID = "vital_alarm";
    private static final String CHANNEL_NAME = "生命体征报警";
    private static final String LOG_TAG = "A-Alarm";
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1000);

    private AlarmNotificationPublisher() {
    }

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || manager.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("体温/血压/脉搏阈值报警与复测提醒");
        channel.enableVibration(false);
        manager.createNotificationChannel(channel);
    }

    /** @return true=已提交给通知服务；false=通知权限未授予/服务不可用，应保留应用内弹窗并降级提示。 */
    public static boolean publish(Context context, RealtimeAlert alert) {
        ensureChannel(context);
        if (!PermissionHelper.isGranted(context, PermissionKind.NOTIFICATION)) {
            AppLogger.getInstance(context).warn(LOG_TAG,
                    "通知权限未授予，状态栏通知降级为仅应用内弹窗: " + alert.title);
            return false;
        }
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            AppLogger.getInstance(context).warn(LOG_TAG, "NotificationManager 不可用，跳过状态栏通知");
            return false;
        }
        Intent intent = new Intent(context, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(context, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(context);
            builder.setPriority(Notification.PRIORITY_HIGH);
        }
        builder.setSmallIcon(R.drawable.ic_stat_vital_alarm)
                .setContentTitle(alert.title)
                .setContentText(alert.message)
                .setStyle(new Notification.BigTextStyle().bigText(alert.message))
                .setWhen(alert.eventTimeMs)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        manager.notify(NEXT_ID.getAndIncrement(), builder.build());
        return true;
    }
}
