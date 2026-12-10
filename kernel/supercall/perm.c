#include <linux/types.h>

#include "supercall/internal.h"
#include "manager/manager_identity.h"
#include "extension/dynamic_manager.h"
#include "extension/stealth.h"
#include "policy/allowlist.h"
#include "util.h"
#include "objsec.h"

bool only_manager(void)
{
    return is_manager();
}

bool only_root(void)
{
    return current_uid().val == 0;
}

bool require_load_policy_perm(void)
{
    return ksu_avc_has_perm_compat(current_sid(), SECINITSID_SECURITY, SECCLASS_SECURITY, SECURITY__LOAD_POLICY,
                                   NULL) == 0;
}

bool manager_or_root(void)
{
    return current_uid().val == 0 || is_manager();
}

bool always_allow(void)
{
    return true;
}

/*
 * 隐身打开时，管理器 App 自己（is_manager() 的那个 uid）的 root 申请一律拒。
 * 这样管理器拿不到 root：rootAvailable() 为 false、界面里"直接安装/模块"等一切
 * 需要 root 的入口都跑不动，它自己只能停在"未安装"这个结论上。
 *
 * 只拒 is_manager()：真正的 root shell（uid 0，比如终端的 su）不受影响，
 * 隐身始终留着一个出口 —— ksud extension set 6 0。App 里不再放任何救回入口。
 */
bool allowed_for_su(void)
{
    if (is_manager() && ksu_stealth_hide_manager_flag())
        return false;

    return is_manager() || ksu_is_allow_uid_for_current(current_uid().val);
}
