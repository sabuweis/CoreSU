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

/*
 * 隐身核心判定：对当前调用者，内核要不要装成"这台机器没有 root"。
 * 档位 1 起对除 uid 0 以外的所有调用者成立，管理器自己也不豁免。
 *
 * 两个消费点，合起来等于"这台机器没装过 KSU"：
 *   1) dispatch.c：不再上报 KSU_GET_INFO_FLAG_MANAGER；
 *   2) manager_identity.h 的 is_manager()：直接返回 false，于是
 *      manager_or_root / only_manager / GRANT_ROOT 全部对管理器关闭。
 * 也就是内核层直接把"管理器 + root"一起骗掉，不需要 App 做任何掩饰。
 */
bool ksu_stealth_hide_manager_flag(void);

extern const struct ksu_extension_handler_ops ksu_extension_stealth_ops;

int ksu_stealth_wipe(u32 extension_id);

#endif // __KSU_H_STEALTH
