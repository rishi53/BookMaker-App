package com.example.bookmaker

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.nio.charset.StandardCharsets

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var printWebView: WebView? = null

    private var pendingFileContent: String = ""
    private var pendingFileIsUtf8Bom: Boolean = true

    // Offline Word (.doc) file saver (No storage permission needed)
    private val createDocLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/msword")
    ) { uri ->
        if (uri != null) {
            saveTextToUri(uri, pendingFileContent, pendingFileIsUtf8Bom)
        }
    }

    // Offline HTML backup saver
    private val createHtmlLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/html")
    ) { uri ->
        if (uri != null) {
            saveTextToUri(uri, pendingFileContent, false)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootContainer = findViewById<FrameLayout>(R.id.rootContainer)
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { view, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
            insets
        }

        webView = findViewById(R.id.mainWebView)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
        }

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                return false
            }
        }

        webView.loadUrl("file:///android_asset/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript("window.handleAndroidBack ? window.handleAndroidBack() : 'exit'") { result ->
                    if (result == "\"exit\"" || result == "null") {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun saveTextToUri(uri: android.net.Uri, content: String, addBom: Boolean) {
        try {
            contentResolver.openOutputStream(uri)?.use { out ->
                if (addBom) {
                    out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                }
                out.write(content.toByteArray(StandardCharsets.UTF_8))
                out.flush()
            }
            Toast.makeText(this, "फ़ाइल सफलतापूर्वक सेव हो गई!", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "सेव करने में त्रुटि: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun exportPdf(bookHtml: String, bookTitle: String, pageSize: String) {
            runOnUiThread {
                val safeTitle = bookTitle.trim().ifEmpty { "My-Book" }
                val pwv = WebView(this@MainActivity)
                pwv.settings.javaScriptEnabled = false
                pwv.settings.defaultTextEncodingName = "UTF-8"

                var jobStarted = false
                pwv.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (jobStarted) return
                        jobStarted = true

                        val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
                        val adapter = pwv.createPrintDocumentAdapter(safeTitle)

                        val mediaSize = when (pageSize) {
                            "A5" -> PrintAttributes.MediaSize.ISO_A5
                            "Letter" -> PrintAttributes.MediaSize.NA_LETTER
                            else -> PrintAttributes.MediaSize.ISO_A4
                        }

                        val attrs = PrintAttributes.Builder()
                            .setMediaSize(mediaSize)
                            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                            .build()

                        printManager.print(safeTitle, adapter, attrs)
                        printWebView = pwv
                    }
                }

                pwv.loadDataWithBaseURL(null, bookHtml, "text/html", "UTF-8", null)
            }
        }

        @JavascriptInterface
        fun exportDoc(wordHtml: String, fileName: String) {
            runOnUiThread {
                val cleanName = fileName.trim().ifEmpty { "My-Book" }
                    .replace(Regex("[\\\\/:*?\"<>|]"), "-")
                pendingFileContent = wordHtml
                pendingFileIsUtf8Bom = true
                createDocLauncher.launch("$cleanName.doc")
            }
        }

        @JavascriptInterface
        fun exportHtml(fullHtml: String, fileName: String) {
            runOnUiThread {
                val cleanName = fileName.trim().ifEmpty { "My-Book" }
                    .replace(Regex("[\\\\/:*?\"<>|]"), "-")
                pendingFileContent = fullHtml
                pendingFileIsUtf8Bom = false
                createHtmlLauncher.launch("$cleanName.html")
            }
        }

        @JavascriptInterface
        fun saveDraft(json: String) {
            try {
                File(filesDir, "bookmaker_draft.json").writeText(json, StandardCharsets.UTF_8)
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun loadDraft(): String {
            return try {
                val f = File(filesDir, "bookmaker_draft.json")
                if (f.exists()) f.readText(StandardCharsets.UTF_8) else ""
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun showToast(msg: String) {
            runOnUiThread {
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
