package com.sukisu.nova.ui.screen.stealth

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sukisu.nova.Natives
import com.sukisu.nova.R
import com.sukisu.nova.ui.LocalUiMode
import com.sukisu.nova.ui.UiMode
import com.sukisu.nova.ui.component.material.ExpressiveScaffold
import com.sukisu.nova.ui.component.material.LargeFlexibleTopAppBar
import com.sukisu.nova.ui.component.material.TopBarBackButton
import com.sukisu.nova.ui.component.material.expressiveTopAppBarColors
import com.sukisu.nova.ui.navigation3.LocalNavigator
import com.sukisu.nova.ui.theme.Shapes
import com.sukisu.nova.ui.theme.ThemeController
import com.sukisu.nova.ui.theme.Typography
import com.sukisu.nova.ui.theme.animateAsState
import com.sukisu.nova.ui.theme.backgroundAwareColor
import com.sukisu.nova.ui.theme.rememberKernelSUColorScheme
import com.sukisu.nova.ui.util.KsuCli
import com.sukisu.nova.ui.util.relaunchInFreshProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** -ENOENT：当前内核没有注册 stealth extension（旧内核或未刷入 CoreSU 内核）。 */
private const val ERR_NO_HANDLER = -2

private val LEVELS = listOf(
    0 to R.string.stealth_level_off,
    1 to R.string.stealth_level_flag,
)

@Composable
fun StealthScreen() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext

    var level by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf(0) }
    var supported by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    val savedMsg = stringResource(R.string.stealth_saved)
    val unsupportedMsg = stringResource(R.string.stealth_unsupported)
    val loadFailedMsg = stringResource(R.string.stealth_load_failed)

    // 暗门的通知兜底需要 POST_NOTIFICATIONS：后台启动 Activity 被系统拦掉时，
    // "通知 → 用户点击"是 BAL 白名单里唯一稳的路径。进这一页时顺手要一次，
    // 别等图标真被藏了才想起来没权限。拒绝也不影响主路径：内核隐身不隐藏图标，App 一直打得开。
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 拒绝就算了，不需要回滚任何状态 */ }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(Unit) {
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
                // 跨过 0 边界 = 管理器身份变了（隐身开/关），进程里的旧结论全部作废。
                val identityChanged = (level == 0) != (selected == 0)
                level = selected
                failed = false
                feedback = savedMsg
                if (identityChanged) {
                    Natives.invalidateInfoCache()
                    if (selected != 0) {
                        /*
                         * 打开隐身：先用还没被收回的 root 权限把自己整个包停掉
                         * （包括 libsu 那些 uid 0 的常驻 shell、root 服务进程）。
                         * 不这么做，进程里那些在隐身之前拿到的 uid 0 通道会继续
                         * 走内核的 uid 0 豁免，于是“隐身了却还能授权超级用户”。
                         */
                        KsuCli.severRootAndStop(appContext.packageName)
                    } else {
                        KsuCli.resetRootShells()
                        relaunchInFreshProcess(appContext)
                    }
                }
            } else {
                failed = true
                feedback = unsupportedMsg
            }
        }
    }

    val content: @Composable () -> Unit = {
        StealthScreenMaterial(
            state = StealthState(
                level = level,
                selected = selected,
                supported = supported,
                loading = loading,
                busy = busy,
                feedback = feedback,
                failed = failed,
            ),
            onBack = { navigator.pop() },
            onSelect = { selected = it },
            onApply = apply,
        )
    }

    when (LocalUiMode.current) {
        UiMode.Material -> content()
        UiMode.Miuix -> MiuixSkinMaterialTheme { content() }
    }
}

internal data class StealthState(
    val level: Int = 0,
    val selected: Int = 0,
    val supported: Boolean = true,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val feedback: String? = null,
    val failed: Boolean = false,
) {
    val canApply: Boolean get() = supported && !loading && !busy && selected != level
}

@Composable
private fun StealthScreenMaterial(
    state: StealthState,
    onBack: () -> Unit,
    onSelect: (Int) -> Unit,
    onApply: () -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.stealth_title)) },
                navigationIcon = { TopBarBackButton(onClick = onBack) },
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

            if (!state.supported) {
                StealthSection {
                    Text(
                        stringResource(R.string.stealth_unsupported),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                return@Column
            }

            StealthSection(R.string.stealth_section_level) {
                LEVELS.forEach { (value, labelRes) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = state.selected == value,
                                enabled = !state.busy,
                                onClick = { onSelect(value) },
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = state.selected == value,
                            onClick = { onSelect(value) },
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
                onClick = onApply,
                enabled = state.canApply,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Text(stringResource(R.string.stealth_apply))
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

private fun levelSummaryRes(level: Int): Int = when (level) {
    1 -> R.string.stealth_summary_flag
    else -> R.string.stealth_summary_off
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

/**
 * Miuix 皮肤下没有 Material 主题在栈上，这里补一层与设置页一致的配色，
 * 让同一套 Material 组件在两套皮肤下观感一致（与 AboutScreen 的做法相同）。
 */
private val MiuixDefaultSeed = Color(0xFF3482FF)

@Composable
private fun MiuixSkinMaterialTheme(content: @Composable () -> Unit) {
    val appSettings = remember { ThemeController.getAppSettings() }
    val colorMode = appSettings.colorMode
    val darkTheme = colorMode.isDark || (colorMode.isSystem && isSystemInDarkTheme())
    val seedColor = when {
        appSettings.keyColor != 0 -> Color(appSettings.keyColor)
        colorMode.isMonet -> Color.Unspecified
        else -> MiuixDefaultSeed
    }
    val colorScheme = rememberKernelSUColorScheme(
        seedColor = seedColor,
        isDark = darkTheme,
        isAmoled = colorMode.isAmoled,
        paletteStyle = appSettings.paletteStyle,
        colorSpec = appSettings.colorSpec,
    )
    MaterialExpressiveTheme(
        colorScheme = colorScheme.animateAsState(),
        motionScheme = MotionScheme.expressive(),
        shapes = Shapes,
        typography = Typography,
        content = content,
    )
}
