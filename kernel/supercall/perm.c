#include <linux/types.h>

#include "supercall/internal.h"
#include "manager/manager_identity.h"
#include "extension/dynamic_manager.h"
#include "policy/allowlist.h"
#include "extension/stealth.h"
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

bool allowed_for_su(void)
{
    /*
     * 隐身档位 1 起：管理器自己也拿不到 root —— 内核直接告诉它"这台机器没有 root"。
     *
     * 光抹 GET_INFO 的 MANAGER 位是不够的：App 的 isManager 变成 false 之后，
     * 它的 su 依然成功，于是 rootAvailable() == true，界面退化成"预览模式"
     * （首页多一条警告卡片），而不是"未安装"。用户看到的就是"好像什么都没变"。
     *
     * 把 GRANT_ROOT 也关掉，App 连 su 都拿不到，rootAvailable() == false，
     * 界面才真正走"未安装"分支：没有版本号、没有模块列表、没有任何 root 能力。
     *
     * uid 0 例外：已经拿到 root 的人（su 会话 / ksud CLI）保留自救通道，
     * 一条 `ksud extension set 6 0` 就能解除。管理器 App 不是 uid 0，一样被关在门外。
     *
     * 注意：只关 GRANT_ROOT 这条。扩展 ioctl（KSU_IOCTL_EXTENSION）走的是
     * manager_or_root()，而 is_manager() 判定不受隐身影响（隐身只改 GET_INFO 上报），
     * 所以 App 在隐身状态下仍然能把档位改回 0 —— 恢复不会因为拿不到 root 而断掉。
     */
    if (ksu_stealth_caller_hidden())
        return false;

    return is_manager() || ksu_is_allow_uid_for_current(current_uid().val);
}
