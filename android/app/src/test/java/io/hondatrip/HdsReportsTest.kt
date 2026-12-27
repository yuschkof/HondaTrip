package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime

class HdsReportsTest {
    private val vin="TEST"+"1".repeat(13)
    private val xml="""<Root><Header><Schema>1</Schema><Date>23012024</Date><Time>123456</Time>
        <VIN>$vin</VIN><Dealer>PRIVATE</Dealer><ODO>40000</ODO></Header>
        <AllDTCCheck><Schema>2</Schema>
        <System><System>i-SHIFT</System><ConfDTCs>59161,59161</ConfDTCs>
        <PendDTCs>-1</PendDTCs><PermDTCs/></System>
        <System><System>ABB</System><ConfDTCs>37</ConfDTCs><PendDTCs/><PermDTCs/></System>
        <System><System>RLS</System><ConfDTCs>30115</ConfDTCs><PendDTCs/><PermDTCs/></System>
        </AllDTCCheck></Root>"""
    private fun parse(text: String)=readHdsReports(text.byteInputStream(Charsets.UTF_16)).single()
    private fun ByteArrayOutputStream.put(value: Int) {
        repeat(4) { write(value ushr (it*8)) }
    }
    private fun ByteArrayOutputStream.text(s: String)=write(s.toByteArray())
    private fun dtc(body: Boolean = false) = ByteArrayOutputStream().apply {
        text("v1.5\n23012024\nPC\n\n$vin\n40000\nPRIVATE\n\n\n")
        put(1)
        text("XX_MODEL\nCIVIC\n")
        repeat(if (body) 1 else 2) { index ->
            text("DTCData\n")
            val data=ByteArrayOutputStream().apply {
                if (body) {
                    put(5)
                    for (name in listOf("AC","METER","RLS","IMO","MICU")) {
                        text("$name\n$name\n\n")
                        put(if (name=="RLS") 1 else 0)
                        if (name=="RLS") put(0x75a3)
                    }
                    put(-1)
                } else {
                    put(1)
                    put(if (index==0) 0xe719 else 0x0a19)
                    put(if (index==0) 0 else -1)
                }
            }
            put(data.size())
            text("12345$index\n")
            if (body) {
                text("MICU\nBCAN\nMODE\n00000000000000\n")
                put(1)
                write(10)
            } else {
                text("i-SHIFT\ni-SHIFT\n\n0000000000\n")
                put(0)
            }
            put(0)
            data.writeTo(this)
            text("FreezeFrameMode\n")
            put(0)
        }
    }.toByteArray()

    @Test fun xmlNormalizesCodesAndKeepsEmptyApartFromMissing() {
        val report=parse(xml)
        assertEquals(LocalDateTime.of(2024,1,23,12,34,56),report.time)
        assertEquals(40000,report.mileage)
        assertEquals(listOf("P19E7","25","B2375"),report.groups.flatMap { it.codes })
        assertTrue(report.groups.any { it.kind=="PendDTCs" && it.codes.isEmpty() })
        assertFalse(report.groups.any { it.kind=="PermDTCs" })
        assertNull(parse(xml.replace("40000","")).mileage)
    }

    @Test fun binaryHandlesEmbeddedLineFeedsAndMultipleSections() {
        val reports=readHdsReports(dtc().inputStream())
        assertEquals(2,reports.size)
        assertEquals(listOf("P19E7","P190A"),reports.flatMap { it.groups }.flatMap { it.codes })
        assertEquals(listOf(2,1),reports.map { it.groups.size })
        assertEquals(reports.first(),reports.last().previous(reports))
        val body=readHdsReports(dtc(true).inputStream()).single()
        assertEquals(5,body.systems.size)
        assertEquals(listOf("B2375"),body.groups.single { it.system=="RLS" }.codes)
    }

    @Test fun modelYearCanBeShownWithoutStoringIdentifiers() {
        val fake="SHHFK20007"+"1".repeat(7)
        val report=parse(xml.replace(vin,fake))
        assertEquals(2007,report.fk2Year)
        val out=ByteArrayOutputStream()
        writeHdsHistory(out,listOf(report))
        assertFalse(out.toString("ISO-8859-1").contains(fake))
        assertEquals(report,readHdsHistory(out.toByteArray().inputStream()).single())
        assertNull(parse(xml).fk2Year)
    }

    @Test fun historyIsNormalizedAndComparesOnlyMatchingRecords() {
        val first=parse(xml)
        val later=first.copy(time=first.time.plusDays(1))
        val other=parse(xml.replace(vin,vin.dropLast(1)+"2"))
        assertNotEquals(first.vehicle,other.vehicle)
        assertNull(later.previous(listOf(other,first.copy(source="DTC"),first.copy(groups=first.groups.take(1)))))
        assertNull(later.copy(vehicle="").previous(listOf(first.copy(vehicle=""))))
        assertNull(later.previous(listOf(first,first.copy(mileage=null))))
        assertEquals(first,later.previous(listOf(first,later)))
        val out=ByteArrayOutputStream()
        writeHdsHistory(out,listOf(first,later))
        val bytes=out.toByteArray()
        assertFalse(bytes.toString(Charsets.ISO_8859_1).contains(vin))
        assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("PRIVATE"))
        assertEquals(listOf(first,later),readHdsHistory(bytes.inputStream()))
        assertTrue(runCatching { readHdsHistory(bytes.copyOf(10).inputStream()) }.isFailure)
    }

    @Test fun damagedOrUnrecognizedInputIsNeverShownAsClean() {
        for (bad in listOf(xml.replace("59161","-3"),xml.replace("ABB","???"),
            xml.replace(vin,""),xml.replace("23012024","31022024"),
            "<!DOCTYPE Root>"+xml,xml.dropLast(1))) {
            assertTrue(runCatching { parse(bad) }.isFailure)
        }
        for (bad in listOf(byteArrayOf(),dtc().dropLast(1).toByteArray(),ByteArray(524289))) {
            assertTrue(runCatching { readHdsReports(bad.inputStream()) }.isFailure)
        }
    }
}
