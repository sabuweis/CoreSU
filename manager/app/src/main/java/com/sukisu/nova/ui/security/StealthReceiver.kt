package com.sukisu.nova.ui.security

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.sukisu.nova.Natives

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
 *     真正的密钥在 App 私有存储 + `/data/adb/ksu/stealth_code`（见 [StealthCodes]）。
 *
 * "隐身状态"要按两条独立开关中的**任意一条**算：
 *   - 桌面图标被藏（[StealthFlags.isIconHidden]）
 *   - 内核档位 > 0（[Natives.stealthGetLevel]）
 * 只认图标那一条是错的：档位开着但图标还没藏（或图标已恢复而档位没归零）时，
 * 暗门会全静默，用户除了 root shell 就再也没有自救通道。
 */
class StealthReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SECRET_CODE) return
        if (!isStealthActive(context)) return

        runCatching {
            context.startActivity(
                Intent(context, StealthUnlockActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            Log.w(TAG, "无法拉起密令界面", it)
        }
    }

    /** 图标被藏 或 内核档位 > 0，都算"处于隐身状态"，都要能唤出密令界面。 */
    private fun isStealthActive(context: Context): Boolean {
        if (StealthFlags.isIconHidden(context)) return true
        return runCatching { Natives.stealthGetLevel() > 0 }.getOrDefault(false)
    }

    private companion object {
        const val TAG = "CoreSU-Stealth"
        const val ACTION_SECRET_CODE = "android.provider.Telephony.SECRET_CODE"
    }
}
