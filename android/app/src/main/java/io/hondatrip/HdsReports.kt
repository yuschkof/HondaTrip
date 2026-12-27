package io.hondatrip

import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import javax.xml.parsers.DocumentBuilderFactory

internal data class HdsGroup(val system: String, val kind: String, val codes: List<String>)
internal data class HdsReport(
    val vehicle: String, val source: String, val time: LocalDateTime, val mileage: Int?,
    val groups: List<HdsGroup>, val fk2Year: Int?=null
) {
    val count get() = groups.sumOf { it.codes.size }
    val systems get() = groups.map { it.system }.distinct()
    fun previous(all: List<HdsReport>): HdsReport? {
        if (vehicle.isEmpty()) return null
        val candidates=all.filter { it.vehicle==vehicle && it.source==source && it.time<time &&
            it.systems.toSet()==systems.toSet() }
        val last=candidates.maxOfOrNull { it.time } ?: return null
        return candidates.singleOrNull { it.time==last }
    }
}

private val body=setOf("AC","METER","RLS","IMO","MICU")
private val supported=body+setOf("ABB","CANFI","i-SHIFT","SRS06","IPS")
private val dateFormat=DateTimeFormatter.ofPattern("ddMMuuuu").withResolverStyle(ResolverStyle.STRICT)
private val clock=DateTimeFormatter.ofPattern("HHmmss").withResolverStyle(ResolverStyle.STRICT)
private val vinPattern=Regex("[A-HJ-NPR-Z0-9]{17}")
private fun vehicle(raw: String): Pair<String,Int?> {
    val vin=raw.uppercase()
    require(vin.matches(vinPattern) && vin.toSet().size>1)
    return vehicleGroupHash(vin) to civicYear(vin)
}
private fun odometer(raw: String): Int? = when(raw) {
    "", "-1" -> null
    else -> raw.toInt().also { require(it in 0..9999999) }
}

private fun group(system: String,kind: String,values: List<Int>): HdsGroup {
    require(system in supported && values.size<=128)
    val codes=values.map { n ->
        require(n in 0..65535)
        when (system) {
            "ABB" -> (n and 255).toString(16).uppercase().padStart(2,'0')
            "IPS","SRS06" -> "HDS №$n"
            else -> {
                val raw=((n and 255) shl 8) or (n ushr 8)
                "PCBU"[raw ushr 14]+(raw and 0x3fff).toString(16).uppercase().padStart(4,'0')
            }
        }
    }
    return HdsGroup(system,kind,codes.distinct().sorted())
}

// AHC schema 2 distinguishes an absent status (empty) from a checked list without codes (-1).
private fun ahc(text: String): HdsReport {
    require("<!" !in text && text.count { it=='<' }<2500)
    val parser=DocumentBuilderFactory.newInstance().newDocumentBuilder()
    parser.setErrorHandler(DefaultHandler())
    val root=parser.parse(InputSource(StringReader(text))).documentElement
    fun Element.nodes(tag: String): List<Element> {
        val list=childNodes
        return (0 until list.length).mapNotNull { list.item(it) as? Element }.filter { it.tagName==tag }
    }
    fun Element.field(tag: String)=nodes(tag).single().textContent.trim()
    val head=root.nodes("Header").single()
    val check=root.nodes("AllDTCCheck").single()
    require(root.tagName=="Root" && head.field("Schema")=="1" && check.field("Schema")=="2")
    val whenRead=LocalDate.parse(head.field("Date"),dateFormat).atTime(LocalTime.parse(head.field("Time"),clock))
    val entries=check.nodes("System")
    require(entries.size in 1..64 && entries.distinctBy { it.field("System") }.size==entries.size)
    val groups=entries.flatMap { node ->
        val name=node.field("System")
        require(name in supported)
        listOf("ConfDTCs","PendDTCs","PermDTCs").mapNotNull { kind ->
            val s=node.field(kind)
            if (s.isEmpty()) null else group(name,kind,if (s=="-1") emptyList() else s.split(',').map { it.trim().toInt() })
        }
    }
    require(groups.isNotEmpty())
    val (id,year)=vehicle(head.field("VIN"))
    return HdsReport(id,"AHC",whenRead,odometer(head.field("ODO")),groups,year)
}

// DTC v1.5 mixes line-delimited metadata and little-endian binary fields. A count may contain LF.
private fun dtc(bytes: ByteArray): List<HdsReport> {
    val b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    fun line(): String {
        val start=b.position()
        while (b.get()!=10.toByte()) require(b.position()-start<=512)
        return String(bytes,start,b.position()-start-1,Charsets.ISO_8859_1).trimEnd('\r')
    }
    require(line()=="v1.5")
    val day=LocalDate.parse(line(),dateFormat)
    repeat(2) { line() }
    val (id,year)=vehicle(line())
    val odo=odometer(line())
    repeat(3) { line() }
    val qualifiers=b.int
    require(qualifiers in 0..32)
    repeat(qualifiers) { line(); line() }
    val reports=mutableListOf<HdsReport>()
    while (b.hasRemaining()) {
        require(reports.size<64 && line()=="DTCData")
        val size=b.int
        require(size in 8..65536)
        val time=day.atTime(LocalTime.parse(line(),clock))
        val system=line()
        val type=line()
        line()
        require(line().matches(Regex("[A-Fa-f0-9]{10,30}")))
        val groups=mutableListOf<HdsGroup>()
        fun read(name: String,kind: String) {
            val count=b.int
            require(count in -1..128)
            if (count>=0) groups+=group(name,kind,List(count) { b.int })
        }
        if (type=="BCAN") {
            require(system in body && b.int==1 && b.get()==10.toByte() && b.int==0)
            val end=b.position()+size
            require(b.int==body.size)
            repeat(body.size) {
                val name=line()
                require(name in body && line()==name && line().isEmpty())
                read(name,"ConfDTCs")
            }
            require(groups.map { it.system }.toSet()==body && b.int == -1 && b.position()==end)
        } else {
            require(system=="i-SHIFT" && type==system || system=="ABB" && type=="BOSCH ABS")
            require(b.long==0L)
            val end=b.position()+size
            read(system,"ConfDTCs")
            read(system,"PendDTCs")
            require(b.position()==end)
        }
        require(groups.isNotEmpty() && line()=="FreezeFrameMode" && b.int==0)
        reports+=HdsReport(id,"DTC",time,odo,groups,year)
    }
    require(reports.isNotEmpty())
    return reports
}

internal fun readHdsReports(input: InputStream): List<HdsReport> {
    val data=ByteArrayOutputStream()
    val buffer=ByteArray(4096)
    while (true) {
        val n=input.read(buffer)
        if (n<0) break
        require(n>0 && data.size()+n<=512*1024)
        data.write(buffer,0,n)
    }
    val bytes=data.toByteArray()
    if (bytes.firstOrNull()=='v'.code.toByte()) return dtc(bytes)
    val encoding=if (bytes.firstOrNull()==(-1).toByte() || bytes.firstOrNull()==(-2).toByte()) Charsets.UTF_16 else Charsets.UTF_8
    return listOf(ahc(String(bytes,encoding).removePrefix("\uFEFF")))
}
