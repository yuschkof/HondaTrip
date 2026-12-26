package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SensorCatalogTest {
    private val decoder = Decoder(File("build/generated/tripAssets/catalog.tsv").inputStream())
    private val catalog = sensorCatalog(decoder.fields)

    @Test fun precisionAndStates() {
        assertEquals("12,941", displayNumber("12.941176"))
        assertEquals("-2,344", displayNumber("-2.34375"))
        assertEquals("1,235", displayNumber("1.2345"))
        assertEquals("-1,235", displayNumber("-1.2345"))
        assertEquals("0", displayNumber("-0.0001"))
        assertEquals("10", displayNumber("9.99999"))
        assertEquals("9,1", displayNumber("9.100000"))
        assertEquals("00000001", sensorValue("00000001"))
        assertEquals("N/A", sensorValue("N/A"))
        assertEquals("Вкл.", sensorValue("ON"))
        assertEquals("14,5 В", sensorValue("14.5V"))
        // Raw values remain available to the journal and charts.
        val values = decoder.decode("7E8","411121").values
        assertEquals("12,941", sensorValue(values.getValue("throttle_pct")))
        assertEquals("12.941176", values["throttle_pct"])
    }

    @Test fun allSensorsHaveOneHome() {
        assertEquals(241 + obd.size, catalog.map { it.field.key }.distinct().size)
        assertEquals(decoder.fields.size, catalog.size)
        for (s in catalog) {
            assertTrue(s.title.isNotBlank())
            assertEquals(s.field.key, s.field.key.startsWith("TCM_"), s.section.gearbox)
            if (s.field.group in obd) assertEquals(Section.OBD, s.section)
        }
        assertEquals("FI_NE", catalog.first { !it.section.gearbox }.field.key)
        assertEquals("TCM_CLTPOSRQ", catalog.first { it.section.gearbox }.field.key)
    }

    @Test fun searchByNameSectionAndTechnicalCodes() {
        val clutch = catalog.single { it.field.key == "TCM_CLTPOSACT" }
        assertEquals("мм", clutch.unit)
        for (query in listOf("сцепление","  ФакТИЧЕСКОЕ ", "24d0", "cltposact", clutch.field.label)) {
            assertTrue(query, clutch.matches(query))
        }
        assertFalse(clutch.matches("масло"))
        val counters = catalog.filter { it.section == Section.MISFIRES && it.title.startsWith("Цилиндр ") }
        assertEquals(8, counters.map { it.title }.distinct().size)
        assertTrue(counters.all { it.matches("пропуски") })
        assertEquals(Section.MISFIRES, catalog.single { it.field.key == "FI_NMFACYL1" }.section)
    }
}
