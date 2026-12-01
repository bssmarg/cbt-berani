package id.sch.rijalulgod.cbt

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar

    private val examUrl = "https://pemberani-cbt.vercel.app"
    private val allowedHost = "pemberani-cbt.vercel.app"
    private val customUserAgentTag = "UjianGuard-SMA-IT-RijalulGod"

    @Volatile
    private var currentRole: String = "siswa"

    @Volatile
    private var dynamicProctorPin: String = "202602"

    private val watchdogHandler = Handler(Looper.getMainLooper())
    private var isPinDialogShowing = false

    private val lockTaskWatchdog = object : Runnable {
        override fun run() {
            if (currentRole == "siswa" && !isInLockTaskMode() && !isPinDialogShowing) {
                try {
                    startLockTask()
                } catch (_: Exception) {
                }
            }
            watchdogHandler.postDelayed(this, 300)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.progressBar)

        setupWebView()
        enableImmersiveMode()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    promptExitWithPin()
                }
            }
        })

        webView.loadUrl(examUrl)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.userAgentString = "${settings.userAgentString} $customUserAgentTag"

        webView.addJavascriptInterface(UjianGuardJsBridge(), "UjianGuardBridge")

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
                progressBar.progress = newProgress
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url ?: return false
                val host = url.host ?: ""
                if (host == allowedHost || host.endsWith(".supabase.co")) {
                    return false
                }
                Toast.makeText(
                    this@MainActivity,
                    "Akses ke situs luar ($host) diblokir demi keamanan ujian!",
                    Toast.LENGTH_SHORT
                ).show()
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                progressBar.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                progressBar.visibility = View.GONE
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    Toast.makeText(
                        this@MainActivity,
                        "Koneksi internet terganggu. Memuat ulang...",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    inner class UjianGuardJsBridge {
        @JavascriptInterface
        fun setUserRole(role: String?) {
            val cleanRole = (role ?: "siswa").trim().lowercase()
            currentRole = cleanRole
            runOnUiThread {
                if (cleanRole == "siswa") {
                    try {
                        if (!isInLockTaskMode()) startLockTask()
                    } catch (_: Exception) {
                    }
                } else {
                    try {
                        if (isInLockTaskMode()) stopLockTask()
                    } catch (_: Exception) {
                    }
                }
            }
        }

        @JavascriptInterface
        fun setProctorPin(pin: String?) {
            val cleanPin = (pin ?: "").trim()
            if (cleanPin.length >= 4) {
                dynamicProctorPin = cleanPin
            }
        }

        @JavascriptInterface
        fun exitExamApp() {
            runOnUiThread {
                promptExitWithPin()
            }
        }
    }

    private fun isInLockTaskMode(): Boolean {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        } else {
            @Suppress("DEPRECATION")
            am.isInLockTaskMode
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveMode()
        if (currentRole == "siswa" && !isInLockTaskMode()) {
            try {
                startLockTask()
            } catch (_: Exception) {
            }
        }
        watchdogHandler.post(lockTaskWatchdog)
    }

    override fun onPause() {
        super.onPause()
        watchdogHandler.removeCallbacks(lockTaskWatchdog)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveMode()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (currentRole == "siswa") {
            if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun enableImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            )
        }
    }

    private fun promptExitWithPin() {
        if (currentRole != "siswa") {
            try {
                if (isInLockTaskMode()) stopLockTask()
            } catch (_: Exception) {
            }
            finishAndRemoveTask()
            return
        }

        if (isPinDialogShowing) return
        isPinDialogShowing = true

        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Masukkan PIN Pengawas"
        }

        AlertDialog.Builder(this)
            .setTitle("Keluar Aplikasi Ujian")
            .setMessage("Masukkan PIN Pengawas untuk membuka kunci layar:")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Keluar") { dialog, _ ->
                isPinDialogShowing = false
                val entered = input.text.toString().trim()
                if (entered == dynamicProctorPin) {
                    watchdogHandler.removeCallbacks(lockTaskWatchdog)
                    try {
                        if (isInLockTaskMode()) stopLockTask()
                    } catch (_: Exception) {
                    }
                    dialog.dismiss()
                    finishAndRemoveTask()
                } else {
                    Toast.makeText(this, "PIN Pengawas salah!", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Batal") { dialog, _ ->
                isPinDialogShowing = false
                dialog.dismiss()
            }
            .show()
    }
}
