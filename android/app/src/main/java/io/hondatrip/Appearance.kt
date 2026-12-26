package io.hondatrip

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

val blue @Composable get() = MaterialTheme.colorScheme.primary
val ink @Composable get() = MaterialTheme.colorScheme.onSurface
val muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val accent @Composable get() = MaterialTheme.colorScheme.error
val paper @Composable get() = MaterialTheme.colorScheme.background
val sheet @Composable get() = MaterialTheme.colorScheme.surface
val tint @Composable get() = blue.copy(alpha=.11f)
val mint @Composable get() = if (paper.luminance() < .45f) Color(0xFF6CE6CB) else Color(0xFF007567)

internal enum class Mode(val title: String) {
    SYSTEM("Как на устройстве"), LIGHT("Светлая"), DARK("Тёмная")
}

@Composable internal fun TripTheme(mode: Mode, dynamic: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (mode) {
        Mode.SYSTEM -> isSystemInDarkTheme()
        Mode.LIGHT -> false
        Mode.DARK -> true
    }
    val colors = when {
        dynamic && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(
            primary=Color(0xFFFFAAC9), onPrimary=Color(0xFF590128), background=Color(0xFF131216),
            surface=Color(0xFF211F25), onSurface=Color(0xFFF8F1F4), onSurfaceVariant=Color(0xFFC6BBC3),
            outlineVariant=Color(0xFF433C45), secondaryContainer=Color(0xFF57233D),
            onSecondaryContainer=Color(0xFFFFC4DA))
        else -> lightColorScheme(
            primary=Color(0xFFAD1959), onPrimary=Color.White, background=Color(0xFFF6F4F7),
            surface=Color.White, onSurface=Color(0xFF211D24), onSurfaceVariant=Color(0xFF685F6B),
            outlineVariant=Color(0xFFE8E2E8), secondaryContainer=Color(0xFFFFD9E8),
            onSecondaryContainer=Color(0xFF8D1348))
    }
    SideEffect {
        val window=(context as Activity).window
        WindowCompat.getInsetsController(window,window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme=colors,content=content)
}

@Composable internal fun Appearance(mode: Mode, dynamic: Boolean, change: (Mode,Boolean)->Unit, close: ()->Unit) {
    AlertDialog(onDismissRequest=close, title={ Text("Оформление") }, text={
        Column {
            Mode.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().heightIn(min=52.dp).selectable(mode==option,role=Role.RadioButton,
                    onClick={ change(option,dynamic) }),verticalAlignment=Alignment.CenterVertically) {
                    RadioButton(mode==option, onClick=null)
                    Text(option.title,Modifier.padding(start=14.dp))
                }
            }
            if (Build.VERSION.SDK_INT>=31) {
                HorizontalDivider(Modifier.padding(vertical=10.dp))
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Цвета устройства",Modifier.weight(1f))
                    Switch(dynamic,{ change(mode,it) })
                }
            }
        }
    }, confirmButton={ TextButton(onClick=close) { Text("Готово") } })
}
