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
    private val takeFaultRequest: () -> Boolean = { false },
    private val onFaults: (FaultRead) -> Unit = {},
    private val customGroups: Set<PollGroup> = defaultCustomGroups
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
        val fallbackVin: (() -> VehicleIdentity)? = if (honda && ecu.length == 8) {
            {
                if (!active()) throw IOException(Ui.sessionEnded)
                check(UnverifiedProbe.allowed("22F190"))
                val eng = engine ?: physical(ecu)
                select(eng)
                val start = clock()
                val raw = wire.command("22F190", 3000L)
                Thread.sleep(pace.delay(clock() - start))
                val payload = Elm.parse(UnverifiedProbe.stripPendingFrames(raw), "22F190", ecu).payload
                UnverifiedProbe.parseHondaVin(payload)
            }
        } else null
        session.process(ecu,publishVehicle,fallbackVin) { query ->
            if (!active()) throw IOException(Ui.sessionEnded)
            check(allowed(query,honda,decoder,inspection=true))
            engine?.let(::select)
            val start=clock()
            val raw=wire.command(query,3000L)
            Thread.sleep(pace.delay(clock()-start))
            Elm.parse(UnverifiedProbe.stripPendingFrames(raw),query,ecu).payload
        }
    }

    private fun exchangeReadOnly(q: String, dest: Target, timeout: Long = 3500L): Sample {
        check(UnverifiedProbe.allowed(q))
        select(dest)
        return exchange(q, dest, timeout) { raw ->
            var packet: Packet? = null
            var st = "OK"
            try {
                packet = Elm.parse(UnverifiedProbe.stripPendingFrames(raw), q, dest.rx)
            } catch (e: RuntimeException) {
                st = "Не подтверждено • " + (e.message ?: "формат")
            }
            Sample(Instant.EPOCH, Instant.EPOCH, 0, 0, dest.tx, packet?.rx.orEmpty(), q,
                packet?.payload.orEmpty(), raw, st, null)
        }
    }

    private fun readTcmPassportAndActuators(session: VehicleSession, active: () -> Boolean) {
        val dest = UnverifiedProbe.tcmTarget
        var fw = ""; var stamp = ""; var build = ""; var ecuId = ""
        var actuators: ActuatorSnapshot? = null
        if (active()) {
            val s = exchangeReadOnly("2224F0", dest)
            if (s.status == "OK") parseTcm24F0(s.payload)?.let { (f, st) -> fw = f; stamp = st }
        }
        if (active()) {
            val s = exchangeReadOnly("2224F8", dest)
            if (s.status == "OK") build = UnverifiedProbe.parseAsciiDid("24F8", s.payload).orEmpty()
        }
        if (active()) {
            val s = exchangeReadOnly("222400", dest)
            if (s.status == "OK") ecuId = UnverifiedProbe.parseEcuId2400(s.payload).orEmpty()
        }
        if (active()) {
            val s = exchangeReadOnly("2224D4", dest)
            if (s.status == "OK") actuators = parseActuator24D4(s.payload, s.received)
        }
        session.updateTcm(TcmPassport(fw, stamp, build, ecuId).takeIf { it.hasData }, actuators)
        publishVehicle()
    }

    internal fun readAllFaults(active: () -> Boolean): FaultRead {
        val fault = read("03")
        val engCodes = if (fault.status == "OK") runCatching { storedCodes(fault.payload) }.getOrNull() else null
        var engPending = emptyList<String>()
        val engTarget = engine
        if (engTarget != null && active()) {
            val s07 = exchangeReadOnly("07", engTarget, 3000L)
            if (s07.status == "OK") {
                UnverifiedProbe.parseModeDtc("47", s07.payload).getOrNull()?.let { engPending = it }
            }
        }
        var tcmConf: List<String>? = null
        var tcmPend: List<String>? = null
        var tcmErr = ""
        if (hondaActive && active()) {
            val dest = UnverifiedProbe.tcmTarget
            val s8 = exchangeReadOnly("190208", dest)
            val p8 = if (s8.status == "OK") UnverifiedProbe.parseUdsDtcs(s8.payload) else null
            if (p8?.isSuccess == true) tcmConf = p8.getOrThrow()
            else {
                val sFf = exchangeReadOnly("1902FF", dest)
                val pFf = if (sFf.status == "OK") UnverifiedProbe.parseUdsDtcs(sFf.payload) else null
                if (pFf?.isSuccess == true) tcmConf = pFf.getOrThrow()
                else tcmErr = p8?.exceptionOrNull()?.message ?: statusText(s8.status)
            }
            if (active()) {
                val s4 = exchangeReadOnly("190204", dest)
                val p4 = if (s4.status == "OK") UnverifiedProbe.parseUdsDtcs(s4.payload) else null
                if (p4?.isSuccess == true) tcmPend = p4.getOrThrow()
            }
        }
        return FaultRead(
            received = fault.received,
            ecu = fault.rx.ifEmpty { obdId.orEmpty() },
            codes = engCodes.orEmpty(),
            error = if (engCodes == null) statusText(fault.status) else "",
            pendingCodes = engPending,
            tcmConfirmed = tcmConf,
            tcmPending = tcmPend,
            tcmError = tcmErr
        )
    }

    // One-shot parked scan of Engine + i-SHIFT codes & ECU passports.
    fun scanFaults(active: () -> Boolean): FaultRead {
        progress(Ui.settingUpElm327)
        listOf("ATZ","ATE0","ATL0","ATS0","ATH1","ATCAF1","ATCFC1","ATSP0").forEach { at(it) }
        progress(Ui.checkingObdIiEngineSpeed)
        val rpm = read("010C")
        obdId = rpm.rx.takeIf { rpm.status=="OK" }
        val mask = read("0100")
        val source = listOf(rpm,mask).firstOrNull { it.status=="OK" }
            ?: error(Ui.noObdOverCanCheckIgnition)
        obdId = source.rx
        protocol = at("ATDPN").removePrefix("A")
        require(protocol in listOf("6","7","8","9")) { Ui.iso15765CanRequiredElm(protocol) }
        val extended = protocol=="7" || protocol=="9"
        engine = if (extended) physical(source.rx) else null
        hondaActive = honda && extended
        vehicle?.let { session ->
            if (active()) {
                progress(Ui.identifyingVehicle)
                readVehicle(session, active)
            }
            if (active()) {
                progress(Ui.checkingProbe("OBD"))
                session.request(VehicleTask.INSPECTION)
                readVehicle(session, active)
            }
            if (hondaActive && active()) {
                progress(Ui.checkingProbe("i-SHIFT"))
                runCatching { readTcmPassportAndActuators(session, active) }
            }
        }
        progress(Ui.readingCodes)
        val result = readAllFaults(active)
        onFaults(result)
        return result
    }

    fun run(probeOnly: Boolean, onReady: () -> Unit = {}, active: () -> Boolean) {
        progress(Ui.settingUpElm327)
        listOf("ATZ","ATE0","ATL0","ATS0","ATH1","ATCAF1","ATCFC1","ATSP0").forEach { at(it) }
        progress(Ui.checkingObdIiEngineSpeed)
        val rpm = read("010C")
        obdId = rpm.rx.takeIf { rpm.status=="OK" }
        val mask = read("0100")
        val source = listOf(rpm,mask).firstOrNull { it.status=="OK" }
            ?: error(Ui.noObdOverCanCheckIgnition)
        obdId = source.rx
        protocol = at("ATDPN").removePrefix("A")
        require(protocol in listOf("6","7","8","9")) { Ui.iso15765CanRequiredElm(protocol) }
        val extended = protocol=="7" || protocol=="9"
        require(extended == (source.rx.length==8)) { Ui.canTypeMismatch }
        val bus = "CAN "+(if (extended) "29" else "11")+Ui.canBits+(if (protocol in listOf("6","7")) "500" else "250")+Ui.kbitSuffix
        progress(bus)
        // Keep functional OBD polling on basic adapters. Pin its ECU when switching Honda headers.
        if (!probeOnly && vehicle!=null) {
            progress(Ui.identifyingVehicle)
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
                progress(Ui.checkingFk2(id))
                val result = try {
                    read("22$id") { decoded ->
                        val v = decoded.values
                        require(rpmMatches(before,second,(v["TCM_NEW"] ?: v["FI_NE"])?.toDouble())) {
                            Ui.engineSpeedDiffersFromObd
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
            progress(Ui.checkComplete(bus))
            return
        }
        val cadence = Cadence(pace)
        hondaActive=useHonda && engine!=null
        if (hondaActive && active()) {
            vehicle?.let { session -> runCatching { readTcmPassportAndActuators(session, active) } }
            if (priority in listOf(Priority.DAILY, Priority.SHIFT) && "2224D1" !in disabled && active()) {
                runCatching { read("2224D1") }
            }
        }
        val queries = if (hondaActive) {
            buildList {
                addAll(pids.filter { it in fk2AllowedObdPids })
                addAll(decoder.dids.keys.map { "22$it" })
                if (priority == Priority.CUSTOM && PollGroup.ACTUATORS_24D4 in customGroups) add("2224D4")
            }
        } else pids.toList()
        val rotation = if (hondaActive) {
            Rotation(emptyList(),pollPlan(queries,decoder,priority,customGroups))
        } else {
            val (fast,slow) = pids.partition { it in listOf("010C","010D","0105") }
            Rotation(fast,slow)
        }
        onReady()
        val mode=if (hondaActive) priority.title else Ui.obdOnly
        progress("$mode · ${pace.title} · $bus")
        var consecutive = 0
        var syncDue=clock()+30000
        var syncPending=false
        while (active()) {
            if (vehicle?.busy==true) {
                readVehicle(vehicle,active)
                val updated=vehicle.snapshot().identity
                if (hondaActive && updated?.maskedVin!=null && updated.model==null) {
                    disabled += decoder.dids.keys.map { "22$it" }
                    hondaActive=false
                    progress(Ui.obdOnlyVinDoesnTMatch)
                }
                continue
            }
            if (takeFaultRequest()) {
                val res = readAllFaults(active)
                onFaults(res)
                Thread.sleep(cadence.pace.delay(150L))
                continue
            }
            // Insert an occasional gearbox reading after 24D5, without
            // breaking the paired 2480/2610 requests or displacing a fast query.
            val q = if (syncPending && hondaActive && "2224D2" !in disabled) "2224D2"
                else rotation.next(disabled) ?: error(Ui.noSupportedGroups)
            syncPending=false
            val result = if (q == "2224D4") {
                val raw24d4 = exchangeReadOnly("2224D4", UnverifiedProbe.tcmTarget)
                if (raw24d4.status == "OK") {
                    parseActuator24D4(raw24d4.payload, raw24d4.received)?.let { snap ->
                        vehicle?.updateTcm(null, snap)
                        publishVehicle()
                    }
                }
                raw24d4
            } else read(q)
            val ok = if (q == "2224D4") result.status == "OK" else result.data != null
            if (ok) {
                consecutive=0
                failures.remove(q)
            } else {
                val n = (failures[q] ?: 0)+1
                failures[q]=n
                if (n>=2 || result.payload.startsWith("7F") || result.status.contains("Маска")) disabled+=q
                if (++consecutive>=12) error(Ui.noResponseCheckAdapterAndIgnition)
            }
            if (!ok || q=="2224D2") syncDue=clock()+30000
            if (ok && priority==Priority.DAILY && q=="2224D5" && clock()>=syncDue &&
                "2224D2" in queries && cadence.pace!=Pace.CALM) syncPending=true
            if (cadence.observe(ok))
                progress(Ui.gentleAutomaticallySlowedAfterErrors)
            Thread.sleep(cadence.pace.delay(result.end-result.start))
        }
    }

    // One-shot parked read-only collector for unverified OBD-II and FK2 i-SHIFT commands.
    // Raw VIN (0902) stays private and never enters emitted samples or ELM logs.
    fun collectUnverified(active: () -> Boolean): CollectSummary {
        val items = mutableListOf<ProbeItem>()
        progress(Ui.settingUpElm327)
        listOf("ATZ","ATE0","ATL0","ATS0","ATH1","ATCAF1","ATCFC1","ATSP0").forEach { at(it) }
        progress(Ui.checkingObdIiEngineSpeed)
        val rpm = read("010C")
        obdId = rpm.rx.takeIf { rpm.status=="OK" }
        val mask = read("0100")
        val source = listOf(rpm,mask).firstOrNull { it.status=="OK" }
            ?: error(Ui.noObdOverCanCheckIgnition)
        obdId = source.rx
        protocol = at("ATDPN").removePrefix("A")
        require(protocol in listOf("6","7","8","9")) { Ui.iso15765CanRequiredElm(protocol) }
        val extended = protocol=="7" || protocol=="9"
        require(extended == (source.rx.length==8)) { Ui.canTypeMismatch }
        val bus = "CAN "+(if (extended) "29" else "11")+Ui.canBits+(if (protocol in listOf("6","7")) "500" else "250")+Ui.kbitSuffix
        val ecu = checkNotNull(obdId)
        engine = if (extended) physical(ecu) else null
        val functionalEngine = if (extended) Target("18DB33F1", ecu) else null
        progress(bus)

        fun exchangeRaw(q: String, dest: Target?, expectedRx: String, timeout: Long = 3500L): Sample {
            if (dest != null) select(dest)
            val s = exchange(q, dest, timeout) { raw ->
                var packet: Packet? = null
                var st = "OK"
                try {
                    val cleaned = UnverifiedProbe.stripPendingFrames(raw)
                    packet = Elm.parse(cleaned, q, expectedRx)
                } catch (e: RuntimeException) {
                    st = "Не подтверждено • " + (e.message ?: "формат")
                }
                Sample(Instant.EPOCH, Instant.EPOCH, 0, 0,
                    dest?.tx ?: if (expectedRx.length == 3) "7DF" else "18DB33F1",
                    packet?.rx.orEmpty(), q, packet?.payload.orEmpty(), raw, st, null)
            }
            Thread.sleep(pace.delay(s.end - s.start))
            return s
        }

        // 1. Stored OBD-II codes (03): Variant 1 physical -> Variant 2 functional 18DB33F1
        if (!active()) return CollectSummary(bus, items)
        progress(Ui.checkingProbe("03"))
        var dtc03 = read("03")
        var obdCodes = if (dtc03.status=="OK") runCatching { storedCodes(dtc03.payload) }.getOrNull() else null
        var dtcViaFunc = false
        if (obdCodes == null && functionalEngine != null && active()) {
            progress(Ui.checkingProbe("03 (v2)"))
            dtc03 = exchangeRaw("03", functionalEngine, ecu, 3000L)
            obdCodes = if (dtc03.status=="OK") runCatching { storedCodes(dtc03.payload) }.getOrNull() else null
            dtcViaFunc = obdCodes != null
        }
        items += ProbeItem(Ui.probeObdCodes, obdCodes!=null,
            obdCodes?.let {
                val base = if (it.isEmpty()) Ui.noCodesFound else it.joinToString(", ")
                if (dtcViaFunc) "$base · 18DB33F1" else base
            } ?: statusText(dtc03.status))

        // 2. Private VIN check (never logged to ELM CSV): Variant 1 physical -> Variant 2 functional
        if (!active()) return CollectSummary(bus, items)
        progress(Ui.checkingProbe("0902"))
        fun askPrivateObd(dest: Target?): (String) -> String = { query ->
            if (!active()) throw IOException(Ui.sessionEnded)
            check(allowed(query,honda,decoder,inspection=true))
            dest?.let(::select)
            val start=clock()
            val raw=wire.command(query,3000L)
            Thread.sleep(pace.delay(clock()-start))
            Elm.parse(UnverifiedProbe.stripPendingFrames(raw),query,ecu).payload
        }
        var identity = VehicleObd.identify(askPrivateObd(engine))
        var vinViaFunc = false
        if (identity.maskedVin == null && functionalEngine != null && active()) {
            progress(Ui.checkingProbe("0902 (v2)"))
            val fallbackId = VehicleObd.identify(askPrivateObd(functionalEngine))
            if (fallbackId.maskedVin != null) {
                identity = fallbackId
                vinViaFunc = true
            }
        }
        val vinDetail = listOfNotNull(identity.model, identity.year?.toString(), identity.maskedVin,
            if (vinViaFunc) "18DB33F1" else null)
            .joinToString(" · ").ifEmpty { identity.error ?: Ui.noResponse }
        items += ProbeItem(Ui.probeVin, identity.maskedVin!=null, vinDetail)

        // 2b. Hypothesis 1: Honda UDS VIN 22 F1 90 on PGM-FI (strictly private — NEVER logged raw!)
        if (honda && extended && active()) {
            progress(Ui.checkingProbe("22F190"))
            check(UnverifiedProbe.allowed("22F190"))
            val f190Id = runCatching {
                engine?.let(::select)
                val start = clock()
                val raw = wire.command("22F190", 3000L)
                Thread.sleep(pace.delay(clock() - start))
                val p = Elm.parse(UnverifiedProbe.stripPendingFrames(raw), "22F190", ecu).payload
                UnverifiedProbe.parseHondaVin(p)
            }.getOrElse { VehicleIdentity(error = it.message?.let(::statusText) ?: Ui.noResponse) }
            if (identity.maskedVin == null && f190Id.maskedVin != null) identity = f190Id
            val f190Detail = listOfNotNull(f190Id.model, f190Id.year?.toString(), f190Id.maskedVin)
                .joinToString(" · ").ifEmpty { f190Id.error ?: Ui.noResponse }
            items += ProbeItem(Ui.probeHondaVin, f190Id.maskedVin != null, f190Detail)
        }

        // Helper for non-VIN VehicleObd reads that DO log raw replies to ELM CSV for offline analysis
        fun askLoggedObd(dest: Target?): (String) -> String = { query ->
            if (!active()) throw IOException(Ui.sessionEnded)
            check(VehicleObd.allowed(query) && query!="0902")
            val s = exchangeRaw(query, dest, ecu, 3000L)
            require(s.status=="OK") { s.status }
            s.payload
        }

        // 3. Enhanced OBD-II (01/09 non-VIN): Variant 1 physical -> Variant 2 functional
        if (!active()) return CollectSummary(bus, items)
        progress(Ui.checkingProbe("OBD 01/09"))
        var obdDest = engine
        var report = VehicleObd.inspect(askLoggedObd(obdDest))
        var hasReport = report.mil!=null || report.calibrations.isNotEmpty() || report.monitors.isNotEmpty()
        var reportViaFunc = false
        if (!hasReport && functionalEngine != null && active()) {
            progress(Ui.checkingProbe("OBD 01/09 (v2)"))
            val alt = VehicleObd.inspect(askLoggedObd(functionalEngine))
            if (alt.mil!=null || alt.calibrations.isNotEmpty() || alt.monitors.isNotEmpty()) {
                report = alt
                hasReport = true
                reportViaFunc = true
                obdDest = functionalEngine
            }
        }
        items += ProbeItem(Ui.probeEnhancedObd, hasReport,
            if (hasReport) Ui.enhancedSummary(report.calibrations.size, report.monitors.size, report.mil) +
                (if (reportViaFunc) " · 18DB33F1" else "")
            else report.issues.firstOrNull() ?: Ui.noResponse)

        // 4. Freeze frame (02): uses working OBD addressing, with functional fallback
        if (!active()) return CollectSummary(bus, items)
        progress(Ui.checkingProbe("OBD 02"))
        var freeze = VehicleObd.freeze(askLoggedObd(obdDest))
        if (freeze.code == null && freeze.issues.isNotEmpty() && obdDest != functionalEngine && functionalEngine != null && active()) {
            progress(Ui.checkingProbe("OBD 02 (v2)"))
            val alt = VehicleObd.freeze(askLoggedObd(functionalEngine))
            if (alt.code != null || alt.issues.isEmpty()) freeze = alt
        }
        val freezeDetail = when {
            freeze.code!=null -> "${freeze.code} (${freeze.values.size})"
            freeze.issues.isEmpty() -> Ui.noFreezeStored
            else -> freeze.issues.first()
        }
        items += ProbeItem(Ui.probeFreezeFrame, freeze.issues.isEmpty() || freeze.code!=null, freezeDetail)

        // 4b. Hypothesis 2 & 5: Engine pending (07), permanent (0A), Mode 06 (0600), and Engine UDS 19 02 08/04
        if (active()) {
            val engTarget = obdDest
            progress(Ui.checkingProbe("07 / 0A / 06"))
            val s07 = exchangeRaw("07", engTarget, ecu, 3000L)
            val p07 = if (s07.status == "OK") UnverifiedProbe.parseModeDtc("47", s07.payload) else null
            val s0A = exchangeRaw("0A", engTarget, ecu, 3000L)
            val p0A = if (s0A.status == "OK") UnverifiedProbe.parseModeDtc("4A", s0A.payload) else null
            val d07 = p07?.fold({ if (it.isEmpty()) "0" else it.joinToString(",") }, { "—" }) ?: "—"
            val d0A = p0A?.fold({ if (it.isEmpty()) "0" else it.joinToString(",") }, { "—" }) ?: "—"
            items += ProbeItem(Ui.probeEnginePendPerm, p07?.isSuccess == true || p0A?.isSuccess == true,
                "07: $d07 · 0A: $d0A")

            val s06 = exchangeRaw("0600", engTarget, ecu, 3000L)
            val ok06 = s06.status == "OK" && s06.payload.startsWith("4600")
            items += ProbeItem(Ui.probeMode06, ok06,
                if (ok06) s06.payload.drop(4) else if (s06.status == "OK") s06.payload.take(16) else statusText(s06.status))

            if (honda && extended && active()) {
                progress(Ui.checkingProbe("PGM-FI 1902"))
                val sE8 = exchangeRaw("190208", engine, ecu, 3500L)
                val pE8 = if (sE8.status == "OK") UnverifiedProbe.parseUdsDtcs(sE8.payload, systemByte = null) else null
                val sE4 = exchangeRaw("190204", engine, ecu, 3500L)
                val pE4 = if (sE4.status == "OK") UnverifiedProbe.parseUdsDtcs(sE4.payload, systemByte = null) else null
                val dE8 = pE8?.fold({ if (it.isEmpty()) "0" else it.joinToString(",") }, { "—" }) ?: "—"
                val dE4 = pE4?.fold({ if (it.isEmpty()) "0" else it.joinToString(",") }, { "—" }) ?: "—"
                items += ProbeItem(Ui.probeEngineUdsDtc, pE8?.isSuccess == true || pE4?.isSuccess == true,
                    "08: $dE8 · 04: $dE4")
            }
        }

        // 5. Key FK2 telemetry + OPSWR check + unverified i-SHIFT read-only probes
        val differentModel = identity.maskedVin!=null && identity.model==null
        if (honda && extended && !differentModel) {
            var headerRejected = false
            val fk2Ids = listOf("24D0","2480","2490","2610","2660","2661","2663","2666","2612")
            var okCount = 0
            var opswr: String? = null
            for (id in fk2Ids) {
                if (!active()) return CollectSummary(bus, items)
                progress(Ui.checkingProbe("22$id"))
                val res = try {
                    read("22$id")
                } catch (e: IllegalArgumentException) {
                    if (e.message?.contains("ELM отказал")!=true) throw e
                    headerRejected = true
                    at("ATD")
                    listOf("ATE0","ATL0","ATS0","ATH1","ATCAF1","ATSP$protocol").forEach { at(it) }
                    engine=null
                    target=null
                    break
                }
                if (res.data!=null) {
                    okCount++
                    res.data.values["FI_OPSWR"]?.let { opswr = it }
                }
                Thread.sleep(pace.delay(res.end - res.start))
            }
            items += ProbeItem(Ui.probeFk2Groups, okCount>0,
                if (headerRejected) "ELM 29-bit header rejected" else Ui.fk2ProbeSummary(okCount, fk2Ids.size, opswr))

            if (!headerRejected) {
                val dest = UnverifiedProbe.tcmTarget
                var dtcPrimaryOk = false
                for (q in UnverifiedProbe.tcmRequests) {
                    if (!active()) return CollectSummary(bus, items)
                    check(UnverifiedProbe.allowed(q))
                    progress(Ui.checkingProbe(q))
                    val s = exchangeRaw(q, dest, dest.rx, 3500L)
                    val payload = s.payload
                    val item = when (q) {
                        "2224F0" -> {
                            val ascii = if (s.status=="OK") UnverifiedProbe.parseAsciiDid("24F0", payload) else null
                            ProbeItem(Ui.probeTcmFw, s.status=="OK" && payload.startsWith("6224F0"),
                                ascii ?: if (s.status=="OK") payload.take(24) else statusText(s.status))
                        }
                        "2224F8" -> {
                            val ascii = if (s.status=="OK") UnverifiedProbe.parseAsciiDid("24F8", payload) else null
                            ProbeItem(Ui.probeTcmBuild, s.status=="OK" && payload.startsWith("6224F8"),
                                ascii ?: if (s.status=="OK") payload.take(24) else statusText(s.status))
                        }
                        "222400" -> {
                            val idHex = if (s.status=="OK") UnverifiedProbe.parseEcuId2400(payload) else null
                            ProbeItem(Ui.probeTcmId, idHex!=null,
                                idHex ?: if (s.status=="OK") payload.take(24) else statusText(s.status))
                        }
                        "2224D4" -> {
                            val ok = s.status=="OK" && payload.startsWith("6224D4")
                            ProbeItem(Ui.probeTcmActuators, ok,
                                if (ok) UnverifiedProbe.summarizeBytes("24D4", payload)
                                else if (s.status=="OK") payload.take(16) else statusText(s.status))
                        }
                        "22BBBB" -> {
                            val ok = s.status=="OK" && payload.startsWith("62BBBB")
                            ProbeItem(Ui.probeTcmDebugBbbb, ok,
                                if (ok) UnverifiedProbe.summarizeBytes("BBBB", payload)
                                else if (s.status=="OK") payload.take(16) else statusText(s.status))
                        }
                        "222441" -> {
                            val ok = s.status=="OK" && payload.startsWith("622441")
                            ProbeItem(Ui.probeTcmConst2441, ok,
                                if (ok) payload.drop(6)
                                else if (s.status=="OK") payload.take(16) else statusText(s.status))
                        }
                        "190208", "190204" -> {
                            val title = if (q=="190208") Ui.probeTcmDtcConf else Ui.probeTcmDtcPend
                            val parsed = if (s.status=="OK") UnverifiedProbe.parseUdsDtcs(payload) else null
                            if (parsed?.isSuccess == true) dtcPrimaryOk = true
                            val detail = when {
                                parsed == null -> statusText(s.status)
                                parsed.isSuccess -> parsed.getOrThrow().let {
                                    if (it.isEmpty()) Ui.noCodesFound else "${Ui.codesCount(it.size)}: ${it.joinToString(", ")}"
                                }
                                else -> parsed.exceptionOrNull()?.message ?: payload.take(16)
                            }
                            ProbeItem(title, parsed?.isSuccess==true, detail)
                        }
                        else -> ProbeItem(q, s.status=="OK", s.payload.take(20))
                    }
                    items += item
                }
                // Variant-2 fallbacks for i-SHIFT DTCs only if primary 19 02 08 / 04 failed
                if (!dtcPrimaryOk && active()) {
                    check(UnverifiedProbe.allowed("1902FF"))
                    progress(Ui.checkingProbe("1902FF (v2)"))
                    val sFf = exchangeRaw("1902FF", dest, dest.rx, 3500L)
                    val parsedFf = if (sFf.status=="OK") UnverifiedProbe.parseUdsDtcs(sFf.payload) else null
                    val ffDetail = when {
                        parsedFf == null -> statusText(sFf.status)
                        parsedFf.isSuccess -> parsedFf.getOrThrow().let {
                            if (it.isEmpty()) Ui.noCodesFound else "${Ui.codesCount(it.size)}: ${it.joinToString(", ")}"
                        }
                        else -> parsedFf.exceptionOrNull()?.message ?: sFf.payload.take(16)
                    }
                    items += ProbeItem(Ui.probeTcmDtcAll, parsedFf?.isSuccess == true, ffDetail)

                    if (parsedFf?.isSuccess != true && active()) {
                        check(UnverifiedProbe.allowed("03"))
                        progress(Ui.checkingProbe("TCM 03 (v2)"))
                        val s03 = exchangeRaw("03", dest, dest.rx, 3500L)
                        val parsed03 = if (s03.status=="OK") runCatching { storedCodes(s03.payload) }.getOrNull() else null
                        items += ProbeItem(Ui.probeTcmDtc03, parsed03 != null,
                            parsed03?.let { if (it.isEmpty()) Ui.noCodesFound else it.joinToString(", ") }
                                ?: statusText(s03.status))
                    }
                }

                // Hypothesis 4: Targeted 11-bit passive CAN filter (ATSP6 + ATCRA <id> + 400ms ATMA)
                if (protocol == "7" && active()) {
                    progress(Ui.checkingProbe("CAN 11-bit"))
                    val canSummary = mutableListOf<String>()
                    var canOkAny = false
                    runCatching {
                        at("ATSP6")
                        at("ATCAF0")
                        target = null
                        for (canId in UnverifiedProbe.passiveCanIds) {
                            if (!active()) break
                            progress(Ui.checkingProbe("CAN $canId"))
                            var count = 0
                            var bufFull = false
                            var sample = ""
                            val started = clock()
                            val sentAt = Instant.now()
                            val err = runCatching {
                                at("ATCRA$canId")
                                wire.monitor(400L) { line ->
                                    val c = line.uppercase().filterNot(Char::isWhitespace)
                                    if (c.contains("BUFFERFULL")) bufFull = true
                                    else if (c.startsWith(canId) && c.length >= canId.length + 4) {
                                        count++
                                        if (sample.isEmpty()) sample = c
                                    }
                                }
                            }.exceptionOrNull()
                            val ended = clock()
                            val status = when {
                                err != null -> err.message ?: "ERR"
                                bufFull && count == 0 -> "BUFFERFULL"
                                count > 0 -> "OK"
                                else -> "NODATA"
                            }
                            emit(Sample(sentAt, Instant.now(), started, ended, "", canId, "ATMA_$canId", sample,
                                "n=$count;bf=$bufFull;sample=$sample", status, null))
                            if (count > 0) canOkAny = true
                            canSummary += "$canId:$count" + (if (bufFull) "!" else "")
                        }
                        runCatching { at("ATCAF1") }
                        runCatching { at("ATSP7") }
                    }
                    items += ProbeItem(Ui.probePassiveCanFilter, canOkAny,
                        canSummary.joinToString(" · ").ifEmpty { Ui.noResponse })
                }
            }
        }
        progress(Ui.collectDone)
        return CollectSummary(bus, items, logSaved = true)
    }
}
