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
 * 隐身核心判定：对当前调用者，内核要不要装成"这台机器没有 root"。
 * 档位 1 起对除 uid 0 以外的所有调用者成立，管理器自己也不豁免。
 *
 * 两处消费：dispatch.c 据此不再上报 MANAGER 位（界面伪装"未安装"），
 * perm.c 的 allowed_for_su() 据此拒绝 GRANT_ROOT（App 连 su 都拿不到）。
 * 两条合起来才是"完全没有 root 权限"，只做前者会退化成"预览模式"。
 */
bool ksu_stealth_caller_hidden(void);

/* dispatch 判定 2：档位 2 起，当前调用者拿到"无 KSU 指纹"的 GET_INFO。 */
bool ksu_stealth_probe_filtered(void);

extern const struct ksu_extension_handler_ops ksu_extension_stealth_ops;

/*
 * 密令（救回码）读写。走 KSU_EXTENSION_IO，raw 指向
 * struct ksu_stealth_code_cmd（见 uapi/stealth.h）。
 * 磁盘 /data/adb/ksu/stealth_code 是真源，隐身状态下也能读能写 ——
 * 这条通道就是为了"没有 root 时也能验密令"而存在的。
 */
int ksu_extension_stealth_io(u32 id, void __user *raw);
int ksu_stealth_wipe(u32 extension_id);

#endif // __KSU_H_STEALTH
