package com.cmc.launcher.game.launch

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.cmc.launcher.R
import com.cmc.launcher.notification.NOTIFICATION_ID_GAME_SERVICE
import com.cmc.launcher.notification.NotificationChannelData
import com.cmc.launcher.utils.logging.Logger

private const val TAG = "GameService"

/**
 * 游戏运行前台服务：在游戏（JVM 进程）运行期间保持启动器进程存活，
 * 并显示一条常驻通知提示用户游戏正在运行。
 *
 * 说明：
 * - 该服务不对外绑定（[onBind] 返回 null），仅作为前台服务使用；
 * - 通知为不可清除的常驻通知（setOngoing），优先级低；
 * - Android 14（API 34）及以上要求前台服务声明类型，
 *   这里使用 [ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE]；
 * - 启动失败时仅记录错误日志，不影响游戏本身。
 *
 * Foreground service for game running: keeps the launcher process alive
 * while the game (JVM process) is running, and shows a persistent
 * notification telling the user the game is in progress.
 *
 * Notes:
 * - The service does not bind to clients ([onBind] returns null); it is
 *   used purely as a foreground service;
 * - The notification is a non-dismissible ongoing notification with low
 *   priority;
 * - Android 14 (API 34) and above require foreground services to declare a
 *   type; [ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE] is used here;
 * - A failure to start only logs an error and does not affect the game
 *   itself.
 */
class GameService : Service() {
    /**
     * 不对外绑定：该服务仅用于前台保活，不提供 Binder 接口。
     *
     * Does not bind to clients: this service is only used for foreground
     * keep-alive and provides no Binder interface.
     */
    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * 服务创建时立即启动前台通知。
     *
     * Starts the foreground notification as soon as the service is created.
     */
    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
    }

    /**
     * 每次启动命令都重新确保前台通知存在；
     * 返回 [START_NOT_STICKY]：服务被系统杀死后不自动重建
     * （游戏进程若已退出，无需再保活）。
     *
     * Re-ensures the foreground notification on every start command;
     * returns [START_NOT_STICKY]: the service is not recreated after being
     * killed by the system (if the game process has already exited, no
     * keep-alive is needed).
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {

        startForegroundNotification()
        return START_NOT_STICKY
    }

    /**
     * 构建并启动前台通知：
     - 使用游戏服务专用通知渠道（[NotificationChannelData.GAME_SERVICE_CHANNEL]）；
     - 标题为本地化的“游戏运行中”文案，常驻且低优先级；
     - Android 14+ 需额外传入前台服务类型参数；
     - 启动异常时记录错误日志（例如缺少前台服务权限）。
     *
     * Builds and starts the foreground notification:
     * - Uses the dedicated game-service notification channel
     *   ([NotificationChannelData.GAME_SERVICE_CHANNEL]);
     * - The title is the localized "game running" text; ongoing and low
     *   priority;
     * - Android 14+ additionally requires the foreground service type
     *   parameter;
     * - Exceptions during start are logged as errors (e.g. missing
     *   foreground service permission).
     */
    private fun startForegroundNotification() {
        val data = NotificationChannelData.GAME_SERVICE_CHANNEL

        val notification: Notification = NotificationCompat.Builder(this, data.channelId)
            .setContentTitle(getString(R.string.notification_jvm_running_name))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSmallIcon(R.drawable.ic_cmc_notification)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID_GAME_SERVICE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID_GAME_SERVICE, notification)
            }
        } catch (e: Exception) {

            Logger.error(TAG, "Failed to start foreground notification", e)
        }
    }
}
