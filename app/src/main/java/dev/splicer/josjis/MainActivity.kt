package dev.splicer.josjis

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.splicer.josjis.system.ShizukuShellClient
import dev.splicer.josjis.system.SplicerShizukuProvider
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerApp
import dev.splicer.josjis.ui.SplicerViewModel
import dev.splicer.josjis.ui.components.SplicerHostCallbacks
import dev.splicer.josjis.ui.theme.SplicerTheme
import dev.splicer.josjis.ui.theme.ThemeMode

class MainActivity : ComponentActivity() {

    private val viewModel: SplicerViewModel by viewModels()

    private val shizukuPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onAction(SplicerAction.OnShizukuPermissionResult(granted))
    }

    private val pickJsFilesLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onAction(SplicerAction.ImportScriptsFromUris(uris.map { it.toString() }))
        }
    }

    private val pickJsFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.onAction(SplicerAction.ImportScriptFolderFromUri(treeUri.toString()))
        }
    }

    private val saveJsDocLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/javascript")
    ) { uri ->
        if (uri != null) {
            viewModel.onAction(SplicerAction.CompleteExportScriptToUri(uri.toString()))
        } else {
            viewModel.onAction(SplicerAction.CancelPendingExport)
        }
    }

    private val pickElfLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onAction(SplicerAction.ImportExternalElfFromUri(uri.toString()))
        }
    }

    private val pickFrameworkLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onAction(SplicerAction.ImportFrameworkFromUri(uri.toString()))
        } else {
            viewModel.onAction(SplicerAction.CancelFrameworkImport)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        val hostCallbacks = SplicerHostCallbacks(
            onRequestShizukuPermission = {
                if (ShizukuShellClient.isPreV11()) {
                    shizukuPermLauncher.launch(SplicerShizukuProvider.SHIZUKU_PERMISSION)
                } else {
                    viewModel.onAction(SplicerAction.RequestShizukuPermission)
                }
            },
            onPickJsFiles = { pickJsFilesLauncher.launch(arrayOf("*/*")) },
            onPickJsFolder = { pickJsFolderLauncher.launch(null) },
            onSaveJsToStorage = { suggestedName -> saveJsDocLauncher.launch(suggestedName) },
            onPickElfBinary = { pickElfLauncher.launch(arrayOf("*/*")) },
            onPickFrameworkArchive = { pickFrameworkLauncher.launch(arrayOf("*/*")) }
        )

        setContent {
            val state by viewModel.uiState.collectAsState()
            val useDark = when (state.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            LaunchedEffect(useDark) {
                val barStyle = if (useDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            SplicerTheme(themeMode = state.themeMode) {
                SplicerApp(viewModel = viewModel, callbacks = hostCallbacks)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAction(SplicerAction.RefreshTelemetry)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        intent.dataString?.let { viewModel.onAction(SplicerAction.HandleDeepLink(it)) }
        if (intent.action == Intent.ACTION_SEND) {
            val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (streamUri != null) {
                viewModel.onAction(SplicerAction.ImportScriptsFromUris(listOf(streamUri.toString())))
            } else {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                if (text.isNotBlank()) {
                    viewModel.handleSharedScriptText(text)
                }
            }
        }
    }
}
