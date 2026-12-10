package com.sukisu.nova.ui.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import com.sukisu.nova.ui.MainActivity

/**
 * 隐身档位跨过 0 边界（开 → 关、关 → 开）就等于"本 App 是不是管理器"这件事整个变了。
 *
 * 光清 native 缓存（`Natives.invalidateInfoCache()`）和重建 root shell 还不够：
 * Compose 里已经算好的 state、ViewModel 里的 isManager/version 快照、
 * 各个 object 里的懒初始化，全都会留在这个进程里。与其满世界加刷新点，
 * 不如挂一个 AlarmManager 闹钟（由 system_server 触发，和本进程生死无关），
 * 再杀掉自己 —— 系统随后用**全新进程**冷启动 MainActivity，
 * 读到的一定是执行完档位变更之后的内核状态。
 */
fun relaunchInFreshProcess(context: Context, delayMs: Long = 400L) {
    val app = context.applicationContext
    val intent = Intent(app, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    val pending = PendingIntent.getActivity(
        app,
        REQUEST_CODE,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val am = app.getSystemService(AlarmManager::class.java)
    if (am != null) {
        val at = System.currentTimeMillis() + delayMs
        // setExact 在 Android 12+ 需要 SCHEDULE_EXACT_ALARM；没有就退回不精确的 set，
        // 晚几十毫秒拉起没有影响。
        runCatching { am.setExact(AlarmManager.RTC_WAKEUP, at, pending) }
            .recoverCatching { am.set(AlarmManager.RTC_WAKEUP, at, pending) }
            .onFailure { Log.w(TAG, "排程重启失败", it) }
    }
    Handler(Looper.getMainLooper()).postDelayed({
        Process.killProcess(Process.myPid())
    }, 120)
}

private const val TAG = "CoreSU-Relaunch"
private const val REQUEST_CODE = 70707
