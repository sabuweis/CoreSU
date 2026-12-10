package com.sukisu.nova.ui.security

import android.content.Context
import android.util.Log
import com.sukisu.nova.Natives
import com.sukisu.nova.ksuApp
import com.sukisu.nova.ui.util.getRootShell
import com.topjohnwu.superuser.ShellUtils

/**
 * CoreSU 隐身暗门的密令（救回码）。
 *
 * **真源是磁盘 `/data/adb/ksu/stealth_code`（root 600）**，和原版 CoreSU 一致：
 * 清 App 数据、重装、换管理器都改不掉它，救回码不会跟着数据一起没。
 * App 私有存储（SharedPreferences `coresu_stealth`）只是**缓存**，不是权威来源。
 *
 * 三条读取通道，按可靠性排：
 *   1. **内核通道** `Natives.stealthCodeGet()` —— 走 KSU_EXTENSION_IO，
 *      perm 是 manager_or_root，隐身状态下照样能读。这是关键：隐身档位打开后
 *      内核连 GRANT_ROOT 都拒，App 拿不到 root shell，只有这条能读到真源。
 *   2. root shell `cat` —— 老内核（没有 io_handler）且隐身关闭时的兜底。
 *   3. App 私有缓存 —— 最后兜底，也是"刚设完、内核还没装上"时的临时来源。
 *
 * 历史坑：早先版本把校验完全挂在 root shell 上，于是隐身一开就读不到文件，
 * `effectiveCode()` 退回出厂值 70707，用户自己设的密令一律报错、UI 上也只看得见
 * 70707。现在的顺序保证"最需要密令的时候一定读得到"。
 */
object StealthCodes {
    private const val TAG = "CoreSU-Stealth"
    private const val PREFS = "coresu_stealth"
    private const val KEY = "rescue_code"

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

    // ---- 缓存（App 私有，跟着 App 数据走，清数据就没了） ----

    private fun prefs() = runCatching {
        ksuApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }.getOrNull()

    private fun readFromApp(): String? = runCatching {
        sanitize(prefs()?.getString(KEY, null))
    }.getOrNull()

    private fun writeToApp(code: String): Boolean = runCatching {
        prefs()?.edit()?.putString(KEY, code)?.commit() == true
    }.getOrDefault(false)

    // ---- 真源：磁盘 ----

    /** 内核通道。老内核没有 io_handler 时抛异常/返回 null，调用方继续往下兜底。 */
    private fun readFromKernel(): String? = runCatching {
        sanitize(Natives.stealthCodeGet())
    }.getOrNull()

    private fun writeToKernel(code: String): Boolean = runCatching {
        Natives.stealthCodeSet(code)
    }.getOrDefault(false)

    /**
     * 隐身开着时内核连 GRANT_ROOT 都拒，root shell 必然拿不到，
     * 这时候别去 cat（除了刷一条无谓的 su 失败日志），直接走内核通道。
     */
    private fun rootShellUsable(): Boolean =
        runCatching { Natives.stealthGetLevel() <= 0 }.getOrDefault(true)

    private fun readFromDisk(): String? = runCatching {
        sanitize(ShellUtils.fastCmd(getRootShell(), "cat $PATH 2>/dev/null"))
            ?: sanitize(ShellUtils.fastCmd(getRootShell(), "cat $LEGACY_PATH 2>/dev/null"))
    }.getOrNull()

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
        val out = ShellUtils.fastCmd(getRootShell(), script)
        out.contains("CORESU_OK")
    }.getOrDefault(false)

    /**
     * 读密令：内核通道 → root shell 读磁盘 → App 缓存。
     * 从磁盘读到而缓存里没有（典型场景：清过 App 数据）时顺手补写缓存，
     * 免得 UI 上又显示成出厂值。
     */
    fun read(): String? {
        readFromKernel()?.let { return it.also { c -> writeToApp(c) } }
        if (rootShellUsable()) {
            readFromDisk()?.let { return it.also { c -> writeToApp(c) } }
        }
        return readFromApp()
    }

    /**
     * 写密令。三处都尽力写：内核通道（磁盘真源，隐身状态下也写得进去）、
     * root shell（老内核兜底）、App 缓存。任一处成功即算保存成功，
     * 但只要内核通道或 root shell 成功，磁盘就与缓存一致，清数据不会露馅。
     */
    fun write(code: String): Boolean {
        val c = sanitize(code) ?: return false
        val kernelOk = writeToKernel(c)
        val diskOk = if (!kernelOk && rootShellUsable()) writeToDisk(c) else false
        val appOk = writeToApp(c)
        Log.i(TAG, "密令保存：kernel=$kernelOk disk=$diskOk app=$appOk")
        return kernelOk || diskOk || appOk
    }

    /** 当前生效的密令：真源优先，都没有才露出厂值。UI 上要显示的就是它。 */
    fun effectiveCode(): String = read() ?: DEFAULT_CODE

    /**
     * 校验输入。内核通道直接拿磁盘比对（隐身状态下也有效），
     * 退化路径再比缓存/出厂值。
     */
    fun verify(input: String?): Boolean {
        val candidate = sanitize(input) ?: return false

        if (runCatching { Natives.stealthCodeVerify(candidate) }.getOrDefault(false)) {
            // 校验通过说明磁盘上有这个码：顺手补齐缓存，下次 UI 就能直接显示。
            writeToApp(candidate)
            return true
        }

        val stored = read()
        if (stored != null) return stored == candidate
        return candidate == DEFAULT_CODE
    }
}
