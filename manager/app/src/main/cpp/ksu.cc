//
// Created by weishu on 2022/12/9.
//

#include <sys/prctl.h>
#include <cstdint>
#include <cstring>
#include <cstdio>
#include <unistd.h>
#include <utility>
#include <android/log.h>
#include <dirent.h>
#include <cstdlib>

#include <unistd.h>
#include <climits>
#include <sys/syscall.h>
#include <cerrno>
#include "ksu.h"

static int fd = -1;

static inline int scan_driver_fd() {
    const char *kName = "[ksu_driver]";
    DIR *dir = opendir("/proc/self/fd");
    if (!dir) {
        return -1;
    }

    int found = -1;
    struct dirent *de;
    char path[64];
    char target[PATH_MAX];

    while ((de = readdir(dir)) != nullptr) {
        if (de->d_name[0] == '.') {
            continue;
        }

        char *endptr = nullptr;
        long fd_long = strtol(de->d_name, &endptr, 10);
        if (!de->d_name[0] || *endptr != '\0' || fd_long < 0 || fd_long > INT_MAX) {
            continue;
        }

        snprintf(path, sizeof(path), "/proc/self/fd/%s", de->d_name);
        ssize_t n = readlink(path, target, sizeof(target) - 1);
        if (n < 0) {
            continue;
        }
        target[n] = '\0';

        const char *base = strrchr(target, '/');
        base = base ? base + 1 : target;

        if (strstr(base, kName)) {
            found = (int)fd_long;
            break;
        }
    }

    closedir(dir);
    return found;
}

template<typename... Args>
static int ksuctl(unsigned long op, Args &&... args) {

    if (fd < 0) {
        fd = scan_driver_fd();
    }

    static_assert(sizeof...(Args) <= 1, "ioctl expects at most one extra argument");

    return ioctl(fd, op, std::forward<Args>(args)...);
}

static struct ksu_get_info_cmd g_version {};

struct ksu_get_info_cmd get_info() {
    if (!g_version.version) {
        if (ksuctl(KSU_IOCTL_GET_INFO, &g_version) < 0) {
            ksuctl(KSU_IOCTL_GET_INFO_LEGACY, &g_version);
            g_version.uapi_version = 0;
        }
    }
    return g_version;
}

/*
 * GET_INFO 的结果是进程级静态缓存（g_version），而"是不是管理器""版本号"全从它来。
 * 隐身档位一变，这个缓存就过期了：开了隐身界面还当自己是管理器，关掉了界面还当
 * 自己没装。任何改变内核上报状态的操作之后都必须调一次这个函数。
 */
void ksu_invalidate_info_cache() {
    memset(&g_version, 0, sizeof(g_version));
}

uint32_t get_kernel_uapi_version() {
    auto info = get_info();
    return info.uapi_version;
}

uint32_t get_manager_uapi_version() {
    return KERNEL_SU_UAPI_VERSION;
}

uint32_t get_version() {
    auto info = get_info();
    return info.version;
}

bool get_allow_list(struct ksu_new_get_allow_list_cmd *cmd) {
    return ksuctl(KSU_IOCTL_NEW_GET_ALLOW_LIST, cmd) == 0;
}

bool is_safe_mode() {
    struct ksu_check_safemode_cmd cmd = {};
    ksuctl(KSU_IOCTL_CHECK_SAFEMODE, &cmd);
    return cmd.in_safe_mode;
}

bool is_lkm_mode() {
    auto info = get_info();
    if (info.version > 0) {
        return (info.flags & KSU_GET_INFO_FLAG_LKM) != 0;
    }
    return (legacy_get_info().second & KSU_GET_INFO_FLAG_LKM) != 0;
}

bool is_lkm_bundled() {
    auto info = get_info();
    return (info.flags & KSU_GET_INFO_FLAG_LKM) != 0 &&
           (info.flags & KSU_GET_INFO_FLAG_BUNDLED) != 0;
}

bool is_late_load_mode() {
    auto info = get_info();
    if (info.version > 0) {
        return (info.flags & KSU_GET_INFO_FLAG_LATE_LOAD) != 0;
    }
    return false;
}

bool is_manager() {
    auto info = get_info();
    if (info.version > 0) {
        return (info.flags & KSU_GET_INFO_FLAG_MANAGER) != 0;
    }
    return legacy_get_info().first > 0;
}

bool is_pr_build() {
    auto info = get_info();
    if (info.version > 0) {
        return (info.flags & KSU_GET_INFO_FLAG_PR_BUILD) != 0;
    }
    return false;
}

bool uid_should_umount(int uid) {
    struct ksu_uid_should_umount_cmd cmd = {};
    cmd.uid = uid;
    ksuctl(KSU_IOCTL_UID_SHOULD_UMOUNT, &cmd);
    return cmd.should_umount;
}

bool set_app_profile(const app_profile *profile) {
    struct ksu_set_app_profile_cmd cmd = {};
    cmd.profile = *profile;
    return ksuctl(KSU_IOCTL_SET_APP_PROFILE, &cmd) == 0;
}

int get_app_profile(app_profile *profile) {
    struct ksu_get_app_profile_cmd cmd = {.profile = *profile};
    int ret = ksuctl(KSU_IOCTL_GET_APP_PROFILE, &cmd);
    *profile = cmd.profile;
    return ret;
}

bool set_su_enabled(bool enabled) {
    struct ksu_set_feature_cmd cmd = {};
    cmd.feature_id = KSU_FEATURE_SU_COMPAT;
    cmd.value = enabled ? 1 : 0;
    return ksuctl(KSU_IOCTL_SET_FEATURE, &cmd) == 0;
}

bool is_su_enabled() {
    struct ksu_get_feature_cmd cmd = {};
    cmd.feature_id = KSU_FEATURE_SU_COMPAT;
    if (ksuctl(KSU_IOCTL_GET_FEATURE, &cmd) != 0) {
        return false;
    }
    if (!(cmd.supported & KSU_FEATURE_FLAG_SUPPORTED)) {
        return false;
    }
    return cmd.value != 0;
}

static inline bool get_feature(uint32_t feature_id, uint64_t *out_value, bool *out_supported) {
    struct ksu_get_feature_cmd cmd = {};
    cmd.feature_id = feature_id;
    if (ksuctl(KSU_IOCTL_GET_FEATURE, &cmd) != 0) {
        return false;
    }
    if (out_value) *out_value = cmd.value;
    if (out_supported) *out_supported = cmd.supported & KSU_FEATURE_FLAG_SUPPORTED;
    return true;
}

static inline bool set_feature(uint32_t feature_id, uint64_t value) {
    struct ksu_set_feature_cmd cmd = {};
    cmd.feature_id = feature_id;
    cmd.value = value;
    return ksuctl(KSU_IOCTL_SET_FEATURE, &cmd) == 0;
}

bool set_kernel_umount_enabled(bool enabled) {
    return set_feature(KSU_FEATURE_KERNEL_UMOUNT, enabled ? 1 : 0);
}

bool is_kernel_umount_enabled() {
    uint64_t value = 0;
    bool supported = false;
    if (!get_feature(KSU_FEATURE_KERNEL_UMOUNT, &value, &supported)) {
        return false;
    }
    if (!supported) {
        return false;
    }
    return value != 0;
}

int set_selinux_hide_enabled(bool enabled) {
    if (!set_feature(KSU_FEATURE_SELINUX_HIDE, enabled ? 1 : 0)) {
        return -errno;
    }
    return 0;
}

bool is_selinux_hide_enabled() {
    uint64_t value = 0;
    bool supported = false;
    if (!get_feature(KSU_FEATURE_SELINUX_HIDE, &value, &supported)) {
        return false;
    }
    if (!supported) {
        return false;
    }
    return value != 0;
}

int set_mount_hide_enabled(bool enabled) {
    if (!set_feature(KSU_FEATURE_MOUNT_HIDE, enabled ? 1 : 0)) {
        return -errno;
    }
    return 0;
}

bool is_mount_hide_enabled() {
    uint64_t value = 0;
    bool supported = false;
    if (!get_feature(KSU_FEATURE_MOUNT_HIDE, &value, &supported)) {
        return false;
    }
    if (!supported) {
        return false;
    }
    return value != 0;
}

int set_avc_spoof_enabled(bool enabled) {
    return set_feature(KSU_FEATURE_AVC_SPOOF, enabled ? 1 : 0) ? 0 : -errno;
}

bool is_avc_spoof_enabled() {
    uint64_t value = 0;
    bool supported = false;
    return get_feature(KSU_FEATURE_AVC_SPOOF, &value, &supported) && supported && value != 0;
}

// Custom
DEFINE_CACHED_GETTER(full_version, KSU_IOCTL_GET_FULL_VERSION, ksu_get_full_version_cmd, version_full, 255)
DEFINE_CACHED_GETTER(hook_type, KSU_IOCTL_HOOK_TYPE, ksu_hook_type_cmd, hook_type, 32)

static int ksu_extension_call(struct ksu_extension_cmd *cmd) {
    return ksuctl(KSU_IOCTL_EXTENSION, cmd);
}

// CoreSU 隐身：value 即档位（0–2）。返回 0 成功，负值为 errno。
int ksu_stealth_get_level() {
    struct ksu_extension_cmd cmd = {};
    cmd.id = KSU_EXTENSION_STEALTH;
    cmd.op = KSU_EXTENSION_GET;
    int ret = ksu_extension_call(&cmd);
    if (ret) return ret;
    return static_cast<int>(cmd.value);
}

int ksu_stealth_set_level(uint32_t level) {
    struct ksu_extension_cmd cmd = {};
    cmd.id = KSU_EXTENSION_STEALTH;
    cmd.op = KSU_EXTENSION_SET;
    cmd.value = level;
    return ksu_extension_call(&cmd);
}

static int ksu_stealth_code_call(struct ksu_stealth_code_cmd *c)
{
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_STEALTH;
    ec.op = KSU_EXTENSION_IO;
    ec.user_ptr = static_cast<uint64_t>(reinterpret_cast<uintptr_t>(c));
    return ksu_extension_call(&ec);
}

int ksu_stealth_code_get(char *out, size_t cap)
{
    struct ksu_stealth_code_cmd c = {};
    size_t len;

    if (!out || cap < 2) return -EINVAL;

    c.op = KSU_STEALTH_CODE_GET;
    int ret = ksu_stealth_code_call(&c);
    if (ret) return ret;

    len = c.len < sizeof(c.code) ? c.len : sizeof(c.code) - 1;
    if (len == 0 || len >= cap) return -ENOSPC;
    memcpy(out, c.code, len);
    out[len] = '\0';
    return static_cast<int>(len);
}

int ksu_stealth_code_set(const char *code)
{
    struct ksu_stealth_code_cmd c = {};

    if (!code) return -EINVAL;

    c.op = KSU_STEALTH_CODE_SET;
    c.len = static_cast<uint32_t>(strnlen(code, sizeof(c.code)));
    memcpy(c.code, code, c.len);
    return ksu_stealth_code_call(&c);
}

int ksu_stealth_code_verify(const char *code)
{
    struct ksu_stealth_code_cmd c = {};

    if (!code) return -EINVAL;

    c.op = KSU_STEALTH_CODE_VERIFY;
    c.len = static_cast<uint32_t>(strnlen(code, sizeof(c.code)));
    memcpy(c.code, code, c.len);
    return ksu_stealth_code_call(&c);
}

int ksu_set_spoof_cpu(const struct ksu_set_spoof_cpu_cmd *cmd) {
    if (!cmd) return -EINVAL;
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_CPU_SPOOF;
    ec.op = KSU_EXTENSION_IO;
    ec.user_ptr = (uint64_t)(uintptr_t)cmd;
    return ksu_extension_call(&ec);
}


int umount_paths_wipe() {
    struct ksu_extension_cmd cmd = {};
    cmd.id = KSU_EXTENSION_UMOUNT_PATHS;
    cmd.op = KSU_EXTENSION_WIPE;
    return ksu_extension_call(&cmd);
}

int umount_paths_add(const char *path, uint32_t flags) {
    if (!path) return -EINVAL;
    struct ksu_extension_umount_cmd uc = {};
    uc.op = KSU_UMOUNT_IO_OP_ADD;
    uc.payload.add.mode = KSU_UMOUNT_ADD;
    uc.payload.add.flags = flags;
    uc.payload.add.arg = (uintptr_t)path;

    struct ksu_extension_cmd cmd = {};
    cmd.id = KSU_EXTENSION_UMOUNT_PATHS;
    cmd.op = KSU_EXTENSION_IO;
    cmd.user_ptr = (uint64_t)(uintptr_t)&uc;
    return ksu_extension_call(&cmd);
}

int umount_paths_delete(const char *path) {
    if (!path) return -EINVAL;
    struct ksu_extension_umount_cmd uc = {};
    uc.op = KSU_UMOUNT_IO_OP_DEL;
    uc.payload.add.mode = KSU_UMOUNT_DEL;
    uc.payload.add.flags = 0;
    uc.payload.add.arg = (uintptr_t)path;

    struct ksu_extension_cmd cmd = {};
    cmd.id = KSU_EXTENSION_UMOUNT_PATHS;
    cmd.op = KSU_EXTENSION_IO;
    cmd.user_ptr = (uint64_t)(uintptr_t)&uc;
    return ksu_extension_call(&cmd);
}

int umount_paths_list(char *buffer, uint32_t buf_size) {
    if (!buffer || buf_size == 0) return -EINVAL;
    struct ksu_extension_umount_cmd uc = {};
    uc.op = KSU_UMOUNT_IO_OP_LIST;
    uc.payload.list.buf_size = buf_size;
    uc.payload.list.arg = (uintptr_t)buffer;

    struct ksu_extension_cmd cmd = {};
    cmd.id = KSU_EXTENSION_UMOUNT_PATHS;
    cmd.op = KSU_EXTENSION_IO;
    cmd.user_ptr = (uint64_t)(uintptr_t)&uc;
    return ksu_extension_call(&cmd);
}

// ----- Dynamic manager -----
int dynamic_manager_get(struct ksu_manager_cmd *cmd) {
    if (!cmd) return -EINVAL;
    cmd->operation = KSU_MANAGER_GET;
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_DYNAMIC_MANAGER;
    ec.op = KSU_EXTENSION_IO;
    ec.user_ptr = (uint64_t)(uintptr_t)cmd;
    return ksu_extension_call(&ec);
}

int dynamic_manager_set(struct ksu_manager_cmd *cmd) {
    if (!cmd) return -EINVAL;
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_DYNAMIC_MANAGER;
    ec.op = KSU_EXTENSION_IO;
    ec.user_ptr = (uint64_t)(uintptr_t)cmd;
    return ksu_extension_call(&ec);
}
