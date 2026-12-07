package app.hunter.app.ui

import app.hunter.app.veiculo.LocalTextosDoVeiculo
import app.hunter.app.veiculo.TextosDoVeiculo
import app.hunter.app.veiculo.rolePermitido
import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hunter.app.BuildConfig
import app.hunter.app.HunterApp
import app.hunter.app.HunterViewModel
import app.hunter.app.PreviewUi
import app.hunter.app.R
import app.hunter.app.account.AuthState
import app.hunter.app.avisos.AVISO_MSG_SEM_POSICAO
import app.hunter.app.avisos.AvisosPrefs
import app.hunter.app.avisos.AvisosViewModel
import app.hunter.app.avisos.avisosViewModelFactory
import app.hunter.app.fuel.ResolvedFuelStation
import app.hunter.app.nearby.EncontroUiState
import app.hunter.app.nearby.NearbyUiState
import app.hunter.app.nearby.NearbyViewModel
import app.hunter.app.nearby.CartaoDoBoneco
import app.hunter.app.nearby.avisoPontoLonge
import app.hunter.app.nearby.cartaoDoBoneco
import app.hunter.app.nearby.distanciaAproximada
import app.hunter.app.nearby.nearbyViewModelFactory
import app.hunter.app.nearby.pessoasPorPerto
import app.hunter.app.nearby.rotuloInvisivel
import app.hunter.nearby.Ponto
import app.hunter.nearby.Preferencia
import app.hunter.nav.Place
import app.hunter.nav.RouteProfile
import app.hunter.trips.service.TrackingService

private fun ridePerms() = buildList {
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}

private val NAV_CAMERA = MapCamera.Follow(zoom = 17.0, tilt = 50.0, rotate = true, adaptive = true)
private val REC_CAMERA = MapCamera.Follow(zoom = 16.0)
private val IDLE_CAMERA = MapCamera.Follow(zoom = 15.0)

@Composable
fun MapScreen(
    vm: HunterViewModel,
    friends: List<FriendMarker> = emptyList(),
    nearbyVm: NearbyViewModel = viewModel(factory = nearbyViewModelFactory(LocalContext.current.applicationContext as HunterApp)),
    /** Para o convite de amizade que nasce de um encontro ("Quero ser amigo" das duas pessoas). */
    social: app.hunter.app.social.SocialViewModel? = null,
    /** Altura (dp) que os cartões de baixo ocupam em retrato; a raiz a usa para subir os avisos acima deles. */
    onAlturaEmbaixo: (Int) -> Unit = {},
    /** Sugestões de lugares do rolê aberto (vazia fora de um rolê): viram pinos no mapa. */
    lugares: List<app.hunter.nav.lugares.LugarComDistancia> = emptyList(),
    lugarSelecionadoId: String? = null,
    /** Toque num pino: a raiz chama o mesmo `selecionar(id)` da lista, então o cartão selecionado é um só. */
    onLugarClick: (String) -> Unit = {},
    onLugarDeselecionar: () -> Unit = {},
    /** "Ir até lá" do cartão do lugar: a raiz usa o mesmo caminho da lista (prévia de rota). */
    onIrAoLugar: (app.hunter.nav.lugares.Lugar) -> Unit = {},
    /** Avisos da comunidade (blitz, acidente, buraco...): busca, criação e voto. */
    avisosVm: AvisosViewModel = viewModel(factory = avisosViewModelFactory(LocalContext.current.applicationContext as HunterApp)),
    /** O mapa está à vista (aba Mapa) ou há navegação: o mapa fica sempre montado por baixo das outras abas. */
    mapaVisivel: Boolean = true,
) {
    val context = LocalContext.current
    if (social != null) LaunchedEffect(nearbyVm, social) { nearbyVm.convidarAmigo = social::conviteDeEncontro }
    val live by vm.live.collectAsStateWithLifecycle()
    val rec by vm.recording.collectAsStateWithLifecycle()
    val nav by vm.nav.collectAsStateWithLifecycle()
    val alertaPerigo by vm.alertaPerigo.collectAsStateWithLifecycle()
    val perigosNoMapa by vm.perigosNoMapa.collectAsStateWithLifecycle()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val attention by vm.attention.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val focusTarget by vm.focusTarget.collectAsStateWithLifecycle()
    val focusNonce by vm.focusNonce.collectAsStateWithLifecycle()
    val fuelLayerEnabled by vm.fuelLayerEnabled.collectAsStateWithLifecycle()
    val trafficEnabled by vm.trafficEnabled.collectAsStateWithLifecycle()
    val trafficTileUrl = remember { TrafficLayer.template() }
    val isSearchingFuelOnline by vm.isSearchingFuelOnline.collectAsStateWithLifecycle()
    val fuelSearchStatus by vm.fuelSearchStatus.collectAsStateWithLifecycle()
    val stateAverages by vm.stateAverages.collectAsStateWithLifecycle()
    val cityAverages by vm.cityAverages.collectAsStateWithLifecycle()
    val stationReference by vm.stationReference.collectAsStateWithLifecycle()
    val visibleFuelStations by vm.visibleFuelStations.collectAsStateWithLifecycle()
    val selectedFuelStation by vm.selectedFuelStation.collectAsStateWithLifecycle()

    // Rolê por perto: o botão só existe com o servidor configurado e com conta logada (como o de trânsito).
    val authState by (context.applicationContext as HunterApp).account.gateway.state.collectAsStateWithLifecycle()
    val signedIn = authState is AuthState.SignedIn
    // Rolê por perto só para moto nesta versão (ROLE_PARA_CARRO): com carro ativo some o botão, a faixa, os cartões e o ponto de proposta.
    val tipoAtivo = vm.veiculoAtivo.collectAsStateWithLifecycle().value?.tipo
    val roleOk = rolePermitido(tipoAtivo)
    val meuVeiculo = if (tipoAtivo == app.hunter.model.TipoVeiculo.CARRO) app.hunter.nearby.Veiculo.CARRO else app.hunter.nearby.Veiculo.MOTO
    val nearbyAvailable = BuildConfig.NEARBY_URL.isNotBlank() && signedIn && roleOk
    val nearbyState by nearbyVm.estado.collectAsStateWithLifecycle()
    val nearbyRiders = (nearbyState as? NearbyUiState.Procurando)?.vizinhos.orEmpty()
    // Bonecos por perto (moto e carro, de todas as conexões): substituem as motos anônimas no mapa.
    val bonecos by nearbyVm.bonecos.collectAsStateWithLifecycle()
    val invisivel by nearbyVm.invisivel.collectAsStateWithLifecycle()
    val aceitouBonecos by nearbyVm.aceitouExplicacao.collectAsStateWithLifecycle()
    val avisoBonecos by nearbyVm.avisoBonecos.collectAsStateWithLifecycle()
    val nearbyPref by nearbyVm.preferencia.collectAsStateWithLifecycle()
    var showNearbySheet by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // Girar o celular recria a atividade: sobrevivem a moto/proposta tocada, o ponto marcado, a folha de rolê, a busca ligada
    // (o texto digitado não), o seguir e o encontro (mas o encontro minimizado reabre). O diálogo de preços do posto fecha.
    var selectedRider by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // O boneco tocado (quem procura rolê ou só aparece); quem procura também está na lista do rolê.
    val rider = selectedRider?.let { id -> bonecos.firstOrNull { it.sessao == id } ?: nearbyRiders.firstOrNull { it.sessao == id } }
    var pendingNearbyPref by remember { mutableStateOf<Preferencia?>(null) }
    // Encontros: proposta tocada no mapa, ponto marcado com o dedo para propor, e o encontro do usuário.
    val encontro by nearbyVm.encontro.collectAsStateWithLifecycle()
    val nearbyAviso by nearbyVm.aviso.collectAsStateWithLifecycle()
    val nearbyEnviando by nearbyVm.enviando.collectAsStateWithLifecycle()
    val fimPessoas by nearbyVm.fimPessoas.collectAsStateWithLifecycle()
    val amigosMarcados by nearbyVm.amigosMarcados.collectAsStateWithLifecycle()
    val nearbyProposals = (nearbyState as? NearbyUiState.Procurando)?.propostas.orEmpty()
    var selectedProposal by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var proposalPoint by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = androidx.compose.runtime.saveable.listSaver(
            save = { p: app.hunter.nav.LatLon? -> if (p == null) emptyList() else listOf(p.lat, p.lon) },
            restore = { l: List<Double> -> if (l.size == 2) app.hunter.nav.LatLon(l[0], l[1]) else null },
        ),
    ) { mutableStateOf<app.hunter.nav.LatLon?>(null) }
    val proposal = selectedProposal?.let { id -> nearbyProposals.firstOrNull { it.id == id } }
    val activeEncounter = encontro as? EncontroUiState.Ativo
    val encounterRiders = activeEncounter?.encontro?.let { e -> e.participantes.filter { it.sessao != e.eu } }.orEmpty()
    // Cartões de propor/entrar substituem o painel inferior (como o da moto tocada); o do encontro convive com ele.
    val nearbyCardShown = proposalPoint != null || proposal != null
    var encounterExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(activeEncounter == null) { if (activeEncounter != null) encounterExpanded = true }
    val encounterCardShown = !nearbyCardShown && (encontro is EncontroUiState.Encerrado || (activeEncounter != null && encounterExpanded))

    var searching by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var follow by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }

    // ---- Avisos da comunidade: com o servidor configurado e conta logada (carro ou moto), no mapa livre e na navegação.
    val avisosDisponivel = BuildConfig.NEARBY_URL.isNotBlank() && signedIn
    val avisos by avisosVm.avisos.collectAsStateWithLifecycle()
    val avisosDesatualizados by avisosVm.desatualizado.collectAsStateWithLifecycle()
    val avisoEnviando by avisosVm.enviando.collectAsStateWithLifecycle()
    var avisoSelecionadoId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val avisoSel = if (avisosDisponivel) avisoSelecionadoId?.let { id -> avisos.firstOrNull { it.id == id } } else null
    var showAvisarSheet by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val appPrefs = remember { context.getSharedPreferences("app", android.content.Context.MODE_PRIVATE) }
    var explicacaoAvisoVista by remember { mutableStateOf(AvisosPrefs.explicacaoVista(appPrefs)) }
    // Relógio do "há N min" e do anel de antigo: avança sozinho de 30 em 30 s (a lista pode ficar igual por muito tempo).
    var agoraAvisos by remember { androidx.compose.runtime.mutableLongStateOf(avisosVm.agoraMs()) }
    LaunchedEffect(avisosVm, avisos) {
        while (true) {
            agoraAvisos = avisosVm.agoraMs()
            kotlinx.coroutines.delay(30_000)
        }
    }
    // Mensagens dos avisos só com o mapa à vista (nas outras abas não aparecem Toasts do mapa).
    LaunchedEffect(avisosVm, mapaVisivel) {
        if (mapaVisivel) avisosVm.mensagem.collect { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() }
    }
    // Centro da busca: a posição do aparelho (sempre, navegando: a lista alimenta a voz da rota); com o mapa solto fora da
    // navegação, o meio da tela.
    var caixaDoMapa by remember { mutableStateOf<app.hunter.model.GeoBox?>(null) }
    val centroDaCaixa = caixaDoMapa?.let { (it.minLat + it.maxLat) / 2 to (it.minLon + it.maxLon) / 2 }
    val centroAvisos = app.hunter.app.avisos.centroDosAvisos(
        navegando = nav.active, follow = follow, live = live?.let { it.latitude to it.longitude }, centroTela = centroDaCaixa,
    )
    val centroAvisosRef = androidx.compose.runtime.rememberUpdatedState(centroAvisos)
    // Navegando com rota: os quadrados da rota à frente (até 30 km) também entram na busca (no máximo 4 por rodada).
    val rotaAvisosRef = androidx.compose.runtime.rememberUpdatedState {
        val r = nav.route
        val pr = nav.progress
        if (nav.active && r != null && pr != null) app.hunter.nav.avisos.pontosDaRotaAdiante(r, pr.alongM) else emptyList()
    }
    var nonce by remember { mutableIntStateOf(0) }
    var locationOk by remember { mutableStateOf(false) }
    var editingFuelStation by remember { mutableStateOf<ResolvedFuelStation?>(null) }

    LaunchedEffect(focusNonce) {
        if (focusTarget != null) {
            follow = false
            nonce++
        }
    }

    // Saiu da conta com a procura ligada: para tudo.
    LaunchedEffect(signedIn) { if (!signedIn) nearbyVm.desligar() }
    // Trocou para carro com o rolê ligado: o NearbyViewModel desliga sozinho (rolePermitido), em qualquer aba.
    LaunchedEffect(nearbyState) {
        if (nearbyState is NearbyUiState.Desligado) {
            selectedRider = null
            selectedProposal = null
            proposalPoint = null
        }
    }
    // O encontro começou (ou a proposta foi enviada): fecha o que estava aberto para propor ou entrar.
    LaunchedEffect(encontro) {
        // Aguardando: os cartões de propor/entrar ficam ("Propondo…" / "Entrando…"); só o encontro ativo os fecha.
        if (encontro is EncontroUiState.Ativo) {
            selectedProposal = null
            proposalPoint = null
        }
    }

    val hasLocation = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
    val askLocation = rememberPermissionAction(ridePerms(), listOf(Manifest.permission.ACCESS_FINE_LOCATION)) { locationOk = true }
    val beginNav = rememberPermissionAction(ridePerms(), listOf(Manifest.permission.ACCESS_FINE_LOCATION)) {
        if (vm.commitNavigation()) {
            follow = true
            nonce++
            TrackingService.start(context)
        }
    }
    val startNearby = rememberPermissionAction(ridePerms(), listOf(Manifest.permission.ACCESS_FINE_LOCATION)) {
        pendingNearbyPref?.let { nearbyVm.ligar(it) }
        pendingNearbyPref = null
    }
    val startRecording = rememberPermissionAction(ridePerms(), listOf(Manifest.permission.ACCESS_FINE_LOCATION)) {
        follow = true
        nonce++
        TrackingService.start(context)
    }

    // GPS para o mapa enquanto o app está na tela (para ao ir para segundo plano; a gravação tem o próprio serviço).
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(hasLocation, locationOk, lifecycle) {
        val allowed = hasLocation || locationOk
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> if (allowed) vm.startLocation()
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> vm.stopLocation()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        if (allowed && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) vm.startLocation()
        onDispose { lifecycle.removeObserver(obs); vm.stopLocation() }
    }
    // Busca dos avisos a cada 60 s só com o mapa na tela (para em segundo plano); sem conta ou sem servidor, esquece tudo.
    DisposableEffect(avisosDisponivel, mapaVisivel, lifecycle) {
        if (!avisosDisponivel) {
            avisosVm.limpar()
            onDispose {}
        } else if (!mapaVisivel) {
            // Outra aba por cima do mapa (sem navegação): nada de busca a cada 60 s; a lista em memória fica para a volta.
            avisosVm.parar()
            onDispose {}
        } else {
            val iniciar = { avisosVm.iniciarPolling({ centroAvisosRef.value }, { rotaAvisosRef.value() }) }
            val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                when (e) {
                    androidx.lifecycle.Lifecycle.Event.ON_START -> iniciar()
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> avisosVm.parar()
                    else -> {}
                }
            }
            lifecycle.addObserver(obs)
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) iniciar()
            onDispose { lifecycle.removeObserver(obs); avisosVm.parar() }
        }
    }

    // Bonecos por perto: publica e lê só com o mapa à vista (ou navegação), o app na tela, conta e localização.
    // A explicação única e o "Invisível" ficam no NearbyViewModel (sem aceite, nada é publicado).
    val bonecosDisponivel = BuildConfig.NEARBY_URL.isNotBlank() && signedIn && (hasLocation || locationOk)
    // Explicação única: abre sozinha na primeira vez que o mapa aparece com conta (fora da navegação e sem outra folha
    // aberta); fechar sem escolher adia até a próxima abertura do app. O mapa nunca fica travado por ela.
    var explicacaoAberta by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var explicacaoAdiada by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // Não abre por cima de outra folha, diálogo ou do cartão do encontro (rolê, Avisar, preço do posto, busca).
    val ocupadoComOutraFolha = showNearbySheet || searching || showAvisarSheet || editingFuelStation != null || encounterCardShown
    LaunchedEffect(bonecosDisponivel, mapaVisivel, aceitouBonecos, nav.active, explicacaoAdiada, ocupadoComOutraFolha) {
        if (bonecosDisponivel && mapaVisivel && !aceitouBonecos && !nav.active && !explicacaoAdiada && !ocupadoComOutraFolha) {
            explicacaoAberta = true
        }
    }
    // Sem o aceite, o olho mostra "invisível" e o toque abre a explicação; com ele, liga e desliga.
    val invisivelNaTela = invisivel || !aceitouBonecos
    val tocarInvisivel: () -> Unit = { if (!aceitouBonecos) explicacaoAberta = true else nearbyVm.alternarInvisivel() }
    DisposableEffect(bonecosDisponivel, mapaVisivel, lifecycle) {
        if (!bonecosDisponivel || !mapaVisivel) {
            nearbyVm.pararBonecos()
            onDispose {}
        } else {
            val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                when (e) {
                    androidx.lifecycle.Lifecycle.Event.ON_START -> nearbyVm.iniciarBonecos()
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> nearbyVm.pararBonecos()
                    else -> {}
                }
            }
            lifecycle.addObserver(obs)
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) nearbyVm.iniciarBonecos()
            onDispose { lifecycle.removeObserver(obs); nearbyVm.pararBonecos() }
        }
    }

    BackHandler(enabled = searching || preview != null || selectedFuelStation != null || editingFuelStation != null || avisoSel != null) {
        when {
            editingFuelStation != null -> editingFuelStation = null
            avisoSel != null -> avisoSelecionadoId = null
            searching -> searching = false
            selectedFuelStation != null -> vm.selectFuelStation(null)
            preview != null -> vm.cancelPreview()
        }
    }

    val navigating = nav.active
    // Layout adaptativo: a classe da janela (retrato, paisagem de celular, tablet) e o estado decidem onde cada bloco fica
    // (ver NavLayout.kt). Em paisagem a tela de sempre vira uma coluna esquerda + mapa; em retrato, busca no topo e cartão embaixo.
    val config = LocalConfiguration.current
    val classe = classeDeTela(config.screenWidthDp, config.screenHeightDp)
    val landscape = classe != ClasseDeTela.Retrato
    val seguros = insetsSeguros()
    val density = LocalDensity.current
    var alturaMapaPx by remember { mutableIntStateOf(0) }
    var alturaEmbaixoPx by remember { mutableIntStateOf(0) }
    val colunaScroll = rememberScrollState()
    val favs by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val atalhos = remember(favs, recents) {
        (favs + recents.filter { r -> favs.none { it.lat == r.lat && it.lon == r.lon } }).take(8)
    }
    val em = elementosDoMapa(
        EstadoDoMapa(
            classe = classe,
            tela = EstadoDaTela(navegando = navigating, encontroAtivo = activeEncounter != null, seguindo = follow, gravando = rec.isRecording),
            cartaoSelecionado = rider != null || nearbyCardShown || encounterCardShown || avisoSel != null,
            previaDeRota = preview != null,
            postoSelecionado = selectedFuelStation != null,
            pesquisando = searching,
            temAtalhos = atalhos.isNotEmpty(),
        ),
    )
    val el = em.base
    // Ao começar a navegar, nada fica selecionado: os cartões não reaparecem do nada ao encerrar.
    LaunchedEffect(navigating) {
        if (navigating) {
            selectedRider = null
            selectedProposal = null
            proposalPoint = null
            avisoSelecionadoId = null
        }
    }
    val leftInset = seguros.asPaddingValues().calculateLeftPadding(LayoutDirection.Ltr)
    // Estes valores são lembrados: sem isso a lista era recriada a cada fix de GPS (1 Hz) e o mapa
    // reenviava as rotas inteiras ao motor de renderização a cada segundo.
    val previewRoute = preview?.route
    val previewPlace = preview?.place
    val fitPoints = remember(previewRoute, previewPlace) {
        previewRoute?.shape ?: listOfNotNull(
            live?.let { app.hunter.nav.LatLon(it.latitude, it.longitude) },
            previewPlace?.latLon,
        )
    }
    val fitCamera = remember(fitPoints) { MapCamera.Fit(fitPoints) }
    val camera: MapCamera = when {
        preview != null -> fitCamera
        focusTarget != null && !follow -> MapCamera.Target(focusTarget!!.lat, focusTarget!!.lon)
        !follow -> MapCamera.Free
        navigating -> NAV_CAMERA
        else -> if (rec.isRecording) REC_CAMERA else IDLE_CAMERA
    }
    val altRoutes = remember(preview?.routes, preview?.selected) {
        preview?.let { p -> p.routes.filterIndexed { i, _ -> i != p.selected }.map { it.shape } } ?: emptyList()
    }

    // Altura (a partir de baixo) do botão de centralizar na navegação e do cartão de perigo (do outro lado).
    // Fora da navegação, em paisagem, não há cartões embaixo; em retrato o cartão de gravação ocupa ~210 dp.
    val controlsBottom = when {
        navigating -> if (landscape) 16.dp else 88.dp
        landscape -> 16.dp
        // Retrato gravando: acima do cartão de baixo, pela altura medida (210 dp enquanto ainda não mediu).
        else -> if (alturaEmbaixoPx > 0) (with(density) { alturaEmbaixoPx.toDp() } + 8.dp) else 210.dp
    }

    // ---- Botões flutuantes: no máximo 4 alvos; passando disso o último vira "mais" com um mini menu.
    // A pilha respeita a altura medida: no retrato, o mapa menos o topo e o cartão de baixo; em paisagem, a borda direita.
    val alturaMapaDp = with(density) { alturaMapaPx.toDp().value.toInt() }
    val insetTopoDp = with(density) { seguros.getTop(density).toDp().value.toInt() }
    val alturaEmbaixoDp = with(density) { alturaEmbaixoPx.toDp().value.toInt() }
    val embaixoParaAvisos = if (em.cartoesEmbaixo) alturaEmbaixoDp else 0
    LaunchedEffect(embaixoParaAvisos) { onAlturaEmbaixo(embaixoParaAvisos) }
    // Botão "Avisar" do mapa livre: embaixo à direita (acima do cartão de baixo no retrato); a pilha do topo cede o espaço dele.
    val lugarNaTela = lugarSelecionadoId != null && lugares.any { it.lugar.id == lugarSelecionadoId }
    val avisarLivre = avisosDisponivel && el.ocioso && !searching && (
        landscape || (preview == null && selectedFuelStation == null && rider == null && !nearbyCardShown && !encounterCardShown &&
            avisoSel == null && !lugarNaTela)
        )
    val reservaAvisar = if (avisarLivre) BOTAO_AVISAR_RESERVA_DP else 0
    val maxBotoes = when {
        alturaMapaPx == 0 || navigating -> 4
        landscape -> maximoDeBotoes(alturaMapaDp - insetTopoDp - 24 - 12 - reservaAvisar)
        else -> maximoDeBotoes(alturaLivreParaBotoesDp(alturaMapaDp, insetTopoDp, em.atalhos, alturaEmbaixoDp) - reservaAvisar)
    }
    val botoes = distribuirBotoes(
        maximo = maxBotoes,
        disponiveis = buildList {
            if (el.camadas) add(BotaoDoMapa.Postos)
            if (el.camadas && trafficTileUrl != null) add(BotaoDoMapa.Transito)
            if (el.camadas && nearbyAvailable) add(BotaoDoMapa.Role)
            if (el.camadas && bonecosDisponivel) add(BotaoDoMapa.Invisivel)
            if (el.recentralizar) add(BotaoDoMapa.Centralizar)
        },
    )
    var maisAberto by remember { mutableStateOf(false) }
    val acaoDoBotao: (BotaoDoMapa) -> Unit = {
        when (it) {
            BotaoDoMapa.Postos -> vm.toggleFuelLayer()
            BotaoDoMapa.Transito -> vm.toggleTraffic()
            BotaoDoMapa.Role -> showNearbySheet = true
            BotaoDoMapa.Invisivel -> tocarInvisivel()
            BotaoDoMapa.Centralizar -> { follow = true; nonce++; vm.clearFocus() }
        }
    }
    val rotuloDoBotao: (BotaoDoMapa) -> String = {
        when (it) {
            BotaoDoMapa.Postos -> "Camada de postos de combustível"
            BotaoDoMapa.Transito -> "Camada de trânsito"
            BotaoDoMapa.Role -> "Procurar rolê"
            BotaoDoMapa.Invisivel -> rotuloInvisivel(invisivelNaTela)
            BotaoDoMapa.Centralizar -> "Centralizar"
        }
    }
    val colunaDeBotoes: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) {
            botoes.visiveis.forEach { b ->
                when (b) {
                    BotaoDoMapa.Postos -> SquircleIconButton(R.drawable.fa_gas_pump, rotuloDoBotao(b), { acaoDoBotao(b) }, selected = fuelLayerEnabled)
                    BotaoDoMapa.Transito -> SquircleIconButton(R.drawable.fa_traffic_light, rotuloDoBotao(b), { acaoDoBotao(b) }, selected = trafficEnabled)
                    BotaoDoMapa.Role -> SquircleIconButton(R.drawable.fa_motorcycle, rotuloDoBotao(b), { acaoDoBotao(b) }, selected = nearbyState !is NearbyUiState.Desligado)
                    BotaoDoMapa.Invisivel -> InvisivelButton(invisivelNaTela, { acaoDoBotao(b) })
                    BotaoDoMapa.Centralizar -> CircleButton(
                        icon = Icons.Default.LocationOn,
                        description = rotuloDoBotao(b),
                        onClick = { acaoDoBotao(b) },
                        container = MaterialTheme.colorScheme.primary,
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
            if (botoes.temMais) {
                Box {
                    CircleButton(Icons.Default.MoreVert, "Mais botões", { maisAberto = true })
                    DropdownMenu(expanded = maisAberto, onDismissRequest = { maisAberto = false }) {
                        botoes.noMenuMais.forEach { b ->
                            // No menu o Invisível mostra o estado (olho aberto/cortado) e a ação ("Ficar invisível"/"Voltar a aparecer").
                            DropdownMenuItem(
                                text = { Text(rotuloDoBotao(b)) },
                                onClick = { maisAberto = false; acaoDoBotao(b) },
                                leadingIcon = if (b == BotaoDoMapa.Invisivel) {
                                    {
                                        androidx.compose.material3.Icon(
                                            androidx.compose.ui.res.painterResource(if (invisivelNaTela) R.drawable.ic_olho_cortado else R.drawable.ic_olho),
                                            contentDescription = if (invisivelNaTela) "Invisível no mapa" else "Aparecendo no mapa",
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // ---- Cartões. Cada um decide sozinho se aparece; quem chama só diz ONDE (embaixo no retrato, na coluna em paisagem).
    val pv = preview
    val cartaoPrevia: @Composable (Modifier) -> Unit = { m ->
        if (pv != null && !navigating) PreviewCard(vm, pv, onStart = beginNav, modifier = m, naColuna = em.cartoesNaColuna)
    }
    val cartaoPosto: @Composable (Modifier) -> Unit = { m ->
        AnimatedVisibility(
            visible = selectedFuelStation != null && el.ocioso,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = m,
        ) {
            selectedFuelStation?.let { station ->
                val distM = live?.let { loc ->
                    app.hunter.model.Geo.distanceM(loc.latitude, loc.longitude, station.lat, station.lon)
                }
                FuelStationCard(
                    station = station,
                    distanceM = distM,
                    onNavigate = { vm.navigateToStation(station) },
                    onAddStop = { vm.addStationAsStop(station) },
                    onClose = { vm.selectFuelStation(null) },
                    onEditPrices = { editingFuelStation = station },
                    cityReference = stationReference,
                )
            }
        }
    }
    val cartaoMoto: @Composable (Modifier) -> Unit = { m ->
        if (rider != null && el.ocioso && pv == null && selectedFuelStation == null) {
            val distancia = live?.let { distanciaAproximada(it.latitude, it.longitude, rider) }
            val bloquear = {
                nearbyVm.bloquear(rider.sessao)
                selectedRider = null
            }
            val denunciar = { motivo: app.hunter.nearby.MotivoDenuncia -> nearbyVm.denunciar(rider.sessao, motivo) }
            // Quem procura rolê (do mesmo tipo): o cartão de sempre; quem só aparece: o mínimo, com Bloquear e Denunciar.
            when (cartaoDoBoneco(rider, meuVeiculo)) {
                CartaoDoBoneco.ROLE -> NearbyRiderCard(
                    vizinho = rider, distancia = distancia, onClose = { selectedRider = null }, modifier = m,
                    enviando = nearbyEnviando, onBloquear = bloquear, onDenunciar = denunciar,
                )
                CartaoDoBoneco.MINIMO -> BonecoCard(
                    vizinho = rider, distancia = distancia, onClose = { selectedRider = null }, modifier = m,
                    enviando = nearbyEnviando, onBloquear = bloquear, onDenunciar = denunciar,
                )
            }
        }
    }
    val cartaoEncontro: @Composable (Modifier) -> Unit = { m ->
        if (el.ocioso && pv == null && selectedFuelStation == null && rider == null) {
            val e = encontro
            if (e is EncontroUiState.Ativo) {
                if (encounterCardShown) {
                    NearbyEncounterCard(
                        e,
                        onSair = nearbyVm::sair,
                        onMinimizar = { encounterExpanded = false },
                        modifier = m,
                        enviando = nearbyEnviando,
                        onBloquear = nearbyVm::bloquear,
                        onDenunciar = nearbyVm::denunciar,
                        onIrAtePonto = { vm.previewAt(app.hunter.nav.LatLon(e.encontro.ponto.lat, e.encontro.ponto.lon)) },
                    )
                }
            } else if (e is EncontroUiState.Encerrado && encounterCardShown) {
                NearbyEndCard(
                    e.motivo,
                    onClose = nearbyVm::limparFim,
                    modifier = m,
                    pessoas = fimPessoas,
                    enviando = nearbyEnviando,
                    onBloquear = nearbyVm::bloquear,
                    onDenunciar = nearbyVm::denunciar,
                    marcadas = amigosMarcados,
                    onQueroAmigo = nearbyVm::querSerAmigo,
                )
            }
        }
    }
    val cartaoProposta: @Composable (Modifier) -> Unit = { m ->
        if (nearbyCardShown && el.ocioso && pv == null && selectedFuelStation == null && rider == null) {
            if (encontro is EncontroUiState.Aguardando || encontro is EncontroUiState.Nenhum) {
                val ponto = proposalPoint
                if (ponto != null) {
                    NearbyCreateProposalCard(
                        aguardando = encontro is EncontroUiState.Aguardando,
                        onPropor = { vagas -> nearbyVm.proporPonto(ponto.lat, ponto.lon, vagas) },
                        onClose = { proposalPoint = null },
                        modifier = m,
                        aviso = avisoPontoLonge(live?.latitude, live?.longitude, ponto.lat, ponto.lon, nearbyPref?.raioKm ?: RAIO_PADRAO_KM),
                    )
                } else if (proposal != null) {
                    NearbyProposalCard(
                        proposta = proposal,
                        aguardando = encontro is EncontroUiState.Aguardando,
                        onEntrar = { nearbyVm.entrar(proposal.id) },
                        onClose = { selectedProposal = null },
                        modifier = m,
                    )
                }
            }
        }
    }
    val distanciaAoAviso: (app.hunter.nav.avisos.AvisoComunitario) -> Double? = { a ->
        live?.let { app.hunter.model.Geo.distanceM(it.latitude, it.longitude, a.lat, a.lon) }
    }
    val votarNoAviso: (app.hunter.nav.avisos.AvisoComunitario, app.hunter.nav.avisos.Voto) -> Unit = { a, voto ->
        val p = live
        // Voto usa a posição do aparelho (o servidor confere os 2 km); sem posição o botão já está desligado.
        if (p != null) avisosVm.votar(a.id, voto, p.latitude, p.longitude)
    }
    val cartaoAviso: @Composable (Modifier, Boolean) -> Unit = { m, rolavel ->
        val a = avisoSel
        if (a != null) {
            AvisoCard(
                aviso = a,
                agoraMs = agoraAvisos,
                distanciaM = distanciaAoAviso(a),
                enviando = avisoEnviando,
                desatualizado = avisosDesatualizados,
                onVotar = { votarNoAviso(a, it) },
                onFechar = { avisoSelecionadoId = null },
                modifier = m,
                scrollable = rolavel,
            )
        }
    }
    // No mapa livre o cartão do aviso ocupa o lugar dos outros cartões (como o da moto tocada).
    val avisoCardLivre = avisoSel != null && el.ocioso && pv == null && selectedFuelStation == null && rider == null &&
        !nearbyCardShown && !encounterCardShown
    LaunchedEffect(avisoSel?.id) { if (avisoSel != null) colunaScroll.scrollTo(0) }
    // Selecionou algo (moto, proposta, encontro, posto, prévia): a coluna volta ao topo para o cartão aparecer.
    LaunchedEffect(rider?.sessao, proposal?.id, proposalPoint, encounterCardShown, pv != null, selectedFuelStation?.id) {
        colunaScroll.scrollTo(0)
    }
    // Painel de sempre ("Pronto para rodar", gravação ou pedido de localização); o cartão da moto/proposta o substitui.
    val painelPronto: @Composable () -> Unit = {
        if (rider != null || nearbyCardShown || avisoCardLivre) {
            // O cartão da moto tocada (ou o de proposta, ou o do aviso) ocupa o lugar do painel inferior.
        } else if (!hasLocation && !locationOk) {
            FloatingCard {
                Text("Permita a localização", style = MaterialTheme.typography.titleMedium)
                Text("O mapa precisa saber onde você está para traçar rotas e gravar suas viagens.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                PrimaryButton("Permitir localização", askLocation)
            }
        } else {
            IdleBottom(
                vm, recording = rec.isRecording, compacto = em.prontoCompacto, emColuna = em.cartoesNaColuna,
                onRecord = startRecording, onStopRecording = { TrackingService.stop(context) }, attention = attention.size,
            )
        }
    }
    // Faixas de estado: rolê, aviso, encontro minimizado, offline e busca de postos.
    val avisoBonecosNaTela = if (bonecosDisponivel) avisoBonecos else null
    val temFaixas = (nearbyAvailable && (nearbyState !is NearbyUiState.Desligado || nearbyAviso != null ||
        (activeEncounter != null && !encounterExpanded))) || !online || fuelLayerEnabled || avisoBonecosNaTela != null
    val faixasDeEstado: @Composable ColumnScope.() -> Unit = {
        // "Muitas pessoas na região": discreto, sem cor de alerta (some sozinho quando o servidor volta a aceitar).
        avisoBonecosNaTela?.let { texto ->
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                modifier = Modifier.padding(top = 8.dp),
                shadowElevation = 2.dp,
            ) {
                Text(
                    texto,
                    Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (nearbyAvailable) {
            NearbyStrip(nearbyState, onClick = { showNearbySheet = true }, modifier = Modifier.padding(top = 8.dp))
            nearbyAviso?.let { NearbyNotice(it, onClose = nearbyVm::limparAviso, modifier = Modifier.padding(top = 8.dp)) }
            // Encontro minimizado: pílula com o resumo; tocar reabre o cartão.
            val ativo = activeEncounter
            if (ativo != null && !encounterExpanded) {
                NearbyEncounterChip(ativo, onClick = { encounterExpanded = true }, modifier = Modifier.padding(top = 8.dp))
            }
        }
        if (!online) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Warn.copy(alpha = 0.95f),
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text(
                    "Sem internet: rotas e busca indisponíveis",
                    Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium, color = Color.Black,
                )
            }
        }
        if (fuelLayerEnabled) {
            if (isSearchingFuelOnline) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.95f),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text(
                        "Buscando postos próximos...",
                        Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            } else {
                Surface(
                    onClick = { vm.searchFuelStationsInArea() },
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier.padding(top = 8.dp),
                    shadowElevation = 3.dp,
                ) {
                    Row(
                        modifier = Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        androidx.compose.material3.Icon(
                            painter = androidx.compose.ui.res.painterResource(R.drawable.fa_gas_pump),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            fuelSearchStatus ?: "Buscar postos nesta área",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { alturaMapaPx = it.height }) {
        // Leitor de tela: "N pessoas por perto" quando os bonecos estão ligados (anunciado quando o número muda).
        // Navegando não anuncia: competiria com a voz das manobras.
        val vendoBonecos = bonecosDisponivel && mapaVisivel && aceitouBonecos && !navigating
        HunterMap(
            modifier = Modifier.fillMaxSize().then(
                if (vendoBonecos) {
                    Modifier.semantics {
                        contentDescription = pessoasPorPerto(bonecos.size)
                        liveRegion = LiveRegionMode.Polite
                    }
                } else {
                    Modifier
                },
            ),
            me = live,
            friends = friends,
            bonecos = bonecos,
            minhaSessao = activeEncounter?.encontro?.eu,
            proposals = nearbyProposals,
            encounterPoint = activeEncounter?.encontro?.ponto ?: proposalPoint?.let { Ponto(it.lat, it.lon) },
            encounterPointLabel = if (activeEncounter != null) "Ponto do encontro" else "Ponto escolhido",
            encounterRiders = encounterRiders,
            nearbySearching = nearbyState !is NearbyUiState.Desligado,
            fuelStations = if (fuelLayerEnabled) visibleFuelStations else emptyList(),
            perigos = perigosNoMapa,
            lugares = lugares,
            lugarSelecionadoId = lugarSelecionadoId,
            avisos = if (avisosDisponivel) avisos else emptyList(),
            avisosAgoraMs = agoraAvisos,
            avisosDesatualizados = avisosDesatualizados,
            onAvisoClick = { id ->
                avisoSelecionadoId = id
                selectedRider = null
                selectedProposal = null
                proposalPoint = null
                if (selectedFuelStation != null) vm.selectFuelStation(null)
                if (lugarSelecionadoId != null) onLugarDeselecionar()
            },
            onLugarClick = { avisoSelecionadoId = null; onLugarClick(it) },
            onLugarDeselecionar = onLugarDeselecionar,
            onMapaVazioClick = { avisoSelecionadoId = null },
            stateAverages = if (fuelLayerEnabled) stateAverages else emptyList(),
            cityAverages = if (fuelLayerEnabled) cityAverages else emptyList(),
            trafficTileUrl = trafficTileUrl,
            showTraffic = trafficEnabled,
            route = if (navigating) nav.route?.shape else preview?.route?.shape,
            altRoutes = altRoutes,
            destination = if (navigating) nav.destination?.latLon else preview?.place?.latLon,
            navProgress = if (navigating) nav.progress else null,
            camera = camera,
            cameraNonce = nonce,
            paddingTopDp = when {
                el.bannerManobra && landscape -> 72 // faixa fina do topo
                el.bannerManobra -> 120
                navigating -> 24
                em.colunaLateral -> 24
                preview != null -> 110
                else -> 0
            },
            paddingBottomDp = when {
                el.barraInferior && landscape -> 96 // pílula de velocidade
                el.barraInferior -> 84
                navigating -> 24
                em.colunaLateral -> 24
                preview != null -> 440
                selectedFuelStation != null -> 360
                else -> 0
            },
            paddingStartDp = if (em.colunaLateral) em.larguraColunaDp + 8 else 0,
            onLongPress = {
                if (!navigating) {
                    avisoSelecionadoId = null
                    // Procurando rolê e fora de um encontro, segurar no mapa marca o ponto de uma proposta.
                    if (roleOk && nearbyState is NearbyUiState.Procurando && (encontro is EncontroUiState.Nenhum || encontro is EncontroUiState.Encerrado)) {
                        proposalPoint = it
                        selectedRider = null
                        selectedProposal = null
                        nearbyVm.limparFim()
                    } else {
                        vm.previewAt(it)
                    }
                }
            },
            onFuelStationClick = { if (!navigating) { avisoSelecionadoId = null; vm.selectFuelStation(it) } },
            onNearbyClick = { if (!navigating) { avisoSelecionadoId = null; selectedRider = it; selectedProposal = null } },
            onProposalClick = {
                // Em encontro (ou esperando resposta) as propostas dos outros não abrem cartão.
                if (!navigating && (encontro is EncontroUiState.Nenhum || encontro is EncontroUiState.Encerrado)) {
                    nearbyVm.limparFim() // o cartão de fim sai e o da proposta aparece
                    avisoSelecionadoId = null
                    selectedProposal = it
                    selectedRider = null
                    proposalPoint = null
                }
            },
            onBoundingBoxChanged = { caixaDoMapa = it; vm.updateMapBoundingBox(it) },
            onUserGesture = {
                if (preview == null) {
                    follow = false
                    vm.clearFocus()
                }
            },
        )

        // ----- Botões flutuantes -----
        // Navegando: só "centralizar", no canto de baixo à direita. Fora disso: em paisagem, coluna na borda direita;
        // em retrato, coluna à direita ABAIXO da busca e dos atalhos (dentro da pilha do topo, ver adiante).
        // Navegando, o "Avisar" fica no mesmo canto, logo acima do "centralizar" (retrato: acima da barra; paisagem: acima de Mudo/Encerrar).
        val avisarNavegando = navigating && avisosDisponivel && !searching
        // "Invisível" na navegação: no topo da mesma coluna, só se ela não alcançar a faixa do topo nem a pílula do encontro.
        val invisivelNavegando = navigating && bonecosDisponivel && !searching && cabeInvisivelNaNavegacao(
            alturaMapaDp, insetTopoDp, landscape, el.pilulaEncontro && activeEncounter != null,
            botoesAbaixo = (if (avisarNavegando) 1 else 0) + (if (em.centralizarNavegando) 1 else 0),
        )
        if (em.centralizarNavegando || avisarNavegando || invisivelNavegando) {
            Column(
                Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(seguros.only(WindowInsetsSides.End + WindowInsetsSides.Bottom))
                    .padding(end = 16.dp, bottom = if (landscape) 72.dp else controlsBottom), // paisagem: acima de Mudo/Encerrar
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (invisivelNavegando) InvisivelButton(invisivelNaTela, tocarInvisivel)
                if (avisarNavegando) {
                    BotaoAvisar(
                        temPosicao = live != null,
                        onClick = { if (live == null) avisoSemPosicao(context) else showAvisarSheet = true },
                    )
                }
                if (em.centralizarNavegando) colunaDeBotoes(Modifier)
            }
        }
        // Mapa livre: "Avisar" sozinho embaixo à direita (retrato: acima do cartão de baixo, pela altura medida).
        if (avisarLivre) {
            BotaoAvisar(
                temPosicao = live != null,
                onClick = { if (live == null) avisoSemPosicao(context) else showAvisarSheet = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(seguros.only(WindowInsetsSides.End + WindowInsetsSides.Bottom))
                    .padding(end = 12.dp, bottom = controlsBottom),
            )
        }
        if (em.botoesFlutuantes && (landscape || !em.busca)) {
            colunaDeBotoes(
                Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(seguros.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                    .padding(top = 12.dp, end = 12.dp),
            )
        }

        // ----- Aviso do próximo radar/lombada/travessia -----
        // Navegando: sempre que houver (essencial). Só gravando: apenas com a tela livre de cartões (que ocupam a mesma faixa).
        val alerta = alertaPerigo
        val livreParaAviso = navigating || (!searching && preview == null && selectedFuelStation == null && rider == null &&
            !nearbyCardShown && !encounterCardShown && !avisoCardLivre)
        if (el.alertaPerigo && alerta != null && livreParaAviso) {
            PerigoCard(
                alerta,
                Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(seguros.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom))
                    .padding(
                        start = when {
                            landscape && navigating -> 16.dp
                            em.colunaLateral -> em.larguraColunaDp.dp + 12.dp
                            else -> 16.dp
                        },
                        bottom = if (landscape && navigating) 96.dp else controlsBottom, // paisagem: acima da pílula de velocidade
                    ),
            )
        }

        // ----- Selo do limite da via -----
        // Só navegando e com limite conhecido. Fica acima do cartão de perigo (mesmo canto, embaixo à esquerda), sem tocar a
        // velocidade/barra (embaixo), o banner (topo) nem os botões (direita).
        // Em paisagem navegando o limite vive dentro da pílula de velocidade (embaixo à esquerda).
        if (navigating && !landscape) {
            val limiteVia = limiteParaSelo(nav.limites, nav.progress?.alongM)
            if (limiteVia != null) {
                val kmhAtual = rec.lastPoint?.speedMps?.let { it * 3.6 }
                val acimaDoPerigo = el.alertaPerigo && alerta != null && livreParaAviso
                LimiteSelo(
                    limiteVia.kmh, excedeu(kmhAtual, limiteVia.kmh.takeIf { !limiteVia.estimado }),
                    Modifier
                        .align(Alignment.BottomStart)
                        .windowInsetsPadding(seguros.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom))
                        .padding(start = 16.dp, bottom = controlsBottom + (if (acimaDoPerigo) (if (alerta?.acimaDoLimite == true) 106.dp else 88.dp) else 0.dp)),
                    estimado = limiteVia.estimado,
                )
            }
        }

        // ----- Navegação -----
        if (navigating) {
            val stopNav = { TrackingService.stop(context); vm.stopNavigationNow() }
            if (landscape) {
                // Paisagem (arranjo C): faixa fina no topo (sem cobrir a coluna de botões da direita), pílula de velocidade + limite
                // embaixo à esquerda e Mudo/Encerrar embaixo à direita; o mapa fica livre no meio.
                val voiceL by vm.voice.collectAsStateWithLifecycle()
                var confirmL by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                val kmhL = ((rec.lastPoint?.speedMps ?: 0f) * 3.6f)
                val limiteL = limiteParaSelo(nav.limites, nav.progress?.alongM)
                if (el.bannerManobra) {
                    NavTopoPaisagem(
                        vm,
                        Modifier.align(Alignment.TopStart)
                            .windowInsetsPadding(seguros.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .padding(start = 8.dp, top = 8.dp, end = 72.dp)
                            .widthIn(max = 640.dp),
                    )
                }
                if (el.barraInferior) {
                    NavPilulaVelocidade(
                        kmhL.toInt(), limiteL, excedeu(kmhL.toDouble(), limiteL?.kmh?.takeIf { !limiteL.estimado }),
                        Modifier.align(Alignment.BottomStart)
                            .windowInsetsPadding(seguros.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom))
                            .padding(start = 16.dp, bottom = 12.dp),
                    )
                    NavBotoesPaisagem(
                        voiceL, vm::toggleVoice, { confirmL = true },
                        Modifier.align(Alignment.BottomEnd)
                            .windowInsetsPadding(seguros.only(WindowInsetsSides.Bottom + WindowInsetsSides.End))
                            .padding(end = 16.dp, bottom = 16.dp),
                    )
                    ConfirmStopDialog(confirmL, onConfirm = { confirmL = false; stopNav() }, onDismiss = { confirmL = false })
                }
            } else {
                if (el.bannerManobra) {
                    NavBannerCompact(
                        vm,
                        Modifier.align(Alignment.TopCenter)
                            .windowInsetsPadding(seguros.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                }
                if (el.barraInferior) {
                    // Respeita a barra de gestos/navegação do sistema (antes a barra podia ficar por baixo dela).
                    NavBarCompact(
                        vm, onStop = stopNav,
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .windowInsetsPadding(seguros.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                            .padding(8.dp),
                    )
                }
            }
            if (nav.arrived) {
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Você chegou!") },
                    text = { Text(nav.destination?.name.orEmpty()) },
                    confirmButton = { TextButton(onClick = { TrackingService.stop(context); vm.stopNavigationNow() }) { Text("Concluir viagem") } },
                )
            }
        }

        // O cartão do encontro fica acima do painel inferior (que continua lá); com navegação ativa, só a pílula de resumo,
        // compacta (retrato: logo abaixo do banner; paisagem: canto superior direito).
        if (el.pilulaEncontro) {
            (encontro as? EncontroUiState.Ativo)?.let { e ->
                val chipMod = if (landscape) {
                    // Paisagem navegando: abaixo da faixa do topo (~64 dp), para não cobri-la.
                    Modifier.align(Alignment.TopEnd).windowInsetsPadding(seguros.only(WindowInsetsSides.Top + WindowInsetsSides.End)).padding(top = 72.dp, end = 8.dp)
                } else {
                    Modifier.align(Alignment.TopCenter).windowInsetsPadding(seguros.only(WindowInsetsSides.Top)).padding(top = 100.dp)
                }
                NearbyEncounterChip(e, onClick = { encounterExpanded = true }, modifier = chipMod)
            }
        }

        if (em.cartoesEmbaixo) {
            // ----- RETRATO: cartões como folha embaixo. A caixa mede a altura que ocupam, para a pilha de botões do topo não os cobrir. -----
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { alturaEmbaixoPx = it.height },
            ) {
                val embaixo = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                cartaoPrevia(embaixo)
                cartaoPosto(embaixo)
                cartaoMoto(embaixo)
                // Acima do painel inferior (que continua lá): o cartão pronto compacto tem ~96 dp, o de gravação ~210 dp.
                cartaoEncontro(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = if (rec.isRecording) 220.dp else 120.dp))
                cartaoProposta(embaixo)
                if (avisoCardLivre) cartaoAviso(embaixo, false)
                if (em.busca) {
                    Column(embaixo, verticalArrangement = Arrangement.spacedBy(10.dp)) { painelPronto() }
                }
            }
        }

        // Cartão do lugar escolhido (pino ou lista): o mesmo cartão da lista, com "Ir até lá" e "Fechar". Some com prévia de rota aberta.
        val lugarEscolhido = lugares.firstOrNull { it.lugar.id == lugarSelecionadoId }
        val lugarVisivel = lugarCardVisivel(
            temLugar = lugarEscolhido != null, ocioso = el.ocioso, navegando = navigating, previa = preview != null,
            posto = selectedFuelStation != null, moto = rider != null, proposta = nearbyCardShown,
            encontro = encounterCardShown, buscando = searching, gravando = rec.isRecording,
        )
        val cartaoLugar: @Composable (Modifier) -> Unit = { m ->
            LugarCard(
                item = lugarEscolhido!!,
                selecionado = true,
                onSelecionar = {},
                onIr = onIrAoLugar,
                onFechar = { onLugarDeselecionar() },
                modifier = m,
            )
        }
        // Em paisagem o cartão mora na coluna esquerda (que cobriria este); aqui só no retrato / sem coluna.
        if (lugarVisivel && !em.colunaLateral) {
            cartaoLugar(
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(seguros.only(WindowInsetsSides.Bottom))
                    .padding(start = 12.dp, end = 12.dp, bottom = 96.dp)
                    .widthIn(max = 440.dp),
            )
        }

        // ----- Topo (retrato): busca, depois atalhos em linha rolável, depois faixas de estado e a coluna de botões à direita -----
        if (!landscape && em.busca) {
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(seguros.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(12.dp),
            ) {
                SearchPill(onClick = { searching = true })
                if (em.atalhos) AtalhosRapidos(atalhos, favs, onPick = { vm.previewTo(it) }, emColuna = false, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), content = faixasDeEstado)
                    if (em.botoesFlutuantes) colunaDeBotoes(Modifier.padding(top = 10.dp))
                }
            }
        }

        // ----- PAISAGEM: coluna esquerda fixa e rolável com busca, atalhos, cartão e cartões selecionados; o mapa fica com o resto -----
        if (em.colunaLateral) {
            val coluna = Modifier
            Surface(
                Modifier.align(Alignment.CenterStart).fillMaxHeight().width(em.larguraColunaDp.dp),
                shape = RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                shadowElevation = 12.dp,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(seguros.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                        .verticalScroll(colunaScroll)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Cartões selecionados primeiro (acima da dobra, em ~336 dp úteis); depois busca, poucos atalhos e o cartão pronto.
                    if (em.cartoesNoTopoDaColuna) {
                        cartaoPrevia(coluna)
                        cartaoPosto(coluna)
                        cartaoEncontro(coluna)
                        cartaoMoto(coluna)
                        cartaoProposta(coluna)
                        if (avisoCardLivre) cartaoAviso(coluna, false)
                    }
                    if (lugarVisivel) cartaoLugar(coluna.fillMaxWidth())
                    if (em.busca) {
                        SearchPill(onClick = { searching = true })
                        if (em.atalhos) {
                            AtalhosRapidos(atalhos.take(maximoDeAtalhosNaColuna(classe)), favs, onPick = { vm.previewTo(it) }, emColuna = true, modifier = Modifier)
                        }
                        if (temFaixas) Column(Modifier.fillMaxWidth(), content = faixasDeEstado)
                        painelPronto()
                    }
                }
            }
        }

        // Navegando, o cartão do aviso fica no alto, longe do que a navegação usa embaixo: retrato logo abaixo do banner (e da pílula
        // do encontro); paisagem abaixo da faixa do topo, entre o cartão de perigo/pílula (esquerda) e a coluna de botões (direita).
        if (navigating && avisoSel != null) {
            val chip = el.pilulaEncontro && activeEncounter != null
            if (landscape) {
                val topo = if (chip) 120 else 72
                cartaoAviso(
                    Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(seguros.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(start = 258.dp, end = 80.dp, top = topo.dp)
                        .widthIn(max = 320.dp)
                        .heightIn(max = (alturaMapaDp - insetTopoDp - topo - 72).coerceAtLeast(140).dp),
                    true,
                )
            } else {
                val topo = if (chip) 148 else 100
                cartaoAviso(
                    Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(seguros.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(start = 12.dp, end = 12.dp, top = topo.dp)
                        .widthIn(max = 440.dp)
                        .heightIn(max = (alturaMapaDp - insetTopoDp - topo - 290 - (if (invisivelNavegando) 62 else 0)).coerceAtLeast(160).dp),
                    true,
                )
            }
        }

        if (showAvisarSheet && avisosDisponivel) {
            AvisarSheet(
                mostrarExplicacao = !explicacaoAvisoVista,
                onEntendi = {
                    AvisosPrefs.marcarExplicacaoVista(appPrefs)
                    explicacaoAvisoVista = true
                },
                onEscolher = { tipo ->
                    showAvisarSheet = false
                    val p = live
                    if (p == null) avisoSemPosicao(context) else avisosVm.avisar(tipo, p.latitude, p.longitude, app.hunter.app.avisos.rumoParaEnviar(p.bearingDeg, p.speedMps))
                },
                onDismiss = { showAvisarSheet = false },
            )
        }

        if (explicacaoAberta && bonecosDisponivel && !aceitouBonecos) {
            ExplicacaoVisibilidadeSheet(
                onAparecer = { explicacaoAberta = false; nearbyVm.aceitarVisibilidade() },
                onAgoraNao = { explicacaoAberta = false; nearbyVm.recusarVisibilidade() },
                onDismiss = { explicacaoAberta = false; explicacaoAdiada = true },
            )
        }

        if (showNearbySheet && nearbyAvailable) {
            NearbySheet(
                estado = nearbyState,
                preferencia = nearbyPref,
                onLigar = {
                    pendingNearbyPref = it
                    startNearby()
                },
                onDesligar = { nearbyVm.desligar() },
                onMudarRaio = nearbyVm::mudarRaio,
                onDismiss = { showNearbySheet = false },
            )
        }

        editingFuelStation?.let { st ->
            EditFuelPricesDialog(
                station = st,
                onDismiss = { editingFuelStation = null },
                onSave = { gc, ga, et ->
                    vm.updateStationPrices(st.id, gc, ga, et)
                    editingFuelStation = null
                },
            )
        }

        if (searching) {
            SearchOverlay(vm, onClose = { searching = false }, onPick = { vm.previewTo(it); searching = false })
        }
    }
}

// ---------------------------------------------------------------- busca

private fun buscasRapidas(t: TextosDoVeiculo) = listOf("Posto de gasolina", "Restaurante", t.atalhoMecanica, "Padaria", "Hotel", "Mirante")

/** Distância em linha reta até o lugar, para escolher o resultado certo de relance. */
@Composable
private fun DistanceLabel(p: Place, me: app.hunter.model.TrackPoint?) {
    if (me == null) return
    val m = app.hunter.model.Geo.distanceM(me.latitude, me.longitude, p.lat, p.lon)
    Text(fmtDist(m), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SearchPill(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        shadowElevation = 14.dp,
    ) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.primary)
            Text("Para onde?", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SearchOverlay(vm: HunterViewModel, onClose: () -> Unit, onPick: (Place) -> Unit) {
    val s by vm.search.collectAsStateWithLifecycle()
    val favs by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    DisposableEffect(Unit) { onDispose { vm.clearSearch() } }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") }
                TextField(
                    value = s.query,
                    onValueChange = vm::onQuery,
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    placeholder = { Text("Endereço, lugar ou cidade") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { s.results.firstOrNull()?.let(onPick) }),
                    shape = RoundedCornerShape(18.dp),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                    trailingIcon = {
                        if (s.query.isNotEmpty()) IconButton(onClick = { vm.onQuery("") }) { Icon(Icons.Default.Close, "Limpar") }
                    },
                )
            }
            if (s.loading) {
                androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = MaterialTheme.colorScheme.primary)
            } else {
                Spacer(Modifier.height(2.dp))
            }
            s.error?.let {
                Text(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                if (s.query.trim().length >= 2) {
                    items(s.local) { p -> ListRow(p.name, p.subtitle, Icons.Default.Star, { onPick(p) }, trailing = { DistanceLabel(p, live) }) }
                    items(s.results.filter { r -> s.local.none { it.lat == r.lat && it.lon == r.lon } }) { p ->
                        ListRow(p.name, p.subtitle, Icons.Default.Place, { onPick(p) }, trailing = { DistanceLabel(p, live) })
                    }
                } else {
                    item {
                        val buscas = buscasRapidas(LocalTextosDoVeiculo.current)
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(buscas) { q -> SelectChip(q, false, { vm.onQuery(q) }) }
                        }
                    }
                    if (favs.isNotEmpty()) {
                        item { SectionTitle("Favoritos", Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                        items(favs) { p -> ListRow(p.name, p.subtitle, Icons.Default.Star, { onPick(p) }) }
                    }
                    val rest = recents.filter { r -> favs.none { it.lat == r.lat && it.lon == r.lon } }
                    if (rest.isNotEmpty()) {
                        item { SectionTitle("Recentes", Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                        items(rest) { p -> ListRow(p.name, p.subtitle, Icons.Default.Place, { onPick(p) }) }
                    }
                    item {
                        Text(
                            "Dica: no mapa, segure o dedo em qualquer ponto para escolher o destino.",
                            Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- ocioso

/**
 * Favoritos e recentes. Retrato: linha rolável logo abaixo da busca (nunca sobreposta a ela). Paisagem: lista na coluna esquerda.
 * Cada alvo tem pelo menos 48 dp de altura.
 */
@Composable
private fun AtalhosRapidos(atalhos: List<Place>, favs: List<Place>, onPick: (Place) -> Unit, emColuna: Boolean, modifier: Modifier) {
    @Composable
    fun Atalho(p: Place, largura: Boolean) {
        Surface(
            onClick = { onPick(p) },
            modifier = if (largura) Modifier.fillMaxWidth() else Modifier,
            shape = RoundedCornerShape(if (largura) 16.dp else 24.dp),
            color = if (largura) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
            shadowElevation = if (largura) 0.dp else 8.dp,
        ) {
            Row(
                Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(if (favs.any { it.lat == p.lat && it.lon == p.lon }) Icons.Default.Star else Icons.Default.Place, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    p.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = if (largura) Modifier.weight(1f) else Modifier.widthIn(max = 160.dp),
                )
            }
        }
    }
    if (emColuna) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            atalhos.take(6).forEach { Atalho(it, largura = true) }
        }
    } else {
        LazyRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(atalhos) { Atalho(it, largura = false) }
        }
    }
}

/**
 * Painel inferior do mapa. Sem gravar e [compacto]: retrato, cartão de uma linha (texto curto + "Gravar viagem"), até ~96 dp;
 * paisagem ([emColuna]), versão vertical de ~110 dp com o botão embaixo. Gravando, o cartão completo (velocidade, métricas, encerrar).
 */
@Composable
private fun IdleBottom(vm: HunterViewModel, recording: Boolean, compacto: Boolean, emColuna: Boolean, onRecord: () -> Unit, onStopRecording: () -> Unit, attention: Int) {
    val rec by vm.recording.collectAsStateWithLifecycle()

    if (compacto && !recording && emColuna) {
        // Paisagem: título e texto curtos e o botão embaixo, com a largura da coluna (~110 dp no total).
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Pronto para rodar", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (attention > 0) "$attention item(ns) de manutenção pedem atenção" else "Busque um destino ou grave uma viagem",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (attention > 0) Warn else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    onClick = onRecord,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Transparent,
                    border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("●  Gravar viagem", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
        return
    }
    if (compacto && !recording) {
        Surface(
            Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 96.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
            shadowElevation = 16.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        ) {
            Row(
                Modifier.padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Pronto para rodar", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (attention > 0) "$attention item(ns) de manutenção pedem atenção" else "Busque um destino ou grave uma viagem",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (attention > 0) Warn else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    onClick = onRecord,
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent,
                    border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)),
                ) {
                    Box(Modifier.height(48.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text("●  Gravar viagem", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
        return
    }

    FloatingCard {
        if (recording) {
            val s = rec.stats
            val kmh = ((rec.lastPoint?.speedMps ?: 0f) * 3.6f).toInt()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(Bad, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(if (s.elapsedMs == 0L) "Aguardando GPS…" else "Gravando viagem", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text("$kmh", fontSize = 34.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                Text(" km/h", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MetricRow("Distância" to fmtKm(s.distanceKm), "Tempo" to fmtDuration(s.elapsedMs), "Máx." to fmtKmh(s.maxSpeedKmh))
            PrimaryButton("Encerrar viagem", onStopRecording, container = Bad, content = Color.White)
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pronto para rodar", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (attention > 0) "$attention item(ns) de manutenção pedem atenção" else "Busque um destino ou grave uma viagem livre",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (attention > 0) Warn else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            SecondaryButton("●  Gravar viagem", onRecord)
        }
    }
}

// ---------------------------------------------------------------- pré-visualização

@Composable
private fun PreviewCard(vm: HunterViewModel, pv: PreviewUi, onStart: () -> Unit, modifier: Modifier, naColuna: Boolean = false) {
    val favs by vm.favorites.collectAsStateWithLifecycle()
    val isFav = vm.isFavorite(pv.place, favs)
    // Na coluna esquerda quem rola é a coluna (uma só rolagem); embaixo, o cartão tem teto de altura e rolagem própria.
    FloatingCard(if (naColuna) modifier else modifier.heightIn(max = 540.dp), scrollable = !naColuna) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(pv.place.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                pv.place.subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = { vm.toggleFavorite(pv.place) }) {
                Icon(Icons.Default.Star, "Favoritar", tint = if (isFav) Warn else MaterialTheme.colorScheme.outline)
            }
            IconButton(onClick = vm::cancelPreview) { Icon(Icons.Default.Close, "Cancelar") }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(RouteProfile.paraTipo(pv.tipo)) { prof -> SelectChip(prof.label, prof == pv.profile, { vm.setProfile(prof) }) }
        }
        Text(pv.profile.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        when {
            pv.loading -> Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Text(LocalTextosDoVeiculo.current.calculandoRota)
            }
            pv.error != null -> {
                Text(pv.error, color = Bad)
                SecondaryButton("Tentar de novo", vm::retryRoutes)
            }
            else -> {
                pv.routes.forEachIndexed { i, r ->
                    val sel = i == pv.selected
                    Surface(
                        onClick = { vm.selectRoute(i) },
                        shape = RoundedCornerShape(18.dp),
                        color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(fmtEta(r.durationS), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                                Text(
                                    "${fmtDist(r.distanceM)} · chega às ${fmtArrival(r.durationS)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (r.hasToll) Pill("Pedágio", Warn)
                            if (r.hasHighway && !r.hasToll) Pill("Rodovia", Info)
                            if (!r.hasToll && !r.hasHighway) Pill("Estradas locais", Ok)
                        }
                    }
                }
                FuelAdviceBlock(vm, pv)
                PrimaryButton("Iniciar navegação", onStart)
            }
        }
    }
}

/** Parada escolhida e/ou aviso de autonomia com postos perto do ponto sugerido. */
@Composable
private fun FuelAdviceBlock(vm: HunterViewModel, pv: PreviewUi) {
    val via = pv.via
    if (via != null) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Place, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Parada: ${via.name}", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = vm::clearVia) { Text("Remover") }
            }
        }
        return
    }
    val f = pv.fuel
    when {
        f == null && pv.noFuelData -> Text(
            "Dica: registre um abastecimento de tanque cheio na Garagem para o app planejar paradas pela autonomia.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        f == null -> Unit
        !f.advice.needsStop -> Text(
            "Autonomia estimada ~${f.state.rangeKm.toInt()} km: dá para chegar sem abastecer." +
                if (f.state.usedDefaultConsumption) " (consumo genérico até você registrar mais abastecimentos)" else "",
            style = MaterialTheme.typography.bodySmall, color = Ok,
        )
        else -> Surface(shape = RoundedCornerShape(18.dp), color = Warn.copy(alpha = 0.16f)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (f.advice.refuelBeforeLeaving) "Tanque baixo: abasteça antes de sair" else "Abasteça no caminho",
                    style = MaterialTheme.typography.titleSmall, color = Warn,
                )
                Text(
                    "Autonomia ~${f.state.rangeKm.toInt()} km (${f.state.litersLeft.let { "%.1f".format(it) }} L estimados) · rota de ${(pv.route?.distanceM ?: 0.0).div(1000).toInt()} km. " +
                        "Procure um posto por volta do km ${(f.advice.stopAtKm ?: 0.0).toInt()}.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (f.loadingStations) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Buscando postos…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                f.stationsError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                f.stations.take(4).forEach { s ->
                    ListRow(s.name, s.subtitle, Icons.Default.Place, { vm.chooseStation(s) }, trailing = {
                        Text("Adicionar", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    })
                }
            }
        }
    }
}

// ---------------------------------------------------------------- navegação


private val NAV_SHAPE = RoundedCornerShape(22.dp)

@Composable
private fun NavSurface(modifier: Modifier, shape: androidx.compose.ui.graphics.Shape = NAV_SHAPE, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        shadowElevation = 12.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        content = content,
    )
}

/** Estado de "recalculando" / "preparando" no lugar da manobra. */
@Composable
private fun NavWaiting(rerouting: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
        Text(if (rerouting) "Recalculando rota…" else "Preparando navegação…", style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun NavSpeed(kmh: Int, tamanho: Int = 32) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$kmh", fontSize = tamanho.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
        Text("km/h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NavVoiceToggle(voice: Boolean, onClick: () -> Unit, tamanho: Dp = 48.dp) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (voice) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.size(tamanho),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                if (voice) "Voz" else "Mudo",
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                color = if (voice) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NavStopButton(onClick: () -> Unit, modifier: Modifier = Modifier, altura: Dp = 48.dp) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = Bad, modifier = modifier) {
        Box(Modifier.height(altura).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text("Encerrar", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun ConfirmStopDialog(show: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    if (!show) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Encerrar navegação?") },
        text = { Text("A viagem gravada até aqui será salva no histórico.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Encerrar", color = Bad) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Continuar") } },
    )
}

/** Retrato: banner de manobra compacto no topo (ícone, distância e via). */
@Composable
private fun NavBannerCompact(vm: HunterViewModel, modifier: Modifier) {
    val nav by vm.nav.collectAsStateWithLifecycle()
    val p = nav.progress
    NavSurface(modifier.fillMaxWidth()) {
        if (nav.rerouting || p == null) {
            Box(Modifier.padding(16.dp)) { NavWaiting(nav.rerouting) }
        } else {
            // Enxuto: ícone, distância e UMA linha de via; a manobra seguinte vai na mesma linha da distância (sem 3ª linha).
            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(52.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) { ManeuverGlyph(p.upcoming.type, 36.dp, MaterialTheme.colorScheme.onPrimary) }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(fmtDist(p.distanceToUpcomingM), fontSize = 26.sp, fontWeight = FontWeight.Black, maxLines = 1)
                        p.then?.takeIf { !it.isDestination }?.let { next ->
                            ManeuverGlyph(next.type, 16.dp, MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(p.upcoming.instruction, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * Cartão compacto do próximo perigo: ícone, distância, nome e (radar) limite. Largura limitada (~230 dp) para caber ao lado dos
 * botões da direita mesmo em telas estreitas; vermelho quando o radar tem limite e a velocidade está acima.
 */
@Composable
private fun PerigoCard(a: app.hunter.nav.perigos.AlertaPerigo, modifier: Modifier) {
    val density = LocalDensity.current.density
    val icone = remember(a.perigo.tipo, density) { perigoBitmap(a.perigo.tipo, (48 * density).toInt()).asImageBitmap() }
    val acima = a.acimaDoLimite
    NavSurface(modifier.widthIn(max = 230.dp)) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            androidx.compose.foundation.Image(icone, contentDescription = a.perigo.tipo.nome, modifier = Modifier.size(48.dp))
            Column {
                Text(fmtDist(a.distanciaM.toDouble()), fontSize = 26.sp, fontWeight = FontWeight.Black, maxLines = 1, color = if (acima) Bad else MaterialTheme.colorScheme.onSurface)
                Text(a.perigo.tipo.nome, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                app.hunter.nav.perigos.textoLimiteDoRadar(a)?.let { limite ->
                    Text(
                        limite,
                        fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                        color = if (acima) Bad else MaterialTheme.colorScheme.onSurface,
                    )
                    if (acima) Text("Acima do limite", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, color = Bad)
                }
            }
        }
    }
}

/** Paisagem: faixa fina no topo, uma linha só (manobra, distância, via em 1 linha com elipse, chegada e tempo · km). */
@Composable
private fun NavTopoPaisagem(vm: HunterViewModel, modifier: Modifier) {
    val nav by vm.nav.collectAsStateWithLifecycle()
    val p = nav.progress
    NavSurface(modifier.fillMaxWidth()) {
        if (nav.rerouting || p == null) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { NavWaiting(nav.rerouting) }
        } else {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) { ManeuverGlyph(p.upcoming.type, 28.dp, MaterialTheme.colorScheme.onPrimary) }
                Text(fmtDist(p.distanceToUpcomingM), fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                Text(
                    p.upcoming.instruction, style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Column(horizontalAlignment = Alignment.End) {
                    Text(fmtArrival(p.remainingS), fontSize = 18.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                    Text(
                        "${fmtEta(p.remainingS)} · ${fmtDist(p.remainingM)}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}

/** Paisagem: pílula embaixo à esquerda com a velocidade (grande) e, havendo, o selo do limite (real ou estimado). */
@Composable
private fun NavPilulaVelocidade(kmh: Int, limite: LimiteExibido?, excedendo: Boolean, modifier: Modifier = Modifier) {
    NavSurface(modifier, shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NavSpeed(kmh, tamanho = 34)
            if (limite != null) LimiteSelo(limite.kmh, excedendo, estimado = limite.estimado, tamanho = 46.dp)
        }
    }
}

/** Paisagem: Mudo/Voz e Encerrar pequenos, embaixo à direita. */
@Composable
private fun NavBotoesPaisagem(voice: Boolean, onVoice: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NavVoiceToggle(voice, onVoice, tamanho = 40.dp)
        NavStopButton(onStop, altura = 40.dp)
    }
}

/** Retrato: barra fina embaixo (velocidade, chegada/tempo/distância, voz, encerrar). */
@Composable
private fun NavBarCompact(vm: HunterViewModel, onStop: () -> Unit, modifier: Modifier) {
    val nav by vm.nav.collectAsStateWithLifecycle()
    val rec by vm.recording.collectAsStateWithLifecycle()
    val voice by vm.voice.collectAsStateWithLifecycle()
    var confirm by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val p = nav.progress
    val kmh = ((rec.lastPoint?.speedMps ?: 0f) * 3.6f).toInt()

    NavSurface(modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NavSpeed(kmh, tamanho = 26)
            Column(Modifier.weight(1f)) {
                Text(p?.let { fmtArrival(it.remainingS) } ?: "--:--", fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 1)
                Text(
                    p?.let { "${fmtEta(it.remainingS)} · ${fmtDist(it.remainingM)}" } ?: "Calculando…",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            NavVoiceToggle(voice, vm::toggleVoice)
            NavStopButton({ confirm = true })
        }
    }
    ConfirmStopDialog(confirm, onConfirm = { confirm = false; onStop() }, onDismiss = { confirm = false })
}

/** Altura que a pilha de botões do topo cede ao "Avisar" do mapa livre (botão de 52 dp e folga). */
private const val BOTAO_AVISAR_RESERVA_DP = 52 + 10

/** Botão "Avisar" (triângulo de advertência). Sem posição fica apagado e o toque explica por quê. */
@Composable
private fun BotaoAvisar(temPosicao: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SquircleIconButton(
        R.drawable.ic_avisar,
        if (temPosicao) "Avisar perigo na via" else "Avisar perigo na via (sem a sua posição atual)",
        onClick,
        modifier = if (temPosicao) modifier else modifier.alpha(0.45f),
        container = Warn,
        tint = Color.Black,
    )
}

private fun avisoSemPosicao(context: android.content.Context) {
    android.widget.Toast.makeText(context, AVISO_MSG_SEM_POSICAO, android.widget.Toast.LENGTH_LONG).show()
}
