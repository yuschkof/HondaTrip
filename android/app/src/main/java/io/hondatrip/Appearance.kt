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
val mint @Composable get() = if (paper.luminance() < .45f) Color(0xFF5CDCC8) else Color(0xFF007268)
val mintContainer @Composable get() = if (paper.luminance() < .45f) Color(0x215CDCC8) else Color(0x1A007268)
val warnAmber @Composable get() = if (paper.luminance() < .45f) Color(0xFFF5B841) else Color(0xFF8A4F00)
val warnContainer @Composable get() = if (paper.luminance() < .45f) Color(0x26F5B841) else Color(0xFFFFF1D6)

@Composable internal fun M3Pill(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Surface(color = bg, shape = androidx.compose.foundation.shape.CircleShape, modifier = modifier) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, color = fg, fontWeight = FontWeight.SemiBold)
    }
}

@Composable internal fun M3IconBox(
    bg: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    fg: Color = blue,
    sizeDp: Int = 38,
    radiusDp: Int = 12,
    content: @Composable () -> Unit
) {
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(radiusDp.dp),
        modifier = Modifier.size(sizeDp.dp)) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

private val typography = Typography(
    headlineSmall=TextStyle(fontSize=24.sp,lineHeight=30.sp,fontWeight=FontWeight.Bold,letterSpacing=(-.5).sp),
    titleLarge=TextStyle(fontSize=20.sp,lineHeight=26.sp,fontWeight=FontWeight.Bold,letterSpacing=(-.4).sp),
    titleMedium=TextStyle(fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold,fontFeatureSettings="tnum"),
    titleSmall=TextStyle(fontSize=14.5.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,fontFeatureSettings="tnum"),
    bodySmall=TextStyle(fontSize=13.5.sp,lineHeight=19.sp,fontFeatureSettings="tnum"),
    labelLarge=TextStyle(fontSize=14.5.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,fontFeatureSettings="tnum"),
    labelMedium=TextStyle(fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold,fontFeatureSettings="tnum")
)
private val shapes = Shapes(
    small=RoundedCornerShape(12.dp), medium=RoundedCornerShape(16.dp), large=RoundedCornerShape(22.dp)
)

internal enum class Mode(private val titleText: () -> String) {
    SYSTEM({ Ui.systemDefault }), LIGHT({ Ui.light }), DARK({ Ui.dark });

    val title get() = titleText()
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
            primary=Color(0xFF87C8FF), onPrimary=Color(0xFF022B4B), background=Color(0xFF090F17),
            surface=Color(0xFF111C2A), onSurface=Color(0xFFF5F9FF), onSurfaceVariant=Color(0xFFAFBED0),
            surfaceContainerHigh=Color(0xFF101E30), surfaceContainer=Color(0xFF162333), outlineVariant=Color(0xFF304052),
            secondaryContainer=Color(0xFF193C5E), onSecondaryContainer=Color(0xFFACD9FF))
        else -> lightColorScheme(
            primary=Color(0xFF095EA6), onPrimary=Color.White, background=Color(0xFFF5F8FC),
            surface=Color.White, onSurface=Color(0xFF0C1B2D), onSurfaceVariant=Color(0xFF475870),
            surfaceContainerHigh=Color(0xFFECF4FD), surfaceContainer=Color(0xFFE7EFF8), outlineVariant=Color(0xFFD4DFEB),
            secondaryContainer=Color(0xFFDBEBFF), onSecondaryContainer=Color(0xFF095EA6))
    }
    SideEffect {
        val window=(context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window,window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme=colors,typography=typography,shapes=shapes,content=content)
}

@Composable internal fun Appearance(mode: Mode, dynamic: Boolean, language: String, select: (String)->Unit, change: (Mode,Boolean)->Unit, close: ()->Unit) {
    AlertDialog(onDismissRequest=close, title={ Text(Ui.appearance) }, text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(Ui.language, color=blue, style=MaterialTheme.typography.titleSmall)
            listOf("" to Ui.systemDefault, "ru" to "Русский", "en" to "English").forEach { (tag,label) ->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).selectable(language==tag, role=Role.RadioButton,
                    onClick={ select(tag) }),verticalAlignment=Alignment.CenterVertically) {
                    RadioButton(language==tag,onClick=null)
                    Text(label,Modifier.padding(start=14.dp))
                }
            }
            HorizontalDivider(Modifier.padding(vertical=10.dp))
            Text(Ui.theme, color=blue, style=MaterialTheme.typography.titleSmall)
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
                    Text(Ui.deviceColours,Modifier.weight(1f))
                    Switch(dynamic,{ change(mode,it) })
                }
            }
        }
    }, confirmButton={ TextButton(onClick=close) { Text(Ui.done) } })
}
