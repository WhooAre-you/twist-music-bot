package com.twisthelper.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.twisthelper.app.BuildConfig
import com.twisthelper.app.data.model.*
import com.twisthelper.app.service.StreamForegroundService
import com.twisthelper.app.ui.theme.*
import com.twisthelper.app.ui.viewmodel.MainUiState
import com.twisthelper.app.ui.viewmodel.MainViewModel

@Composable
fun QuestsScreen(ui: MainUiState, vm: MainViewModel) {
    val ar = ui.settings.language == "ar"
    var filterIdx by remember { mutableStateOf(0) }
    val ach = ui.achievements

    val allQuests = remember(ach) {
        ach.oneTime + ach.dailyMusic + ach.dailyMore + ach.monthly
    }
    val displayed = when (filterIdx) {
        1 -> ach.oneTime
        2 -> ach.dailyMusic
        3 -> ach.dailyMore
        4 -> ach.monthly
        else -> allQuests
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(TwistNavyTop, TwistNavyMid, TwistDarkBg))),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (ar) "مركز المهمات" else "Quests Center", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable { vm.toggleLanguage() }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("🌐 ${if (ar) "EN" else "AR"}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }

        item {
            val pendingCount = displayed.count { !it.rewarded && !it.locked }
            Button(
                onClick = { vm.runQuests(displayed) },
                enabled = !ui.isRunningQuests && displayed.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
            ) {
                Text(
                    if (ar) "⚡ تنفيذ المتاح ($pendingCount / ${displayed.size})"
                    else "⚡ Run Pending ($pendingCount / ${displayed.size})",
                    fontWeight = FontWeight.Bold
                )
            }
        }

        item {
            val cats = if (ar) listOf("الكل", "مرة واحدة", "يومية", "أخرى", "شهرية")
            else listOf("All", "One-Time", "Daily", "Other", "Monthly")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                cats.forEachIndexed { idx, label ->
                    val sel = filterIdx == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) TwistBlueHex else TwistCardBg)
                            .clickable { filterIdx = idx }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        }

        item {
            ThreeColQuestGrid(displayed, ar)
        }
    }
}

@Composable
fun QuestExecutionDialog(
    prog: TaskRunProgress,
    isRunning: Boolean,
    ar: Boolean,
    onMinimize: () -> Unit,
    onDismiss: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "scale"
    )
    Dialog(onDismissRequest = { if (isRunning) onMinimize() else onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF161822))
                .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(24.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .scale(if (prog.status == TaskRunStatus.RUNNING) pulseScale else 1f)
                    .clip(HexagonShape)
                    .background(
                        when (prog.status) {
                            TaskRunStatus.COMPLETED -> TwistEmerald
                            TaskRunStatus.ALREADY_CLAIMED -> TwistGold
                            TaskRunStatus.FAILED, TaskRunStatus.NOT_CREDITED -> TwistRose
                            else -> TwistBlueHex
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                val img = prog.quest.activeImageUrl
                if (!img.isNullOrBlank()) {
                    AsyncImage(model = img, contentDescription = prog.quest.title, modifier = Modifier.size(48.dp))
                } else {
                    Text(
                        when (prog.status) {
                            TaskRunStatus.COMPLETED -> "✅"
                            TaskRunStatus.ALREADY_CLAIMED -> "⏭️"
                            TaskRunStatus.FAILED, TaskRunStatus.NOT_CREDITED -> "❌"
                            else -> "⚡"
                        },
                        fontSize = 30.sp
                    )
                }
            }

            Text(prog.quest.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
            Text("+${prog.quest.coins} Coins", fontSize = 13.sp, color = TwistGold, fontWeight = FontWeight.Bold)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (prog.status == TaskRunStatus.RUNNING) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(prog.message, fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
            }

            LinearProgressIndicator(
                progress = { (prog.index.toFloat() / prog.total.coerceAtLeast(1).toFloat()) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                color = TwistBlueHex,
                trackColor = Color.White.copy(alpha = 0.15f)
            )
            Text("${prog.index} / ${prog.total}", fontSize = 11.sp, color = Color.White.copy(alpha = 0.6f))

            if (isRunning) {
                OutlinedButton(
                    onClick = onMinimize,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(if (ar) "🔽 تصغير ومتابعة التصفح" else "🔽 Minimize & Browse", fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            } else {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
                ) {
                    Text(if (ar) "تم ✓" else "Done ✓", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun QuestSummaryDialog(summary: QuestRunSummary, ar: Boolean, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF161822))
                .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(24.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("🎉", fontSize = 40.sp)
            Text(
                if (ar) "ملخص تنفيذ المهمات" else "Quests Summary",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            // Total Earned Coins Highlight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(TwistGold.copy(alpha = 0.14f))
                    .border(1.dp, TwistGold.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    if (ar) "إجمالي الكوينز المكتسبة" else "Total Coins Earned",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.75f)
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TwistCoinBadge(22.dp)
                    Text("+${summary.earnedCoins}", fontSize = 24.sp, fontWeight = FontWeight.Black, color = TwistGold)
                }
                Text(
                    if (ar) "الرصيد الحالي: ${summary.newBalance} كوينز" else "New Balance: ${summary.newBalance} Coins",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.75f)
                )
            }

            // Counts Row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Text("✅ ${summary.completedCount}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TwistEmerald)
                Text("⏭️ ${summary.alreadyDoneCount}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TwistGold)
                Text("❌ ${summary.failedCount}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TwistRose)
            }

            if (summary.rows.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(summary.rows.size) { idx ->
                        val r = summary.rows[idx]
                        val icon = when (r.status) {
                            TaskRunStatus.COMPLETED -> "✅"
                            TaskRunStatus.ALREADY_CLAIMED -> "⏭️"
                            else -> "⚠️"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("$icon ${r.quest.title}", fontSize = 11.sp, color = Color.White, modifier = Modifier.weight(1f))
                            Text(r.note, fontSize = 10.sp, color = Color.White.copy(alpha = 0.75f))
                        }
                    }
                }
            } else {
                Text(
                    if (ar) "كل المهمات في هذه القائمة مكتملة بالفعل!" else "All quests in this list are already completed!",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center
                )
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
            ) {
                Text(if (ar) "حسناً ✓" else "Done ✓", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun StreamScreen(ui: MainUiState, vm: MainViewModel) {
    val ar = ui.settings.language == "ar"
    val streamState by StreamForegroundService.state.collectAsState()
    val current = if (streamState.isRunning) streamState.current else ui.achievements.stream.current
    val pct = (current.toFloat() / 250f).coerceIn(0f, 1f)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(TwistNavyTop, TwistNavyMid, TwistDarkBg))),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(if (ar) "استماع الأغاني التلقائي" else "Auto Song Streamer", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(TwistCardBg)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("$current / 250", fontSize = 24.sp, fontWeight = FontWeight.Black, color = Color.White)
                    Text("${(pct * 100).toInt()}%", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF60A5FA))
                }
                LinearProgressIndicator(
                    progress = { pct },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.18f)
                )
                if (streamState.statusText.isNotBlank()) {
                    Text(streamState.statusText, fontSize = 12.sp, color = TwistEmerald)
                }
            }
        }

        item {
            Text(if (ar) "اختر الفاصل الزمني بين كل أغنية:" else "Select delay between tracks:", fontSize = 13.sp, color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.SemiBold)
        }

        items(3) { idx ->
            val sec = listOf(30, 45, 60)[idx]
            val selected = ui.settings.streamIntervalSec == sec
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) TwistBlueHex.copy(alpha = 0.25f) else TwistCardBg)
                    .border(1.dp, if (selected) Color(0xFF60A5FA) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    .clickable(enabled = !streamState.isRunning) { vm.setStreamInterval(sec) }
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val label = when (sec) {
                    30 -> if (ar) "سريع (30 ثانية)" else "Fast (30s)"
                    45 -> if (ar) "متوازن (45 ثانية) — المقترح ⭐" else "Balanced (45s) — Recommended ⭐"
                    else -> if (ar) "آمن جداً (60 ثانية)" else "Extra Safe (60s)"
                }
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                RadioButton(selected = selected, onClick = { if (!streamState.isRunning) vm.setStreamInterval(sec) })
            }
        }

        item {
            Button(
                onClick = { if (streamState.isRunning) vm.stopStreaming() else vm.startStreaming(250) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (streamState.isRunning) TwistRose else Color.White,
                    contentColor = if (streamState.isRunning) Color.White else Color.Black
                )
            ) {
                Text(
                    if (streamState.isRunning) (if (ar) "⏹️ إيقاف الاستماع" else "⏹️ Stop Streaming")
                    else (if (ar) "▶️ بدء الاستماع في الخلفية" else "▶️ Start Background Stream"),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun ProfileScreen(ui: MainUiState, vm: MainViewModel) {
    val ar = ui.settings.language == "ar"
    val context = LocalContext.current
    val acc = ui.activeAccount

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(TwistNavyTop, TwistNavyMid, TwistDarkBg))),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(if (ar) "البروفايل والإعدادات" else "Profile & Settings", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }

        // Twist Account Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(TwistCardBg)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier.size(48.dp).clip(CircleShape).background(TwistBlueHex),
                        contentAlignment = Alignment.Center
                    ) {
                        Text((acc?.displayName?.firstOrNull() ?: 'T').toString(), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Column {
                        Text(acc?.displayName ?: "Twist User", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("+${acc?.phone ?: ""}", fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (ar) "إصدار البرنامج" else "App Version", fontSize = 12.sp, color = Color.White.copy(alpha = 0.65f))
                    Text("v${BuildConfig.VERSION_NAME}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }

        // Multi-Account Switcher
        item {
            Text(if (ar) "الحسابات المسجلة (التبديل السريع)" else "Saved Accounts (Quick Switch)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        items(ui.accounts.size) { idx ->
            val itemAcc = ui.accounts[idx]
            val isAct = itemAcc.phone == acc?.phone
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(TwistCardBg)
                    .border(1.dp, if (isAct) Color(0xFF60A5FA) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("${itemAcc.displayName} (${itemAcc.coins} 🪙)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("+${itemAcc.phone}", fontSize = 11.sp, color = Color.White.copy(alpha = 0.6f))
                }
                if (isAct) {
                    Text(if (ar) "نشط" else "Active", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF60A5FA))
                } else {
                    TextButton(onClick = { vm.switchAccount(itemAcc.phone) }) {
                        Text(if (ar) "تبديل" else "Switch")
                    }
                }
            }
        }
        item {
            OutlinedButton(
                onClick = { vm.startAddAccount() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(if (ar) "+ إضافة حساب آخر" else "+ Add Another Account")
            }
        }

        // 5:00 AM Auto-Claim Toggle
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(TwistCardBg)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (ar) "⏰ تخليص المهمات تلقائياً (5:00 ص)" else "⏰ Auto-Claim Daily Quests (5:00 AM)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        if (ar) "لو النت فاصل تتنفذ أول ما يرجع + إشعار بالنتيجة" else "Runs on reconnect if offline + sends notification",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.6f)
                    )
                }
                Switch(checked = ui.settings.autoClaimEnabled, onCheckedChange = { vm.toggleAutoClaim5Am() })
            }
        }

        // Settings Buttons
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.refreshAllData(forceTokenRefresh = true) },
                    enabled = !ui.isRefreshing,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TwistBlueHex, contentColor = Color.White)
                ) {
                    Text(
                        if (ui.isRefreshing) (if (ar) "⏳ جاري التحديث..." else "⏳ Refreshing...")
                        else (if (ar) "🔄 تحديث الجلسة والبيانات فوراً" else "🔄 Refresh Session & Data Now"),
                        fontWeight = FontWeight.Bold
                    )
                }

                Button(
                    onClick = { vm.checkOtaManual() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TwistCardBg, contentColor = Color.White)
                ) { Text(if (ar) "🔄 فحص تحديثات التطبيق (OTA)" else "🔄 Check for OTA Updates") }

                Button(
                    onClick = { vm.toggleLanguage() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TwistCardBg, contentColor = Color.White)
                ) { Text(if (ar) "🌐 تغيير اللغة (العربية / English)" else "🌐 Language (العربية / English)") }

                Button(
                    onClick = {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TwistCardBg, contentColor = Color.White)
                ) { Text(if (ar) "🔋 السماح بالعمل في الخلفية (5:00 ص)" else "🔋 Allow Background Battery Access") }

                Button(
                    onClick = { vm.logoutCurrentAccount() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TwistRose.copy(alpha = 0.16f), contentColor = TwistRose)
                ) { Text(if (ar) "🚪 تسجيل الخروج من الحساب الحالي" else "🚪 Log Out Current Account") }
            }
        }
    }
}
