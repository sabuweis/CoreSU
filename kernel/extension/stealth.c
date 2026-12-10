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
 *      对**非 root 且非管理器**的调用者把 GET_INFO 的 version 报成 0，第三方
 *      "是否装了 CoreSU"的探测拿不到版本指纹，features/uapi 仍可读。
 *      管理器自身与 root 进程永远看到真实版本。
 *
 *      旧 CoreSU 这一档是"连管理器自己的 KSU_GET_INFO_FLAG_MANAGER 也抹掉"，
 *      后果是管理器把自己判成未安装、整界面退化成预览模式，而关掉隐身的
 *      入口本身也被隐藏，只能重启前改文件才恢复。那是自伤设计，不沿用：
 *      认主信息不参与隐身。档位常量名保留，持久化数值不变。
 *
 *   2  KSU_STEALTH_HIDE_PROBE
 *      在 1 的基础上，对**非 root 且非管理器**的调用者把 GET_INFO 抹成
 *      "没有 KSU 的内核"（flags/features/version/uapi_version 全零），使第三方
 *      App 的"是否装了 KernelSU/CoreSU"探测失效；root 进程（ksud）与管理器
 *      自身仍拿到完整信息，功能不受影响。这一档才是可长期开启的形态。
 *
 * 状态持久化在 /data/adb/ksu/stealth，单字节 '0'..'2'，开机读回。
 * 旧 CoreSU 写入的 '1' 在这里仍然表示档位 1，行为不变。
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

#include "extension/stealth.h"
#include "manager/manager_identity.h"
#include "ksu.h"
#include "klog.h" // IWYU pragma: keep

#define KSU_STEALTH_PATH "/data/adb/ksu/stealth"
/* 旧 CoreSU（/data/adb/csu 路径隔离版）写的档位，首次开机迁移过来。 */
#define KSU_STEALTH_PATH_LEGACY "/data/adb/csu/stealth"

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
 * dispatch 判定 1：是否对这个调用者隐瞒"我是管理器"。
 *
 * 这是 CoreSU 原版语义，也是隐身模式存在的全部理由：档位 1 起，内核在
 * GET_INFO 里不再上报 KSU_GET_INFO_FLAG_MANAGER，管理器 App 于是认为
 * is_manager == false，整个界面伪装成"未安装"。管理器自己也在伪装范围内，
 * 不作豁免——豁免它等于让隐身半途而废。
 *
 * 唯一豁免 uid 0（su 会话与 ksud CLI）。管理器 App 与管理器进程都不是 uid 0，
 * 伪装效果一分不扣；但这保证了隐身把自己锁死后，仍能从 root shell 把档位
 * 改回来（ksud extension set 6 0），不必等下次开机。
 */
bool ksu_stealth_manager_hidden(void)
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

const struct ksu_extension_handler_ops ksu_extension_stealth_ops = {
    .get = stealth_get_value,
    .set = stealth_set_value,
};

int ksu_stealth_wipe(u32 extension_id)
{
    /* WIPE 只清运行态；持久文件跟着回到 0，避免下次开机又生效。 */
    return ksu_stealth_set_level(KSU_STEALTH_OFF);
}
