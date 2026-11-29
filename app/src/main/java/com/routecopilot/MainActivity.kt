package com.routecopilot

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.routecopilot.data.ActivityEntry
import com.routecopilot.data.ClientPreference
import com.routecopilot.data.DeliveryPreferenceType
import com.routecopilot.data.GeoPoint
import com.routecopilot.data.PackageStatus
import com.routecopilot.data.RomaneioFolderStore
import com.routecopilot.data.RomaneioPackage
import com.routecopilot.data.RomaneioRepository
import com.routecopilot.data.RomaneioRoute
import com.routecopilot.data.RomaneioSession
import com.routecopilot.data.RouteLogic
import com.routecopilot.data.RouteRunState
import com.routecopilot.data.RouteStop
import com.routecopilot.map.GeocodingRepository
import com.routecopilot.map.RouteMapView
import com.routecopilot.navigation.WazeLauncher
import com.routecopilot.scanner.PackageScanner
import com.routecopilot.spx.SpxContactSync
import com.routecopilot.confirmation.ConfirmationPilot
import kotlinx.coroutines.delay
import android.net.Uri
import com.routecopilot.spx.SpxBridge
import com.routecopilot.spx.SpxSessionState
import com.routecopilot.spx.SpxStatus
import com.routecopilot.ui.theme.RouteCopilotTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Background = Color(0xFFF4F6FA)
private val Surface = Color(0xFFFFFFFF)
private val Surface2 = Color(0xFFE9EEF6)
private val Blue = Color(0xFF1459DB)
private val Cyan = Color(0xFF1459DB)
private val Orange = Color(0xFFED6508)
private val White = Color(0xFF17243D) // historical name; foreground on light cards
private val Muted = Color(0xFF59677C)
private val Success = Color(0xFF147A42)
private val Warning = Color(0xFF9C530B)
private val Danger = Color(0xFFB42318)
private val Navy = Color(0xFF17243D)
private val OnAccent = Color(0xFFFFFFFF)

class MainActivity : ComponentActivity() {

    private val accessibilityEnabled: MutableState<Boolean> = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        RomaneioSession.initialize(this)
        SpxBridge.refreshPresence(this)
        accessibilityEnabled.value = isAccessibilityServiceEnabled(this)

        setContent {
            RouteCopilotTheme {
                RouteCopilotApp(accessibilityEnabled.value)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (SpxContactSync.progress.value.active) SpxContactSync.finish("Interrompido pelo motorista.")
        accessibilityEnabled.value = isAccessibilityServiceEnabled(this)
        SpxBridge.refreshPresence(this)
    }
}

private enum class AppScreen {
    HOME,
    ROUTE_PICKER,
    ROUTE,
    CLIENTS,
    PERFORMANCE,
    MAP
}

@Composable
private fun RouteCopilotApp(accessibilityEnabled: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val route by RomaneioSession.route.collectAsState()
    val routes by RomaneioSession.availableRoutes.collectAsState()
    val statuses by RomaneioSession.statuses.collectAsState()
    val preferences by RomaneioSession.preferences.collectAsState()
    val runState by RomaneioSession.runState.collectAsState()
    val pauseReason by RomaneioSession.pauseReason.collectAsState()
    val busy by RomaneioSession.busy.collectAsState()
    val statusText by RomaneioSession.status.collectAsState()
    val error by RomaneioSession.error.collectAsState()
    val lastSync by RomaneioSession.lastSync.collectAsState()
    val activities by RomaneioSession.activities.collectAsState()
    val spxStatus by SpxSessionState.status.collectAsState()

    var screen by rememberSaveable { mutableStateOf(AppScreen.HOME) }
    var manualScan by remember { mutableStateOf(false) }
    var manualValue by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf("") }
    val contactState by SpxContactSync.progress.collectAsState()
    val portal by ConfirmationPilot.state.collectAsState()
    LaunchedEffect(route?.routeKey, portal.base, portal.tokens) {
        val key = route?.routeKey ?: return@LaunchedEffect
        if (portal.routeKey != key || portal.tokens.isEmpty()) return@LaunchedEffect
        while (true) {
            ConfirmationPilot.poll(key)?.let { RomaneioSession.applyRemotePreferences(key, it) }
            delay(5000)
        }
    }
    var folderUri by remember { mutableStateOf(RomaneioFolderStore.get(context)) }
    var coordinates by remember { mutableStateOf<Map<String, GeoPoint>>(emptyMap()) }
    var geocodeProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var scannedPackage by remember { mutableStateOf<RomaneioPackage?>(null) }

    fun sync() {
        val uri = RomaneioFolderStore.get(context)
        if (uri == null) return
        if (busy) return

        scope.launch {
            RomaneioSession.startLoading("Sincronizando...")
            runCatching {
                RomaneioRepository.syncLatestRoutes(context, uri)
            }.onSuccess { result ->
                RomaneioSession.applySync(result)
                screen = if (result.routes.size > 1) AppScreen.ROUTE_PICKER else AppScreen.ROUTE
            }.onFailure { throwable ->
                RomaneioSession.fail(throwable.message ?: "Não foi possível sincronizar.")
            }
        }
    }

    val directImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) scope.launch {
            val start = android.os.SystemClock.elapsedRealtime()
            RomaneioSession.startLoading("Importando pedidos...")
            runCatching { RomaneioRepository.importDocument(context, uri) }
                .onSuccess { result ->
                    RomaneioSession.applySync(result)
                    screen = if (result.routes.size > 1) AppScreen.ROUTE_PICKER else AppScreen.ROUTE
                    Toast.makeText(context, "Importação: " + (android.os.SystemClock.elapsedRealtime()-start) + " ms", Toast.LENGTH_SHORT).show()
                }
                .onFailure { RomaneioSession.fail("Não foi possível importar o XLSX selecionado.") }
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            RomaneioFolderStore.save(context, uri)
            folderUri = uri
            sync()
        }
    }

    val activeRoute = route
    val activeStops = remember(activeRoute, statuses, coordinates) {
        activeRoute?.let { RouteLogic.buildStops(it, statuses, coordinates) }.orEmpty()
    }

    LaunchedEffect(activeRoute?.routeKey, activeRoute?.packages, statuses) {
        geocodeProgress = null
        coordinates = activeRoute?.let { loaded ->
            RouteLogic.buildStops(loaded, statuses).mapNotNull { stop ->
                stop.coordinate?.let { stop.id to it }
            }.toMap()
        }.orEmpty()
    }

    Column(Modifier.fillMaxSize().background(Background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
    when (screen) {
        AppScreen.HOME -> HomeScreen(
            spxStatus = spxStatus,
            accessibilityEnabled = accessibilityEnabled,
            hasRoute = route != null,
            route = route,
            statuses = statuses,
            runState = runState,
            lastSync = lastSync,
            busy = busy,
            statusText = statusText,
            error = error,
            onSync = {
                directImport.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream"))
            },
            onContinue = { screen = AppScreen.ROUTE },
            onClients = { screen = AppScreen.CLIENTS },
            confirmedCount = preferences.count { (br, pref) -> route?.packages?.any { it.spxTn == br && statuses[br] != PackageStatus.DELIVERED } == true && pref.confirmedAt != null && pref.type != DeliveryPreferenceType.NONE && pref.type != DeliveryPreferenceType.NOBODY_AVAILABLE },
            onSpx = {
                if (!accessibilityEnabled) {
                    openAccessibilitySettings(context)
                } else {
                    SpxBridge.openForOfficialAction(context)
                }
            }
        )

        AppScreen.ROUTE_PICKER -> RoutePickerScreen(
            routes = routes,
            onSelect = {
                RomaneioSession.selectRoute(it)
                screen = AppScreen.ROUTE
            },
            onHome = { screen = AppScreen.HOME }
        )

        AppScreen.ROUTE -> RouteScreen(
            route = route,
            statuses = statuses,
            preferences = preferences,
            runState = runState,
            pauseReason = pauseReason,
            stops = activeStops,
            coordinates = coordinates,
            geocodeProgress = geocodeProgress,
            activities = activities,
            spxStatus = spxStatus,
            onHome = { screen = AppScreen.HOME },
            onExpandMap = { screen = AppScreen.MAP },
            onClients = { screen = AppScreen.CLIENTS },
            onStart = RomaneioSession::startDeliveries,
            onPause = RomaneioSession::pause,
            onResume = RomaneioSession::resume,
            onScan = {
                startRouteScanner(
                    context = context,
                    route = route,
                    onFound = { scannedPackage = it },
                    onFallback = { manualScan = true; manualValue = ""; manualError = "" }
                )
            },
            onNavigate = { stop ->
                val pkg = stop.activePackages.firstOrNull()
                if (pkg != null) WazeLauncher.navigate(context, pkg.navigationAddress)
            },
            onRetry = RomaneioSession::retryDelivery,
            onSpx = {
                if (!accessibilityEnabled) openAccessibilitySettings(context)
                else SpxBridge.openForOfficialAction(context)
            }
        )

        AppScreen.CLIENTS -> ClientsScreen(route, statuses, preferences, contactState,
            onRoute = { screen = AppScreen.ROUTE },
            onImport = { directImport.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream")) })
        AppScreen.PERFORMANCE -> PerformanceScreen(route, statuses, preferences)
        AppScreen.MAP -> FullMapScreen(
            route = route,
            stops = activeStops,
            coordinates = coordinates,
            geocodeProgress = geocodeProgress,
            onClose = { screen = AppScreen.ROUTE }
        )
    }

        }
        if (screen != AppScreen.MAP && screen != AppScreen.ROUTE_PICKER) {
            DashboardTabs(screen) { screen = it }
        }
    }

    if (manualScan) {
        AlertDialog(
            onDismissRequest = { manualScan = false },
            title = { Text("Localizar pedido pelo BR") },
            text = {
                Column {
                    Text("Se a câmera falhar, digite o código da etiqueta.")
                    OutlinedTextField(value = manualValue, onValueChange = { manualValue = it; manualError = "" },
                        label = { Text("Código BR") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (manualError.isNotBlank()) Text(manualError, color = Danger)
                }
            },
            confirmButton = { TextButton(onClick = {
                val code = manualValue.trim().replace(" ", "")
                val pkg = route?.packages?.firstOrNull { it.spxTn.equals(code, true) }
                if (pkg == null) manualError = "Pedido não localizado nesta rota."
                else { manualScan = false; scannedPackage = pkg }
            }) { Text("LOCALIZAR") } },
            dismissButton = { TextButton(onClick = { manualScan = false }) { Text("Cancelar") } }
        )
    }

    scannedPackage?.let { pkg ->
        ScanResultDialog(
            pkg = pkg,
            onDismiss = { scannedPackage = null },
            onDelivered = {
                RomaneioSession.markDelivered(pkg.spxTn)
                scannedPackage = null
            },
            onOccurrence = {
                RomaneioSession.markOccurrence(pkg.spxTn)
                scannedPackage = null
            },
            onOfficialSpx = {
                scannedPackage = null
                if (!accessibilityEnabled) openAccessibilitySettings(context)
                else SpxBridge.openForOfficialAction(context)
            }
        )
    }
}

@Composable
private fun HomeScreen(
    spxStatus: SpxStatus,
    accessibilityEnabled: Boolean,
    hasRoute: Boolean,
    route: RomaneioRoute?,
    statuses: Map<String, PackageStatus>,
    runState: RouteRunState,
    lastSync: Long,
    busy: Boolean,
    statusText: String,
    error: String?,
    onSync: () -> Unit,
    onContinue: () -> Unit,
    onClients: () -> Unit,
    confirmedCount: Int,
    onSpx: () -> Unit
) {
    val total = route?.packages?.size ?: 0
    val delivered = route?.packages?.count { statuses[it.spxTn] == PackageStatus.DELIVERED } ?: 0
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 18.dp)
    ) {
        item {
            Column(Modifier.fillMaxWidth().background(Navy).padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RcGlyph("route", OnAccent, Modifier.size(34.dp))
                    Spacer(Modifier.size(9.dp))
                    Text("Route", color = OnAccent, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Copilot", color = Color(0xFFFF841F), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.height(8.dp))
                Text("Entregas mais rápidas com confirmação do cliente", color = OnAccent, fontSize = 15.sp)
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(18.dp)).padding(16.dp)) {
                    Text("Rota de hoje", color = Navy, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(total.toString() + " pedidos", color = Navy, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp)
                    if (route != null) Text(route.atId, color = Muted, fontSize = 11.sp)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricBox(Modifier.weight(1f), (total - delivered).toString(), "Pendentes", Orange)
                        MetricBox(Modifier.weight(1f), delivered.toString(), "Entregues", Success)
                    }
                }
                Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(18.dp)).clickable(onClick = onClients).padding(16.dp)) {
                    Text("Clientes confirmados", fontWeight = FontWeight.Bold, color = Navy)
                    Text(confirmedCount.toString(), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Blue)
                    Text("Já confirmaram disponibilidade • pedidos ativos", color = Muted, fontSize = 12.sp)
                }
                ActionButton(if (busy) "IMPORTANDO..." else "IMPORTAR ROTA", Blue, onSync, !busy)
                ActionButton(if (runState == RouteRunState.IN_PROGRESS) "CONTINUAR ROTA" else "INICIAR ROTA", Orange, {
                    if (runState == RouteRunState.IDLE) RomaneioSession.startDeliveries()
                    onContinue()
                }, hasRoute && !busy)
                if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Blue)
                    Text(statusText, Modifier.padding(start = 10.dp), color = Muted)
                }
                if (error != null) Text(error, color = Danger)
                SpxStatusCard(spxStatus, accessibilityEnabled, onSpx)
                if (lastSync > 0L) Text("Última importação: " + formatTime(lastSync), color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun RcGlyph(kind: String, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        fun line(a: Float, b: Float, c: Float, d: Float) =
            drawLine(tint, Offset(a*w,b*h), Offset(c*w,d*h), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        fun ring(x: Float,y: Float,r: Float) =
            drawCircle(tint, r*w, Offset(x*w,y*h), style = Stroke(2.dp.toPx()))
        when (kind) {
            "home" -> {
                line(.14f,.46f,.5f,.13f); line(.5f,.13f,.86f,.46f)
                line(.24f,.40f,.24f,.85f); line(.24f,.85f,.76f,.85f)
                line(.76f,.85f,.76f,.40f); line(.43f,.85f,.43f,.60f)
                line(.43f,.60f,.58f,.60f); line(.58f,.60f,.58f,.85f)
            }
            "clients" -> {
                ring(.43f,.31f,.14f); ring(.74f,.39f,.09f)
                line(.16f,.82f,.22f,.62f); line(.22f,.62f,.64f,.62f)
                line(.64f,.62f,.7f,.82f); line(.77f,.65f,.86f,.8f)
            }
            "performance" -> {
                line(.19f,.84f,.86f,.84f); line(.22f,.70f,.22f,.43f)
                line(.48f,.70f,.48f,.29f); line(.74f,.70f,.74f,.13f)
            }
            else -> {
                ring(.28f,.75f,.13f); ring(.72f,.24f,.13f)
                line(.40f,.75f,.68f,.75f); line(.68f,.75f,.68f,.38f)
            }
        }
    }
}

@Composable
private fun DashboardTabs(screen: AppScreen, onSelect: (AppScreen) -> Unit) {
    val tabs = listOf(Triple(AppScreen.HOME,"Início","home"), Triple(AppScreen.ROUTE,"Rota","route"),
        Triple(AppScreen.CLIENTS,"Clientes","clients"), Triple(AppScreen.PERFORMANCE,"Desempenho","performance"))
    Row(Modifier.fillMaxWidth().background(Surface).padding(horizontal = 4.dp, vertical = 9.dp)) {
        tabs.forEach { (tab, label, glyph) ->
            val selected = screen == tab
            val tint = if (selected) Orange else Muted
            Column(Modifier.weight(1f).clickable { onSelect(tab) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                RcGlyph(glyph,tint,Modifier.size(23.dp))
                Text(label,color = tint,fontSize = 10.sp,fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

private fun clientStatus(pref: ClientPreference?): Pair<String, Color> =
    when {
        pref?.confirmedAt == null || pref.type == DeliveryPreferenceType.NONE -> "Sem resposta" to Muted
        pref.type == DeliveryPreferenceType.NOBODY_AVAILABLE -> "Indisponível" to Danger
        pref.type == DeliveryPreferenceType.HANDS -> "Em casa" to Success
        else -> "Recebimento confirmado" to Blue
    }

@Composable
private fun ClientsScreen(route: RomaneioRoute?, statuses: Map<String, PackageStatus>,
    preferences: Map<String, ClientPreference>, contactState: SpxContactSync.Progress,
    onRoute: () -> Unit, onImport: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val portal by ConfirmationPilot.state.collectAsState()
    var configure by remember { mutableStateOf(false) }
    var baseInput by remember { mutableStateOf("") }
    var keyInput by remember { mutableStateOf("") }
    var allowedMessaging by remember(route?.routeKey) { mutableStateOf(false) }
    val packages = route?.packages.orEmpty()
    var importingContacts by remember { mutableStateOf(false) }
    var contactResult by remember(route?.routeKey) { mutableStateOf("") }
    val contactLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val key = route?.routeKey
        if(uri != null && key != null && !importingContacts) {
            importingContacts = true
            scope.launch {
                try {
                    val rows = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("Não foi possível abrir o arquivo.")
                        com.routecopilot.data.XlsxRomaneioParser.parseContacts(bytes)
                    }
                    val result = RomaneioSession.mergeContacts(key,rows)
                    contactResult = "BRs encontrados: " + result.matched + " • telefones ativos: " + result.linked + " • faltam: " + result.remaining + " • conflitos: " + result.conflicts
                } catch (e: Exception) {
                    contactResult = e.message?.takeIf { it.startsWith("O arquivo") || it.startsWith("Nenhum BR") || it.startsWith("A rota") } ?: "Falha ao importar contatos. Confira o formato XLSX."
                } finally { importingContacts = false }
            }
        }
    }
    val contacts = emptyMap<String, String>() // authorized import only
    val pending = packages.filter { statuses[it.spxTn] != PackageStatus.DELIVERED }
    val linked = pending.count { it.phone.isNotBlank() || contacts.containsKey(it.spxTn.uppercase()) }
    val confirmed = pending.count { clientStatus(preferences[it.spxTn]).second in listOf(Success,Blue) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Confirmação do cliente", color = Navy, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
            Text("Acompanhe a disponibilidade antes de navegar.", color = Muted, fontSize = 13.sp)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricBox(Modifier.weight(1f), linked.toString() + "/" + pending.size, "Contatos identificados", Blue)
                MetricBox(Modifier.weight(1f), confirmed.toString(), "Confirmados", Success)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(Surface,RoundedCornerShape(16.dp)).padding(14.dp)) {
                Text("Mensagem preparada", color = Navy,fontWeight = FontWeight.Bold)
                Text("Olá! Sua encomenda está em rota de entrega. Confirme se haverá alguém para receber.", color = Muted,fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Text(portal.message, color = Muted,fontSize = 12.sp)
                TextButton(onClick = { baseInput = portal.base; keyInput = ""; configure = true }) { Text("Configurar servidor piloto") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = allowedMessaging, onCheckedChange = { allowedMessaging = it })
                    Text("Tenho autorização para utilizar os contatos e enviar avisos desta rota.", color = Muted,fontSize = 12.sp)
                }
                if (route != null) ActionButton("PREPARAR LINKS", Orange, {
                    scope.launch { ConfirmationPilot.prepare(route.routeKey, pending.map { it.spxTn }) }
                }, portal.base.isNotBlank() && allowedMessaging && !portal.busy && pending.isNotEmpty())
                Spacer(Modifier.height(8.dp))
                ActionButton(if(importingContacts) "IMPORTANDO CONTATOS..." else "IMPORTAR CONTATOS", Orange, {
                    contactLauncher.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","application/octet-stream"))
                }, route != null && allowedMessaging && !importingContacts)
                if (contactResult.isNotBlank()) Text(contactResult, color = Navy, fontSize = 12.sp)
                Text("Arquivo autorizado com AT, BR e telefone; nome e status opcionais. Complementa a rota sem substituir os pedidos. O romaneio SPX comum não contém os telefones.", color = Muted,fontSize = 12.sp)
                if (route == null) TextButton(onClick = onImport) { Text("Importar rota primeiro") }
            }
        }
        item {
            Text("Pedidos e respostas", color = Navy, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            OutlinedTextField(search,{search=it},label={Text("Buscar nome, BR ou bairro")},singleLine=true,modifier=Modifier.fillMaxWidth())
        }
        items(packages.filter { search.isBlank() || listOf(it.recipientName,it.spxTn,it.bairro).any { v -> v.contains(search,true) } },key={it.spxTn}) { pkg ->
            val state = if (statuses[pkg.spxTn] == PackageStatus.DELIVERED) "Entregue" to Success else clientStatus(preferences[pkg.spxTn])
            Row(Modifier.fillMaxWidth().background(Surface,RoundedCornerShape(12.dp)).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(pkg.recipientName.ifBlank { "Destinatário não informado" },color=Navy,fontWeight=FontWeight.Bold,fontSize=14.sp)
                    Text(pkg.spxTn+" • "+pkg.bairro,color=Muted,fontSize=11.sp)
                    Text(if(pkg.phone.isNotBlank() || contacts.containsKey(pkg.spxTn.uppercase())) "Contato identificado" else "Contato não disponível",color=Muted,fontSize=11.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(state.first,color=state.second,fontWeight=FontWeight.Bold,fontSize=11.sp)
                    val link = if (portal.routeKey == route?.routeKey) ConfirmationPilot.link(pkg.spxTn) else null
                    if (link != null && statuses[pkg.spxTn] != PackageStatus.DELIVERED && allowedMessaging) {
                        TextButton(onClick = {
                            val message = "Olá! Sua encomenda está em rota de entrega. Confirme se haverá alguém para receber: " + link
                            val digits = pkg.phone.filter(Char::isDigit)
                            val phone = if (digits.length in 10..11) "55" + digits else digits
                            val intent = if (phone.startsWith("55") && phone.length in 12..13)
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + phone + "?text=" + Uri.encode(message)))
                            else Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT,message) }, "Compartilhar link")
                            runCatching { context.startActivity(intent) }.onFailure { Toast.makeText(context,"Não foi possível abrir o compartilhamento.",Toast.LENGTH_SHORT).show() }
                        }) { Text("Enviar aviso") }
                    }
                }
            }
        }
    }
    if (configure) AlertDialog(onDismissRequest = { configure = false; keyInput = "" },
        title = { Text("Servidor piloto") },
        text = { Column {
            Text("Use o servidor HTTPS implantado e a chave privada do piloto. Não compartilhe a chave.")
            OutlinedTextField(baseInput,{baseInput=it},label={Text("URL HTTPS")},singleLine=true)
            OutlinedTextField(keyInput,{keyInput=it},label={Text("Chave privada")},singleLine=true,
                visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
        } },
        confirmButton = { TextButton(onClick = {
            if (ConfirmationPilot.configure(baseInput,keyInput)) { configure=false; keyInput="" }
            else Toast.makeText(context,"Informe URL HTTPS e chave de 32 caracteres ou mais.",Toast.LENGTH_LONG).show()
        }) { Text("Salvar nesta sessão") } },
        dismissButton = { TextButton(onClick = { configure=false; keyInput="" }) { Text("Cancelar") } })
}

@Composable
private fun PerformanceScreen(route: RomaneioRoute?, statuses: Map<String, PackageStatus>, preferences: Map<String, ClientPreference>) {
    val packages = route?.packages.orEmpty()
    val total = packages.size
    val delivered = packages.count { statuses[it.spxTn] == PackageStatus.DELIVERED }
    val confirmed = packages.count { clientStatus(preferences[it.spxTn]).second in listOf(Success,Blue) }
    val completion = if(total > 0) delivered.toFloat()/total else 0f
    LazyColumn(Modifier.fillMaxSize(),contentPadding=androidx.compose.foundation.layout.PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { Text("Desempenho",color=Navy,fontSize=24.sp,fontWeight=FontWeight.ExtraBold) }
        item { Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            MetricBox(Modifier.weight(1f), "—", "Tentativas evitadas", Success)
            MetricBox(Modifier.weight(1f), "—", "Tempo economizado", Blue)
        } }
        item { Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            MetricBox(Modifier.weight(1f),confirmed.toString(),"Confirmações",Orange)
            MetricBox(Modifier.weight(1f),"—","Entregas por hora",Blue)
        } }
        item {
            Column(Modifier.fillMaxWidth().background(Surface,RoundedCornerShape(16.dp)).padding(16.dp)) {
                Text("Progresso da rota",color=Navy,fontWeight=FontWeight.Bold)
                Text(delivered.toString()+" de "+total+" pedidos entregues",color=Muted)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(10.dp).background(Surface2,RoundedCornerShape(8.dp))) {
                    Box(Modifier.fillMaxWidth(completion).height(10.dp).background(Success,RoundedCornerShape(8.dp)))
                }
                Spacer(Modifier.height(8.dp))
                Text("Os indicadores de economia e ritmo exigem histórico de entregas e medições reais.",color=Muted,fontSize=12.sp)
            }
        }
        item {
            Text("Mais confirmações = entregas mais rápidas",color=Orange,fontWeight=FontWeight.Bold,
                modifier=Modifier.fillMaxWidth().background(Color(0xFFFFEDD9),RoundedCornerShape(14.dp)).padding(16.dp))
        }
    }
}

@Composable
private fun SpxStatusCard(
    status: SpxStatus,
    accessibilityEnabled: Boolean,
    onClick: () -> Unit
) {
    val (label, color) = when {
        !accessibilityEnabled -> "Ativar integração" to Warning
        status == SpxStatus.CONNECTED -> "Conectado" to Success
        status == SpxStatus.AUTH_REQUIRED -> "Autenticação necessária" to Warning
        status == SpxStatus.UNAVAILABLE -> "Indisponível" to Danger
        else -> "Verificar conexão" to Cyan
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Surface, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.size(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text("SPX", color = White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(label, color = color, fontSize = 12.sp)
        }
        Text("›", color = Muted, fontSize = 24.sp)
    }
}

@Composable
private fun RoutePickerScreen(
    routes: List<RomaneioRoute>,
    onSelect: (RomaneioRoute) -> Unit,
    onHome: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(20.dp)
    ) {
        Text("‹ Início", color = Cyan, modifier = Modifier.clickable(onClick = onHome))
        Spacer(Modifier.height(18.dp))
        Text("ROTAS DO DIA", color = White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
        Text("AT diferente é mantida como rota separada.", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(routes, key = { it.routeKey }) { route ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Surface, RoundedCornerShape(16.dp))
                        .clickable { onSelect(route) }
                        .padding(16.dp)
                ) {
                    Text(route.atId, color = White, fontWeight = FontWeight.Bold)
                    Text("${route.packages.size} pedidos • ${route.loadDate ?: "data não identificada"}", color = Muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun RouteScreen(
    route: RomaneioRoute?,
    statuses: Map<String, PackageStatus>,
    preferences: Map<String, ClientPreference>,
    runState: RouteRunState,
    pauseReason: String,
    stops: List<RouteStop>,
    coordinates: Map<String, GeoPoint>,
    geocodeProgress: Pair<Int, Int>?,
    activities: List<ActivityEntry>,
    spxStatus: SpxStatus,
    onHome: () -> Unit,
    onExpandMap: () -> Unit,
    onClients: () -> Unit,
    onStart: () -> Unit,
    onPause: (String) -> Unit,
    onResume: () -> Unit,
    onScan: () -> Unit,
    onNavigate: (RouteStop) -> Unit,
    onRetry: (String) -> Unit,
    onSpx: () -> Unit
) {
    if (route == null) {
        Box(modifier = Modifier.fillMaxSize().background(Background), contentAlignment = Alignment.Center) {
            Text("Nenhuma rota carregada.", color = White)
        }
        return
    }

    val context = LocalContext.current
    val contactCount = route.packages.count { statuses[it.spxTn] != PackageStatus.DELIVERED && it.phone.isNotBlank() }

    val pending = route.packages.count {
        (statuses[it.spxTn] ?: PackageStatus.PENDING) == PackageStatus.PENDING
    }
    val occurrences = route.packages.count {
        val status = statuses[it.spxTn] ?: PackageStatus.PENDING
        status == PackageStatus.OCCURRENCE || status == PackageStatus.POSSIBLE_OCCURRENCE
    }
    val activePackages = route.packages.count {
        statuses[it.spxTn] != PackageStatus.DELIVERED
    }
    val nextStop = stops.firstOrNull { stop -> stop.activePackages.any { pkg ->
        statuses[pkg.spxTn] == PackageStatus.PENDING && preferences[pkg.spxTn]?.let { it.confirmedAt != null && it.type != DeliveryPreferenceType.NONE && it.type != DeliveryPreferenceType.NOBODY_AVAILABLE } == true
    } } ?: RouteLogic.nextStop(route, statuses, coordinates)

    var showPauseDialog by remember { mutableStateOf(false) }
    var showActivity by remember { mutableStateOf(false) }
    var selectedStatusPackage by remember { mutableStateOf<RomaneioPackage?>(null) }
    var showDelivered by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("‹", color = Cyan, fontSize = 30.sp, modifier = Modifier.clickable(onClick = onHome))
            Spacer(Modifier.size(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("ROTA", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(route.atId, color = White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (runState != RouteRunState.IDLE) {
                Text(
                    "Bipar",
                    fontSize = 28.sp,
                    modifier = Modifier.clickable(onClick = onScan).padding(6.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                RouteSummary(
                    pending = pending,
                    occurrences = occurrences,
                    activePackages = activePackages,
                    stops = stops.size,
                    runState = runState,
                    pauseReason = pauseReason
                )
            }


            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Surface, RoundedCornerShape(18.dp))
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("MAPA DA ROTA", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("Expandir", color = Cyan, fontSize = 11.sp, modifier = Modifier.clickable(onClick = onExpandMap))
                    }
                    RouteMapView(
                        stops = stops,
                        coordinates = coordinates,
                        modifier = Modifier.fillMaxWidth().height(210.dp).background(Surface2, RoundedCornerShape(14.dp))
                    )
                    Text("Mapa: " + stops.count { it.coordinate != null } + "/" + stops.size + " paradas • " + stops.filter { it.coordinate != null }.sumOf { it.activePackages.size } + "/" + activePackages + " pedidos ativos", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
                    geocodeProgress?.let { (done, total) ->
                        Text("Preparando endereços: $done/$total", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(8.dp))
                    }
                }
            }

            if (runState == RouteRunState.IDLE) {
                item {
                    ActionButton("INICIAR ENTREGAS", Orange, onStart)
                }
            } else {
                item {
                    OperationCard(
                        runState = runState,
                        nextStop = nextStop,
                        onScan = onScan,
                        onNavigate = { nextStop?.let(onNavigate) },
                        onPause = { showPauseDialog = true },
                        onResume = onResume
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Surface, RoundedCornerShape(14.dp))
                        .clickable { showActivity = !showActivity }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Atividade", color = White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(if (showActivity) "⌃" else "⌄", color = Muted)
                }
                if (showActivity) {
                    activities.take(8).forEach { entry ->
                        Text(
                            text = "${if (entry.isWarning) "⚠" else "✓"} ${entry.text}",
                            color = if (entry.isWarning) Warning else Muted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            item {
                Text("PEDIDOS", color = White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Situação local • confira no SPX as entregas já baixadas.", color = Muted, fontSize = 11.sp)
                TextButton(onClick = onClients) { Text("Confirmações e contatos (" + contactCount + ")") }
                TextButton(onClick = { showDelivered = !showDelivered }) { Text(if(showDelivered) "Ocultar entregues" else "Ver também entregues") }
            }

            items(
                items = route.packages.filter { showDelivered || statuses[it.spxTn] != PackageStatus.DELIVERED },
                key = { it.spxTn }
            ) { pkg ->
                PackageCard(
                    pkg = pkg,
                    status = statuses[pkg.spxTn] ?: PackageStatus.PENDING,
                    preference = preferences[pkg.spxTn],
                    onNavigate = { WazeLauncher.navigate(context, pkg.navigationAddress) },
                    onRetry = { onRetry(pkg.spxTn) },
                    onStatus = { selectedStatusPackage = pkg }
                )
            }

            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "SPX ${when (spxStatus) { SpxStatus.CONNECTED -> "● conectado"; SpxStatus.AUTH_REQUIRED -> "● autenticação necessária"; SpxStatus.UNAVAILABLE -> "● indisponível"; else -> "○ verificando" }}",
                    color = if (spxStatus == SpxStatus.CONNECTED) Success else Muted,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable(onClick = onSpx).padding(vertical = 8.dp)
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    selectedStatusPackage?.let { pkg ->
        AlertDialog(onDismissRequest = { selectedStatusPackage = null }, title = { Text("Atualizar controle local") },
            text = { Column { Text(pkg.spxTn); Text("Registre somente a situação já conferida no SPX. Não altera a baixa oficial.") } },
            confirmButton = { Column {
                TextButton(onClick = { RomaneioSession.markDelivered(pkg.spxTn); selectedStatusPackage = null }) { Text("Já entregue") }
                TextButton(onClick = { RomaneioSession.markOccurrence(pkg.spxTn); selectedStatusPackage = null }) { Text("Ocorrência") }
                TextButton(onClick = { RomaneioSession.retryDelivery(pkg.spxTn); selectedStatusPackage = null }) { Text("Pendente") }
            } }, dismissButton = { TextButton(onClick = { selectedStatusPackage = null }) { Text("Cancelar") } })
    }

    if (showPauseDialog) {
        PauseDialog(
            onDismiss = { showPauseDialog = false },
            onConfirm = {
                onPause(it)
                showPauseDialog = false
            }
        )
    }
}

@Composable
private fun RouteSummary(
    pending: Int,
    occurrences: Int,
    activePackages: Int,
    stops: Int,
    runState: RouteRunState,
    pauseReason: String
) {
    Column(
        modifier = Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(18.dp)).padding(16.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricBox(Modifier.weight(1f), pending.toString(), "Para entregar", Cyan)
            MetricBox(Modifier.weight(1f), occurrences.toString(), "Ocorrências", Orange)
        }
        Spacer(Modifier.height(10.dp))
        Text("$activePackages pedidos ativos • $stops paradas físicas", color = Muted, fontSize = 12.sp)
        when (runState) {
            RouteRunState.IN_PROGRESS -> Text("EM ROTA", color = Success, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            RouteRunState.PAUSED -> Text("PAUSADA${if (pauseReason.isNotBlank()) " • $pauseReason" else ""}", color = Warning, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            RouteRunState.IDLE -> Unit
        }
    }
}

@Composable
private fun MetricBox(modifier: Modifier, value: String, label: String, accent: Color) {
    Column(modifier = modifier.background(Surface2, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(value, color = accent, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
        Text(label, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun OperationCard(
    runState: RouteRunState,
    nextStop: RouteStop?,
    onScan: () -> Unit,
    onNavigate: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(18.dp)).padding(16.dp)
    ) {
        Text("PRÓXIMA PARADA", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        if (nextStop == null) {
            Text("Nenhuma entrega pendente na sequência principal.", color = White, fontWeight = FontWeight.Bold)
        } else {
            val first = nextStop.activePackages.firstOrNull()
            Text("${nextStop.stopNumber}. ${first?.recipientName?.takeIf { it.isNotBlank() } ?: "Cliente"}", color = White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(nextStop.address, color = Muted, fontSize = 13.sp)
            Text(nextStop.bairro.ifBlank { "Bairro não informado" }, color = Muted, fontSize = 12.sp)
            Text("${nextStop.activePackages.size} pedido(s) nesta parada", color = Cyan, fontSize = 11.sp)
        }

        Spacer(Modifier.height(14.dp))
        if (runState == RouteRunState.PAUSED) {
            ActionButton("RETOMAR", Success, onResume)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(Modifier.weight(1f), "BIPAR", Orange, onScan)
                SmallButton(Modifier.weight(1f), "NAVEGAR", Blue, onNavigate)
                SmallButton(Modifier.weight(1f), "PAUSAR", Surface2, onPause)
            }
        }
    }
}

@Composable
private fun PackageCard(
    pkg: RomaneioPackage,
    status: PackageStatus,
    preference: ClientPreference?,
    onNavigate: () -> Unit,
    onRetry: () -> Unit,
    onStatus: () -> Unit
) {
    val accent = when (status) {
        PackageStatus.PENDING -> Cyan
        PackageStatus.POSSIBLE_OCCURRENCE, PackageStatus.OCCURRENCE -> Orange
        PackageStatus.DELIVERED -> Success
    }

    Column(
        modifier = Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(16.dp)).padding(14.dp)
    ) {
        Text("Nome: ${pkg.recipientName.ifBlank { "Não informado" }}", color = White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text("End: ${pkg.destinationAddress.ifBlank { "Não informado" }}", color = White, fontSize = 13.sp)
        Text("Bairro: ${pkg.bairro.ifBlank { "Não informado" }}", color = White, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Text(pkg.spxTn, color = Muted, fontSize = 11.sp)
        Text(statusLabel(status), color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)

        preference?.takeIf { it.type != DeliveryPreferenceType.NONE }?.let { pref ->
            Spacer(Modifier.height(7.dp))
            Text(preferenceLabel(pref), color = Warning, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (pref.hasKeyword && pref.keyword.isNotBlank()) {
                Text("Palavra-chave: ${pref.keyword}", color = White, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status != PackageStatus.DELIVERED) SmallButton(Modifier.weight(1f), "NAVEGAR", Blue, onNavigate)
            SmallButton(Modifier.weight(1f), "SITUAÇÃO", Surface2, onStatus)
            if (status == PackageStatus.OCCURRENCE || status == PackageStatus.POSSIBLE_OCCURRENCE) {
                SmallButton(Modifier.weight(1f), "TENTAR ENTREGA", Surface2, onRetry)
            }
        }
    }
}

@Composable
private fun FullMapScreen(
    route: RomaneioRoute?,
    stops: List<RouteStop>,
    coordinates: Map<String, GeoPoint>,
    geocodeProgress: Pair<Int, Int>?,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().background(Background).windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("‹", color = Cyan, fontSize = 30.sp, modifier = Modifier.clickable(onClick = onClose))
            Spacer(Modifier.size(8.dp))
            Column {
                Text("MAPA DA ROTA", color = White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text(route?.atId.orEmpty(), color = Muted, fontSize = 11.sp)
            }
        }

        RouteMapView(
            stops = stops,
            coordinates = coordinates,
            modifier = Modifier.fillMaxWidth().weight(1f),
            interactive = true
        )

        geocodeProgress?.let { (done, total) ->
            Text("Preparando $done/$total", color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun PauseDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val options = listOf("Almoço", "Abastecimento", "Manutenção", "Pausa operacional")
    var selected by remember { mutableStateOf(options.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pausar rota") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    Text(
                        text = if (selected == option) "● $option" else "○ $option",
                        modifier = Modifier.fillMaxWidth().clickable { selected = option }.padding(6.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) { Text("CONFIRMAR") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("FECHAR") }
        }
    )
}

private fun startRouteScanner(
    context: Context,
    route: RomaneioRoute?,
    onFound: (RomaneioPackage) -> Unit,
    onFallback: () -> Unit = {}
) {
    val activity = context as? Activity ?: run { onFallback(); return }
    if (route == null) return

    PackageScanner.start(
        activity = activity,
        onResult = { raw ->
            val br = Regex("BR[A-Z0-9]{8,}", RegexOption.IGNORE_CASE)
                .find(raw.replace(" ", ""))
                ?.value
                ?.uppercase()

            if (br == null) {
                Toast.makeText(context, "O código lido não contém um BR válido.", Toast.LENGTH_LONG).show()
                onFallback()
                return@start
            }

            val pkg = route.packages.firstOrNull { it.spxTn.equals(br, ignoreCase = true) }
            if (pkg == null) {
                Toast.makeText(context, "Pedido não localizado nesta rota.", Toast.LENGTH_LONG).show()
                onFallback()
                return@start
            }

            onFound(pkg)
        },
        onError = { message ->
            if (message != "Leitura cancelada.") {
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                onFallback()
            }
        }
    )
}

@Composable
private fun ScanResultDialog(
    pkg: RomaneioPackage,
    onDismiss: () -> Unit,
    onDelivered: () -> Unit,
    onOccurrence: () -> Unit,
    onOfficialSpx: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pedido bipado") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(pkg.spxTn, fontWeight = FontWeight.Bold)
                Text("Nome: ${pkg.recipientName.ifBlank { "Não informado" }}")
                Text("End: ${pkg.destinationAddress.ifBlank { "Não informado" }}")
                Text("Bairro: ${pkg.bairro.ifBlank { "Não informado" }}")
                Spacer(Modifier.height(6.dp))
                Text("A leitura identifica o pacote. Escolha o resultado da entrega.")
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDelivered) { Text("ENTREGUE") }
                TextButton(onClick = onOccurrence) { Text("OCORRÊNCIA") }
            }
        },
        dismissButton = {
            Column {
                TextButton(onClick = onOfficialSpx) { Text("CONFIRMAR NO SPX") }
                TextButton(onClick = onDismiss) { Text("FECHAR") }
            }
        }
    )
}

@Composable
private fun AppLogo(size: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier.size(size).background(Surface, RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text("R↗", color = Orange, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun ActionButton(
    text: String,
    color: Color,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Button(
        modifier = Modifier.fillMaxWidth().height(56.dp),
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = if (color == Surface2 || color == Surface) Navy else OnAccent)
    ) {
        Text(text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
private fun SmallButton(
    modifier: Modifier,
    text: String,
    color: Color,
    onClick: () -> Unit
) {
    Button(
        modifier = modifier.height(46.dp),
        onClick = onClick,
        shape = RoundedCornerShape(13.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = if (color == Surface2 || color == Surface) Navy else OnAccent),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 7.dp)
    ) {
        Text(text, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private fun statusLabel(status: PackageStatus): String = when (status) {
    PackageStatus.PENDING -> "PARA ENTREGAR"
    PackageStatus.POSSIBLE_OCCURRENCE -> "POSSÍVEL OCORRÊNCIA"
    PackageStatus.OCCURRENCE -> "OCORRÊNCIA"
    PackageStatus.DELIVERED -> "ENTREGUE"
}

private fun preferenceLabel(pref: ClientPreference): String = when (pref.type) {
    DeliveryPreferenceType.NONE -> ""
    DeliveryPreferenceType.HANDS -> "EM MÃOS"
    DeliveryPreferenceType.NEIGHBOR -> "VIZINHO${pref.neighborName.takeIf { it.isNotBlank() }?.let { " — $it" } ?: ""}"
    DeliveryPreferenceType.PORTER -> "PORTARIA"
    DeliveryPreferenceType.PORCH_MAILBOX -> "VARANDA/CAIXA DE CORREIO"
    DeliveryPreferenceType.NOBODY_AVAILABLE -> "⚠ NINGUÉM PARA RECEBER"
}

private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date(timestamp))

private fun isAccessibilityServiceEnabled(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    return manager
        .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { info ->
            val service = info.resolveInfo.serviceInfo
            service.packageName == context.packageName && service.name.contains("SpxAccessibilityService")
        }
}

private fun openAccessibilitySettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }.onFailure {
        Toast.makeText(context, "Não foi possível abrir Acessibilidade.", Toast.LENGTH_LONG).show()
    }
}
