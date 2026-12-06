package com.example

import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.sync.AppSyncGraph
import com.example.ui.HappyPharmacyApp
import com.example.ui.KhataViewModel
import com.example.ui.SyncViewModel
import com.example.ui.theme.AppColorPalette
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.HappyPharmacyKhataTheme
import com.example.ui.theme.ThemePreferenceStore

class MainActivity : ComponentActivity() {

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private lateinit var themePreferences: ThemePreferenceStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themePreferences = ThemePreferenceStore(applicationContext)
        enableEdgeToEdge()
        setContent {
            val themeState by themePreferences.state.collectAsStateWithLifecycle()
            val themeMode = themeState.mode
            val colorPalette: AppColorPalette = themeState.palette
            val systemDark = isSystemInDarkTheme()
            val isDarkTheme = when (themeMode) {
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
                AppThemeMode.SYSTEM -> systemDark
            }

            DisposableEffect(isDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
                onDispose {}
            }

            HappyPharmacyKhataTheme(
                palette = colorPalette,
                darkTheme = isDarkTheme
            ) {
                val khataViewModel: KhataViewModel = viewModel(
                    factory = KhataViewModel.provideFactory(applicationContext)
                )
                val syncViewModel: SyncViewModel = viewModel(
                    factory = SyncViewModel.provideFactory(applicationContext)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .statusBarsPadding()
                ) {
                    HappyPharmacyApp(
                        viewModel = khataViewModel,
                        syncViewModel = syncViewModel,
                        colorPalette = colorPalette,
                        themeMode = themeMode,
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = { themePreferences.toggleLightDark(isDarkTheme) },
                        onSelectColorPalette = { themePreferences.setColorPalette(it) },
                        onSelectThemeMode = { themePreferences.setThemeMode(it) }
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val graph = AppSyncGraph.getInstance(applicationContext)
        graph.onAppForeground()
        registerWifiSyncCallback(graph)
    }

    override fun onStop() {
        super.onStop()
        AppSyncGraph.getInstance(applicationContext).onAppBackground()
        unregisterWifiSyncCallback()
    }

    private fun registerWifiSyncCallback(graph: AppSyncGraph) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                graph.onWifiAvailable()
            }
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        }
    }

    private fun unregisterWifiSyncCallback() {
        val cb = networkCallback ?: return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
        networkCallback = null
    }
}
