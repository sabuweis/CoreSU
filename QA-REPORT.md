# QA-REPORT — 隐身功能（App 层）静态审查

审查对象：`c6dc811` 之后的工作区状态（含本次两处修改）
审查时间：2026-12-09
审查方式：**纯静态**（本机无 java / gradle / kotlinc，无法编译）

> 本报告只写能拿出证据的结论。凡是「只能靠 CI 验证」的，一律标 ❌ 未验证，不写「应该可以」。

---

## A. 引用完整性

| # | 检查项 | 结果 | 证据 |
|---|---|---|---|
| A-1 | 新代码引用的 `R.string.*` 是否都存在 | ✅ | `StealthScreen` 31 条 / `StealthMiuix` 15 条 / `StealthUnlockActivity` 8 条，对 `res/values/strings.xml`（1985 条）零缺失。唯一命中 `ok` 的是 `android.R.string.ok`，正则误报 |
| A-2 | 顶层函数/属性是否真实存在 | ✅ | `LocalUiMode`(UiMode.kt) `LargeFlexibleTopAppBar`(material/NovaTopBars.kt) `expressiveTopAppBarColors`(ExpressiveScaffold.kt) `LocalNavigator`(navigation3/Navigator.kt) `backgroundAwareColor`/`LocalBackgroundImagePath`/`LocalEnableBlur`(theme/Theme.kt) `BlurredBar`/`rememberBlurBackdrop`(util/BlurExt.kt) `getRootShell`(util/KsuCli.kt) — 全部命中 |
| A-3 | `Natives` 方法签名 | ✅ | `Natives.kt:35 external fun stealthGetLevel(): Int`、`:36 external fun stealthSetLevel(level: Int): Int`，与调用 `stealthGetLevel()` / `stealthSetLevel(selected)` 匹配 |
| A-4 | `BuiltinAppIcons` 签名 | ✅ | `setVisible(context, visible, icon = find(DEFAULT_ID), dynamicColor = false)` @ `:131`；`isAnyEntryVisible(context)` @ `:147`；`find(id)` @ `:64`；`apply(context, icon, dynamicColor)` @ `:67` |
| A-5 | `StealthCodes` 签名 | ✅ | `sanitize(String?): String?` @ `:31`；`write(String): Boolean` @ `:46`；`verify(String?)` @ `:79`；`effectiveCode()` @ `:76` |
| A-6 | `StealthFlags` 签名 | ✅ | `isIconHidden(Context)` @ `:22`；`setIconHidden(Context, Boolean)` @ `:32` |
| A-7 | `SettingsRepositoryImpl` 字段 | ✅ | `appIconId: String` @ `:477`、`appIconDynamicColor: Boolean` @ `:491` |

## B. 语义一致性

| # | 检查项 | 结果 | 证据 |
|---|---|---|---|
| B-1 | `StealthCodes.write` 的 Kotlin 原始字符串转义 | ✅ | Kotlin 侧变量（`$PATH` `$DIR` `$tmp` `$KSU_CON` `$c`）直接插值；shell 侧变量一律 `${'$'}` 转义（`${'$'}got` `${'$'}mode` `${'$'}owner` `${'$'}got2`）。混合写法正确，不会出现「Kotlin 提前把 shell 变量吃掉」 |
| B-2 | `accepted()` 是否死代码 | ✅ 不是 | 它是 `private fun`，被 `verify()` 内部调用（`StealthCodes.kt:79-82`）。外部搜 `StealthCodes.accepted` 为 0 是正常的 |
| B-3 | `StealthReceiver` 静默策略 | ✅ | `onReceive` 先判 action，再判 `StealthFlags.isIconHidden(context)`，未隐身时直接 `return`，无 Toast/日志/弹窗 —— 拨 `##70707##` 探不出装了 CoreSU |
| B-4 | 隐身状态下包更新不会暴露图标 | ✅ | `AppIconUpdateReceiver.kt:34` 与 `KernelSUApplication.kt:136` 两处 guard 都在 `runCatching` 之前 |
| B-5 | 恢复图标是否保留用户选择 | 🔧 **已修** | 原 `StealthScreen` 调 `setVisible(context, true)`，`icon` 走默认值 `find(DEFAULT_ID)`，会把用户选的 Zako/Logo 冲掉。已改为读 `SettingsRepositoryImpl().appIconId` + `appIconDynamicColor`，与 `StealthUnlockActivity.restore()` 的写法一致 |

## C. 构建可靠性

| # | 检查项 | 结果 | 证据 |
|---|---|---|---|
| C-1 | Kotlin 编译器是否跑过这些代码 | ❌ **从未** | run `48248570965` 的 Task 列表里只有 `:ai-api:compileReleaseKotlin`，`:app:compileReleaseKotlin` **根本不在列表中** |
| C-2 | 上次失败的真实原因 | ✅ 已定位 | `:app:bundleKpmModules FAILED` → `javax.net.ssl.SSLHandshakeException: Remote host terminated the handshake` @ `build.gradle.kts:96 kpmReadText`。是 preBuild 依赖联网拉 KPM 模块被网络切断，与源码无关 |
| C-3 | 该干扰是否已消除 | 🔧 **已修** | `quick-check.yml` 的编译 step 加 `KPM_MODULE_DIR: ${{ github.workspace }}/.kpm-empty` + `mkdir -p`。`build.gradle.kts:635-641` 显示该变量非空时完全不走网络，缺 `kpm.ko` 只 warn 后 return |
| C-4 | 本机能否编译 | ❌ 不能 | 无 java / gradle / kotlinc / cargo / clang / NDK，全部依赖 CI |

## D. 架构健康

| # | 检查项 | 结果 | 证据 |
|---|---|---|---|
| D-1 | 类名冲突 | ✅ | `StealthFlags` 与 `StealthScreen.kt` 里的 `internal data class StealthState` 不撞名（原设计叫 `StealthState` 对象，已改名） |
| D-2 | 两套皮肤是否真分离 | ✅ | `StealthScreen.kt` 内 `when (LocalUiMode.current)` 分发到 `StealthScreenMaterial` / `StealthMiuix`，各自用各自组件，不是同一布局换配色 |
| D-3 | Miuix 组件签名 | ✅ | `AppCard(modifier, cornerRadius, insideMargin, colors, content: ColumnScope.() -> Unit)`；`AppScaffold(modifier, topBar, ...)`；`LinearProgressIndicator` 路径 `top.yukonga.miuix.kmp.basic`；`holdDownState` 全项目 15 处在用 |
| D-4 | `LinearWavyProgressIndicator` 是否需要 opt-in | ✅ 不需要 | `CpuSpoofMaterial.kt:80` 同样裸用、无 `@OptIn`，且该文件在 `9fc697c` 编译通过 |
| D-5 | 死代码 | ⚠️ 2 处 | `BuiltinAppIcons.isAnyEntryVisible` 0 调用者；`StealthCodes.effectiveCode()` 0 外部调用者。均为无害冗余，不阻塞编译 |

## E. 端到端

| # | 检查项 | 结果 | 证据 |
|---|---|---|---|
| E-1 | Manifest 两个组件齐全 | ✅ | `AndroidManifest.xml:272-282` StealthUnlockActivity（exported / excludeFromRecents / singleInstance / noHistory / Translucent）；`:284-291` StealthReceiver（exported + SECRET_CODE filter，`host="70707"` `scheme="android_secret_code"`） |
| E-2 | 组件名与类名一致 | ✅ | Manifest `.ui.security.StealthUnlockActivity` ↔ `com.sukisu.nova.ui.security.StealthUnlockActivity`；`MainActivity` 实际在 `com.sukisu.nova.ui`，Manifest 写 `.ui.MainActivity`，一致 |
| E-3 | 隐藏后能否用 `startActivity(MainActivity)` 拉回 | ✅ | `BuiltinAppIcons.apply()` 第一行就是 `setEnabled(pm, main, true)`（`:72`），恢复时 MainActivity 本体被重新启用，Intent 不会 ActivityNotFound |
| E-4 | 隐身页有没有入口 | ✅ | 导航注册 `MainActivity.kt:537 entry<Route.Stealth>`；入口 `ExtensionCatalog.kt:94 entry = ExtensionEntry.Screen(Route.Stealth)` |
| E-5 | 拨号盘链路 | ✅ 静态完整 | `##70707##` → SECRET_CODE(host=70707) → `StealthReceiver` → 判 `isIconHidden` → `StealthUnlockActivity` → `StealthCodes.verify(input)` → `restore()`（清 flag / 内核归零 / 恢复图标 / 进 MainActivity） |
| E-6 | 真机行为 | ❌ 未验证 | 需真机 + 内核支持才能验 |

---

## 结论

- **静态层面没有发现会导致编译失败的问题**（引用、签名、转义、组件声明全部对得上）。
- **修掉 1 个真实功能缺陷**：恢复图标会冲掉用户自定义图标。
- **C-1 是唯一硬缺口**：这些代码一行都没被编译器看过。网络恢复后推一次，`quick-check` 会给出真实答案。
- 另有 2 处无害死代码，不处理。

## 已知但不在本次范围

- 8 个 KMI 的 `.ko` 编译 workflow 在 GitHub 侧始终注册不上（连 3 行最小版都 404，同目录另外 16 个 workflow 正常），计划改为并入已验证可用的 `build-apk.yml`。
