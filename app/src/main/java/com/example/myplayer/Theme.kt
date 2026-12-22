package com.example.myplayer

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Gold = Color(0xFFE8C469)
private val Night = Color(0xFF0A0E24)
private val Royal = Color(0xFF1E2A5E)
private val Ivory = Color(0xFFF4F1E8)

private val royalColors = darkColorScheme(
    primary = Gold,
    onPrimary = Night,
    secondaryContainer = Color(0xFF3A4478),
    onSecondaryContainer = Gold,
    background = Night,
    onBackground = Ivory,
    surface = Color.Transparent,
    onSurface = Ivory,
    onSurfaceVariant = Color(0xFFB9BCD0),
    surfaceContainer = Color(0xFF121838),
    outline = Color(0xFF6B7099)
)

@Composable
fun RoyalTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = royalColors) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Royal, Night)))) {
            content()
        }
    }
}

private const val EMAIL = "mohammaddd694@gmail.com"

@Composable
fun RoyalHeader() {
    val context = LocalContext.current
    var about by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "♛ Royal Player", Modifier.weight(1f),
            color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Bold
        )
        TextButton(onClick = { about = true }) { Text("حول") }
    }
    if (about) AlertDialog(
        onDismissRequest = { about = false },
        containerColor = Color(0xFF161D42),
        title = { Text("Royal Player", color = Gold) },
        text = {
            Text("الإصدار 1.0\n\n© 2026 محمد عيشان\nجميع الحقوق محفوظة\n\nللتواصل:\n$EMAIL")
        },
        confirmButton = {
            TextButton(onClick = {
                val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$EMAIL"))
                    .putExtra(Intent.EXTRA_SUBJECT, "Royal Player")
                runCatching { context.startActivity(mail) }
            }) { Text("مراسلة المطور") }
        },
        dismissButton = { TextButton(onClick = { about = false }) { Text("إغلاق") } }
    )
}
