package com.mosstile.studio

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import com.mosstile.studio.ui.CreateScreen
import com.mosstile.studio.ui.GalleryScreen
import com.mosstile.studio.ui.ModelsScreen
import com.mosstile.studio.ui.StudioViewModel
import com.mosstile.studio.ui.theme.MossBg
import com.mosstile.studio.ui.theme.MossPrimary
import com.mosstile.studio.ui.theme.MossSurface
import com.mosstile.studio.ui.theme.MossTileTheme

class MainActivity : ComponentActivity() {

    private val viewModel: StudioViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional notification permission on Android 13+ */ }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            MossTileTheme {
                val state by viewModel.uiState.collectAsState()
                var currentTab by rememberSaveable { mutableIntStateOf(0) }
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(state.snackbarMessage) {
                    state.snackbarMessage?.let { msg ->
                        snackbarHostState.showSnackbar(msg)
                        viewModel.clearSnackbar()
                    }
                }

                Scaffold(
                    containerColor = MossBg,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = when (currentTab) {
                                        0 -> "MossTile Studio"
                                        1 -> "Gallery"
                                        else -> "MOSS Models & Engine"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    color = MossPrimary
                                )
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MossSurface
                            )
                        )
                    },
                    bottomBar = {
                        NavigationBar(containerColor = MossSurface) {
                            NavigationBarItem(
                                selected = currentTab == 0,
                                onClick = { currentTab = 0 },
                                icon = { Icon(Icons.Default.AutoAwesome, contentDescription = "Create") },
                                label = { Text("Create") }
                            )
                            NavigationBarItem(
                                selected = currentTab == 1,
                                onClick = {
                                    viewModel.refreshDiagnosticsAndGallery()
                                    currentTab = 1
                                },
                                icon = { Icon(Icons.Default.PhotoLibrary, contentDescription = "Gallery") },
                                label = { Text("Gallery") }
                            )
                            NavigationBarItem(
                                selected = currentTab == 2,
                                onClick = {
                                    viewModel.refreshDiagnosticsAndGallery()
                                    currentTab = 2
                                },
                                icon = { Icon(Icons.Default.Memory, contentDescription = "Models") },
                                label = { Text("Models") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (currentTab) {
                            0 -> CreateScreen(
                                state = state,
                                viewModel = viewModel,
                                onOpenModelsTab = { currentTab = 2 }
                            )
                            1 -> GalleryScreen(
                                state = state,
                                viewModel = viewModel,
                                onLoadedIntoCreate = { currentTab = 0 }
                            )
                            else -> ModelsScreen(
                                state = state,
                                viewModel = viewModel
                            )
                        }
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_CRITICAL && !viewModel.uiState.value.isRunning) {
            viewModel.unloadModelsFromRam()
        }
    }
}
