package io.hondatrip

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateTest {
    private val name="HondaTrip-1.10.0.apk"
    private val file=ReleaseFile(name,"$PROJECT/releases/download/v1.10.0/$name",6543210)
    private fun checkFile(asset: ReleaseFile)=evaluateRelease("1.5.0","v1.10.0",listOf(asset))

    @Test fun offersOnlyANewerStableApk() {
        assertEquals(Update.Available("1.10.0",file.url,file.size),checkFile(file))
        assertEquals(Update.Current,evaluateRelease("1.10.0","v1.10.0",listOf(file)))
        assertEquals(Update.Current,evaluateRelease("2.0.0","v1.10.0",listOf(file)))
        assertEquals(Update.Failed,evaluateRelease("1.5.0","v1.10.0-beta",listOf(file)))
    }

    @Test fun rejectsUnexpectedReleaseFiles() {
        assertEquals(Update.Failed,checkFile(file.copy(url="https://example.com/$name")))
        assertEquals(Update.Failed,checkFile(file.copy(name="debug.apk")))
        assertEquals(Update.Failed,checkFile(file.copy(size=0)))
        assertEquals(Update.Failed,evaluateRelease("1.0.0","v1.10.0",emptyList()))
        assertEquals(Update.Failed,evaluateRelease("1.0.0","v1.10.0",listOf(file,file)))
    }
}
