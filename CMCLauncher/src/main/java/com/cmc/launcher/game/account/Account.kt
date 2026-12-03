package com.cmc.launcher.game.account

import android.os.Parcelable
import androidx.annotation.Keep
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cmc.launcher.game.account.wardrobe.CapeFileDownloader
import com.cmc.launcher.game.account.wardrobe.SkinFileDownloader
import com.cmc.launcher.game.account.wardrobe.SkinModelType
import com.cmc.launcher.game.account.wardrobe.getLocalUUIDWithSkinModel
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import org.apache.commons.io.FileUtils
import java.io.File
import java.util.UUID

// 日志标签
// Log tag
private const val TAG = "Account"

/**
 * 游戏账号实体（Room 数据库表 `accounts`）。
 *
 * 保存账号的认证凭据（访问令牌、刷新令牌等）、
 * 玩家信息（用户名、Profile ID）以及皮肤模型类型。
 * 支持微软账号、Auth Server 账号与离线账号。
 *
 * Game account entity (Room database table `accounts`).
 *
 * Stores the account's authentication credentials (access token, refresh
 * token, etc.), player information (username, profile ID) and the skin
 * model type. Supports Microsoft, Auth Server and offline accounts.
 *
 * @property uniqueUUID 账号唯一标识（主键）
 * @property accessToken 访问令牌
 * @property expiresAt 令牌过期时间（Unix 毫秒时间戳）
 * @property clientToken 客户端令牌
 * @property username 玩家用户名
 * @property profileId 玩家 Profile ID（用于下载皮肤/披风）
 * @property refreshToken 刷新令牌
 * @property xUid Xbox UID（微软账号）
 * @property otherBaseUrl Auth Server 基础地址
 * @property otherAccount Auth Server 账号
 * @property otherPassword Auth Server 密码
 * @property accountType 账号类型
 * @property skinModelType 皮肤模型类型（经典/纤细）
 */
@Keep
@Parcelize
@Entity(tableName = "accounts")
data class Account(

    @PrimaryKey
    val uniqueUUID: String = UUID.randomUUID().toString().lowercase(),
    var accessToken: String = "0",
    var expiresAt: Long = 0L,
    var clientToken: String = "0",
    var username: String = "Steve",
    var profileId: String = getLocalUUIDWithSkinModel(username, SkinModelType.NONE),
    var refreshToken: String = "0",
    var xUid: String? = null,
    var otherBaseUrl: String? = null,
    var otherAccount: String? = null,
    var otherPassword: String? = null,
    var accountType: String? = null,
    var skinModelType: SkinModelType = SkinModelType.NONE
): Parcelable {
    // 本地是否已存在皮肤文件
    // Whether a local skin file exists
    val hasSkinFile: Boolean
        get() = getSkinFile().exists()

    // 皮肤文件路径（按账号 UUID 命名）
    // Skin file path (named by account UUID)
    fun getSkinFile() = File(PathManager.DIR_ACCOUNT_SKIN, "$uniqueUUID.png")

    // 披风文件路径（按账号 UUID 命名）
    // Cape file path (named by account UUID)
    fun getCapeFile() = File(PathManager.DIR_ACCOUNT_CAPE, "$uniqueUUID.png")

    // 皮肤临时下载文件
    // Temporary skin download file
    private fun getTempSkinFile() = File(PathManager.DIR_CACHE, "account_skin_${uniqueUUID}.tmp.png")
    // 披风临时下载文件
    // Temporary cape download file
    private fun getTempCapeFile() = File(PathManager.DIR_CACHE, "account_cape_${uniqueUUID}.tmp.png")

    /**
     * 从 Yggdrasil 会话服务器下载皮肤与披风。
     *
     * 根据账号类型选择会话服务器地址（微软 / Auth Server），
     * 并发下载皮肤与披风；[refresh] 为 true 时刷新衣柜缓存。
     * 离线账号无会话服务器，直接跳过。
     *
     * Downloads the skin and cape from the Yggdrasil session server.
     *
     * Selects the session server URL based on the account type
     * (Microsoft / Auth Server) and downloads the skin and cape
     * concurrently; refreshes the wardrobe cache when [refresh] is true.
     * Offline accounts have no session server and are skipped.
     */
    suspend fun downloadYggdrasil(refresh: Boolean = true) = withContext(Dispatchers.IO) {
        val baseUrl = when {
            isMicrosoftAccount() -> "https://sessionserver.mojang.com"
            isAuthServerAccount() -> otherBaseUrl!!.removeSuffix("/") + "/sessionserver/"
            else -> null
        }
        baseUrl?.let { url ->
            val skinJob = async { updateSkin(url) }
            val capeJob = async { updateCape(url) }
            joinAll(skinJob, capeJob)
            if (refresh) AccountsManager.refreshWardrobe()
        }
    }

    /**
     * 下载并更新皮肤文件。
     *
     * 先下载到临时文件，成功后再原子替换目标文件，
     * 避免下载失败时损坏已有皮肤。
     * 下载过程中会回调更新皮肤模型类型。
     *
     * Downloads and updates the skin file.
     *
     * Downloads to a temporary file first, then atomically replaces the
     * target file on success, so a failed download never corrupts the
     * existing skin. The skin model type is updated via a callback during
     * the download.
     */
    private suspend fun updateSkin(url: String) {
        val targetFile = getSkinFile()
        val tempFile = getTempSkinFile()

        runCatching {
            FileUtils.deleteQuietly(tempFile)
            SkinFileDownloader().download(url, tempFile, profileId) { modelType ->
                this.skinModelType = modelType
            }
            if (targetFile.exists()) FileUtils.deleteQuietly(targetFile)
            FileUtils.moveFile(tempFile, targetFile)
            Logger.info(TAG, "Update skin success")
        }.onFailure { e ->
            Logger.error(TAG, "Could not update skin", e)
            FileUtils.deleteQuietly(tempFile)
        }
    }

    /**
     * 下载并更新披风文件。
     *
     * 与皮肤更新类似：先下载到临时文件，成功后原子替换目标文件。
     *
     * Downloads and updates the cape file.
     *
     * Similar to the skin update: downloads to a temporary file first,
     * then atomically replaces the target file on success.
     */
    private suspend fun updateCape(url: String) {
        val targetFile = getCapeFile()
        val tempFile = getTempCapeFile()

        runCatching {
            FileUtils.deleteQuietly(tempFile)
            CapeFileDownloader().download(url, tempFile, profileId)
            if (targetFile.exists()) FileUtils.deleteQuietly(targetFile)
            FileUtils.moveFile(tempFile, targetFile)
            Logger.info(TAG, "Update cape success")
        }.onFailure { e ->
            Logger.error(TAG, "Could not update cape", e)
            FileUtils.deleteQuietly(tempFile)
        }
    }
}
