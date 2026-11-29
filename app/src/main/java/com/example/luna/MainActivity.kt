package com.luna.vpn

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.luna.vpn.core.VpnState
import com.luna.vpn.ui.LunaScreen
import com.luna.vpn.ui.LunaViewModel
import com.luna.vpn.ui.theme.LunaTheme

class MainActivity : ComponentActivity() {

    private val viewModel: LunaViewModel by viewModels()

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
                val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: return@registerForActivityResult
                val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "Imported Config"
                val core = viewModel.vpnManager.selectedCoreType.value
                viewModel.addManualProfile(fileName, core, content)
            } catch (_: Exception) {
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
            LunaTheme {
                LunaScreen(
                    viewModel = viewModel,
                    onRequestConnect = { handleConnectClick() },
                    onPickConfigFile = { configFilePickerLauncher.launch(arrayOf("*/*")) }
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