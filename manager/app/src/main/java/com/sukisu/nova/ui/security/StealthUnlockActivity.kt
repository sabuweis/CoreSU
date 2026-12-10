package com.sukisu.nova.ui.security

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.widget.EditText
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.sukisu.nova.Natives
import com.sukisu.nova.R
import com.sukisu.nova.data.repository.SettingsRepositoryImpl
import com.sukisu.nova.ui.MainActivity
import com.sukisu.nova.ui.util.BuiltinAppIcons
import com.sukisu.nova.ui.util.KsuCli
import com.sukisu.nova.ui.util.relaunchInFreshProcess

/**
 * 隐身暗门的第二步：输密令。
 *
 * 拨 `##70707##` 只能把这个界面叫出来 —— 70707 写在 manifest 里，谁都能拨，
 * 所以它只是唤起码，不是密钥。真正决定要不要恢复图标的是 [StealthCodes]
 * 存在 `/data/adb/ksu/stealth_code` 里的内容（root 600，普通 App 读不到）。
 *
 * 恢复动作四件事一起做，缺一不可：
 *   1. 内核档位归 0（隐身不只是藏图标：GET_INFO 要重新上报 MANAGER 位）
 *   2. 让 App 忘掉旧结论（invalidateInfoCache + 重建 root shell），否则进程里
 *      还缓存着"我不是管理器/我没有 root"，界面照旧显示未安装
 *   3. 清 App 侧隐身标志 + 恢复图标 alias
 *   4. **整个进程重启**：native 侧缓存可以清，Compose/ViewModel 里已经算好的
 *      状态清不干净，与其一个个刷新，不如让系统在几十毫秒后用全新进程拉起
 *      MainActivity —— 这才是"输完密令就恢复"的可靠做法。
 */
class StealthUnlockActivity : ComponentActivity() {

    private var attempts = 0
    private var dialog: AlertDialog? = null
    private var restored = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 这个 Activity 是 exported 且没有权限保护（拨号广播必须能进来）。
        // 所以先自己判一次"现在到底需不需要救"：不在隐身状态就直接结束，
        // 任何 App 随手 startActivity 都看不到这个对话框，也就探测不到本 App。
        if (!isStealthActive()) {
            finish()
            return
        }
        showPrompt()
    }

    private fun isStealthActive(): Boolean {
        val level = runCatching { Natives.stealthGetLevel() }.getOrDefault(0)
        if (level > 0) return true
        return StealthFlags.isIconHidden(this)
    }

    private fun showPrompt() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = getString(R.string.stealth_unlock_hint)
            setSingleLine(true)
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.stealth_unlock_title)
            .setMessage(R.string.stealth_unlock_message)
            .setView(input)
            .setCancelable(false)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
        dialog = builder.create().also { d ->
            d.setOnShowListener {
                // 自己接 OK 按钮：输错了要留在对话框里继续输，不能让系统默认行为把它关掉。
                d.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                    val typed = input.text?.toString()
                    if (StealthCodes.verify(typed)) {
                        restore()
                    } else {
                        onWrong(input)
                    }
                }
            }
            d.setOnDismissListener { if (!restored) finish() }
            d.show()
        }
        input.requestFocus()
    }

    private fun onWrong(input: EditText) {
        attempts++
        input.setText("")
        if (attempts >= MAX_ATTEMPTS) {
            Toast.makeText(this, R.string.stealth_unlock_too_many, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        Toast.makeText(this, R.string.stealth_unlock_wrong, Toast.LENGTH_SHORT).show()
    }

    private fun restore() {
        restored = true
        val app = applicationContext

        // 1. 内核档位归 0：GET_INFO 重新上报 MANAGER 位，管理器重新认得自己。
        runCatching { Natives.stealthSetLevel(0) }
            .onFailure { Log.w(TAG, "内核档位归零失败（内核未注册扩展或已不是管理器）", it) }

        // 2. 丢掉进程内的旧结论。
        runCatching { Natives.invalidateInfoCache() }
            .onFailure { Log.w(TAG, "GET_INFO 缓存失效失败", it) }
        runCatching { KsuCli.resetRootShells() }
            .onFailure { Log.w(TAG, "重建 root shell 失败", it) }

        // 3. App 侧标志与图标。
        StealthFlags.setIconHidden(app, false)
        runCatching {
            val settings = SettingsRepositoryImpl()
            BuiltinAppIcons.setVisible(
                context = app,
                visible = true,
                icon = BuiltinAppIcons.find(settings.appIconId),
                dynamicColor = settings.appIconDynamicColor,
            )
        }.onFailure { Log.w(TAG, "恢复图标失败", it) }

        dialog?.dismiss()
        Toast.makeText(this, R.string.stealth_unlock_done, Toast.LENGTH_SHORT).show()

        // 4. 在本进程死掉之后用全新进程拉起 MainActivity（读到的是归零后的内核状态）。
        finishAffinity()
        relaunchInFreshProcess(app)
    }

    override fun onDestroy() {
        dialog?.dismiss()
        dialog = null
        super.onDestroy()
    }

    private companion object {
        const val TAG = "CoreSU-Stealth"
        const val MAX_ATTEMPTS = 5
    }
}
