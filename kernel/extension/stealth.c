// SPDX-License-Identifier: GPL-2.0
/*
 * 隐身（stealth）—— CoreSU 特性，作为第 7 个 extension 暴露给管理器。
 *
 * 隐身只有一个开关（KSU_EXTENSION_STEALTH 的 value：0 关 / 1 开）：
 *
 *   0  KSU_STEALTH_OFF
 *      关闭，GET_INFO 行为与上游一致。
 *
 *   1  KSU_STEALTH_HIDE_FLAG
 *      对除 uid 0 以外的所有调用者（**管理器自己也不例外**）只做一件事：
 *      GET_INFO 不再上报 KSU_GET_INFO_FLAG_MANAGER。管理器因此认为
 *      is_manager == false，至于界面显示成什么，由它自己按 is_manager 判断，
 *      内核不参与。不拦 su、不碰任何界面 —— 与原版 CoreSU 一致。
 *      uid 0（su 会话 / 真 root shell）豁免，始终能看到真实情况。
 *
 * 状态持久化在 /data/adb/ksu/stealth，单字节 '0'..'1'，开机读回；
 * 旧 CoreSU 写入的 '1' 在这里同样表示开启。
 *
 * 另有一条独立通道：密令（救回码）读写，见 io_handler。真源是磁盘
 * /data/adb/ksu/stealth_code，App 私有存储只是缓存 —— 清 App 数据不会把
 * 密令一起清掉，也不会退回出厂值 70707。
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

    if (kernel_read(fp, &c, 1, &pos) == 1 && c >= '0' && c <= '9') {
        level = (u32)(c - '0');
        /* 旧版本写过 '2'：第二档已删掉，按"开"处理，免得升级后突然变回明装。 */
        if (level > KSU_STEALTH_MAX_LEVEL)
            level = KSU_STEALTH_MAX_LEVEL;
    }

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

    /* 只有一个开关：旧管理器还传 2 时按"开"处理，不报错。 */
    if (level > KSU_STEALTH_MAX_LEVEL)
        level = KSU_STEALTH_MAX_LEVEL;

    ret = ksu_stealth_persist(level);
    if (ret)
        return ret;

    WRITE_ONCE(ksu_stealth_state, level);
    pr_info("stealth: set level %u\n", level);
    return 0;
}

/*
 * 隐身核心判定：**对当前这个调用者，内核要不要装成"这台机器没装过 KSU"**。
 *
 * 两个消费点，合起来就是完整的无 root 状态：
 *
 *   1) supercall/dispatch.c —— GET_INFO 不再上报 KSU_GET_INFO_FLAG_MANAGER；
 *   2) manager_identity.h 的 is_manager() —— 直接返回 false，于是全部
 *      only_manager / manager_or_root / GRANT_ROOT 入口对管理器关闭：
 *      读不到版本和 UAPI、列不出模块、拿不到 su、连隐身开关本身也读不出来。
 *
 * 也就是说管理器退化成一个"还没拿到 root 权限的普通 App"，这正是它自己的
 * 无 root 界面，不需要任何刻意掩饰。
 *
 * 唯一豁免 uid 0（真正的 root shell / adb root），留着出口：
 *   su -c '/data/adb/ksu/bin/ksud extension set 6 0'
 * adb shell（uid 2000）不豁免。
 */
bool ksu_stealth_hide_manager_flag(void)
{
    if (ksu_stealth_level() < KSU_STEALTH_HIDE_FLAG)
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
