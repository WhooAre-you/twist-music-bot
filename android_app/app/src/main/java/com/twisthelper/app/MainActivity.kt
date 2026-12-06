package com.twisthelper.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.twisthelper.app.ui.screens.*
import com.twisthelper.app.ui.theme.TwistDarkBg
import com.twisthelper.app.ui.theme.TwistHelperTheme
import com.twisthelper.app.ui.viewmodel.*

class MainActivity : ComponentActivity() {
    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        setContent {
            TwistHelperTheme {
                TwistHelperRoot()
            }
        }
    }
}

@Composable
fun TwistHelperRoot(vm: MainViewModel = viewModel()) {
    val ui by vm.ui.collectAsState()
    val ar = ui.settings.language == "ar"
    val layoutDir = if (ar) LayoutDirection.Rtl else LayoutDirection.Ltr
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(ui.infoMessage) {
        ui.infoMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearInfoMessage()
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
        Scaffold(
            containerColor = TwistDarkBg,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (ui.screen == AppScreen.MAIN) {
                    NavigationBar(containerColor = Color(0xFF0D0E12)) {
                        val items = listOf(
                            Triple(MainTab.COINS, "🪙", "Twist Coins"),
                            Triple(MainTab.QUESTS, "⚡", if (ar) "المهمات" else "Quests"),
                            Triple(MainTab.STREAM, "🎧", if (ar) "الاستماع" else "Stream"),
                            Triple(MainTab.PROFILE, "👤", if (ar) "حسابي" else "Profile")
                        )
                        items.forEach { (tab, icon, label) ->
                            NavigationBarItem(
                                selected = ui.tab == tab,
                                onClick = { vm.setTab(tab) },
                                icon = { Text(icon) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                when (ui.screen) {
                    AppScreen.LANGUAGE -> LanguageScreen { vm.chooseLanguage(it) }
                    AppScreen.LOGIN -> LoginScreen(ui, vm)
                    AppScreen.OTP -> OtpScreen(ui, vm)
                    AppScreen.MAIN -> when (ui.tab) {
                        MainTab.COINS -> CoinsScreen(ui, vm)
                        MainTab.QUESTS -> QuestsScreen(ui, vm)
                        MainTab.STREAM -> StreamScreen(ui, vm)
                        MainTab.PROFILE -> ProfileScreen(ui, vm)
                    }
                }
            }
        }

        ui.otaRelease?.let { rel ->
            AlertDialog(
                onDismissRequest = { if (ui.otaDownloadProgress == null) vm.dismissOta() },
                title = { Text(if (ar) "تحديث جديد v${rel.versionName}" else "New Update v${rel.versionName}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(rel.releaseNotes)
                        ui.otaDownloadProgress?.let { pct ->
                            LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                            Text("$pct%")
                        }
                    }
                },
                confirmButton = {
                    if (ui.otaDownloadProgress == null) {
                        Button(onClick = { vm.downloadAndInstallOta() }) {
                            Text(if (ar) "تحديث الآن" else "Update Now")
                        }
                    }
                },
                dismissButton = {
                    if (ui.otaDownloadProgress == null) {
                        TextButton(onClick = { vm.dismissOta() }) {
                            Text(if (ar) "لاحقاً" else "Later")
                        }
                    }
                }
            )
        }
    }
}
