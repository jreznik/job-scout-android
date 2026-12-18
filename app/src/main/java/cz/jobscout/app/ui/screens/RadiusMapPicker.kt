package cz.jobscout.app.ui.screens

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cz.jobscout.app.ui.theme.ScoutColors
import java.util.Locale

/**
 * Interactive OpenStreetMap (Leaflet, bundled locally, no API keys) inside a WebView:
 * tap or drag the pin to choose the residence; the radius circle is drawn live.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RadiusMapPicker(
    lat: Double?,
    lng: Double?,
    radiusKm: Int,
    widerRadiusKm: Int,
    onPick: (Double, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loaded by remember { mutableStateOf(false) }

    fun js(code: String) {
        webView?.evaluateJavascript(code, null)
    }

    fun syncAll() {
        js("setRadius($radiusKm, $widerRadiusKm);")
        if (lat != null && lng != null) {
            js(String.format(Locale.US, "setCenter(%.6f, %.6f);", lat, lng))
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = modifier.fillMaxWidth().height(260.dp)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            loaded = true
                            syncAll()
                        }
                    }
                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun onPick(la: Double, ln: Double) {
                            post { onPick(la, ln) }
                        }
                    }, "AndroidBridge")
                    loadUrl("file:///android_asset/leaflet/map.html")
                    webView = this
                }
            },
            update = {
                webView = it
                if (loaded) syncAll()
            }
        )
    }
}
