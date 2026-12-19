package cz.jobscout.app.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cz.jobscout.app.JobScoutApp
import cz.jobscout.app.domain.antiblock.SharedBrowserUserAgent
import cz.jobscout.app.domain.security.SafeUrlValidator
import cz.jobscout.app.ui.theme.JobScoutTheme
import cz.jobscout.app.ui.theme.ScoutColors
import kotlinx.coroutines.launch

class PortalWebViewActivity : ComponentActivity() {

    private var webViewRef: WebView? = null
    private var portalIdExtra: String? = null
    private var verificationMode: Boolean = false
    private var profileImportMode: Boolean = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rawUrl = intent.getStringExtra(EXTRA_URL) ?: "https://www.jobs.cz/"
        val safeInitialUrl = SafeUrlValidator.sanitizeWebUrl(rawUrl, allowHttp = true)
        if (safeInitialUrl == null) {
            Toast.makeText(this, "Neplatný nebo nebezpečný odkaz.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Portál"
        portalIdExtra = intent.getStringExtra(EXTRA_PORTAL_ID)
        verificationMode = intent.getBooleanExtra(EXTRA_VERIFICATION_MODE, false)
        profileImportMode = intent.getBooleanExtra(EXTRA_PROFILE_IMPORT_MODE, false)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)

        setContent {
            JobScoutTheme {
                var progress by remember { mutableIntStateOf(0) }
                var currentUrl by remember { mutableStateOf(safeInitialUrl) }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ScoutColors.PaperBg)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ScoutColors.CardSurface)
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { finishAndSaveCookies() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Zpět",
                                tint = ScoutColors.InkPrimary
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val target = webViewRef?.url?.takeIf { SafeUrlValidator.isSafeWebUrl(it, allowHttp = true) }
                                    ?: currentUrl
                                ExternalBrowserHelper.openInChrome(this@PortalWebViewActivity, target)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = "Otevřít v Chrome",
                                tint = ScoutColors.ForestPrimary
                            )
                        }
                        if (profileImportMode) {
                            Button(
                                onClick = { extractPageTextAndFinish() },
                                colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Načíst profil")
                            }
                        } else if (verificationMode) {
                            Button(
                                onClick = { finishAndSaveCookies() },
                                colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Hotovo, ověřeno")
                            }
                        } else {
                            TextButton(onClick = { finishAndSaveCookies() }) {
                                Text("Hotovo", color = ScoutColors.ForestPrimary)
                            }
                        }
                    }

                    if (profileImportMode) {
                        Surface(
                            color = ScoutColors.ForestLight,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Přihlas se (pokud je třeba), zobraz svůj profil a klepni nahoře na „Načíst profil“.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.ForestDark,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    } else if (verificationMode) {
                        Surface(
                            color = ScoutColors.WarnBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Vyřeš ověření (nebo se přihlas) a pak klepni na „Hotovo, ověřeno“.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.WarnInk,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    if (progress in 1..99) {
                        LinearProgressIndicator(
                            progress = { progress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = ScoutColors.ForestPrimary
                        )
                    } else {
                        HorizontalDivider(color = ScoutColors.CardBorder)
                    }

                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                webViewRef = this
                                cookieManager.setAcceptThirdPartyCookies(this, true)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.javaScriptCanOpenWindowsAutomatically = false
                                settings.setSupportMultipleWindows(false)
                                settings.userAgentString = SharedBrowserUserAgent.ANDROID_CHROME_UA
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val reqUrl = request?.url?.toString()
                                        // Block any non-http(s) scheme (javascript:, file:, content:, data:, intent:)
                                        if (!SafeUrlValidator.isSafeWebUrl(reqUrl, allowHttp = true)) {
                                            return true
                                        }
                                        if (reqUrl != null) currentUrl = reqUrl
                                        return false
                                    }

                                    override fun onPageFinished(view: WebView?, pageUrl: String?) {
                                        super.onPageFinished(view, pageUrl)
                                        if (SafeUrlValidator.isSafeWebUrl(pageUrl, allowHttp = true) && pageUrl != null) {
                                            currentUrl = pageUrl
                                        }
                                        cookieManager.flush()
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                    }
                                }
                                loadUrl(safeInitialUrl)
                            }
                        }
                    )
                }
            }
        }
    }

    private fun extractPageTextAndFinish() {
        val wv = webViewRef
        if (wv == null) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        wv.evaluateJavascript("(function(){ return document.body ? document.body.innerText : ''; })()") { rawJson ->
            val decoded = runCatching {
                com.google.gson.JsonParser.parseString(rawJson ?: "\"\"").asString
            }.getOrDefault("")
            val data = Intent().putExtra(RESULT_EXTRACTED_TEXT, decoded.take(24_000))
            setResult(Activity.RESULT_OK, data)
            finish()
        }
    }

    private fun finishAndSaveCookies() {
        CookieManager.getInstance().flush()
        val pid = portalIdExtra
        if (!pid.isNullOrBlank()) {
            val app = application as? JobScoutApp
            app?.applicationScope?.launch {
                app.repository.markPortalLoggedIn(pid)
            }
        }
        if (verificationMode) {
            setResult(Activity.RESULT_OK, Intent().apply {
                if (!pid.isNullOrBlank()) putExtra(EXTRA_PORTAL_ID, pid)
            })
        }
        finish()
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        webViewRef?.destroy()
        webViewRef = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_TITLE = "extra_title"
        const val EXTRA_PORTAL_ID = "extra_portal_id"
        const val EXTRA_VERIFICATION_MODE = "extra_verification_mode"
        const val EXTRA_PROFILE_IMPORT_MODE = "extra_profile_import_mode"
        const val RESULT_EXTRACTED_TEXT = "extracted_text"

        fun createProfileImportIntent(context: Context, url: String, title: String): Intent =
            Intent(context, PortalWebViewActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_PROFILE_IMPORT_MODE, true)
            }

        fun createIntent(
            context: Context,
            url: String,
            title: String,
            portalId: String? = null,
            verificationMode: Boolean = false
        ): Intent = Intent(context, PortalWebViewActivity::class.java).apply {
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_TITLE, title)
            if (portalId != null) putExtra(EXTRA_PORTAL_ID, portalId)
            if (verificationMode) putExtra(EXTRA_VERIFICATION_MODE, true)
        }
    }
}
