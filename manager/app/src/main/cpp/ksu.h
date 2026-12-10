//
// Created by weishu on 2022/12/9.
//

#ifndef KERNELSU_KSU_H
#define KERNELSU_KSU_H

#include <cstdint>
#include <sys/ioctl.h>
#include <sys/prctl.h>
#include <utility>

#include "uapi/ksu.h"
#include "uapi/stealth.h"

uint32_t get_kernel_uapi_version();

uint32_t get_manager_uapi_version();

uint32_t get_version();

bool uid_should_umount(int uid);

bool is_safe_mode();

bool is_lkm_mode();

bool is_lkm_bundled();

bool is_late_load_mode();

bool is_manager();

bool is_pr_build();

using p_key_t = char[KSU_MAX_PACKAGE_NAME];

bool set_app_profile(const app_profile *profile);

int get_app_profile(app_profile *profile);

// Su compat
bool set_su_enabled(bool enabled);

bool is_su_enabled();

// Kernel umount
bool set_kernel_umount_enabled(bool enabled);

bool is_kernel_umount_enabled();

// SELinux hide
int set_selinux_hide_enabled(bool enabled);

bool is_selinux_hide_enabled();

// Mount hide
int set_mount_hide_enabled(bool enabled);

bool is_mount_hide_enabled();

// AVC log spoof
int set_avc_spoof_enabled(bool enabled);
bool is_avc_spoof_enabled();

// CPU spoof SET-MIDR io passthrough (kept struct layout from
// uapi/supercall.h::ksu_set_spoof_cpu_cmd).
int ksu_set_spoof_cpu(const struct ksu_set_spoof_cpu_cmd *cmd);

// KSU_EXTENSION_UMOUNT_PATHS
int umount_paths_wipe();
int umount_paths_add(const char *path, uint32_t flags);
int umount_paths_delete(const char *path);
int umount_paths_list(char *buffer, uint32_t buf_size);

// KSU_EXTENSION_DYNAMIC_MANAGER
int dynamic_manager_get(struct ksu_manager_cmd *cmd);
int dynamic_manager_set(struct ksu_manager_cmd *cmd);

bool get_allow_list(struct ksu_new_get_allow_list_cmd *);

bool get_full_version(char* buff);
bool get_hook_type(char *buff);

inline std::pair<int, int> legacy_get_info() {
    int32_t version = -1;
    int32_t flags = 0;
    int32_t result = 0;
    prctl(static_cast<int>(0xDEADBEEF), 2, &version, &flags, &result);
    return {version, flags};
}

#define DEFINE_CACHED_GETTER(name, ioctl, cmd_type, field, size) \
    static char g_##name[size] = {0}; \
    bool get_##name(char *buff) { \
        if (g_##name[0] == '\0') { \
            struct cmd_type cmd = {0}; \
            if (ksuctl(ioctl, &cmd) == 0) { \
                snprintf(g_##name, sizeof(g_##name), "%s", cmd.field); \
            } \
        } \
        if (g_##name[0] != '\0') { \
            snprintf(buff, size, "%s", g_##name); \
            return true; \
        } \
        return false; \
    }

// CoreSU 隐身档位（KSU_EXTENSION_STEALTH）
int ksu_stealth_get_level();
int ksu_stealth_set_level(uint32_t level);

/*
 * 密令（救回码）。真源是 /data/adb/ksu/stealth_code，经内核 io_handler 读写，
 * 不需要 root —— 隐身档位打开后 App 拿不到 root shell，这条通道是唯一的读法。
 * 返回 0/-errno；verify 的 0 = 匹配，-EACCES = 不匹配。
 */
void ksu_invalidate_info_cache();

int ksu_stealth_code_get(char *out, size_t cap);
int ksu_stealth_code_set(const char *code);
int ksu_stealth_code_verify(const char *code);

#endif //KERNELSU_KSU_H
