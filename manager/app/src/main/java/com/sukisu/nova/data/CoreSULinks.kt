package com.sukisu.nova.data

/**
 * CoreSU 项目的全部对外身份与地址，集中在此文件。
 *
 * 换仓库、换域名、换联系方式时只改这里，其余 UI / 更新器 / 关于页都会跟着走。
 * 以 `PLACEHOLDER_` 开头的值表示尚未提供，发布前必须替换。
 */
object CoreSULinks {
    /** 项目署名。 */
    const val AUTHOR = "PeiLe"

    /** 显示用的项目名；与 `resValue("string", "app_name", …)` 的取值保持一致。 */
    const val PROJECT_NAME = "CoreSU"

    /**
     * 仓库站点根，不带结尾斜杠。
     * GitHub 填 `https://github.com`；自建 Gitea/Forgejo 填自己的域名。
     */
    const val REPO_BASE_URL = "https://github.com"

    /** 仓库 owner（用户或组织）。 */
    const val REPO_OWNER = "PLACEHOLDER_OWNER"

    /** 仓库名。 */
    const val REPO_NAME = "CoreSU"

    /** 托管平台是否为 GitHub：决定 release API 走 api.github.com 还是站点的 /api/v1。 */
    const val IS_GITHUB = true

    /** 社区/公告频道；未提供时留空，关于页会跳过该链接。 */
    const val TELEGRAM_URL = "PLACEHOLDER_TELEGRAM"

    /** 项目主页/文档站；未提供时留空。 */
    const val WEBSITE_URL = "PLACEHOLDER_WEBSITE"

    /** `https://host/owner/repo` */
    val repoUrl: String
        get() = "$REPO_BASE_URL/$REPO_OWNER/$REPO_NAME"

    /** `https://host/owner/repo/releases` */
    val releasesUrl: String
        get() = "$repoUrl/releases"

    /**
     * release 资产的下载前缀，拼上 `<tag>/<asset>` 即为直链。
     * GitHub 与 Gitea/Forgejo 的这一段路径一致。
     */
    val releasesDownloadPrefix: String
        get() = "$releasesUrl/download/"

    val issuesUrl: String
        get() = "$repoUrl/issues"
}
