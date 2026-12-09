#include <linux/err.h>
#include <linux/fs.h>
#include <linux/version.h>

#include "objsec.h"
#include "selinux/selinux.h"
#include "klog.h"

/*
 * SukiSU Nova resolves the SELinux LSM blob offset from the kernel's own .BTF at
 * init time, because 6.6 moved inode_security_struct behind
 * lsm_blob_sizes.lbs_inode.
 *
 * That path cannot work on this device. /proc/kallsyms exposes
 * bpf_lsm_blob_sizes but no selinux_blob_sizes, so &selinux_blob_sizes has no
 * valid address inside a loadable module, copy_from_kernel_nofault() fails, and
 * ksu_selinux_inode_init() returned an error that made kernelsu_init() give up
 * outright: the module loaded, logged nothing useful to the user, and could not
 * grant SU - which is indistinguishable from "the exploit did nothing".
 *
 * A module is compiled against the kernel that will load it, so objsec.h's
 * selinux_inode() and selinux_superblock() already resolve the blob offset the
 * way that exact kernel does. Use them, exactly as upstream KernelSU does. No
 * exported symbol, no BTF parse, no runtime offset lookup - and every other
 * SukiSU Nova kernel feature (stealth, sulog, kpm, susfs) is left as it was.
 */

struct inode_security_struct *ksu_selinux_inode(const struct inode *inode)
{
    return selinux_inode(inode);
}

struct superblock_security_struct *ksu_selinux_superblock(const struct super_block *sb)
{
#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 13, 0)
    return sb->s_security;
#else
    return selinux_superblock(sb);
#endif
}
