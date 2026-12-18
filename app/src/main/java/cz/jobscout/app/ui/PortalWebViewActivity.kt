package cz.jobscout.app.ui

import android.annotation.SuppressLint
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import cz.jobscout.app.domain.antiblock.AntiBlockPolicy
import cz.jobscout.app.domain.security.SafeUrlValidator
import cz.jobscout.app.ui.theme.JobScoutTheme
import cz.jobscout.app.ui.theme.ScoutColors
import kotlinx.coroutines.launch

class PortalWebViewActivity : ComponentActivity() {

    private var webViewRef: WebView? = null
    private var portalIdExtra: String? = null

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
                        TextButton(onClick = { finishAndSaveCookies() }) {
                            Text("Hotovo", color = ScoutColors.ForestPrimary)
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
                                settings.userAgentString = AntiBlockPolicy.CONSISTENT_ANDROID_CHROME_UA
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

    private fun finishAndSaveCookies() {
        CookieManager.getInstance().flush()
        val pid = portalIdExtra
        if (!pid.isNullOrBlank()) {
            val app = application as? JobScoutApp
            app?.applicationScope?.launch {
                app.repository.markPortalLoggedIn(pid)
            }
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
        private const val EXTRA_PORTAL_ID = "extra_portal_id"

        fun createIntent(
            context: Context,
            url: String,
            title: String,
            portalId: String? = null
        ): Intent = Intent(context, PortalWebViewActivity::class.java).apply {
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_TITLE, title)
            if (portalId != null) putExtra(EXTRA_PORTAL_ID, portalId)
        }
    }
}
