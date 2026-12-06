package com.twisthelper.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twisthelper.app.ui.theme.*
import com.twisthelper.app.ui.viewmodel.MainUiState
import com.twisthelper.app.ui.viewmodel.MainViewModel

@Composable
fun LanguageScreen(onSelect: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(TwistNavyTop, TwistNavyMid, TwistDarkBg)))
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("🎵", fontSize = 52.sp)
        Spacer(Modifier.height(12.dp))
        Text("Twist Music Helper", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(6.dp))
        Text(
            "اختر لغتك المفضلة • Choose your language",
            fontSize = 13.sp,
            color = Color.White.copy(alpha = 0.7f),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(32.dp))

        LanguageChoiceCard("🇪🇬", "العربية", "واجهة عربية كاملة (RTL)") { onSelect("ar") }
        Spacer(Modifier.height(14.dp))
        LanguageChoiceCard("🇬🇧", "English", "Full English Interface (LTR)") { onSelect("en") }
    }
}

@Composable
private fun LanguageChoiceCard(flag: String, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(TwistCardBg)
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(flag, fontSize = 28.sp)
            Column {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(subtitle, fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f))
            }
        }
        Text("➔", fontSize = 18.sp, color = Color(0xFF60A5FA), fontWeight = FontWeight.Bold)
    }
}

@Composable
fun LoginScreen(ui: MainUiState, vm: MainViewModel) {
    val ar = ui.settings.language == "ar"
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(TwistNavyTop, TwistNavyMid, TwistDarkBg)))
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { vm.toggleLanguage() }) {
                Text("🌐 ${if (ar) "English" else "العربية"}", color = Color.White)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            if (ar) "تسجيل الدخول" else "Sign In",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (ar) "أدخل رقم هاتفك المسجل في Twist Music. يتم إرسال الطلبات مباشرة من جهازك."
            else "Enter your Twist Music phone number. All API calls run directly from your phone.",
            fontSize = 13.sp,
            color = Color.White.copy(alpha = 0.72f)
        )
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = ui.phoneInput,
            onValueChange = { vm.updatePhoneInput(it) },
            label = { Text(if (ar) "رقم الهاتف (01XXXXXXXXX)" else "Phone Number (01XXXXXXXXX)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        )
        if (!ui.errorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(ui.errorMessage, color = TwistRose, fontSize = 12.sp)
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { vm.requestOtp(isResend = false) },
            enabled = !ui.isLoading,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
        ) {
            if (ui.isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp)
            } else {
                Text(if (ar) "إرسال كود التحقق (OTP)" else "Send Verification Code", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun OtpScreen(ui: MainUiState, vm: MainViewModel) {
    val ar = ui.settings.language == "ar"
    val canResend = ui.otpCooldownSec <= 0 && !ui.isLoading
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(TwistNavyTop, TwistNavyMid, TwistDarkBg)))
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            if (ar) "تأكيد رمز التحقق" else "Verify OTP Code",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (ar) "تم إرسال كود SMS إلى +${ui.phoneInput}" else "An SMS code was sent to +${ui.phoneInput}",
            fontSize = 13.sp,
            color = Color(0xFF93C5FD)
        )
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = ui.otpCodeInput,
            onValueChange = { vm.updateOtpInput(it) },
            label = { Text(if (ar) "أدخل الكود (4 أو 6 أرقام)" else "Enter 4 or 6 digit code") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        )
        if (!ui.errorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(ui.errorMessage, color = TwistRose, fontSize = 12.sp)
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { vm.verifyOtp() },
            enabled = !ui.isLoading,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
        ) {
            if (ui.isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp)
            } else {
                Text(if (ar) "تأكيد ودخول" else "Verify & Sign In", fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = { vm.requestOtp(isResend = true) },
            enabled = canResend,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            val txt = if (canResend) {
                if (ar) "🔄 إعادة إرسال الكود" else "🔄 Send Again"
            } else {
                if (ar) "⏳ إعادة الإرسال خلال ${ui.otpCooldownSec} ث" else "⏳ Send again in ${ui.otpCooldownSec}s"
            }
            Text(txt, color = if (canResend) Color.White else Color.White.copy(alpha = 0.45f))
        }
    }
}
