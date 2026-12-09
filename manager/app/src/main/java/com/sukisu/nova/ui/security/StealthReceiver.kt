package com.sukisu.nova.ui.security

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * CoreSU 隐身暗门的第一步：接拨号盘密令。
 *
 * 用户在电话里拨 `##70707##`，系统把 `android.provider.Telephony.SECRET_CODE`
 * 广播过来（host 是 manifest 里写死的 70707），这里负责把 [StealthUnlockActivity]
 * 拉起来让用户输真密钥。
 *
 * 两条刻意为之的设计：
 *   - **不在隐身状态时完全静默**：不弹窗、不 Toast、不打日志。
 *     否则任何人拨一次 70707 就能探测出这台手机装了 CoreSU。
 *   - 70707 只是唤起码，写在 manifest 里改不了也不是秘密；
 *     真正的密钥在 `/data/adb/ksu/stealth_code`（见 [StealthCodes]）。
 */
class StealthReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SECRET_CODE) return
        if (!StealthFlags.isIconHidden(context)) return

        runCatching {
            context.startActivity(
                Intent(context, StealthUnlockActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            Log.w(TAG, "无法拉起密令界面", it)
        }
    }

    private companion object {
        const val TAG = "CoreSU-Stealth"
        const val ACTION_SECRET_CODE = "android.provider.Telephony.SECRET_CODE"
    }
}
