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

/**
 * 隐身暗门的第二步：输密令。
 *
 * 拨 `##70707##` 只能把这个界面叫出来 —— 70707 写在 manifest 里，谁都能拨，
 * 所以它只是唤起码，不是密钥。真正决定要不要恢复图标的是 [StealthCodes]
 * 存在 `/data/adb/ksu/stealth_code` 里的内容（root 600，普通 App 读不到）。
 *
 * 恢复动作是三件事一起做，缺一不可：
 *   1. 清 App 侧隐身标志（否则背景修复又会把图标藏回去）
 *   2. 内核档位归 0（隐身不只是藏图标）
 *   3. 重新启用 MainActivity + 选中的 alias
 */
class StealthUnlockActivity : ComponentActivity() {

    private var attempts = 0
    private var dialog: AlertDialog? = null
    private var restored = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showPrompt()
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

        StealthFlags.setIconHidden(app, false)

        runCatching { Natives.stealthSetLevel(0) }
            .onFailure { Log.w(TAG, "内核档位归零失败（可能没 root 或内核未注册扩展）", it) }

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
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
        }
        finish()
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
