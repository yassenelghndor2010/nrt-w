package com.example.datamonitor

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Calendar
import kotlin.math.min

object UsageChecker {

    private const val PREFS = "data_monitor"
    private const val KEY_LIMIT_MB = "limit_mb"
    private const val KEY_START_DAY = "start_day"
    private const val KEY_LAST_NOTIFIED_PERIOD = "last_notified_period"
    private const val CHANNEL_ID = "data_limit"

    fun getLimitMb(ctx: Context): Long =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LIMIT_MB, 0L)

    fun getStartDay(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_START_DAY, 1)

    fun saveSettings(ctx: Context, limitMb: Long, startDay: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LIMIT_MB, limitMb)
            .putInt(KEY_START_DAY, startDay.coerceIn(1, 31))
            .remove(KEY_LAST_NOTIFIED_PERIOD) // السماح بإشعار جديد بعد تغيير الحد
            .apply()
    }

    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            ctx.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** بداية فترة الفوترة الحالية (منتصف ليل يوم البداية). */
    fun periodStart(startDay: Int): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.get(Calendar.DAY_OF_MONTH) < startDay) cal.add(Calendar.MONTH, -1)
        cal.set(Calendar.DAY_OF_MONTH, min(startDay, cal.getActualMaximum(Calendar.DAY_OF_MONTH)))
        return cal.timeInMillis
    }

    /** إجمالي بيانات الجوال (تنزيل + رفع) بالبايت منذ بداية الفترة. */
    fun mobileBytesSince(ctx: Context, from: Long): Long {
        val nsm = ctx.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val bucket = nsm.querySummaryDev(
            ConnectivityManager.TYPE_MOBILE,
            null,
            from,
            System.currentTimeMillis()
        )
        return bucket.rxBytes + bucket.txBytes
    }

    fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024) String.format("%.2f GB", mb / 1024) else String.format("%.1f MB", mb)
    }

    /** تُستدعى من الـ Worker: تقارن الاستهلاك بالحد وترسل إشعاراً مرة واحدة لكل فترة. */
    fun checkAndNotify(ctx: Context) {
        val limitMb = getLimitMb(ctx)
        if (limitMb <= 0 || !hasUsageAccess(ctx)) return

        val start = periodStart(getStartDay(ctx))
        val used = mobileBytesSince(ctx, start)
        if (used < limitMb * 1024 * 1024) return

        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(KEY_LAST_NOTIFIED_PERIOD, 0L) == start) return // تم الإشعار مسبقاً

        notify(ctx, used, limitMb)
        prefs.edit().putLong(KEY_LAST_NOTIFIED_PERIOD, start).apply()
    }

    private fun notify(ctx: Context, usedBytes: Long, limitMb: Long) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "تنبيه حد الإنترنت", NotificationManager.IMPORTANCE_HIGH)
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("وصلت إلى حد استهلاك الإنترنت")
            .setContentText("استهلكت ${formatBytes(usedBytes)} من أصل $limitMb MB")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify(1001, n)
    }
}
