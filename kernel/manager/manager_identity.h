#ifndef __KSU_H_MANAGER_IDENTITY
#define __KSU_H_MANAGER_IDENTITY

#include <linux/cred.h>
#include <linux/types.h>

#define KSU_INVALID_APPID -1
#define KSU_PER_USER_RANGE 100000

/*
 * 隐身（extension 6，value >= 1）落在 ksu_manager_uid_authorized() 里：

 * 对除 uid 0 以外的所有 uid，"这个 uid 是不是管理器"直接为假。
 *
 * 一处判定，下游全部失效：is_manager()/is_uid_manager() 为假、
 * allowlist.c 里 "manager is always allowed" 失效、sucompat 不再重定向 su、
 * umount 不再给管理器豁免、GET_INFO 不再置 MANAGER 位。
 * 结果就是 15 个 manager_or_root、2 个 only_manager、GRANT_ROOT 全部拒绝，
 * 管理器退化成普通 App —— 也就是它自己的无 root 界面。
 *
 * uid 0 例外，root shell 始终能用 `ksud extension set 6 0` 收回状态。
 */

#ifndef CONFIG_KSU_DISABLE_MANAGER
bool ksu_manager_enabled(void);
/* 原始身份（不看隐身），只给 allowed_for_su() 这类需要"认得它但拒绝它"的地方用。 */
bool ksu_manager_uid_raw(uid_t uid);
bool ksu_manager_uid_authorized(uid_t uid);
bool ksu_manager_package_authorized(const char *package, uid_t uid);
#endif

#ifdef CONFIG_KSU_DISABLE_MANAGER
static inline bool ksu_is_manager_appid_valid()
{
    return true;
}

static inline bool ksu_manager_enabled()
{
    return true;
}

static inline bool ksu_manager_uid_raw(uid_t uid)
{
    return uid == 0;
}

static inline bool ksu_manager_uid_authorized(uid_t uid)
{
    return uid == 0;
}

static inline bool ksu_manager_package_authorized(const char *package, uid_t uid)
{
    (void)package;
    return uid == 0;
}

static inline bool is_manager()
{
    return current_uid().val == 0;
}

static inline bool is_uid_manager(uid_t uid)
{
    return uid == 0;
}

static inline uid_t ksu_get_manager_appid()
{
    return 0;
}

static inline void ksu_set_manager_appid(uid_t appid)
{
    (void)appid;
}

static inline void ksu_invalidate_manager_uid()
{
}
#else
extern uid_t ksu_manager_appid; // DO NOT DIRECT USE

static inline bool ksu_is_manager_appid_valid()
{
    return ksu_manager_appid != KSU_INVALID_APPID;
}

static inline bool is_manager()
{
    return ksu_manager_uid_authorized(current_uid().val);
}

static inline bool is_uid_manager(uid_t uid)
{
    return ksu_manager_uid_authorized(uid);
}

static inline uid_t ksu_get_manager_appid()
{
    return ksu_manager_appid;
}

static inline void ksu_set_manager_appid(uid_t appid)
{
    ksu_manager_appid = appid;
}

static inline void ksu_invalidate_manager_uid()
{
    ksu_manager_appid = KSU_INVALID_APPID;
}
#endif

#endif // __KSU_H_MANAGER_IDENTITY
