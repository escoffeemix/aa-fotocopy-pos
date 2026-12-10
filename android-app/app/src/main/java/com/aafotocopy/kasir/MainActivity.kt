package com.aafotocopy.kasir

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.speech.RecognizerIntent
import android.view.ViewGroup
import android.webkit.*
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private val prefsName = "aa_fotocopy_prefs"
    private val keyServerUrl = "server_url"
    private val defaultUrl = "http://aafcskmg1.freedev.app/"

    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val text = matches?.firstOrNull() ?: ""
            val escaped = JSONObject.quote(text)
            webView.post {
                webView.evaluateJavascript("window.onAndroidVoiceResult && window.onAndroidVoiceResult($escaped);", null)
            }
        } else {
            val msg = JSONObject.quote("Perintah suara dibatalkan")
            webView.post {
                webView.evaluateJavascript("window.onAndroidVoiceError && window.onAndroidVoiceError($msg);", null)
            }
        }
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        fileUploadCallback?.onReceiveValue(uris)
        fileUploadCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestAppPermissions()

        val matchParent = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        swipeRefresh = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(0xFFFF6B00.toInt())
            layoutParams = matchParent
        }
        webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        swipeRefresh.addView(webView)
        setContentView(swipeRefresh)

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("https://wa.me/") || url.startsWith("whatsapp:") || url.startsWith("tel:")) {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    return true
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                swipeRefresh.isRefreshing = false
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    swipeRefresh.isRefreshing = false
                    showServerConfigDialog("Gagal terhubung ke server: ${getSavedServerUrl()}")
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                val msg = consoleMessage?.message() ?: return super.onConsoleMessage(consoleMessage)
                if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "JS Error: $msg", Toast.LENGTH_LONG).show()
                    }
                }
                return super.onConsoleMessage(consoleMessage)
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                request?.grant(request.resources)
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = filePathCallback
                val intent = fileChooserParams?.createIntent() ?: return false
                fileChooserLauncher.launch(intent)
                return true
            }
        }

        swipeRefresh.setOnRefreshListener {
            webView.reload()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        val savedUrl = getSavedServerUrl()
        if (savedUrl.isBlank()) {
            showServerConfigDialog("Masukkan alamat Server XAMPP AA FOTOCOPY (contoh: http://192.168.1.8/fotocopyg1/)")
        } else {
            webView.loadUrl(savedUrl)
        }
    }

    private fun getSavedServerUrl(): String {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        return prefs.getString(keyServerUrl, defaultUrl) ?: defaultUrl
    }

    private fun saveServerUrl(url: String) {
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "http://$url"
        getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .putString(keyServerUrl, normalized)
            .apply()
        webView.loadUrl(normalized)
    }

    private fun showServerConfigDialog(subtitle: String) {
        val input = EditText(this).apply {
            setText(getSavedServerUrl())
            hint = "http://192.168.1.8/fotocopyg1/"
        }
        AlertDialog.Builder(this)
            .setTitle("Server AA FOTOCOPY")
            .setMessage(subtitle)
            .setView(input)
            .setPositiveButton("Hubungkan") { _, _ ->
                saveServerUrl(input.text.toString().trim())
            }
            .setNegativeButton("Muat Ulang") { _, _ ->
                webView.loadUrl(getSavedServerUrl())
            }
            .show()
    }

    private fun requestAppPermissions() {
        val perms = arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 101)
        }
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun startVoiceInput(lang: String?) {
            runOnUiThread {
                try {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang ?: "id-ID")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Sebutkan barang & harga (AA FOTOCOPY)...")
                    }
                    voiceLauncher.launch(intent)
                } catch (e: Exception) {
                    val msg = JSONObject.quote("Fitur suara Android tidak tersedia: ${e.message}")
                    webView.evaluateJavascript("window.onAndroidVoiceError && window.onAndroidVoiceError($msg);", null)
                }
            }
        }

        @JavascriptInterface
        fun printPage() {
            runOnUiThread {
                val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
                val printAdapter = webView.createPrintDocumentAdapter("Struk_AA_FOTOCOPY")
                printManager.print("Struk AA FOTOCOPY", printAdapter, PrintAttributes.Builder().build())
            }
        }

        @JavascriptInterface
        fun configureServer() {
            runOnUiThread {
                showServerConfigDialog("Ubah alamat server XAMPP AA FOTOCOPY:")
            }
        }

        @JavascriptInterface
        fun showToast(msg: String) {
            runOnUiThread { Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show() }
        }
    }
}
