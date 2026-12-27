package com.sunosave.app.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sunosave.app.R
import com.sunosave.app.WebExtraction
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebFallbackDialog(
    url: String,
    onResult: (WebExtraction) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val hostContext = LocalView.current.context
    val currentOnResult by rememberUpdatedState(onResult)
    val delivered = remember { AtomicBoolean(false) }
    var loading by remember { mutableStateOf(true) }
    val webView = remember(url) {
        WebView(hostContext).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                setSafeBrowsingEnabled(true)
            }
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val target = request?.url?.toString() ?: return true
                    if (allowedFallbackNavigation(target)) return false
                    Toast.makeText(context, R.string.toast_web_blocked, Toast.LENGTH_SHORT).show()
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    loading = true
                }

                override fun onPageFinished(view: WebView?, pageUrl: String?) {
                    loading = false
                    val current = view ?: return
                    current.postDelayed({
                        if (!delivered.compareAndSet(false, true)) return@postDelayed
                        current.evaluateJavascript(FALLBACK_JS) { raw ->
                            val result = parseJsResult(raw, pageUrl ?: url, current.url ?: url)
                            currentOnResult(result)
                        }
                    }, 1_200L)
                }
            }
            loadUrl(url)
        }
    }
    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(22.dp)) {
                Text(
                    stringResource(R.string.home_web_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.home_web_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .clip(RoundedCornerShape(18.dp)),
                ) {
                    AndroidView(
                        factory = { webView },
                        modifier = Modifier.fillMaxWidth().height(280.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}

private fun allowedFallbackNavigation(raw: String): Boolean {
    val uri = runCatching { android.net.Uri.parse(raw) }.getOrNull() ?: return false
    if (uri.scheme?.lowercase(Locale.ROOT) != "https") return false
    val host = uri.host?.lowercase(Locale.ROOT) ?: return false
    return host == "suno.com" || host.endsWith(".suno.com")
}

private fun parseJsResult(raw: String?, originalUrl: String, finalUrl: String): WebExtraction {
    val decoded = runCatching { JSONTokener(raw.orEmpty()).nextValue() as? String }.getOrNull()
    val obj = runCatching { JSONObject(decoded.orEmpty()) }.getOrNull()
    if (obj == null) {
        return WebExtraction(
            url = finalUrl.ifBlank { originalUrl },
            title = "",
            image = "",
            lyrics = "",
            artist = "",
            audioUrls = emptyList(),
        )
    }
    val urls = buildList {
        val array = obj.optJSONArray("audioUrls")
        if (array != null) {
            for (index in 0 until array.length()) {
                val value = array.optString(index)
                if (value.startsWith("https://", ignoreCase = true)) add(value)
            }
        }
    }
    return WebExtraction(
        url = obj.optString("url").ifBlank { finalUrl.ifBlank { originalUrl } },
        title = obj.optString("title"),
        image = obj.optString("image"),
        lyrics = obj.optString("lyrics"),
        artist = obj.optString("artist"),
        audioUrls = urls.distinct(),
    )
}

private const val FALLBACK_JS = """
(function(){
  try {
    var lyrics = '';
    var region = document.querySelector('div[role="region"][aria-label="Lyrics"]');
    if (region) {
      lyrics = Array.prototype.slice.call(region.querySelectorAll('p')).map(function(p){return p.textContent.trim();}).filter(Boolean).join('\n\n');
    }
    if (!lyrics) {
      lyrics = Array.prototype.slice.call(document.querySelectorAll('p.type-xlarge.font-semibold.text-foreground-primary')).map(function(p){return p.textContent.trim();}).filter(Boolean).join('\n\n');
    }
    function meta(name) {
      var el = document.querySelector('meta[property="' + name + '"]') || document.querySelector('meta[name="' + name + '"]');
      return el && el.content ? el.content : '';
    }
    var scripts = Array.prototype.slice.call(document.scripts).map(function(s){return s.textContent || '';}).join('\n');
    var found = scripts.match(/https?:\/\/[^"'\s<>\\]+\.(?:mp3|wav|m4a|mp4|webm)(?:\?[^"'\s<>\\]*)?/gi) || [];
    var resources = (performance.getEntriesByType('resource') || []).map(function(e){return e.name;}).filter(function(u){return /\.(mp3|wav|m4a|mp4|webm)(\?|$)/i.test(u);});
    var all = found.concat(resources);
    var unique = [];
    all.forEach(function(u){ if (unique.indexOf(u) < 0) unique.push(u); });
    var desc = meta('description') || '';
    var artist = '';
    var m = desc.match(/\bby\s+(.+?)\s+\(@/);
    if (m) artist = m[1];
    return JSON.stringify({
      url: location.href,
      title: document.title || '',
      image: meta('image') || '',
      lyrics: lyrics,
      artist: artist,
      audioUrls: unique
    });
  } catch (e) {
    return JSON.stringify({url: location.href, title: document.title || '', image: '', lyrics: '', artist: '', audioUrls: []});
  }
})()
"""
