package com.routecopilot.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object RomaneioSession {
    private var appContext: Context? = null

    private val _route = MutableStateFlow<RomaneioRoute?>(null)
    val route: StateFlow<RomaneioRoute?> = _route.asStateFlow()

    private val _availableRoutes = MutableStateFlow<List<RomaneioRoute>>(emptyList())
    val availableRoutes: StateFlow<List<RomaneioRoute>> = _availableRoutes.asStateFlow()

    private val _statuses = MutableStateFlow<Map<String, PackageStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, PackageStatus>> = _statuses.asStateFlow()

    private val _preferences = MutableStateFlow<Map<String, ClientPreference>>(emptyMap())
    val preferences: StateFlow<Map<String, ClientPreference>> = _preferences.asStateFlow()

    private val _runState = MutableStateFlow(RouteRunState.IDLE)
    val runState: StateFlow<RouteRunState> = _runState.asStateFlow()

    private val _pauseReason = MutableStateFlow("")
    val pauseReason: StateFlow<String> = _pauseReason.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _status = MutableStateFlow("Pronto")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _lastSync = MutableStateFlow(0L)
    val lastSync: StateFlow<Long> = _lastSync.asStateFlow()

    private val _activities = MutableStateFlow<List<ActivityEntry>>(emptyList())
    val activities: StateFlow<List<ActivityEntry>> = _activities.asStateFlow()

    fun initialize(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext

        RoutePersistence.load(context)?.let { snapshot ->
            _route.value = snapshot.route
            _statuses.value = snapshot.statuses
            _preferences.value = snapshot.preferences
            _runState.value = snapshot.runState
            _pauseReason.value = snapshot.pauseReason
            _lastSync.value = snapshot.lastSync

            if (snapshot.route != null) {
                _availableRoutes.value = listOf(snapshot.route)
                addActivity("Rota anterior restaurada")
            }
        }
    }

    fun startLoading(message: String) {
        _busy.value = true
        _status.value = message
        _error.value = null
    }

    fun applySync(result: RouteSyncResult) {
        _availableRoutes.value = result.routes
        _lastSync.value = System.currentTimeMillis()
        _busy.value = false
        _status.value = "Sincronizado"
        _error.value = null

        val current = _route.value
        val selected = when {
            current != null -> result.routes.firstOrNull { it.routeKey == current.routeKey }
                ?: result.routes.firstOrNull()
            else -> result.routes.firstOrNull()
        }

        if (selected != null) selectRoute(selected)
        addActivity("${result.routes.size} rota(s) sincronizada(s)")
        persist()
    }

    fun selectRoute(newRoute: RomaneioRoute) {
        val oldRoute = _route.value
        val sameRoute = oldRoute?.routeKey == newRoute.routeKey

        val previousByBr = oldRoute?.packages?.associateBy { it.spxTn }.orEmpty()
        val newIds = newRoute.packages.map { it.spxTn }.toSet()

        val retainedOccurrences = if (sameRoute) {
            previousByBr.values.filter { oldPkg ->
                oldPkg.spxTn !in newIds &&
                    (_statuses.value[oldPkg.spxTn] == PackageStatus.OCCURRENCE ||
                        _statuses.value[oldPkg.spxTn] == PackageStatus.POSSIBLE_OCCURRENCE)
            }
        } else {
            emptyList()
        }

        val mergedPackages = (newRoute.packages + retainedOccurrences)
            .distinctBy { it.spxTn }
            .map { pkg ->
                val previous = if(sameRoute) previousByBr[pkg.spxTn] else null
                if(previous == null) pkg else pkg.copy(
                    recipientName = pkg.recipientName.ifBlank { previous.recipientName },
                    phone = pkg.phone.ifBlank { previous.phone }
                )
            }

        _route.value = newRoute.copy(packages = mergedPackages)

        if (!sameRoute) {
            _statuses.value = mergedPackages.associate { it.spxTn to (it.importedStatus ?: PackageStatus.PENDING) }
            _preferences.value = emptyMap()
            _runState.value = RouteRunState.IDLE
            _pauseReason.value = ""
        } else {
            val nextStatuses = _statuses.value.toMutableMap()
            mergedPackages.forEach { pkg ->
                val reported = pkg.importedStatus
                if (reported == PackageStatus.DELIVERED || (reported == PackageStatus.OCCURRENCE && nextStatuses[pkg.spxTn] != PackageStatus.DELIVERED)) nextStatuses[pkg.spxTn] = reported
                else nextStatuses.putIfAbsent(pkg.spxTn, reported ?: PackageStatus.PENDING)
            }
            _statuses.value = nextStatuses
        }

        _busy.value = false
        _status.value = "Rota carregada"
        _error.value = null
        addActivity("Rota ${newRoute.atId} carregada")
        persist()
    }

    data class ContactImportResult(val matched: Int, val linked: Int, val remaining: Int, val conflicts: Int)
    fun mergeContacts(expectedKey: String, rows: List<XlsxRomaneioParser.ContactRow>): ContactImportResult {
        val current = _route.value ?: error("Importe a rota primeiro.")
        require(current.routeKey == expectedKey) { "A rota foi alterada durante a importação." }
        val allowed = current.packages.map { it.spxTn.uppercase() }.toSet()
        val grouped = rows.filter { it.at == current.atId.uppercase() && it.br in allowed }.groupBy { it.br }
        require(grouped.isNotEmpty()) { "Nenhum BR deste arquivo pertence à AT selecionada." }
        var conflicts = 0
        val nextStatuses = _statuses.value.toMutableMap()
        val merged = current.packages.map { pkg ->
            val matches = grouped[pkg.spxTn.uppercase()].orEmpty()
            val phones = matches.map { it.phone }.filter { it.isNotBlank() }.distinct()
            val names = matches.map { it.name }.filter { it.isNotBlank() }.distinct()
            val states = matches.mapNotNull { it.status }.distinct()
            if (phones.size > 1 || names.size > 1 || states.size > 1 ||
                (phones.size == 1 && pkg.phone.isNotBlank() && phones.single().filter(Char::isDigit) != pkg.phone.filter(Char::isDigit))) {
                conflicts++
                pkg
            } else {
                val state = states.singleOrNull()
                if (state == PackageStatus.DELIVERED || (state == PackageStatus.OCCURRENCE && nextStatuses[pkg.spxTn] != PackageStatus.DELIVERED))
                    nextStatuses[pkg.spxTn] = state
                pkg.copy(recipientName = names.singleOrNull() ?: pkg.recipientName, phone = phones.singleOrNull() ?: pkg.phone)
            }
        }
        val updated = current.copy(packages = merged)
        _route.value = updated
        _availableRoutes.value = _availableRoutes.value.map { if(it.routeKey == expectedKey) updated else it }
        _statuses.value = nextStatuses
        val pending = merged.filter { nextStatuses[it.spxTn] != PackageStatus.DELIVERED }
        val linked = pending.count { it.phone.isNotBlank() }
        persist()
        addActivity("Importação de contatos: " + linked + "/" + pending.size + " pedidos ativos com telefone")
        return ContactImportResult(grouped.size, linked, pending.size-linked, conflicts)
    }

    fun finishUnifiedImport() {
        _busy.value = false
        _status.value = "Importação concluída"
        _error.value = null
        _lastSync.value = System.currentTimeMillis()
        persist()
    }

    fun fail(message: String) {
        _busy.value = false
        _status.value = "Falha na sincronização"
        _error.value = message
        addActivity(message, isWarning = true)
    }

    fun startDeliveries() {
        _runState.value = RouteRunState.IN_PROGRESS
        _pauseReason.value = ""
        addActivity("Entregas iniciadas")
        persist()
    }

    fun pause(reason: String) {
        _runState.value = RouteRunState.PAUSED
        _pauseReason.value = reason
        addActivity("Rota pausada${if (reason.isNotBlank()) ": $reason" else ""}")
        persist()
    }

    fun resume() {
        _runState.value = RouteRunState.IN_PROGRESS
        _pauseReason.value = ""
        addActivity("Entregas retomadas")
        persist()
    }

    fun markDelivered(br: String) {
        updateStatus(br, PackageStatus.DELIVERED)
        addActivity("Pedido $br marcado como entregue")
    }

    fun markOccurrence(br: String) {
        updateStatus(br, PackageStatus.OCCURRENCE)
        addActivity("Ocorrência registrada para $br", isWarning = true)
    }

    fun markPossibleOccurrence(br: String, reason: String = "Cliente informou que não há ninguém para receber") {
        updateStatus(br, PackageStatus.POSSIBLE_OCCURRENCE)
        addActivity("$br: $reason", isWarning = true)
    }

    fun retryDelivery(br: String) {
        updateStatus(br, PackageStatus.PENDING)
        addActivity("$br voltou para a sequência de entrega")
    }

    fun applyRemotePreferences(routeKey: String, incoming: Map<String, ClientPreference>) {
        val current = _route.value ?: return
        if (current.routeKey != routeKey) return
        val valid = current.packages.map { it.spxTn }.toSet()
        val changed = incoming.filter { (br, pref) ->
            br in valid && _statuses.value[br] != PackageStatus.DELIVERED &&
                (pref.confirmedAt ?: 0L) > (_preferences.value[br]?.confirmedAt ?: 0L)
        }
        if (changed.isEmpty()) return
        _preferences.value = _preferences.value + changed
        val updated = _statuses.value.toMutableMap()
        changed.forEach { (br, pref) ->
            if (pref.type == DeliveryPreferenceType.NOBODY_AVAILABLE && updated[br] == PackageStatus.PENDING)
                updated[br] = PackageStatus.POSSIBLE_OCCURRENCE
            else if (pref.type != DeliveryPreferenceType.NOBODY_AVAILABLE && updated[br] == PackageStatus.POSSIBLE_OCCURRENCE)
                updated[br] = PackageStatus.PENDING
        }
        _statuses.value = updated
        addActivity(changed.size.toString() + " novas respostas de clientes")
        persist()
    }

    fun setPreference(br: String, preference: ClientPreference) {
        _preferences.value = _preferences.value.toMutableMap().apply { put(br, preference) }
        if (preference.type == DeliveryPreferenceType.NOBODY_AVAILABLE) {
            markPossibleOccurrence(br)
        } else {
            addActivity("Cliente confirmou preferência para $br")
            persist()
        }
    }

    fun clearRoute() {
        _route.value = null
        _availableRoutes.value = emptyList()
        _statuses.value = emptyMap()
        _preferences.value = emptyMap()
        _runState.value = RouteRunState.IDLE
        _pauseReason.value = ""
        _error.value = null
        _status.value = "Pronto"
        _activities.value = emptyList()
        persist()
    }

    private fun updateStatus(br: String, status: PackageStatus) {
        _statuses.value = _statuses.value.toMutableMap().apply { put(br, status) }
        persist()
    }

    private fun addActivity(text: String, isWarning: Boolean = false) {
        val next = listOf(ActivityEntry(System.currentTimeMillis(), text, isWarning)) + _activities.value
        _activities.value = next.take(40)
    }

    private fun persist() {
        val context = appContext ?: return
        RoutePersistence.save(
            context = context,
            route = _route.value,
            statuses = _statuses.value,
            preferences = _preferences.value,
            runState = _runState.value,
            pauseReason = _pauseReason.value,
            lastSync = _lastSync.value
        )
    }
}
