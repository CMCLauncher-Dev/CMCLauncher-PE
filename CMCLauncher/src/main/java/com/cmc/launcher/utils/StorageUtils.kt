package com.cmc.launcher.utils

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.cmc.launcher.R
import com.cmc.launcher.ui.theme.showThemed
import com.cmc.launcher.utils.logging.Logger
import java.io.File

private const val TAG = "StorageUtils"

/** 存储权限请求码 / Storage permission request code */
private const val REQUEST_CODE_PERMISSIONS: Int = 0

/**
 * 当前是否已拥有存储权限。
 * 由 [checkStoragePermissionsForInit] 在初始化时设置。
 *
 * Whether storage permission is currently granted.
 * Set by [checkStoragePermissionsForInit] during initialization.
 */
var hasStoragePermission: Boolean = false
    private set

/**
 * 当前设备/系统是否支持处理存储权限请求。
 * 由 [checkStoragePermissionsForInit] 在初始化时设置。
 *
 * Whether the current device/system supports handling storage permission requests.
 * Set by [checkStoragePermissionsForInit] during initialization.
 */
var canHandlePermission: Boolean = false
    private set

/**
 * 初始化时检查存储权限状态。
 * Android 11（R）及以上使用"管理所有文件访问"权限，
 * 低版本使用传统的读写外部存储权限。
 *
 * Check storage permission state during initialization.
 * Android 11 (R) and above use the "Manage all files access" permission;
 * lower versions use the traditional read/write external storage permissions.
 */
fun checkStoragePermissionsForInit(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val intent = getPermissionSettingsAndroid11AndAbove(context)
        canHandlePermission = intent.resolveActivity(context.packageManager) != null
        hasStoragePermission = checkPermissionsForAndroid11AndAbove()
    } else {
        canHandlePermission = true
        hasStoragePermission = hasStoragePermissions(context)
    }
}

/**
 * 检查存储权限，未授权时弹出授权对话框。
 * 根据系统版本分别处理 Android 11+ 与 Android 10 及以下的权限逻辑。
 *
 * Check storage permission, showing an authorization dialog when not granted.
 * Handles Android 11+ and Android 10-and-below permission logic separately based on the system version.
 */
fun checkStoragePermissions(
    activity: Activity,
    title: Int = R.string.generic_warning,
    message: String,
    messageSdk30: String = message,
    hasPermission: () -> Unit = {},
    onDialogCancel: () -> Unit = {}
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        handlePermissionsForAndroid11AndAbove(activity, title, messageSdk30, hasPermission, onDialogCancel)
    } else {
        handlePermissionsForAndroid10AndBelow(activity, title, message, hasPermission, onDialogCancel)
    }
}

/**
 * 检查是否已授予读写外部存储权限（Android 10 及以下适用）。
 *
 * Check whether read/write external storage permissions are granted (applies to Android 10 and below).
 */
fun hasStoragePermissions(context: Context): Boolean {
    return ActivityCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
}

/**
 * 检查 Android 11 及以上的"管理所有文件访问"权限。
 *
 * Check the "Manage all files access" permission on Android 11 and above.
 */
@RequiresApi(api = Build.VERSION_CODES.R)
private fun checkPermissionsForAndroid11AndAbove() = Environment.isExternalStorageManager()

/**
 * 构造跳转到"管理所有文件访问"设置页的 Intent。
 *
 * Build an Intent to jump to the "Manage all files access" settings page.
 */
@RequiresApi(api = Build.VERSION_CODES.R)
fun getPermissionSettingsAndroid11AndAbove(context: Context): Intent {
    return Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
        data = ("package:${context.packageName}").toUri()
    }
}

/**
 * 处理 Android 11 及以上的存储权限逻辑：
 * 未授权时弹出对话框并跳转到系统设置页，授权后回调 [hasPermission]。
 *
 * Handle storage permission logic for Android 11 and above:
 * when not granted, show a dialog and jump to the system settings page;
 * invoke [hasPermission] after authorization.
 */
@RequiresApi(api = Build.VERSION_CODES.R)
private fun handlePermissionsForAndroid11AndAbove(
    activity: Activity,
    title: Int,
    message: String,
    hasPermission: () -> Unit = {},
    onDialogCancel: () -> Unit = {}
) {
    if (!checkPermissionsForAndroid11AndAbove()) {
        showPermissionRequestDialog(activity, title, message, object : RequestPermissions {
            override fun onRequest() {
                val intent = getPermissionSettingsAndroid11AndAbove(activity)

                if (intent.resolveActivity(activity.packageManager) != null) {
                    try {
                        activity.startActivityForResult(intent, REQUEST_CODE_PERMISSIONS)
                    } catch (e: Exception) {
                        Logger.warning(TAG, "Failed to start MANAGE_APP_ALL_FILES_ACCESS_PERMISSION activity", e)
                        onDialogCancel()
                    }
                } else {
                    Logger.warning(TAG, "The current device doesn't support the \"Manage all files\" setting.")
                    onDialogCancel()
                }
            }

            override fun onCancel() {
                onDialogCancel()
            }
        })
    } else {
        hasPermission()
    }
}

/**
 * 处理 Android 10 及以下的存储权限逻辑：
 * 未授权时弹出对话框并请求读写外部存储权限，授权后回调 [hasPermission]。
 *
 * Handle storage permission logic for Android 10 and below:
 * when not granted, show a dialog and request read/write external storage permissions;
 * invoke [hasPermission] after authorization.
 */
private fun handlePermissionsForAndroid10AndBelow(
    activity: Activity,
    title: Int,
    message: String,
    hasPermission: () -> Unit = {},
    onDialogCancel: () -> Unit = {}
) {
    if (!hasStoragePermissions(activity)) {
        showPermissionRequestDialog(activity, title, message, object : RequestPermissions {
            override fun onRequest() {
                ActivityCompat.requestPermissions(
                    activity, arrayOf(
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    ), REQUEST_CODE_PERMISSIONS
                )
            }

            override fun onCancel() {
                onDialogCancel()
            }
        })
    } else {
        hasPermission()
    }
}

/**
 * 显示权限请求对话框（不可取消），
 * 用户点击"授权"调用 [requestPermissions.onRequest]，点击"忽略"调用 [requestPermissions.onCancel]。
 *
 * Show a permission request dialog (non-cancelable);
 * tapping "Authorize" invokes [requestPermissions.onRequest], tapping "Ignore" invokes [requestPermissions.onCancel].
 */
private fun showPermissionRequestDialog(
    context: Context,
    title: Int,
    message: String,
    requestPermissions: RequestPermissions
) {
    MaterialAlertDialogBuilder(context)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton(R.string.generic_authorization) { _, _ -> requestPermissions.onRequest() }
        .setNegativeButton(R.string.generic_ignore) { _, _ -> requestPermissions.onCancel() }
        .setCancelable(false)
        .showThemed()
}

/**
 * 权限请求回调接口，定义授权与取消两种操作。
 *
 * Permission request callback interface defining the authorize and cancel actions.
 */
private interface RequestPermissions {
    fun onRequest()
    fun onCancel()
}

/**
 * 获取所有可移除且已挂载的外部 SD 卡路径列表。
 * 通过反射调用 StorageVolume 的 getPath（低版本）或 directory（Android 11+）获取路径，
 * 仅返回状态为已挂载且可移除的存储卷。失败时返回 null。
 *
 * Get the list of paths for all removable and mounted external SD cards.
 * Uses reflection to call StorageVolume's getPath (lower versions) or directory (Android 11+) to obtain the path,
 * returning only storage volumes that are mounted and removable. Returns null on failure.
 */
fun getExternalSDCardPaths(context: Context): List<SDCardInfo>? {
    return runCatching {
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        val storageVolumeClazz = Class.forName("android.os.storage.StorageVolume")

        storageManager.getStorageVolumes().mapNotNull { volume ->
            val path = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {

                volume.directory ?: return@mapNotNull null
            } else {

                val getPathMethod = storageVolumeClazz.getMethod("getPath")
                val path = getPathMethod.invoke(volume) as String
                File(path)
            }

            val state = volume.state

            if (

                state == Environment.MEDIA_MOUNTED &&

                volume.isRemovable
            ) {
                val description = volume.getDescription(context)
                SDCardInfo(
                    path = path.absolutePath,
                    description = description
                )
            } else null
        }
    }.onFailure { e ->
        Logger.warning(TAG, "Failed to get external SD Card paths.", e)
    }.getOrNull()
}

/**
 * SD 卡信息，包含路径、描述以及是否为 SD 卡的标记。
 *
 * SD card information, containing the path, description, and a flag indicating whether it is an SD card.
 */
data class SDCardInfo(
    val path: String,
    val description: String?,
    val isSDCard: Boolean = true
)
