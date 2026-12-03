package app.hunter.app

import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hunter.app.account.AccountViewModel
import app.hunter.app.account.AuthState
import app.hunter.app.account.accountViewModelFactory
import app.hunter.app.social.LugaresDoRoleViewModel
import app.hunter.app.social.SocialViewModel
import app.hunter.app.ui.lugaresVisiveis
import app.hunter.app.ui.rotuloTipo
import app.hunter.nav.Place
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.hunter.app.social.UNKNOWN_FRIEND_NAME
import app.hunter.app.social.friendsBadge
import app.hunter.app.social.pendingCount
import app.hunter.app.social.socialViewModelFactory
import app.hunter.app.sync.ProfilePrefs
import app.hunter.app.sync.safeDisplayName
import app.hunter.app.ui.AccountNotice
import app.hunter.app.ui.FriendMarker
import app.hunter.app.ui.FriendsRoute
import app.hunter.app.ui.GarageScreen
import app.hunter.app.ui.PardalPedidoDialogo
import app.hunter.app.ui.HunterTheme
import app.hunter.app.ui.MapScreen
import app.hunter.app.ui.PodScreen
import app.hunter.app.ui.ProfileRoute
import app.hunter.app.ui.EstadoDaTela
import app.hunter.app.ui.ClasseDeTela
import app.hunter.app.ui.FormaDasAbas
import app.hunter.app.ui.ConteudoLimitado
import app.hunter.app.ui.larguraColunaLateralDp
import app.hunter.app.ui.classeDeTela
import app.hunter.app.ui.insetsSeguros
import app.hunter.app.ui.formaDasAbas
import app.hunter.app.ui.larguraMaximaDoConteudoDp
import app.hunter.app.ui.orientacao
import app.hunter.app.ui.Tab
import app.hunter.app.ui.navegacaoEnxuta
import app.hunter.app.ui.TripsScreen
import app.hunter.app.ui.UpdateBanner
import app.hunter.app.ui.formatFriendElapsed
import app.hunter.app.ui.onboarding.AppBikeSaver
import app.hunter.app.veiculo.PerfilVeiculo
import app.hunter.app.veiculo.LocalTextosDoVeiculo
import app.hunter.model.TipoVeiculo
import app.hunter.app.veiculo.TextosDoVeiculo
import app.hunter.app.veiculo.temVeiculo
import app.hunter.app.veiculo.podPermitido
import app.hunter.app.ui.abasVisiveis
import app.hunter.app.ui.iconeParaVeiculo
import app.hunter.app.ui.onboarding.BikeSetupScreen
import app.hunter.app.ui.onboarding.EXISTING_USER_NOTICE_KEY
import app.hunter.app.ui.onboarding.EntryRoute
import app.hunter.app.ui.onboarding.ONBOARDING_IN_PROGRESS_KEY
import app.hunter.app.ui.onboarding.LoginRoute
import app.hunter.app.ui.onboarding.OnboardingScreen
import app.hunter.app.ui.onboarding.PermissionPlan
import app.hunter.app.ui.onboarding.PermissionsScreen
import app.hunter.app.ui.onboarding.SharedPrefsOnboardingPrefs
import app.hunter.app.ui.onboarding.resolveEntry
import app.hunter.sync.OnboardingFlow
import app.hunter.sync.Step
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    // Só é criado quando o destino é o app principal: o HunterViewModel semeia a manutenção e grava `seeded`,
    // e isso não pode acontecer antes de resolveEntry decidir se é uma instalação nova.
    private val vm: HunterViewModel by viewModels()
    private val account get() = (application as HunterApp).account
    private val accountVm: AccountViewModel by viewModels { accountViewModelFactory(account.repo) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            HunterTheme {
                // Textos do veículo ativo (moto, carro; sem veículo vale moto) para todas as telas, sem passar parâmetro.
                val tipoAtivo by (application as HunterApp).veiculos.veiculoAtivo.collectAsStateWithLifecycle()
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalTextosDoVeiculo provides TextosDoVeiculo.de(tipoAtivo?.tipo),
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AppEntry(application as HunterApp, { vm }, accountVm)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        // O gateway guarda só uma referência fraca; limpar aqui evita usar uma Activity destruída no login Google.
        if (account.gateway.activity === this) account.gateway.activity = null
        super.onDestroy()
    }
}

private object Route {
    const val MAIN = "MAIN"
    const val ONBOARDING = "ONBOARDING"
}

private enum class Overlay { NONE, PROFILE, LOGIN_FROM_PROFILE, LOGIN, INTRO }

/** Decide entre apresentação (instalação nova) e app, e hospeda perfil, login e "Rever apresentação" por cima. */
@Composable
private fun AppEntry(app: HunterApp, vmProvider: () -> HunterViewModel, accountVm: AccountViewModel) {
    val account = app.account
    val prefs = remember { app.getSharedPreferences("app", 0) }
    val onboardingPrefs = remember { SharedPrefsOnboardingPrefs(app) }
    var route by rememberSaveable { mutableStateOf<String?>(null) }
    var overlay by rememberSaveable { mutableStateOf(Overlay.NONE.name) }
    val authState by accountVm.state.collectAsStateWithLifecycle()
    val signedIn = authState is AuthState.SignedIn
    // Um só SocialViewModel para o app: a aba, o marcador de pendências e o Perfil enxergam o mesmo estado.
    val socialVm: SocialViewModel = viewModel(factory = socialViewModelFactory(account.social))
    val socialState by socialVm.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (route == null) {
            route = withContext(Dispatchers.IO) {
                when (resolveEntry(prefs, app.syncDao, onboardingPrefs)) {
                    EntryRoute.ONBOARDING -> Route.ONBOARDING
                    else -> Route.MAIN
                }
            }
        }
    }

    val bikeSaver = remember { AppBikeSaver(app.maintenanceDao, app.tripDao, app.veiculos, prefs, account.scheduler::requestSync) }
    // Avaliado a cada transição, depois da primeira sincronização do login: o perfil vindo da conta já está gravado.
    val hasVehicleInAccount: () -> Boolean = {
        temVeiculo(app.veiculos.veiculoAtivo.value, ProfilePrefs.read(prefs))
    }

    @Composable
    fun Onboarding(flow: OnboardingFlow, initialStep: Step, onFinished: () -> Unit) {
        OnboardingScreen(
            flow = flow,
            signedIn = signedIn,
            hasVehicleInAccount = hasVehicleInAccount,
            prefs = onboardingPrefs,
            onFinished = onFinished,
            initialStep = initialStep,
            login = { onSkip, onDone ->
                LoginRoute(
                    vm = accountVm, available = account.available,
                    setActivity = { account.gateway.activity = it },
                    onDone = onDone, onSkip = onSkip,
                )
            },
            // Bluetooth (Pod) só para quem tem moto: na apresentação o veículo ainda não existe, e a tela do Pod pede quando preciso.
            permissions = { onNext ->
                PermissionsScreen(
                    onFinished = onNext,
                    steps = PermissionPlan.steps(android.os.Build.VERSION.SDK_INT, comPod = app.veiculos.veiculoAtivo.value?.tipo == TipoVeiculo.MOTO),
                )
            },
            bike = { short, onNext ->
                BikeSetupScreen(
                    short = short,
                    name = (authState as? AuthState.SignedIn)?.name.orEmpty(),
                    saver = bikeSaver,
                    onDone = onNext,
                )
            },
        )
    }

    when (route) {
        null -> Box(Modifier.fillMaxSize())
        Route.ONBOARDING -> {
            val flow = remember { OnboardingFlow(seen = false) }
            Onboarding(flow, flow.first()) {
                prefs.edit().putBoolean(ONBOARDING_IN_PROGRESS_KEY, false).apply()
                route = Route.MAIN
            }
        }
        else -> Box(Modifier.fillMaxSize()) {
            HunterRoot(
                vm = vmProvider(),
                prefs = prefs,
                socialVm = socialVm,
                signedIn = signedIn,
                myName = { safeDisplayName(ProfilePrefs.read(prefs)?.displayName.orEmpty()) },
                accountAvailable = account.available,
                onOpenProfile = { overlay = Overlay.PROFILE.name },
                onCreateAccount = { overlay = Overlay.LOGIN.name },
            )
            val navAtiva by vmProvider().nav.collectAsStateWithLifecycle()
            val gravandoAgora by vmProvider().recording.collectAsStateWithLifecycle()
            PardalPedidoDialogo(navegando = navAtiva.active, gravando = gravandoAgora.isRecording)
            when (Overlay.valueOf(overlay)) {
                Overlay.NONE -> Unit
                Overlay.PROFILE -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ConteudoLimitado {
                        ProfileRoute(
                            vm = accountVm,
                            authAvailable = account.available,
                            hasUnsynced = account::hasUnsynced,
                            deletionPending = account::deletionPending,
                            needsPassword = { account.gateway.providerIsPassword },
                            setActivity = { account.gateway.activity = it },
                            readProfile = { ProfilePrefs.read(prefs) },
                            onSaveProfile = { form ->
                                // Marca, modelo e ano editam o veículo ativo; só moto também grava no perfil.
                                val r = PerfilVeiculo.aplicar(
                                    form, vmProvider().veiculoAtivo.value, ProfilePrefs.read(prefs), prefs.getBoolean(ProfilePrefs.VOICE, true),
                                )
                                r.veiculo?.let { vmProvider().salvarVeiculoAtivo(it) }
                                account.saveProfile(r.perfil)
                            },
                            onSignIn = { overlay = Overlay.LOGIN_FROM_PROFILE.name },
                            onReopenIntro = { overlay = Overlay.INTRO.name },
                            onBack = { overlay = Overlay.NONE.name },
                            updateCheck = vmProvider().updateCheck.collectAsStateWithLifecycle().value,
                            onCheckUpdate = { vmProvider().checkUpdate(force = true) },
                            anpSyncStatus = vmProvider().anpSyncStatus.collectAsStateWithLifecycle().value,
                            onSyncAnpPrices = { vmProvider().syncAnpPricesNow() },
                            searchable = socialState.searchVisible,
                            onSearchableChange = socialVm::answerSearchPrompt,
                            avisosPerigo = vmProvider().categoriasPerigo.collectAsStateWithLifecycle().value,
                            onAvisoPerigoChange = { c, on -> vmProvider().definirCategoriaPerigo(c, on) },
                            veiculos = vmProvider().veiculos.collectAsStateWithLifecycle().value,
                            veiculoAtivo = vmProvider().veiculoAtivo.collectAsStateWithLifecycle().value,
                            onEscolherVeiculo = { vmProvider().definirVeiculoAtivo(it) },
                        )
                    }
                    BackHandler { overlay = Overlay.NONE.name }
                }
                Overlay.LOGIN, Overlay.LOGIN_FROM_PROFILE -> {
                    val back = if (overlay == Overlay.LOGIN_FROM_PROFILE.name) Overlay.PROFILE else Overlay.NONE
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        ConteudoLimitado {
                            LoginRoute(
                                vm = accountVm, available = account.available,
                                setActivity = { account.gateway.activity = it },
                                onDone = { overlay = back.name }, onSkip = { overlay = back.name },
                            )
                        }
                        BackHandler { overlay = back.name }
                    }
                }
                Overlay.INTRO -> {
                    val flow = remember { OnboardingFlow(seen = true) }
                    Onboarding(flow, flow.reopenIntro()) { overlay = Overlay.PROFILE.name }
                    BackHandler { overlay = Overlay.PROFILE.name }
                }
            }
        }
    }
}

@Composable
private fun HunterRoot(
    vm: HunterViewModel,
    prefs: SharedPreferences,
    socialVm: SocialViewModel,
    signedIn: Boolean,
    myName: () -> String,
    accountAvailable: Boolean,
    onOpenProfile: () -> Unit,
    onCreateAccount: () -> Unit,
) {
    var tabIndex by rememberSaveable { mutableStateOf(0) }
    val tab = Tab.entries[tabIndex]
    // O Pod só existe para moto: com carro ativo a aba some e, se estava aberta, volta para o mapa.
    val tipoAtivo = vm.veiculoAtivo.collectAsStateWithLifecycle().value?.tipo
    val abas = abasVisiveis(tipoAtivo)
    LaunchedEffect(tipoAtivo) { if (!podPermitido(tipoAtivo) && Tab.entries[tabIndex] == Tab.Pod) tabIndex = Tab.Map.ordinal }
    val nav by vm.nav.collectAsStateWithLifecycle()
    val gravandoRota by vm.recording.collectAsStateWithLifecycle()

    // Toda vez que o app volta para a frente (o processo pode ficar vivo por dias): procura versão nova.
    // Também recalcula a semana dos amigos e publica (respeitando o intervalo mínimo).
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        vm.checkUpdate()
        socialVm.onForeground()
    }
    // Saiu da frente: a localização compartilhada sem Pod para e o "visto por último" é gravado.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        socialVm.onBackground()
    }
    val social by socialVm.state.collectAsStateWithLifecycle()
    val badge = friendsBadge(pendingCount(social.invitesReceived.size, social.roles.count { it.pending }))
    var friendsSubOpen by remember { mutableStateOf(false) }

    val activeLocations by socialVm.activeFriendsOnRoad.collectAsStateWithLifecycle()
    // Sugestões de lugares do rolê: um ViewModel para a Activity, sobre o ÚNICO repositório do app (HunterApp.lugarRepositorio).
    val lugarRepo = (LocalContext.current.applicationContext as HunterApp).lugarRepositorio
    val lugaresVm: LugaresDoRoleViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                LugaresDoRoleViewModel(
                    repo = lugarRepo,
                    aoVivo = { socialVm.activeFriendsOnRoad.value },
                    semRede = { !vm.online.value },
                )
            }
        },
    )
    // A varredura de lugares do rolê não segue em segundo plano; retoma no próximo atualizar.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { lugaresVm.pausar() }
    var ticker by remember { mutableStateOf(0L) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, tab == Tab.Map) {
        if (tab == Tab.Map) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(30_000L)
                    ticker = System.currentTimeMillis()
                }
            }
        }
    }
    val friendMarkers = remember(social.friends, activeLocations, tab == Tab.Map, ticker) {
        if (tab != Tab.Map) return@remember emptyList()
        val now = System.currentTimeMillis()
        activeLocations.mapNotNull { (uid, loc) ->
            val timeAgo = formatFriendElapsed(loc.updatedAtMs, now) ?: return@mapNotNull null
            val friend = social.friends.firstOrNull { it.uid == uid }
            val name = friend?.name ?: UNKNOWN_FRIEND_NAME
            FriendMarker(
                uid = uid,
                name = name,
                lat = loc.latitude,
                lon = loc.longitude,
                bearing = loc.bearing,
                timeAgoText = timeAgo,
                carro = loc.carro,
            )
        }
    }

    // Classe de tela: retrato usa barra de abas embaixo; paisagem usa um trilho vertical na borda esquerda.
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val classe = classeDeTela(config.screenWidthDp, config.screenHeightDp)
    val abasNoMapa = navegacaoEnxuta(EstadoDaTela(navegando = nav.active), classe.orientacao()).abas
    // Durante a navegação as abas somem do mapa: mais mapa e nenhum toque acidental com o veículo andando.
    val formaAbas = formaDasAbas(classe, abasNoMapa, tab == Tab.Map)
    val seguros = insetsSeguros()
    // Altura dos cartões de baixo do mapa (retrato), para o aviso de conta ficar acima deles.
    var embaixoDp by remember { mutableStateOf(0) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (formaAbas == FormaDasAbas.BarraInferior) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                ) {
                    NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
                        abas.forEach { t ->
                            val i = t.ordinal
                            val selected = i == tabIndex
                            NavigationBarItem(
                                selected = selected,
                                onClick = { tabIndex = i },
                                icon = { IconeDaAba(t, selected, badge) },
                                label = {
                                    Text(
                                        t.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = Color.Transparent,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        // O Scaffold só reserva o espaço da barra inferior (ou da barra de navegação do sistema): o resto dos insets
        // é aplicado por cada elemento. O que já foi reservado aqui é marcado como consumido para não contar duas vezes.
        val baixo = padding.calculateBottomPadding()
        Row(Modifier.fillMaxSize().padding(bottom = baixo).consumeWindowInsets(PaddingValues(bottom = baixo))) {
            if (formaAbas == FormaDasAbas.Trilho) {
                TrilhoDeAbas(abas = abas, tabIndex = tabIndex, badge = badge, seguros = seguros, onSelect = { tabIndex = it })
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    // O trilho já ocupa a área segura da esquerda: os filhos não a aplicam de novo.
                    .then(if (formaAbas == FormaDasAbas.Trilho) Modifier.consumeWindowInsets(seguros.only(WindowInsetsSides.Start)) else Modifier),
            ) {
                // O mapa fica SEMPRE montado por baixo: trocar de aba não recria o mapa nem recarrega os tiles
                // (era a maior causa de lentidão). As outras abas aparecem por cima, opacas.
                // Os itens do rolê aberto (o mesmo ViewModel da lista) viram pinos; ao sair do rolê, parar() os esvazia e a camada some.
                val lugaresUi by lugaresVm.ui.collectAsStateWithLifecycle()
                MapScreen(
                    vm, friends = friendMarkers, social = socialVm, onAlturaEmbaixo = { embaixoDp = it },
                    // Avisos da comunidade: busca e mensagens só com o mapa à vista (ou navegando).
                    mapaVisivel = tab == Tab.Map || nav.active,
                    // Só no Mapa ou em Amigos, fora da navegação e da gravação; nas outras abas os pinos ficariam parados (sem novas atualizações).
                    lugares = if (lugaresVisiveis(tab, nav.active, gravandoRota.isRecording)) lugaresUi.itens else emptyList(),
                    lugarSelecionadoId = if (lugaresVisiveis(tab, nav.active, gravandoRota.isRecording)) lugaresUi.selecionadoId else null,
                    onLugarClick = lugaresVm::selecionar,
                    onLugarDeselecionar = { lugaresVm.selecionar(null) },
                    onIrAoLugar = { lugar ->
                        tabIndex = Tab.Map.ordinal
                        vm.previewTo(Place(name = lugar.nome, subtitle = rotuloTipo(lugar.tipo), lat = lugar.lat, lon = lugar.lon))
                    },
                )
                Crossfade(targetState = tab, animationSpec = tween(160), label = "tab") { t ->
                    if (t != Tab.Map) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            ConteudoLimitado {
                                when (t) {
                                    Tab.Trips -> TripsScreen(vm)
                                    Tab.Garage -> GarageScreen(vm, onOpenProfile)
                                    Tab.Friends -> FriendsRoute(
                                        vm = socialVm,
                                        accountAvailable = accountAvailable,
                                        accountSignedIn = signedIn,
                                        myName = myName,
                                        onSignIn = onCreateAccount,
                                        onSubScreen = { friendsSubOpen = it },
                                        onFocusFriendOnMap = { lat, lon ->
                                            tabIndex = Tab.Map.ordinal
                                            vm.focusOn(lat, lon)
                                        },
                                        onOpenProfile = onOpenProfile,
                                        lugaresVm = lugaresVm,
                                        posicaoPropria = { vm.live.value?.let { it.latitude to it.longitude } },
                                        onIrAoLugar = { lugar ->
                                            // Mesmo caminho do "ir até lá" dos postos: prévia de rota com o perfil do veículo ativo.
                                            tabIndex = Tab.Map.ordinal
                                            vm.previewTo(Place(name = lugar.nome, subtitle = rotuloTipo(lugar.tipo), lat = lugar.lat, lon = lugar.lon))
                                        },
                                    )
                                    Tab.Pod -> PodScreen(vm)
                                    Tab.Map -> {}
                                }
                            }
                        }
                    }
                }
                // Composto depois do MapScreen para ter prioridade sobre o "voltar" do mapa.
                BackHandler(enabled = tab != Tab.Map && !(tab == Tab.Friends && friendsSubOpen)) { tabIndex = Tab.Map.ordinal }

                // Avisos (versão nova e criar conta) nunca atrapalham a condução: somem navegando E gravando.
                val update by vm.update.collectAsStateWithLifecycle()
                val gravando by vm.recording.collectAsStateWithLifecycle()
                val semPressa = !nav.active && !gravando.isRecording
                val paisagem = classe != ClasseDeTela.Retrato

                // Quem já usava o app: aviso discreto e dispensável para criar conta.
                var showNotice by remember { mutableStateOf(prefs.getBoolean(EXISTING_USER_NOTICE_KEY, false)) }
                // Entrou numa conta: o aviso perde o sentido. Efeito (não durante a composição) para gravar a preferência.
                LaunchedEffect(signedIn, showNotice) {
                    if (signedIn && showNotice) {
                        prefs.edit().putBoolean(EXISTING_USER_NOTICE_KEY, false).apply()
                        showNotice = false
                    }
                }
                val avisoDeVersao = update?.takeIf { semPressa }
                val avisoDeConta = showNotice && !signedIn && accountAvailable && semPressa
                val dispensarConta = {
                    prefs.edit().putBoolean(EXISTING_USER_NOTICE_KEY, false).apply()
                    showNotice = false
                }
                if (paisagem) {
                    // Paisagem: uma pilha só, embaixo, ao lado da coluna do mapa (busca e Gravar viagem ficam livres) e com folga à
                    // direita para a coluna de botões. Em outras abas, junto da borda esquerda.
                    if (avisoDeVersao != null || avisoDeConta) {
                        val inicio = if (tab == Tab.Map) larguraColunaLateralDp(classe).dp + 12.dp else 12.dp
                        Column(
                            Modifier
                                .align(Alignment.BottomStart)
                                .windowInsetsPadding(seguros.only(WindowInsetsSides.End + WindowInsetsSides.Bottom))
                                .padding(start = inicio, end = 76.dp, bottom = 8.dp)
                                // O teto vale para o conteúdo, depois dos recuos (senão 312 + 76 dp zerariam a largura).
                                .widthIn(max = 380.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            avisoDeVersao?.let { UpdateBanner(it, onInstall = vm::installUpdate, onDismiss = vm::dismissUpdate) }
                            if (avisoDeConta) AccountNotice(onCreate = onCreateAccount, onDismiss = dispensarConta)
                        }
                    }
                } else {
                    // Retrato: banner no topo; aviso de conta embaixo, acima dos cartões do mapa (altura medida pelo mapa).
                    avisoDeVersao?.let { u ->
                        UpdateBanner(
                            u, onInstall = vm::installUpdate, onDismiss = vm::dismissUpdate,
                            modifier = Modifier.align(Alignment.TopCenter)
                                .windowInsetsPadding(seguros.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                        )
                    }
                    if (avisoDeConta) {
                        AccountNotice(
                            onCreate = onCreateAccount,
                            onDismiss = dispensarConta,
                            modifier = Modifier.align(Alignment.BottomCenter)
                                .windowInsetsPadding(seguros.only(WindowInsetsSides.Horizontal))
                                .padding(bottom = if (tab == Tab.Map) (embaixoDp + 8).dp else 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IconeDaAba(t: Tab, selected: Boolean, badge: String?) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val iconContent: @Composable () -> Unit = {
            Icon(
                painter = painterResource(t.iconeParaVeiculo(LocalTextosDoVeiculo.current.tipo)),
                contentDescription = t.label,
                modifier = Modifier.size(20.dp),
            )
        }
        if (t == Tab.Friends && badge != null) {
            BadgedBox(
                badge = {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ) {
                        Text(badge)
                    }
                }
            ) {
                iconContent()
            }
        } else {
            iconContent()
        }
        if (selected) {
            Box(
                Modifier
                    .width(16.dp)
                    .height(3.dp)
                    .background(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(1.5.dp),
                    )
            )
        } else {
            Spacer(Modifier.height(3.dp))
        }
    }
}

/**
 * Paisagem: trilho vertical de abas na borda esquerda (72 dp), rolável se a tela for muito baixa. Cada alvo tem 56 dp de altura
 * e a largura toda do trilho (acima do mínimo de 48 dp).
 */
@Composable
private fun TrilhoDeAbas(abas: List<Tab>, tabIndex: Int, badge: String?, seguros: WindowInsets, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxHeight()) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier
                    .fillMaxHeight()
                    .windowInsetsPadding(seguros.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                    .width(72.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                abas.forEach { t ->
                    val i = t.ordinal
                    val selected = i == tabIndex
                    val cor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(i) }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides cor) {
                            IconeDaAba(t, selected, badge)
                            Text(
                                t.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = cor,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)))
    }
}
