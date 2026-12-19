package cz.jobscout.app.domain.antiblock

/**
 * Single shared Android Chrome User-Agent used by BOTH PortalWebViewActivity and
 * PortalFetcher (OkHttp). Matching the exact User-Agent ensures clearance cookies
 * obtained interactively in WebView (LinkedIn, Cloudflare, Jobs.cz, etc.) remain
 * valid when OkHttp reuses them from CookieManager.
 */
object SharedBrowserUserAgent {
    const val ANDROID_CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; motorola edge 40) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.6478.122 Mobile Safari/537.36"
}
