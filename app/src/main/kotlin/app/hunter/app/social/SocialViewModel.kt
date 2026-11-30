package app.hunter.app.social

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestoreException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.hunter.social.Friend
import app.hunter.social.Invite
import app.hunter.social.LiveLocation
import app.hunter.social.Member
import app.hunter.social.MemberState
import app.hunter.social.Refusal
import app.hunter.social.Role
import app.hunter.social.SearchHit
import app.hunter.social.SearchKey
import app.hunter.social.SocialEngine
import app.hunter.social.SocialResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId

/**
 * O que a aba Amigos mostra.
 *
 * - [signedIn]: o social pode rodar (há conta logada, o Firebase existe e não há exclusão pendente); falso mostra o
 *   convite para entrar.
 * - [searchPromptNeeded]: perguntar uma vez "Quer aparecer na busca por nome?" (responder com `answerSearchPrompt`).
 * - [friends], [invitesReceived] (sem os de bloqueados), [invitesSent], [roles]: listas já formatadas.
 * - [searchResults]/[searching]: resultado da última busca por nome e se uma está em andamento.
 * - [offline]: alguma leitura ou ação falhou por rede/permissão; as listas mostram o último dado carregado.
 * - [message]: aviso curto em pt-BR para exibir (recusa de regra, falha, valor inválido); `clearMessage` o limpa.
 * - [busy]: uma ação (convidar, aceitar, criar rolê...) está em andamento.
 * - [searchVisible]: a pessoa aparece na busca por nome (o valor que o Perfil e a pergunta mostram).
 * - [friendsLoaded]/[rolesLoaded]: a primeira leitura da lista já terminou (antes disso a tela diz "Carregando…").
 */
data class SocialUi(
    val signedIn: Boolean = false,
    val searchPromptNeeded: Boolean = false,
    val friends: List<FriendRow> = emptyList(),
    val invitesReceived: List<InviteRow> = emptyList(),
    val invitesSent: List<InviteRow> = emptyList(),
    val searchResults: List<SearchHit> = emptyList(),
    val searching: Boolean = false,
    val roles: List<RoleRow> = emptyList(),
    val offline: Boolean = false,
    val message: String? = null,
    val busy: Boolean = false,
    val searchVisible: Boolean = false,
    val friendsLoaded: Boolean = false,
    val rolesLoaded: Boolean = false,
)

/** Resultado do convite que nasce de um encontro (ver [SocialViewModel.conviteDeEncontro]). */
enum class ConviteDeEncontro {
    ENVIADO,

    /** A outra pessoa já tinha me convidado: o convite foi aceito e já são amigos. */
    AMIGOS_AGORA,
    IGNORADO,
    FALHOU,
}

const val OFFLINE_MESSAGE = "Sem conexão. Mostrando o que já foi carregado."
const val ACTION_FAILED_MESSAGE = "Não deu para concluir agora. Confira a internet e tente de novo."
const val BUDGET_NOT_ACCEPTED_MESSAGE = "Aceite o convite do rolê antes de informar o orçamento."
const val INVALID_BUDGET_MESSAGE = "Informe um valor válido para o orçamento."

/**
 * Estado da aba Amigos. Combina os `observe*` do store com [friendRows] e demais mapeamentos puros.
 *
 * Nenhuma exceção chega à interface: qualquer falha (IOException, FirebaseFirestoreException, permissão negada)
 * vira `offline = true` e uma mensagem; só o cancelamento é relançado. Um observador que falha tenta de novo
 * depois de 2 s, 5 s e 15 s e então espera [refresh]. [scope] existe para os testes (padrão: `viewModelScope`).
 */
class SocialViewModel(
    private val backend: SocialBackend,
    scope: CoroutineScope? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Lido a cada cálculo (o fuso pode mudar com o app aberto). */
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val retryDelaysMs: List<Long> = listOf(2_000L, 5_000L, 15_000L),
    private val searchDebounceMs: Long = 300L,
    /** Recuo exponencial dos observadores por amigo (localização, "visto por último"): de [watchRetryBaseMs] até [watchRetryMaxMs]. */
    private val watchRetryBaseMs: Long = 2_000L,
    private val watchRetryMaxMs: Long = 60_000L,
    private val log: (String, Throwable) -> Unit = { m, e -> runCatching { Log.w("Rumo/social", m, e) } },
    /** Erro que não adianta repetir (PERMISSION_DENIED: amizade desfeita, autorização revogada, regras ausentes). */
    private val isPermanent: (Throwable) -> Boolean = {
        it is FirebaseFirestoreException && it.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    },
) : ViewModel() {
    private val scope: CoroutineScope = scope ?: viewModelScope

    private val _state = MutableStateFlow(SocialUi(signedIn = backend.uid.value != null))
    val state: StateFlow<SocialUi> = _state.asStateFlow()

    private val _grantedPermissions = MutableStateFlow<Set<String>>(emptySet())
    val grantedPermissions: StateFlow<Set<String>> = _grantedPermissions.asStateFlow()

    private val _activeFriendsOnRoad = MutableStateFlow<Map<String, LiveLocation>>(emptyMap())
    val activeFriendsOnRoad: StateFlow<Map<String, LiveLocation>> = _activeFriendsOnRoad.asStateFlow()

    private val _focusFriendOnMapEvent = MutableSharedFlow<Pair<Double, Double>>(replay = 1, extraBufferCapacity = 1)
    val focusFriendOnMapEvent: SharedFlow<Pair<Double, Double>> = _focusFriendOnMapEvent.asSharedFlow()
    val focusMapEvents: SharedFlow<Pair<Double, Double>> get() = focusFriendOnMapEvent

    private val locationJobs = mutableMapOf<String, Job>()
    private val presenceJobs = mutableMapOf<String, Job>()
    private var receivedPermissions: Set<String> = emptySet()
    private var lastSeenByFriend: Map<String, Long> = emptyMap()

    private val _detail = MutableStateFlow<RoleDetailUi?>(null)

    /** Rolê aberto na tela de detalhe (nulo: nenhum aberto, ou ainda carregando os participantes). */
    val roleDetail: StateFlow<RoleDetailUi?> = _detail.asStateFlow()

    private val _roleMembers = MutableStateFlow<List<Member>?>(null)

    /** Participantes do rolê aberto (nulo: nenhum aberto ou ainda carregando); alimenta as sugestões de lugares. */
    val roleMembers: StateFlow<List<Member>?> = _roleMembers.asStateFlow()
    private var detailJob: Job? = null
    private var detailRoleId: String? = null
    private var rawMembers: List<Member>? = null

    private var session: SocialSession? = null
    private var searchJob: Job? = null

    /** A aba Amigos está na tela: só então os amigos (leituras caras) são carregados. */
    private var tabVisible = false
    private var friendsJob: Job? = null
    private var lastFriendsLoadAtMs = 0L
    private var loadedFriendUids: Set<String>? = null

    /** A escolha da busca já foi conferida com a nuvem nesta sessão. */
    private var searchResolved = false

    /** Observadores que estão falhando agora; com algum, o estado é offline. */
    private val failing = mutableSetOf<String>()
    private var actionFailed = false

    /** Sobe a cada [refresh]; quem espera para tentar de novo acorda. */
    private val refreshTick = MutableStateFlow(0)

    private val names = mutableMapOf<String, String>()
    private var friendNames: Map<String, String> = emptyMap()
    private var rawFriends: List<Friend> = emptyList()
    private var rawRoles: List<Role> = emptyList()
    private var roleStates: Map<String, MemberState?> = emptyMap()

    /** Quem não tem nome público (não pesquisável): não pergunta de novo a cada snapshot. */
    private val noName = mutableSetOf<String>()

    /** Remetentes dos convites já tratados (evita reler bloqueios a cada snapshot igual). */
    private var lastInviteUids: Set<String>? = null

    init {
        this.scope.launch { backend.uid.collectLatest { onUid(it) } }
    }

    // ------------------------------------------------------------------ sessão e observadores

    private suspend fun onUid(uid: String?) {
        failing.clear()
        actionFailed = false
        names.clear()
        noName.clear()
        lastInviteUids = null
        friendNames = emptyMap()
        rawFriends = emptyList()
        rawRoles = emptyList()
        roleStates = emptyMap()
        searchJob?.cancel()
        friendsJob?.cancel()
        friendsJob = null
        locationJobs.values.forEach { it.cancel() }
        locationJobs.clear()
        presenceJobs.values.forEach { it.cancel() }
        presenceJobs.clear()
        receivedPermissions = emptySet()
        lastSeenByFriend = emptyMap()
        _grantedPermissions.value = emptySet()
        _activeFriendsOnRoad.value = emptyMap()
        loadedFriendUids = null
        lastFriendsLoadAtMs = 0L
        searchResolved = false
        closeRoleDetail()
        val s = uid?.let { backend.session(it) }
        session = s
        if (s == null) {
            _state.value = SocialUi()
            return
        }
        _state.value = SocialUi(signedIn = true, searchVisible = backend.searchPrefs.appearsInSearch())
        backend.publishSoon() // abrir a aba publica perfil e atividade (respeitando o intervalo mínimo)
        startFriendsIfNeeded()
        coroutineScope {
            launch { resolveSearch(s) }
            launch { observe("convites", { s.store.observeInvitesReceived(s.uid) }) { onInvites(s, it) } }
            launch { observe("roles", { s.store.observeRoles(s.uid) }) { onRoles(s, it) } }
            launch { observe("permissoes-concedidas", { s.store.observeGrantedPermissions(s.uid) }) { onGrantedPermissions(it) } }
            launch { observe("permissoes-recebidas", { s.store.observeReceivedPermissions(s.uid) }) { onReceivedPermissions(s, it) } }
            launch { loadSent(s) }
            launch { closeExpiredRoles(s) }
            awaitCancellation()
        }
    }

    private suspend fun <T> observe(name: String, source: () -> Flow<T>, onValue: suspend (T) -> Unit) {
        var attempt = 0
        while (true) {
            try {
                source().collect {
                    onValue(it)
                    attempt = 0
                    markFailing(name, false)
                }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                markFailing(name, true)
                val seen = refreshTick.value
                if (attempt < retryDelaysMs.size) {
                    // Espera o intervalo, ou menos se o usuário pedir para atualizar.
                    withTimeoutOrNull(retryDelaysMs[attempt]) { refreshTick.first { it != seen } }
                    attempt++
                } else {
                    refreshTick.first { it != seen }
                    attempt = 0
                }
            }
        }
    }

    private fun markFailing(name: String, failed: Boolean) {
        val changed = if (failed) failing.add(name) else failing.remove(name)
        if (changed) syncOffline()
    }

    private fun syncOffline() = _state.update { cur ->
        val off = failing.isNotEmpty() || actionFailed
        cur.copy(
            offline = off,
            message = when {
                off && cur.message == null -> OFFLINE_MESSAGE
                !off && (cur.message == OFFLINE_MESSAGE || cur.message == ACTION_FAILED_MESSAGE) -> null
                else -> cur.message
            },
        )
    }

    private fun onGrantedPermissions(granted: Set<String>) {
        _grantedPermissions.value = granted
        rebuildFriends()
    }

    private fun onReceivedPermissions(s: SocialSession, received: Set<String>) {
        receivedPermissions = received
        val removed = locationJobs.keys - received
        for (uid in removed) {
            locationJobs.remove(uid)?.cancel()
            presenceJobs.remove(uid)?.cancel()
        }
        if (removed.isNotEmpty()) {
            _activeFriendsOnRoad.update { current -> current - removed }
            lastSeenByFriend = lastSeenByFriend - removed
        }
        for (friendUid in received) {
            if (friendUid !in locationJobs) {
                locationJobs[friendUid] = watchWithBackoff(
                    "localização de $friendUid",
                    source = { s.store.observeFriendLocation(friendUid) },
                    onStopped = { locationJobs.remove(friendUid) },
                ) { loc ->
                    _activeFriendsOnRoad.update { current ->
                        if (loc == null || !loc.isValid()) current - friendUid else current + (friendUid to loc)
                    }
                    rebuildFriends()
                }
            }
            if (friendUid !in presenceJobs) {
                // PERMISSION_DENIED (regras de `presenca` ainda não publicadas) só impede de mostrar o "visto por último".
                presenceJobs[friendUid] = watchWithBackoff(
                    "visto por último de $friendUid",
                    source = { s.store.observeFriendLastSeen(friendUid) },
                    onStopped = { presenceJobs.remove(friendUid) },
                ) { seen ->
                    lastSeenByFriend = if (seen == null) lastSeenByFriend - friendUid else lastSeenByFriend + (friendUid to seen)
                    rebuildFriends()
                }
            }
        }
        rebuildFriends()
    }

    /**
     * Escuta [source] até o cancelamento. Uma falha é registrada (`Log.w`) e a escuta é refeita com recuo
     * exponencial (2 s, 4 s, ... até 60 s), sem laço apertado; o recuo volta ao início quando chega um valor.
     * Nunca deixa a exceção subir (um amigo com erro não derruba os outros nem o app).
     */
    private fun <T> watchWithBackoff(
        what: String,
        source: () -> Flow<T>,
        onStopped: () -> Unit,
        onValue: suspend (T) -> Unit,
    ): Job =
        scope.launch {
            var attempt = 0
            while (true) {
                try {
                    source().collect {
                        attempt = 0
                        onValue(it)
                    }
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (isPermanent(e)) {
                        // Não repete para sempre: para (uma vez, com log) e volta quando o app voltar à frente.
                        log("Sem permissão para observar $what; parando até o app voltar à frente", e)
                        onStopped()
                        return@launch
                    }
                    log("Falha ao observar $what; tentando de novo", e)
                    val shifted = if (attempt >= 20) Long.MAX_VALUE else watchRetryBaseMs shl attempt
                    delay(if (shifted <= 0L) watchRetryMaxMs else shifted.coerceAtMost(watchRetryMaxMs))
                    attempt++
                }
            }
        }

    private fun onFriends(friends: List<Friend>) {
        rawFriends = friends
        friendNames = friends.associate { it.profile.uid to it.profile.displayName }
        _state.update { it.copy(friendsLoaded = true) }
        rebuildFriends()
        rebuildRoles()
    }

    /**
     * A aba Amigos apareceu ou saiu da tela. Os amigos (2 consultas mais 2 leituras por amigo) só são carregados e
     * observados depois que a aba é aberta; ao reaparecer, relê respeitando o intervalo mínimo.
     */
    fun showTab(visible: Boolean) {
        tabVisible = visible
        if (!visible || session == null) return
        if (friendsJob == null) startFriendsIfNeeded() else refreshFriends()
    }

    private fun startFriendsIfNeeded() {
        val s = session ?: return
        if (!tabVisible || friendsJob != null) return
        friendsJob = scope.launch {
            observe("amigos", { s.store.observeFriendUids(s.uid) }) { uids ->
                if (uids != loadedFriendUids) loadFriends(s)
            }
        }
    }

    private suspend fun loadFriends(s: SocialSession) {
        val list = s.store.friends(s.uid)
        lastFriendsLoadAtMs = clock()
        loadedFriendUids = list.map { it.profile.uid }.toSet()
        onFriends(list)
        loadSent(s) // convite meu que o outro aceitou deixa de ser "enviado"
    }

    /** Relê km e perfis dos amigos (a atividade deles muda sem que a lista de amizades mude); no mínimo 60 s entre leituras. */
    private fun refreshFriends(force: Boolean = false) {
        val s = session ?: return
        if (!tabVisible || friendsJob == null) return
        val since = clock() - lastFriendsLoadAtMs
        if (!force && since in 0 until FRIENDS_MIN_REFRESH_MS) return
        scope.launch {
            try {
                loadFriends(s)
                markFailing(FRIENDS_RELOAD, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                markFailing(FRIENDS_RELOAD, true)
            }
        }
    }

    /**
     * Confere a escolha da busca com a nuvem (a nuvem manda: `perfisPublicos.searchable`) e só então decide perguntar.
     * Sem rede não pergunta (a resposta pode já existir em outro aparelho): tenta de novo em [refresh]/[onForeground].
     */
    private suspend fun resolveSearch(s: SocialSession) {
        try {
            s.publisher.reconcileSearch()
            searchResolved = true
            _state.update {
                it.copy(
                    searchPromptNeeded = SearchPrompt.shouldAsk(backend.searchPrefs.asked(), signedIn = true),
                    searchVisible = backend.searchPrefs.appearsInSearch(),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // tenta de novo depois
        }
    }

    private fun rebuildFriends() = _state.update {
        it.copy(
            friends = friendRows(
                friends = rawFriends,
                nowMs = clock(),
                zone = zone(),
                grantedPermissions = _grantedPermissions.value,
                activeFriendsOnRoad = _activeFriendsOnRoad.value,
                receivedPermissions = receivedPermissions,
                lastSeenMs = lastSeenByFriend,
            )
        )
    }

    /** Volta do app para a frente: recalcula a semana na tela (ela pode ter virado) e publica respeitando o intervalo. */
    fun onForeground() {
        backend.setAppForeground(true)
        if (session == null) return
        session?.let { onReceivedPermissions(it, receivedPermissions) } // refaz escutas paradas por PERMISSION_DENIED
        recalcWeek()
        backend.publishSoon()
        val s = session ?: return
        refreshFriends()
        scope.launch { loadSent(s) }
        if (!searchResolved) scope.launch { resolveSearch(s) }
    }

    /** O app saiu da frente (ON_STOP): a localização sem Pod para e o "visto por último" é gravado. */
    fun onBackground() = backend.setAppForeground(false)

    /** Refaz as listas com o relógio de agora: a semana (ou a validade de um rolê) pode ter virado com a tela aberta. */
    fun recalcWeek() {
        if (session == null) return
        rebuildFriends()
        rebuildRoles()
    }

    /** O criador encerra os rolês vencidos ao carregar (o TTL do Firestore não apaga os membros). Falha em silêncio. */
    private suspend fun closeExpiredRoles(s: SocialSession) {
        try {
            s.engine.closeExpiredRoles()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // tenta de novo no próximo carregamento
        }
    }

    private suspend fun onInvites(s: SocialSession, emitted: List<Invite>) {
        val emittedUids = emitted.map { it.fromUid }.toSet()
        if (emittedUids == lastInviteUids) return // mesmo conjunto de remetentes: nada novo para ler
        val visible = s.engine.visibleInvites() // também recusa os de bloqueados
        val uids = visible.map { it.fromUid }
        resolveNames(s, uids)
        _state.update { it.copy(invitesReceived = inviteRows(uids, nameMap())) }
        lastInviteUids = emittedUids
    }

    /**
     * Meu estado em cada rolê. Quem já aceitou não volta a ser convidado, então só leio o estado de quem ainda não
     * está no mapa como aceito. Falha ao ler um rolê (sem rede, permissão) não derruba os outros: fica o último
     * estado conhecido.
     */
    private suspend fun onRoles(s: SocialSession, roles: List<Role>) {
        val states = HashMap<String, MemberState?>()
        for (r in roles) {
            val known = roleStates[r.id]
            states[r.id] = if (known == MemberState.ACCEPTED) {
                known
            } else {
                try {
                    s.store.member(r.id, s.uid)?.state
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    known
                }
            }
        }
        roleStates = states
        rawRoles = roles
        _state.update { it.copy(rolesLoaded = true) }
        rebuildRoles()
    }

    private fun rebuildRoles() {
        val me = session?.uid ?: return
        _state.update { it.copy(roles = roleRows(rawRoles, me, roleStates, { uid -> friendNames[uid] }, clock())) }
        rebuildDetail()
    }

    private fun rebuildDetail() {
        val id = detailRoleId ?: return
        val me = session?.uid ?: return
        val members = rawMembers
        val row = _state.value.roles.firstOrNull { it.id == id }
        _detail.value = if (members == null || row == null) null else roleDetailUi(row, members, me)
        _roleMembers.value = if (row == null) null else members
    }

    /**
     * Abre o rolê [id]: observa os participantes e, se sou o criador, renova a validade (agora + 7 dias).
     * Só vale para rolê que já aceitei (as regras só deixam listar os membros a quem aceitou).
     */
    fun openRole(id: String) {
        val s = session ?: return
        detailJob?.cancel()
        detailRoleId = id
        rawMembers = null
        _detail.value = null
        _roleMembers.value = null
        detailJob = scope.launch {
            val role = rawRoles.firstOrNull { it.id == id }
            if (role?.creatorUid == s.uid && role.expiresAtMs - clock() < RENEW_BELOW_MS) {
                try {
                    s.engine.renewRole(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // sem rede: abre mesmo assim
                }
            }
            observe(DETAIL_OBSERVER, { s.store.observeMembers(id) }) {
                rawMembers = it
                rebuildDetail()
            }
        }
    }

    fun closeRoleDetail() {
        detailJob?.cancel()
        detailJob = null
        detailRoleId = null
        rawMembers = null
        _detail.value = null
        _roleMembers.value = null
        if (failing.remove(DETAIL_OBSERVER)) syncOffline()
    }

    /** O criador tira [uid] do rolê. */
    fun removeParticipant(roleId: String, uid: String) = act { s ->
        val role = rawRoles.firstOrNull { it.id == roleId }
        if (role == null || role.creatorUid != s.uid) return@act SocialResult.Refused(Refusal.NOT_CREATOR)
        s.store.leaveRole(roleId, uid)
        null
    }

    private fun nameMap(): Map<String, String> = names + friendNames

    /** Nomes que ainda não conheço, pela entrada de busca (quem não aparece na busca fica sem nome). */
    private suspend fun resolveNames(s: SocialSession, uids: List<String>) {
        for (uid in uids) {
            if (uid in friendNames || uid in names || uid in noName) continue
            try {
                val hit = s.store.searchEntry(uid)
                if (hit != null) names[uid] = hit.displayName else noName += uid
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // sem nome: a linha mostra "Alguém"
            }
        }
    }

    /** Convites enviados (leitura pontual: o store não os observa). Falha em silêncio e mantém a lista atual. */
    private suspend fun loadSent(s: SocialSession) {
        try {
            val uids = s.store.invitesSent(s.uid).map { it.toUid }
            resolveNames(s, uids)
            _state.update { it.copy(invitesSent = inviteRows(uids, nameMap())) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // mantém o que já havia
        }
    }

    // ------------------------------------------------------------------ ações

    /** Tenta de novo o que falhou: acorda os observadores parados e recarrega os enviados. */
    fun refresh() {
        val s = session ?: return
        actionFailed = false
        syncOffline()
        refreshTick.update { it + 1 }
        refreshFriends(force = true)
        scope.launch { loadSent(s) }
        if (!searchResolved) scope.launch { resolveSearch(s) }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    /** Busca por nome: espera 300 ms sem digitar, mínimo de 3 letras (menos que isso limpa os resultados na hora). */
    fun search(text: String) {
        val s = session ?: return
        searchJob?.cancel()
        if (SearchKey.normalize(text).length < SocialEngine.MIN_SEARCH_CHARS) {
            _state.update { it.copy(searchResults = emptyList(), searching = false) }
            return
        }
        searchJob = scope.launch {
            delay(searchDebounceMs)
            _state.update { it.copy(searching = true) }
            try {
                val hits = s.engine.search(text, friendNames)
                actionFailed = false
                _state.update { it.copy(searchResults = hits, searching = false) }
                syncOffline()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failAction()
                _state.update { it.copy(searching = false) }
            }
        }
    }

    fun invite(uid: String) = act { s ->
        s.engine.invite(uid).also { if (it == SocialResult.Ok) _state.update { u -> u.copy(searchResults = u.searchResults.filter { h -> h.uid != uid }) } }
    }

    /**
     * Convite vindo do "Quero ser amigo" do Rolê por perto: as duas pessoas marcaram. Chamado pelo [NearbyViewModel]
     * (sem o `busy` da tela Amigos, que é de toques). Quem já é amigo, está bloqueado, sou eu ou passou do limite
     * de amigos não gera convite ([ConviteDeEncontro.IGNORADO], o servidor pode parar de reenviar); falha de
     * rede ou sem conta devolve [ConviteDeEncontro.FALHOU] (o servidor reentrega na próxima conexão).
     */
    suspend fun conviteDeEncontro(uid: String): ConviteDeEncontro {
        val s = session ?: return ConviteDeEncontro.FALHOU
        return try {
            val jaMeConvidou = s.store.invitesReceived(s.uid).any { it.fromUid == uid }
            when (val r = s.engine.invite(uid)) {
                SocialResult.Ok -> {
                    actionFailed = false
                    syncOffline()
                    loadSent(s)
                    if (jaMeConvidou) ConviteDeEncontro.AMIGOS_AGORA else ConviteDeEncontro.ENVIADO
                }
                is SocialResult.Refused -> when (r.reason) {
                    Refusal.ALREADY_FRIENDS, Refusal.BLOCKED_BY_ME, Refusal.SELF, Refusal.FRIEND_LIMIT -> ConviteDeEncontro.IGNORADO
                    else -> ConviteDeEncontro.FALHOU
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ConviteDeEncontro.FALHOU
        }
    }

    fun acceptInvite(from: String) = act { it.engine.acceptInvite(from) }

    fun declineInvite(from: String) = act { s ->
        s.engine.declineInvite(from)
        null
    }

    fun cancelInvite(to: String) = act { s ->
        s.store.cancelInvite(s.uid, to)
        null
    }

    fun unfriend(uid: String) = act { s ->
        s.store.unfriend(s.uid, uid)
        null
    }

    fun block(uid: String) = act { s ->
        s.engine.block(uid).also {
            if (it == SocialResult.Ok) _state.update { u -> u.copy(searchResults = u.searchResults.filter { h -> h.uid != uid }) }
        }
    }

    fun toggleLocationSharing(friendUid: String) = act { s ->
        val granted = friendUid in _grantedPermissions.value
        if (granted) {
            s.store.revokeLocationPermission(friendUid)
            _grantedPermissions.update { it - friendUid }
        } else {
            s.store.grantLocationPermission(friendUid)
            _grantedPermissions.update { it + friendUid }
        }
        rebuildFriends()
        null
    }

    fun focusFriendOnMap(lat: Double, lng: Double) {
        _focusFriendOnMapEvent.tryEmit(lat to lng)
    }

    /** Cria o rolê com [friendUids]; [myFigures] são meu orçamento e custo por km iniciais. */
    fun createRole(name: String, friendUids: List<String>, myFigures: Member, onCreated: () -> Unit = {}) = act(onCreated) { s ->
        s.engine.createRole(name, friendUids, myFigures).also { if (it == SocialResult.Ok) backend.publishSoon(force = true) }
    }

    /** Aceita o convite do rolê e já publica meu custo por km nele. */
    fun acceptRole(id: String) = act { s ->
        s.engine.acceptRole(id).also {
            if (it == SocialResult.Ok) {
                // Só o documento do membro mudou (o ouvinte de rolês não dispara): marca aqui para a linha deixar de ser pendente.
                roleStates = roleStates + (id to MemberState.ACCEPTED)
                rebuildRoles()
                backend.publishSoon(force = true)
            }
        }
    }

    fun leaveRole(id: String, onDone: () -> Unit = {}) = act(onDone, alsoOnNull = true) { s ->
        s.engine.leaveRole(id)
        null
    }

    fun closeRole(id: String, onDone: () -> Unit = {}) = act(onDone) { it.engine.closeRole(id) }

    /** Define meu orçamento no rolê, mantendo o custo por km que já estava publicado. Valor negativo ou inválido é recusado. */
    fun setBudget(roleId: String, budget: Double?) {
        if (budget != null && (!budget.isFinite() || budget < 0.0)) {
            _state.update { it.copy(message = INVALID_BUDGET_MESSAGE) }
            return
        }
        act { s ->
            val role = rawRoles.firstOrNull { it.id == roleId }
            if (role != null && role.expiresAtMs <= clock()) return@act SocialResult.Refused(Refusal.ROLE_EXPIRED)
            val me = s.store.member(roleId, s.uid)
            if (me == null || me.state != MemberState.ACCEPTED) {
                _state.update { it.copy(message = BUDGET_NOT_ACCEPTED_MESSAGE) }
            } else {
                s.store.setMemberBudget(roleId, s.uid, budget)
            }
            null
        }
    }

    /** Resposta da pergunta única da busca: guarda a escolha e publica já (sem esperar o intervalo mínimo). */
    fun answerSearchPrompt(searchable: Boolean) {
        backend.searchPrefs.set(searchable)
        session?.publisher?.localChoiceWins() // a resposta de agora vale mais que a conferida na abertura
        searchResolved = true
        _state.update { it.copy(searchPromptNeeded = false, searchVisible = backend.searchPrefs.appearsInSearch()) }
        backend.publishSoon(force = true)
    }

    /**
     * Roda uma ação do social: uma por vez (toques repetidos são ignorados), com [SocialUi.busy]. Recusa das regras
     * vira mensagem; qualquer outra falha vira offline + mensagem. Depois do sucesso recarrega os convites enviados.
     */
    private fun act(
        onSuccess: (() -> Unit)? = null,
        alsoOnNull: Boolean = false,
        block: suspend (SocialSession) -> SocialResult?,
    ) {
        val s = session ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        scope.launch {
            try {
                val result = block(s)
                actionFailed = false
                if (result is SocialResult.Refused) _state.update { it.copy(message = refusalMessage(result.reason)) }
                if (result == SocialResult.Ok || (alsoOnNull && result == null)) onSuccess?.invoke()
                syncOffline()
                loadSent(s)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failAction()
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private fun failAction() {
        actionFailed = true
        _state.update { it.copy(offline = true, message = ACTION_FAILED_MESSAGE) }
    }
}

private const val DETAIL_OBSERVER = "membros"
private const val FRIENDS_RELOAD = "amigos-km"

/** Mínimo entre duas leituras dos amigos disparadas por abrir a aba ou voltar para o app. */
private const val FRIENDS_MIN_REFRESH_MS = 60_000L

/** O criador só renova o rolê quando falta menos que isto (evita gravar a cada abertura). */
private const val RENEW_BELOW_MS = 3L * 24 * 3600 * 1000

/** Uso: `viewModel<SocialViewModel>(factory = socialViewModelFactory(app.account.social))`. */
fun socialViewModelFactory(backend: SocialBackend): ViewModelProvider.Factory = viewModelFactory {
    initializer { SocialViewModel(backend) }
}
