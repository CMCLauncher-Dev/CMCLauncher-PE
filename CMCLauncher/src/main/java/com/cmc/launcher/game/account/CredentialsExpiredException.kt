package com.cmc.launcher.game.account

/**
 * 登录凭据过期异常。
 *
 * 当账号的访问令牌/刷新令牌失效时抛出，
 * 提示用户需要重新登录。
 *
 * Exception thrown when login credentials have expired.
 *
 * Thrown when an account's access/refresh token is no longer valid,
 * indicating the user needs to log in again.
 */
class CredentialsExpiredException : RuntimeException("Login credentials have expired")
