package dev.androidkin.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONTokener

data class Handoff(val url: String, val agent: String, val ref: String, val name: String)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HostBrowser(
    start: String,
    onClose: () -> Unit,
    onFile: ((Handoff) -> Unit)? = null,
    catalogHtml: ((String, String) -> Unit)? = null,
    onGone: (() -> Unit)? = null,
) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var location by remember { mutableStateOf(start) }
    var issue by remember { mutableStateOf("") }
    val gone by rememberUpdatedState(onGone)
    val send by rememberUpdatedState(onFile)
    val read by rememberUpdatedState(catalogHtml)
    BackHandler { if (web?.canGoBack() == true) web?.goBack() else onClose() }
    DisposableEffect(Unit) {
        onDispose {
            web?.stopLoading()
            web?.destroy()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(panel).padding(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KinButton("Close browser", onClose)
            KinButton("Back", { web?.goBack() }, enabled = web?.canGoBack() == true)
            Text(
                location.toHttpUrlOrNull()?.host.orEmpty(),
                Modifier.weight(1f).padding(horizontal = 8.dp),
                color = muted,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        if (issue.isNotBlank()) Text(issue, Modifier.fillMaxWidth().background(panel).padding(8.dp), color = MaterialTheme.colorScheme.error)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    web = this
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.setSupportMultipleWindows(false)
                    webViewClient =
                        object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                v: WebView,
                                r: WebResourceRequest,
                            ): Boolean = r.url.scheme != "https"

                            override fun onPageStarted(v: WebView, url: String, b: Bitmap?) {
                                location = url
                            }

                            override fun onReceivedError(
                                v: WebView,
                                r: WebResourceRequest,
                                e: WebResourceError,
                            ) {
                                if (r.isForMainFrame) issue = e.description.toString()
                            }

                            override fun onReceivedHttpError(
                                v: WebView,
                                r: WebResourceRequest,
                                response: WebResourceResponse,
                            ) {
                                if (r.isForMainFrame && response.statusCode in setOf(404, 410))
                                    gone?.invoke()
                            }

                            override fun onPageFinished(v: WebView, url: String) {
                                location = url
                                if (
                                    read != null &&
                                        url.toHttpUrlOrNull()?.host ==
                                            start.toHttpUrlOrNull()?.host &&
                                        url.toHttpUrlOrNull()?.encodedPath ==
                                            start.toHttpUrlOrNull()?.encodedPath &&
                                        url.toHttpUrlOrNull()?.encodedQuery ==
                                            start.toHttpUrlOrNull()?.encodedQuery
                                ) {
                                    v.evaluateJavascript(
                                        "document.querySelector('script[data-page=app]')?.outerHTML || ''"
                                    ) { raw ->
                                        val html =
                                            runCatching { JSONTokener(raw).nextValue() as? String }
                                                .getOrNull()
                                        if (!html.isNullOrBlank()) read?.invoke(url, html)
                                    }
                                }
                            }
                        }
                    setDownloadListener { url, agent, disposition, _, _ ->
                        if (url.toHttpUrlOrNull()?.isHttps != true || send == null)
                            issue =
                                "This transfer is browser-only. Close this page and choose another host."
                        else
                            send?.invoke(
                                Handoff(
                                    url,
                                    agent.orEmpty(),
                                    this.url.orEmpty(),
                                    dev.androidkin.transfer.TransferClient.filename(
                                        disposition,
                                        "",
                                        url.toHttpUrlOrNull()?.pathSegments?.last().orEmpty(),
                                    ),
                                )
                            )
                    }
                    loadUrl(start)
                }
            },
        )
    }
}
