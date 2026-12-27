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
import com.leyutek.nibpmonitor.a.alarm.AlarmEvent;
import com.leyutek.nibpmonitor.resource.AppLogger;
import com.leyutek.nibpmonitor.resource.PermissionHelper;
import com.leyutek.nibpmonitor.resource.PermissionKind;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 分工 A：状态栏系统通知（Android 通知服务封装）。
 *
 * <p>权限统一经 C 的 {@link PermissionHelper} / {@link PermissionKind#NOTIFICATION} 判断，
 * 日志统一写 C 的 {@link AppLogger}；A 不再直接调用 checkSelfPermission/requestPermissions。</p>
 *
 * <p>项目保持 compileSdk/targetSdk 28，所以不能引用 API 33 才有的编译常量：
 * 这里只使用 API 28 的 Notification.Builder / NotificationChannel API，并在 API 24/25
 * 走无渠道的旧 Builder 路径。POST_NOTIFICATIONS 的运行时判断由 C 的 PermissionPolicy 处理。</p>
 */
public final class AlarmNotificationPublisher {

    public static final String CHANNEL_ID = "vital_alarm";
    private static final String CHANNEL_NAME = "生命体征报警";
    private static final String LOG_TAG = "A-Alarm";
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1000);

    private AlarmNotificationPublisher() {
    }

    /** 创建报警通知渠道（API 26+；API 24/25 不需要）。 */
    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = (NotificationManager) context.getSystemService(
                Context.NOTIFICATION_SERVICE);
        if (manager == null || manager.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("体温/血压阈值报警与复测提醒");
        // 简化版不做提示音/震动精细化配置，使用系统渠道默认行为。
        channel.enableVibration(false);
        manager.createNotificationChannel(channel);
    }

    /**
     * 发送一条状态栏系统通知；同一 AlarmEvent 只由 AlarmDispatcher 调用一次。
     *
     * @return true=已提交给 NotificationManager；false=通知权限未授予或服务不可用，调用方应保留
     *         应用内弹窗并做降级提示。
     */
    public static boolean publish(Context context, AlarmEvent event) {
        ensureChannel(context);
        if (!PermissionHelper.isGranted(context, PermissionKind.NOTIFICATION)) {
            AppLogger.getInstance(context).warn(LOG_TAG,
                    "通知权限未授予，跳过状态栏通知: " + event.title + " -> " + event.message);
            return false;
        }
        NotificationManager manager = (NotificationManager) context.getSystemService(
                Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            AppLogger.getInstance(context).warn(LOG_TAG, "NotificationManager 不可用，跳过状态栏通知");
            return false;
        }

        Intent intent = new Intent(context, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(context, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(context);
            builder.setPriority(Notification.PRIORITY_HIGH);
        }
        builder.setSmallIcon(R.drawable.ic_stat_vital_alarm)
                .setContentTitle(event.title)
                .setContentText(event.message)
                .setStyle(new Notification.BigTextStyle().bigText(event.message))
                .setWhen(event.eventTimeMs)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        manager.notify(NEXT_ID.getAndIncrement(), builder.build());
        return true;
    }
}
