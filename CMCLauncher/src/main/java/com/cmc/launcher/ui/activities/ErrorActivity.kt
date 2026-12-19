package com.cmc.launcher.ui.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import com.jakewharton.processphoenix.ProcessPhoenix
import com.cmc.launcher.R
import com.cmc.launcher.context.COPY_LABEL_LINK
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.ui.base.BaseAppCompatActivity
import com.cmc.launcher.ui.screens.main.ErrorScreen
import com.cmc.launcher.ui.screens.main.crashlogs.ShareLinkOperation
import com.cmc.launcher.ui.theme.CMCLauncherTheme
import com.cmc.launcher.ui.theme.backgroundColor
import com.cmc.launcher.ui.theme.onBackgroundColor
import com.cmc.launcher.utils.copyText
import com.cmc.launcher.utils.file.shareFile
import com.cmc.launcher.utils.network.openLink
import com.cmc.launcher.utils.string.throwableToString
import com.cmc.launcher.viewmodel.LogsUploadViewModel
import dagger.hilt.android.AndroidEntryPoint
import java.io.File
private const val BUNDLE_EXIT_TYPE = "BUNDLE_EXIT_TYPE"
private const val BUNDLE_THROWABLE_TEXT = "BUNDLE_THROWABLE_TEXT"
private const val BUNDLE_JVM_CODE = "BUNDLE_JVM_CODE"
private const val BUNDLE_JVM_SIGNAL = "BUNDLE_JVM_SIGNAL"
private const val BUNDLE_JVM_LOG_PATH = "BUNDLE_JVM_LOG_PATH"
private const val BUNDLE_CAN_RESTART = "BUNDLE_CAN_RESTART"
private const val EXIT_JVM = "EXIT_JVM"
private const val EXIT_LAUNCHER = "EXIT_LAUNCHER"

fun showExitMessage(
    context: Context,
    code: Int,
    isSignal: Boolean,
    logPath: String
) {
    val intent = Intent(context, ErrorActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        putExtra(BUNDLE_EXIT_TYPE, EXIT_JVM)
        putExtra(BUNDLE_JVM_CODE, code)
        putExtra(BUNDLE_JVM_SIGNAL, isSignal)
        putExtra(BUNDLE_JVM_LOG_PATH, logPath)
    }
    context.startActivity(intent)
}

@AndroidEntryPoint
class ErrorActivity : BaseAppCompatActivity() {

    private val viewModel: LogsUploadViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val extras = intent.extras ?: return runFinish()
        val exitType = extras.getString(BUNDLE_EXIT_TYPE, EXIT_LAUNCHER)
        val errorMessage = when (exitType) {
            EXIT_JVM -> {
                val code = extras.getInt(BUNDLE_JVM_CODE, 0)
                val isSignal = extras.getBoolean(BUNDLE_JVM_SIGNAL, false)
                val logPath = extras.getString(BUNDLE_JVM_LOG_PATH) ?: return runFinish()
                val messageResId = if (isSignal) R.string.crash_singnal_message else R.string.crash_exit_message
                val message = getString(messageResId, code)
                val messageBody = getString(R.string.crash_exit_note)
                ErrorMessage(
                    message = message,
                    messageBody = messageBody,
                    crashType = CrashType.GAME_CRASH,
                    logFile = File(logPath).also { file ->
                        viewModel.check(file)
                    }
                )
            }
            else -> {
                val stackTrace = extras.getString(BUNDLE_THROWABLE_TEXT) ?: return runFinish()
                val message = getString(R.string.crash_launcher_message)
                ErrorMessage(
                    message = message,
                    messageBody = stackTrace,
                    crashType = CrashType.LAUNCHER_CRASH,
                    logFile = PathManager.FILE_CRASH_REPORT
                )
            }
        }

        val logFile = errorMessage.logFile
        val canRestart: Boolean = extras.getBoolean(BUNDLE_CAN_RESTART, true)
        val logExists = logFile.exists() && logFile.isFile

        setContent {
            CMCLauncherTheme {
                ShareLinkOperation(
                    operation = viewModel.operation,
                    onChange = { viewModel.operation = it },
                    onUploadChancel = { viewModel.cancel() },
                    onUpload = {
                        viewModel.upload(logFile) { link ->
                            openLink(link)
                            copyText(COPY_LABEL_LINK, link, this@ErrorActivity)
                        }
                    }
                )

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = backgroundColor(),
                    contentColor = onBackgroundColor()
                ) {
                    ErrorScreen(
                        crashType = errorMessage.crashType,
                        shareLogs = logExists,
                        canUpload = viewModel.canUpload,
                        canRestart = canRestart,
                        onShareLogsClick = {
                            if (logExists) {
                                shareFile(this@ErrorActivity, logFile)
                            }
                        },
                        onUploadClick = {
                            viewModel.operation = ShareLinkOperation.Tip
                        },
                        onRestartClick = {
                            ProcessPhoenix.triggerRebirth(this@ErrorActivity)
                        },
                        onExitClick = { finish() },
                        onOrientationChanged = {
                            this@ErrorActivity.requestedOrientation = it
                        },
                    ) {
                        Text(
                            text = errorMessage.message,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = errorMessage.messageBody,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }

    private data class ErrorMessage(
        val message: String,
        val messageBody: String,
        val crashType: CrashType,
        val logFile: File
    )
}

enum class CrashType(val textRes: Int) {

    LAUNCHER_CRASH(R.string.crash_type_launcher),

    GAME_CRASH(R.string.crash_type_game)
}

fun showLauncherCrash(context: Context, throwable: Throwable, canRestart: Boolean = true) {
    val intent = Intent(context, ErrorActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        putExtra(BUNDLE_EXIT_TYPE, EXIT_LAUNCHER)
        putExtra(BUNDLE_THROWABLE_TEXT, throwableToString(throwable))
        putExtra(BUNDLE_CAN_RESTART, canRestart)
    }
    context.startActivity(intent)
}
