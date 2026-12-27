package io.hondatrip

// A separate, explicitly requested session after a successful probe on this adapter.
// Never mix a monitor stream with the diagnostic loop or journal raw CAN payloads.
internal fun listenCan(wire: Wire, protocol: String, active: ()->Boolean, progress: (String)->Unit): String {
    val protocols=when (protocol) {
        "6","7" -> listOf("6","7")
        "8","9" -> listOf("8","9")
        else -> error("Сначала проверь связь на стоянке")
    }
    fun configure(cmd: String) {
        val raw=wire.command(cmd,3500)
        val reply=try { Elm.lines(raw,cmd).joinToString("") } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Адаптер не подтвердил $cmd. Проверка CAN остановлена.")
        }
        check(if (cmd=="ATZ") reply.isNotBlank() else reply=="OK") { "Адаптер не подтвердил $cmd" }
    }
    for (cmd in listOf("ATZ","ATE0","ATL0","ATH1","ATS1","ATCAF0","ATCFC0")) {
        if (!active()) return "Отключено"
        configure(cmd)
    }
    val frames=mutableMapOf<String,Int>()
    val bytes=Regex("[0-9A-F]{2}")
    var full=false
    var invalid=0
    for ((idx,p) in protocols.withIndex()) {
        if (!active() || full) break
        progress("Слушаем CAN · ${if (idx==0) 11 else 29} бит · до 4 с")
        configure("ATTP$p")
        configure("ATCSM1")
        if (!active()) break
        wire.monitor(4000) { raw ->
            val line=raw.uppercase().replace(" ","")
            when (line) {
                "", "STOPPED","ATMA","NODATA" -> Unit
                "BUFFERFULL" -> full=true
                "?", "ERROR", "CANERROR", "BUSERROR" -> error("Адаптер не смог прослушать CAN")
                else -> {
                    val len=if (line.length%2==1) 3 else 8
                    val id=line.take(len)
                    val n=id.toLongOrNull(16)
                    if (line.length-len !in 2..16 || n==null || n !in 0L..(if (len==3) 0x7ffL else 0x1fffffffL) ||
                        line.drop(len).chunked(2).any { !bytes.matches(it) }) invalid++
                    else if (id in frames || frames.size<2048) frames[id]=(frames[id] ?: 0)+1
                    else full=true
                }
            }
        }
    }
    val top=frames.entries.sortedByDescending { it.value }.take(8).joinToString(" · ") { "${it.key} ×${it.value}" }
    return buildString {
        if (frames.isEmpty()) append("Кадров CAN не получено. Проверь зажигание и поддержку мониторинга ELM.")
        else append("CAN · кадров ${frames.values.sum()} · ID ${frames.size}\n$top\nНазначение сигналов не определено.")
        if (full) append("\nПереполнение буфера. Выборка неполная.")
        if (invalid>0) append("\nНераспознанных строк — $invalid")
    }
}
