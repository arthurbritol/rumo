package app.hunter.nearby

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Protocolo dos bonecos por perto: `visivel` e os campos `veiculo`/`procurando` da lista de vizinhos. */
class NearbyBonecosProtocolTest {

    @Test
    fun visivelProduzJsonExato() {
        assertEquals("""{"t":"visivel","v":true}""", ClientMessage.Visivel(true).toJson())
        assertEquals("""{"t":"visivel","v":false}""", ClientMessage.Visivel(false).toJson())
    }

    @Test
    fun parseVizinhosComVeiculoEProcurando() {
        val json = """{"t":"vizinhos","lista":[
            {"sessao":"a1","lat":-8.1,"lon":-34.9,"rumo":90,"veiculo":"carro","procurando":false,"combina":false},
            {"sessao":"b2","lat":-8.2,"lon":-34.8,"rumo":null,"veiculo":"moto","procurando":true,"combina":true,
             "ritmo":"animado","distancia":"ate50","parada":"cafe"}
        ]}"""
        val msg = parseServerMessage(json) as ServerMessage.Vizinhos
        assertEquals(2, msg.lista.size)
        val soVisivel = msg.lista[0]
        assertEquals(Veiculo.CARRO, soVisivel.veiculo)
        assertFalse(soVisivel.procurando)
        assertNull(soVisivel.preferencia) // só visível: sem os parâmetros de rolê
        val procura = msg.lista[1]
        assertEquals(Veiculo.MOTO, procura.veiculo)
        assertTrue(procura.procurando)
        assertTrue(procura.combina)
        assertEquals(PreferenciaVista(Ritmo.ANIMADO, Distancia.ATE50, Parada.CAFE), procura.preferencia)
    }

    @Test
    fun servidorAntigoSemOsCamposNovosNaoQuebra() {
        // Servidor de antes dos bonecos: só quem procura, sem `veiculo` nem `procurando`.
        val json = """{"t":"vizinhos","lista":[
            {"sessao":"a1","lat":-8.1,"lon":-34.9,"rumo":null,"ritmo":"tranquilo","distancia":"mais150","parada":"sem_parada","combina":false}
        ]}"""
        val v = (parseServerMessage(json) as ServerMessage.Vizinhos).lista.single()
        assertEquals(Veiculo.MOTO, v.veiculo)
        assertTrue(v.procurando)
        assertEquals(Parada.SEM_PARADA, v.preferencia?.parada)
    }

    @Test
    fun veiculoDesconhecidoViraMotoECamposExtrasSaoIgnorados() {
        val json = """{"t":"vizinhos","lista":[
            {"sessao":"a1","lat":-8.1,"lon":-34.9,"rumo":null,"veiculo":"bicicleta","procurando":false,"combina":false,"novo":1}
        ]}"""
        val v = (parseServerMessage(json) as ServerMessage.Vizinhos).lista.single()
        assertEquals(Veiculo.MOTO, v.veiculo)
    }

    @Test
    fun ritmoInvalidoContinuaRecusandoALista() {
        val json = """{"t":"vizinhos","lista":[
            {"sessao":"a1","lat":-8.1,"lon":-34.9,"procurando":true,"combina":false,"ritmo":"x","distancia":"ate50","parada":"cafe"}
        ]}"""
        assertNull(parseServerMessage(json))
    }

    @Test
    fun combinaAusenteViraFalso() {
        val json = """{"t":"vizinhos","lista":[{"sessao":"a1","lat":-8.1,"lon":-34.9,"veiculo":"moto","procurando":false}]}"""
        assertFalse((parseServerMessage(json) as ServerMessage.Vizinhos).lista.single().combina)
    }
}
