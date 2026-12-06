package dev.odinportal.lumen.home.report

import android.content.Context
import android.os.Build
import dev.odinportal.lumen.core.diagnostics.RecentLog
import dev.odinportal.lumen.core.recovery.CrashGuard
import dev.odinportal.lumen.home.BuildConfig

class AndroidProblemReportSource(private val context: Context, private val crashGuard: CrashGuard) : ProblemReportSource {
    override fun environment(): ReportEnvironment {
        val metrics = context.resources.displayMetrics
        return ReportEnvironment(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE.toLong(),
            buildType = BuildConfig.BUILD_TYPE,
            packageName = context.packageName,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            androidRelease = Build.VERSION.RELEASE,
            sdk = Build.VERSION.SDK_INT,
            buildDisplay = Build.DISPLAY,
            fingerprint = Build.FINGERPRINT,
            screenWidthPx = metrics.widthPixels,
            screenHeightPx = metrics.heightPixels,
            densityDpi = metrics.densityDpi,
        )
    }

    override fun recentLog(): List<String> = RecentLog.lines()

    override fun lastCrash(): String? = runCatching { crashGuard.lastCrashSummary() }.getOrNull()
}
