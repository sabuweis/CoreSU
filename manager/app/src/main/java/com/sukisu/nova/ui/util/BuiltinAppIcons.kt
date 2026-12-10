package com.sukisu.nova.ui.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.sukisu.nova.R
import com.sukisu.nova.ui.MainActivity

@Immutable
data class BuiltinAppIcon(
    val id: String,
    @param:StringRes val nameRes: Int,
    @param:DrawableRes val iconRes: Int,
    @param:DrawableRes val foregroundRes: Int,
    
    val aliasClassName: String?,
)


object BuiltinAppIcons {
    const val DEFAULT_ID = "default"
    const val KERNELSU_ID = "kernelsu"
    const val LOGO_ID = "sukisu_logo"
    const val ZAKO_ID = "zako"

    private const val TAG = "BuiltinAppIcons"
    private val mainActivityName = MainActivity::class.java.name

    val all: List<BuiltinAppIcon> = listOf(
        BuiltinAppIcon(
            id = DEFAULT_ID,
            nameRes = R.string.app_icon_builtin_default,
            iconRes = R.mipmap.ic_launcher,
            foregroundRes = R.drawable.ic_launcher_foreground,
            aliasClassName = mainActivityName + "AliasDefault",
        ),
        BuiltinAppIcon(
            id = KERNELSU_ID,
            nameRes = R.string.app_icon_builtin_kernelsu,
            iconRes = R.mipmap.ic_launcher_alt,
            foregroundRes = R.drawable.ic_launcher_foreground_alt,
            aliasClassName = mainActivityName + "Alias",
        ),
        BuiltinAppIcon(
            id = LOGO_ID,
            nameRes = R.string.app_icon_builtin_logo,
            iconRes = R.mipmap.ic_launcher_logo,
            foregroundRes = R.drawable.ic_launcher_foreground_logo,
            aliasClassName = mainActivityName + "AliasLogo",
        ),
        BuiltinAppIcon(
            id = ZAKO_ID,
            nameRes = R.string.app_icon_builtin_zako,
            iconRes = R.mipmap.ic_launcher_zako,
            foregroundRes = R.drawable.ic_launcher_foreground_zako,
            aliasClassName = mainActivityName + "AliasZako",
        ),
    )

    fun find(id: String?): BuiltinAppIcon = all.firstOrNull { it.id == id } ?: all.first()

    
    fun apply(
        context: Context,
        icon: BuiltinAppIcon,
        dynamicColor: Boolean = false,
    ) {
        val pm = context.packageManager
        val main = ComponentName(context, mainActivityName)
        val selectedClass = componentClassName(icon, dynamicColor)
        val target = ComponentName(context, selectedClass)

        setEnabled(pm, main, true)
        setEnabled(pm, target, true)
        allAliasClassNames()
            .filter { it != selectedClass }
            .forEach { setEnabled(pm, ComponentName(context, it), false) }
    }

    /**
     * Applies [icon] only when the component states do not already match it.
     *
     * Call this only while the manager is not starting or visible. Switching launcher
     * components can restart the process on some ROMs, and disabling the alias that is
     * currently launching the task kills the first launch after an update — restore from
     * [com.sukisu.nova.data.repository.AppIconUpdateReceiver] or from the background
     * lifecycle callback in `KernelSUApplication` instead of from startup.
     */
    fun applyIfNeeded(
        context: Context,
        icon: BuiltinAppIcon,
        dynamicColor: Boolean = false,
    ) {
        if (!isApplied(context, icon, dynamicColor)) {
            apply(context, icon, dynamicColor)
        }
    }

    fun isApplied(
        context: Context,
        icon: BuiltinAppIcon,
        dynamicColor: Boolean = false,
    ): Boolean {
        val pm = context.packageManager
        if (!isComponentEnabled(pm, ComponentName(context, mainActivityName))) {
            return false
        }
        val selectedClass = componentClassName(icon, dynamicColor)
        return isComponentEnabled(pm, ComponentName(context, selectedClass)) && allAliasClassNames()
            .filter { it != selectedClass }
            .none { isComponentEnabled(pm, ComponentName(context, it)) }
    }

    /**
     * CoreSU 隐身：可见性总开关。
     *
     * `visible = false` 会把 MainActivity 本体和全部 8 个 icon alias 一起禁用
     * （4 个图标 × 动态/静态两套变体），桌面和抽屉里都找不到任何入口，
     * launcher 甚至拿不到一个 MAIN/LAUNCHER 组件。
     *
     * `visible = true` 等价于 [apply]，按 [icon] 恢复成正常的多入口状态。
     *
     * 注意：`visible = false` 之后 App 就再没有任何桌面入口。CoreSU 现在是彻底
     * 内核层的隐身（只撤回 GET_INFO 上报 + 拒掉管理器自己的 root），桌面图标
     * 从不隐藏，所以这里只有 `visible = true` 一条路径在用；`false` 保留给
     * 自定义图标包重建入口时使用。
     */
    fun setVisible(
        context: Context,
        visible: Boolean,
        icon: BuiltinAppIcon = find(DEFAULT_ID),
        dynamicColor: Boolean = false,
    ) {
        if (visible) {
            apply(context, icon, dynamicColor)
            return
        }
        val pm = context.packageManager
        setEnabled(pm, ComponentName(context, mainActivityName), false)
        allAliasClassNames().forEach { setEnabled(pm, ComponentName(context, it), false) }
    }

    /** 是否有任何一个入口当前是可用的（用来判断现在是不是隐身状态）。 */
    fun isAnyEntryVisible(context: Context): Boolean {
        val pm = context.packageManager
        if (isComponentEnabled(pm, ComponentName(context, mainActivityName))) {
            return true
        }
        return allAliasClassNames().any { isComponentEnabled(pm, ComponentName(context, it)) }
    }

    private fun isComponentEnabled(pm: PackageManager, component: ComponentName): Boolean {
        val state = try {
            pm.getComponentEnabledSetting(component)
        } catch (t: Throwable) {
            Log.w(TAG, "Cannot read the enabled state of $component", t)
            return false
        }
        return when (state) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
            else -> try {
                pm.getActivityInfo(component, 0).enabled
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun componentClassName(
        icon: BuiltinAppIcon,
        dynamicColor: Boolean,
    ): String {
        if (dynamicColor) {
            return icon.aliasClassName ?: (mainActivityName + "AliasDefault")
        }
        return mainActivityName + "Alias" + aliasSuffix(icon) + "Static"
    }

    private fun allAliasClassNames(): List<String> = buildList {
        all.forEach { icon ->
            val base = mainActivityName + "Alias" + aliasSuffix(icon)
            add(icon.aliasClassName ?: (mainActivityName + "AliasDefault"))
            add(base + "Static")
        }
    }

    private fun aliasSuffix(icon: BuiltinAppIcon): String = when (icon.id) {
        DEFAULT_ID -> "Default"
        KERNELSU_ID -> ""
        LOGO_ID -> "Logo"
        ZAKO_ID -> "Zako"
        else -> "Default"
    }

    private fun setEnabled(pm: PackageManager, component: ComponentName, enabled: Boolean) {
        try {
            pm.setComponentEnabledSetting(
                component,
                if (enabled) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                },
                PackageManager.DONT_KILL_APP,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Cannot change the enabled state of $component", t)
        }
    }
}
