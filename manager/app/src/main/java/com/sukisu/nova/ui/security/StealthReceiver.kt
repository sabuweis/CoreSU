package com.sukisu.nova.ui.security

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.sukisu.nova.Natives
import com.sukisu.nova.R

/**
 * CoreSU 隐身暗门的第一步：接拨号盘密令。
 *
 * 用户在电话里拨 `##70707##`，系统把 `android.provider.Telephony.SECRET_CODE`
 * 广播过来（host 是 manifest 里写死的 70707），这里负责把 [StealthUnlockActivity]
 * 叫起来让用户输真密钥。
 *
 * 为什么不能只用 startActivity（这是原先的实现，也是"拨了码没反应"的原因）：
 * Android 10 起禁止后台启动 Activity（BAL），API 31+ 默认直接拒绝。广播接收器
 * 就是后台，startActivity 会被系统静默丢掉 —— 不抛异常、不打日志、屏幕上什么
 * 都不出现。所以这里分两步走：
 *
 *   1) 先试一次 startActivity：部分 ROM 放行、或管理器此刻恰好有可见窗口时能成；
 *   2) 不管成没成，都发一条通知。用户点通知是 BAL 白名单里的通道，最可靠，
 *      而且不用申请任何敏感权限（只要 POST_NOTIFICATIONS）。
 *
 * 两条都不可用（通知权限被拒 + BAL 被拦）时什么也不做，此时用户仍能直接打开
 * 管理器：内核隐身**不隐藏桌面图标**，App 一直能打开，页面里的开关就是主救回路径。
 * 暗门只是"图标被藏"这类极端情况下的保险，不是主路径。
 *
 * 静默规则：不在隐身状态时完全静默 —— 不弹窗、不发通知、不打日志。
 * 否则任何人拨一次 70707 就能判定这台机器装了 CoreSU。
 */
class StealthReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SECRET_CODE) return
        if (!isStealthActive(context)) return

        val target = Intent(context, StealthUnlockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        runCatching { context.startActivity(target) }
            .onFailure { Log.w(TAG, "direct launch refused by BAL", it) }

        runCatching { postNotification(context, target) }
            .onFailure { Log.w(TAG, "notification fallback failed", it) }
    }

    /**
     * 隐身状态的真源是内核档位（磁盘 `/data/adb/ksu/stealth`，清 App 数据也不会丢）。
     * 图标标志只作兜底：内核读不到时（旧内核 / 扩展未注册）它才可能为真。
     */
    private fun isStealthActive(context: Context): Boolean {
        val level = runCatching { Natives.stealthGetLevel() }.getOrDefault(0)
        if (level > 0) return true
        return StealthFlags.isIconHidden(context)
    }

    private fun postNotification(context: Context, target: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            nm.getNotificationChannel(CHANNEL_ID) == null
        ) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.stealth_unlock_channel),
                    NotificationManager.IMPORTANCE_HIGH,
                )
            )
        }

        val contentIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            target,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle(context.getString(R.string.stealth_unlock_notification_title))
            .setContentText(context.getString(R.string.stealth_unlock_notification_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .build()

        nm.notify(NOTIFICATION_ID, notification)
    }

    private companion object {
        const val TAG = "CoreSU-Stealth"
        const val ACTION_SECRET_CODE = "android.provider.Telephony.SECRET_CODE"
        const val CHANNEL_ID = "coresu_stealth_unlock"
        const val NOTIFICATION_ID = 70707
        const val REQUEST_CODE = 70707
    }
}
