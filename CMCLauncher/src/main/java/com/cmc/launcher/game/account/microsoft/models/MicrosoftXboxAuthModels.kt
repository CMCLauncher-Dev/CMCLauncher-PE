package com.cmc.launcher.game.account.microsoft.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * XBL（Xbox Live）认证请求模型。
 *
 * 用于向 Xbox Live 认证端点发起请求，携带认证属性、
 * 依赖方标识和令牌类型。
 *
 * XBL (Xbox Live) authentication request model.
 *
 * Used to send requests to the Xbox Live authentication endpoint,
 * carrying authentication properties, the relying party identifier,
 * and the token type.
 *
 * @property properties 认证属性
 * @property relyingParty 依赖方标识
 * @property tokenType 令牌类型
 */
@Serializable
data class XBLRequest(
    @SerialName("Properties")
    val properties: XBLProperties,
    @SerialName("RelyingParty")
    val relyingParty: String,
    @SerialName("TokenType")
    val tokenType: String
)

/**
 * XBL 认证属性模型。
 *
 * 包含 XBL 认证所需的属性：认证方式、站点名称和 RPS 票据。
 *
 * XBL authentication properties model.
 *
 * Contains the properties required for XBL authentication:
 * the authentication method, site name, and RPS ticket.
 *
 * @property authMethod 认证方式
 * @property siteName 站点名称
 * @property rpsTicket RPS 票据
 */
@Serializable
data class XBLProperties(
    @SerialName("AuthMethod")
    val authMethod: String,
    @SerialName("SiteName")
    val siteName: String,
    @SerialName("RpsTicket")
    val rpsTicket: String
)

/**
 * XSTS（Xbox Secure Token Service）认证请求模型。
 *
 * 用于向 XSTS 端点发起请求，携带认证属性、
 * 依赖方标识和令牌类型。
 *
 * XSTS (Xbox Secure Token Service) authentication request model.
 *
 * Used to send requests to the XSTS endpoint, carrying
 * authentication properties, the relying party identifier,
 * and the token type.
 *
 * @property properties 认证属性
 * @property relyingParty 依赖方标识
 * @property tokenType 令牌类型
 */
@Serializable
data class XSTSRequest(
    @SerialName("Properties")
    val properties: XSTSProperties,
    @SerialName("RelyingParty")
    val relyingParty: String,
    @SerialName("TokenType")
    val tokenType: String
)

/**
 * XSTS 认证属性模型。
 *
 * 包含 XSTS 认证所需的属性：沙盒 ID 和用户令牌列表。
 *
 * XSTS authentication properties model.
 *
 * Contains the properties required for XSTS authentication:
 * the sandbox ID and the list of user tokens.
 *
 * @property sandboxId 沙盒 ID
 * @property userTokens 用户令牌列表
 */
@Serializable
data class XSTSProperties(
    @SerialName("SandboxId")
    val sandboxId: String,
    @SerialName("UserTokens")
    val userTokens: List<String>
)

/**
 * XSTS 认证结果模型。
 *
 * 包含 XSTS 认证成功后返回的令牌和 UHS（用户哈希签名）。
 *
 * XSTS authentication result model.
 *
 * Contains the token and UHS (user hash signature) returned
 * after a successful XSTS authentication.
 *
 * @property token 认证令牌
 * @property uhs 用户哈希签名
 */
@Serializable
data class XSTSAuthResult(
    @SerialName("token")
    val token: String,
    @SerialName("uhs")
    val uhs: String
)
