package com.luna.vpn

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.luna.vpn.core.EXTRA_OPEN_CORE
import com.luna.vpn.core.VpnCoreType
import com.luna.vpn.core.VpnState
import com.luna.vpn.ui.LunaScreen
import com.luna.vpn.ui.LunaViewModel
import com.luna.vpn.ui.theme.LunaTheme
import com.luna.vpn.ui.theme.LunaUiPrefs

class MainActivity : ComponentActivity() {

    private val viewModel: LunaViewModel by viewModels()
    private var pendingOpenCore by mutableStateOf<VpnCoreType?>(null)

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                viewModel.toggleConnection()
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val configFilePickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri ?: return@registerForActivityResult
            try {
                val content = contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    ?.removePrefix("\uFEFF")
                    ?: throw IllegalStateException("Could not read selected file")

                val displayName = resolveDisplayName(uri) ?: "Imported Config"
                val profileName = displayName.substringBeforeLast('.').ifBlank { displayName }

                val looksLikeWireGuard =
                    displayName.endsWith(".conf", ignoreCase = true) ||
                        (content.contains("[Interface]", ignoreCase = true) &&
                            content.contains("[Peer]", ignoreCase = true))

                val targetCore = if (looksLikeWireGuard) {
                    VpnCoreType.WIREGUARD
                } else {
                    viewModel.vpnManager.selectedCoreType.value
                }

                if (targetCore != viewModel.vpnManager.selectedCoreType.value) {
                    viewModel.selectCore(targetCore)
                }
                viewModel.addManualProfile(profileName, targetCore, content)
            } catch (e: Exception) {
                viewModel.showMessage("Failed to import file: ${e.message ?: "unknown error"}")
            }
        }

    private fun extractOpenCore(intent: Intent?): VpnCoreType? {
        val raw = intent?.getStringExtra(EXTRA_OPEN_CORE) ?: return null
        return runCatching { VpnCoreType.valueOf(raw) }.getOrNull()
    }

    private fun resolveDisplayName(uri: android.net.Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractOpenCore(intent)?.let { pendingOpenCore = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingOpenCore = extractOpenCore(intent)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            var themeMode by remember { mutableStateOf(LunaUiPrefs.getThemeMode(this)) }
            var language by remember { mutableStateOf(LunaUiPrefs.getLanguage(this)) }
            LunaTheme(themeMode = themeMode, language = language) {
                LunaScreen(
                    viewModel = viewModel,
                    onRequestConnect = { handleConnectClick() },
                    onPickConfigFile = { configFilePickerLauncher.launch(arrayOf("*/*")) },
                    themeMode = themeMode,
                    onSelectTheme = { mode ->
                        themeMode = mode
                        LunaUiPrefs.setThemeMode(this, mode)
                    },
                    language = language,
                    onSelectLanguage = { lang ->
                        language = lang
                        LunaUiPrefs.setLanguage(this, lang)
                    },
                    openCoreRequest = pendingOpenCore,
                    onConsumeOpenCore = { pendingOpenCore = null }
                )
            }
        }
    }

    private fun handleConnectClick() {
        val state = viewModel.vpnManager.vpnState.value
        if (state == VpnState.CONNECTED || state == VpnState.CONNECTING) {
            viewModel.toggleConnection()
            return
        }

        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.toggleConnection()
        }
    }
}