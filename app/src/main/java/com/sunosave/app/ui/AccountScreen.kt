package com.sunosave.app.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebStorage
import android.webkit.WebViewDatabase
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sunosave.app.R
import com.sunosave.app.SunoViewModel
import java.util.Locale

@Composable
fun AccountScreen(
    viewModel: SunoViewModel,
    startSignIn: Boolean,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var showWeb by rememberSaveable { mutableStateOf(startSignIn && !viewModel.signedIn) }
    var showSignOutDialog by remember { mutableStateOf(false) }
    var pageLoading by remember { mutableStateOf(true) }
    var reloadKey by remember { mutableStateOf(0) }

    LaunchedEffect(viewModel.signedIn) {
        if (viewModel.signedIn) showWeb = false
    }
    BackHandler(enabled = showWeb) { showWeb = false }

    Scaffold(
        topBar = {
            SunoTopBar(
                title = stringResource(R.string.account_title),
                onBack = onBack,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            AccountStatusCard(signedIn = viewModel.signedIn)
            Spacer(Modifier.height(14.dp))
            if (showWeb) {
                Text(
                    text = stringResource(R.string.account_google_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Spacer(Modifier.height(8.dp))
                if (pageLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.account_web_progress),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp)),
                ) {
                    AccountWebView(
                        reloadKey = reloadKey,
                        onAuthChanged = viewModel::refreshAuth,
                        onLoadingChanged = { pageLoading = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { reloadKey++ },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.account_retry))
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { showWeb = false },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.account_close_web))
                    }
                }
                Spacer(Modifier.height(10.dp))
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = stringResource(R.string.account_intro),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(4.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.account_private_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(4.dp),
                    )
                    Spacer(Modifier.height(18.dp))
                    if (viewModel.signedIn) {
                        Button(
                            onClick = { showSignOutDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                        ) {
                            Text(stringResource(R.string.account_sign_out))
                        }
                    } else {
                        Button(
                            onClick = { showWeb = true; pageLoading = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                        ) {
                            Text(stringResource(R.string.account_open_sign_in))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    ) {
                        Text(
                            text = stringResource(R.string.account_cookie_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text(stringResource(R.string.account_sign_out_title)) },
            text = { Text(stringResource(R.string.account_sign_out_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        clearSunoSession(context) {
                            showWeb = false
                            viewModel.refreshAuth()
                            Toast.makeText(context, R.string.account_sign_out_done, Toast.LENGTH_LONG).show()
                        }
                    },
                ) {
                    Text(stringResource(R.string.account_sign_out))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun AccountStatusCard(signedIn: Boolean) {
    val container = if (signedIn) MaterialTheme.colorScheme.primaryContainer
    else MaterialTheme.colorScheme.surfaceVariant
    val content = if (signedIn) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = MaterialTheme.shapes.large,
        color = container,
        contentColor = content,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (signedIn) Icons.Default.CheckCircle else Icons.Default.AccountCircle,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(
                    if (signedIn) R.string.account_status_signed_in else R.string.account_status_signed_out,
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun AccountWebView(
    reloadKey: Int,
    onAuthChanged: () -> Unit,
    onLoadingChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hostContext = LocalView.current.context
    val currentAuth by rememberUpdatedState(onAuthChanged)
    val currentLoading by rememberUpdatedState(onLoadingChanged)
    var popup by remember { mutableStateOf<WebView?>(null) }

    val webView = remember(reloadKey) {
        WebView(hostContext).apply {
            configureAuthWebView()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return true
                    if (allowedAuthNavigation(url)) return false
                    Toast.makeText(context, R.string.toast_web_blocked, Toast.LENGTH_SHORT).show()
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    currentLoading(true)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    currentLoading(false)
                    currentAuth()
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message?,
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val popupView = WebView(hostContext).apply {
                        configureAuthWebView()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val url = request?.url?.toString() ?: return true
                                if (allowedAuthNavigation(url)) return false
                                Toast.makeText(context, R.string.toast_web_blocked, Toast.LENGTH_SHORT).show()
                                return true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                currentAuth()
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onCloseWindow(window: WebView?) {
                                popup = null
                                window?.destroy()
                            }
                        }
                    }
                    transport.webView = popupView
                    resultMsg.sendToTarget()
                    popup = popupView
                    return true
                }
            }
            loadUrl(SIGN_IN_URL)
        }
    }
    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }
    AndroidView(factory = { webView }, modifier = modifier)

    popup?.let { popupView ->
        Dialog(
            onDismissRequest = {
                popup = null
                popupView.destroy()
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize()) {
                AndroidView(factory = { popupView }, modifier = Modifier.fillMaxSize())
            }
        }
        DisposableEffect(popupView) {
            onDispose {
                popupView.stopLoading()
                popupView.destroy()
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun WebView.configureAuthWebView() {
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        javaScriptCanOpenWindowsAutomatically = true
        setSupportMultipleWindows(true)
        setSafeBrowsingEnabled(true)
        userAgentString = CHROME_USER_AGENT
    }
    val webView = this
    CookieManager.getInstance().apply {
        setAcceptCookie(true)
        setAcceptThirdPartyCookies(webView, true)
    }
    setBackgroundColor(android.graphics.Color.TRANSPARENT)
}

private const val SIGN_IN_URL = "https://suno.com/sign-in"
private const val CHROME_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

private fun allowedAuthNavigation(raw: String): Boolean {
    val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return false
    if (uri.scheme?.lowercase(Locale.ROOT) != "https") return false
    val host = uri.host?.lowercase(Locale.ROOT) ?: return false
    if (host == "suno.com" || host.endsWith(".suno.com") || host.endsWith(".suno.ai")) return true
    return host == "accounts.google.com" ||
        host.endsWith(".google.com") ||
        host.endsWith(".googleusercontent.com") ||
        host.endsWith(".gstatic.com") ||
        host.endsWith(".apple.com") ||
        host.endsWith(".icloud.com") ||
        host.endsWith(".microsoft.com") ||
        host.endsWith(".microsoftonline.com") ||
        host.endsWith(".live.com") ||
        host.endsWith(".clerk.com") ||
        host.endsWith(".clerk.accounts.dev") ||
        host.endsWith(".cloudflare.com") ||
        host.endsWith(".hcaptcha.com") ||
        host.endsWith(".recaptcha.net") ||
        host.endsWith(".auth0.com") ||
        host.endsWith(".okta.com")
}

private fun clearSunoSession(context: android.content.Context, onDone: () -> Unit) {
    val cookies = CookieManager.getInstance()
    cookies.removeAllCookies { _ ->
        cookies.flush()
        runCatching { WebStorage.getInstance().deleteAllData() }
        runCatching {
            val database = WebViewDatabase.getInstance(context)
            database.clearHttpAuthUsernamePassword()
            @Suppress("DEPRECATION")
            database.clearFormData()
        }
        runCatching {
            val temp = WebView(context)
            temp.clearCache(true)
            temp.clearHistory()
            temp.destroy()
        }
        Handler(Looper.getMainLooper()).post(onDone)
    }
}
