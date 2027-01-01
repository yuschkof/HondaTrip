package io.hondatrip

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.AtomicFile
import java.io.*
import java.util.UUID

internal fun DataOutputStream.writeDiaryData(d: DiaryData) {
    writeInt(d.revision)
    writeUTF(d.preset)
    writeBoolean(d.partial)
    writeInt(d.misses)
    writeInt(d.groups.size)
    d.groups.forEach(::writeUTF)
    writeInt(d.stats.size)
    d.stats.forEach { (k,s) -> writeUTF(k); writeDouble(s.value); writeInt(s.count); writeDouble(s.p90) }
    writeInt(d.events.size)
    for (e in d.events) {
        writeLong(e.ms); writeUTF(e.key); writeDouble(e.value)
        for (x in listOf(e.temp,e.torque,e.rpm,e.volts)) {
            writeBoolean(x!=null)
            if (x!=null) writeDouble(x)
        }
        writeBoolean(e.confirmed)
    }
    writeInt(d.files.size)
    for (f in d.files) { writeUTF(f.name); writeLong(f.first); writeLong(f.last) }
}

private fun DataInputStream.sizeUpTo(limit: Int)=readInt().also { require(it in 0..limit) }
internal fun validDiaryFile(name: String)=name.startsWith("FK2-") && name.endsWith(".csv") &&
    name.length<=255 && name.none { it=='/' || it=='\\' || it.isISOControl() }

private val keyPattern=Regex("[A-Za-z0-9.]{1,40}")
internal fun DataInputStream.readDiaryData(): DiaryData {
    fun finite()=readDouble().also { require(it.isFinite()) }
    fun optional()=if (readBoolean()) finite() else null
    val rev=sizeUpTo(DIARY_VERSION)
    val preset=readUTF()
    val partial=readBoolean()
    val misses=sizeUpTo(Int.MAX_VALUE)
    val groups=List(sizeUpTo(256)) { readUTF() }.toSet()
    val stats=mutableMapOf<String,DiaryStat>()
    repeat(sizeUpTo(512)) {
        val key=readUTF()
        require(key.matches(keyPattern))
        stats[key]=DiaryStat(finite(),sizeUpTo(Int.MAX_VALUE),finite())
    }
    val events=List(sizeUpTo(512)) {
        DiaryEvent(readLong(),readUTF(),finite(),optional(),optional(),optional(),optional(),readBoolean())
    }
    val files=List(sizeUpTo(1024)) {
        DiaryFile(readUTF().also { require(validDiaryFile(it)) },readLong(),readLong())
    }
    return DiaryData(stats,events,files,groups,preset,partial,misses,rev)
}

internal data class ServiceMark(
    val time: Long, val kind: String, val km: Int?, val note: String, val id: String=UUID.randomUUID().toString()
)
internal data class DiaryBook(val entries: List<HealthEntry>,val marks: List<ServiceMark> = emptyList())
internal const val DEFAULT_CAR="Civic FK2"
internal const val SIM_CAR="ELM327 DEV"
internal fun Context.diaryCar(): String =
    getSharedPreferences("display",Context.MODE_PRIVATE).getString("diaryVehicle",null) ?: DEFAULT_CAR

// A backup contains summaries for one vehicle. No raw CAN frames, VIN, Bluetooth identifiers or paths.
internal fun DiaryBook.backup(out: OutputStream) {
    DataOutputStream(out.buffered()).use { s ->
        s.writeUTF("H-Shift diary 1")
        s.writeInt(marks.size)
        for (m in marks) {
            s.writeUTF(m.id); s.writeLong(m.time); s.writeUTF(m.kind); s.writeInt(m.km ?: -1); s.writeUTF(m.note)
        }
        writeHealthJournal(s,entries)
    }
}

private class LimitedDiaryInput(input: InputStream): FilterInputStream(input) {
    private var remaining=64*1024*1024
    override fun read(): Int {
        require(remaining>0)
        remaining--
        return super.read()
    }
    override fun read(b: ByteArray,off: Int,len: Int): Int {
        require(remaining>0)
        val n=super.read(b,off,minOf(len,remaining))
        if (n>0) remaining-=n
        return n
    }
}

internal fun readDiaryBackup(input: InputStream): DiaryBook=DataInputStream(LimitedDiaryInput(input).buffered()).use { s ->
    require(s.readUTF()=="H-Shift diary 1")
    val marks=List(s.sizeUpTo(10000)) {
        val id=s.readUTF()
        ServiceMark(s.readLong(),s.readUTF(),s.readInt().takeIf { it>=0 },s.readUTF(),id).also {
            require(it.time in 1..4102444800000L && it.kind.length<=32 && it.note.length<=300 && id.length<=255)
        }
    }
    val rows=readHealthJournal(s)
    for (e in rows) {
        require(e.source in setOf("csv","live") && e.id.length<=255 && e.timeMs in 1..4102444800000L && e.durationSec>=0)
        require(e.diary.events.all { it.ms in e.timeMs..(e.timeMs+e.durationSec*1000L+1000) })
    }
    DiaryBook(rows,marks)
}

internal fun sameTrip(a: HealthEntry,b: HealthEntry): Boolean {
    if (a.id==b.id || a.timeMs==b.timeMs && a.durationSec==b.durationSec) return true
    if (a.diary.files.any { f -> b.diary.files.any { it.name==f.name || it.first==f.first && it.last==f.last } }) return true
    if (a.source==b.source) return false
    val live=if (a.source=="live") a else b
    val csv=if (a.source=="csv") a else b
    if (live.diary.revision==0) return kotlin.math.abs(live.timeMs-csv.timeMs)<=10000 &&
        kotlin.math.abs(live.durationSec-csv.durationSec)<=5
    return csv.timeMs>=live.timeMs && csv.timeMs+csv.durationSec*1000L<=live.timeMs+live.durationSec*1000L+999
}

internal fun canUpgrade(old: HealthEntry,next: HealthEntry)=old.diary.revision<next.diary.revision &&
    (old.diary.files.size<=1 || sameRecordingParts(old.diary.files,next.diary.files)) &&
    !next.diary.partial && kotlin.math.abs(old.timeMs-next.timeMs)<=5000 &&
    kotlin.math.abs(old.durationSec-next.durationSec)<=5

internal fun sameRecordingParts(original: List<DiaryFile>,parsed: List<DiaryFile>): Boolean {
    if(original.size!=parsed.size) return false
    val ordered=original.sortedBy { it.first }
    if(ordered.zipWithNext().any { (a,b) -> a.last>b.first }) return false
    return ordered.zip(parsed.sortedBy { it.first }).all { (a,b) ->
        a.name==b.name && kotlin.math.abs(a.first-b.first)<=5000 && kotlin.math.abs(a.last-b.last)<=5000
    }
}

internal object DiaryStore {
    private fun SQLiteDatabase.putTrip(car: String,e: HealthEntry) {
        val bytes=ByteArrayOutputStream()
        writeHealthJournal(bytes,listOf(e))
        execSQL("INSERT OR REPLACE INTO trips(car,id,stamp,body) VALUES(?,?,?,?)",
            arrayOf(car,e.id,e.timeMs,bytes.toByteArray()))
    }
    private fun SQLiteDatabase.putMark(car: String,m: ServiceMark) {
        execSQL("INSERT OR IGNORE INTO service(car,id,stamp,kind,km,note) VALUES(?,?,?,?,?,?)",
            arrayOf(car,m.id,m.time,m.kind,m.km,m.note))
    }
    @Synchronized private fun <T> access(ctx: Context,body: SQLiteDatabase.()->T): T {
        val file=File(ctx.noBackupFilesDir,"diary.db")
        return SQLiteDatabase.openOrCreateDatabase(file,null).use { db ->
            db.beginTransaction()
            try {
                if (db.version==0) {
                    db.execSQL("CREATE TABLE trips(car TEXT,id TEXT,stamp INTEGER,body BLOB,PRIMARY KEY(car,id))")
                    db.execSQL("CREATE TABLE service(car TEXT,id TEXT,stamp INTEGER,kind TEXT,km INTEGER,note TEXT,PRIMARY KEY(car,id))")
                    val old=AtomicFile(File(ctx.noBackupFilesDir,"health-journal.bin"))
                    val rows=try { old.openRead().buffered().use(::readHealthJournal) }
                    catch (e: FileNotFoundException) { if (old.baseFile.exists()) throw e else emptyList() }
                    for (e in rows) db.putTrip(DEFAULT_CAR,e)
                    db.version=1
                }
                check(db.version==1)
                db.body().also { db.setTransactionSuccessful() }
            } finally { db.endTransaction() }
        }
    }

    private fun SQLiteDatabase.entries(car: String?)=buildList {
        val where=if (car==null) "" else " WHERE car=?"
        rawQuery("SELECT body FROM trips$where ORDER BY stamp",car?.let { arrayOf(it) }).use { c ->
            while (c.moveToNext()) add(readHealthJournal(c.getBlob(0).inputStream()).single())
        }
    }

    fun save(ctx: Context,car: String,entry: HealthEntry)=access(ctx) { putTrip(car,entry) }
    fun mark(ctx: Context,car: String,m: ServiceMark)=access(ctx) {
        execSQL("INSERT OR REPLACE INTO service(car,id,stamp,kind,km,note) VALUES(?,?,?,?,?,?)",
            arrayOf(car,m.id,m.time,m.kind,m.km,m.note))
    }
    fun removeMark(ctx: Context,car: String,id: String)=access(ctx) {
        delete("service","car=? AND id=?",arrayOf(car,id))
    }
    fun cars(ctx: Context)=access(ctx) {
        val names=linkedSetOf(DEFAULT_CAR,ctx.diaryCar())
        rawQuery("SELECT car FROM trips UNION SELECT car FROM service",null).use { c ->
            while (c.moveToNext()) names+=c.getString(0)
        }
        names.toList()
    }
    fun read(ctx: Context,car: String)=access(ctx) {
        val marks=mutableListOf<ServiceMark>()
        rawQuery("SELECT stamp,kind,km,note,id FROM service WHERE car=? ORDER BY stamp DESC",arrayOf(car)).use { c ->
            while (c.moveToNext()) marks+=ServiceMark(c.getLong(0),c.getString(1),
                if (c.isNull(2)) null else c.getInt(2),c.getString(3),c.getString(4))
        }
        DiaryBook(entries(car),marks)
    }
    fun merge(ctx: Context,car: String,incoming: DiaryBook)=access(ctx) {
        val existing=entries(car).associateBy { it.id }.toMutableMap()
        var added=0
        for (e in incoming.entries) {
            val old=existing[e.id] ?: existing.values.find { sameTrip(it,e) }
            val next=when {
                old==null -> e
                canUpgrade(old,e) -> e.copy(id=old.id,source=old.source)
                old.diary.partial && !e.diary.partial && e.durationSec>=old.durationSec -> e.copy(id=old.id)
                else -> continue
            }
            existing[next.id]=next
            putTrip(car,next)
            added++
        }
        incoming.marks.forEach { putMark(car,it) }
        added
    }

    // Rebuild linked parts as one session, only for the car that owns them.
    private fun rebuild(ctx: Context,book: DiaryBook,decoder: Decoder): List<HealthEntry> {
        val dir=File(ctx.filesDir,"trips")
        return book.entries.mapNotNull { old ->
            if(old.diary.revision>=DIARY_VERSION || old.diary.partial) return@mapNotNull null
            val names=old.diary.files.sortedBy { it.first }.map { it.name }
                .ifEmpty { if(old.source=="csv") listOf(old.id) else emptyList() }
            if(names.isEmpty() || names.any { !validDiaryFile(it) }) return@mapNotNull null
            val parts=names.map { File(dir,it) }
            if(parts.any { !it.isFile }) return@mapNotNull null
            val next=parseTripHealthParts(parts,decoder) ?: return@mapNotNull null
            if(!canUpgrade(old,next)) return@mapNotNull null
            next.copy(id=old.id,source=old.source,diary=next.diary.copy(preset=old.diary.preset))
        }
    }

    fun upgrade(ctx: Context,car: String,book: DiaryBook,decoder: Decoder): DiaryBook {
        val updates=rebuild(ctx,book,decoder)
        if(updates.isEmpty()) return book
        merge(ctx,car,DiaryBook(updates))
        return read(ctx,car)
    }

    fun scan(ctx: Context,car: String,decoder: Decoder): Pair<Int,Int> {
        val updates=rebuild(ctx,read(ctx,car),decoder)
        // Claimed files, including old fragments, must never be imported as separate trips.
        val known=access(ctx) { entries(null) }.filter { !it.diary.partial }
            .flatMap { it.diary.files }.mapTo(mutableSetOf()) { it.name }
        val dir=File(ctx.filesDir,"trips")
        val candidates=dir.listFiles().orEmpty().filter { validDiaryFile(it.name) && it.name !in known }
        val rows=candidates.mapNotNull { parseTripHealthCsv(it,decoder) }
        return merge(ctx,car,DiaryBook(updates+rows)) to (candidates.size-rows.size)
    }
}
