package com.cmc.launcher.game.account.yggdrasil

import com.cmc.launcher.game.account.wardrobe.SkinModelType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import java.io.File

/**
 * Yggdrasil 玩家资料模型。
 *
 * 对应 Yggdrasil 认证服务器返回的玩家资料数据，
 * 包含玩家 ID、名称、皮肤列表和披风列表。
 *
 * Yggdrasil player profile model.
 *
 * Corresponds to the player profile data returned by the
 * Yggdrasil authentication server, containing the player ID,
 * name, skin list, and cape list.
 *
 * @property id 玩家唯一标识（UUID）
 * @property name 玩家名称
 * @property skins 皮肤列表
 * @property capes 披风列表
 * @property profileActions 资料操作（可选）
 */
@Serializable
data class PlayerProfile(
    @SerialName("id")
    val id: String,
    @SerialName("name")
    val name: String,
    @SerialName("skins")
    val skins: List<Skin>,
    @SerialName("capes")
    val capes: List<Cape>,
    @SerialName("profileActions")
    val profileActions: JsonElement? = null
) {
    /**
     * 皮肤条目。
     *
     * Skin entry.
     *
     * @property id 皮肤唯一标识
     * @property state 状态（ACTIVE/INACTIVE）
     * @property url 皮肤下载地址
     * @property textureKey 纹理键
     * @property variant 变体（CLASSIC/SLIM）
     */
    @Serializable
    data class Skin(
        @SerialName("id")
        val id: String,
        @SerialName("state")
        val state: String,
        @SerialName("url")
        val url: String,
        @SerialName("textureKey")
        val textureKey: String,
        @SerialName("variant")
        val variant: String
    )

    /**
     * 披风条目。
     *
     * Cape entry.
     *
     * @property id 披风唯一标识
     * @property state 状态（ACTIVE/INACTIVE）
     * @property url 披风下载地址
     * @property alias 别名
     */
    @Serializable
    data class Cape(
        @SerialName("id")
        val id: String,
        @SerialName("state")
        val state: String,
        @SerialName("url")
        val url: String,
        @SerialName("alias")
        val alias: String
    )
}

/**
 * 判断皮肤是否正在使用。
 *
 * Checks whether the skin is currently in use.
 */
fun PlayerProfile.Skin.isUsing(): Boolean = this.state == "ACTIVE"

/**
 * 判断披风是否正在使用。
 *
 * Checks whether the cape is currently in use.
 */
fun PlayerProfile.Cape.isUsing(): Boolean = this.state == "ACTIVE"

/**
 * 在皮肤列表中查找正在使用的皮肤。
 *
 * Finds the skin currently in use from the list.
 */
fun List<PlayerProfile.Skin>.findUsing(): PlayerProfile.Skin? = this.find { it.isUsing() }

/**
 * 在披风列表中查找正在使用的披风。
 *
 * Finds the cape currently in use from the list.
 */
fun List<PlayerProfile.Cape>.findUsing(): PlayerProfile.Cape? = this.find { it.isUsing() }

/**
 * 根据变体获取皮肤模型类型。
 *
 * Gets the skin model type based on the variant.
 *
 * @return CLASSIC 对应 STEVE，SLIM 对应 ALEX，其他为 NONE
 */
fun PlayerProfile.Skin.getSkinModel(): SkinModelType {
    return when (variant) {
        "CLASSIC" -> SkinModelType.STEVE
        "SLIM" -> SkinModelType.ALEX
        else -> SkinModelType.NONE
    }
}

/**
 * 获取披风在指定目录下的本地文件路径。
 *
 * Gets the local file path of the cape under the given directory.
 *
 * @param path 目标目录
 * @return 披风文件（以 ID 命名）
 */
fun PlayerProfile.Cape.getFile(path: File): File {
    return File(path, "$id.png")
}
