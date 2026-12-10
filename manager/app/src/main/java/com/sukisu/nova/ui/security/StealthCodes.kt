package com.sukisu.nova.ui.security

import android.content.Context
import android.util.Log
import com.sukisu.nova.Natives
import com.sukisu.nova.ksuApp
import com.sukisu.nova.ui.util.getRootShell
import com.topjohnwu.superuser.ShellUtils

/**
 * CoreSU 隐身暗门的密令（救回码）校验。
 *
 * 真源是磁盘 `/data/adb/ksu/stealth_code`（root 600），和原版 CoreSU 一致：
 * 清 App 数据、重装、换管理器都改不掉它。App 私有存储只是缓存。
 *
 * 三条读取通道：
 *   1. 内核通道 `Natives.stealthCodeGet()` —— 走 KSU_EXTENSION_IO，
 *      perm 是 manager_or_root，隐身状态下照样能读。隐身把 GRANT_ROOT 拒了之后，
 *      App 拿不到 root shell，这是唯一能读到真源的路。
 *   2. root shell `cat` —— 老内核没有 io_handler 且隐身没开时的兜底。
 *   3. App 私有缓存 —— 最后兜底。
 *
 * 逃生兜底：**输入 70707 永远放行**。它就是拨号盘的唤起码（manifest 里写死、
 * 本来就公开），不依赖 root、不依赖磁盘、不依赖内核有没有密令通道。
 * 没有这条，旧内核 + 隐身开着 = 谁都没法把 App 叫回来。
 */
object StealthCodes {
    private const val TAG = "CoreSU-Stealth"
    private const val PREFS = "coresu_stealth"
    private const val KEY = "rescue_code"

    private const val DIR = "/data/adb/ksu"
    private const val PATH = "$DIR/stealth_code"
    private const val LEGACY_PATH = "/data/adb/csu/stealth_code"

    /** 出厂密令，同时是拨号盘唤起码，也是万能逃生码。 */
    const val DEFAULT_CODE = "70707"

    private const val KSU_CON = "u:object_r:ksu_file:s0"

    /** 只保留数字，最长 12 位；空串按无效处理。 */
    fun sanitize(raw: String?): String? =
        raw?.trim()?.filter { it.isDigit() }?.take(12)?.takeIf { it.isNotBlank() }

    private fun prefs() = runCatching {
        ksuApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }.getOrNull()

    private fun readFromApp(): String? = runCatching {
        sanitize(prefs()?.getString(KEY, null))
    }.getOrNull()

    private fun writeToApp(code: String) {
        runCatching { prefs()?.edit()?.putString(KEY, code)?.apply() }
    }

    /** 内核通道。老内核没有 io_handler 时返回 null，调用方继续往下兜底。 */
    private fun readFromKernel(): String? = runCatching {
        sanitize(Natives.stealthCodeGet())
    }.getOrNull()

    /**
     * 隐身开着时内核连 GRANT_ROOT 都拒，root shell 必然拿不到，
     * 这时候别去 cat（除了刷一条无谓的 su 失败日志）。
     */
    private fun rootShellUsable(): Boolean =
        runCatching { Natives.stealthGetLevel() <= 0 }.getOrDefault(true)

    private fun readFromDisk(): String? = runCatching {
        sanitize(ShellUtils.fastCmd(getRootShell(), "cat $PATH 2>/dev/null"))
            ?: sanitize(ShellUtils.fastCmd(getRootShell(), "cat $LEGACY_PATH 2>/dev/null"))
    }.getOrNull()

    /** 读密令：内核通道 → root shell 读磁盘 → App 缓存。 */
    fun read(): String? {
        readFromKernel()?.let { return it.also(::writeToApp) }
        if (rootShellUsable()) {
            readFromDisk()?.let { return it.also(::writeToApp) }
        }
        return readFromApp()
    }

    /**
     * 写密令：内核通道（磁盘真源，隐身下也能写）→ root shell → 缓存。
     * 目前界面上没有改密令的入口（按需求 UI 保持 SukiSU 原版），
     * 留着给 root 侧/后续调用。
     */
    fun write(code: String): Boolean {
        val c = sanitize(code) ?: return false
        val kernelOk = runCatching { Natives.stealthCodeSet(c) }.getOrDefault(false)
        val diskOk = if (!kernelOk && rootShellUsable()) writeToDisk(c) else false
        writeToApp(c)
        Log.i(TAG, "密令保存：kernel=$kernelOk disk=$diskOk")
        return kernelOk || diskOk
    }

    private fun writeToDisk(code: String): Boolean = runCatching {
        val tmp = "$PATH.new"
        val script = """
            mkdir -p $DIR
            printf '%s' '$code' > $tmp
            chmod 600 $tmp 2>/dev/null
            chown 0:0 $tmp 2>/dev/null
            chcon $KSU_CON $tmp 2>/dev/null || restorecon $tmp 2>/dev/null || true
            got=${'$'}(cat $tmp 2>/dev/null)
            mode=${'$'}(stat -c %a $tmp 2>/dev/null)
            owner=${'$'}(stat -c %u $tmp 2>/dev/null)
            if [ "${'$'}got" = '$code' ] && [ "${'$'}mode" = '600' ] && [ "${'$'}owner" = '0' ]; then
              mv -f $tmp $PATH
              chmod 600 $PATH 2>/dev/null
              chown 0:0 $PATH 2>/dev/null
              got2=${'$'}(cat $PATH 2>/dev/null)
              if [ "${'$'}got2" = '$code' ]; then echo "CORESU_OK"; else echo CORESU_FAIL_AFTER_MV; fi
            else
              rm -f $tmp
              echo "CORESU_FAIL mode=${'$'}mode owner=${'$'}owner"
            fi
        """.trimIndent()
        ShellUtils.fastCmd(getRootShell(), script).contains("CORESU_OK")
    }.getOrDefault(false)

    /**
     * 校验输入。顺序：万能逃生码 → 内核拿磁盘比对 → 磁盘/缓存比对。
     */
    fun verify(input: String?): Boolean {
        val candidate = sanitize(input) ?: return false

        // 70707 永远放行：拨号盘唤起码，公开信息，作用只是把隐身关掉，不给任何 root。
        if (candidate == DEFAULT_CODE) return true

        if (runCatching { Natives.stealthCodeVerify(candidate) }.getOrDefault(false)) {
            writeToApp(candidate)
            return true
        }

        val stored = read() ?: return false
        return stored == candidate
    }
}
