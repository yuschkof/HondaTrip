package io.hondatrip

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

val blue @Composable get() = MaterialTheme.colorScheme.primary
val ink @Composable get() = MaterialTheme.colorScheme.onSurface
val muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val accent @Composable get() = MaterialTheme.colorScheme.error
val paper @Composable get() = MaterialTheme.colorScheme.background
val sheet @Composable get() = MaterialTheme.colorScheme.surface
val tint @Composable get() = MaterialTheme.colorScheme.secondaryContainer
val mint @Composable get() = if (paper.luminance() < .45f) Color(0xFF65E0CF) else Color(0xFF006F69)

private val typography = Typography(
    headlineSmall=TextStyle(fontSize=24.sp,lineHeight=30.sp,fontWeight=FontWeight.Bold,letterSpacing=(-.6).sp),
    titleLarge=TextStyle(fontSize=20.sp,lineHeight=26.sp,fontWeight=FontWeight.Bold,letterSpacing=(-.4).sp),
    titleMedium=TextStyle(fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold),
    bodySmall=TextStyle(fontSize=14.sp,lineHeight=20.sp),
    labelLarge=TextStyle(fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold)
)
private val shapes = Shapes(
    small=RoundedCornerShape(10.dp), medium=RoundedCornerShape(14.dp), large=RoundedCornerShape(20.dp)
)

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
            primary=Color(0xFFFF94B8), onPrimary=Color(0xFF530023), background=Color(0xFF101218),
            surface=Color(0xFF1C2029), onSurface=Color(0xFFF6F7FA), onSurfaceVariant=Color(0xFFB8BFCD),
            surfaceContainerHigh=Color(0xFF262B35), outlineVariant=Color(0xFF383F4C),
            secondaryContainer=Color(0xFF58263E), onSecondaryContainer=Color(0xFFFFC6D9))
        else -> lightColorScheme(
            primary=Color(0xFFB91252), onPrimary=Color.White, background=Color(0xFFF3F5F8),
            surface=Color.White, onSurface=Color(0xFF161B25), onSurfaceVariant=Color(0xFF525D70),
            surfaceContainerHigh=Color(0xFFF1F3F7), outlineVariant=Color(0xFFDDE1E8),
            secondaryContainer=Color(0xFFFFDFEA), onSecondaryContainer=Color(0xFF8C0A3D))
    }
    SideEffect {
        val window=(context as Activity).window
        WindowCompat.getInsetsController(window,window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme=colors,typography=typography,shapes=shapes,content=content)
}

@Composable internal fun Appearance(mode: Mode, dynamic: Boolean, change: (Mode,Boolean)->Unit, close: ()->Unit) {
    AlertDialog(onDismissRequest=close, title={ Text("Оформление") }, text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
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
