package io.hondatrip

import java.io.IOException
import java.time.Instant

class Polling(
    private val decoder: Decoder, private val honda: Boolean, private val wire: Wire,
    private val clock: () -> Long, private val emit: (Sample) -> Unit,
    private val progress: (String) -> Unit,
    private val pace: Pace = Pace.NORMAL,
    private val priority: Priority = Priority.DAILY,
    private val vehicle: VehicleSession? = null,
    private val publishVehicle: () -> Unit = {},
    private val takeFaultRequest: () -> Boolean = { false }
) {
    private var target: Target? = null
    private var engine: Target? = null
    private var obdId: String? = null
    private val disabled = mutableSetOf<String>()
    private val failures = mutableMapOf<String,Int>()
    private var protocol = ""
    val canProtocol get()=protocol
    var hondaActive=false
        private set
    private var first = true

    private fun exchange(cmd: String, address: Target?, timeout: Long, parse: (String) -> Sample): Sample {
        val start = clock()
        val sent = Instant.now()
        val raw = try { wire.command(cmd,timeout) } catch (e: IOException) {
            emit(Sample(sent,Instant.now(),start,clock(),address?.tx.orEmpty(),address?.rx.orEmpty(),
                cmd,"",wire.partial,if (e.message=="Тайм-аут ELM") "TIMEOUT" else "DISCONNECTED"))
            throw e
        }
        val end = clock()
        val received = Instant.now()
        val result = parse(raw).copy(sent=sent,received=received,start=start,end=end,raw=raw)
        emit(result)
        return result
    }

    private fun at(cmd: String): String {
        val s = exchange(cmd,null,3500) { raw ->
            val lines = runCatching { Elm.lines(raw,cmd).joinToString("") }.getOrNull()
            val ok = when (cmd) {
                "ATZ","ATDPN" -> !lines.isNullOrEmpty()
                else -> lines=="OK"
            }
            Sample(Instant.EPOCH,Instant.EPOCH,0,0,"","",cmd,lines.orEmpty(),raw,
                if (ok) "OK" else "ELM отказал $cmd")
        }
        require(s.status=="OK") { s.status }
        return s.payload
    }

    private fun select(next: Target) {
        if (target==next) return
        if (next.tx.length==8 && target?.tx?.take(2)!="18") at("ATCP18")
        at("ATSH"+next.tx.takeLast(6))
        at("ATCRA"+next.rx)
        target=next
    }

    private fun read(q: String, validate: (Decoded) -> Unit = {}): Sample {
        check(allowed(q,honda,decoder))
        val d = if (q.startsWith("22")) decoder.dids.getValue(q.drop(2)) else null
        val dest = if (d==null) engine else Target(d.tx,d.rx)
        if (dest!=null) select(dest)
        val timeout = if (first) 15000L else 3000L
        first=false
        return exchange(q,dest,timeout) { raw ->
            var packet: Packet? = null
            var status = "OK"
            val data = try {
                val p = Elm.parse(raw,q,dest?.rx ?: obdId)
                packet = p
                if (q=="03") {
                    storedCodes(p.payload)
                    null
                } else if (q=="0100") {
                    supported(p.payload)
                    null
                } else decoder.decode(p.rx,p.payload,q).also(validate)
            } catch (e: RuntimeException) {
                status = "Не подтверждено • "+(e.message ?: "формат")
                null
            }
            Sample(Instant.EPOCH,Instant.EPOCH,0,0,dest?.tx ?: if (packet?.rx?.length==3) "7DF" else "18DB33F1",
                packet?.rx.orEmpty(),q,packet?.payload.orEmpty(),raw,status,data)
        }
    }

    // Private path: no raw or partial identity, calibration or freeze data enters either journal.
    private fun readVehicle(session: VehicleSession, active: () -> Boolean) {
        val ecu=checkNotNull(obdId)
        engine?.let(::select)
        session.process(ecu,publishVehicle) { query ->
            if (!active()) throw IOException("Сеанс завершён")
            check(allowed(query,honda,decoder,inspection=true))
            val start=clock()
            val raw=wire.command(query,3000L)
            Thread.sleep(pace.delay(clock()-start))
            Elm.parse(raw,query,ecu).payload
        }
    }

    fun run(probeOnly: Boolean, onReady: () -> Unit = {}, active: () -> Boolean) {
        progress("Настройка ELM327")
        listOf("ATZ","ATE0","ATL0","ATS0","ATH1","ATCAF1","ATCFC1","ATSP0").forEach { at(it) }
        progress("Проверка OBD-II • обороты")
        val rpm = read("010C")
        obdId = rpm.rx.takeIf { rpm.status=="OK" }
        val mask = read("0100")
        val source = listOf(rpm,mask).firstOrNull { it.status=="OK" }
            ?: error("Нет OBD по CAN • проверь зажигание и ELM")
        obdId = source.rx
        protocol = at("ATDPN").removePrefix("A")
        require(protocol in listOf("6","7","8","9")) { "Нужен ISO 15765 CAN • ELM $protocol" }
        val extended = protocol=="7" || protocol=="9"
        require(extended == (source.rx.length==8)) { "Не совпадает тип CAN" }
        val bus = "CAN "+(if (extended) "29" else "11")+" бит · "+(if (protocol in listOf("6","7")) "500" else "250")+" кбит/с"
        progress(bus)
        // Keep functional OBD polling on basic adapters. Pin its ECU when switching Honda headers.
        if (!probeOnly && vehicle!=null) {
            progress("Определение автомобиля")
            readVehicle(vehicle,active)
        }
        val identity=vehicle?.snapshot()?.identity
        val differentModel=identity?.maskedVin!=null && identity.model==null
        val useHonda = honda && extended && !differentModel
        val pids = if (mask.status=="OK" && mask.rx==source.rx) supported(mask.payload).toMutableList()
            else mutableListOf()
        if (rpm.status=="OK" && "010C" !in pids) pids += "010C"
        if (useHonda) {
            engine = physical(source.rx)
            val before = rpm.data?.values?.get("ECM_rpm")?.toDouble()
            val second = if ("010C" in pids) read("010C").data?.values?.get("ECM_rpm")?.toDouble() else null
            for (id in listOf("24D0","2480","2490","2610","2663")) {
                if (!active()) return
                progress("Проверка FK2 • $id")
                val result = try {
                    read("22$id") { decoded ->
                        val v = decoded.values
                        require(rpmMatches(before,second,(v["TCM_NEW"] ?: v["FI_NE"])?.toDouble())) {
                            "Обороты расходятся с OBD"
                        }
                    }
                } catch (e: IllegalArgumentException) {
                    // A clone may reject 29-bit headers or receive filtering.
                    if (e.message?.contains("ELM отказал")!=true) throw e
                    at("ATD")
                    listOf("ATE0","ATL0","ATS0","ATH1","ATCAF1","ATSP$protocol").forEach { at(it) }
                    engine=null
                    target=null
                    disabled += decoder.dids.keys.map { "22$it" }
                    break
                }
                if (result.data==null) disabled += "22$id"
            }
        }
        if (probeOnly) {
            progress("Проверка завершена • $bus")
            return
        }
        val queries = pids.toMutableList()
        if (useHonda) queries += decoder.dids.keys.map { "22$it" }
        val cadence = Cadence(pace)
        hondaActive=useHonda && engine!=null
        val rotation = if (hondaActive) {
            Rotation(emptyList(),pollPlan(queries,decoder,priority))
        } else {
            val (fast,slow) = pids.partition { it in listOf("010C","010D","0105") }
            Rotation(fast,slow)
        }
        onReady()
        val mode=if (hondaActive) priority.title else "Только OBD"
        progress("$mode · ${pace.title} · $bus")
        var consecutive = 0
        while (active()) {
            if (vehicle?.busy==true) {
                readVehicle(vehicle,active)
                val updated=vehicle.snapshot().identity
                if (hondaActive && updated?.maskedVin!=null && updated.model==null) {
                    disabled += decoder.dids.keys.map { "22$it" }
                    hondaActive=false
                    progress("Только OBD · VIN не соответствует FK2")
                }
                continue
            }
            if (takeFaultRequest()) {
                val fault=read("03")
                Thread.sleep(cadence.pace.delay(fault.end-fault.start))
                continue
            }
            val q = rotation.next(disabled) ?: error("Нет поддерживаемых групп")
            val result = read(q)
            if (result.data!=null) {
                consecutive=0
                failures.remove(q)
            } else {
                val n = (failures[q] ?: 0)+1
                failures[q]=n
                if (n>=2 || result.payload.startsWith("7F") || result.status.contains("Маска")) disabled+=q
                if (++consecutive>=12) error("Нет ответов • проверь адаптер и зажигание")
            }
            if (cadence.observe(result.data != null))
                progress("Бережный • автоматическое замедление после ошибок")
            Thread.sleep(cadence.pace.delay(result.end-result.start))
        }
    }
}
