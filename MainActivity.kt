package com.example.datamonitor

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {

    private lateinit var usageText: TextView
    private lateinit var limitInput: EditText
    private lateinit var dayInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        usageText = TextView(this).apply { textSize = 20f; gravity = Gravity.CENTER }
        limitInput = EditText(this).apply {
            hint = "الحد بالميغابايت (مثال: 5000)"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        dayInput = EditText(this).apply {
            hint = "يوم بداية الفاتورة من الشهر (1-31)"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val saveBtn = Button(this).apply { text = "حفظ وبدء المراقبة" }
        val accessBtn = Button(this).apply { text = "منح إذن الوصول لبيانات الاستخدام" }
        val refreshBtn = Button(this).apply { text = "تحديث الاستهلاك الآن" }

        listOf(usageText, limitInput, dayInput, saveBtn, accessBtn, refreshBtn).forEach(root::addView)
        setContentView(root)

        limitInput.setText(UsageChecker.getLimitMb(this).takeIf { it > 0 }?.toString() ?: "")
        dayInput.setText(UsageChecker.getStartDay(this).toString())

        saveBtn.setOnClickListener {
            val limit = limitInput.text.toString().toLongOrNull()
            val day = dayInput.text.toString().toIntOrNull() ?: 1
            if (limit == null || limit <= 0) {
                Toast.makeText(this, "أدخل حداً صحيحاً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            UsageChecker.saveSettings(this, limit, day)
            scheduleWorker()
            requestNotificationPermission()
            refresh()
            Toast.makeText(this, "تم الحفظ، المراقبة تعمل", Toast.LENGTH_SHORT).show()
        }
        accessBtn.setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        refreshBtn.setOnClickListener { refresh() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        if (!UsageChecker.hasUsageAccess(this)) {
            usageText.text = "اضغط \"منح إذن الوصول\" ثم فعّل الإذن لهذا التطبيق"
            return
        }
        val start = UsageChecker.periodStart(UsageChecker.getStartDay(this))
        val used = UsageChecker.mobileBytesSince(this, start)
        val limit = UsageChecker.getLimitMb(this)
        usageText.text = "المستهلك: ${UsageChecker.formatBytes(used)}" +
            if (limit > 0) " / $limit MB" else ""
    }

    private fun scheduleWorker() {
        // أقل فترة يسمح بها WorkManager للمهام الدورية هي 15 دقيقة
        val req = PeriodicWorkRequestBuilder<UsageWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork("usage_check", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }
}
