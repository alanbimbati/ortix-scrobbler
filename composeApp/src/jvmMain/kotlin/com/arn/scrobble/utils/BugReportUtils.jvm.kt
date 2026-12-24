package com.arn.scrobble.utils

import com.arn.scrobble.BuildKonfig
import com.arn.scrobble.logger.JavaUtilFileLogger
import com.arn.scrobble.main.ScrobblerState


actual object BugReportUtils {
    actual fun openIssues(scrobblerState: ScrobblerState) {
//        val runtime = Runtime.getRuntime()
//        val totalMemory = runtime.totalMemory() / (1024 * 1024)
//        val freeMemory = runtime.freeMemory() / (1024 * 1024)


        val osName = System.getProperty("os.name")
        val osVersion = System.getProperty("os.version")
        val arch = System.getProperty("os.arch")

        var text = ""
        text += BuildKonfig.APP_NAME + " v" + BuildKonfig.VER_NAME + "\n"
        text += "$osName $osVersion\n"
        text += "Arch: $arch\n"
        if (scrobblerState != ScrobblerState.Running)
            text += "ScrobblerState: $scrobblerState\n"

        // the ram values don't correspond to that shown in task manager (are too low)
//        text += "RAM usage: $freeMemory M / $totalMemory M\n"

        text += "\n\n[Describe the issue]\n[If it is related to scrobbling, mention the media player name]\n"

        PlatformStuff.copyToClipboard(text)
        PlatformStuff.openInBrowser(Stuff.BUG_REPORT_URL)
    }

    actual suspend fun saveLogsToFile(logFile: PlatformFile) {
        logFile.writeAppend { output ->
            JavaUtilFileLogger.mergeLogFilesTo(output)
        }
    }

}