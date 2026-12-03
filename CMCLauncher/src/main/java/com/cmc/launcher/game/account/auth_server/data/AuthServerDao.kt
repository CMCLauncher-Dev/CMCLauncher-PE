package com.cmc.launcher.game.account.auth_server.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * 认证服务器数据访问对象（Room DAO）。
 *
 * 提供对 `servers` 表的增删查操作。
 *
 * Auth server data access object (Room DAO).
 *
 * Provides CRUD operations on the `servers` table.
 */
@Dao
interface AuthServerDao {
    /**
     * 获取所有已保存的认证服务器。
     *
     * Gets all saved auth servers.
     */
    @Query("SELECT * FROM servers")
    suspend fun getAllServers(): List<AuthServer>

    /**
     * 根据基础地址获取单个认证服务器。
     *
     * Gets a single auth server by its base URL.
     *
     * @param baseUrl 服务器基础地址
     * @return 匹配的服务器，不存在则返回 null
     */
    @Query("SELECT * FROM servers WHERE baseUrl = :baseUrl")
    suspend fun getServer(baseUrl: String): AuthServer?

    /**
     * 保存认证服务器（冲突时替换）。
     *
     * Saves an auth server (replaces on conflict).
     *
     * @param server 要保存的服务器
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveServer(server: AuthServer)

    /**
     * 删除认证服务器。
     *
     * Deletes an auth server.
     *
     * @param server 要删除的服务器
     */
    @Delete
    suspend fun deleteServer(server: AuthServer)
}
