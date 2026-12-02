package app.hunter.nav

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Estado da navegação visível para a UI, o serviço e o Pod (mesmo processo → singleton). */
data class NavUiState(
    val active: Boolean = false,
    val destination: Place? = null,
    /** Paradas intermediárias da rota (ex.: posto de combustível), na ordem. */
    val via: List<LatLon> = emptyList(),
    val route: Route? = null,
    val progress: NavProgress? = null,
    val rerouting: Boolean = false,
    val arrived: Boolean = false,
    /** Mudou a cada novo traçado (rota inicial ou recalculada): a UI redesenha a linha. */
    val routeVersion: Int = 0,
    /** Tipo de rota (moto/carro) com que a navegação começou: o recálculo usa o mesmo, mesmo que o veículo ativo mude. */
    val tipo: TipoDeRota = TipoDeRota.MOTO,
    /** Limites de velocidade da via ao longo da rota atual; null até chegarem (ou se a busca falhar). */
    val limites: LimitesDaRota? = null,
)

object NavStatus {
    private val _state = MutableStateFlow(NavUiState())
    val state: StateFlow<NavUiState> = _state.asStateFlow()

    /** Instruções por voz ligadas (a UI restaura/persiste a preferência). */
    private val _voice = MutableStateFlow(true)
    val voice: StateFlow<Boolean> = _voice.asStateFlow()
    fun setVoice(on: Boolean) { _voice.value = on }

    fun start(route: Route, destination: Place, via: List<LatLon> = emptyList(), tipo: TipoDeRota = TipoDeRota.MOTO) = _state.update {
        NavUiState(active = true, destination = destination, via = via, route = route, routeVersion = it.routeVersion + 1, tipo = tipo)
    }

    fun setRoute(route: Route) = _state.update {
        it.copy(route = route, rerouting = false, routeVersion = it.routeVersion + 1, limites = null)
    }

    fun setProgress(p: NavProgress) = _state.update { if (it.active) it.copy(progress = p, arrived = p.arrived) else it }
    fun setRerouting(v: Boolean) = _state.update { if (it.active) it.copy(rerouting = v) else it }
    /** Publica os limites da rota de [version]; descarta se a rota já mudou ou a navegação não está ativa. */
    fun setLimites(version: Int, limites: LimitesDaRota?) = _state.update {
        if (it.active && it.routeVersion == version) it.copy(limites = limites) else it
    }

    fun stop() = _state.update { NavUiState(routeVersion = it.routeVersion + 1) }
}

/** Serviços de rede compartilhados (um cliente só). */
object NavServices {
    val router: ValhallaClient by lazy { ValhallaClient(UrlConnectionHttp(readTimeoutMs = 15_000, attempts = 2)) }
    val geocoder: PhotonGeocoder by lazy { PhotonGeocoder() }
    val fuelStations: FuelStationFinder by lazy { FuelStationFinder() }
}
