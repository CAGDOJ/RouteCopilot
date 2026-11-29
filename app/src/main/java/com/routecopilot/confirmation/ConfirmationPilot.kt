package com.routecopilot.confirmation

import com.routecopilot.data.ClientPreference
import com.routecopilot.data.DeliveryPreferenceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.json.JSONArray
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.util.UUID

// Single-driver pilot. No phone, BR, name or address is sent to this server.
// Credentials and link mapping are intentionally memory-only in this pilot.
object ConfirmationPilot {
    data class State(val base: String = "", val routeKey: String = "",
        val tokens: Map<String,String> = emptyMap(), val busy: Boolean = false,
        val message: String = "Servidor não configurado")
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private var secret = ""

    fun configure(base: String, key: String): Boolean {
        if (_state.value.busy) return false
        val url = runCatching { URL(base.trim()) }.getOrNull() ?: return false
        if (url.protocol != "https" || url.host.isBlank() || url.userInfo != null ||
            url.query != null || url.ref != null || url.path.trim('/').isNotEmpty() || key.trim().length < 32) return false
        secret = key.trim()
        _state.value = State(base = base.trim().trimEnd('/'), message = "Servidor configurado. Prepare os links.")
        return true
    }

    suspend fun prepare(routeKey: String, brs: List<String>) {
        val old = _state.value
        if (old.base.isBlank() || old.busy) return
        val ids = brs.distinct()
        if (ids.isEmpty() || ids.size > 500) return
        val previous = if(old.routeKey == routeKey) old.tokens else emptyMap()
        val tokens = ids.associateWith { previous[it] ?: UUID.randomUUID().toString().replace("-","") + UUID.randomUUID().toString().replace("-","") }
        _state.value = old.copy(busy = true, message = "Preparando links...")
        val ok = request(old.base, secret, "/v2/prepare", JSONObject().put("tokens", JSONArray(tokens.values.toList()))) != null
        _state.value = if(ok) old.copy(routeKey=routeKey,tokens=tokens,busy=false,
            message=tokens.size.toString()+" links preparados • válidos por até 24h")
            else old.copy(busy=false,message="Falha ao preparar links. Confira servidor e chave.")
    }

    fun link(br: String): String? = _state.value.let { p -> p.tokens[br]?.let { p.base + "/c/" + it } }

    suspend fun poll(routeKey: String): Map<String,ClientPreference>? {
        val p = _state.value
        if(p.routeKey != routeKey || p.tokens.isEmpty() || p.busy) return null
        val reply = request(p.base, secret, "/v2/responses", JSONObject().put("tokens",JSONArray(p.tokens.values.toList()))) ?: return null
        if(_state.value.base != p.base || _state.value.routeKey != routeKey || _state.value.tokens != p.tokens) return null
        val results = reply.optJSONObject("responses") ?: return null
        return p.tokens.mapNotNull { (br,token) ->
            val item = results.optJSONObject(token) ?: return@mapNotNull null
            val type = runCatching { DeliveryPreferenceType.valueOf(item.optString("choice")) }.getOrNull() ?: return@mapNotNull null
            val timestamp = item.optLong("confirmed_at",0)
            if(timestamp <= 0) null else br to ClientPreference(type=type, confirmedAt=timestamp)
        }.toMap()
    }

    private suspend fun request(base: String, key: String, path: String, data: JSONObject): JSONObject? =
        withContext(Dispatchers.IO) {
            runCatching {
                val con = URL(base + path).openConnection() as HttpsURLConnection
                try {
                    con.instanceFollowRedirects = false
                    con.connectTimeout = 6000
                    con.readTimeout = 6000
                    con.requestMethod = "POST"
                    con.doOutput = true
                    con.setRequestProperty("Authorization", "Bearer " + key)
                    con.setRequestProperty("Content-Type","application/json")
                    con.outputStream.use { it.write(data.toString().toByteArray(Charsets.UTF_8)) }
                    if(con.responseCode !in 200..299) null else con.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                } finally { con.disconnect() }
            }.getOrNull()
        }
}
