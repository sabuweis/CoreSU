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
 * su 的闸门。
 *
 * 隐身时 is_manager() 已经是假，白名单里也不再有 "manager is always allowed"，
 * 理论上到这里就拦不住了；但还差最后一种情况：用户手动把管理器本身拉进
 * 白名单（历史上确实可以）。所以这里拿**原始身份**再拦一道：
 * 隐身期间，管理器那个 appid 即使被白名单收录也拿不到 su。
 *
 * uid 0 不受影响：隐身始终留着出口 —— ksud extension set 6 0。
 */
bool allowed_for_su(void)
{
    uid_t uid = current_uid().val;

    if (ksu_stealth_uid_hidden(uid) && ksu_manager_uid_raw(uid))
        return false;

    return is_manager() || ksu_is_allow_uid_for_current(uid);
}
