package com.sukisu.nova.ui.screen.stealth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.sukisu.nova.R
import com.sukisu.nova.ui.component.miuix.AppCard
import com.sukisu.nova.ui.component.miuix.AppScaffold
import com.sukisu.nova.ui.component.miuix.TopAppBar
import com.sukisu.nova.ui.theme.LocalBackgroundImagePath
import com.sukisu.nova.ui.theme.LocalEnableBlur
import com.sukisu.nova.ui.util.BlurredBar
import com.sukisu.nova.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles

/**
 * Miuix 皮肤下的隐身设置页。
 *
 * 与 Material 版是两套独立实现（和 CpuSpoof / VersionSpoof 的做法一致），
 * 用 Miuix 原生控件而不是把 Material 布局套一层配色：卡片、顶栏、选择项
 * 都走 miuix 组件，模糊背景与滚动行为也和其它 Miuix 页面统一。
 *
 * 页面分三块，其中「图标隐藏」和「救回密令」是纯 App 层的能力，
 * 所以它们不受 [StealthState.supported] 约束 —— 没刷内核也能藏图标。
 */
@Composable
internal fun StealthMiuix(s: StealthState, a: StealthActions) {
    val scroll = MiuixScrollBehavior()
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val blurActive = backdrop != null
    val barColor = if (blurActive || hasCustomBackground) Color.Transparent else colorScheme.surface

    AppScaffold(
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    title = stringResource(R.string.stealth_title),
                    color = barColor,
                    navigationIcon = {
                        IconButton(onClick = a.onBack) {
                            val layoutDirection = LocalLayoutDirection.current
                            Icon(
                                modifier = Modifier.graphicsLayer {
                                    if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                                },
                                imageVector = MiuixIcons.Back,
                                contentDescription = null,
                                tint = colorScheme.onBackground,
                            )
                        }
                    },
                    scrollBehavior = scroll,
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .fillMaxSize()
                .nestedScroll(scroll.nestedScrollConnection)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (s.busy || s.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

            if (s.supported) {
                StealthSectionMiuix(R.string.stealth_section_level) {
                    LEVELS.forEach { (value, labelRes) ->
                        CheckboxPreference(
                            title = stringResource(labelRes),
                            summary = stringResource(levelSummaryRes(value)),
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            checkboxLocation = CheckboxLocation.End,
                            checked = s.selected == value,
                            holdDownState = s.selected == value,
                            enabled = !s.busy,
                            onCheckedChange = { a.onSelect(value) },
                        )
                    }
                }

                StealthSectionMiuix(R.string.stealth_section_note) {
                    Text(
                        text = stringResource(R.string.stealth_warning),
                        color = colorScheme.error,
                        style = textStyles.body2,
                    )
                    Text(
                        text = stringResource(R.string.stealth_current, s.level),
                        style = textStyles.body2,
                        color = colorScheme.onSurfaceVariantSummary,
                    )
                }

                TextButton(
                    text = stringResource(R.string.stealth_apply),
                    onClick = a.onApply,
                    enabled = s.canApply,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                )
            } else {
                StealthSectionMiuix(null) {
                    Text(
                        text = stringResource(R.string.stealth_unsupported),
                        color = colorScheme.error,
                        style = textStyles.body2,
                    )
                }
            }

            // 纯 App 层：藏桌面图标，和内核档位无关。
            StealthSectionMiuix(R.string.stealth_section_icon) {
                CheckboxPreference(
                    title = stringResource(R.string.stealth_icon_hide_title),
                    summary = stringResource(R.string.stealth_icon_hide_summary),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    checkboxLocation = CheckboxLocation.End,
                    checked = s.iconHidden,
                    holdDownState = s.iconHidden,
                    onCheckedChange = { a.onToggleIcon() },
                )
                if (!s.iconHidden) {
                    Text(
                        text = stringResource(R.string.stealth_icon_hide_warning),
                        color = colorScheme.error,
                        style = textStyles.body2,
                    )
                }
            }

            StealthSectionMiuix(R.string.stealth_section_code) {
                Text(
                    text = stringResource(R.string.stealth_code_title),
                    style = textStyles.body2,
                )
                Text(
                    text = stringResource(R.string.stealth_code_current, s.code),
                    style = textStyles.body2,
                )
                Text(
                    text = stringResource(R.string.stealth_code_summary),
                    style = textStyles.body2,
                    color = colorScheme.onSurfaceVariantSummary,
                )
                TextButton(
                    text = stringResource(R.string.stealth_code_change),
                    onClick = a.onChangeCode,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp),
                )
            }

            s.feedback?.let { message ->
                StealthSectionMiuix(null) {
                    Text(
                        text = message,
                        color = if (s.failed) colorScheme.error else colorScheme.primary,
                        style = textStyles.body2,
                    )
                }
            }
        }
    }
}

@Composable
private fun StealthSectionMiuix(
    title: Int?,
    content: @Composable ColumnScope.() -> Unit,
) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (title != null) {
                Text(
                    text = stringResource(title),
                    style = textStyles.title4,
                    color = colorScheme.primary,
                )
            }
            content()
        }
    }
}
