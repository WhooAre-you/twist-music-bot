package com.twisthelper.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.twisthelper.app.ui.screens.*
import com.twisthelper.app.ui.theme.TwistBlueHex
import com.twisthelper.app.ui.theme.TwistDarkBg
import com.twisthelper.app.ui.theme.TwistEmerald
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

                // Minimized Floating Quest Progress Bar
                val activeProg = ui.taskRunProgress
                if (ui.isQuestModalMinimized && (activeProg != null || ui.questRunSummary != null)) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF1A1D29))
                            .border(1.dp, TwistBlueHex, RoundedCornerShape(16.dp))
                            .clickable { vm.expandQuestDialog() }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val statusTxt = if (activeProg != null) {
                            "⚡ ${activeProg.quest.title} (${activeProg.index}/${activeProg.total})"
                        } else {
                            val sum = ui.questRunSummary!!
                            if (ar) "✅ اكتملت المهمات (+${sum.earnedCoins} كوينز)" else "✅ Quests Done (+${sum.earnedCoins} Coins)"
                        }
                        Text(statusTxt, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                        Text(
                            if (ar) "عرض 🔼" else "Show 🔼",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (activeProg != null) Color(0xFF60A5FA) else TwistEmerald
                        )
                    }
                }
            }
        }

        if (!ui.isQuestModalMinimized) {
            ui.taskRunProgress?.let { prog ->
                QuestExecutionDialog(
                    prog = prog,
                    isRunning = ui.isRunningQuests,
                    ar = ar,
                    onMinimize = { vm.minimizeQuestDialog() },
                    onDismiss = { vm.dismissQuestDialog() }
                )
            }
            if (ui.taskRunProgress == null) {
                ui.questRunSummary?.let { summary ->
                    QuestSummaryDialog(
                        summary = summary,
                        ar = ar,
                        onDismiss = { vm.dismissQuestDialog() }
                    )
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
