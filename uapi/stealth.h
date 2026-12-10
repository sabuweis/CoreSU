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
 * 为什么要走内核：隐身只改内核的上报内容（GET_INFO 的 MANAGER 位），管理器
 * 自己因此认为"没装"。这时候 App 里不能有任何依赖"我是管理器"的界面入口，
 * 校验密令只能靠一条不经过 is_manager 判断的通道 —— 就是这个 ioctl。
 * 走内核还顺带解决"清 App 数据就丢密令"：真源在磁盘上，内核直接读写。
 *
 * 走 KSU_EXTENSION_IO，cmd.user_ptr 指向 struct ksu_stealth_code_cmd。
 * 能调到的只有 root 和真正的管理器：extension ioctl 的 perm 是
 * manager_or_root，而 is_manager() 不受隐身影响（隐身只改 GET_INFO 上报）。
 * 普通 App 摸不到这条通道，密令不会被读走。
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
