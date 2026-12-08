package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.security.InputSanitizer
import com.example.security.TrackerBlocker
import com.example.ui.viewmodel.SentinelViewModel
import java.io.ByteArrayInputStream

private val PORTAL_SHORTCUTS = listOf(
    "FBI Wanted" to "https://www.fbi.gov/wanted",
    "INTERPOL" to "https://www.interpol.int/How-we-work/Notices/Red-Notices/View-Red-Notices",
    "OpenSanctions" to "https://www.opensanctions.org/",
    "ICIJ Offshore" to "https://offshoreleaks.icij.org/",
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    viewModel: SentinelViewModel,
) {
    val context = LocalContext.current
    val currentUrl by viewModel.browserUrl.collectAsStateWithLifecycle()
    val httpsOnly by viewModel.httpsOnlyEnabled.collectAsStateWithLifecycle()
    val jsEnabled by viewModel.jsEnabled.collectAsStateWithLifecycle()
    val trackerBlocking by viewModel.trackerBlockingEnabled.collectAsStateWithLifecycle()
    val blockedCount by viewModel.blockedTrackerCount.collectAsStateWithLifecycle()
    val securityNotice by viewModel.browserSecurityNotice.collectAsStateWithLifecycle()
    val shredTrigger by viewModel.shredTrigger.collectAsStateWithLifecycle()

    var addressInput by remember(currentUrl) { mutableStateOf(currentUrl) }
    var isPageLoading by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val torInstalled = remember(context) { isTorAppInstalled(context) }

    LaunchedEffect(shredTrigger) {
        if (shredTrigger > 0) {
            webViewRef?.apply {
                stopLoading()
                clearHistory()
                clearCache(true)
                clearFormData()
            }
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Hardened Browser Status Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = "Hardened Browser",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text("Hardened Browser", style = MaterialTheme.typography.titleMedium)
            }
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(999.dp),
            ) {
                Text(
                    text = "$blockedCount trackers blocked",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        // Address Bar (HTTPS-only & XSS Safe)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = addressInput,
                onValueChange = { addressInput = it.take(500) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "HTTPS enforced",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                trailingIcon = {
                    IconButton(
                        onClick = { viewModel.navigateInBrowser(addressInput) },
                        modifier = Modifier.testTag("browser_go_button"),
                    ) {
                        Icon(Icons.Filled.ArrowForward, contentDescription = "Go to URL")
                    }
                },
                singleLine = true,
                placeholder = { Text("https://...") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { viewModel.navigateInBrowser(addressInput) }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("browser_url_input"),
            )

            OutlinedButton(
                onClick = { viewModel.shredBrowserSession() },
                modifier = Modifier
                    .height(52.dp)
                    .testTag("browser_shred_button"),
            ) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = "Shred session", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Shred")
            }
        }

        // Security Toggle Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = httpsOnly,
                onClick = { viewModel.setHttpsOnly(!httpsOnly) },
                label = { Text("HTTPS-Only") },
                modifier = Modifier.testTag("toggle_https_only"),
            )
            FilterChip(
                selected = !jsEnabled,
                onClick = { viewModel.setJavaScriptEnabled(!jsEnabled) },
                label = { Text(if (jsEnabled) "JS: ON (Risk)" else "JS: OFF (XSS Safe)") },
                modifier = Modifier.testTag("toggle_js_safe"),
            )
            FilterChip(
                selected = trackerBlocking,
                onClick = { viewModel.setTrackerBlockingEnabled(!trackerBlocking) },
                label = { Text("Tracker Shield") },
                modifier = Modifier.testTag("toggle_tracker_block"),
            )
        }

        // Official Portal Shortcuts
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PORTAL_SHORTCUTS.forEach { (label, url) ->
                AssistChip(
                    onClick = {
                        addressInput = url
                        viewModel.navigateInBrowser(url)
                    },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }

        // Orbot / Tor External Handoff Banner
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.VpnLock,
                        contentDescription = "Tor Orbot Status",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = if (torInstalled) "Orbot / Tor Browser Detected" else "External Tor Proxy (Orbot)",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = if (torInstalled) {
                                "Hand off current HTTPS URL for real onion routing."
                            } else {
                                "Real onion routing requires Orbot or Tor Browser installed on device."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val safeUrl = InputSanitizer.sanitizeHttpsUrl(currentUrl)
                            .ifEmpty { "https://check.torproject.org" }
                        viewModel.logTorHandoff(safeUrl)
                        launchOrbotOrTorBrowser(context, safeUrl)
                    },
                    modifier = Modifier.testTag("tor_handoff_button"),
                ) {
                    Text(if (torInstalled) "Open in Tor" else "Get Orbot")
                }
            }
        }

        securityNotice?.let { notice ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        if (isPageLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // Hardened WebView Container
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(MaterialTheme.shapes.medium)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef = this
                        CookieManager.getInstance().setAcceptCookie(false)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        settings.apply {
                            javaScriptEnabled = jsEnabled
                            allowFileAccess = false
                            allowContentAccess = false
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            saveFormData = false
                            domStorageEnabled = false
                            databaseEnabled = false
                            setGeolocationEnabled(false)
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                safeBrowsingEnabled = true
                            }
                            builtInZoomControls = true
                            displayZoomControls = false
                            loadWithOverviewMode = true
                            useWideViewPort = true
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val uri = request?.url ?: return true
                                val scheme = uri.scheme?.lowercase() ?: ""
                                if (scheme != "https") {
                                    mainHandler.post {
                                        viewModel.reportBlockedUrl("Blocked non-HTTPS URI scheme: $scheme://")
                                    }
                                    return true
                                }
                                return false
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                val host = request?.url?.host
                                if (trackerBlocking && TrackerBlocker.isBlockedHost(host)) {
                                    mainHandler.post { viewModel.incrementBlockedTracker() }
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                mainHandler.post {
                                    isPageLoading = true
                                    if (!url.isNullOrBlank() && url.startsWith("https://")) {
                                        addressInput = url
                                    }
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                mainHandler.post { isPageLoading = false }
                            }
                        }
                        loadUrl(currentUrl)
                    }
                },
                update = { view ->
                    view.settings.javaScriptEnabled = jsEnabled
                    val target = InputSanitizer.sanitizeHttpsUrl(currentUrl)
                    if (target.isNotEmpty() && view.url != target) {
                        view.loadUrl(target)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun isTorAppInstalled(context: Context): Boolean {
    val pm = context.packageManager
    val packages = listOf("org.torproject.torbrowser", "org.torproject.android")
    return packages.any { pkg ->
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
        }.isSuccess
    }
}

private fun launchOrbotOrTorBrowser(context: Context, httpsUrl: String) {
    val pm = context.packageManager
    val torBrowserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(httpsUrl)).apply {
        setPackage("org.torproject.torbrowser")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (torBrowserIntent.resolveActivity(pm) != null) {
        context.startActivity(torBrowserIntent)
        return
    }
    val orbotLaunch = pm.getLaunchIntentForPackage("org.torproject.android")?.apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (orbotLaunch != null) {
        context.startActivity(orbotLaunch)
        return
    }
    val fallbackStore = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("https://play.google.com/store/apps/details?id=org.torproject.android")
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(fallbackStore) }
}
