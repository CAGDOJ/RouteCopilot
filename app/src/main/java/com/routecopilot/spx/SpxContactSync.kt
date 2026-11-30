package com.routecopilot.spx

import android.os.SystemClock
import com.routecopilot.data.RomaneioRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

// Experimental. Explicit permission, current assigned route only. No disk or network.
object SpxContactSync {
    data class Progress(
        val routeKey: String = "",
        val total: Int = 0,
        val contacts: Map<String, String> = emptyMap(),
        val active: Boolean = false,
        val message: String = "Não iniciado"
    )
    private val _progress = MutableStateFlow(Progress())
    val progress = _progress.asStateFlow()
    internal var allowed = emptySet<String>()
        private set
    internal var routeAt = ""
        private set
    internal var started = 0L
        private set

    fun begin(route: RomaneioRoute, pending: Set<String>) {
        allowed = pending.map { it.trim().uppercase() }.toSet()
        routeAt = route.atId.trim().uppercase()
        started = SystemClock.elapsedRealtime()
        _progress.value = Progress(route.routeKey, allowed.size, active = allowed.isNotEmpty(),
            message = "Abra a lista Em Rota da AT selecionada.")
    }
    internal fun save(code: String, phone: String) {
        val p = _progress.value
        if (!p.active || code !in allowed) return
        val next = p.contacts + (code to phone)
        _progress.value = p.copy(contacts = next,
            message = "Contatos identificados: " + next.size + "/" + p.total)
    }
    internal fun finish(message: String) {
        _progress.value = _progress.value.copy(active = false, message = message)
    }
    fun clear() {
        allowed = emptySet()
        routeAt = ""
        _progress.value = Progress()
    }
}

object SpxVisibleContactParser {
    private val br = Regex("""\bBR[A-Z0-9]{8,}\b""", RegexOption.IGNORE_CASE)
    private val phone = Regex("""^\s*(?:\+?55[\s-]*)?(\(?[1-9][0-9]\)?[\s-]*[0-9]{4,5}[\s-]*[0-9]{4})\s*$""")
    private val label = Regex("""^(?:telefone|celular|tel\.?)\s*:?\s*(.*)$""", RegexOption.IGNORE_CASE)

    fun read(texts: List<String>): Pair<String, String>? {
        val lines = texts.flatMap { it.lines() }.map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.none { it.equals("Informações do pedido", true) } ||
            lines.none { it.equals("Informações do recebedor", true) }) return null
        val codes = lines.flatMap { br.findAll(it).map { m -> m.value.uppercase() }.toList() }.distinct()
        if (codes.size != 1) return null
        val phones = lines.mapIndexedNotNull { i, line ->
            val m = label.matchEntire(line) ?: return@mapIndexedNotNull null
            val candidate = m.groupValues[1].ifBlank { lines.getOrNull(i + 1).orEmpty() }
            val n = phone.matchEntire(candidate)?.groupValues?.get(1)?.filter(Char::isDigit)
                ?: return@mapIndexedNotNull null
            if (n.length !in 10..11) null else "55" + n
        }.distinct()
        return if (phones.size == 1) codes.single() to phones.single() else null
    }
}
