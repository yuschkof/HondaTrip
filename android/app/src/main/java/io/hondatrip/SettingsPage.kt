package io.hondatrip

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri

@Composable internal fun PanelStyle(instruments: Boolean, select: (Boolean)->Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf("Civic",Ui.detailed).forEachIndexed { i,title ->
            SegmentedButton(selected=instruments==(i==0),onClick={ select(i==0) },
                shape=SegmentedButtonDefaults.itemShape(i,2)) { Text(title) }
        }
    }
}

@Composable private fun Setting(title: String,summary: String,external: Boolean=false,action: ()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=action)
        .heightIn(min=68.dp).padding(vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(title,style=MaterialTheme.typography.titleMedium)
            Small(summary)
        }
        if (external) Icon(painterResource(R.drawable.external),Ui.openBrowser,tint=muted)
        else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=muted)
    }
}

@Composable internal fun SettingsPage(instruments: Boolean, selectPanel: (Boolean)->Unit,
    autoRecord: Boolean, setAutoRecord: (Boolean)->Unit,
    mode: Mode, language: String, pace: Pace, priority: Priority, customGroups: Set<PollGroup>, honda: Boolean,
    hasAdapter: Boolean, sessionActive: Boolean,
    onCollect: ()->Unit, onProbe: ()->Unit, onSpeedTest: ()->Unit,
    editor: ()->Unit, polling: ()->Unit, appearance: ()->Unit, updates: Updates) {
    val context=LocalContext.current
    fun open(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW,url.toUri()))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context,Ui.noBrowser,Toast.LENGTH_LONG).show()
        }
    }
    val languageName=if (language=="en" || (language.isBlank() && english)) "English" else "Русский"
    val themeName=if (mode!=Mode.SYSTEM) mode.title else if (isSystemInDarkTheme()) Ui.dark else Ui.light
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=16.dp)) {
        Text(Ui.settings,Modifier.padding(top=6.dp,bottom=20.dp).semantics { heading() },
            style=MaterialTheme.typography.headlineSmall)
        Text(Ui.dashboardStyle,style=MaterialTheme.typography.titleSmall,color=blue)
        Spacer(Modifier.height(8.dp))
        PanelStyle(instruments,selectPanel)
        Spacer(Modifier.height(6.dp))
        Setting(Ui.myDashboard,Ui.arrangeSections,action=editor)
        HorizontalDivider()
        val estHz = "%.1f".format(uiLocale, estimatePollProfile(priority, customGroups).coreHz)
        Setting(Ui.pollPresetTitle,if (honda) "${priority.title} · ${Ui.shortHzPill(estHz)} · ${pace.title}" else pace.title,action=polling)
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().clickable(role=Role.Switch) { setAutoRecord(!autoRecord) }
            .heightIn(min=68.dp).padding(vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Text(Ui.autoRecord,style=MaterialTheme.typography.titleMedium)
                Small(Ui.autoRecordSummary)
            }
            Switch(checked=autoRecord,onCheckedChange=setAutoRecord)
        }
        HorizontalDivider()
        Setting(Ui.appearance,"$themeName · $languageName",action=appearance)
        Spacer(Modifier.height(20.dp))
        Text(Ui.diagnosticToolsSection,style=MaterialTheme.typography.titleSmall,color=blue)
        Spacer(Modifier.height(6.dp))
        if (!hasAdapter) Small(Ui.selectAdapterFirst)
        else if (sessionActive) Small(Ui.endTheCurrentSessionToPlay)
        else {
            Setting(Ui.collectUnverified,Ui.collectSavedHint,action=onCollect)
            HorizontalDivider()
            Setting(Ui.checkConnectionWhileParked,Ui.adapterVerifiedFk2,action=onProbe)
            HorizontalDivider()
            Setting(Ui.speedTest60S,pace.title,action=onSpeedTest)
        }
        Spacer(Modifier.height(20.dp))
        Text(Ui.updates,style=MaterialTheme.typography.titleSmall,color=blue)
        Spacer(Modifier.height(10.dp))
        UpdateSection(updates,::open)
        Spacer(Modifier.height(18.dp))
        HorizontalDivider()
        Setting(Ui.projectGithub,"yuschkof/HondaTrip",external=true) { open(PROJECT) }
        Setting(Ui.releaseHistory,"GitHub Releases",external=true) { open("$PROJECT/releases") }
    }
}

@Composable private fun UpdateSection(updates: Updates,open: (String)->Unit) {
    val result=updates.result
    val running=result==Update.Checking
    val failure=result==Update.Failed || result==Update.Limited
    val version=BuildConfig.VERSION_NAME + if (BuildConfig.DEBUG) " DEV" else ""
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("H-Shift $version",style=MaterialTheme.typography.titleMedium)
        Text(when (result) {
            Update.Idle -> Ui.manualChecks
            Update.Checking -> Ui.checkingRelease
            Update.Current -> Ui.upToDate
            Update.Failed -> Ui.updateFailed
            Update.Limited -> Ui.updateLimited
            is Update.Available -> Ui.available(result.version,"%.1f".format(uiLocale,result.size/1_000_000.0))
        },Modifier.semantics { liveRegion=LiveRegionMode.Polite },
            style=MaterialTheme.typography.bodySmall,color=if (failure) accent else muted)
        if (result is Update.Available) {
            if (BuildConfig.DEBUG) Small(Ui.devUpdate)
            Button(onClick={open(result.url)},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),
                shape=MaterialTheme.shapes.medium) { Text(Ui.downloadApk) }
        }
        OutlinedButton(onClick=updates::check,enabled=!running,
            modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),shape=MaterialTheme.shapes.medium) {
            if (running) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
            else Icon(Icons.Default.Refresh,null,Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (failure) Ui.retry else Ui.checkUpdates)
        }
    }
}
