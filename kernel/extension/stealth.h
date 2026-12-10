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
#define KSU_STEALTH_HIDE_PROBE 2u
#define KSU_STEALTH_MAX_LEVEL KSU_STEALTH_HIDE_PROBE

/* 开机从 /data/adb/ksu/stealth 读回档位。 */
void ksu_stealth_load(void);

u32 ksu_stealth_level(void);
int ksu_stealth_set_level(u32 level);

/*
 * dispatch 判定 1：是否对当前调用者隐瞒"我是管理器"。
 * 档位 1 起对除 uid 0 以外的所有调用者成立，管理器自己也不豁免，于是
 * 管理器界面伪装成"未安装"——这就是 CoreSU 原版的隐身行为。
 * uid 0 豁免只为了留一条自救通道，不削弱伪装效果。
 */
bool ksu_stealth_manager_hidden(void);

/* dispatch 判定 2：档位 2 起，当前调用者拿到"无 KSU 指纹"的 GET_INFO。 */
bool ksu_stealth_probe_filtered(void);

extern const struct ksu_extension_handler_ops ksu_extension_stealth_ops;
int ksu_stealth_wipe(u32 extension_id);

#endif // __KSU_H_STEALTH
