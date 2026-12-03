package com.cmc.launcher.game.account

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * 账号数据访问对象（Room DAO）。
 *
 * 提供账号表的增删查操作。
 *
 * Account data access object (Room DAO).
 *
 * Provides CRUD operations for the accounts table.
 */
@Dao
interface AccountDao {
    // 查询所有账号
    // Query all accounts
    @Query("SELECT * FROM accounts")
    suspend fun getAllAccounts(): List<Account>

    // 按唯一 UUID 查询账号
    // Query an account by its unique UUID
    @Query("SELECT * FROM accounts WHERE uniqueUUID = :uuid")
    suspend fun getAccount(uuid: String): Account?

    // 保存账号（主键冲突时替换）
    // Save an account (replaces on primary key conflict)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAccount(account: Account)

    // 删除账号
    // Delete an account
    @Delete
    suspend fun deleteAccount(account: Account)

    // 按 Profile ID 查询账号
    // Query an account by its profile ID
    @Query("SELECT * FROM accounts WHERE profileId = :profileId")
    suspend fun getAccountByProfileId(profileId: String): Account?
}
