// SPDX-License-Identifier: GPL-2.0
/*
 * CoreSU stealth mode
 *
 * When enabled, the kernel stops reporting KSU_GET_INFO_FLAG_MANAGER in
 * GET_INFO, so the manager app sees is_manager == false and renders the
 * "not installed" state. The state is persisted in
 * /data/adb/ksu/stealth as '0' / '1'.
 */
#include <linux/types.h>
#include <linux/err.h>
#include <linux/errno.h>
#include <linux/fs.h>
#include <linux/file.h>
#include <linux/fcntl.h>
#include <linux/cred.h>

#include "manager/stealth.h"
#include "ksu.h"
#include "klog.h"

#define KSU_STEALTH_PATH "/data/adb/ksu/stealth"

static bool ksu_stealth_enabled;
static bool ksu_stealth_loaded;

/**
 * Read the persistent state with ksu_cred. Returns 0/1 on success,
 * -ENOENT is normalized to 0 (file absent means disabled), other
 * errors are returned so the caller can retry later.
 */
static int ksu_stealth_read_locked(void)
{
	struct file *fp;
	const struct cred *saved;
	char c = '0';
	loff_t pos = 0;
	ssize_t n;

	if (!ksu_cred)
		return -EAGAIN;

	saved = override_creds(ksu_cred);
	fp = filp_open(KSU_STEALTH_PATH, O_RDONLY, 0);
	if (IS_ERR(fp)) {
		int err = PTR_ERR(fp);
		revert_creds(saved);
		if (err == -ENOENT)
			return 0;
		return err;
	}

	n = kernel_read(fp, &c, 1, &pos);
	filp_close(fp, NULL);
	revert_creds(saved);

	if (n < 0)
		return (int)n;
	return (n == 1 && c == '1') ? 1 : 0;
}

bool ksu_stealth_is_enabled(void)
{
	if (!ksu_stealth_loaded) {
		int ret = ksu_stealth_read_locked();

		if (ret < 0)
			return ksu_stealth_enabled;

		ksu_stealth_enabled = (ret == 1);
		ksu_stealth_loaded = true;
		pr_info("stealth: loaded, %s\n",
			ksu_stealth_enabled ? "enabled" : "disabled");
	}

	return ksu_stealth_enabled;
}

int ksu_stealth_set(bool enabled)
{
	struct file *fp;
	const struct cred *saved;
	char c = enabled ? '1' : '0';
	loff_t pos = 0;
	ssize_t n;

	if (!ksu_cred)
		return -EAGAIN;

	saved = override_creds(ksu_cred);
	fp = filp_open(KSU_STEALTH_PATH, O_WRONLY | O_CREAT | O_TRUNC, 0644);
	if (IS_ERR(fp)) {
		int err = PTR_ERR(fp);
		revert_creds(saved);
		return err;
	}

	n = kernel_write(fp, &c, 1, &pos);
	filp_close(fp, NULL);
	revert_creds(saved);

	if (n != 1)
		return n < 0 ? (int)n : -EIO;

	ksu_stealth_enabled = enabled;
	ksu_stealth_loaded = true;
	pr_info("stealth: set to %d\n", enabled ? 1 : 0);
	return 0;
}
