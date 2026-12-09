package com.sukisu.nova.ui.security

import android.util.Log
import com.sukisu.nova.ui.util.getRootShell
import com.topjohnwu.superuser.ShellUtils

/**
 * CoreSU 隐身暗门的密令存储。
 *
 * 密令落在 `/data/adb/ksu/stealth_code`，由 root 写、权限 600、属主 0:0，
 * SELinux 上下文设成 `ksu_file`。普通 App 即使知道路径也读不到 —— 这是故意设计：
 * 拨号盘暗门 `##70707##` 只是**唤起码**，谁都能拨；真正决定要不要恢复图标的是这个文件。
 *
 * 移植自旧 CoreSU 的 `me.li.coresu.ui.security.StealthCodeStore`，逻辑基本一致，
 * 只把偏好存储那部分去掉（Nova 没有 `stealthCode` 这个 pref 字段，磁盘是唯一真源）。
 */
object StealthCodes {
    private const val TAG = "CoreSU-Stealth"
    private const val DIR = "/data/adb/ksu"
    private const val PATH = "$DIR/stealth_code"

    // 旧 CoreSU 曾把文件放在 /data/adb/csu/ 下，升级过来的用户要能读到。
    private const val LEGACY_PATH = "/data/adb/csu/stealth_code"

    /** 出厂密令，同时就是拨号盘的唤起码。 */
    const val DEFAULT_CODE = "70707"

    private const val KSU_CON = "u:object_r:ksu_file:s0"

    /** 只保留数字，最长 12 位；空串按无效处理。 */
    fun sanitize(raw: String?): String? =
        raw?.trim()?.filter { it.isDigit() }?.take(12)?.takeIf { it.isNotBlank() }

    /** 从磁盘读密令；读不到返回 null（调用方用 [effectiveCode] 拿兜底值）。 */
    fun read(): String? = runCatching {
        sanitize(ShellUtils.fastCmd(getRootShell(), "cat $PATH 2>/dev/null"))
            ?: sanitize(ShellUtils.fastCmd(getRootShell(), "cat $LEGACY_PATH 2>/dev/null"))
                // 从旧 CoreSU 升级上来：把老的读出来写进新路径。
                ?.also { write(it) }
    }.getOrNull()

    /**
     * 写入密令。写临时文件 → 核验内容/权限/属主 → 才 `mv` 到正式路径，
     * 任何一步不对就放弃并且回 false，不会留下半成品文件。
     */
    fun write(code: String): Boolean = runCatching {
        val c = sanitize(code) ?: return@runCatching false
        val tmp = "$PATH.new"
        val script = """
            mkdir -p $DIR
            printf '%s' '$c' > $tmp
            chmod 600 $tmp 2>/dev/null
            chown 0:0 $tmp 2>/dev/null
            chcon $KSU_CON $tmp 2>/dev/null || restorecon $tmp 2>/dev/null || true
            got=${'$'}(cat $tmp 2>/dev/null)
            mode=${'$'}(stat -c %a $tmp 2>/dev/null)
            owner=${'$'}(stat -c %u $tmp 2>/dev/null)
            if [ "${'$'}got" = '$c' ] && [ "${'$'}mode" = '600' ] && [ "${'$'}owner" = '0' ]; then
              mv -f $tmp $PATH
              chmod 600 $PATH 2>/dev/null
              chown 0:0 $PATH 2>/dev/null
              got2=${'$'}(cat $PATH 2>/dev/null)
              if [ "${'$'}got2" = '$c' ]; then echo "CORESU_OK"; else echo CORESU_FAIL_AFTER_MV; fi
            else
              rm -f $tmp
              echo "CORESU_FAIL mode=${'$'}mode owner=${'$'}owner"
            fi
        """.trimIndent()
        val out = ShellUtils.fastCmd(getRootShell(), script)
        val ok = out.contains("CORESU_OK")
        Log.i(TAG, "密令落盘核验：${if (ok) "OK" else "FAIL(${out.trim()})"}")
        ok
    }.getOrDefault(false)

    /** 当前生效的密令：磁盘上的优先，否则出厂值。 */
    fun effectiveCode(): String = read() ?: DEFAULT_CODE

    /** 校验输入是否通过。数字清洗后再比，避免全角/空格干扰。 */
    fun verify(input: String?): Boolean {
        val candidate = sanitize(input) ?: return false
        return accepted().any { it == candidate }
    }

    private fun accepted(): Set<String> {
        val codes = LinkedHashSet<String>()
        read()?.let { codes.add(it) }
        if (codes.isEmpty()) codes.add(DEFAULT_CODE)
        return codes
    }
}
