package com.sukisu.nova.ui.security

import android.content.Context
import android.util.Log
import com.sukisu.nova.ksuApp
import com.sukisu.nova.ui.util.getRootShell
import com.topjohnwu.superuser.ShellUtils

/**
 * CoreSU 隐身暗门的密令存储。
 *
 * **真源是 App 私有存储**（SharedPreferences `coresu_stealth`），磁盘
 * `/data/adb/ksu/stealth_code` 只是镜像。这个顺序是必须的，不是偏好：
 *
 * 隐身档位打开后，内核连 GRANT_ROOT 都拒了（见 kernel/supercall/perm.c 的
 * allowed_for_su），管理器 App 拿不到 root shell —— 而"读密令校验"恰好只发生
 * 在隐身状态下。把校验挂在 root shell 上，就是最需要它的时候它必然失效：
 * 校验读不到文件 → 退回出厂值 70707 → 用户自己设的密令一律报错。
 *
 * 旧 CoreSU 的 `me.li.coresu.ui.security.StealthCodeStore` 也是同一套思路
 * （pref 存一份，磁盘存一份），这里把 pref 那份拿回来。
 *
 * 磁盘镜像仍然保留，因为：
 *   - 老版本升级上来时磁盘上有密令，要能读出来导入 pref；
 *   - root 侧（ksud / 别的工具）需要能看到密令。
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

    /** App 私有存储。进程刚起、Application 还没跑完时可能拿不到，返回 null 让调用方兜底。 */
    private fun prefs() = runCatching {
        ksuApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }.getOrNull()

    private fun readFromApp(): String? = runCatching {
        sanitize(prefs()?.getString(KEY, null))
    }.getOrNull()

    private fun writeToApp(code: String): Boolean = runCatching {
        prefs()?.edit()?.putString(KEY, code)?.commit() == true
    }.getOrDefault(false)

    /** 磁盘镜像。隐身状态下 root shell 不可用，这里就只可能返回 null，属于正常情况。 */
    private fun readFromDisk(): String? = runCatching {
        sanitize(ShellUtils.fastCmd(getRootShell(), "cat $PATH 2>/dev/null"))
            ?: sanitize(ShellUtils.fastCmd(getRootShell(), "cat $LEGACY_PATH 2>/dev/null"))
    }.getOrNull()

    /**
     * 写入密令。App 私有存储是权威来源，写成功就算成功；
     * 磁盘镜像尽力而为（隐身状态下写不进去不影响用户下次校验）。
     */
    fun write(code: String): Boolean {
        val c = sanitize(code) ?: return false
        val appOk = writeToApp(c)
        val diskOk = writeToDisk(c)
        Log.i(TAG, "密令保存：app=$appOk disk=$diskOk")
        return appOk || diskOk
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
        val out = ShellUtils.fastCmd(getRootShell(), script)
        val ok = out.contains("CORESU_OK")
        if (!ok) Log.w(TAG, "磁盘镜像未写入（隐身或没 root 时正常）：${out.trim()}")
        ok
    }.getOrDefault(false)

    /**
     * 读密令：App 私有存储 → 磁盘（老版本迁移）→ null。
     * 从磁盘读到而 App 侧没有时，顺手导入 App 侧 —— 老用户升级后不用重设一次。
     */
    fun read(): String? = readFromApp() ?: readFromDisk()?.also { writeToApp(it) }

    /** 当前生效的密令：App 侧 > 磁盘 > 出厂值。UI 上要显示的就是它。 */
    fun effectiveCode(): String = read() ?: DEFAULT_CODE

    /** 校验输入是否通过。数字清洗后再比，避免全角/空格干扰。 */
    fun verify(input: String?): Boolean {
        val candidate = sanitize(input) ?: return false
        return candidate == effectiveCode()
    }
}
