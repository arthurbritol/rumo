package app.hunter.app

import android.app.Application
import android.content.Context
import android.location.LocationManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hunter.app.data.PlaceEntity
import app.hunter.app.fuel.FuelPriceReference
import app.hunter.app.fuel.FuelPriceRepository
import app.hunter.app.fuel.FuelPriceSyncWorker
import app.hunter.app.fuel.ResolvedFuelStation
import app.hunter.app.sync.ProfilePrefs
import app.hunter.app.ui.FuelMapCoordinator
import app.hunter.maintenance.Odometer
import app.hunter.maintenance.data.FuelupEntity
import app.hunter.maintenance.data.MaintenanceItemEntity
import app.hunter.maintenance.data.OdometerEntity
import app.hunter.model.DueState
import app.hunter.model.DueStatus
import app.hunter.model.FuelAdvice
import app.hunter.model.FuelMath
import app.hunter.model.FuelPlanner
import app.hunter.model.FuelState
import app.hunter.model.FuelSummary
import app.hunter.model.Fuelup
import app.hunter.model.GeoBox
import app.hunter.model.MaintenanceItem
import app.hunter.model.MaintenanceMath
import app.hunter.model.TipoVeiculo
import app.hunter.model.TrackPoint
import app.hunter.model.TripSummary
import app.hunter.nav.LatLon
import app.hunter.nav.NavServices
import app.hunter.nav.NavStatus
import app.hunter.nav.Place
import app.hunter.nav.Route
import app.hunter.nav.RouteProfile
import app.hunter.nav.TipoDeRota
import app.hunter.app.veiculo.itensDeManutencaoPadrao
import app.hunter.app.veiculo.paraRota
import app.hunter.app.veiculo.perfilAoTrocarDeTipo
import app.hunter.app.veiculo.podPermitido
import app.hunter.podble.PodPhase
import app.hunter.podble.PodService
import app.hunter.podble.PodStatus
import app.hunter.trips.recording.AndroidLocationSource
import app.hunter.trips.recording.TrackingStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import app.hunter.app.account.AuthState
import app.hunter.app.account.SeedDecision
import app.hunter.app.account.maintenanceSeedDecision
import app.hunter.app.perigos.PerigoPrefs
import app.hunter.nav.perigos.CategoriaPerigo
import app.hunter.nav.perigos.PerigoPonto
import app.hunter.nav.perigos.PerigosNoMapa
import app.hunter.nav.perigos.TileId
import app.hunter.nav.perigos.PerigoStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MaintenanceRow(val item: MaintenanceItem, val status: DueStatus)

/** Aviso de autonomia para a rota em pré-visualização, com postos próximos do ponto de parada sugerido. */
data class FuelAdviceUi(
    val advice: FuelAdvice,
    val state: FuelState,
    val stations: List<Place> = emptyList(),
    val loadingStations: Boolean = false,
    val stationsError: String? = null,
)

/** Intervalo mínimo entre consultas automáticas de versão nova (a API do GitHub aceita 60 por hora sem chave). */
const val UPDATE_CHECK_INTERVAL_MS = 15 * 60_000L

/** Estado da busca de atualização: o Perfil mostra o resultado depois do toque em "Buscar atualização". */
enum class UpdateCheck { IDLE, CHECKING, UP_TO_DATE, FAILED, FOUND }

/** Aviso de versão nova: [progress] vai de 0 a 1 (ou -1 se o tamanho é desconhecido) durante o download. */
data class UpdateUi(
    val update: app.hunter.nav.AppUpdate,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val message: String? = null,
)

data class SearchUi(
    val query: String = "",
    val results: List<Place> = emptyList(),
    /** Favoritos e recentes que combinam com o texto: aparecem na hora, antes da rede. */
    val local: List<Place> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/** Pré-visualização da rota até um destino, antes de iniciar a navegação. */
data class PreviewUi(
    val place: Place,
    val profile: RouteProfile = RouteProfile.FASTEST,
    /** Tipo do veículo ativo: define o custo da rota e os perfis oferecidos. */
    val tipo: TipoDeRota = TipoDeRota.MOTO,
    val routes: List<Route> = emptyList(),
    val selected: Int = 0,
    val loading: Boolean = true,
    val error: String? = null,
    /** Posto escolhido como parada intermediária. */
    val via: Place? = null,
    val fuel: FuelAdviceUi? = null,
    /** Rota longa e sem tanque cheio registrado: não dá para estimar a autonomia. */
    val noFuelData: Boolean = false,
) {
    val route: Route? get() = routes.getOrNull(selected)
}

@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HunterViewModel(app: Application) : AndroidViewModel(app) {
    private val hunter = app as HunterApp
    private val store = hunter.tripStore
    private val dao = hunter.maintenanceDao
    private val places = hunter.placeDao
    private val prefs = app.getSharedPreferences("app", 0)
    private val account get() = hunter.account

    /** Pede uma sincronização (agrupada e fora da thread da interface); sem conta não faz nada. */
    private fun syncSoon() = account.scheduler.requestSync()

    /** O perfil sincronizado pode mudar `voice` (primeira sincronização, outro aparelho): aplica na hora. */
    private val voiceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        if (key == ProfilePrefs.VOICE) NavStatus.setVoice(p.getBoolean(ProfilePrefs.VOICE, true))
    }

    val recording = TrackingStatus.state
    val pod = PodStatus.state
    val nav = NavStatus.state
    val voice = NavStatus.voice

    // ---------- avisos de radar, lombada e travessia ----------

    /** Próximo perigo à frente (cartão do mapa); vem do serviço de rastreio (~1 Hz). */
    val alertaPerigo = PerigoStatus.alerta
    val categoriasPerigo = PerigoStatus.categorias

    /**
     * Perigos para a camada do mapa: categorias ligadas, só num raio de ~25 km do quadrado da posição (e com teto de pontos).
     * O filtro roda fora da thread principal; o debounce evita redesenhar a cada quadrado carregado.
     */
    val perigosNoMapa: StateFlow<List<PerigoPonto>> by lazy {  // lazy: depende de _live, declarado mais abaixo
        val centro = _live.map { p -> p?.let { TileId.de(it.latitude, it.longitude) } }.distinctUntilChanged()
        combine(PerigoStatus.repositorio?.perigos ?: MutableStateFlow(emptyList()), PerigoStatus.categorias, centro) { todos, cats, c ->
            PerigosNoMapa.selecionar(
                todos, cats,
                c?.let { (it.sul + it.norte) / 2 }, c?.let { (it.oeste + it.leste) / 2 },
            )
        }.debounce(1_000).flowOn(kotlinx.coroutines.Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    fun definirCategoriaPerigo(c: CategoriaPerigo, ligada: Boolean) {
        PerigoPrefs.gravar(prefs, c, ligada)
        PerigoStatus.definirCategorias(PerigoPrefs.alternar(PerigoStatus.categorias.value, c, ligada))
    }

    private fun <T> Flow<T>.hot(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    // ---------- localização para o mapa ----------

    private val _live = MutableStateFlow<TrackPoint?>(null)
    /** Última posição conhecida (do GPS enquanto a tela do mapa está aberta). */
    val live: StateFlow<TrackPoint?> = _live.asStateFlow()
    private var locationJob: Job? = null

    private val _focusTarget = MutableStateFlow<LatLon?>(null)
    /** Coordenadas solicitadas para focar no mapa (ex.: amigo na estrada). */
    val focusTarget: StateFlow<LatLon?> = _focusTarget.asStateFlow()

    private val _focusNonce = MutableStateFlow(0)
    val focusNonce: StateFlow<Int> = _focusNonce.asStateFlow()

    fun focusOn(lat: Double, lon: Double) {
        _focusTarget.value = LatLon(lat, lon)
        _focusNonce.update { it + 1 }
    }

    fun clearFocus() {
        _focusTarget.value = null
    }

    // ---------- camada de postos e combustíveis (ANP) ----------

    private val fuelRepo: FuelPriceRepository by lazy { hunter.fuelPriceRepository }

    private val fuelCoordinator: FuelMapCoordinator by lazy {
        FuelMapCoordinator(
            scope = viewModelScope,
            repository = fuelRepo,
            stationFinder = NavServices.fuelStations,
            ioDispatcher = Dispatchers.IO,
            debounceMs = 300L,
        )
    }

    /** Estado da camada de postos no mapa (ligada/desligada). */
    val fuelLayerEnabled: StateFlow<Boolean> get() = fuelCoordinator.fuelLayerEnabled

    /** Indicador se está buscando postos na web via Overpass. */
    val isSearchingFuelOnline: StateFlow<Boolean> get() = fuelCoordinator.isSearchingOnline

    private val _cityAverages = MutableStateFlow<List<app.hunter.app.fuel.CityAverage>>(emptyList())

    /** Média por município da ANP, para o zoom intermediário do mapa. */
    val cityAverages: StateFlow<List<app.hunter.app.fuel.CityAverage>> = _cityAverages.asStateFlow()

    private val _stationReference = MutableStateFlow<app.hunter.app.fuel.FuelPriceReference?>(null)

    /** Média do município para o posto selecionado quando a ANP não pesquisou o posto (só como referência). */
    val stationReference: StateFlow<app.hunter.app.fuel.FuelPriceReference?> = _stationReference.asStateFlow()

    private val _stateAverages = MutableStateFlow<List<app.hunter.app.fuel.StateAverage>>(emptyList())

    /** Média da ANP por estado, para a vista de zoom aberto. */
    val stateAverages: StateFlow<List<app.hunter.app.fuel.StateAverage>> = _stateAverages.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { fuelRepo.ensureSeedLoaded() }
            _stateAverages.value = runCatching { fuelRepo.stateAverages() }.getOrDefault(emptyList())
            _cityAverages.value = runCatching { fuelRepo.cityAverages() }.getOrDefault(emptyList())
        }
    }

    /** Motivo de a última busca de postos não ter achado nada (ou null). */
    val fuelSearchStatus: StateFlow<String?> get() = fuelCoordinator.searchStatus

    /** Posto de combustível selecionado para exibição do card de detalhes. */
    val selectedFuelStation: StateFlow<ResolvedFuelStation?> get() = fuelCoordinator.selectedFuelStation

    /** Lista de postos visíveis na caixa delimitadora da tela com preços resolvidos. */
    val visibleFuelStations: StateFlow<List<ResolvedFuelStation>> get() = fuelCoordinator.visibleFuelStations

    fun toggleFuelLayer() = fuelCoordinator.toggleFuelLayer()

    private val _trafficEnabled = MutableStateFlow(prefs.getBoolean("traffic_layer", false))

    /** Camada de trânsito ligada (lembrada entre aberturas do app; começa desligada). */
    val trafficEnabled: StateFlow<Boolean> = _trafficEnabled.asStateFlow()

    fun toggleTraffic() {
        val next = !_trafficEnabled.value
        _trafficEnabled.value = next
        prefs.edit().putBoolean("traffic_layer", next).apply()
    }

    fun selectFuelStation(station: ResolvedFuelStation?) {
        fuelCoordinator.selectFuelStation(station)
        _stationReference.value = null
        if (station != null && station.fonte == app.hunter.app.fuel.PriceSource.SEM_PRECO) {
            viewModelScope.launch {
                _stationReference.value = runCatching { fuelRepo.getNearestReferencePrice(station.lat, station.lon) }.getOrNull()
            }
        }
    }

    fun updateMapBoundingBox(box: GeoBox) = fuelCoordinator.updateMapBoundingBox(box)

    fun searchFuelStationsInArea() = fuelCoordinator.searchCurrentArea()

    fun updateStationPrices(stationId: String, gc: Double?, ga: Double?, et: Double?) {
        viewModelScope.launch {
            fuelRepo.updateStationPrices(
                stationId = stationId,
                precoGasolina = gc,
                precoGasolinaAdit = ga,
                precoEtanol = et,
            )
            fuelCoordinator.updateStationPriceInVisible(stationId, gc, ga, et)
        }
    }

    fun navigateToStation(station: ResolvedFuelStation) {
        selectFuelStation(null)
        val place = Place(
            name = station.nome,
            subtitle = station.endereco.ifBlank { station.bairro },
            lat = station.lat,
            lon = station.lon,
        )
        previewTo(place)
    }

    fun addStationAsStop(station: ResolvedFuelStation) {
        selectFuelStation(null)
        val place = Place(
            name = station.nome,
            subtitle = station.endereco.ifBlank { station.bairro },
            lat = station.lat,
            lon = station.lon,
        )
        if (_preview.value != null) {
            chooseStation(place)
        } else {
            previewTo(place)
        }
    }

    suspend fun getFuelPriceReference(): FuelPriceReference? {
        var loc = _live.value
        if (loc == null) {
            val startMs = System.currentTimeMillis()
            while (loc == null && System.currentTimeMillis() - startMs < 2000L) {
                kotlinx.coroutines.delay(200L)
                loc = _live.value
            }
        }
        val (lat: Double, lon: Double) = if (loc != null) {
            loc.latitude to loc.longitude
        } else {
            val lastSystemLoc = try {
                val lm = getApplication<HunterApp>().getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                    ?: lm?.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
            } catch (_: SecurityException) {
                null
            }
            if (lastSystemLoc != null) {
                lastSystemLoc.latitude to lastSystemLoc.longitude
            } else {
                -23.5505 to -46.6333 // Marco zero de referência SP
            }
        }
        return fuelRepo.getNearestReferencePrice(lat, lon)
    }

    fun calculateSuggestedCost(liters: Double, pricePerLiter: Double): Double =
        if (liters <= 0.0 || pricePerLiter <= 0.0 || !liters.isFinite() || !pricePerLiter.isFinite()) 0.0
        else liters * pricePerLiter

    private val _anpSyncStatus = MutableStateFlow<String?>(null)
    val anpSyncStatus: StateFlow<String?> = _anpSyncStatus.asStateFlow()

    fun syncAnpPricesNow() {
        viewModelScope.launch {
            _anpSyncStatus.value = "Sincronizando base da ANP..."
            try {
                FuelPriceSyncWorker.syncNow(getApplication())
                fuelRepo.ensureSeedLoaded()
                kotlinx.coroutines.delay(1200L)
                _anpSyncStatus.value = "Preços da ANP atualizados"
            } catch (e: Exception) {
                _anpSyncStatus.value = "Erro ao sincronizar preços"
            }
        }
    }

    // ---------- conexão ----------

    private val _online = MutableStateFlow(true)
    /** Há internet agora? (rotas e busca precisam; o mapa baixado e a gravação não). */
    val online: StateFlow<Boolean> = _online.asStateFlow()

    private fun watchConnection() {
        val cm = getApplication<Application>().getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        _online.value = cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        runCatching {
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    val was = _online.value
                    _online.value = true
                    // Voltou a internet com uma rota falhada na tela: tenta de novo sozinho.
                    if (!was) viewModelScope.launch { if (_preview.value?.error != null) retryRoutes() }
                    if (!was) checkUpdate()
                    if (!was) {
                        // Voltou a internet: sincroniza já e também agenda um pedido (um sinal de conexão que chega
                        // durante uma sincronização em andamento é descartado pelo agendador).
                        account.scheduler.syncOnConnectivity()
                        syncSoon()
                    }
                }

                override fun onLost(network: android.net.Network) { _online.value = false }
            })
        }
    }

    // ---------- atualização do app ----------

    private val updater = AppUpdater(app)
    private val _update = MutableStateFlow<UpdateUi?>(null)
    /** Versão nova disponível (e o andamento do download), ou `null`. */
    val update: StateFlow<UpdateUi?> = _update.asStateFlow()
    private var downloadJob: Job? = null

    private val _updateCheck = MutableStateFlow(UpdateCheck.IDLE)
    /** Resultado da última consulta (mostrado no Perfil, em "Buscar atualização"). */
    val updateCheck: StateFlow<UpdateCheck> = _updateCheck.asStateFlow()

    /**
     * Consulta o GitHub toda vez que o app volta para a frente, com intervalo mínimo de [UPDATE_CHECK_INTERVAL_MS]
     * (ou sempre, com [force], que também mostra de novo uma versão já dispensada). Falha de rede é silenciosa,
     * a não ser numa consulta manual.
     */
    fun checkUpdate(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (_update.value != null) { if (force) _updateCheck.value = UpdateCheck.FOUND; return }
        if (!force && now - prefs.getLong("update_checked_at", 0L) < UPDATE_CHECK_INTERVAL_MS) return
        viewModelScope.launch {
            if (force) _updateCheck.value = UpdateCheck.CHECKING
            val found = try {
                app.hunter.nav.UpdateChecker().check(updater.installedCode())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (force) _updateCheck.value = UpdateCheck.FAILED
                return@launch
            }
            prefs.edit().putLong("update_checked_at", now).apply()
            if (found != null && (force || found.versionCode != prefs.getInt("update_skip_build", -1))) {
                _update.value = UpdateUi(found)
                _updateCheck.value = UpdateCheck.FOUND
            } else {
                _updateCheck.value = if (found != null) UpdateCheck.FOUND else UpdateCheck.UP_TO_DATE
            }
        }
    }

    /** "Agora não": esconde o aviso desta build; só volta numa build ainda mais nova. */
    fun dismissUpdate() {
        val u = _update.value ?: return
        if (u.downloading) return
        prefs.edit().putInt("update_skip_build", u.update.versionCode).apply()
        _update.value = null
    }

    fun installUpdate() {
        val u = _update.value ?: return
        if (u.downloading) return
        downloadJob = viewModelScope.launch {
            _update.update { it?.copy(downloading = true, progress = 0f, message = null) }
            try {
                val apk = updater.download(u.update) { p -> _update.update { it?.copy(progress = p) } }
                val opened = updater.install(apk)
                _update.update {
                    it?.copy(downloading = false, message = if (opened) null else "Permita que o Rumo instale apps e toque em Atualizar de novo.")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _update.update { it?.copy(downloading = false, message = "Não foi possível baixar. Verifique a internet e tente de novo.") }
            }
        }
    }

    fun startLocation() {
        if (locationJob?.isActive == true) return
        locationJob = viewModelScope.launch {
            try {
                AndroidLocationSource(getApplication(), includeNetwork = true).updates().collect {
                    // Depois da semente (o 1º ponto, mesmo velho), descarta leitura velha (>10 s) ou imprecisa.
                    if (app.hunter.app.ui.isLiveFixUsable(it.elapsedRealtimeNanos, it.accuracyM, android.os.SystemClock.elapsedRealtimeNanos(), hasCurrent = _live.value != null)) {
                        _live.value = it
                        // Só pede quadrados quando muda de quadrado (0,1°); o mapa parado/arrastado nunca consulta.
                        // Sem categoria ligada não consulta; fora de viagem só o quadrado atual (o 3x3 é do serviço, navegando/gravando).
                        if (PerigoStatus.categorias.value.isNotEmpty()) {
                            PerigoStatus.repositorio?.aoMudarPosicao(it.latitude, it.longitude, amplo = recording.value.isRecording || nav.value.active)
                            app.hunter.app.perigos.PardalGraph.gatilho?.aoPosicao(it.latitude, it.longitude)
                        }
                    }
                }
            } catch (e: SecurityException) {
                // sem permissão: o mapa fica sem a posição até o usuário permitir
            }
        }
    }

    fun stopLocation() {
        locationJob?.cancel()
        locationJob = null
    }

    // ---------- viagens ----------

    /** Todos os trajetos, incluindo o que está gravando agora. */
    private val allTrips: StateFlow<List<TripSummary>> = store.observeTrips().hot(emptyList())
    val finishedTrips: StateFlow<List<TripSummary>> = allTrips.map { l -> l.filter { !it.isActive } }.hot(emptyList())

    fun deleteTrip(id: Long) = viewModelScope.launch { store.deleteTrip(id) }
    fun renameTrip(id: Long, title: String) = viewModelScope.launch { store.renameTrip(id, title) }
    suspend fun points(tripId: Long): List<TrackPoint> = store.points(tripId)

    // ---------- combustível, manutenção, hodômetro ----------

    /** Veículo ativo: abastecimentos, manutenção, hodômetro e autonomia são sempre dele. */
    private val veiculoAtivoId: StateFlow<String?> = hunter.veiculos.veiculoAtivo.map { it?.id }.distinctUntilChanged().hot(null)

    /** Veículos da conta (não removidos) e o ativo: a Garagem e o Perfil listam e trocam por aqui. */
    val veiculos: StateFlow<List<app.hunter.model.Veiculo>> = hunter.veiculos.veiculos.hot(emptyList())
    val veiculoAtivo: StateFlow<app.hunter.model.Veiculo?> = hunter.veiculos.veiculoAtivo

    fun definirVeiculoAtivo(id: String) = viewModelScope.launch { hunter.veiculos.definirAtivo(id) }

    /** Cadastra o veículo do formulário (já validado) e o torna o ativo. */
    fun adicionarVeiculo(f: app.hunter.app.veiculo.VeiculoForm) = viewModelScope.launch {
        val v = f.paraVeiculo(id = "", criadoEm = 0L)
        val novo = hunter.veiculos.adicionar(
            tipo = v.tipo, apelido = v.apelido, marca = v.marca, modelo = v.modelo, ano = v.ano,
            tanqueLitros = v.tanqueLitros, tornarAtivo = true,
        )
        // Veículo novo sem itens ganha a manutenção padrão do tipo (o primeiro veículo é semeado pelo fluxo da abertura).
        if (prefs.getBoolean("seeded", false) && dao.itemCount(novo.id) == 0) {
            itensDeManutencaoPadrao(novo.id, novo.tipo).forEach { dao.insertItem(it) }
            syncSoon()
        }
    }

    fun editarVeiculo(base: app.hunter.model.Veiculo, f: app.hunter.app.veiculo.VeiculoForm) = viewModelScope.launch {
        hunter.veiculos.editar(f.paraVeiculo(base.id, base.criadoEm, base))
    }

    /** Grava o veículo ativo já editado (Perfil: marca, modelo e ano). */
    fun salvarVeiculoAtivo(v: app.hunter.model.Veiculo) = viewModelScope.launch { hunter.veiculos.editar(v) }

    /** Remoção lógica: os registros do veículo ficam guardados. */
    fun removerVeiculo(id: String) = viewModelScope.launch { hunter.veiculos.remover(id) }

    val fuelups: StateFlow<List<Fuelup>> = veiculoAtivoId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else dao.observeFuelups(id) }
        .map { l -> l.map { it.toModel() } }.hot(emptyList())
    val fuelSummary: StateFlow<FuelSummary> = fuelups.map { FuelMath.summarize(it) }.hot(FuelMath.summarize(emptyList()))

    private val odometerEntity: StateFlow<OdometerEntity?> = veiculoAtivoId
        .flatMapLatest { id -> if (id == null) flowOf(null) else dao.observeOdometer(id) }.hot(null)
    val tankLiters: StateFlow<Double> = combine(odometerEntity, hunter.veiculos.veiculoAtivo) { o, v ->
        o?.tankLiters ?: v?.tanqueLitros ?: DEFAULT_TANK_L
    }.hot(DEFAULT_TANK_L)

    /** Distância das viagens do veículo ativo (o hodômetro dele soma só as viagens dele). */
    private val tripsDistanceM: StateFlow<Double> = veiculoAtivoId
        .flatMapLatest { id -> if (id == null) flowOf(0.0) else store.observeDistanceM(id) }.hot(0.0)

    /** Hodômetro da moto (km): deslocamento informado + soma das viagens (inclui a que está gravando). */
    val odometerKm: StateFlow<Double> =
        combine(odometerEntity, tripsDistanceM) { o, m -> Odometer.currentKm(o?.offsetKm ?: 0.0, m) }.hot(0.0)

    val maintenance: StateFlow<List<MaintenanceRow>> =
        combine(veiculoAtivoId.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else dao.observeItems(id) }, odometerKm) { items, km ->
            val now = System.currentTimeMillis()
            items.map { MaintenanceRow(it.toModel(), MaintenanceMath.status(it.toModel(), km, now)) }
                .sortedBy { order(it.status.state) }
        }.hot(emptyList())

    /** Itens vencidos ou perto de vencer (alerta na tela inicial). */
    val attention: StateFlow<List<MaintenanceRow>> =
        maintenance.map { l -> l.filter { it.status.state == DueState.OVERDUE || it.status.state == DueState.SOON } }.hot(emptyList())

    // ---------- destinos salvos ----------

    val favorites: StateFlow<List<Place>> = places.observeFavorites().map { l -> l.map { it.toPlace() } }.hot(emptyList())
    val recents: StateFlow<List<Place>> = places.observeRecents().map { l -> l.map { it.toPlace() } }.hot(emptyList())

    fun isFavorite(p: Place, favs: List<Place>) = favs.any { same(it, p) }

    fun toggleFavorite(p: Place) = viewModelScope.launch {
        val e = places.find(p.lat, p.lon)
        if (e == null) {
            places.insert(PlaceEntity(name = p.name, subtitle = p.subtitle, lat = p.lat, lon = p.lon, favorite = true, lastUsedMs = System.currentTimeMillis(), useCount = 0))
        } else {
            if (e.favorite) places.unfavorite(e) else places.update(e.copy(favorite = true))
        }
        syncSoon()
    }

    private suspend fun rememberPlace(p: Place) {
        val e = places.find(p.lat, p.lon)
        val now = System.currentTimeMillis()
        if (e == null) places.insert(PlaceEntity(name = p.name, subtitle = p.subtitle, lat = p.lat, lon = p.lon, favorite = false, lastUsedMs = now, useCount = 1))
        else places.updateLocalOnly(e.copy(lastUsedMs = now, useCount = e.useCount + 1))
    }

    private fun same(a: Place, b: Place) = kotlin.math.abs(a.lat - b.lat) < 0.0001 && kotlin.math.abs(a.lon - b.lon) < 0.0001

    // ---------- busca de destino ----------

    private val _search = MutableStateFlow(SearchUi())
    val search: StateFlow<SearchUi> = _search.asStateFlow()
    private val queryFlow = MutableStateFlow("")

    fun onQuery(q: String) {
        val t = q.trim().lowercase()
        val local = if (t.length < 2) emptyList() else (favorites.value + recents.value)
            .distinctBy { "${it.lat},${it.lon}" }
            .filter { it.name.lowercase().contains(t) || it.subtitle.orEmpty().lowercase().contains(t) }
            .take(4)
        _search.update { it.copy(query = q, local = local, error = null, loading = t.length >= 3) }
        queryFlow.value = q
    }

    fun clearSearch() {
        _search.value = SearchUi()
        queryFlow.value = ""
    }

    // ---------- pré-visualização de rota e navegação ----------

    private val _preview = MutableStateFlow<PreviewUi?>(null)
    val preview: StateFlow<PreviewUi?> = _preview.asStateFlow()
    private var routeJob: Job? = null

    fun previewTo(place: Place) {
        clearSearch()
        _preview.value = PreviewUi(place, tipo = veiculoAtivo.value?.tipo.paraRota())
        loadRoutes()
    }

    fun setProfile(profile: RouteProfile) {
        _preview.update { it?.copy(profile = perfilAoTrocarDeTipo(profile, it.tipo), routes = emptyList(), selected = 0, loading = true, error = null) }
        loadRoutes()
    }

    fun selectRoute(i: Int) {
        _preview.update { it?.copy(selected = i) }
        if (PerigoStatus.categorias.value.isNotEmpty()) _preview.value?.routes?.getOrNull(i)?.let {
            PerigoStatus.repositorio?.aoPreviaDeRota(it.shape)
            app.hunter.app.perigos.PardalGraph.gatilho?.aoRota(it)
        }
        refreshFuelAdvice()
    }

    fun cancelPreview() {
        routeJob?.cancel()
        adviceJob?.cancel()
        _preview.value = null
    }

    /** Insere um posto como parada: a rota é recalculada passando por ele. */
    fun chooseStation(station: Place) {
        _preview.update { it?.copy(via = station, routes = emptyList(), selected = 0, loading = true, error = null, fuel = null) }
        loadRoutes()
    }

    fun clearVia() {
        _preview.update { it?.copy(via = null, routes = emptyList(), selected = 0, loading = true, error = null, fuel = null) }
        loadRoutes()
    }

    private var adviceJob: Job? = null

    /** Estima a autonomia (último tanque cheio + consumo) e, se a rota não cabe, procura postos no ponto de parada sugerido. */
    private fun refreshFuelAdvice() {
        val p = _preview.value ?: return
        val route = p.route ?: return
        adviceJob?.cancel()
        adviceJob = viewModelScope.launch {
            val veiculo = hunter.veiculos.ativoAgora()
            val fuelups = veiculo?.let { dao.observeFuelups(it.id).first() }.orEmpty().map { it.toModel() }
            val od = veiculo?.let { dao.getOdometer(it.id) }
            val tripsM = veiculo?.let { store.observeDistanceM(it.id).first() } ?: 0.0
            val odo = Odometer.currentKm(od?.offsetKm ?: 0.0, tripsM)
            val state = FuelPlanner.state(od?.tankLiters ?: veiculo?.tanqueLitros ?: DEFAULT_TANK_L, FuelMath.summarize(fuelups).avgKmPerL, odo, fuelups,
                FuelPlanner.consumoPadrao(veiculo?.tipo, veiculo?.consumoPadraoKmL))
            if (state == null) {
                _preview.update { cur -> if (cur != null && cur.route === route) cur.copy(fuel = null, noFuelData = route.distanceM > 60_000) else cur }
                return@launch
            }
            val advice = FuelPlanner.advise(route.distanceM / 1000.0, state.rangeKm)
            val base = FuelAdviceUi(advice, state, loadingStations = advice.needsStop && p.via == null)
            _preview.update { cur -> if (cur != null && cur.route === route) cur.copy(fuel = base, noFuelData = false) else cur }
            if (!advice.needsStop || p.via != null) return@launch

            val at = route.pointAt((advice.stopAtKm ?: 0.0) * 1000.0)
            val result = try {
                val st = NavServices.fuelStations.near(at)
                base.copy(stations = st, loadingStations = false, stationsError = if (st.isEmpty()) "Nenhum posto encontrado perto do km ${(advice.stopAtKm ?: 0.0).toInt()}." else null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                base.copy(loadingStations = false, stationsError = "Não foi possível buscar postos (sem internet?).")
            }
            _preview.update { cur -> if (cur != null && cur.route === route) cur.copy(fuel = result) else cur }
        }
    }

    fun retryRoutes() {
        _preview.update { it?.copy(loading = true, error = null) }
        loadRoutes()
    }

    private fun loadRoutes() {
        val p = _preview.value ?: return
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            // Espera até 20 s pela primeira posição (GPS ou rede) em vez de desistir de cara.
            val from = _live.value ?: kotlinx.coroutines.withTimeoutOrNull(20_000) { _live.filterNotNull().first() }
            if (from == null) {
                _preview.update { it?.copy(loading = false, error = "Sem sinal de localização. Vá para um local aberto e toque em Tentar de novo.") }
                return@launch
            }
            try {
                val origem = LatLon(from.latitude, from.longitude)
                val t0 = android.os.SystemClock.elapsedRealtime()
                carregarRotasEmDuasEtapas(
                    pedir = { alt ->
                        NavServices.router.route(origem, p.place.latLon, p.profile, alternates = alt, via = listOfNotNull(p.via?.latLon), tipo = p.tipo)
                    },
                    publicarPrincipal = { routes ->
                        android.util.Log.d("RumoMed", "pedido de rota -> principal: ${android.os.SystemClock.elapsedRealtime() - t0} ms (${routes.size} rota)")
                        _preview.update { cur ->
                            if (cur == null || cur.place != p.place || cur.profile != p.profile || cur.via != p.via) cur
                            else cur.copy(routes = routes, selected = 0, loading = false, error = if (routes.isEmpty()) "Nenhuma rota encontrada." else null)
                        }
                        // Prévia: só os primeiros quadrados da rota escolhida (alternativas não carregam; na navegação a janela de 25 km é reposta).
                        if (PerigoStatus.categorias.value.isNotEmpty()) routes.firstOrNull()?.let {
                            PerigoStatus.repositorio?.aoPreviaDeRota(it.shape)
                            app.hunter.app.perigos.PardalGraph.gatilho?.aoRota(it)
                        }
                        refreshFuelAdvice()
                    },
                    anexar = { principal, alternativas ->
                        android.util.Log.d("RumoMed", "pedido de rota -> alternativas: ${android.os.SystemClock.elapsedRealtime() - t0} ms (${alternativas.size} alternativas)")
                        _preview.update { it.comAlternativas(p, principal, alternativas) }
                    },
                    comAlternativas = p.via == null,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _preview.update {
                    it?.copy(
                        loading = false,
                        error = if (_online.value) "O servidor de rotas não respondeu. Tente de novo em instantes." else "Sem internet para calcular a rota.",
                    )
                }
            }
        }
    }

    /** Confirma a rota escolhida e marca a navegação como ativa. A UI então liga o serviço. */
    fun commitNavigation(): Boolean {
        val p = _preview.value ?: return false
        val route = p.route ?: return false
        // O pedido de alternativas não deve mais disputar rede com a navegação já confirmada.
        routeJob?.cancel()
        val t0 = android.os.SystemClock.elapsedRealtime()
        viewModelScope.launch { rememberPlace(p.place) }
        NavStatus.start(route, p.place, via = listOfNotNull(p.via?.latLon), tipo = p.tipo)
        // Posição conhecida: já publica o primeiro progresso (o serviço só entra depois e a tela ficaria vazia).
        _live.value?.let { l -> app.hunter.nav.progressoInicial(route, LatLon(l.latitude, l.longitude), l.accuracyM)?.let(NavStatus::setProgress) }
        // Medição (depuração, sem dados pessoais): iniciar navegação → primeiro progresso, publicado aqui ou pelo serviço.
        val inicial = NavStatus.state.value.progress != null
        viewModelScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(60_000) { NavStatus.state.first { it.progress != null || !it.active } }
            val ms = android.os.SystemClock.elapsedRealtime() - t0
            android.util.Log.d("RumoMed", "iniciar navegacao -> primeiro progresso: $ms ms (${if (inicial) "progresso inicial" else "servico"})")
        }
        if (PerigoStatus.categorias.value.isNotEmpty()) app.hunter.app.perigos.PardalGraph.gatilho?.aoRota(route)
        adviceJob?.cancel()
        _preview.value = null
        return true
    }

    /** Garante que a navegação termina na UI mesmo se o serviço já tiver parado. */
    fun stopNavigationNow() = NavStatus.stop()

    fun toggleVoice() {
        val on = !NavStatus.voice.value
        NavStatus.setVoice(on)
        prefs.edit().putBoolean("voice", on).apply()
        ProfilePrefs.markDirty(prefs)
        syncSoon()
    }

    /** Toque longo no mapa: usa o endereço mais próximo como destino. */
    fun previewAt(p: LatLon) {
        viewModelScope.launch {
            val found = try { NavServices.geocoder.reverse(p) } catch (e: Exception) { null }
            previewTo(found?.copy(lat = p.lat, lon = p.lon) ?: Place("Local no mapa", "%.4f, %.4f".format(p.lat, p.lon), p.lat, p.lon))
        }
    }

    init {
        NavStatus.setVoice(prefs.getBoolean("voice", true))
        prefs.registerOnSharedPreferenceChangeListener(voiceListener)
        PodStatus.restore(app)
        watchConnection()
        checkUpdate()

        // O Pod só vale para moto: ao trocar para carro com o Pod ativo, desconecta de modo limpo (igual ao botão "Desconectar").
        viewModelScope.launch {
            veiculoAtivo.map { it?.tipo }.distinctUntilChanged().collect { tipo ->
                if (!podPermitido(tipo) && PodStatus.state.value.phase != PodPhase.IDLE) PodService.disconnect(app)
            }
        }

        // Trocar de veículo com a prévia aberta: ajusta o perfil ao tipo novo (se não existe, "Mais rápida") e recalcula.
        viewModelScope.launch {
            veiculoAtivoId.drop(1).collect {
                if (_preview.value == null) return@collect
                val tipo = veiculoAtivo.value?.tipo.paraRota()
                _preview.update { cur ->
                    cur?.copy(tipo = tipo, profile = perfilAoTrocarDeTipo(cur.profile, tipo), routes = emptyList(), selected = 0, loading = true, error = null, fuel = null)
                }
                loadRoutes()
            }
        }

        // Busca com debounce; cancela a anterior quando o texto muda.
        viewModelScope.launch {
            queryFlow.debounce(180).distinctUntilChanged().collectLatest { q ->
                if (q.trim().length < 3) {
                    _search.update { it.copy(results = emptyList(), loading = false) }
                    return@collectLatest
                }
                try {
                    val near = _live.value?.let { LatLon(it.latitude, it.longitude) }
                    val res = NavServices.geocoder.search(q, near)
                    _search.update { if (it.query == q) it.copy(results = res, loading = false, error = if (res.isEmpty() && it.local.isEmpty()) "Nada encontrado para \"${q.trim()}\"." else null) else it }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _search.update { it.copy(loading = false, error = "Sem conexão para buscar endereços.") }
                }
            }
        }

        // Sugestões iniciais de manutenção, uma única vez (conferir com o manual da moto). Logado, espera a primeira
        // sincronização da conta: os itens dela (com histórico) chegam antes e a semente não vira duplicata.
        if (!prefs.getBoolean("seeded", false)) {
            viewModelScope.launch {
                combine(account.gateway.state, account.syncedUid, veiculoAtivoId) { s, synced, veiculoId ->
                    val uid = (s as? AuthState.SignedIn)?.uid
                    Triple(uid != null, uid != null && synced == uid, veiculoId)
                }.first { (signedIn, synced, veiculoId) ->
                    // Sem veículo ativo ainda (instalação nova antes do cadastro): espera; a semente é do veículo.
                    if (veiculoId == null) return@first false
                    when (maintenanceSeedDecision(dao.itemCount(veiculoId), signedIn, synced)) {
                        SeedDecision.WAIT -> false
                        SeedDecision.MARK_ONLY -> true
                        SeedDecision.SEED -> {
                            val tipo = hunter.veiculos.ativoAgora()?.tipo ?: TipoVeiculo.MOTO
                            itensDeManutencaoPadrao(veiculoId, tipo).forEach { dao.insertItem(it) }
                            true
                        }
                    }
                }
                prefs.edit().putBoolean("seeded", true).apply()
            }
        }
    }

    // ---------- ações de garagem ----------

    fun addFuelup(odometerKm: Double, liters: Double, totalCost: Double, full: Boolean) = viewModelScope.launch {
        val veiculo = hunter.veiculos.ativoAgora() ?: return@launch
        dao.insertFuelup(FuelupEntity(dateMs = System.currentTimeMillis(), odometerKm = odometerKm, liters = liters, totalCost = totalCost, fullTank = full, veiculoId = veiculo.id))
        // Abastecer em hodômetro maior que o calculado é um bom sinal de que o painel mudou: ajusta o deslocamento.
        if (odometerKm > this@HunterViewModel.odometerKm.value) setOdometer(odometerKm)
        syncSoon()
    }

    fun deleteFuelup(id: Long) = viewModelScope.launch { dao.deleteFuelup(id); syncSoon() }

    fun setOdometer(panelKm: Double) = viewModelScope.launch {
        val veiculo = hunter.veiculos.ativoAgora() ?: return@launch
        val cur = dao.getOdometer(veiculo.id) ?: OdometerEntity(veiculoId = veiculo.id, tankLiters = veiculo.tanqueLitros)
        dao.putOdometer(cur.copy(offsetKm = Odometer.offsetFor(panelKm, tripsDistanceM.value)))
        syncSoon()
    }

    fun setTank(liters: Double) = viewModelScope.launch {
        val veiculo = hunter.veiculos.ativoAgora() ?: return@launch
        val cur = dao.getOdometer(veiculo.id) ?: OdometerEntity(veiculoId = veiculo.id, tankLiters = veiculo.tanqueLitros)
        dao.putOdometer(cur.copy(tankLiters = liters))
        if (veiculo.tanqueLitros != liters) hunter.veiculos.editar(veiculo.copy(tanqueLitros = liters))
        syncSoon()
    }

    fun addMaintenanceItem(name: String, km: Int?, days: Int?) = viewModelScope.launch {
        val veiculo = hunter.veiculos.ativoAgora() ?: return@launch
        dao.insertItem(MaintenanceItemEntity(name = name, intervalKm = km, intervalDays = days, veiculoId = veiculo.id))
        syncSoon()
    }

    fun markDone(item: MaintenanceItem) = viewModelScope.launch {
        // Parte da linha existente: refazer a entidade do zero trocaria o gid (id global) do item.
        val cur = dao.getItem(item.id) ?: return@launch
        dao.updateItem(cur.copy(lastDoneKm = odometerKm.value, lastDoneAtMs = System.currentTimeMillis()))
        syncSoon()
    }

    fun deleteItem(id: Long) = viewModelScope.launch { dao.deleteItem(id); syncSoon() }

    private fun order(s: DueState) = when (s) {
        DueState.OVERDUE -> 0; DueState.SOON -> 1; DueState.UNKNOWN -> 2; DueState.OK -> 3
    }

    override fun onCleared() {
        prefs.unregisterOnSharedPreferenceChangeListener(voiceListener)
        super.onCleared()
    }

    companion object {
        const val DEFAULT_TANK_L = 13.0
    }
}
