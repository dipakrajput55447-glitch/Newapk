package com.rajput.osint

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val webUrl = "https://dipakrajput55447-glitch.github.io/Newwab/"

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        filePathCallback?.onReceiveValue(uris.toTypedArray())
        filePathCallback = null
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (::webView.isInitialized) {
            webView.reload()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootLayout = findViewById<FrameLayout>(R.id.rootContainer)
        webView = findViewById(R.id.osintWebView)

        requestStorageAccessIfNeeded()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        webView.addJavascriptInterface(RajputNativeBridge(), "RajputBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val prefs = getSharedPreferences("rajput_osint_prefs", MODE_PRIVATE)
                val savedToken = prefs.getString("token", null)
                val savedDevice = prefs.getString("device_id", null)
                if (!savedToken.isNullOrEmpty() && !savedDevice.isNullOrEmpty()) {
                    injectSession(savedToken, savedDevice)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                fileChooserLauncher.launch("*/*")
                return true
            }
        }

        val loginBtn = Button(this).apply {
            text = "LOGIN"
            textSize = 11f
            setBackgroundColor(0xCC1E1E1E.toInt())
            setTextColor(0xFFFFD54F.toInt())
            val params = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                setMargins(0, 0, 28, 120)
            }
            layoutParams = params
            setOnClickListener { showLoginDialog() }
        }
        rootLayout.addView(loginBtn)

        webView.loadUrl(webUrl)

        val prefs = getSharedPreferences("rajput_osint_prefs", MODE_PRIVATE)
        if (prefs.getString("token", null).isNullOrEmpty()) {
            showLoginDialog()
        }
    }

    fun showLoginDialog() {
        val prefs = getSharedPreferences("rajput_osint_prefs", MODE_PRIVATE)
        val defaultDeviceId = prefs.getString("device_id", null)
            ?: Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
            ?: "RAJPUT-DEVICE"

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val tokenInput = EditText(this).apply {
            hint = "Enter Access Token"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setText(prefs.getString("token", "") ?: "")
        }

        val deviceInput = EditText(this).apply {
            hint = "Enter Device ID"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(defaultDeviceId)
        }

        container.addView(tokenInput)
        container.addView(deviceInput)

        AlertDialog.Builder(this)
            .setTitle("RAJPUT OSINT Login")
            .setView(container)
            .setPositiveButton("Login") { _, _ ->
                val token = tokenInput.text.toString().trim()
                val deviceId = deviceInput.text.toString().trim().ifEmpty { defaultDeviceId }
                if (token.isEmpty()) {
                    Toast.makeText(this, "Token enter karein", Toast.LENGTH_SHORT).show()
                } else {
                    injectSession(token, deviceId)
                    Toast.makeText(this, "Session injected", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun injectSession(token: String, deviceId: String) {
        getSharedPreferences("rajput_osint_prefs", MODE_PRIVATE).edit()
            .putString("token", token)
            .putString("device_id", deviceId)
            .apply()

        val js = """
            (function() {
                try { localStorage.setItem('rj_token', ${quoteJs(token)}); } catch (e) {}
                try { localStorage.setItem('rj_device_id', ${quoteJs(deviceId)}); } catch (e) {}
                if (typeof window.injectLogin === 'function') {
                    window.injectLogin(${quoteJs(token)}, ${quoteJs(deviceId)});
                }
            })();
        """.trimIndent()

        webView.post {
            webView.evaluateJavascript(js, null)
        }
    }

    inner class RajputNativeBridge {
        @JavascriptInterface
        fun openLogin() {
            runOnUiThread { showLoginDialog() }
        }

        @JavascriptInterface
        fun saveSession(token: String, deviceId: String) {
            runOnUiThread { injectSession(token, deviceId) }
        }
    }

    private fun quoteJs(value: String): String {
        val escaped = value.replace("\\", "\\\\").replace("'", "\\'")
        return "'$escaped'"
    }

    private fun requestStorageAccessIfNeeded() {
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }
}
