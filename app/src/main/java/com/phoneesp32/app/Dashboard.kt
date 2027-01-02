package com.phoneesp32.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Black and navy field with the diagonal light bars from the reference design. */
@Composable
fun Backdrop(stripes: Boolean) = Canvas(Modifier.fillMaxSize()) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF02050D), Color(0xFF050C1E), Color(0xFF010309))))
    if (!stripes) return@Canvas
    val w = size.width
    val h = size.height
    fun bar(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, alpha: Float) {
        val a = Offset(x1 * w, y1 * h)
        val b = Offset(x2 * w, y2 * h)
        drawLine(accent.copy(alpha = alpha * 0.18f), a, b, width * w * 2.6f)
        drawLine(Brush.linearGradient(listOf(Blue.copy(alpha = alpha), accent.copy(alpha = alpha * 0.6f)), a, b), a, b, width * w)
    }
    bar(-0.05f, 0.165f, 0.27f, 0.02f, 0.050f, 0.9f)
    bar(1.05f, 0.08f, 0.87f, 0.18f, 0.012f, 0.8f)
    bar(1.05f, 0.76f, 0.62f, 0.97f, 0.045f, 0.85f)
    bar(-0.05f, 0.90f, 0.20f, 0.79f, 0.006f, 0.35f)
    val dark = Color(0xFF0D1B38)
    drawLine(dark, Offset(0.7f * w, 0f), Offset(w, 0.14f * h), 0.09f * w)
    drawLine(dark.copy(alpha = 0.7f), Offset(0f, 0.86f * h), Offset(0.28f * w, 0.74f * h), 0.03f * w)
}

@Composable
private fun Rule(modifier: Modifier) =
    Box(modifier.height(2.dp).drawBehind { drawRect(Brush.horizontalGradient(listOf(Color.Transparent, accent, Color.Transparent))) })

@Composable
private fun Tile(icon: Int, title: String, caption: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    BoxWithConstraints(
        modifier.aspectRatio(1f).drawBehind {
            val r = CornerRadius(26.dp.toPx())
            // Layered strokes make the outer glow without needing a blur, which older Android lacks.
            for (i in 6 downTo 1) drawRoundRect(accent.copy(alpha = 0.035f), cornerRadius = r, style = Stroke(i * 3.dp.toPx()))
        }.clip(shape).drawBehind {
            val r = CornerRadius(26.dp.toPx())
            drawRect(Brush.verticalGradient(listOf(Color(0xFF0B1A3A), Color(0xFF040A18), Color(0xFF07173A))))
            drawRoundRect(Brush.linearGradient(listOf(accent, Blue.copy(alpha = 0.35f), accent)), cornerRadius = r, style = Stroke(2.dp.toPx()))
            val tab = Path().apply {
                moveTo(size.width * 0.34f, size.height - 6.dp.toPx())
                lineTo(size.width * 0.66f, size.height - 6.dp.toPx())
                lineTo(size.width * 0.60f, size.height)
                lineTo(size.width * 0.28f, size.height)
                close()
            }
            drawPath(tab, Brush.horizontalGradient(listOf(Blue, accent)))
        }.clickable(role = Role.Button, onClickLabel = title, onClick = onClick)
    ) {
        val small = maxWidth < 150.dp
        Column(
            Modifier.fillMaxSize().padding(if (small) 8.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(painterResource(icon), null, Modifier.weight(1f).fillMaxWidth().padding(4.dp), contentScale = ContentScale.Fit)
            Text(title, color = Color.White, fontSize = if (small) 17.sp else 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(caption, color = Color(0xFFB6C2DA), fontSize = if (small) 11.sp else 13.sp, maxLines = 1, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
fun DashboardScreen(open: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painterResource(R.drawable.logo_header), "PE32C, Phone to ESP32 Configuration",
                Modifier.widthIn(max = if (landscape) 300.dp else 440.dp).fillMaxWidth().aspectRatio(720f / 465f)
            )
            Spacer(Modifier.height(20.dp))
            Column(Modifier.widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Tile(R.drawable.ic_usb, "USB OTG", "Access USB", Modifier.weight(1f)) { open("usb") }
                    Tile(R.drawable.ic_wifi, "Wi-Fi", "Manage Wi-Fi", Modifier.weight(1f)) { open("wifi") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Tile(R.drawable.ic_bluetooth, "Bluetooth", "Connect Devices", Modifier.weight(1f)) { open("bluetooth") }
                    Tile(R.drawable.ic_settings, "Settings", "App Preferences", Modifier.weight(1f)) { open("settings") }
                }
                Action("🎛  Control ESP32 live") { open("control") }
                Action("📡  ESP32 RF monitor") { open("esprf") }
            }
            Spacer(Modifier.height(28.dp))
            Row(Modifier.widthIn(max = 460.dp), verticalAlignment = Alignment.CenterVertically) {
                Rule(Modifier.weight(1f))
                Text(
                    "  CONFIGURE • CONNECT • CONTROL  ", color = Color(0xFF9FB0D0),
                    fontSize = 11.sp, letterSpacing = 1.5.sp, maxLines = 1
                )
                Rule(Modifier.weight(1f))
            }
        }
    }
}
