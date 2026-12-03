package com.cmc.launcher.game.account.offline

import com.cmc.launcher.game.account.wardrobe.SkinModelType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 已加载的皮肤数据模型，用于离线 Yggdrasil 服务器。
 *
 * 包含皮肤和披风的哈希值、原始字节数据以及模型类型，
 * 支持序列化以持久化存储。
 *
 * Loaded skin data model used by the offline Yggdrasil server.
 *
 * Contains the hash, raw byte data, and model type for both
 * skins and capes. Supports serialization for persistence.
 *
 * @property skinHash 皮肤的 SHA-256 哈希值
 * @property skinBytes 皮肤文件的原始字节
 * @property capeHash 披风的 SHA-256 哈希值
 * @property capeBytes 披风文件的原始字节
 * @property model 皮肤模型类型（STEVE/ALEX/NONE）
 */
@Serializable
data class LoadedSkin(
    @SerialName("skinHash")
    val skinHash: String? = null,
    @SerialName("skinBytes")
    val skinBytes: ByteArray? = null,
    @SerialName("capeHash")
    val capeHash: String? = null,
    @SerialName("capeBytes")
    val capeBytes: ByteArray? = null,
    @SerialName("model")
    val model: SkinModelType = SkinModelType.NONE
) {
    /**
     * 重写 equals 以支持 ByteArray 的内容比较。
     *
     * Overrides equals to support content-based comparison of ByteArray fields.
     */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as LoadedSkin

        if (skinHash != other.skinHash) return false
        if (!skinBytes.contentEquals(other.skinBytes)) return false
        if (capeHash != other.capeHash) return false
        if (!capeBytes.contentEquals(other.capeBytes)) return false
        if (model != other.model) return false

        return true
    }

    /**
     * 重写 hashCode 以与 equals 保持一致。
     *
     * Overrides hashCode to be consistent with the custom equals implementation.
     */
    override fun hashCode(): Int {
        var result = skinHash?.hashCode() ?: 0
        result = 31 * result + (skinBytes?.contentHashCode() ?: 0)
        result = 31 * result + (capeHash?.hashCode() ?: 0)
        result = 31 * result + (capeBytes?.contentHashCode() ?: 0)
        result = 31 * result + model.hashCode()
        return result
    }
}
