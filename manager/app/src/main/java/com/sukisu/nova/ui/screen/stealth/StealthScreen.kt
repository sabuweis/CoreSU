package com.sukisu.nova.ui.screen.stealth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sukisu.nova.Natives
import com.sukisu.nova.R
import com.sukisu.nova.data.repository.SettingsRepositoryImpl
import com.sukisu.nova.ui.LocalUiMode
import com.sukisu.nova.ui.UiMode
import com.sukisu.nova.ui.component.material.ExpressiveScaffold
import com.sukisu.nova.ui.component.material.LargeFlexibleTopAppBar
import com.sukisu.nova.ui.component.material.TopBarBackButton
import com.sukisu.nova.ui.component.material.expressiveTopAppBarColors
import com.sukisu.nova.ui.navigation3.LocalNavigator
import com.sukisu.nova.ui.security.StealthCodes
import com.sukisu.nova.ui.security.StealthFlags
import com.sukisu.nova.ui.theme.backgroundAwareColor
import com.sukisu.nova.ui.util.BuiltinAppIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme as miuixColorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles as miuixTextStyles

/** -ENOENT：当前内核没有注册 stealth extension（旧内核或未刷入 CoreSU 内核）。 */
private const val ERR_NO_HANDLER = -2

internal val LEVELS = listOf(
    0 to R.string.stealth_level_off,
    1 to R.string.stealth_level_flag,
    2 to R.string.stealth_level_probe,
)

@Composable
fun StealthScreen() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var level by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf(0) }
    var supported by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    // App 侧：桌面图标是否已隐藏（和内核档位相互独立，没刷内核也能用）
    var iconHidden by remember { mutableStateOf(false) }
    var showHideConfirm by remember { mutableStateOf(false) }
    var showCodeInput by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }
    var savingCode by remember { mutableStateOf(false) }

    // 当前生效的密令。UI 要把它显示出来，改密令时还要把它预填进输入框 ——
    // 用户不该被逼着记一串自己设过的数字。
    var currentCode by remember { mutableStateOf("") }

    val savedMsg = stringResource(R.string.stealth_saved)
    val unsupportedMsg = stringResource(R.string.stealth_unsupported)
    val loadFailedMsg = stringResource(R.string.stealth_load_failed)
    val hideDoneMsg = stringResource(R.string.stealth_icon_hide_done)
    val restoreDoneMsg = stringResource(R.string.stealth_icon_restore_done)
    val codeSavedMsg = stringResource(R.string.stealth_code_saved)
    val codeFailedMsg = stringResource(R.string.stealth_code_failed)

    LaunchedEffect(Unit) {
        iconHidden = StealthFlags.isIconHidden(context)
        currentCode = withContext(Dispatchers.IO) { StealthCodes.effectiveCode() }
        val result = withContext(Dispatchers.IO) { Natives.stealthGetLevel() }
        loading = false
        when {
            result >= 0 -> {
                level = result
                selected = result
                supported = true
            }
            result == ERR_NO_HANDLER -> supported = false
            else -> {
                supported = false
                feedback = loadFailedMsg
                failed = true
            }
        }
    }

    val apply: () -> Unit = apply@{
        if (busy || !supported) return@apply
        busy = true
        feedback = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { Natives.stealthSetLevel(selected) }
            busy = false
            if (result >= 0) {
                level = selected
                failed = false
                feedback = savedMsg
            } else {
                failed = true
                feedback = unsupportedMsg
            }
        }
    }

    val toggleIcon: () -> Unit = toggle@{
        if (iconHidden) {
            // 已经藏起来了：直接恢复，不需要再确认。
            // 注意必须把用户原来选的图标一起带回去 —— setVisible 的 icon 默认值是
            // DEFAULT_ID，直接 setVisible(context, true) 会把自定义图标冲掉。
            scope.launch {
                StealthFlags.setIconHidden(context, false)
                withContext(Dispatchers.IO) {
                    runCatching {
                        val settings = SettingsRepositoryImpl()
                        BuiltinAppIcons.setVisible(
                            context = context,
                            visible = true,
                            icon = BuiltinAppIcons.find(settings.appIconId),
                            dynamicColor = settings.appIconDynamicColor,
                        )
                    }
                }
                iconHidden = false
                failed = false
                feedback = restoreDoneMsg
            }
        } else {
            // 要藏：先弹确认，讲清楚「只能靠拨号盘找回」
            showHideConfirm = true
        }
    }

    val hideNow: () -> Unit = hide@{
        showHideConfirm = false
        StealthFlags.setIconHidden(context, true)
        BuiltinAppIcons.setVisible(context, false)
        iconHidden = true
        failed = false
        feedback = hideDoneMsg
    }

    val saveCode: (String) -> Unit = save@{
        if (savingCode) return@save
        val clean = StealthCodes.sanitize(it)
        if (clean == null) {
            failed = true
            feedback = codeFailedMsg
            return@save
        }
        savingCode = true
        scope.launch {
            val written = withContext(Dispatchers.IO) { StealthCodes.write(clean) }
            // 写完回读真源：磁盘没写进去的话，这里显示的必须还是老密令，
            // 不能拿"用户以为设成了"的新值糊弄他 —— 拨号盘校验的是磁盘。
            val effective = withContext(Dispatchers.IO) { StealthCodes.effectiveCode() }
            savingCode = false
            showCodeInput = false
            currentCode = effective
            val ok = written && effective == clean
            failed = !ok
            feedback = if (ok) codeSavedMsg else codeFailedMsg
        }
    }

    val state = StealthState(
        level = level,
        selected = selected,
        supported = supported,
        loading = loading,
        busy = busy,
        feedback = feedback,
        failed = failed,
        iconHidden = iconHidden,
        code = currentCode,
    )
    val actions = StealthActions(
        onBack = { navigator.pop() },
        onSelect = { selected = it },
        onApply = apply,
        onToggleIcon = toggleIcon,
        onChangeCode = {
            // 预填上一次的密令，而不是空框：用户改密令时应当先看到现在是什么。
            codeInput = currentCode
            showCodeInput = true
        },
    )

    // 两套皮肤各用各的原生实现，和 CpuSpoof / VersionSpoof 的惯例一致：
    // Material 走 Material 组件，Miuix 走 miuix 组件，不是同一套布局换配色。
    when (LocalUiMode.current) {
        UiMode.Material -> StealthScreenMaterial(state, actions)
        UiMode.Miuix -> StealthMiuix(state, actions)
    }

    if (showHideConfirm) {
        ConfirmHideDialog(
            onConfirm = hideNow,
            onDismiss = { showHideConfirm = false },
        )
    }

    if (showCodeInput) {
        RescueCodeDialog(
            value = codeInput,
            onValueChange = { codeInput = it },
            saving = savingCode,
            onConfirm = { saveCode(codeInput) },
            onDismiss = { showCodeInput = false },
        )
    }
}

internal data class StealthActions(
    val onBack: () -> Unit,
    val onSelect: (Int) -> Unit,
    val onApply: () -> Unit,
    val onToggleIcon: () -> Unit,
    val onChangeCode: () -> Unit,
)

internal data class StealthState(
    val level: Int = 0,
    val selected: Int = 0,
    val supported: Boolean = true,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val feedback: String? = null,
    val failed: Boolean = false,
    val iconHidden: Boolean = false,
    val code: String = "",
) {
    val canApply: Boolean get() = supported && !loading && !busy && selected != level
}

@Composable
private fun StealthScreenMaterial(state: StealthState, actions: StealthActions) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.stealth_title)) },
                navigationIcon = { TopBarBackButton(onClick = actions.onBack) },
                colors = expressiveTopAppBarColors(),
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .nestedScroll(scroll.nestedScrollConnection)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.busy || state.loading) {
                LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }

            if (state.supported) {
                StealthSection(R.string.stealth_section_level) {
                    LEVELS.forEach { (value, labelRes) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = state.selected == value,
                                    enabled = !state.busy,
                                    onClick = { actions.onSelect(value) },
                                )
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = state.selected == value,
                                onClick = { actions.onSelect(value) },
                                enabled = !state.busy,
                            )
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(stringResource(labelRes), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    stringResource(levelSummaryRes(value)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                StealthSection(R.string.stealth_section_note) {
                    Text(
                        stringResource(R.string.stealth_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        stringResource(R.string.stealth_current, state.level),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Button(
                    onClick = actions.onApply,
                    enabled = state.canApply,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    Text(stringResource(R.string.stealth_apply))
                }
            } else {
                StealthSection {
                    Text(
                        stringResource(R.string.stealth_unsupported),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // 图标隐藏是纯 App 层的事，和内核档位无关，所以放在 supported 判断之外。
            StealthSection(R.string.stealth_section_icon) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            stringResource(R.string.stealth_icon_hide_title),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            stringResource(R.string.stealth_icon_hide_summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.iconHidden,
                        onCheckedChange = { actions.onToggleIcon() },
                    )
                }
                if (!state.iconHidden) {
                    Text(
                        stringResource(R.string.stealth_icon_hide_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            StealthSection(R.string.stealth_section_code) {
                Text(
                    stringResource(R.string.stealth_code_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    stringResource(R.string.stealth_code_current, state.code),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.stealth_code_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = actions.onChangeCode,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Text(stringResource(R.string.stealth_code_change))
                }
            }

            state.feedback?.let { message ->
                val container = if (state.failed) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                }
                val onContainer = if (state.failed) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }
                Surface(shape = MaterialTheme.shapes.medium, color = container) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = onContainer,
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                    )
                }
            }
        }
    }
}

internal fun levelSummaryRes(level: Int): Int = when (level) {
    1 -> R.string.stealth_summary_flag
    2 -> R.string.stealth_summary_probe
    else -> R.string.stealth_summary_off
}

/** 隐藏图标前的确认框：必须让用户先看懂「只能拨号盘找回」。 */
@Composable
private fun ConfirmHideDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val title = stringResource(R.string.stealth_icon_hide_title)
    val message = stringResource(R.string.stealth_icon_hide_warning)
    when (LocalUiMode.current) {
        UiMode.Material -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = onConfirm) {
                    Text(stringResource(R.string.stealth_confirm_hide))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.close))
                }
            },
        )
        UiMode.Miuix -> OverlayDialog(
            show = true,
            onDismissRequest = onDismiss,
            content = {
                MiuixText(
                    text = title,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp),
                    style = miuixTextStyles.title4,
                    textAlign = TextAlign.Center,
                    color = miuixColorScheme.onSurface,
                )
                MiuixText(
                    text = message,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    style = miuixTextStyles.body2,
                    textAlign = TextAlign.Center,
                    color = miuixColorScheme.onSurfaceVariantSummary,
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
                ) {
                    MiuixTextButton(
                        text = stringResource(R.string.stealth_confirm_hide),
                        onClick = onConfirm,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    MiuixTextButton(
                        text = stringResource(R.string.close),
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
        )
    }
}

/** 改救回密令的输入框。只收数字，最长 12 位。 */
@Composable
private fun RescueCodeDialog(
    value: String,
    onValueChange: (String) -> Unit,
    saving: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = stringResource(R.string.stealth_code_change)
    val hint = stringResource(R.string.stealth_code_hint)
    when (LocalUiMode.current) {
        UiMode.Material -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        onValueChange(it.filter { c -> c.isDigit() }.take(12))
                    },
                    singleLine = true,
                    label = { Text(hint) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirm, enabled = !saving && value.isNotBlank()) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.close))
                }
            },
        )
        UiMode.Miuix -> OverlayDialog(
            show = true,
            onDismissRequest = onDismiss,
            content = {
                MiuixText(
                    text = title,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp),
                    style = miuixTextStyles.title4,
                    textAlign = TextAlign.Center,
                    color = miuixColorScheme.onSurface,
                )
                MiuixText(
                    text = if (value.isBlank()) hint else value,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    style = miuixTextStyles.body2,
                    textAlign = TextAlign.Center,
                    color = miuixColorScheme.onSurfaceVariantSummary,
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
                ) {
                    MiuixTextButton(
                        text = stringResource(android.R.string.ok),
                        onClick = onConfirm,
                        enabled = !saving && value.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    MiuixTextButton(
                        text = stringResource(R.string.close),
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
        )
    }
}

@Composable
private fun StealthSection(
    titleRes: Int? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = backgroundAwareColor(MaterialTheme.colorScheme.surfaceContainerLow),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (titleRes != null) {
                Text(
                    stringResource(titleRes),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            content()
        }
    }
}
