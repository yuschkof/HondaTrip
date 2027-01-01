package io.hondatrip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

internal data class DiaryHeadline(val label: String,val changed: Boolean)

internal fun DiaryBook.headline(step: (DiaryMetric)->Double): DiaryHeadline? {
    val last=entries.lastOrNull() ?: return null
    if (last.diary.partial) return DiaryHeadline(diaryText("Неполная запись","Partial session"),false)
    var normal=0
    var returning: DiaryMetric?=null
    var repeated: DiaryMetric?=null
    for (m in diaryMetrics.values) {
        if (m.descriptive || m.value(last)==null) continue
        val since=marks.firstOrNull { it.applies(m) }?.nextDay() ?: 0L
        val t=m.trend(entries,since,step(m))
        if (t.points.lastOrNull()?.first?.id!=last.id || t.base==null) continue
        if (t.state==DiaryState.USUAL) normal++
        if (t.state!=DiaryState.USUAL && t.state!=DiaryState.REPEATED) continue
        val previous=m.trend(entries.dropLast(1),since,step(m))
        if (t.state==DiaryState.REPEATED) {
            if (previous.state!=DiaryState.REPEATED)
                return DiaryHeadline(m.title+" · "+m.format(t.delta,true),true)
            if (repeated==null) repeated=m
        } else if (previous.state==DiaryState.REPEATED && returning==null) returning=m
    }
    if (returning!=null) return DiaryHeadline(returning.title+diaryText(" · снова как обычно"," · back in range"),true)
    if (repeated!=null) return DiaryHeadline(repeated.title+" · "+DiaryState.REPEATED.label(),false)
    return DiaryHeadline(if (normal>0) diaryText("В привычном диапазоне · $normal","Within range · $normal")
        else Ui.healthEntriesCount(entries.size),false)
}

internal fun Context.diaryHeadline(car: String): DiaryHeadline? {
    val prefs=getSharedPreferences("diary",Context.MODE_PRIVATE)
    return DiaryStore.read(this,car).headline { m ->
        prefs.getString("step.$car.${m.key}",null)?.toDoubleOrNull() ?: m.minChange
    }
}

internal fun Context.notifyDiary(car: String) {
    if (car==SIM_CAR || !getSharedPreferences("diary",Context.MODE_PRIVATE).getBoolean("notify",false)) return
    val manager=getSystemService(NotificationManager::class.java)
    if (android.os.Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
        != android.content.pm.PackageManager.PERMISSION_GRANTED) return
    if (!manager.areNotificationsEnabled()) return
    val summary=diaryHeadline(car)?.takeIf { it.changed } ?: return
    manager.createNotificationChannel(NotificationChannel("diary",Ui.healthJournal,NotificationManager.IMPORTANCE_LOW))
    val pending=PendingIntent.getActivity(this,3,Intent(this,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
    manager.notify(3,Notification.Builder(this,"diary").setSmallIcon(android.R.drawable.stat_notify_sync)
        .setContentTitle("H-Shift · "+Ui.healthJournal).setContentText(summary.label)
        .setContentIntent(pending).setAutoCancel(true).build())
}
