package app.hunter.app

import android.app.Application
import androidx.room.Room
import app.hunter.app.data.AppDatabase
import app.hunter.app.account.AccountConfig
import app.hunter.app.data.PlaceDao
import app.hunter.app.data.SyncDao
import app.hunter.app.fuel.FuelPriceRepository
import app.hunter.app.fuel.FuelPriceSyncWorker
import app.hunter.app.perigos.PerigoPrefs
import app.hunter.app.sync.ProfilePrefs
import app.hunter.app.veiculo.RoomVeiculoStore
import app.hunter.app.veiculo.SharedPrefsVeiculoAtivo
import app.hunter.app.veiculo.VeiculoRepository
import app.hunter.maintenance.data.MaintenanceDao
import app.hunter.nav.UrlConnectionHttp
import app.hunter.nav.lugares.ArquivoLugarCache
import app.hunter.nav.lugares.LugarRepositorio
import app.hunter.nav.lugares.OverpassLugarSource
import app.hunter.nav.overpass.LugarProxyOuEspelhos
import app.hunter.nav.overpass.PerigoProxyOuEspelhos
import app.hunter.nav.overpass.ProxyOverpass
import app.hunter.nav.perigos.PerigoStatus
import app.hunter.trips.data.RoomTripStore
import app.hunter.trips.data.TripDao
import app.hunter.trips.data.TripStore
import app.hunter.trips.data.TripsGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HunterApp : Application(), TripsGraph {

    private val database: AppDatabase by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "hunter.db")
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5)
            .build()
    }
    val placeDao: PlaceDao by lazy { database.placeDao() }
    val syncDao: SyncDao by lazy { database.syncDao() }
    val tripDao: TripDao by lazy { database.tripDao() }
    val fuelPriceRepository: FuelPriceRepository by lazy {
        FuelPriceRepository(
            dao = database.anpFuelDao(),
            assetLoader = { name ->
                try {
                    assets.open(name)
                } catch (_: Exception) {
                    null
                }
            },
            seedVersionGet = { getSharedPreferences("anp_seed", MODE_PRIVATE).getInt("version", 0) },
            seedVersionSet = { getSharedPreferences("anp_seed", MODE_PRIVATE).edit().putInt("version", it).apply() },
        )
    }

    /**
     * Sugestões de lugares (OpenStreetMap/Overpass): UMA instância por processo, porque a trava de rede, o recuo e o intervalo
     * mínimo entre consultas são dela. Cache em `files/lugares-v1`.
     */
    val lugarRepositorio: LugarRepositorio by lazy {
        val espelhos = OverpassLugarSource(
            UrlConnectionHttp(userAgent = PerigoStatus.userAgent(BuildConfig.VERSION_NAME), connectTimeoutMs = 6_000, readTimeoutMs = 25_000, attempts = 1),
        )
        LugarRepositorio(
            source = proxyOverpass?.let { LugarProxyOuEspelhos(it, espelhos) } ?: espelhos,
            cache = ArquivoLugarCache(filesDir),
        )
    }

    /**
     * Proxy do Overpass (um só, para perigos e lugares: a pausa de 5 min após falha vale para os dois). Nulo sem
     * `OVERPASS_PROXY_URL` válida: aí tudo segue direto nos servidores públicos, como antes. O Worker responde em até ~22 s.
     */
    private val proxyOverpass: ProxyOverpass? by lazy {
        BuildConfig.OVERPASS_PROXY_URL.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let {
            ProxyOverpass(
                it,
                UrlConnectionHttp(userAgent = PerigoStatus.userAgent(BuildConfig.VERSION_NAME), connectTimeoutMs = 6_000, readTimeoutMs = 25_000, attempts = 1),
            )
        }
    }

    /** Conta e sincronização (uma por processo). */
    val account: AccountGraph by lazy { AccountGraph(database, this) }

    override val tripStore: TripStore by lazy { RoomTripStore(database.tripDao()) { veiculos.ativoAgora()?.id } }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Veículos da conta e o veículo ativo (uma instância por processo). */
    val veiculos: VeiculoRepository by lazy {
        VeiculoRepository(
            store = RoomVeiculoStore(maintenanceDao, tripDao),
            ativoStore = SharedPrefsVeiculoAtivo(getSharedPreferences("app", MODE_PRIVATE)),
            scope = appScope,
            requestSync = { account.scheduler.requestSync() },
        )
    }

    override fun onCreate() {
        super.onCreate()
        ReminderWorker.schedule(this)
        // Avisos de radar/lombada: cache em disco, interruptores salvos e (depois) o repositório já usável pelo serviço.
        app.hunter.app.perigos.PardalGraph.iniciar(this, BuildConfig.VERSION_NAME) { espelhos ->
            proxyOverpass?.let { PerigoProxyOuEspelhos(it, espelhos) } ?: espelhos
        }
        PerigoStatus.definirCategorias(PerigoPrefs.ler(getSharedPreferences("app", MODE_PRIVATE)))
        if (AccountConfig.isAvailable(this)) account.start()
        FuelPriceSyncWorker.scheduleWeeklySync(this)
        // Depois da migração do banco, o veículo "Minha moto" nasce sem marca/modelo: completa pelo perfil local.
        CoroutineScope(Dispatchers.IO).launch {
            try {
                veiculos.completarLegadoDoPerfil(ProfilePrefs.read(getSharedPreferences("app", MODE_PRIVATE)))
            } catch (_: Exception) {
                // não fatal: tenta de novo na próxima abertura
            }
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                fuelPriceRepository.ensureSeedLoaded()
            } catch (_: Exception) {
                // Falha no carregamento inicial da semente é não fatal
            }
        }
    }
    val maintenanceDao: MaintenanceDao by lazy { database.maintenanceDao() }
}
