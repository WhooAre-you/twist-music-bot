package com.twisthelper.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.twisthelper.app.data.model.*
import com.twisthelper.app.ui.theme.*
import com.twisthelper.app.ui.viewmodel.MainUiState
import com.twisthelper.app.ui.viewmodel.MainViewModel

@Composable
fun CoinsScreen(ui: MainUiState, vm: MainViewModel) {
    val ar = ui.settings.language == "ar"
    val clipboard = LocalClipboardManager.current
    var subTab by remember { mutableStateOf(0) } // 0 = Earn, 1 = Redeem, 2 = History
    var historySubTab by remember { mutableStateOf(0) } // 0 = Transactions, 1 = My vouchers
    var confirmRedeemPkg by remember { mutableStateOf<RedeemPackage?>(null) }
    var showEditLimitDialog by remember { mutableStateOf(false) }
    val coins = ui.activeAccount?.coins ?: 0

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(TwistNavyTop, TwistNavyMid, TwistDarkBg))),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Twist Coins", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable { vm.toggleLanguage() }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("🌐 ${if (ar) "EN" else "AR"}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable { vm.refreshAllData(forceTokenRefresh = true) }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        if (ui.isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text("🔄", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // API Warning Banner (if balance/API failed or remote_config has a notice)
        ui.apiWarning?.let { warn ->
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(TwistRose.copy(alpha = 0.18f))
                        .border(1.dp, TwistRose.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(warn, fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
            }
        }

        // Balance Card (Exact Twist Replica)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.06f), Color(0xFFA0915F).copy(alpha = 0.18f))
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    if (ar) "رصيدك المجمّع" else "You collected",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.85f)
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TwistCoinBadge(size = 32.dp)
                    Text("$coins", fontSize = 32.sp, fontWeight = FontWeight.Black, color = Color.White)
                    Text(
                        if (ar) "كوينز" else "Coins",
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.align(Alignment.Bottom).padding(bottom = 4.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    ui.activeAccount?.displayName ?: "",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
        }

        // Monthly Etisalat Units Limit Tracker
        item {
            MonthlyUnitsCard(
                summary = ui.monthlyUnits,
                ar = ar,
                onEditLimit = { showEditLimitDialog = true }
            )
        }

        // 3 White Pill Tabs: Earn | Redeem | History
        item {
            val labels = listOf("Earn", "Redeem", "History")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                labels.forEachIndexed { idx, label ->
                    val selected = subTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) Color.White else Color(0xFF1C1D24))
                            .clickable { subTab = idx }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color.Black else Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }

        // Body per selected tab
        when (subTab) {
            0 -> {
                item { CheckInsCard(ui.achievements.checkIn, ar) }
                item { StreamsCard(ui.achievements.stream, ar) }
                if (ui.achievements.oneTime.isNotEmpty()) {
                    item {
                        QuestGridCard(
                            title = if (ar) "أنشطة لمرة واحدة" else "One time activities",
                            subtitle = if (ar) "كوينز الترحيب!" else "Welcome coins!",
                            quests = ui.achievements.oneTime,
                            ar = ar
                        )
                    }
                }
                if (ui.achievements.dailyMusic.isNotEmpty() || ui.achievements.dailyMore.isNotEmpty()) {
                    item {
                        DailyActivitiesCard(
                            music = ui.achievements.dailyMusic,
                            more = ui.achievements.dailyMore,
                            ar = ar
                        )
                    }
                }
                if (ui.achievements.monthly.isNotEmpty()) {
                    item {
                        QuestGridCard(
                            title = if (ar) "الأنشطة الشهرية" else "Monthly activities",
                            subtitle = if (ar) "كل شهر بيفرق!" else "Each month counts!",
                            quests = ui.achievements.monthly,
                            ar = ar
                        )
                    }
                }
            }
            1 -> {
                if (ui.redeemPackages.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (ar) "جاري تحميل باقات الاستبدال من Twist..." else "Loading Twist redeem packages...",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 13.sp
                            )
                        }
                    }
                } else {
                    val grouped = ui.redeemPackages.groupBy { it.category }
                    grouped.forEach { (cat, pkgs) ->
                        item {
                            Text(cat, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                        val rows = pkgs.chunked(2)
                        items(rows.size) { rIdx ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rows[rIdx].forEach { pkg ->
                                    RedeemPkgCard(
                                        pkg = pkg,
                                        canAfford = coins >= pkg.coins,
                                        modifier = Modifier.weight(1f),
                                        onClick = { confirmRedeemPkg = pkg }
                                    )
                                }
                                if (rows[rIdx].size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            2 -> {
                item {
                    HistoryCard(
                        subTab = historySubTab,
                        onSubTabChange = { historySubTab = it },
                        transactions = ui.historyTransactions,
                        vouchers = ui.vouchers,
                        hasMore = !ui.historyNextToken.isNullOrBlank(),
                        isRefreshing = ui.isRefreshing,
                        onLoadMore = { vm.loadMoreHistory() },
                        onCopyCode = { code -> clipboard.setText(AnnotatedString(code)) },
                        ar = ar
                    )
                }
            }
        }
    }

    confirmRedeemPkg?.let { pkg ->
        AlertDialog(
            onDismissRequest = { if (!ui.isRedeeming) confirmRedeemPkg = null },
            title = {
                Text(if (ar) "تأكيد الاستبدال" else "Confirm Redeem", fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    if (ar) "هل أنت متأكد من استبدال \"${pkg.title}\" مقابل ${pkg.coins} كوينز؟"
                    else "Are you sure you want to redeem \"${pkg.title}\" for ${pkg.coins} coins?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.redeemPackage(pkg)
                        confirmRedeemPkg = null
                    },
                    enabled = !ui.isRedeeming,
                    colors = ButtonDefaults.buttonColors(containerColor = TwistGold, contentColor = Color.Black)
                ) {
                    Text(if (ar) "تأكيد الشراء ✓" else "Confirm ✓", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRedeemPkg = null }) {
                    Text(if (ar) "إلغاء" else "Cancel")
                }
            }
        )
    }

    ui.lastRedeemedVoucher?.let { res ->
        AlertDialog(
            onDismissRequest = { vm.dismissRedeemedVoucher() },
            title = {
                Text(res.voucherTitle ?: (if (ar) "تم استبدال القسيمة 🎉" else "Voucher Redeemed 🎉"), fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(res.message, fontSize = 13.sp)
                    res.voucherCode?.let { code ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF22242C))
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(code, fontSize = 16.sp, fontWeight = FontWeight.Black, color = TwistGold)
                        }
                    }
                    res.voucherExpiry?.let { exp ->
                        Text("${if (ar) "صالح حتى" else "Valid till"}: $exp", fontSize = 11.sp, color = Color.Gray)
                    }
                }
            },
            confirmButton = {
                res.voucherCode?.let { code ->
                    Button(
                        onClick = {
                            clipboard.setText(AnnotatedString(code))
                            vm.dismissRedeemedVoucher()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = TwistGold, contentColor = Color.Black)
                    ) {
                        Text(if (ar) "📋 نسخ الكود" else "📋 Copy Code", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissRedeemedVoucher() }) {
                    Text(if (ar) "إغلاق" else "Close")
                }
            }
        )
    }

    if (showEditLimitDialog) {
        var limitInput by remember { mutableStateOf(ui.settings.monthlyUnitsLimit.toString()) }
        AlertDialog(
            onDismissRequest = { showEditLimitDialog = false },
            title = {
                Text(if (ar) "تعديل الحد الشهري للـ Units" else "Edit Monthly Units Limit", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (ar) "الحد الافتراضي في اتصالات هو 2000 Unit شهرياً:"
                        else "Default Etisalat monthly limit is 2000 Units:",
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = limitInput,
                        onValueChange = { limitInput = it.filter { ch -> ch.isDigit() } },
                        singleLine = true,
                        label = { Text(if (ar) "الحد الشهري" else "Monthly Limit") }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        limitInput.toIntOrNull()?.let { vm.updateMonthlyUnitsLimit(it) }
                        showEditLimitDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TwistGold, contentColor = Color.Black)
                ) {
                    Text(if (ar) "حفظ ✓" else "Save ✓", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditLimitDialog = false }) {
                    Text(if (ar) "إلغاء" else "Cancel")
                }
            }
        )
    }
}

@Composable
private fun CheckInsCard(checkIn: CheckInSummary, ar: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(TwistCardBg)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Check-ins", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TwistCoinBadge(16.dp)
                Text("${checkIn.earnedCoins}/${checkIn.totalCoins}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
        Text(
            if (ar) "سجلت دخول ${checkIn.daysCheckedIn} أيام هذا الشهر\nالعداد يتجدد شهرياً"
            else "You checked in ${checkIn.daysCheckedIn} days this month\nCounter resets monthly",
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.65f)
        )
        val displaySlots = if (checkIn.slots.isNotEmpty()) checkIn.slots else (1..7).map {
            CheckInSlot(it, if (it == 6) 155 else 15, it <= checkIn.daysCheckedIn, it == checkIn.daysCheckedIn)
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            displaySlots.forEach { slot ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (slot.claimed) "🔥" else " ", fontSize = 10.sp)
                    Column(
                        modifier = Modifier
                            .width(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF22242C))
                            .border(
                                if (slot.isCurrent) 1.5.dp else 1.dp,
                                if (slot.isCurrent) Color.White else Color.White.copy(alpha = 0.06f),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Day ${slot.position}", fontSize = 10.sp, color = Color.White.copy(alpha = 0.75f))
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            TwistCoinBadge(14.dp)
                            Text("${slot.coins}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            if (slot.claimed) {
                                Text("✔", fontSize = 9.sp, color = TwistEmerald, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        Text("🔥 ${checkIn.streak} ${if (ar) "أيام متتالية" else "days streak"}", fontSize = 11.sp, color = Color.White.copy(alpha = 0.8f))
    }
}

@Composable
private fun StreamsCard(stream: StreamSummary, ar: Boolean) {
    val pct = (stream.current.toFloat() / 250f).coerceIn(0f, 1f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(TwistCardBg)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Streams", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TwistCoinBadge(16.dp)
                Text("${stream.earnedCoins}/${stream.maxCoins}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
        Text(
            if (ar) "استمعت إلى ${stream.current} تراك هذا الشهر" else "You listened to ${stream.current} tracks this month",
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.65f)
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(50, 100, 150, 200, 250).forEach { m ->
                Text("🎧 $m", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
        LinearProgressIndicator(
            progress = { pct },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
            color = Color.White,
            trackColor = Color.White.copy(alpha = 0.2f)
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(100, 200, 300, 400, 500).forEach { reward ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF22242C))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    TwistCoinBadge(11.dp)
                    Text("$reward", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
        Text(if (ar) "العداد يتجدد شهرياً" else "Counter resets monthly", fontSize = 10.sp, color = Color.White.copy(alpha = 0.5f))
    }
}

@Composable
private fun QuestGridCard(title: String, subtitle: String, quests: List<QuestItem>, ar: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(TwistCardBg)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(subtitle, fontSize = 11.sp, color = Color.White.copy(alpha = 0.6f))
        }
        ThreeColQuestGrid(quests, ar)
    }
}

@Composable
private fun DailyActivitiesCard(music: List<QuestItem>, more: List<QuestItem>, ar: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(TwistCardBg)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column {
            Text(if (ar) "الأنشطة اليومية" else "Daily activities", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(if (ar) "تفاعل لجمع الكوينز!" else "Engage to collect coins!", fontSize = 11.sp, color = Color.White.copy(alpha = 0.6f))
        }
        if (music.isNotEmpty()) {
            Text("🎵 Music Quests", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f))
            ThreeColQuestGrid(music, ar)
        }
        if (more.isNotEmpty()) {
            Text("⊞ & More Quests", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f))
            ThreeColQuestGrid(more, ar)
        }
    }
}

@Composable
fun ThreeColQuestGrid(quests: List<QuestItem>, ar: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        quests.chunked(3).forEach { rowItems ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { q ->
                    QuestTileItem(q, ar, Modifier.weight(1f))
                }
                repeat(3 - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun QuestTileItem(q: QuestItem, ar: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(TwistTileBg)
            .border(1.dp, if (q.rewarded) TwistEmerald.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.05f), RoundedCornerShape(14.dp))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(HexagonShape)
                .background(if (q.locked) Color.DarkGray else TwistBlueHex),
            contentAlignment = Alignment.Center
        ) {
            val imgUrl = if (q.rewarded || !q.locked) q.activeImageUrl else q.inactiveImageUrl
            if (!imgUrl.isNullOrBlank()) {
                AsyncImage(
                    model = imgUrl,
                    contentDescription = q.title,
                    modifier = Modifier.size(30.dp),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text(if (q.rewarded) "✅" else "⚡", fontSize = 18.sp)
            }
        }
        Text(
            text = q.title,
            fontSize = 10.sp,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            lineHeight = 13.sp,
            modifier = Modifier.height(26.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            TwistCoinBadge(12.dp)
            Text("${q.coins} ${if (ar) "كوينز" else "coins"}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

@Composable
private fun RedeemPkgCard(pkg: RedeemPackage, canAfford: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(TwistTileBg)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .clickable(enabled = canAfford) { onClick() }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.height(48.dp), contentAlignment = Alignment.Center) {
            if (!pkg.imageUrl.isNullOrBlank()) {
                AsyncImage(model = pkg.imageUrl, contentDescription = pkg.title, modifier = Modifier.height(38.dp), contentScale = ContentScale.Fit)
            } else {
                Text(pkg.brand, fontSize = 14.sp, fontWeight = FontWeight.Black, color = Color.White)
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color.White.copy(alpha = 0.14f))
        Text(pkg.title, fontSize = 11.sp, color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TwistCoinBadge(14.dp)
            Text("${pkg.coins} coins", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (canAfford) Color.White else Color.White.copy(alpha = 0.45f))
        }
    }
}

@Composable
private fun HistoryCard(
    subTab: Int,
    onSubTabChange: (Int) -> Unit,
    transactions: List<HistoryTransaction>,
    vouchers: List<VoucherItem>,
    hasMore: Boolean,
    isRefreshing: Boolean,
    onLoadMore: () -> Unit,
    onCopyCode: (String) -> Unit,
    ar: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(TwistCardBg)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color(0xFF22242C)).padding(4.dp)
        ) {
            listOf(if (ar) "⇄ المعاملات" else "⇄ Transactions", if (ar) "% قسائمي" else "% My vouchers").forEachIndexed { idx, txt ->
                val sel = subTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(if (sel) Color.White else Color.Transparent)
                        .clickable { onSubTabChange(idx) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(txt, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) Color.Black else Color.White.copy(alpha = 0.75f))
                }
            }
        }

        if (subTab == 0) {
            if (transactions.isEmpty()) {
                Text(if (ar) "لا توجد معاملات بعد" else "No transactions yet", fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f))
            } else {
                transactions.forEach { tx ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                            TwistCoinBadge(22.dp)
                            Column {
                                Text(tx.title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                if (tx.gainedOn.isNotBlank()) {
                                    val datePrefix = if (tx.isSpend) {
                                        if (ar) "تم الاستبدال في" else "Spent on"
                                    } else {
                                        if (ar) "تم الكسب في" else "Gained on"
                                    }
                                    Text("$datePrefix ${tx.gainedOn}", fontSize = 10.sp, color = Color.White.copy(alpha = 0.55f))
                                }
                                if (tx.validTill.isNotBlank()) {
                                    Text("${if (ar) "صالح حتى" else "Valid till"} ${tx.validTill}", fontSize = 10.sp, color = Color.White.copy(alpha = 0.55f))
                                }
                            }
                        }
                        Text("${tx.coins} coins", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (tx.isSpend) TwistRose else Color.White)
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
                }
                if (hasMore) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onLoadMore,
                        enabled = !isRefreshing,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text(if (ar) "⬇️ تحميل معاملات أقدم" else "⬇️ Load Older Transactions", fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            if (vouchers.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("%", fontSize = 24.sp, color = Color.White.copy(alpha = 0.5f), fontWeight = FontWeight.Bold)
                    Text(if (ar) "لا توجد قسائم مستبدلة بعد" else "No vouchers redeemed yet", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(
                        if (ar) "استخدم كوينز تويست لاستبدال قسائم من شركائنا" else "Use your Twist Coins to redeem vouchers from our partners",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.55f),
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                vouchers.forEach { v ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(v.title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            if (v.code.isNotBlank()) {
                                Text("Code: ${v.code}", fontSize = 11.sp, color = TwistGold, fontWeight = FontWeight.SemiBold)
                            }
                            if (v.expiry.isNotBlank()) {
                                Text("${if (ar) "صالح حتى" else "Expires"}: ${v.expiry}", fontSize = 10.sp, color = Color.White.copy(alpha = 0.6f))
                            }
                        }
                        if (v.code.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(TwistGold.copy(alpha = 0.16f))
                                    .clickable { onCopyCode(v.code) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(if (ar) "📋 نسخ" else "📋 Copy", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TwistGold)
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
                }
            }
        }
    }
}

@Composable
private fun MonthlyUnitsCard(
    summary: MonthlyUnitsSummary,
    ar: Boolean,
    onEditLimit: () -> Unit
) {
    val barColor = when {
        summary.progress >= 1f -> TwistRose
        summary.progress >= 0.8f -> TwistGold
        else -> TwistEmerald
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(TwistCardBg)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    if (ar) "📶 حد سحب اتصالات الشهري" else "📶 Monthly Etisalat Units",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                if (summary.monthLabel.isNotBlank()) {
                    Text(summary.monthLabel, fontSize = 10.sp, color = Color.White.copy(alpha = 0.55f))
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.1f))
                    .clickable { onEditLimit() }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    if (ar) "⚙️ الحد: ${summary.limitUnits}" else "⚙️ Limit: ${summary.limitUnits}",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
        }

        LinearProgressIndicator(
            progress = { summary.progress },
            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50)),
            color = barColor,
            trackColor = Color.White.copy(alpha = 0.16f)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (ar) "المسحوب: ${summary.usedUnits} / ${summary.limitUnits} Unit"
                else "Used: ${summary.usedUnits} / ${summary.limitUnits} Units",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.85f)
            )
            Text(
                if (ar) "المتبقي: ${summary.remainingUnits} Unit"
                else "Left: ${summary.remainingUnits} Units",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = barColor
            )
        }
    }
}
