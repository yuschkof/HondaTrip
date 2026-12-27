package io.hondatrip

import android.content.Context

private data class Dictionary(val rows: List<Fault>, val byCode: Map<Pair<String,String>,String>)
@Volatile private var dictionary: Dictionary?=null

@Synchronized
internal fun vehicleDictionary(context: Context): List<Fault> {
    dictionary?.let { return it.rows }
    val rows=faultCatalog(context.assets.open("faults.tsv"))
    dictionary=Dictionary(rows,rows.associate { (it.system to it.code) to it.title })
    return rows
}

internal fun hdsTitle(system: String,code: String): String? {
    val name=when(system) {
        "METER" -> "Приборы"
        "AC" -> "Климат"
        "CANFI","OBD" -> "OBD-II"
        "ABB" -> "ABS Bosch"
        else -> system
    }
    val key=if (system=="ABB" && code.length==2) "$code-01" else code
    // 73-01 belongs to other Bosch variants and has no FK2 match for BAB-0015.
    if (system=="ABB" && key=="73-01") return null
    return dictionary?.byCode?.get(name to key)
}

internal val Panel.moving: Boolean
    get()=listOf("speed_kmh","FI_VSP","TCM_VSP").any { key ->
        values[key]?.let { refreshed-it.time in 0..4000 && (it.value.toDoubleOrNull() ?: 0.0)>0.0 }==true
    }
