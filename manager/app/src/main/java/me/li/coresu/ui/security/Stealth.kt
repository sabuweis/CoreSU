package me.li.coresu.ui.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import me.li.coresu.Natives

object Stealth {
    fun kernelState(): Int = runCatching { Natives.stealthState() }.getOrDefault(-1)

    fun isEnabled(): Boolean = kernelState() == 1

    fun kernelHasStealthFeature(): Boolean = kernelState() >= 0

    fun kernelLooksOurs(): Boolean = runCatching { Natives.isManager }.getOrDefault(false)

    fun setEnabled(enabled: Boolean): Boolean =
        runCatching { Natives.stealthSet(enabled) }.getOrDefault(false)

    fun setEnabledReporting(enabled: Boolean): String? {
        if (setEnabled(enabled)) return null
        val action = if (enabled) "开启" else "关闭"
        return when {
            kernelHasStealthFeature() ->
                "${action}隐身失败:本 App 现在没被内核认主。请重启设备,或卸载另一个管理器后再试"
            kernelLooksOurs() -> "内核太旧,不支持隐身模式"
            else -> "内核不是 CoreSU(当前 root 由别的方案提供):请重启设备,或卸载另一个 root 管理器后再试"
        }
    }
}

fun restartUiFresh(context: Context) {
    val activity = context.findActivity()
    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
        activity?.recreate()
    }, 300)
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
