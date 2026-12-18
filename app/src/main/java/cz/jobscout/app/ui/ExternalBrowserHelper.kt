package cz.jobscout.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.domain.security.SafeUrlValidator

object ExternalBrowserHelper {
    private const val CHROME_PACKAGE = "com.android.chrome"

    /**
     * Opens a validated HTTP(S) URL in Google Chrome when installed, falling back gracefully
     * to the device's default browser. Rejects non-web schemes (javascript:, file:, intent:, etc.).
     */
    fun openInChrome(context: Context, rawUrl: String): Boolean {
        val safeUrl = SafeUrlValidator.sanitizeWebUrl(rawUrl, allowHttp = true)
        if (safeUrl == null) {
            Toast.makeText(context, "Neplatný nebo nebezpečný odkaz inzerátu.", Toast.LENGTH_SHORT).show()
            return false
        }
        val uri = Uri.parse(safeUrl)
        val chromeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(CHROME_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(chromeIntent)
            return true
        } catch (_: ActivityNotFoundException) {
            // Fall back to default external browser
        }

        val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(fallbackIntent)
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "V zařízení není nainstalován žádný webový prohlížeč.", Toast.LENGTH_SHORT).show()
            false
        }
    }

    /**
     * Shares a job listing cleanly via Android Share Sheet.
     */
    fun shareJob(context: Context, job: JobListingEntity) {
        val safeUrl = SafeUrlValidator.sanitizeWebUrl(job.url, allowHttp = true).orEmpty()
        val text = buildString {
            append(job.title.trim())
            if (job.company.isNotBlank()) append(" — ").append(job.company.trim())
            if (job.location.isNotBlank()) append(" (").append(job.location.trim()).append(")")
            if (job.salaryText.isNotBlank()) append("\nMzda: ").append(job.salaryText.trim())
            if (safeUrl.isNotBlank()) append("\n").append(safeUrl)
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, job.title.trim())
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(sendIntent, "Sdílet pracovní nabídku")
        runCatching { context.startActivity(chooser) }
    }
}
