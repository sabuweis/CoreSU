package me.li.coresu.ui.component.miuix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.li.coresu.ui.util.LocalPageBackdrop
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val SecretCodeInputTransformation = InputTransformation {
    val text = asCharSequence()
    if (text.length > 12 || !text.all(Char::isDigit)) {
        revertAllChanges()
    }
}

@Composable
fun SecretKeyDialog(
    show: Boolean,
    currentCode: String,
    onDismissRequest: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    GlassDialog(
        backdrop = LocalPageBackdrop.current,
        show = show,
        title = "设置超级密钥",
        summary = "请输入 4~12 位纯数字",
        onDismissRequest = onDismissRequest,
        content = {
            val field = remember(show) {
                TextFieldState(currentCode.filter(Char::isDigit).take(12))
            }
            GlassTextField(
                modifier = Modifier.padding(bottom = 16.dp),
                state = field,
                lineLimits = TextFieldLineLimits.SingleLine,
                inputTransformation = SecretCodeInputTransformation,
            )
            Row(horizontalArrangement = Arrangement.SpaceBetween) {
                GlassDialogButton(
                    onClick = onDismissRequest,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(android.R.string.cancel), style = MiuixTheme.textStyles.button)
                }
                Spacer(Modifier.width(20.dp))
                GlassDialogButton(
                    onClick = {
                        val code = field.text.toString()
                        if (code.length in 4..12) {
                            onConfirm(code)
                            onDismissRequest()
                        }
                    },
                    enabled = field.text.length in 4..12,
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Primary,
                ) {
                    Text(stringResource(android.R.string.ok), style = MiuixTheme.textStyles.button)
                }
            }
        },
    )
}
