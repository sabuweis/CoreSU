/* SPDX-License-Identifier: GPL-2.0 */
#ifndef __KSU_UAPI_STEALTH_H
#define __KSU_UAPI_STEALTH_H

#include <linux/types.h>

/*
 * 隐身密令（救回码）的读写通道。
 *
 * 真源永远是磁盘上的 /data/adb/ksu/stealth_code（root 600）：
 * 清 App 数据、重装、换管理器都改不掉它。App 私有存储只是缓存。
 *
 * 为什么需要这条内核通道：隐身档位打开后，内核连 GRANT_ROOT 都拒（见
 * kernel/supercall/perm.c 的 allowed_for_su），管理器 App 拿不到 root shell，
 * 就读不到那个文件 —— 而"校验密令"恰好只发生在隐身状态下。旧实现正是死在
 * 这一点：读不到 → 退回出厂值 70707 → 用户自己设的密令一律报错。
 *
 * 走 KSU_EXTENSION_IO，cmd.user_ptr 指向 struct ksu_stealth_code_cmd。
 * 能调到的只有 root 和真正的管理器：extension ioctl 的 perm 是
 * manager_or_root，而 is_manager() 不受隐身影响（隐身只改 GET_INFO 上报与
 * GRANT_ROOT）。普通 App 摸不到这条通道，密令不会被读走。
 */
#define KSU_STEALTH_CODE_MAX 16

/* 读出磁盘上的密令。out: len + code[]。 */
#define KSU_STEALTH_CODE_GET 0u
/* 写入磁盘。in: len + code[]。隐身状态下也能写，不需要 root。 */
#define KSU_STEALTH_CODE_SET 1u
/* 只比对，不回传明文。0 = 匹配；-EACCES = 不匹配；-ENOENT = 磁盘上没有密令。 */
#define KSU_STEALTH_CODE_VERIFY 2u

struct ksu_stealth_code_cmd {
	__u32 op;
	__u32 len; /* 有效字节数，不含结尾 NUL */
	char code[KSU_STEALTH_CODE_MAX];
};

#endif /* __KSU_UAPI_STEALTH_H */
