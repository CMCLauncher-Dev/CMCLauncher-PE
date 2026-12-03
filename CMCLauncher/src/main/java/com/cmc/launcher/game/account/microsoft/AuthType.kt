package com.cmc.launcher.game.account.microsoft

/**
 * 微软账号认证类型。
 *
 * 用于区分首次登录（使用访问令牌）与令牌刷新（使用刷新令牌）两种认证流程。
 *
 * Microsoft account authentication type.
 *
 * Used to distinguish between the initial login flow (using an access
 * token) and the token refresh flow (using a refresh token).
 */
enum class AuthType {
    // 使用访问令牌进行首次认证
    // Initial authentication using an access token
    Access,
    // 使用刷新令牌进行令牌刷新
    // Token refresh using a refresh token
    Refresh
}
