#ifndef __KSU_H_STEALTH
#define __KSU_H_STEALTH

#include <linux/types.h>

#include "extension/extension.h"

/*
 * 隐身档位。KSU_EXTENSION_STEALTH 的 value 字段即该值，管理器用
 * KSU_IOCTL_EXTENSION(GET/SET) 读写，不再单独占用 ioctl 号。
 */
#define KSU_STEALTH_OFF 0u
#define KSU_STEALTH_HIDE_FLAG 1u
#define KSU_STEALTH_MAX_LEVEL KSU_STEALTH_HIDE_FLAG

/* 开机从 /data/adb/ksu/stealth 读回档位。 */
void ksu_stealth_load(void);

u32 ksu_stealth_level(void);
int ksu_stealth_set_level(u32 level);

/* 档位 >= 1 即为隐身（与调用者身份无关）。 */
static inline bool ksu_stealth_active(void)
{
    return ksu_stealth_level() >= KSU_STEALTH_HIDE_FLAG;
}

/*
 * 隐身是否对 uid 生效：档位打开时除 uid 0（真 root shell）外一律生效。
 *
 * 这个判定只放一处 —— ksu_manager_uid_authorized() 里面。管理器身份一旦为假，
 * 所有派生判据同时失效：is_manager() / is_uid_manager() / 白名单里的
 * "manager is always allowed" / sucompat 的 su 重定向 / umount 豁免 /
 * GET_INFO 的 MANAGER 位。没有任何一条路径还能认出它是管理器，
 * 也就等于一个从没拿到过 root 的普通 App。
 */
bool ksu_stealth_uid_hidden(uid_t uid);

extern const struct ksu_extension_handler_ops ksu_extension_stealth_ops;

int ksu_stealth_wipe(u32 extension_id);

#endif // __KSU_H_STEALTH
