package com.sukisu.nova.ui.security

import android.content.Context

/**
 * CoreSU 隐身在 App 侧的持久标志。
 *
 * 为什么不直接查组件状态判断「现在是不是隐身中」：包更新（MY_PACKAGE_REPLACED）会把
 * 所有 component 的 enabled 状态重置回 manifest 默认值，而 manifest 里 MainActivity
 * 本来就没有 MAIN/LAUNCHER、所有 alias 都是 `enabled="false"`。也就是说更新后的瞬间
 * 「全部组件都禁用」既可能是隐身，也可能是刚刚更新完还没恢复，两者无法区分。
 *
 * 所以用这个标志显式记录意图：
 *   - 开启隐身时写 true
 *   - 暗门恢复时写 false
 *   - AppIconUpdateReceiver / KernelSUApplication 的背景修复**只在 false 时**恢复图标
 */
object StealthFlags {
    private const val PREF = "coresu_stealth"
    private const val KEY_ICON_HIDDEN = "icon_hidden"

    fun isIconHidden(context: Context): Boolean = runCatching {
        context.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getBoolean(KEY_ICON_HIDDEN, false)
    }.getOrDefault(false)

    /**
     * 用 `commit()` 而不是 `apply()`：写完紧接着就要改 component 状态、
     * 甚至可能杀进程，异步落盘有丢的风险。
     */
    fun setIconHidden(context: Context, hidden: Boolean) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ICON_HIDDEN, hidden)
                .commit()
        }
    }
}
