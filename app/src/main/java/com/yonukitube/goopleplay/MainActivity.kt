package com.yonukitube.goopleplay

import android.util.Base64

import rikka.shizuku.Shizuku
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.yonukitube.goopleplay.installer.IInstallerService
import com.yonukitube.goopleplay.installer.InstallerUserService

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import java.io.FileOutputStream

class MainActivity : Activity() {
    private val preferences by lazy {
        getSharedPreferences("goople_catalog", MODE_PRIVATE)
    }

    private lateinit var root: FrameLayout
    private lateinit var ambientBackground: AmbientBackgroundView
    private lateinit var appList: LinearLayout
    private lateinit var appScroll: ScrollView
    private var renderedAppCount = 0
    private var filteredApps: List<StoreApp> = emptyList()
    private lateinit var status: TextView
    private lateinit var refreshButton: TextView
    private lateinit var addButton: TextView
    private lateinit var connectButton: TextView
    private lateinit var setupGitHubAppButton: TextView
    private lateinit var shizukuButton: TextView
    private lateinit var shizukuStatus: TextView
    private val shizukuRequestCode = 7312

    private var installerService: IInstallerService? = null
    private var installerServiceBound = false
    @Volatile private var activeInstallCancel: (() -> Unit)? = null
    private val verifiedInstallStates = mutableMapOf<String, String>()

    private val installerServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(this, InstallerUserService::class.java)
        )
            .daemon(false)
            .processNameSuffix("installer")
            .tag("goopleplay-installer")
            .version(2)
    }

    private val installerConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            installerService = IInstallerService.Stub.asInterface(binder)
            runOnUiThread {
                Toast.makeText(
                    this@MainActivity,
                    if (installerService != null)
                        "Installer service connected"
                    else
                        "Installer service unavailable",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            installerService = null
            installerServiceBound = false
        }
    }


    private val githubAuth by lazy { GitHubAuth() }
    private val githubApi by lazy { GitHubApi() }
    private val tokenStore by lazy { GitHubTokenStore(this) }

    private val currentApps = mutableListOf<StoreApp>()

    data class StoreApp(
        val name: String,
        val downloadUrl: String,
        val version: String,
        val icon: String = "",
        val packageName: String = "",
        val iconUrl: String = "",
        val owner: String = ""
    )

    data class PendingAppSubmission(
        val name: String,
        val downloadUrl: String,
        val version: String,
        val icon: android.graphics.drawable.Drawable,
        val packageName: String,
        val owner: String = ""
    )

    private var pendingAppSubmission: PendingAppSubmission? = null

    private enum class LinkStatus {
        VALID, MISSING, UNKNOWN
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildInterface()
        updateGitHubButton()
        refreshGitHubSessionIfNeeded()
        loadCachedCatalog()
        refreshCatalog()

        Shizuku.addRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == shizukuRequestCode) {
                updateShizukuStatus()
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    bindInstallerService()
                }

                Toast.makeText(
                    this,
                    if (grantResult == PackageManager.PERMISSION_GRANTED)
                        "Shizuku permission granted"
                    else
                        "Shizuku permission denied",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::ambientBackground.isInitialized) ambientBackground.startAnimation()
        if (::shizukuStatus.isInitialized) updateShizukuStatus()

        try {
            if (Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            ) {
                bindInstallerService()
            }
        } catch (_: Exception) {
        }
    }

    override fun onPause() {
        if (::ambientBackground.isInitialized) ambientBackground.stopAnimation()
        super.onPause()
    }

    override fun onDestroy() {
        if (installerServiceBound) {
            try {
                Shizuku.unbindUserService(
                    installerServiceArgs,
                    installerConnection,
                    true
                )
            } catch (_: Exception) {
            }
            installerServiceBound = false
            installerService = null
        }
        super.onDestroy()
    }

    private fun buildInterface() {
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        ambientBackground = AmbientBackgroundView(this)
        root.addView(
            ambientBackground,
            FrameLayout.LayoutParams(-1, -1)
        )

        val contentRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 28, 20, 16)
            setBackgroundColor(Color.TRANSPARENT)
        }

        root.addView(
            contentRoot,
            FrameLayout.LayoutParams(-1, -1)
        )

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "Goople Play"
            textSize = 28f
            setTextColor(Color.rgb(245, 245, 245))
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }

        addButton = TextView(this).apply {
            text = "+ Add App"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(12, 12, 12, 12)
            setOnClickListener { showAddAppDialog() }
        }

        connectButton = TextView(this).apply {
            text = "Connect GitHub"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(8, 12, 8, 12)
            setOnClickListener { connectGitHub() }
        }

        refreshButton = TextView(this).apply {
            text = "↻ Refresh"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(12, 12, 4, 12)
            setOnClickListener { refreshCatalog() }
        }

        val menuButton = TextView(this).apply {
            text = "⋮"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(16, 4, 4, 4)
            setOnClickListener {
                val popup = android.widget.PopupMenu(
                    android.view.ContextThemeWrapper(
                        this@MainActivity,
                        android.R.style.Theme_Material
                    ),
                    this
                )

                popup.menu.add(0, 1, 0, addButton.text)
                popup.menu.add(0, 2, 1, connectButton.text)
                popup.menu.add(0, 3, 2, setupGitHubAppButton.text)
                popup.menu.add(0, 4, 3, shizukuButton.text)
                popup.menu.add(0, 5, 4, refreshButton.text)

                popup.setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        1 -> addButton.performClick()
                        2 -> connectButton.performClick()
                        3 -> setupGitHubAppButton.performClick()
                        4 -> shizukuButton.performClick()
                        5 -> refreshButton.performClick()
                        else -> false
                    }
                }
                popup.show()
            }
        }

        header.addView(title)
        header.addView(menuButton)
        contentRoot.addView(header)

        setupGitHubAppButton = TextView(this).apply {
            text = "⚙ Set up GitHub App"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(12, 12, 12, 12)
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Set up GooplePlay")
                    .setMessage(
                        "GitHub will open. Choose your account and " +
                        "grant GooplePlay access to GooplePlay-Repository only. " +
                        "Then return to this app."
                    )
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Continue") { _, _ ->
                        val page = Uri.parse(
                            "https://github.com/apps/goopleplay/installations/new"
                        )
                        startActivity(
                            Intent(Intent.ACTION_VIEW, page)
                        )
                    }
                    .show()
            }
        }

        shizukuButton = TextView(this).apply {
            text = "Connect Shizuku"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(12, 12, 12, 12)
            setOnClickListener { connectShizuku() }
        }

        shizukuStatus = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.GRAY)
            setPadding(12, 0, 12, 12)
        }
        shizukuStatus.visibility = android.view.View.GONE
        contentRoot.addView(shizukuStatus)
        updateShizukuStatus()

        status = TextView(this).apply {
            text = "Connecting to catalog..."
            textSize = 13f
            setTextColor(Color.GRAY)
            setPadding(0, 8, 0, 16)
        }
        status.visibility = android.view.View.GONE
        contentRoot.addView(status)

        val searchInput = android.widget.EditText(this).apply {
            hint = "Search apps..."
            textSize = 15f
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(145, 145, 145))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.argb(115, 0, 0, 0))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.rgb(48, 48, 48))
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    renderApps(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        val searchParams = LinearLayout.LayoutParams(-1, -2)
        searchParams.setMargins(0, dp(8), 0, dp(12))
        contentRoot.addView(searchInput, searchParams)


        appScroll = ScrollView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isFillViewport = false
            setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
                if (scrollY > oldScrollY && scrollY + height >= getChildAt(0).height - dp(320)) {
                    appendNextAppPage()
                }
            }
        }
        appList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        appScroll.addView(appList)
        contentRoot.addView(appScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }




    private fun connectShizuku() {
        if (!Shizuku.pingBinder()) {
            updateShizukuStatus()
            Toast.makeText(this, "Start Shizuku first", Toast.LENGTH_LONG).show()
            return
        }

        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            updateShizukuStatus()
            bindInstallerService()
        } else {
            Shizuku.requestPermission(shizukuRequestCode)
        }
    }

    private fun bindInstallerService() {
        if (!Shizuku.pingBinder()) return

        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            return
        }

        if (installerServiceBound || installerService != null) return

        try {
            Shizuku.bindUserService(installerServiceArgs, installerConnection)
            installerServiceBound = true
            Toast.makeText(
                this,
                "Connecting installer service...",
                Toast.LENGTH_SHORT
            ).show()
        } catch (e: Exception) {
            installerServiceBound = false
            Toast.makeText(
                this,
                "Service connection failed: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun updateShizukuStatus() {
        val running = try {
            Shizuku.pingBinder()
        } catch (_: Exception) {
            false
        }

        val granted = running && try {
            Shizuku.checkSelfPermission() ==
                PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }

        shizukuStatus.text = when {
            !running -> "Shizuku: Not running"
            granted -> "Shizuku: Connected • Permission granted"
            else -> "Shizuku: Connected • Permission required"
        }

        shizukuButton.text = when {
            !running -> "Connect Shizuku"
            granted -> "Shizuku Connected"
            else -> "Grant Shizuku Permission"
        }
    }

    private fun refreshGitHubSessionIfNeeded() {
        val tokens = tokenStore.load() ?: return
        val accessToken = tokens.optString("access_token")
        val refreshToken = tokens.optString("refresh_token")

        if (accessToken.isEmpty() || refreshToken.isEmpty()) return

        val savedAt = tokens.optLong("saved_at", 0L)
        val expiresIn = tokens.optLong("expires_in", 0L)

        val needsRefresh =
            savedAt <= 0L ||
            (expiresIn > 0L &&
                System.currentTimeMillis() >=
                savedAt + (expiresIn - 300L).coerceAtLeast(0L) * 1000L)

        if (!needsRefresh) return

        githubAuth.refresh(
            refreshToken,
            onSuccess = { refreshedTokens ->
                refreshedTokens.put("saved_at", System.currentTimeMillis())
                tokenStore.save(refreshedTokens)
                updateGitHubButton()
                Toast.makeText(
                    this,
                    "GitHub session renewed.",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onError = { message ->
                Toast.makeText(
                    this,
                    "GitHub session renewal failed: $message",
                    Toast.LENGTH_LONG
                ).show()
            }
        )
    }

    private fun updateGitHubButton() {
        val connected = !tokenStore.load()
            ?.optString("access_token").isNullOrEmpty()

        connectButton.text =
            if (connected) "GitHub ✓" else "Connect GitHub"
    }

    private fun connectGitHub() {
        val storedToken = tokenStore.load()?.optString("access_token").orEmpty()

        if (storedToken.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("GitHub connected")
                .setMessage("Your GitHub account is connected.")
                .setNegativeButton("Disconnect") { _, _ ->
                    tokenStore.clear()
                    updateGitHubButton()
                    Toast.makeText(
                        this,
                        "GitHub disconnected.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .setNeutralButton("Close", null)
                .show()
            return
        }

        connectButton.isEnabled = false
        connectButton.text = "Connecting..."

        githubAuth.start(
            onVerification = { verification ->
                AlertDialog.Builder(this)
                    .setTitle("Connect GitHub")
                    .setMessage(
                        "Open the official GitHub verification page:\n\n" +
                        verification.verificationUrl +
                        "\n\nEnter this code:\n" +
                        verification.userCode +
                        "\n\nThe code expires in " +
                        verification.expiresIn + " seconds."
                    )
                    .setPositiveButton("Open GitHub") { _, _ ->
                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(verification.verificationUrl)
                            )
                        )
                    }
                    .setNeutralButton("Copy code + Open GitHub") { _, _ ->
                        val clipboard =
                            getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText(
                                "GitHub verification code",
                                verification.userCode
                            )
                        )

                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(verification.verificationUrl)
                            )
                        )

                        Toast.makeText(
                            this,
                            "Code copied. Paste it on GitHub.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    .setNegativeButton("Close", null)
                    .show()
            },
            onSuccess = { tokens ->
                tokens.put("saved_at", System.currentTimeMillis())
                tokenStore.save(tokens)
                connectButton.isEnabled = true
                updateGitHubButton()

                Toast.makeText(
                    this,
                    "GitHub connected successfully.",
                    Toast.LENGTH_LONG
                ).show()

                verifyGitHubAccount(tokens.optString("access_token"))
            },
            onError = { message ->
                connectButton.isEnabled = true
                updateGitHubButton()

                AlertDialog.Builder(this)
                    .setTitle("GitHub connection failed")
                    .setMessage(message)
                    .setPositiveButton("OK", null)
                    .show()
            }
        )
    }

    private fun verifyGitHubAccount(token: String) {
        status.text = "Checking GitHub account..."

        Thread {
            try {
                val user = githubApi.getAuthenticatedUser(token)
                val username = user.optString("login", "Unknown")
                val profile = user.optString("html_url", "")

                runOnUiThread {
                    status.text = "GitHub account verified: @$username"

                    AlertDialog.Builder(this)
                        .setTitle("GitHub account verified")
                        .setMessage(
                            "Signed in as: @$username\n\n" +
                            "Account ID: ${user.optLong("id")}\n" +
                            profile
                        )
                        .setPositiveButton("OK", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "GitHub account verification failed"

                    AlertDialog.Builder(this)
                        .setTitle("GitHub API error")
                        .setMessage(e.message ?: "Connection error.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }.start()
    }

    private fun showAddAppDialog() {
        if (tokenStore.load()?.optString("access_token").isNullOrEmpty()) {
            Toast.makeText(
                this,
                "Connect your GitHub account before adding an app.",
                Toast.LENGTH_LONG
            ).show()
            connectGitHub()
            return
        }

        val urlInput = EditText(this).apply {
            hint = "https://github.com/.../app.apk"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(urlInput, LinearLayout.LayoutParams(-1, -2))
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Add application")
            .setMessage("Enter the direct GitHub APK download URL:")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val value = urlInput.text.toString().trim()

                    val valid = try {
                        val parsed = URL(value)
                        parsed.protocol == "https" &&
                            isGitHubUrl(value) &&
                            parsed.path.lowercase().endsWith(".apk")
                    } catch (_: Exception) {
                        false
                    }

                    if (!valid) {
                        urlInput.error =
                            "Enter a direct GitHub APK download URL"
                        return@setOnClickListener
                    }

                    dialog.dismiss()

                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("External APK warning")
                        .setMessage(
                            "This APK comes from an external GitHub source. " +
                            "GooplePlay checks the APK format and metadata, " +
                            "but does not independently verify that the app is safe.\n\n" +
                            "This download is outside F-Droid and has not passed F-Droid's checks. " +
                            "Continue only if you trust the developer and the source. " +
                            "The APK will be downloaded for review; it will not be installed here."
                        )
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Download for review") { _, _ ->
                            downloadAndInspectApk(value)
                        }
                        .show()
                }
        }

        dialog.show()
    }

    private fun downloadAndInspectApk(downloadUrl: String) {
        status.text = "Downloading APK for inspection..."

        Thread {
            val apkFile = File(
                cacheDir,
                "goople_preview_${System.currentTimeMillis()}.apk"
            )

            try {
                val connection =
                    (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 20000
                        readTimeout = 30000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "GooplePlay-Android")
                        setRequestProperty("Accept-Encoding", "identity")
                    }

                try {
                    val code = connection.responseCode

                    if (code !in 200..299) {
                        throw Exception("Download failed: HTTP $code")
                    }

                    if (
                        !connection.url.protocol.equals("https", ignoreCase = true) ||
                        !isGitHubUrl(connection.url.toString())
                    ) {
                        throw Exception("Download redirected outside trusted HTTPS GitHub hosting")
                    }

                    val maxBytes = 200L * 1024L * 1024L
                    val expected = connection.contentLengthLong

                    if (expected > maxBytes) {
                        throw Exception("APK is larger than 200 MB")
                    }

                    var downloaded = 0L
                    var lastPercent = -1

                    connection.inputStream.use { input ->
                        FileOutputStream(apkFile).use { output ->
                            val buffer = ByteArray(16 * 1024)

                            while (true) {
                                val count = input.read(buffer)
                                if (count == -1) break

                                downloaded += count

                                if (downloaded > maxBytes) {
                                    throw Exception("APK is larger than 200 MB")
                                }

                                output.write(buffer, 0, count)

                                if (expected > 0) {
                                    val percent =
                                        (downloaded * 100 / expected).toInt()

                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        runOnUiThread {
                                            status.text =
                                                "Downloading APK... $percent%"
                                        }
                                    }
                                } else {
                                    runOnUiThread {
                                        status.text =
                                            "Downloaded ${downloaded / 1024} KB..."
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (!apkFile.isFile || apkFile.length() == 0L) {
                    throw Exception("Downloaded file is empty")
                }

                runOnUiThread {
                    status.text = "Reading APK information..."
                }

                val packageInfo = packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_META_DATA
                ) ?: throw Exception("This file is not a readable Android APK")

                val packageName = packageInfo.packageName

                val appInfo = packageInfo.applicationInfo
                    ?: throw Exception("APK application information is missing")

                appInfo.sourceDir = apkFile.absolutePath
                appInfo.publicSourceDir = apkFile.absolutePath

                val appName = packageManager
                    .getApplicationLabel(appInfo)
                    .toString()
                    .ifBlank { packageInfo.packageName }

                val appVersion = packageInfo.versionName
                    ?: packageInfo.longVersionCode.toString()

                val appIcon = appInfo.loadIcon(packageManager)

                apkFile.delete()

                runOnUiThread {
                    status.text = "APK metadata extracted successfully"
                    showExtractedPreview(appName, appVersion, packageName, appIcon, downloadUrl)
                }

            } catch (e: Exception) {
                apkFile.delete()

                runOnUiThread {
                    status.text = "APK inspection failed"
                    AlertDialog.Builder(this)
                        .setTitle("Cannot inspect APK")
                        .setMessage(e.message ?: "Unknown error")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }.start()
    }

    private fun showExtractedPreview(
        appName: String,
        appVersion: String,
        packageName: String,
        appIcon: android.graphics.drawable.Drawable,
        downloadUrl: String
    ) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 20, 24, 12)
        }

        val iconView = ImageView(this).apply {
            setImageDrawable(appIcon)
            layoutParams = LinearLayout.LayoutParams(112, 112)
        }

        val nameLabel = TextView(this).apply {
            text = "Application name"
            textSize = 14f
            setTextColor(Color.GRAY)
            setPadding(0, 16, 0, 4)
        }

        val nameInput = EditText(this).apply {
            setText(appName)
            textSize = 17f
            setSingleLine(true)
            hint = "Enter application name"
            selectAll()
        }

        val versionView = TextView(this).apply {
            text = "Version: $appVersion"
            textSize = 16f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 0)
        }

        val iconNote = TextView(this).apply {
            text = "App icon is fixed and extracted from the APK."
            textSize = 12f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 0)
        }

        content.addView(iconView)
        content.addView(nameLabel)
        content.addView(nameInput)
        content.addView(versionView)
        content.addView(iconNote)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Application detected")
            .setView(content)
            .setMessage("You can change the store name. The original APK remains unchanged.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val editedName = nameInput.text.toString().trim()

                if (editedName.isBlank()) {
                    nameInput.error = "Application name cannot be empty"
                    return@setOnClickListener
                }

                pendingAppSubmission = PendingAppSubmission(
                    name = editedName,
                    downloadUrl = downloadUrl,
                    version = appVersion,
                    icon = appIcon,
                    packageName = packageName
                )

                dialog.dismiss()

                startForkForPendingSubmission()
            }
        }

        dialog.show()
    }

    private fun startForkForPendingSubmission() {
        val submission = pendingAppSubmission ?: return
        val token = tokenStore.load()?.optString("access_token").orEmpty()

        if (token.isBlank()) {
            Toast.makeText(this, "Connect GitHub first.", Toast.LENGTH_LONG).show()
            return
        }

        addButton.isEnabled = false
        status.text = "Preparing your GitHub repository..."

        Thread {
            try {
                val user = githubApi.getAuthenticatedUser(token)
                val username = user.optString("login")

                if (username.isBlank()) {
                    throw Exception("Could not identify your GitHub account.")
                }

                val ownedSubmission = submission.copy(owner = username)
                validateSubmissionAgainstCatalog(ownedSubmission, token)

                val fork = githubApi.getOrCreateFork(
                    "yonukitube",
                    "GooplePlay-Repository",
                    token
                )

                val forkOwner = fork.optJSONObject("owner")
                    ?.optString("login")
                    .orEmpty()
                    .ifBlank { username }

                val readyFork = githubApi.waitForForkReady(
                    forkOwner,
                    "GooplePlay-Repository",
                    token,
                    "yonukitube/GooplePlay-Repository"
                )

                val forkUrl = readyFork.optString(
                    "html_url",
                    "https://github.com/$forkOwner/GooplePlay-Repository"
                )

                runOnUiThread {
                    addButton.isEnabled = true
                    status.text = "Fork ready: @$forkOwner"

                    AlertDialog.Builder(this)
                        .setTitle("GitHub Fork ready")
                        .setMessage(
                            "Account: @$username\n\n" +
                            "Repository: $forkUrl\n\n" +
                            "Application: ${ownedSubmission.name}\n" +
                            "Version: ${ownedSubmission.version}\n\n" +
                            "The application has not been uploaded yet."
                        )
                        .setPositiveButton("Review & create Pull Request") { _, _ ->
                            createPullRequestForPendingSubmission(
                                forkOwner, token, ownedSubmission
                            )
                        }
                        .setNegativeButton("Later", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    addButton.isEnabled = true
                    status.text = "Fork creation failed"

                    AlertDialog.Builder(this)
                        .setTitle("GitHub Fork error")
                        .setMessage(e.message ?: "Unknown error")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }.start()
    }



    private fun createPullRequestForPendingSubmission(
        forkOwner: String,
        token: String,
        submission: PendingAppSubmission
    ) {
        addButton.isEnabled = false
        status.text = "Preparing application submission..."

        Thread {
            var failedStage = "Starting submission"
            try {
                val repo = "GooplePlay-Repository"
                failedStage = "Reading original repository settings"
                val sourceDefaultBranch = githubApi
                    .getRepository("yonukitube", repo, token)
                    .optString("default_branch")
                    .ifBlank { "main" }
                failedStage = "Checking your Fork"
                githubApi.getRepository(forkOwner, repo, token)

                val branch = "goopleplay-add-" +
                    System.currentTimeMillis().toString()

                failedStage = "Reading latest original repository commit"
                val sourceBranchInfo = githubApi.getBranch(
                    "yonukitube", repo, sourceDefaultBranch, token
                )
                val sourceCommitSha = sourceBranchInfo
                    .getJSONObject("object")
                    .getString("sha")

                failedStage = "Creating branch from original repository"
                githubApi.createBranchAtSha(
                    forkOwner, repo, branch, sourceCommitSha, token
                )

                val iconName = submission.name.lowercase()
                    .replace(Regex("[^a-z0-9]+"), "-")
                    .trim('-')
                    .ifBlank { "application" }
                val safeVersion = submission.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val iconPath = "icons/$iconName ($safeVersion).PNG"

                // Remove the previous metadata PNG for this package in the same PR branch.
                val oldEntries = githubApi.getDirectory(
                    forkOwner, repo, "icons", branch, token
                )
                for (entryIndex in 0 until oldEntries.length()) {
                    val entry = oldEntries.optJSONObject(entryIndex) ?: continue
                    if (entry.optString("type") != "file") continue
                    val oldPath = entry.optString("path")
                    val oldUrl = entry.optString("download_url")
                    if (!oldPath.endsWith(".png", true) || oldUrl.isBlank()) continue
                    val oldMetadata = try {
                        downloadPngBytes(oldUrl)?.let { IconMetadataCodec.decodePng(it) }
                    } catch (_: Exception) { null } ?: continue
                    if (oldMetadata.packageName == submission.packageName &&
                        (oldMetadata.owner.isBlank() ||
                            oldMetadata.owner.equals(submission.owner, ignoreCase = true))) {
                        githubApi.deleteFile(
                            forkOwner, repo, oldPath,
                            "Replace ${submission.name} metadata with ${submission.version}",
                            entry.optString("sha"), branch, token
                        )
                    }
                }

                val drawable = submission.icon
                val width = drawable.intrinsicWidth.coerceIn(1, 512)
                val height = drawable.intrinsicHeight.coerceIn(1, 512)
                val bitmap = android.graphics.Bitmap.createBitmap(
                    width,
                    height,
                    android.graphics.Bitmap.Config.ARGB_8888
                )

                val pngBytes = try {
                    val canvas = android.graphics.Canvas(bitmap)
                    drawable.setBounds(0, 0, width, height)
                    drawable.draw(canvas)

                    val output = java.io.ByteArrayOutputStream()
                    if (!bitmap.compress(
                        android.graphics.Bitmap.CompressFormat.PNG,
                        100,
                        output
                    )) {
                        throw Exception("Could not encode application icon.")
                    }
                    output.toByteArray()
                } finally {
                    bitmap.recycle()
                }

                failedStage = "Embedding application metadata into PNG"
                val metadataPng = IconMetadataCodec.encodePng(
                    pngBytes,
                    IconMetadataCodec.Metadata(
                        submission.name,
                        submission.downloadUrl,
                        submission.version,
                        submission.packageName,
                        submission.owner
                    )
                )

                val iconBase64 = android.util.Base64.encodeToString(
                    metadataPng,
                    android.util.Base64.NO_WRAP
                )

                failedStage = "Uploading metadata PNG"
                githubApi.putFile(
                    forkOwner,
                    repo,
                    iconPath,
                    "Add ${submission.name} metadata PNG",
                    iconBase64,
                    null,
                    branch,
                    token
                )

                failedStage = "Creating Pull Request in original repository"
                val pr = githubApi.createPullRequest(
                    "Add ${submission.name} ${submission.version}",
                    "Add ${submission.name} as a metadata PNG.\\n\\n" +
                        "Version: ${submission.version}\\n" +
                        "Download URL: ${submission.downloadUrl}\\n" +
                        "Metadata PNG: $iconPath\\n\\n" +
                        "The application details are embedded inside the PNG image.",
                    "$forkOwner:$branch",
                    sourceDefaultBranch,
                    token
                )

                val prUrl = pr.optString("html_url")

                runOnUiThread {
                    addButton.isEnabled = true
                    status.text = "Pull Request created"
                    AlertDialog.Builder(this)
                        .setTitle("Pull Request created!")
                        .setMessage(
                            "Application: ${submission.name}\n" +
                            "Version: ${submission.version}\n\n" +
                            "Your submission is ready for review.\n\n$prUrl"
                        )
                        .setPositiveButton("Open Pull Request") { _, _ ->
                            if (prUrl.isNotBlank()) {
                                startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(prUrl))
                                )
                            }
                        }
                        .setNegativeButton("Close", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    addButton.isEnabled = true
                    status.text = "Pull Request preparation failed"
                    AlertDialog.Builder(this)
                        .setTitle("Submission error")
                        .setMessage("Failed stage: $failedStage\n\n${e.message ?: "Unknown error"}")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }.start()
    }

    private fun compareVersions(left: String, right: String): Int {
        fun parts(value: String): List<Long> = value.trim().removePrefix("v")
            .split(Regex("[.+-]"))
            .map { it.toLongOrNull() ?: 0L }
        val a = parts(left)
        val b = parts(right)
        for (i in 0 until maxOf(a.size, b.size)) {
            val diff = (a.getOrElse(i) { 0L }).compareTo(b.getOrElse(i) { 0L })
            if (diff != 0) return diff
        }
        return 0
    }

    private fun validateSubmissionAgainstCatalog(
        submission: PendingAppSubmission, token: String
    ) {
        val existingApps = loadMetadataApps().filter {
            it.packageName.isNotBlank() &&
                it.packageName == submission.packageName
        }
        if (existingApps.isEmpty()) return

        val existing = existingApps.maxWithOrNull { a, b ->
            compareVersions(a.version, b.version)
        } ?: return

        if (!existing.name.equals(submission.name, ignoreCase = true)) {
            throw Exception("This package already exists under a different application name.")
        }
        if (existing.owner.isBlank()) {
            // Legacy catalog entries predate owner metadata. For a one-time migration,
            // require the signed-in account to have push access to the APK's source repo.
            val source = URL(existing.downloadUrl)
            val parts = source.path.trim('/').split('/')
            if (source.host.equals("github.com", true) && parts.size >= 2) {
                val sourceRepo = githubApi.getRepository(parts[0], parts[1], token)
                val canPush = sourceRepo.optJSONObject("permissions")?.optBoolean("push") == true
                if (!canPush) {
                    throw Exception("This older app has no recorded publisher. GitHub could not verify that @${submission.owner} can publish updates to its source repository.")
                }
            } else {
                throw Exception("This older app has no recorded publisher, so its ownership cannot be verified automatically.")
            }
        } else if (!existing.owner.equals(submission.owner, ignoreCase = true)) {
            throw Exception("Update rejected: this application belongs to GitHub account @${existing.owner}, not @${submission.owner}.")
        }
        if (compareVersions(submission.version, existing.version) <= 0) {
            throw Exception("Version ${submission.version} is not newer than the catalog version ${existing.version}.")
        }
    }

    private fun refreshCatalog() {
        status.text = "Connecting to GitHub..."
        refreshButton.isEnabled = false

        Thread {
            try {
                val apps = loadMetadataApps()
                    .groupBy { it.packageName.ifBlank { it.downloadUrl } }
                    .values
                    .map { versions -> versions.maxWithOrNull { a, b -> compareVersions(a.version, b.version) }!! }

                if (apps.isEmpty()) {
                    throw Exception("No valid PNG metadata entries found")
                }

                saveCachedCatalog(apps)

                runOnUiThread {
                    displayApps(apps)
                    status.text = "GitHub updated • ${apps.size} apps (PNG metadata)"
                    refreshButton.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "GitHub update failed • Showing saved catalog"
                    refreshButton.isEnabled = true
                }
            }
        }.start()
    }

    private fun loadMetadataApps(): List<StoreApp> {
        val entries = githubApi.getDirectory(
            "yonukitube",
            "GooplePlay-Repository",
            "icons",
            "main",
            ""
        )

        val result = mutableListOf<StoreApp>()

        for (i in 0 until entries.length()) {
            val item = entries.optJSONObject(i) ?: continue
            if (item.optString("type") != "file") continue

            val filename = item.optString("name")
            if (!filename.endsWith(".png", ignoreCase = true)) continue

            val iconUrl = item.optString("download_url")
            if (!iconUrl.startsWith("https://") || !isGitHubUrl(iconUrl)) continue

            val metadata = try {
                downloadPngBytes(iconUrl)?.let {
                    IconMetadataCodec.decodePng(it)
                }
            } catch (_: Exception) {
                null
            } ?: IconMetadataCodec.decode(filename) ?: continue

            if (
                !metadata.downloadUrl.startsWith("https://") ||
                !isGitHubUrl(metadata.downloadUrl)
            ) continue

            result.add(
                StoreApp(
                    name = metadata.name,
                    downloadUrl = metadata.downloadUrl,
                    version = metadata.version,
                    icon = "icons/$filename",
                    packageName = metadata.packageName,
                    iconUrl = iconUrl,
                    owner = metadata.owner
                )
            )
        }

        return result
    }

    private fun downloadPngBytes(value: String): ByteArray? {
        if (!value.startsWith("https://") || !isGitHubUrl(value)) return null

        var connection: HttpURLConnection? = null

        try {
            connection = (URL(value).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 15000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "image/png")
                setRequestProperty("User-Agent", "GooplePlay-Android")
            }

            val response = connection.responseCode

            if (
                !connection.url.toString().startsWith("https://") ||
                !isGitHubUrl(connection.url.toString())
            ) {
                return null
            }

            if (response != HttpURLConnection.HTTP_OK) return null

            val maxBytes = 10 * 1024 * 1024

            connection.inputStream.use { input ->
                java.io.ByteArrayOutputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0
                    var count: Int

                    while (input.read(buffer).also { count = it } != -1) {
                        if (count > maxBytes - total) {
                            throw java.io.IOException("PNG exceeds 10 MB limit")
                        }

                        output.write(buffer, 0, count)
                        total += count
                    }

                    return output.toByteArray()
                }
            }
        } finally {
            connection?.disconnect()
        }
    }

    private fun loadCachedCatalog() {
        val cached = preferences.getString("catalog_json", null) ?: return

        try {
            displayApps(parseCatalog(cached))
            status.text = "Showing saved catalog • ${currentApps.size} apps"
        } catch (_: Exception) {
            status.text = "Saved catalog is invalid"
        }
    }

    private fun isGitHubUrl(value: String): Boolean {
        return try {
            val host = URL(value).host.lowercase()
            host == "github.com" ||
                host == "raw.githubusercontent.com" ||
                host == "objects.githubusercontent.com" ||
                host == "githubusercontent.com" ||
                host.endsWith(".githubusercontent.com")
        } catch (_: Exception) {
            false
        }
    }

    private fun parseCatalog(jsonText: String): List<StoreApp> {
        val json = JSONObject(jsonText)
        val array = json.getJSONArray("apps")
        val result = mutableListOf<StoreApp>()

        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)

            val name = item.optString("name")
            val downloadUrl = item.optString("download_url")
            val version = item.optString("version")
        val packageName = item.optString("package_name")
            val icon = item.optString("icon")
            val iconUrl = item.optString("icon_url")
            val owner = item.optString("owner")

            if (
                name.isNotBlank() &&
                version.isNotBlank() &&
                downloadUrl.startsWith("https://") &&
                isGitHubUrl(downloadUrl)
            ) {
                result.add(
                    StoreApp(name, downloadUrl, version, icon, packageName, iconUrl, owner)
                )
            }
        }

        return result
    }

    private fun checkDownloadLink(downloadUrl: String): LinkStatus {
        // First attempt: HEAD request. It does not download the APK body.
        try {
            val head = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 10000
                readTimeout = 10000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "GooplePlay-Android")
            }

            val code = head.responseCode
            head.disconnect()

            if (code == 404 || code == 410) {
                return LinkStatus.MISSING
            }

            if (code in 200..299) {
                return LinkStatus.VALID
            }
        } catch (_: Exception) {
            // Try the Range request below.
        }

        // Fallback: request only the first byte, without reading the response body.
        return try {
            val get = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "GooplePlay-Android")
                setRequestProperty("Range", "bytes=0-0")
                setRequestProperty("Accept-Encoding", "identity")
            }

            val code = get.responseCode
            get.disconnect()

            when {
                code == 404 || code == 410 -> LinkStatus.MISSING
                code in 200..299 -> LinkStatus.VALID
                else -> LinkStatus.UNKNOWN
            }
        } catch (_: Exception) {
            LinkStatus.UNKNOWN
        }
    }

    private fun onAppClicked(app: StoreApp) {
        status.text = "Checking ${app.name} download link..."

        Thread {
            val result = checkDownloadLink(app.downloadUrl)

            runOnUiThread {
                when (result) {
                    LinkStatus.VALID -> {
                        status.text = "Download link verified"
                        openDetailsAfterInstallCheck(app)
                    }

                    LinkStatus.MISSING -> {
                        removeAppFromList(app)
                        status.text = "${app.name} removed: download link no longer exists"
                    }

                    LinkStatus.UNKNOWN -> {
                        status.text = "Could not verify link • App was kept"
                        Toast.makeText(
                            this,
                            "Temporary connection or server error. App was not deleted.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }.start()
    }


    private fun openDetailsAfterInstallCheck(app: StoreApp) {
        val packageName = app.packageName.trim()

        // Legacy catalog entries need package identification first.
        if (packageName.isBlank() || installerService == null) {
            showAppDetails(app)
            return
        }

        status.text = "Checking whether ${app.name} is installed..."
        Thread {
            val result = try {
                installerService?.checkInstalled(packageName) ?: "NOT_INSTALLED"
            } catch (_: Exception) {
                "NOT_INSTALLED"
            }

            runOnUiThread {
                verifiedInstallStates[app.downloadUrl] = result
                showAppDetails(app)
            }
        }.start()
    }

    private fun fetchReleaseDescription(downloadUrl: String): String {
        val match = Regex("https://github\\.com/([^/]+)/([^/]+)/releases/download/([^/]+)/[^/?#]+", RegexOption.IGNORE_CASE)
            .find(downloadUrl) ?: return "No release description is available for this APK link."
        val owner = match.groupValues[1]
        val repo = match.groupValues[2]
        val tag = java.net.URLEncoder.encode(match.groupValues[3], "UTF-8")
        return try {
            val connection = (URL("https://api.github.com/repos/$owner/$repo/releases/tags/$tag")
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 12000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "GooplePlay-Android")
            }
            try {
                if (connection.responseCode !in 200..299) return "The developer has not provided a readable release description."
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                json.optString("body").trim().ifBlank { "The developer has not added a description to this release." }
            } finally { connection.disconnect() }
        } catch (_: Exception) {
            "Could not load the description. Check your internet connection and try again."
        }
    }

    private fun styleDetailsButton(button: TextView) {
        button.setTextColor(Color.WHITE)
        button.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.rgb(35, 105, 235))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.rgb(75, 140, 255))
        }
        button.isClickable = true
        button.isFocusable = true
    }

    private fun showAppDetails(app: StoreApp) {
        val pageRoot = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        (ambientBackground.parent as? android.view.ViewGroup)?.removeView(ambientBackground)
        pageRoot.addView(
            ambientBackground,
            FrameLayout.LayoutParams(-1, -1)
        )

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 24, 20, 20)
            setBackgroundColor(Color.TRANSPARENT)
        }

        val back = TextView(this).apply {
            text = "‹ Back"
            textSize = 17f
            setTextColor(Color.WHITE)
            setPadding(8, 12, 20, 12)
            setOnClickListener {
                (ambientBackground.parent as? android.view.ViewGroup)?.removeView(ambientBackground)
                root.addView(
                    ambientBackground,
                    0,
                    FrameLayout.LayoutParams(-1, -1)
                )
                setContentView(root)
            }
        }
        page.addView(back)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(16, 48, 16, 24)
        }

        val iconFrame = FrameLayout(this)
        val icon = ImageView(this).apply {
            setImageResource(android.R.drawable.sym_def_app_icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        iconFrame.addView(
            icon,
            FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER)
        )

        val progress = CircularDownloadProgressView(this).apply {
            visibility = android.view.View.GONE
        }
        iconFrame.addView(
            progress,
            FrameLayout.LayoutParams(dp(176), dp(176), Gravity.CENTER)
        )

        content.addView(iconFrame, LinearLayout.LayoutParams(dp(176), dp(176)))
        loadCatalogIcon(app, icon)

        val name = TextView(this).apply {
            text = app.name
            textSize = 23f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 8)
        }
        content.addView(name)

        val version = TextView(this).apply {
            text = "Version ${app.version}"
            textSize = 16f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }
        content.addView(version)

        val descriptionTitle = TextView(this).apply {
            text = "Description"
            textSize = 18f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.START
            setPadding(0, dp(18), 0, dp(8))
        }
        content.addView(descriptionTitle)

        val descriptionText = TextView(this).apply {
            text = "Loading description..."
            textSize = 14f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.START
            setPadding(0, 0, 0, dp(18))
            setTextIsSelectable(true)
        }
        content.addView(descriptionText)
        Thread {
            val description = fetchReleaseDescription(app.downloadUrl)
            runOnUiThread {
                if (!isFinishing) descriptionText.text = description
            }
        }.start()

        val installStatus = TextView(this).apply {
            text = "Checking installation..."
            textSize = 14f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 16)
        }
        content.addView(installStatus)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = android.view.View.GONE
        }

        lateinit var install: TextView
        install = TextView(this).apply {
            text = "Install"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(24, 14, 24, 14)
            styleDetailsButton(this)
            isClickable = true
            isFocusable = true

            setOnClickListener {
                activeInstallCancel?.let { cancel ->
                    cancel()
                    return@setOnClickListener
                }

                if (!Shizuku.pingBinder() ||
                    Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
                ) {
                    Toast.makeText(
                        this@MainActivity,
                        "Shizuku permission is required",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                if (installerService == null) {
                    bindInstallerService()
                    Toast.makeText(
                        this@MainActivity,
                        "Waiting for installer service. Try again when connected.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Install ${app.name}?")
                    .setMessage(
                        "GooplePlay will download this external APK and install it using Shizuku. " +
                        "GooplePlay does not independently verify the APK's safety or the developer's identity. " +
                        "This download is outside F-Droid and has not passed F-Droid's checks. " +
                        "Continue only if you trust the app and its source."
                    )
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Download & Install") { _, _ ->
                        startAppInstallation(
                            app, progress, install, actions, installStatus
                        )
                    }
                    .show()
            }
        }

        content.addView(install, LinearLayout.LayoutParams(-1, -2))
        content.addView(actions, LinearLayout.LayoutParams(-1, -2))
        val detailsScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        page.addView(detailsScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        pageRoot.addView(page, FrameLayout.LayoutParams(-1, -1))
        setContentView(pageRoot)

        refreshAppInstallState(app, install, actions, installStatus)
    }

    private fun refreshAppInstallState(
        app: StoreApp,
        installButton: TextView,
        actions: LinearLayout,
        status: TextView
    ) {
        val packageName = app.packageName.trim()

        if (packageName.isBlank()) {
            repairMissingPackageName(app, installButton, actions, status)
            return
        }

        checkPackageInstallState(app, packageName, installButton, actions, status)
    }

    private fun checkPackageInstallState(
        app: StoreApp,
        packageName: String,
        installButton: TextView,
        actions: LinearLayout,
        status: TextView
    ) {
        val cachedResult = verifiedInstallStates.remove(app.downloadUrl)
        if (cachedResult != null) {
            if (cachedResult.startsWith("INSTALLED:")) {
                status.tag = cachedResult
                installButton.visibility = android.view.View.GONE
                showInstalledActions(app, packageName, installButton, actions, status)
            } else {
                actions.removeAllViews()
                actions.visibility = android.view.View.GONE
                installButton.visibility = android.view.View.VISIBLE
                installButton.isEnabled = true
                status.text = "Not installed"
            }
            return
        }

        if (installerService == null) {
            if (Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            ) {
                bindInstallerService()
            }
            installButton.visibility = android.view.View.VISIBLE
            actions.visibility = android.view.View.GONE
            status.text = "Waiting for Shizuku..."
            return
        }

        status.text = "Checking installation..."

        Thread {
            val result = try {
                installerService?.checkInstalled(packageName) ?: "NOT_INSTALLED"
            } catch (_: Exception) {
                "NOT_INSTALLED"
            }

            runOnUiThread {
                if (result.startsWith("INSTALLED:")) {
                    status.tag = result
                    installButton.visibility = android.view.View.GONE
                    showInstalledActions(app, packageName, installButton, actions, status)
                } else {
                    actions.removeAllViews()
                    actions.visibility = android.view.View.GONE
                    installButton.visibility = android.view.View.VISIBLE
                    installButton.isEnabled = true
                    status.text = "Not installed"
                }
            }
        }.start()
    }

    private fun repairMissingPackageName(
        app: StoreApp,
        installButton: TextView,
        actions: LinearLayout,
        status: TextView
    ) {
        installButton.isEnabled = false
        status.text = "Identifying application package..."

        Thread {
            var apkFile: File? = null

            try {
                val connection = (URL(app.downloadUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 20000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "GooplePlay-Android")
                    setRequestProperty("Accept-Encoding", "identity")
                }

                apkFile = File(cacheDir, "goople_repair_${System.currentTimeMillis()}.apk")

                try {
                    if (!app.downloadUrl.startsWith("https://") ||
                        !isGitHubUrl(app.downloadUrl)
                    ) {
                        throw Exception("APK URL is not trusted.")
                    }

                    val code = connection.responseCode
                    if (code !in 200..299) {
                        throw Exception("APK download failed: HTTP $code")
                    }

                    if (connection.url.protocol != "https" ||
                        !isGitHubUrl(connection.url.toString())
                    ) {
                        throw Exception("Download redirected outside trusted GitHub hosting.")
                    }

                    val maxBytes = 200L * 1024L * 1024L
                    if (connection.contentLengthLong > maxBytes) {
                        throw Exception("APK exceeds 200 MB.")
                    }

                    val totalBytes = connection.contentLengthLong


                    var downloaded = 0L
                    connection.inputStream.use { input ->
                        FileOutputStream(apkFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                downloaded += count
                                if (downloaded > maxBytes) {
                                    throw Exception("APK exceeds 200 MB.")
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (!apkFile.isFile || apkFile.length() <= 0L) {
                    throw Exception("Downloaded APK is empty.")
                }

                val info = packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_META_DATA
                ) ?: throw Exception("Downloaded file is not a valid APK.")

                val packageName = info.packageName.trim()
                if (packageName.isBlank()) {
                    throw Exception("Could not extract package name.")
                }

                val updatedApp = app.copy(packageName = packageName)

                val index = currentApps.indexOfFirst {
                    it.downloadUrl == app.downloadUrl
                }
                if (index >= 0) {
                    currentApps[index] = updatedApp
                    saveCachedCatalog()
                }

                runOnUiThread {
                    installButton.isEnabled = true
                    Toast.makeText(
                        this@MainActivity,
                        "Package identified and saved locally.",
                        Toast.LENGTH_LONG
                    ).show()

                checkPackageInstallState(
                        updatedApp,
                        packageName,
                        installButton,
                        actions,
                        status
                    )
                }
            } catch (e: Exception) {
                runOnUiThread {
                    installButton.isEnabled = true
                    installButton.visibility = android.view.View.VISIBLE
                    actions.visibility = android.view.View.GONE
                    status.text = "Package identification failed"

                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Could not identify application")
                        .setMessage(e.message ?: "Unknown error")
                        .setPositiveButton("OK", null)
                        .show()
                }
            } finally {
                apkFile?.delete()
            }
        }.start()
    }

    private fun showInstalledActions(
        app: StoreApp,
        packageName: String,
        installButton: TextView,
        actions: LinearLayout,
        status: TextView
    ) {
        val installedVersion = Regex("VERSION_NAME:([^\\s]+)")
            .find(status.tag?.toString().orEmpty())?.groupValues?.getOrNull(1)
        val updateAvailable = installedVersion != null &&
            compareVersions(app.version, installedVersion) > 0
        actions.removeAllViews()
        if (updateAvailable) {
            installButton.text = "Update"
            installButton.visibility = android.view.View.VISIBLE
            installButton.isEnabled = true
            actions.visibility = android.view.View.GONE
            status.text = "Update available • Installed $installedVersion"
            return
        }
        installButton.visibility = android.view.View.GONE

        val openButton = TextView(this).apply {
            text = "Open"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(20, 14, 20, 14)
            styleDetailsButton(this)
            setOnClickListener {
                Thread {
                    val result = try {
                        installerService?.openApp(packageName) ?: "FAILED: Service disconnected"
                    } catch (e: Exception) {
                        "FAILED: ${e.message}"
                    }
                    runOnUiThread {
                        if (!result.startsWith("SUCCESS:")) {
                            Toast.makeText(
                                this@MainActivity, result, Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }.start()
            }
        }

        lateinit var uninstallButton: TextView
        uninstallButton = TextView(this).apply {
            text = "Uninstall"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(20, 14, 20, 14)
            styleDetailsButton(this)
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Uninstall ${app.name}?")
                    .setMessage(
                        "Shizuku will uninstall this application. This action cannot be undone."
                    )
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Uninstall") { _, _ ->
                        status.text = "Uninstalling..."
                        uninstallButton.isEnabled = false

                        Thread {
                            val result = try {
                                installerService?.uninstallApp(packageName)
                                    ?: "FAILED: Service disconnected"
                            } catch (e: Exception) {
                                "FAILED: ${e.message}"
                            }

                            runOnUiThread {
                                uninstallButton.isEnabled = true
                                if (result.startsWith("SUCCESS:")) {
                                    refreshAppInstallState(
                                        app, installButton, actions, status
                                    )
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Application uninstalled",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } else {
                                    status.text = "Uninstall failed"
                                    Toast.makeText(
                                        this@MainActivity,
                                        result,
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }.start()
                    }
                    .show()
            }
        }

        val openParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
            setMargins(dp(4), 0, dp(4), 0)
        }
        val uninstallParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
            setMargins(dp(4), 0, dp(4), 0)
        }

        actions.addView(openButton, openParams)
        actions.addView(uninstallButton, uninstallParams)
        actions.visibility = android.view.View.VISIBLE
        status.text = "Installed • $packageName"
    }

    private fun startAppInstallation(
        app: StoreApp,
        progress: CircularDownloadProgressView,
        installButton: TextView,
        actions: LinearLayout,
        installStatus: TextView
    ) {
        if (installerService == null) {
            installStatus.text = "Installer service is not connected"
            return
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7301)
        }

        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val activeConnection =
            java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>(null)

        activeInstallCancel = {
            if (cancelled.compareAndSet(false, true)) {
                activeConnection.getAndSet(null)?.disconnect()
            }
        }
        installButton.text = "Cancel"
        installButton.isEnabled = true
        progress.visibility = android.view.View.VISIBLE
        installStatus.text = "Downloading APK..."

        Thread {
            val apkFile = File(
                cacheDir,
                "goople_install_${System.currentTimeMillis()}.apk"
            )
            var successful = false

            try {
                if (cancelled.get()) throw Exception("Download cancelled")
                val connection =
                    (URL(app.downloadUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 20000
                        readTimeout = 30000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "GooplePlay-Android")
                        setRequestProperty("Accept-Encoding", "identity")
                    }

                activeConnection.set(connection)
                if (cancelled.get()) throw Exception("Download cancelled")

                try {
                    val code = connection.responseCode
                    if (code !in 200..299) {
                        throw Exception("Download failed: HTTP $code")
                    }

                    if (connection.url.protocol != "https" ||
                        !isGitHubUrl(connection.url.toString())
                    ) {
                        throw Exception("Download redirected outside trusted GitHub hosting")
                    }

                    val maxBytes = 200L * 1024L * 1024L
                    if (connection.contentLengthLong > maxBytes) {
                        throw Exception("APK exceeds 200 MB")
                    }

                    val totalBytes = connection.contentLengthLong
                    var downloaded = 0L
                    connection.inputStream.use { input ->
                        FileOutputStream(apkFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                if (cancelled.get()) throw Exception("Download cancelled")
                                val count = input.read(buffer)
                                if (count < 0) break

                                downloaded += count
                                if (downloaded > maxBytes) {
                                    throw Exception("APK exceeds 200 MB")
                                }
                                output.write(buffer, 0, count)
                                if (totalBytes > 0L) {
                                    val percent = ((downloaded * 100L) / totalBytes)
                                        .coerceIn(0L, 100L).toInt()
                                    runOnUiThread {
                                        progress.progress = percent
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (cancelled.get()) throw Exception("Download cancelled")



                if (!apkFile.isFile || apkFile.length() <= 0L) {
                    throw Exception("Downloaded APK is empty")
                }

                val info = packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_META_DATA
                ) ?: throw Exception("Downloaded file is not a valid APK")

                if (app.packageName.isNotBlank() &&
                    info.packageName != app.packageName
                ) {
                    throw Exception(
                        "Package mismatch. Expected ${app.packageName}, got ${info.packageName}"
                    )
                }

                activeInstallCancel = {}
            if (cancelled.get()) throw Exception("Download cancelled")

            runOnUiThread {
                installButton.text = "Installing..."
                installButton.isEnabled = false
                installStatus.text = "Installing ${info.packageName}..."
            }

            val service = installerService
                    ?: throw Exception("Installer service disconnected")

                val descriptor = ParcelFileDescriptor.open(
                    apkFile,
                    ParcelFileDescriptor.MODE_READ_ONLY
                )

                val result = try {
                    service.installApk(descriptor, apkFile.length())
                } finally {
                    try {
                        descriptor.close()
                    } catch (_: Exception) {
                    }
                }

                if (!result.startsWith("SUCCESS:")) {
                    throw Exception(result)
                }

                successful = true
                val installedPackage = info.packageName

                runOnUiThread {
                    progress.visibility = android.view.View.GONE
                    installStatus.tag = "INSTALLED:$installedPackage\nVERSION_NAME:${info.versionName.orEmpty()}"
                    showInstalledActions(
                        app,
                        installedPackage,
                        installButton,
                        actions,
                        installStatus
                    )
                    Toast.makeText(
                        this@MainActivity,
                        "App installed successfully",
                        Toast.LENGTH_LONG
                    ).show()
                    showInstallSuccessNotification(app.name)
                }

            } catch (e: Exception) {
                val wasCancelled = cancelled.get()
                val message = e.message ?: "Unknown installation error"
                runOnUiThread {
                    progress.visibility = android.view.View.GONE
                    installButton.text = "Install"
                    installButton.isEnabled = true

                    if (wasCancelled) {
                        installStatus.text = "Download cancelled"
                    } else {
                        installStatus.text = "Installation failed"
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Installation failed")
                            .setMessage(message)
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            } finally {
                activeInstallCancel = null
                activeConnection.getAndSet(null)?.disconnect()
                apkFile.delete()
                if (!successful) {
                    runOnUiThread {
                        progress.visibility = android.view.View.GONE
                    }
                }
            }
        }.start()
    }


    private fun showInstallSuccessNotification(appName: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "goopleplay_installations"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    channelId, "Application installations",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            android.app.Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(this)
        }.setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Goople Play")
            .setContentText("$appName installed successfully!")
            .setAutoCancel(true)
            .build()
        manager.notify((appName.hashCode() and 0x7fffffff), notification)
    }

    private inner class CircularDownloadProgressView(
        context: android.content.Context
    ) : android.view.View(context) {

        var progress: Int = 0
            set(value) {
                field = value.coerceIn(0, 100)
                invalidate()
            }

        private val trackPaint = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG
        ).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = dp(4).toFloat()
            color = Color.rgb(220, 224, 230)
            strokeCap = android.graphics.Paint.Cap.ROUND
        }

        private val progressPaint = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG
        ).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = dp(4).toFloat()
            color = Color.rgb(26, 115, 232)
            strokeCap = android.graphics.Paint.Cap.ROUND
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val inset = trackPaint.strokeWidth / 2f + dp(2).toFloat()
            val rect = android.graphics.RectF(
                inset, inset, width.toFloat() - inset, height.toFloat() - inset
            )
            canvas.drawArc(rect, 0f, 360f, false, trackPaint)
            canvas.drawArc(
                rect, -90f, 360f * progress / 100f, false, progressPaint
            )
        }
    }

    private fun loadCatalogIcon(app: StoreApp, image: ImageView) {
        val address = if (
            app.iconUrl.startsWith("https://") && isGitHubUrl(app.iconUrl)
        ) {
            app.iconUrl
        } else {
            val path = app.icon.trim()

            if (
                !path.startsWith("icons/") ||
                path.contains("..") ||
                path.startsWith("/")
            ) {
                return
            }

            "https://raw.githubusercontent.com/yonukitube/GooplePlay-Repository/main/$path"
        }

        Thread {
            var connection: HttpURLConnection? = null

            try {
                connection = (URL(address).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 15000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "GooplePlay-Android")
                }

                if (
                    connection.responseCode !in 200..299 ||
                    !isGitHubUrl(connection.url.toString())
                ) return@Thread

                val bitmap = connection.inputStream.use {
                    android.graphics.BitmapFactory.decodeStream(it)
                } ?: return@Thread

                runOnUiThread {
                    image.setImageBitmap(bitmap)
                }
            } catch (_: Exception) {
                // Keep default icon.
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun removeAppFromList(app: StoreApp) {
        currentApps.removeAll {
            it.downloadUrl == app.downloadUrl
        }

        saveCachedCatalog()
        renderApps()
    }

    private fun saveCachedCatalog(apps: List<StoreApp> = currentApps) {
        val array = JSONArray()

        apps.forEach { app ->
            val item = JSONObject()
            item.put("name", app.name)
            item.put("download_url", app.downloadUrl)
            item.put("version", app.version)
            item.put("package_name", app.packageName)
            item.put("icon", app.icon)
            item.put("icon_url", app.iconUrl)
            item.put("owner", app.owner)
            array.put(item)
        }

        val json = JSONObject()
        json.put("apps", array)

        preferences.edit()
            .putString("catalog_json", json.toString())
            .apply()
    }

    private fun displayApps(apps: List<StoreApp>) {
        currentApps.clear()
        currentApps.addAll(apps)
        renderApps()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun renderApps(query: String = "") {
        filteredApps = currentApps.filter {
            it.name.contains(query.trim(), ignoreCase = true)
        }
        appList.removeAllViews()
        renderedAppCount = 0
        appScroll.scrollTo(0, 0)
        if (filteredApps.isEmpty()) {
            val empty = TextView(this).apply {
                text = if (currentApps.isEmpty()) "No applications available yet." else "No matching applications."
                textSize = 16f
                setTextColor(Color.GRAY)
                gravity = Gravity.CENTER
                setPadding(12, 80, 12, 80)
            }
            appList.addView(empty)
            return
        }
        appendNextAppPage()
    }

    private fun appendNextAppPage() {
        if (renderedAppCount >= filteredApps.size) return
        val end = (renderedAppCount + 12).coerceAtMost(filteredApps.size)
        val next = filteredApps.subList(renderedAppCount, end)
        next.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            pair.forEach { app ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(12), dp(10), dp(12))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Color.argb(115, 0, 0, 0))
                        cornerRadius = dp(18).toFloat()
                        setStroke(dp(1), Color.rgb(42, 42, 42))
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { onAppClicked(app) }
                }
                val icon = ImageView(this).apply {
                    setImageResource(android.R.drawable.sym_def_app_icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
                }
                card.addView(icon)
                loadCatalogIcon(app, icon)
                val name = TextView(this).apply {
                    text = app.name
                    textSize = 14f
                    setTextColor(Color.rgb(245, 245, 245))
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    gravity = Gravity.CENTER
                    maxLines = 2
                    setPadding(0, dp(10), 0, 0)
                }
                card.addView(name, LinearLayout.LayoutParams(-1, -2))
                val params = LinearLayout.LayoutParams(0, dp(156), 1f)
                params.setMargins(dp(6), dp(6), dp(6), dp(6))
                row.addView(card, params)
            }
            if (pair.size == 1) row.addView(android.view.View(this), LinearLayout.LayoutParams(0, dp(156), 1f))
            appList.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        renderedAppCount = end
    }

}

private class AmbientBackgroundView(context: android.content.Context) :
    android.view.View(context) {

    private val paint = android.graphics.Paint(
        android.graphics.Paint.ANTI_ALIAS_FLAG
    )

    private var phase = 0f
    private var animator: android.animation.ValueAnimator? = null

    fun startAnimation() {
        if (animator?.isRunning == true) return

        animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 6000L
            repeatCount = android.animation.ValueAnimator.INFINITE
            repeatMode = android.animation.ValueAnimator.REVERSE
            interpolator = android.view.animation.LinearInterpolator()

            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }

            start()
        }
    }

    fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val t = phase * Math.PI * 2.0
        val density = resources.displayMetrics.density

        drawGlow(
            canvas,
            w * (0.18f + 0.10f * kotlin.math.sin(t).toFloat()),
            h * (0.25f + 0.12f * kotlin.math.cos(t).toFloat()),
            190f * density,
            android.graphics.Color.rgb(35, 95, 255)
        )

        drawGlow(
            canvas,
            w * (0.82f + 0.09f * kotlin.math.cos(t * 0.8).toFloat()),
            h * (0.55f + 0.12f * kotlin.math.sin(t * 0.8).toFloat()),
            210f * density,
            android.graphics.Color.rgb(135, 65, 255)
        )

        drawGlow(
            canvas,
            w * (0.48f + 0.12f * kotlin.math.sin(t * 0.6).toFloat()),
            h * (0.88f + 0.06f * kotlin.math.cos(t * 0.6).toFloat()),
            180f * density,
            android.graphics.Color.rgb(0, 190, 220)
        )
    }

    private fun drawGlow(
        canvas: android.graphics.Canvas,
        x: Float,
        y: Float,
        radius: Float,
        color: Int
    ) {
        paint.shader = android.graphics.RadialGradient(
            0f,
            0f,
            radius,
            intArrayOf(
                android.graphics.Color.argb(105,
                    android.graphics.Color.red(color),
                    android.graphics.Color.green(color),
                    android.graphics.Color.blue(color)
                ),
                android.graphics.Color.TRANSPARENT
            ),
            floatArrayOf(0f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )

        canvas.save()
        canvas.translate(x, y)
        canvas.drawCircle(0f, 0f, radius, paint)
        canvas.restore()

        paint.shader = null
    }
}
