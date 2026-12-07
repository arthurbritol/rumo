package app.hunter.app.nearby

import app.hunter.model.TrackPoint
import app.hunter.nearby.ClientMessage
import app.hunter.nearby.Distancia
import app.hunter.nearby.Parada
import app.hunter.nearby.Preferencia
import app.hunter.nearby.MotivoFim
import app.hunter.nearby.Participante
import app.hunter.nearby.Ponto
import app.hunter.nearby.ServerMessage
import app.hunter.nearby.Ritmo
import app.hunter.nearby.Veiculo
import app.hunter.nearby.Vizinho
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyBonecosViewModelTest {
    private val pref = Preferencia(Ritmo.MODERADO, Distancia.ATE50, Parada.CAFE, 5)
    private val centro = TrackPoint(timeMs = 0, latitude = -20.5, longitude = -40.5) // meio do quadrado -21:-41
    private val quina = TrackPoint(timeMs = 0, latitude = -20.999, longitude = -40.999) // dentro de -21:-41, toca 4

    private fun rapido(p: TrackPoint) = p.copy(speedMps = 15f) // 54 km/h

    private fun boneco(sessao: String, veiculo: Veiculo = Veiculo.MOTO, procurando: Boolean = false) =
        Vizinho(sessao, -20.5, -40.5, null, null, false, veiculo, procurando)

    private class Rig(
        val link: FakeLink,
        val leitor: FakeLink,
        val positions: MutableSharedFlow<TrackPoint>,
        val prefs: VisibilidadePrefs,
        val vm: NearbyViewModel,
    )

    /**
     * Servidor antigo (sem bonecos) por cima de um [FakeLink]: responde a cada mensagem com o erro de [resposta]
     * (no máximo [limite] respostas, para um vai e vem sem fim não travar o teste).
     */
    private class ServidorAntigo(val base: FakeLink, val resposta: (ClientMessage) -> String?, val limite: Int = 200) : NearbyLink by base {
        var respostas = 0
        override fun send(msg: ClientMessage, cell: String?) {
            base.send(msg, cell)
            val codigo = resposta(msg) ?: return
            if (cell == null || respostas >= limite) return
            respostas++
            base.eventFlow.tryEmit(NearbyEvent(cell, ServerMessage.Erro(codigo)))
        }
    }

    private fun TestScope.rig(
        aceitou: Boolean = true,
        invisivel: Boolean = false,
        signedIn: () -> Boolean = { true },
        envolver: (FakeLink) -> NearbyLink = { it },
    ): Rig {
        val link = FakeLink()
        val leitor = FakeLink()
        val positions = MutableSharedFlow<TrackPoint>(extraBufferCapacity = 8)
        val prefs = VisibilidadePrefs.emMemoria().also {
            if (aceitou) it.aceitar()
            it.definirInvisivel(invisivel)
        }
        val vm = NearbyViewModel(
            link = envolver(link),
            leitor = leitor,
            visibilidade = prefs,
            signedIn = signedIn,
            positions = { positions },
            clock = { testScheduler.currentTime },
            dispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        return Rig(link, leitor, positions, prefs, vm)
    }

    private fun Rig.abrirCentro() {
        vm.iniciarBonecos()
        positions.tryEmit(centro)
        link.openedFlow.tryEmit("-21:-41")
        leitor.openedFlow.tryEmit("-21:-41")
    }

    private fun FakeLink.posicoes(cell: String?) = sent.filter { it.first is ClientMessage.Posicao && it.second == cell }

    @Test
    fun `visivelAgora so com aceite, sem invisivel e com posicao`() = runTest {
        val semAceite = rig(aceitou = false)
        semAceite.vm.iniciarBonecos()
        semAceite.positions.tryEmit(centro)
        assertFalse(semAceite.vm.visivelAgora.value)
        assertTrue(semAceite.link.connects.isEmpty())
        assertTrue(semAceite.leitor.connects.isEmpty())

        val invisivel = rig(invisivel = true)
        invisivel.vm.iniciarBonecos()
        invisivel.positions.tryEmit(centro)
        invisivel.link.openedFlow.tryEmit("-21:-41")
        assertFalse(invisivel.vm.visivelAgora.value)
        assertEquals(1, invisivel.link.connects.size) // invisível continua vendo os outros
        assertTrue(invisivel.link.sent.none { it.first == ClientMessage.Visivel(true) })
        assertTrue(ClientMessage.Visivel(false) to "-21:-41" in invisivel.link.sent)

        val ok = rig()
        ok.vm.iniciarBonecos()
        assertFalse(ok.vm.visivelAgora.value) // ainda sem posição
        assertTrue(ok.link.connects.isEmpty())
        ok.positions.tryEmit(centro)
        assertTrue(ok.vm.visivelAgora.value)
    }

    @Test
    fun `sem conta nao conecta`() = runTest {
        val r = rig(signedIn = { false })
        r.vm.iniciarBonecos()
        r.positions.tryEmit(centro)
        assertFalse(r.vm.visivelAgora.value)
        assertTrue(r.link.connects.isEmpty())
    }

    @Test
    fun `visivel publica no quadrado onde esta e le o tipo oposto`() = runTest {
        val r = rig()
        r.abrirCentro()
        assertEquals(listOf(setOf("-21:-41")), r.link.connects)
        assertEquals(listOf(setOf("-21:-41")), r.leitor.connects)
        assertEquals(ClientMessage.Visivel(true) to "-21:-41", r.link.sent[0])
        assertIs<ClientMessage.Posicao>(r.link.sent[1].first)
        assertEquals("-21:-41", r.link.sent[1].second)
        assertEquals(1, r.leitor.posicoes("-21:-41").size)
        assertTrue(r.link.sent.none { it.first is ClientMessage.Procurar }) // não procura rolê
    }

    @Test
    fun `perto da esquina publica num quadrado e so le dos outros`() = runTest {
        val r = rig()
        r.vm.iniciarBonecos()
        r.positions.tryEmit(quina)
        assertEquals(4, r.link.connects.single().size)
        assertEquals(4, r.leitor.connects.single().size)
        r.link.openedFlow.tryEmit("-21:-41")
        r.link.openedFlow.tryEmit("-22:-42")
        assertTrue(ClientMessage.Visivel(true) to "-21:-41" in r.link.sent)
        assertTrue(ClientMessage.Visivel(false) to "-22:-42" in r.link.sent) // só olha
    }

    @Test
    fun `posicao a cada 15 s andando e 30 s devagar, leitor a cada 60 s`() = runTest {
        val r = rig()
        r.vm.iniciarBonecos()
        r.positions.tryEmit(rapido(centro))
        r.link.openedFlow.tryEmit("-21:-41")
        r.leitor.openedFlow.tryEmit("-21:-41")
        assertEquals(1, r.link.posicoes("-21:-41").size)
        advanceTimeBy(14_000)
        r.positions.tryEmit(rapido(centro))
        assertEquals(1, r.link.posicoes("-21:-41").size)
        advanceTimeBy(1_000)
        r.positions.tryEmit(rapido(centro))
        assertEquals(2, r.link.posicoes("-21:-41").size)
        // Devagar: 30 s.
        advanceTimeBy(15_000)
        r.positions.tryEmit(centro)
        assertEquals(2, r.link.posicoes("-21:-41").size)
        advanceTimeBy(15_000)
        r.positions.tryEmit(centro)
        assertEquals(3, r.link.posicoes("-21:-41").size)
        // Leitor: só a da abertura até completar 60 s.
        assertEquals(1, r.leitor.posicoes("-21:-41").size + r.leitor.posicoes(null).size)
        advanceTimeBy(15_000)
        r.positions.tryEmit(centro)
        assertEquals(2, r.leitor.posicoes("-21:-41").size + r.leitor.posicoes(null).size)
    }

    @Test
    fun `bonecos juntam as listas das conexoes sem repetir`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco("a"), boneco("b", procurando = true)))))
        r.leitor.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco("c", Veiculo.CARRO)))))
        assertEquals(setOf("a", "b", "c"), r.vm.bonecos.value.map { it.sessao }.toSet())
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco("b", procurando = true)))))
        assertEquals(setOf("b", "c"), r.vm.bonecos.value.map { it.sessao }.toSet())
    }

    @Test
    fun `alternar invisivel manda visivel false, para de publicar e continua vendo`() = runTest {
        val r = rig()
        r.vm.iniciarBonecos()
        r.positions.tryEmit(rapido(centro))
        r.link.openedFlow.tryEmit("-21:-41")
        r.leitor.openedFlow.tryEmit("-21:-41")
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco("a")))))
        advanceTimeBy(3_000)
        r.vm.alternarInvisivel()
        assertTrue(r.prefs.invisivel)
        assertTrue(r.vm.invisivel.value)
        assertFalse(r.vm.visivelAgora.value)
        assertEquals(ClientMessage.Visivel(false) to "-21:-41", r.link.sent.last { it.first is ClientMessage.Visivel })
        assertEquals(0, r.link.disconnects)
        assertEquals(0, r.leitor.disconnects)
        assertEquals(listOf("a"), r.vm.bonecos.value.map { it.sessao }) // continua vendo os outros
        // Não publica mais (15 s andando passariam): nenhuma posição antes do ritmo de leitura.
        val posicoesAntes = r.link.posicoes("-21:-41").size
        advanceTimeBy(20_000)
        r.positions.tryEmit(rapido(centro))
        assertEquals(posicoesAntes, r.link.posicoes("-21:-41").size)
        // A posição de leitura (só para o filtro de distância) continua, a cada 60 s.
        advanceTimeBy(40_000)
        r.positions.tryEmit(rapido(centro))
        assertEquals(posicoesAntes + 1, r.link.posicoes("-21:-41").size)
        assertTrue(r.leitor.posicoes(null).isNotEmpty())

        advanceTimeBy(3_000)
        r.vm.alternarInvisivel()
        assertFalse(r.prefs.invisivel)
        assertTrue(r.vm.visivelAgora.value)
        assertEquals(ClientMessage.Visivel(true) to "-21:-41", r.link.sent.last { it.first is ClientMessage.Visivel })
        assertEquals(1, r.link.connects.size) // as mesmas conexões
    }

    @Test
    fun `ficar invisivel com os bonecos na tela desliga o rolê sem desconectar`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.vm.ligar(pref)
        r.vm.alternarInvisivel()
        assertEquals(NearbyUiState.Desligado(), r.vm.estado.value)
        assertEquals(0, r.link.disconnects)
        assertEquals(ClientMessage.Parar, r.link.sent.last { it.first == ClientMessage.Parar }.first)
    }

    @Test
    fun `invisivel em encontro continua no encontro ate ele acabar`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.vm.ligar(pref)
        r.vm.proporPonto(-20.6, -40.5, 2)
        val id = "0123456789abcdef"
        val enc = ServerMessage.Encontro(
            id, Ponto(-20.6, -40.5), 0, "eu1",
            listOf(
                Participante("eu1", null, null, false, null, null, false),
                Participante("outro1", null, null, false, null, null, false),
            ),
        )
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", enc))
        assertIs<EncontroUiState.Ativo>(r.vm.encontro.value)
        r.vm.alternarInvisivel()
        assertIs<EncontroUiState.Ativo>(r.vm.encontro.value) // continua no encontro
        // A tela do rolê deixa de dizer "Procurando" com a lista parada: mostra o encontro com o invisível.
        assertEquals(NearbyUiState.Procurando(emptyList(), encontroInvisivel = true), r.vm.estado.value)
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco("z")))))
        assertEquals(NearbyUiState.Procurando(emptyList(), encontroInvisivel = true), r.vm.estado.value)
        assertTrue(r.link.sent.none { it.first == ClientMessage.Cancelar })
        assertTrue(r.vm.estado.value !is NearbyUiState.Desligado)
        assertEquals(0, r.link.disconnects)
        // Nada de `procurar` de novo enquanto invisível (o servidor recusaria).
        val procuras = r.link.sent.count { it.first is ClientMessage.Procurar }
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("nao_procurando")))
        assertEquals(procuras, r.link.sent.count { it.first is ClientMessage.Procurar })
        // O encontro acaba: aí a busca para (o cartão de fim continua).
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Fim(id, MotivoFim.CHEGARAM)))
        assertEquals(NearbyUiState.Desligado(), r.vm.estado.value)
        assertEquals(EncontroUiState.Encerrado(MotivoFim.CHEGARAM), r.vm.encontro.value)
        assertEquals(0, r.link.disconnects)
    }

    @Test
    fun `voltar a aparecer durante o encontro tira o aviso de invisivel`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.vm.ligar(pref)
        r.vm.proporPonto(-20.6, -40.5, 2)
        val enc = ServerMessage.Encontro(
            "0123456789abcdef", Ponto(-20.6, -40.5), 0, "eu1",
            listOf(
                Participante("eu1", null, null, false, null, null, false),
                Participante("outro1", null, null, false, null, null, false),
            ),
        )
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", enc))
        r.vm.alternarInvisivel()
        assertEquals(true, (r.vm.estado.value as NearbyUiState.Procurando).encontroInvisivel)
        r.vm.alternarInvisivel()
        assertEquals(false, (r.vm.estado.value as NearbyUiState.Procurando).encontroInvisivel)
    }

    @Test
    fun `mesma pessoa em dois quadrados aparece uma vez so`() = runTest {
        val r = rig()
        r.vm.iniciarBonecos()
        r.positions.tryEmit(quina)
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco("a")))))
        r.link.eventFlow.tryEmit(NearbyEvent("-22:-42", ServerMessage.Vizinhos(listOf(boneco("b", procurando = true)))))
        assertEquals(listOf("b"), r.vm.bonecos.value.map { it.sessao }) // fica a que procura
        // Duas pessoas no mesmo quadrado, no mesmo lugar: as duas aparecem.
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco("a"), boneco("c")))))
        assertEquals(2, r.vm.bonecos.value.size)
        // Moto e carro no mesmo lugar não se juntam.
        r.leitor.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco("d", Veiculo.CARRO)))))
        assertEquals(3, r.vm.bonecos.value.size)
    }

    @Test
    fun `bloquear uma copia esconde o grupo todo`() = runTest {
        val r = rig()
        r.vm.iniciarBonecos()
        r.positions.tryEmit(quina)
        r.link.openedFlow.tryEmit("-21:-41")
        r.link.openedFlow.tryEmit("-22:-42")
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco("a")))))
        r.link.eventFlow.tryEmit(NearbyEvent("-22:-42", ServerMessage.Vizinhos(listOf(boneco("b")))))
        assertEquals(1, r.vm.bonecos.value.size)
        r.vm.bloquear("b")
        assertTrue(r.vm.bonecos.value.isEmpty())
    }

    @Test
    fun `cheio nao conta como visivel`() = runTest {
        val r = rig()
        r.abrirCentro()
        assertTrue(r.vm.visivelAgora.value)
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("cheio")))
        assertFalse(r.vm.visivelAgora.value)
    }

    @Test
    fun `espera de uma proposta nao e tomada pelos bonecos`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.vm.ligar(pref)
        r.vm.proporPonto(-20.6, -40.5, 2)
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("espera", restanteMs = 5_000)))
        assertEquals(EncontroUiState.Nenhum, r.vm.encontro.value) // a proposta recebeu o erro
        assertTrue(r.vm.aviso.value != null)
    }

    @Test
    fun `indisponivel logo depois de bloquear nao pausa os bonecos`() = runTest {
        val r = rig()
        r.abrirCentro()
        val sessao = "0123456789abcdef"
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco(sessao)))))
        r.vm.bloquear(sessao)
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Ok("bloqueio")))
        advanceTimeBy(5_000)
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("indisponivel")))
        assertTrue(r.vm.visivelAgora.value)
        assertEquals(0, r.link.disconnects)
    }

    @Test
    fun `pausa continua valendo depois de sair e voltar ao mapa`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("indisponivel")))
        r.vm.pararBonecos()
        advanceTimeBy(60_000)
        r.vm.iniciarBonecos() // ainda na pausa: nada conecta
        r.positions.tryEmit(centro)
        assertEquals(1, r.link.connects.size)
        advanceTimeBy(10 * 60_000L)
        r.positions.tryEmit(centro)
        assertTrue(r.vm.visivelAgora.value)
        assertEquals(2, r.link.connects.size)
    }

    private fun TestScope.encontroNaQuina(r: Rig): String {
        r.vm.iniciarBonecos()
        r.positions.tryEmit(quina)
        for (c in listOf("-21:-41", "-22:-42", "-21:-42", "-22:-41")) r.link.openedFlow.tryEmit(c)
        r.vm.ligar(pref)
        r.vm.proporPonto(-20.999, -40.999, 2)
        val id = "0123456789abcdef"
        r.link.eventFlow.tryEmit(
            NearbyEvent(
                "-21:-41",
                ServerMessage.Encontro(
                    id, Ponto(-20.999, -40.999), 0, "eu1",
                    listOf(
                        Participante("eu1", null, null, false, null, null, false),
                        Participante("outro1", null, null, false, null, null, false),
                    ),
                ),
            ),
        )
        return id
    }

    @Test
    fun `voltar a visivel no encontro mantem a busca depois que ele acaba`() = runTest {
        val r = rig()
        val id = encontroNaQuina(r)
        advanceTimeBy(3_000)
        r.vm.alternarInvisivel()
        advanceTimeBy(3_000)
        val desde = r.link.sent.size
        r.vm.alternarInvisivel()
        val depois = r.link.sent.drop(desde)
        // Todas as células abertas voltam: visivel:true e procurar.
        for (c in listOf("-21:-41", "-22:-42", "-21:-42", "-22:-41")) {
            assertTrue(ClientMessage.Visivel(true) to c in depois, "visivel em $c")
        }
        assertTrue(depois.any { it.first is ClientMessage.Procurar })
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Fim(id, MotivoFim.CHEGARAM)))
        assertTrue(r.vm.estado.value !is NearbyUiState.Desligado) // a busca continua
        assertEquals(pref, r.vm.preferencia.value)
    }

    @Test
    fun `ficar invisivel procurando sem encontro manda visivel false uma vez so`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.vm.ligar(pref)
        val desde = r.link.sent.size
        r.vm.alternarInvisivel()
        assertEquals(1, r.link.sent.drop(desde).count { it == (ClientMessage.Visivel(false) to "-21:-41") })
    }

    @Test
    fun `espera em resposta a visivel false e reenviada ate 3 vezes`() = runTest {
        val r = rig()
        r.abrirCentro()
        advanceTimeBy(5_000)
        r.vm.alternarInvisivel()
        fun falsos() = r.link.sent.count { it == (ClientMessage.Visivel(false) to "-21:-41") }
        assertEquals(1, falsos())
        repeat(3) { i ->
            r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("espera", restanteMs = 1_500)))
            advanceTimeBy(2_000)
            assertEquals(2 + i, falsos())
        }
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("espera", restanteMs = 1_500)))
        advanceTimeBy(2_000)
        assertEquals(4, falsos()) // limite de 3 tentativas
        assertFalse(r.vm.visivelAgora.value)
    }

    @Test
    fun `procurar rolê com invisivel e bloqueado`() = runTest {
        val r = rig(invisivel = true)
        r.vm.ligar(pref)
        assertEquals(NearbyUiState.Desligado("Ligue a visibilidade para procurar rolê"), r.vm.estado.value)
        r.positions.tryEmit(centro)
        assertTrue(r.link.connects.isEmpty())
    }

    @Test
    fun `ficar invisivel procurando rolê desliga o rolê`() = runTest {
        val r = rig()
        r.vm.ligar(pref)
        r.positions.tryEmit(centro)
        r.vm.alternarInvisivel()
        assertEquals(NearbyUiState.Desligado(), r.vm.estado.value)
        assertTrue(r.link.disconnects >= 1)
    }

    @Test
    fun `indisponivel para de publicar sem travar`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("indisponivel")))
        assertFalse(r.vm.visivelAgora.value)
        assertTrue(r.link.disconnects >= 1)
        assertTrue(r.leitor.disconnects >= 1)
        val enviadas = r.link.sent.size
        advanceTimeBy(60_000)
        r.positions.tryEmit(centro)
        assertEquals(enviadas, r.link.sent.size)
        assertNull(r.vm.aviso.value) // nada de aviso do rolê
        // Depois da pausa, tenta de novo.
        advanceTimeBy(10 * 60_000L)
        r.positions.tryEmit(centro)
        assertTrue(r.vm.visivelAgora.value)
    }

    @Test
    fun `indisponivel do leitor tambem pausa`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.leitor.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("indisponivel")))
        assertFalse(r.vm.visivelAgora.value)
        assertTrue(r.leitor.disconnects >= 1)
    }

    @Test
    fun `cheio vira so leitura e tenta de novo depois`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("cheio")))
        assertEquals(ClientMessage.Visivel(false) to "-21:-41", r.link.sent.last { it.first is ClientMessage.Visivel })
        assertEquals(NEARBY_AVISO_CHEIO, r.vm.avisoBonecos.value)
        advanceTimeBy(61_000)
        r.positions.tryEmit(centro)
        assertEquals(ClientMessage.Visivel(true) to "-21:-41", r.link.sent.last { it.first is ClientMessage.Visivel })
    }

    @Test
    fun `espera ao ligar o visivel tenta de novo`() = runTest {
        val r = rig()
        r.abrirCentro()
        val antes = r.link.sent.count { it.first == ClientMessage.Visivel(true) }
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("espera", restanteMs = 1_500)))
        assertNull(r.vm.aviso.value)
        advanceTimeBy(2_000)
        assertEquals(antes + 1, r.link.sent.count { it.first == ClientMessage.Visivel(true) })
    }

    @Test
    fun `parar os bonecos desconecta tudo`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.vm.pararBonecos()
        assertFalse(r.vm.visivelAgora.value)
        assertTrue(r.link.disconnects >= 1)
        assertTrue(r.leitor.disconnects >= 1)
        val enviadas = r.link.sent.size
        r.positions.tryEmit(centro)
        assertEquals(enviadas, r.link.sent.size)
    }

    @Test
    fun `procurar rolê visivel liga o visivel antes e desligar o rolê mantem o boneco`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.vm.ligar(pref)
        val iProcurar = r.link.sent.indexOfFirst { it.first is ClientMessage.Procurar }
        assertTrue(iProcurar >= 0)
        val desconexoes = r.link.disconnects
        r.vm.desligar()
        assertEquals(ClientMessage.Parar, r.link.sent.last { it.first == ClientMessage.Parar }.first)
        assertEquals(desconexoes, r.link.disconnects) // o boneco continua
        assertTrue(r.vm.visivelAgora.value)
    }

    @Test
    fun `nao_procurando refaz o visivel no quadrado`() = runTest {
        val r = rig()
        r.abrirCentro()
        val antes = r.link.sent.count { it.first == ClientMessage.Visivel(true) }
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("nao_procurando")))
        assertEquals(antes + 1, r.link.sent.count { it.first == ClientMessage.Visivel(true) })
    }

    @Test
    fun `servidor antigo que responde nao_procurando a toda posicao nao vira vai e vem`() = runTest {
        var antigo: ServidorAntigo? = null
        val r = rig(envolver = { base ->
            ServidorAntigo(base, { m -> if (m is ClientMessage.Posicao) "nao_procurando" else null }).also { antigo = it }
        })
        r.abrirCentro()
        // Reenvio na hora só uma vez; a resposta ao reenvio (no mesmo instante) não reenvia de novo.
        assertEquals(2, r.link.sent.count { it.first == ClientMessage.Visivel(true) })
        // Mais posições ao longo do tempo: no máximo 3 reenvios por quadrado até chegar uma lista.
        repeat(10) {
            advanceTimeBy(31_000)
            r.positions.tryEmit(centro)
        }
        assertEquals(1 + 3, r.link.sent.count { it.first == ClientMessage.Visivel(true) })
        assertTrue(antigo!!.respostas < 20)
        assertNull(r.vm.aviso.value)
        assertNull(r.vm.avisoBonecos.value)
        // Uma lista do quadrado zera a contagem.
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(emptyList())))
        advanceTimeBy(31_000)
        r.positions.tryEmit(centro)
        assertEquals(1 + 4, r.link.sent.count { it.first == ClientMessage.Visivel(true) })
    }

    @Test
    fun `servidor antigo que responde mensagem_invalida ao visivel pausa os bonecos sem aviso`() = runTest {
        val r = rig(envolver = { base ->
            ServidorAntigo(base, { m -> if (m is ClientMessage.Visivel) "mensagem_invalida" else null })
        })
        r.abrirCentro()
        assertFalse(r.vm.visivelAgora.value)
        assertTrue(r.link.disconnects >= 1)
        assertTrue(r.leitor.disconnects >= 1)
        assertNull(r.vm.aviso.value)
        assertEquals(1, r.link.sent.count { it.first is ClientMessage.Visivel })
        val enviadas = r.link.sent.size
        advanceTimeBy(60_000)
        r.positions.tryEmit(centro)
        assertEquals(enviadas, r.link.sent.size)
    }

    @Test
    fun `servidor antigo procurando rolê, mensagem_invalida do visivel nao mostra Algo deu errado e a busca segue`() = runTest {
        val r = rig(envolver = { base ->
            ServidorAntigo(base, { m -> if (m is ClientMessage.Visivel) "mensagem_invalida" else null })
        })
        r.vm.ligar(pref)
        r.abrirCentro()
        assertTrue(r.link.sent.any { it.first == ClientMessage.Visivel(true) })
        assertNull(r.vm.aviso.value)
        assertFalse(r.vm.visivelAgora.value)
        assertTrue(r.link.sent.any { it.first is ClientMessage.Procurar })
        // Fora da janela de um `visivel`, mensagem_invalida continua sem "Algo deu errado".
        advanceTimeBy(10_000)
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("mensagem_invalida")))
        assertNull(r.vm.aviso.value)
    }

    @Test
    fun `suspenso desliga os bonecos`() = runTest {
        val r = rig()
        r.abrirCentro()
        r.link.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Erro("suspenso")))
        assertFalse(r.vm.visivelAgora.value)
        assertTrue(r.link.disconnects >= 1)
    }

    @Test
    fun `bloquear um boneco do tipo oposto vai pelo leitor`() = runTest {
        val r = rig()
        r.abrirCentro()
        val sessao = "0123456789abcdef"
        r.leitor.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Vizinhos(listOf(boneco(sessao, Veiculo.CARRO)))))
        r.vm.bloquear(sessao)
        assertEquals(ClientMessage.Bloquear(sessao) to "-21:-41", r.leitor.sent.last())
        assertTrue(r.vm.bonecos.value.isEmpty()) // some na hora
        r.leitor.eventFlow.tryEmit(NearbyEvent("-21:-41", ServerMessage.Ok("bloqueio")))
        assertFalse(r.vm.enviando.value)
    }

    @Test
    fun `agora nao na explicacao deixa invisivel sem nunca aparecer e nao pergunta de novo`() = runTest {
        val r = rig(aceitou = false)
        r.vm.iniciarBonecos()
        r.vm.recusarVisibilidade()
        r.positions.tryEmit(centro) // o GPS só começa a ser lido depois da escolha
        r.link.openedFlow.tryEmit("-21:-41")
        assertTrue(r.vm.invisivel.value)
        assertTrue(r.vm.aceitouExplicacao.value)
        assertTrue(r.prefs.invisivel)
        assertTrue(r.prefs.aceitouExplicacao)
        assertFalse(r.vm.visivelAgora.value)
        assertTrue(r.link.sent.none { it.first == ClientMessage.Visivel(true) })
        // Invisível continua vendo os outros (como a chave do mapa).
        assertEquals(1, r.link.connects.size)
    }

    @Test
    fun `entendi na explicacao comeca a aparecer`() = runTest {
        val r = rig(aceitou = false)
        r.vm.iniciarBonecos()
        r.positions.tryEmit(centro)
        assertTrue(r.link.connects.isEmpty())
        r.vm.aceitarVisibilidade()
        r.positions.tryEmit(centro)
        r.link.openedFlow.tryEmit("-21:-41")
        assertTrue(r.vm.visivelAgora.value)
        assertEquals(ClientMessage.Visivel(true) to "-21:-41", r.link.sent.first())
    }
}
