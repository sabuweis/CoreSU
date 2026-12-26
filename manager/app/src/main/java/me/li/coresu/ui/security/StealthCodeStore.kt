package me.li.coresu.ui.security

import com.topjohnwu.superuser.ShellUtils
import me.li.coresu.data.repository.SettingsRepositoryImpl
import me.li.coresu.ui.util.getRootShell

object StealthCodeStore {
    private const val TAG = "coresu-stealth"
    private const val DIR = "/data/adb/ksu"
    private const val PATH = "$DIR/stealth_code"
    private const val KSU_CON = "u:object_r:ksu_file:s0"
    const val DEFAULT_CODE = "70707"

    private fun sanitize(raw: String?): String? {
        val value = raw?.trim() ?: return null
        return value.takeIf { it.length in 4..12 && it.all(Char::isDigit) }
    }

    /** Reads the persistent backup. Only call this from a background thread. */
    private fun readFromRoot(): String? = runCatching {
        sanitize(ShellUtils.fastCmd(getRootShell(), "cat $PATH 2>/dev/null"))
    }.getOrNull()

    /** Used by the settings UI; never touches the root shell. */
    fun effectiveCode(): String {
        val pref = runCatching { SettingsRepositoryImpl().stealthCode }.getOrNull()
        return sanitize(pref) ?: DEFAULT_CODE
    }

    /**
     * Used by the broadcast receiver, which already runs on a worker thread.
     * The preference copy is the most recent user choice; the root backup is
     * only consulted after app data was cleared.
     */
    fun acceptedCodes(): Set<String> {
        val pref = sanitize(runCatching { SettingsRepositoryImpl().stealthCode }.getOrNull())
        if (pref != null) return setOf(pref)

        val disk = readFromRoot()
        if (disk != null) {
            runCatching { SettingsRepositoryImpl().stealthCode = disk }
            return setOf(disk)
        }
        return setOf(DEFAULT_CODE)
    }

    fun write(code: String): Boolean {
        val value = sanitize(code) ?: return false

        val prefSaved = runCatching {
            SettingsRepositoryImpl().stealthCode = value
            true
        }.getOrDefault(false)

        // Keep the root-only backup for recovery after app data is cleared.
        // Failure here does not invalidate the preference copy.
        runCatching {
            val tmp = "$PATH.new"
            val script = """
                mkdir -p $DIR
                printf '%s' '$value' > $tmp
                chmod 600 $tmp 2>/dev/null
                chown 0:0 $tmp 2>/dev/null
                chcon $KSU_CON $tmp 2>/dev/null || restorecon $tmp 2>/dev/null || true
                got=${'$'}(cat $tmp 2>/dev/null)
                mode=${'$'}(stat -c %a $tmp 2>/dev/null)
                owner=${'$'}(stat -c %u $tmp 2>/dev/null)
                if [ "${'$'}got" = '$value' ] && [ "${'$'}mode" = '600' ] && [ "${'$'}owner" = '0' ]; then
                  mv -f $tmp $PATH
                  chmod 600 $PATH 2>/dev/null
                  chown 0:0 $PATH 2>/dev/null
                  got2=${'$'}(cat $PATH 2>/dev/null)
                  if [ "${'$'}got2" = '$value' ]; then echo "CORESU_OK mode=${'$'}mode owner=${'$'}owner"; else echo CORESU_FAIL_AFTER_MV; fi
                else
                  rm -f $tmp
                  echo "CORESU_FAIL mode=${'$'}mode owner=${'$'}owner"
                fi
            """.trimIndent()
            val out = ShellUtils.fastCmd(getRootShell(), script)
            val ok = out.contains("CORESU_OK")
            android.util.Log.i(TAG, "stealth code backup: ${if (ok) "OK" else "FAIL"}")
            ok
        }

        return prefSaved
    }
}
