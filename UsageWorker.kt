package com.example.datamonitor

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

class UsageWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        UsageChecker.checkAndNotify(applicationContext)
        return Result.success()
    }
}
