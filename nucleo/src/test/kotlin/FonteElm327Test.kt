package br.vrumeter.nucleo

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class FonteElm327Test {
    private class Rodada(val fonte: FonteElm327, val adaptador: AdaptadorFalso, val lidas: List<Leitura>, val etapas: List<Diagnostico>, val diario: List<String>) {
        fun de(pid: Pid) = lidas.filter { it.pid == pid }
        val d get() = etapas.last { it.etapa != Etapa.PARADO }
    }

    private val permitidos = Comando.entries.map { it.texto }.toSet()

    private fun rodar(
        segundos: Int, atrasoMs: Long = 55, pedacos: Int = 1, aceitos: Set<Pid> = Pid.entries.toSet() - Pid.OLEO, doisModulos: Boolean = false,
        desvio: TestScope.(String, Int) -> Reacao? = { _, _ -> null }, verificar: (Rodada) -> Unit,
    ) = runTest {
        val relogio = Relogio { currentTime }
        val adaptador = AdaptadorFalso(relogio, atrasoMs, pedacos, aceitos, doisModulos) { c, n -> desvio(c, n) }
        val diario = Diario(relogio, 1_000_000)
        val fonte = FonteElm327(adaptador, relogio, diario)
        val lidas = mutableListOf<Leitura>()
        val etapas = mutableListOf<Diagnostico>()
        val observa = launch { fonte.diagnostico.collect { etapas += it } }
        val le = launch { fonte.leituras.collect { lidas += it } }
        advanceTimeBy(segundos * 1000L)
        runCurrent()
        le.cancel(); runCurrent(); observa.cancel()
        assertEquals(Etapa.PARADO, fonte.diagnostico.value.etapa)
        // Vale para todos os cenários: nada fora da lista chegou ao adaptador.
        assertTrue(adaptador.recebidos.all { it in permitidos }, "${adaptador.recebidos.toSet() - permitidos}")
        verificar(Rodada(fonte, adaptador, lidas, etapas, diario.retirar()))
    }

    @Test fun `le todos os pids aceitos com valores do motor`() = rodar(60) { r ->
        assertEquals(Pid.entries.toSet() - Pid.OLEO, r.fonte.pidsAceitos.value)
        assertEquals(Pid.entries.toSet() - Pid.OLEO - Pid.BORBOLETA, r.lidas.map { it.pid }.toSet())
        assertEquals(94.0, r.de(Pid.ATMOSFERICA).first().valor)
        assertTrue(r.de(Pid.RPM).maxOf { it.valor } in 1_000.0..3_500.0)
        assertEquals("ELM327 V1.5", r.d.adaptador)
        assertEquals(Etapa.LENDO, r.d.etapa)
        assertTrue(r.d.leiturasPorSegundo in 15.0..19.0, "${r.d.leiturasPorSegundo}")
        assertTrue(r.d.recusados.isEmpty() && r.d.falhas.isEmpty(), "${r.d.falhas}")
        assertEquals(1, r.adaptador.ligacoes)
        assertEquals(listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0", "0100", "0120", "0140"), r.adaptador.recebidos.take(9))
        assertFalse("015C" in r.adaptador.recebidos)
    }

    @Test fun `dois modulos, a carga nunca fica zerada com o motor girando`() = rodar(60, aceitos = Pid.entries.toSet(), doisModulos = true) { r ->
        val partida = r.de(Pid.RPM).first { it.valor > 0 }.instanteMs
        val cargas = r.de(Pid.CARGA).filter { it.instanteMs > partida + 1_000 }
        assertTrue(cargas.size > 30 && cargas.all { it.valor > 5 }, "${cargas.map { it.valor }}")
        assertTrue(r.de(Pid.OLEO).isNotEmpty())
        assertTrue(r.d.falhas.isEmpty())
    }

    @Test fun `resposta em pedacos da os mesmos valores`() = rodar(40, pedacos = 7) { r ->
        assertTrue(r.d.falhas.isEmpty(), "${r.d.falhas}")
        assertTrue(r.de(Pid.RPM).size > 100)
        assertEquals(94.0, r.de(Pid.ATMOSFERICA).first().valor)
    }

    @Test fun `adaptador lento funciona e mostra o ritmo real`() = rodar(60, atrasoMs = 400) { r ->
        assertTrue(r.d.falhas.isEmpty())
        assertTrue(r.d.leiturasPorSegundo in 2.0..2.6, "${r.d.leiturasPorSegundo}")
    }

    @Test fun `ajustes recusados nao impedem a leitura`() = rodar(30, desvio = { c, _ ->
        if (c in setOf("ATE0", "ATL0", "ATS0", "ATH0")) Reacao.Texto("?") else null
    }) { r ->
        assertEquals(listOf("ATE0", "ATL0", "ATS0", "ATH0"), r.d.recusados.map { it.texto })
        assertTrue(r.de(Pid.COLETOR).size > 50)
        assertEquals(94.0, r.de(Pid.ATMOSFERICA).first().valor)
    }

    @Test fun `ignicao desligada espera o carro sem refazer a ligacao`() = rodar(60, desvio = { c, n ->
        if (c == "0100" && n <= 3) Reacao.Texto("SEARCHING...\rUNABLE TO CONNECT", 4_000) else null
    }) { r ->
        assertTrue(r.etapas.any { it.etapa == Etapa.PROCURANDO_CARRO && it.motivo == Falha.SEM_CARRO.rotulo })
        assertEquals(Etapa.LENDO, r.d.etapa)
        assertEquals(1, r.adaptador.ligacoes)
    }

    @Test fun `carro desligado no meio volta a procurar e retoma`() = rodar(90, desvio = { c, _ ->
        if (currentTime in 20_000..40_000 && c.startsWith("01")) Reacao.Texto("NO DATA") else null
    }) { r ->
        assertTrue(r.lidas.none { it.instanteMs in 21_000L..40_000L }, "nada inventado enquanto o carro nao responde")
        assertTrue(r.lidas.any { it.instanteMs > 55_000 })
        assertEquals(1, r.adaptador.ligacoes)
        assertTrue(Pid.RPM in r.fonte.pidsAceitos.value!!)
    }

    @Test fun `queda reconecta com espera crescente`() {
        val tentativas = mutableListOf<Long>()
        runTest {
            val fonte = FonteElm327(object : Conector {
                override suspend fun usar(bloco: suspend (Canal) -> Unit) { tentativas += currentTime; throw IOException("fora de alcance") }
            }, { currentTime })
            val j = launch { fonte.leituras.collect {} }
            advanceTimeBy(92_000)
            assertEquals("fora de alcance", fonte.diagnostico.value.motivo)
            assertEquals(Etapa.ESPERANDO, fonte.diagnostico.value.etapa)
            j.cancel()
        }
        assertEquals(listOf(1L, 2, 4, 8, 16, 30, 30).map { it * 1000 }, tentativas.zipWithNext { a, b -> b - a })
    }

    @Test fun `queda durante a leitura volta a ler e zera a espera`() = rodar(60, desvio = { c, n ->
        if (c == "010C" && (n == 100 || n == 200)) Reacao.Queda else null
    }) { r ->
        assertEquals(3, r.adaptador.ligacoes)
        assertEquals(2, r.diario.count { "nova tentativa em 1 s" in it })
        assertEquals(Etapa.LENDO, r.d.etapa)
    }

    @Test fun `adaptador mudo refaz a ligacao`() = rodar(60, desvio = { c, _ ->
        if (c.startsWith("01") && currentTime in 15_000..25_000) Reacao.Silencio else null
    }) { r ->
        assertEquals(2, r.adaptador.ligacoes)
        assertEquals(Etapa.LENDO, r.d.etapa)
    }

    @Test fun `resposta atrasada nunca vira valor de outro pid`() = rodar(60, desvio = { c, n ->
        // Passa do tempo limite: a resposta do giro chega quando a pergunta ja e outra.
        if (c == "010C" && n % 40 == 0) Reacao.ForaDeHora("410C1AF8", 2_330) else null
    }) { r ->
        assertTrue((r.d.falhas[Falha.SEM_RESPOSTA] ?: 0) >= 2, "${r.d.falhas}")
        assertTrue(r.de(Pid.ATMOSFERICA).all { it.valor == 94.0 })
        assertTrue(r.de(Pid.COLETOR).all { it.valor in 20.0..215.0 })
        assertTrue(r.de(Pid.RPM).none { it.valor == 1726.0 })
        assertTrue((r.d.falhas[Falha.ILEGIVEL] ?: 0) >= 1, "o caso fora de hora precisa mesmo acontecer: ${r.d.falhas}")
        assertEquals(1, r.adaptador.ligacoes)
    }

    @Test fun `erros soltos sao contados e a leitura segue`() = rodar(60, desvio = { c, n ->
        when { c != "010B" -> null; n % 10 == 0 -> Reacao.Texto("STOPPED"); n % 10 == 5 -> Reacao.Texto("CAN ERROR"); else -> null }
    }) { r ->
        assertTrue(r.d.falhas.getValue(Falha.INTERROMPIDA) > 5 && r.d.falhas.getValue(Falha.BARRAMENTO) > 5)
        assertTrue(r.d.porPid.getValue(Pid.COLETOR).falhas > 10)
        assertEquals(1, r.adaptador.ligacoes)
        assertTrue(Pid.COLETOR in r.fonte.pidsAceitos.value!!)
    }

    @Test fun `pid anunciado que nunca responde some`() = rodar(60, desvio = { c, _ -> if (c == "0149") Reacao.Texto("NO DATA") else null }) { r ->
        assertFalse(Pid.PEDAL in r.fonte.pidsAceitos.value!!)
        assertTrue(r.de(Pid.BORBOLETA).size > 20, "sem pedal, passa a ler a borboleta")
        assertTrue(r.de(Pid.PEDAL).isEmpty())
    }

    @Test fun `bloco de suporte que falha nao esconde pids que respondem`() = rodar(60, desvio = { c, _ -> if (c == "0140") Reacao.Texto("NO DATA") else null }) { r ->
        assertTrue(r.de(Pid.VOLTAGEM).isNotEmpty())
        assertTrue(r.de(Pid.PEDAL).isNotEmpty())
        assertFalse(Pid.OLEO in r.fonte.pidsAceitos.value!!)
    }

    @Test fun `carro sem nenhum pid util nao trava nem inventa`() = rodar(60, aceitos = emptySet()) { r ->
        assertTrue(r.lidas.isEmpty())
        assertEquals(emptySet(), r.fonte.pidsAceitos.value)
        assertTrue(r.adaptador.recebidos.size < 40)
    }

    @Test fun `cancelar fecha a ligacao`() = runTest {
        val fechou = CompletableDeferred<Unit>()
        val fonte = FonteElm327(object : Conector {
            override suspend fun usar(bloco: suspend (Canal) -> Unit) { try { awaitCancellation() } finally { fechou.complete(Unit) } }
        }, { currentTime })
        val j = launch { fonte.leituras.collect {} }
        runCurrent(); j.cancel(); runCurrent()
        assertTrue(fechou.isCompleted)
        assertNull(fonte.pidsAceitos.value)
    }
}
