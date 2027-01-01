package io.hondatrip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

internal data class DiaryHeadline(val label: String,val state: DiaryState?=null,val notification: String?=null)

internal fun DiaryBook.headline(step: (DiaryMetric)->Double): DiaryHeadline? {
    val last=entries.lastOrNull() ?: return null
    if (last.diary.partial) return DiaryHeadline(diaryText("Неполная запись","Partial session"))
    val rows=entries.lastMonth()
    val previousEntries=entries.dropLast(1)
    val previousRows=previousEntries.lastMonth()
    var normal=0
    var alert: DiaryHeadline?=null
    var notification: String?=null
    var returning: String?=null
    for (m in diaryMetrics.values) {
        if (m.value(last)==null) continue
        val since=marks.firstOrNull { it.applies(m) }?.nextDay() ?: 0L
        val t=m.trend(rows,since,step(m),entries)
        if (t.lastId!=last.id) continue
        if (t.state==DiaryState.USUAL) normal++
        if (t.state.attention && (alert?.state ?: DiaryState.EMPTY)<t.state)
            alert=DiaryHeadline(m.changeText(t),t.state)
        if (t.state!=DiaryState.USUAL && t.state!=DiaryState.REPEATED) continue
        val previous=m.trend(previousRows,since,step(m),previousEntries)
        if (t.state==DiaryState.REPEATED && previous.state!=DiaryState.REPEATED && notification==null)
            notification=m.changeText(t)
        if (t.state==DiaryState.USUAL && previous.state==DiaryState.REPEATED && returning==null)
            returning=m.title+diaryText(" · снова как обычно"," · back in range")
    }
    alert?.let { return it.copy(notification=notification) }
    if (returning!=null) return DiaryHeadline(returning,notification=returning)
    return DiaryHeadline(if (normal>0) diaryText("В привычном диапазоне · $normal","Within range · $normal")
        else Ui.healthEntriesCount(entries.size))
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
    val message=diaryHeadline(car)?.notification ?: return
    manager.createNotificationChannel(NotificationChannel("diary",Ui.healthJournal,NotificationManager.IMPORTANCE_LOW))
    val pending=PendingIntent.getActivity(this,3,Intent(this,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
    manager.notify(3,Notification.Builder(this,"diary").setSmallIcon(android.R.drawable.stat_notify_sync)
        .setContentTitle("H-Shift · "+Ui.healthJournal).setContentText(message)
        .setContentIntent(pending).setAutoCancel(true).build())
}
