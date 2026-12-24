package com.arn.scrobble.utils

import android.app.ActivityManager
import android.os.Build
import co.touchlab.kermit.Logger
import com.arn.scrobble.BuildKonfig
import com.arn.scrobble.logger.JavaUtilFileLogger
import com.arn.scrobble.main.ScrobblerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException

actual object BugReportUtils {

    actual fun openIssues(scrobblerState: ScrobblerState) {
        var bgRam = -1
        val manager =
            AndroidStuff.applicationContext.getSystemService(ActivityManager::class.java)!!
        for (proc in manager.runningAppProcesses) {
            if (proc?.processName?.contains(Stuff.SCROBBLER_PROCESS_NAME) == true) {
                // https://stackoverflow.com/questions/2298208/how-do-i-discover-memory-usage-of-my-application-in-android
                val memInfo = manager.getProcessMemoryInfo(intArrayOf(proc.pid)).first()
                bgRam = memInfo.totalPss / 1024
                break
            }
        }

        var lastExitInfo: String? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lastExitInfo = AndroidStuff.getScrobblerExitReasons().firstOrNull()?.toString()
        }

        var text = ""
        text += BuildKonfig.APP_NAME + " v" + BuildKonfig.VER_NAME + "\n"
        text += "Android " + Build.VERSION.RELEASE + "\n"
        text += "Device: " + Build.BRAND + " " + Build.MODEL + " / " + Build.DEVICE + "\n" //Build.PRODUCT is obsolete

        text += "Background RAM usage: " + bgRam + "M \n"

        if (scrobblerState is ScrobblerState.Killed) {
            text += "ScrobblerState: Killed"
            if (scrobblerState.reason?.fgNoti == false)
                text += " noFgNoti"
            text += "\n"
        } else if (scrobblerState != ScrobblerState.Running) {
            text += "ScrobblerState: $scrobblerState\n"
        }

        if (lastExitInfo != null)
            text += "Last exit reason: $lastExitInfo\n"

        text += "\n\n[Describe the issue]\n[If it is related to scrobbling, mention the media player name]\n"

        PlatformStuff.copyToClipboard(text)
        PlatformStuff.openInBrowser(Stuff.BUG_REPORT_URL)
    }

    actual suspend fun saveLogsToFile(logFile: PlatformFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AndroidStuff.getScrobblerExitReasons().let {
                it.take(5).forEachIndexed { index, applicationExitInfo ->
                    Logger.w("${index + 1}. $applicationExitInfo", tag = "exitReasons")
                }
            }
        }

        val command = "logcat -d *:I"

        try {
            withContext(Dispatchers.IO) {
                val process = Runtime.getRuntime().exec(command)
                process.inputStream.use { input ->
                    logFile.overwrite { output ->
                        input.copyTo(output)
                    }
                }
            }

        } catch (e: IOException) {
            Logger.e(e) { "Failed to read logcat output" }
        }

        if (PlatformStuff.mainPrefs.data.map { it.logToFileOnAndroid }.first()) {
            logFile.writeAppend { output ->
                JavaUtilFileLogger.mergeLogFilesTo(output)
            }
        }
    }
}