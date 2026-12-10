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
 * 隐身打开时，管理器那个 uid 的 root 申请一律拒，连白名单也不认
 * （is_uid_manager 看的是"这个 uid 是不是管理器"，不经过 is_manager()，
 * 所以隐身把 is_manager() 关掉之后这里依然是显式的一道闸）。
 *
 * uid 0 不受影响：隐身始终留着一个出口 —— ksud extension set 6 0。
 */
bool allowed_for_su(void)
{
    if (ksu_stealth_hide_manager_flag() && is_uid_manager(current_uid().val))
        return false;

    return is_manager() || ksu_is_allow_uid_for_current(current_uid().val);
}
