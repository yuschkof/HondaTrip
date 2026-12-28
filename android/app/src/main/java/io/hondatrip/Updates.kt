package io.hondatrip

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal const val PROJECT = "https://github.com/yuschkof/HondaTrip"
private const val LATEST = "https://api.github.com/repos/yuschkof/HondaTrip/releases/latest"

internal sealed interface Update {
    data object Idle : Update
    data object Checking : Update
    data object Current : Update
    data object Failed : Update
    data object Limited : Update
    data class Available(val version: String, val url: String, val size: Long) : Update
}

internal data class ReleaseFile(val name: String, val url: String, val size: Long)

private fun versionParts(value: String): List<Int>? {
    val parts=value.split('.')
    if (parts.size!=3) return null
    return parts.map {
        val n=it.toIntOrNull() ?: return null
        if (n<0 || n.toString()!=it) return null
        n
    }
}

internal fun evaluateRelease(current: String, tag: String, files: List<ReleaseFile>): Update {
    val latest=tag.removePrefix("v")
    val remote=versionParts(latest) ?: return Update.Failed
    val installed=versionParts(current) ?: return Update.Failed
    val first=remote.indices.firstOrNull { remote[it]!=installed[it] } ?: return Update.Current
    if (remote[first]<installed[first]) return Update.Current
    // Never follow arbitrary URLs from release metadata.
    val name="HondaTrip-$latest.apk"
    val url="$PROJECT/releases/download/$tag/$name"
    val file=files.singleOrNull { it.name==name && it.url==url && it.size>0 } ?: return Update.Failed
    return Update.Available(latest,url,file.size)
}

private fun fetchRelease(): Update {
    val connection=URL(LATEST).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout=6000
        connection.readTimeout=8000
        connection.instanceFollowRedirects=false
        connection.useCaches=false
        connection.setRequestProperty("Accept","application/vnd.github+json")
        connection.setRequestProperty("User-Agent","H-Shift-Android")
        when (connection.responseCode) {
            403,429 -> return Update.Limited
            200 -> Unit
            else -> return Update.Failed
        }
        val json=connection.inputStream.bufferedReader().use { reader ->
            val buffer=CharArray(256*1024)
            var length=0
            while (length<buffer.size) {
                val count=reader.read(buffer,length,buffer.size-length)
                if (count<0) break
                length+=count
            }
            if (length==buffer.size) return Update.Failed
            JSONObject(String(buffer,0,length))
        }
        if (json.getBoolean("draft") || json.getBoolean("prerelease")) return Update.Failed
        val assets=json.getJSONArray("assets")
        val files=List(assets.length()) { i ->
            val item=assets.getJSONObject(i)
            ReleaseFile(item.getString("name"),item.getString("browser_download_url"),item.getLong("size"))
        }
        return evaluateRelease(BuildConfig.VERSION_NAME,json.getString("tag_name"),files)
    } catch (_: IOException) {
        return Update.Failed
    } catch (_: JSONException) {
        return Update.Failed
    } catch (_: SecurityException) {
        return Update.Failed
    } finally {
        connection.disconnect()
    }
}

internal class Updates : ViewModel() {
    var result by mutableStateOf<Update>(Update.Idle)
        private set

    fun check() {
        if (result==Update.Checking) return
        result=Update.Checking
        viewModelScope.launch {
            result=withContext(Dispatchers.IO) { fetchRelease() }
        }
    }
}
