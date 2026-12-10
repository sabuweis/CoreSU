// SPDX-License-Identifier: GPL-2.0
/*
 * 隐身（stealth）—— CoreSU 特性，作为第 7 个 extension 暴露给管理器。
 *
 * 档位（KSU_EXTENSION_STEALTH 的 value 即档位）：
 *
 *   0  KSU_STEALTH_OFF
 *      关闭，GET_INFO 行为与上游一致。
 *
 *   1  KSU_STEALTH_HIDE_FLAG
 *      对除 uid 0 以外的所有调用者（**管理器自己也不例外**）做两件事：
 *        a) GET_INFO 不再上报 KSU_GET_INFO_FLAG_MANAGER
 *        b) GRANT_ROOT 直接拒（kernel/supercall/perm.c 的 allowed_for_su）
 *      只做 a) 是不够的：isManager 变 false 之后 App 的 su 依然成功，
 *      rootAvailable() 仍为 true，界面退化成"预览模式 + 一条警告卡片"，
 *      功能照旧能用 —— 那叫半隐身。补上 b) 之后 App 连 su 都拿不到，
 *      界面才真正走"未安装"分支：没版本号、没模块列表、没有任何 root 能力。
 *      管理器与管理器进程都不是 uid 0，一样被挡在门外。
 *
 *   2  KSU_STEALTH_HIDE_PROBE
 *      在 1 的基础上，对除 uid 0 以外的调用者把 GET_INFO 抹成
 *      "没有 KSU 的内核"（flags/features/version/uapi_version 全零），使第三方
 *      App 的"是否装了 KernelSU/CoreSU"探测失效。这一档对第三方最彻底。
 *
 * 状态持久化在 /data/adb/ksu/stealth，单字节 '0'..'2'，开机读回。
 * 这三档之外还有一条独立的通道：密令（救回码）的读写，见 io_handler。
 * 密令的真源是磁盘 /data/adb/ksu/stealth_code，App 私有存储只是缓存 ——
 * 清 App 数据不会把密令一起清掉，也不会退回出厂值 70707。
 *
 * 状态持久化在 /data/adb/ksu/stealth，单字节 '0'..'2'，开机读回。
 * 旧 CoreSU 写入的 '1' 在这里仍然表示档位 1。
 */
#include <linux/cred.h>
#include <linux/err.h>
#include <linux/errno.h>
#include <linux/fcntl.h>
#include <linux/file.h>
#include <linux/fs.h>
#include <linux/kernel.h>
#include <linux/sched.h>
#include <linux/string.h>
#include <linux/types.h>
#include <linux/uidgid.h>
#include <linux/uaccess.h>

#include "extension/stealth.h"
#include "uapi/stealth.h"
#include "manager/manager_identity.h"
#include "ksu.h"
#include "klog.h" // IWYU pragma: keep

#define KSU_STEALTH_PATH "/data/adb/ksu/stealth"
/* 旧 CoreSU（/data/adb/csu 路径隔离版）写的档位，首次开机迁移过来。 */
#define KSU_STEALTH_PATH_LEGACY "/data/adb/csu/stealth"

/* 密令（救回码）。磁盘是唯一真源，App 侧只是缓存。 */
#define KSU_STEALTH_CODE_PATH "/data/adb/ksu/stealth_code"
#define KSU_STEALTH_CODE_PATH_LEGACY "/data/adb/csu/stealth_code"
#define KSU_STEALTH_CODE_DIGITS 12

/* 档位只在 ksu_stealth_set_level() 里整字写入，读侧用 READ_ONCE 取值。 */
static u32 ksu_stealth_state __read_mostly = KSU_STEALTH_OFF;

u32 ksu_stealth_level(void)
{
    return READ_ONCE(ksu_stealth_state);
}

static int ksu_stealth_persist(u32 level)
{
    struct file *fp;
    const struct cred *saved;
    char c = (char)('0' + level);
    loff_t off = 0;

    if (!ksu_cred)
        return -EAGAIN;

    saved = override_creds(ksu_cred);
    fp = filp_open(KSU_STEALTH_PATH, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (IS_ERR(fp)) {
        int err = PTR_ERR(fp);
        revert_creds(saved);
        return err;
    }

    if (kernel_write(fp, &c, 1, &off) != 1)
        pr_warn("stealth: short write to %s\n", KSU_STEALTH_PATH);

    filp_close(fp, NULL);
    revert_creds(saved);
    return 0;
}

void ksu_stealth_load(void)
{
    struct file *fp;
    char c = 0;
    loff_t pos = 0;
    u32 level = KSU_STEALTH_OFF;
    bool migrated = false;

    fp = filp_open(KSU_STEALTH_PATH, O_RDONLY, 0);
    if (IS_ERR(fp)) {
        /* 新路径没有：试旧 CoreSU 的路径，读到就迁到新路径。 */
        fp = filp_open(KSU_STEALTH_PATH_LEGACY, O_RDONLY, 0);
        migrated = !IS_ERR(fp);
    }
    if (IS_ERR(fp)) {
        /* 两个都不存在 = 关闭；保持 0，下次仍可切档。 */
        WRITE_ONCE(ksu_stealth_state, KSU_STEALTH_OFF);
        return;
    }

    if (kernel_read(fp, &c, 1, &pos) == 1 && c >= '0' &&
        c <= (char)('0' + KSU_STEALTH_MAX_LEVEL))
        level = (u32)(c - '0');

    filp_close(fp, NULL);
    WRITE_ONCE(ksu_stealth_state, level);

    if (migrated) {
        int ret = ksu_stealth_persist(level);
        pr_info("stealth: migrated legacy level %u (ret %d)\n", level, ret);
        return;
    }

    pr_info("stealth: loaded level %u\n", level);
}

int ksu_stealth_set_level(u32 level)
{
    int ret;

    if (level > KSU_STEALTH_MAX_LEVEL)
        return -EINVAL;

    ret = ksu_stealth_persist(level);
    if (ret)
        return ret;

    WRITE_ONCE(ksu_stealth_state, level);
    pr_info("stealth: set level %u\n", level);
    return 0;
}

/*
 * 隐身档位的核心判定：**对当前这个调用者，内核要不要装成"这台机器没有 root"**。
 * 有两处用到它，缺一不可：
 *
 *   1. supercall/dispatch.c —— 不再上报 KSU_GET_INFO_FLAG_MANAGER，管理器 App
 *      于是认为 is_manager == false，界面伪装成"未安装"。
 *   2. supercall/perm.c 的 allowed_for_su() —— 连 GRANT_ROOT 一起拒。
 *      只做第 1 条是不够的：is_manager 变 false 之后 App 的 su 依然成功，
 *      rootAvailable() 仍为 true，界面就退化成"预览模式"（首页多一条警告卡片），
 *      功能照旧能用 —— 那叫半隐身。把 root 也断了，App 才真正走"未安装"分支。
 *
 * 管理器自己也在伪装范围内，不作豁免：豁免它等于让隐身半途而废。
 *
 * 唯一豁免 uid 0（su 会话 / 真正的 root shell）。管理器 App 与管理器进程都不是
 * uid 0，伪装效果一分不扣；但这保证隐身把自己锁死后仍能把档位改回来
 * （ksud extension set 6 0），不必等下次开机。
 *
 * 注意 uid 0 之外都要挡 —— adb shell（uid 2000）不豁免。
 */
bool ksu_stealth_caller_hidden(void)
{
    if (ksu_stealth_level() < KSU_STEALTH_HIDE_FLAG)
        return false;

    return current_uid().val != 0;
}

bool ksu_stealth_probe_filtered(void)
{
    if (ksu_stealth_level() < KSU_STEALTH_HIDE_PROBE)
        return false;

    return current_uid().val != 0;
}

static int stealth_get_value(u32 extension_id, u64 *value)
{
    if (!value)
        return -EINVAL;

    *value = ksu_stealth_level();
    return 0;
}

static int stealth_set_value(u32 extension_id, u64 value)
{
    return ksu_stealth_set_level((u32)value);
}

/*
 * 密令只允许 1..12 位数字；'0' 开头的长度差不能忽略（"007" 和 "7" 不是同一个码），
 * 所以比较一律在"纯数字串"上做，不做数值归一化。
 */
static int stealth_code_canon(const char *src, size_t len, char *dst, size_t cap)
{
	size_t i, n = 0;

	if (!src || !dst || cap == 0)
		return -EINVAL;
	if (len == 0 || len >= cap)
		return -EINVAL;

	for (i = 0; i < len; i++) {
		char c = src[i];

		if (c >= '0' && c <= '9') {
			dst[n++] = c;
			continue;
		}
		/* 文件末尾的换行、空行之类宽容掉 */
		if (c == '\n' || c == '\r' || c == ' ' || c == '\t')
			continue;
		return -EINVAL;
	}

	if (n == 0 || n > KSU_STEALTH_CODE_DIGITS)
		return -EINVAL;

	dst[n] = '\0';
	return 0;
}

/* 从磁盘读密令，返回纯数字串（失败返回负 errno）。 */
static int stealth_code_read(char *buf, size_t cap)
{
	struct file *fp;
	const struct cred *saved;
	loff_t pos = 0;
	ssize_t n;
	char raw[KSU_STEALTH_CODE_MAX * 2];

	if (!ksu_cred)
		return -EAGAIN;
	if (!buf || cap == 0)
		return -EINVAL;

	saved = override_creds(ksu_cred);
	fp = filp_open(KSU_STEALTH_CODE_PATH, O_RDONLY, 0);
	if (IS_ERR(fp)) {
		fp = filp_open(KSU_STEALTH_CODE_PATH_LEGACY, O_RDONLY, 0);
		if (IS_ERR(fp)) {
			revert_creds(saved);
			return -ENOENT;
		}
	}

	n = kernel_read(fp, raw, sizeof(raw), &pos);
	filp_close(fp, NULL);
	revert_creds(saved);

	if (n <= 0)
		return -ENOENT;

	return stealth_code_canon(raw, (size_t)n, buf, cap);
}

/* 把密令写进磁盘（600 root:root，和其余 ksu 状态同一套 cred 处理）。 */
static int stealth_code_write(const char *code)
{
	struct file *fp;
	const struct cred *saved;
	loff_t off = 0;
	size_t len;

	if (!code)
		return -EINVAL;
	if (!ksu_cred)
		return -EAGAIN;

	len = strlen(code);
	if (len == 0 || len > KSU_STEALTH_CODE_DIGITS)
		return -EINVAL;

	saved = override_creds(ksu_cred);
	fp = filp_open(KSU_STEALTH_CODE_PATH, O_WRONLY | O_CREAT | O_TRUNC, 0600);
	if (IS_ERR(fp)) {
		int err = PTR_ERR(fp);

		revert_creds(saved);
		return err;
	}

	if (kernel_write(fp, code, len, &off) != (ssize_t)len) {
		pr_warn("stealth: short write to %s\n", KSU_STEALTH_CODE_PATH);
		filp_close(fp, NULL);
		revert_creds(saved);
		return -EIO;
	}

	filp_close(fp, NULL);
	revert_creds(saved);
	return 0;
}

/*
 * KSU_EXTENSION_IO 入口。cmd.user_ptr 指向 struct ksu_stealth_code_cmd。
 * 一次 copy_from_user，之后只碰内核栈上的副本。
 */
int ksu_extension_stealth_io(u32 extension_id, void __user *arg)
{
	struct ksu_stealth_code_cmd cmd;
	char canon[KSU_STEALTH_CODE_MAX];
	char cur[KSU_STEALTH_CODE_MAX];
	size_t len;
	int ret;

	if (!arg)
		return -EINVAL;
	if (copy_from_user(&cmd, arg, sizeof(cmd)))
		return -EFAULT;
	/* len 来自用户态，先夹住再用。 */
	if (cmd.len > sizeof(cmd.code))
		return -EINVAL;

	switch (cmd.op) {
	case KSU_STEALTH_CODE_GET:
		ret = stealth_code_read(cur, sizeof(cur));
		if (ret)
			return ret;
		len = strlen(cur);
		if (len >= sizeof(cmd.code))
			return -ENOSPC;
		memset(cmd.code, 0, sizeof(cmd.code));
		memcpy(cmd.code, cur, len);
		cmd.len = (u32)len;
		if (copy_to_user(arg, &cmd, sizeof(cmd)))
			return -EFAULT;
		return 0;

	case KSU_STEALTH_CODE_SET:
		ret = stealth_code_canon(cmd.code, cmd.len, canon, sizeof(canon));
		if (ret)
			return ret;
		ret = stealth_code_write(canon);
		pr_info("stealth: rescue code %s\n", ret ? "set failed" : "updated");
		return ret;

	case KSU_STEALTH_CODE_VERIFY:
		ret = stealth_code_canon(cmd.code, cmd.len, canon, sizeof(canon));
		if (ret)
			return ret;
		ret = stealth_code_read(cur, sizeof(cur));
		if (ret)
			return ret;
		return strcmp(canon, cur) ? -EACCES : 0;

	default:
		return -EOPNOTSUPP;
	}
}

const struct ksu_extension_handler_ops ksu_extension_stealth_ops = {
    .get = stealth_get_value,
    .set = stealth_set_value,
};

/* 密令读写走 KSU_EXTENSION_IO（io_handler 不在 ops 里，见下面注册表）。 */

int ksu_stealth_wipe(u32 extension_id)
{
    /* WIPE 只清运行态；持久文件跟着回到 0，避免下次开机又生效。 */
    return ksu_stealth_set_level(KSU_STEALTH_OFF);
}
