package io.hondatrip

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Instant

// Copy the original journal bytes, including ELM frames. Imported data only goes to offline replay.
internal fun importTrip(dir: File, name: String, source: InputStream, decoder: Decoder): Boolean {
    val tmp = File.createTempFile("trip-", ".tmp", dir)
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        tmp.outputStream().buffered().use { out ->
            val buf = ByteArray(32768)
            var total = 0L
            var lineSize = 0
            while (true) {
                val n = source.read(buf)
                if (n < 0) break
                total += n
                require(total <= 512L * 1024 * 1024)
                for (i in 0 until n) {
                    lineSize = if (buf[i] == 10.toByte()) 0 else lineSize + 1
                    require(lineSize <= 256 * 1024)
                }
                digest.update(buf, 0, n)
                out.write(buf, 0, n)
            }
        }
        var first: Instant? = null
        var kind = ""
        var valid = false
        tmp.bufferedReader().use { reader ->
            val header = reader.readLine().orEmpty()
            require(header.startsWith("utc_request,utc_received,elapsed_ms,duration_ms,tx_id,rx_id," +
                "request_hex,response_hex,status,profile,mono_request_ms,mono_received_ms,elm_raw,ECM_rpm,"))
            reader.forEachLine { line ->
                val a = Archive.parse(line, true)
                if (first == null) {
                    first = a.sent
                    val profile = line.split(',', limit = 11)[9]
                    require(profile == decoder.profile || profile == "obd-ii@1")
                    kind = when {
                        name.startsWith("Replay-") -> "Replay"
                        profile == "obd-ii@1" -> "OBD"
                        else -> "FK2"
                    }
                }
                if (a.status == "OK") {
                    decoder.decode(a.rx, a.payload)
                    valid = true
                }
            }
        }
        require(valid)
        val id = digest.digest().take(12).joinToString("") { "%02x".format(it) }
        val dest = File(dir, "$kind-import-$id.csv")
        if (dest.exists()) return false
        tmp.setLastModified(checkNotNull(first).toEpochMilli())
        Files.move(tmp.toPath(), dest.toPath())
        return true
    } finally {
        tmp.delete()
    }
}
