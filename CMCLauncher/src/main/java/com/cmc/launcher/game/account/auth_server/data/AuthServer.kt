package com.cmc.launcher.game.account.auth_server.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 第三方认证服务器实体（Room 数据库表 `servers`）。
 *
 * 存储用户添加的 Yggdrasil 协议认证服务器信息。
 *
 * @property baseUrl 服务器基础地址（主键）
 * @property serverName 服务器显示名称
 * @property register 注册页面地址（可选）
 *
 * Third-party auth server entity (Room database table `servers`).
 *
 * Stores user-added Yggdrasil protocol auth server information.
 *
 * @property baseUrl Base URL of the server (primary key)
 * @property serverName Display name of the server
 * @property register Registration page URL (optional)
 */
@Entity(tableName = "servers")
data class AuthServer(

    @PrimaryKey
    val baseUrl: String,

    var serverName: String,

    var register: String? = null
)
