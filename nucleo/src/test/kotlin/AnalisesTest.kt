package br.vrumeter.nucleo

import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnalisesTest {
    private val exemplo = trajetoDeExemplo()

    /** Série constante de coletor e RPM a cada 200 ms, com atmosfera de 94 kPa. */
    private fun constante(kpa: Double, rpm: Double, carga: Double?, segundos: Int) = buildList {
        add(Leitura(Pid.ATMOSFERICA, 94.0, 0))
        for (t in 0..segundos * 1000L step 200) {
            add(Leitura(Pid.RPM, rpm, t)); add(Leitura(Pid.COLETOR, kpa, t + 1))
            carga?.let { add(Leitura(Pid.CARGA, it, t + 2)) }
        }
    }

    @Test fun `quadro nao inventa valor velho nem ausente`() {
        val q = quadros(listOf(Leitura(Pid.RPM, 900.0, 0), Leitura(Pid.COLETOR, 50.0, 5_000)), Pid.COLETOR).single()
        assertNull(q[Pid.RPM]); assertNull(q[Pid.CARGA])
    }

    @Test fun `quadro junta a carga mais proxima no tempo, nao a mais antiga`() {
        val l = listOf(
            Leitura(Pid.CARGA, 95.0, 0), Leitura(Pid.COLETOR, 180.0, 50), Leitura(Pid.COLETOR, 40.0, 700),
            Leitura(Pid.CARGA, 15.0, 720), Leitura(Pid.COLETOR, 40.0, 1_500),
        )
        assertEquals(listOf(95.0, 15.0, null), quadros(l, Pid.COLETOR).map { it[Pid.CARGA] })
    }

    @Test fun `carga alta do exemplo nunca aparece com vacuo forte`() {
        val curva = compararLado(listOf(exemplo to resumir(exemplo, 1))).curva
        assertTrue(curva.isNotEmpty() && curva.all { it.turboMedio > 0.0 }, "$curva")
    }

    @Test fun `buraco nas leituras nao vira tempo medido`() {
        val q = quadros(listOf(Leitura(Pid.COLETOR, 50.0, 0), Leitura(Pid.COLETOR, 50.0, 60_000)), Pid.COLETOR)
        assertEquals(1_000, q[0].duracaoMs)
    }

    @Test fun `atmosfera medida depois vale para o comeco`() {
        val q = quadros(listOf(Leitura(Pid.COLETOR, 94.0, 0), Leitura(Pid.ATMOSFERICA, 94.0, 500)), Pid.COLETOR)
        assertEquals(0.0, q[0].turbo!!, 1e-9)
    }

    @Test fun `mapa soma tempo e media de carga na celula certa`() {
        val mapa = MapaTurbo.de(constante(134.0, 2_600.0, 60.0, 10)) + MapaTurbo.de(constante(134.0, 2_600.0, 90.0, 30))
        assertEquals(40_000, mapa.totalMs)
        // 2600 rpm: quinta coluna. +0,40 bar: sétima linha.
        assertEquals(40_000, mapa.tempoMs(4, 6))
        assertEquals(82.5, mapa.cargaMedia(4, 6)!!, 0.6)
        assertNull(MapaTurbo.de(constante(134.0, 2_600.0, null, 10)).cargaMedia(4, 6))
    }

    @Test fun `mapa do exemplo cobre quase todo o trajeto`() =
        assertTrue(MapaTurbo.de(exemplo).totalMs > 550_000, "${MapaTurbo.de(exemplo).totalMs}")

    @Test fun `resumo bate com os dados`() {
        val r = resumir(constante(174.0, 4_000.0, 90.0, 10), 10_000)
        assertEquals(0.8, r.picoTurbo!!.valor, 1e-9)
        assertEquals(4_000.0, r.giroMax!!.valor)
        assertEquals(10_000, r.cargaAltaMs)
        assertEquals(false, r.zeroEstimado)
        assertNull(resumir(constante(174.0, 4_000.0, null, 10), 10_000).cargaAltaMs)
        assertTrue(resumir(listOf(Leitura(Pid.RPM, 900.0, 0), Leitura(Pid.COLETOR, 50.0, 1)), 1).zeroEstimado)
    }

    /** Pedal sobe em t=10,0 s e a pressão cruza o alvo em t=11,0 s, com leituras a cada [passo] ms. */
    private fun degrau(passo: Long) = buildList {
        add(Leitura(Pid.ATMOSFERICA, 100.0, 0))
        for (t in 0..20_000L step passo) {
            add(Leitura(Pid.RPM, 2_000.0, t))
            add(Leitura(Pid.PEDAL, if (t >= 10_000) 90.0 else 10.0, t))
            add(Leitura(Pid.COLETOR, if (t >= 11_000) 200.0 else 60.0, t))
        }
    }

    @Test fun `resposta acerta um caso conhecido dentro da incerteza`() {
        for (passo in listOf(50L, 200L, 350L)) {
            val r = respostaTurbo(degrau(passo))
            val e = r.eventos.single()
            assertTrue(abs(e.tempoS - 1.0) <= e.incertezaS + 1e-9, "passo $passo: $e")
            assertEquals(passo / 1000.0, e.incertezaS, 0.02)
            assertEquals(0, r.descartadasPorTaxa)
        }
    }

    @Test fun `resposta nao calcula com leitura lenta demais`() {
        val r = respostaTurbo(degrau(700))
        assertTrue(r.eventos.isEmpty())
        assertEquals(1, r.descartadasPorTaxa)
    }

    @Test fun `resposta sem acelerador ou sem pisada fica vazia`() {
        assertNull(respostaTurbo(constante(134.0, 2_000.0, 50.0, 5)).acelerador)
        assertTrue(respostaTurbo(degrau(200).filter { it.instanteMs < 9_000 }).eventos.isEmpty())
    }

    @Test fun `exemplo tem retomadas mensuraveis`() {
        val r = respostaTurbo(exemplo)
        println("resposta: intervalo ${r.intervaloAceleradorMs} ms, descartadas ${r.descartadasPorTaxa}, ${r.eventos}")
        assertTrue(r.eventos.isNotEmpty())
        assertTrue(r.eventos.all { it.tempoS in 0.2..2.5 && it.incertezaS <= INCERTEZA_MAXIMA_S })
    }

    @Test fun `cvt ignora carro parado`() {
        val p = pontosCvt(exemplo)
        assertTrue(p.size > 300 && p.all { it.kmh > 0 && it.rpm > 0 })
    }

    @Test fun `reduzir preserva extremos e ordem`() {
        val pontos = List(10_000) { Ponto(it * 10L, if (it == 7_777) 99.0 else (it % 7).toDouble()) }
        val r = reduzir(pontos, 100)
        assertTrue(r.size <= 200)
        assertEquals(99.0, r.maxOf { it.valor })
        assertEquals(r.sortedBy { it.instanteMs }, r)
    }

    @Test fun `comparar separa lados e ignora faixa com pouco tempo`() {
        val a = constante(174.0, 3_100.0, 90.0, 10).let { it to resumir(it, 10_000) }
        val b = constante(154.0, 3_100.0, 90.0, 10).let { it to resumir(it, 10_000) }
        val curto = constante(174.0, 5_100.0, 90.0, 0).let { it to resumir(it, 0) }
        assertEquals(0.8, compararLado(listOf(a, curto)).curva.single().turboMedio, 1e-9)
        assertEquals(0.7, compararLado(listOf(a, b)).curva.single().turboMedio, 1e-9)
        val vazio = compararLado(emptyList())
        assertTrue(vazio.curva.isEmpty() && vazio.picoTurbo == null && vazio.cargaAltaPct == null && vazio.respostaS == null)
    }

    @Test fun `csv abre no excel em portugues e marca simulado`() {
        val l = listOf(Leitura(Pid.ATMOSFERICA, 94.0, 0), Leitura(Pid.RPM, 850.25, 60), Leitura(Pid.COLETOR, 174.0, 1_500))
        val linhas = csv(l, 0, true, ZoneOffset.UTC).toList()
        assertEquals(4, linhas.size)
        assertEquals("1970-01-01 00:00:00.060;0,060;0C;Giro;850,250;rpm;;SIMULADO", linhas[2])
        assertEquals("1970-01-01 00:00:01.500;1,500;0B;Pressão absoluta do coletor;174,000;kPa;0,80;SIMULADO", linhas[3])
    }

    @Test fun `variacao muda o exemplo`() {
        val fraco = resumir(trajetoDeExemplo(Variacao(soproMaxKpa = 80.0)), 1)
        assertTrue(assertNotNull(fraco.picoTurbo).valor < resumir(exemplo, 1).picoTurbo!!.valor - 0.15)
    }

    /** Pedal com repouso de 8%, como no 208, lido a cada 400 ms, e a pressão subindo meio segundo depois. */
    private fun pisada(pedal: (Long) -> Double) = (0L..12_000 step 100).flatMap { t ->
        listOfNotNull(
            if (t == 0L) Leitura(Pid.ATMOSFERICA, 100.0, t) else null,
            if (t % 400 == 0L) Leitura(Pid.PEDAL, pedal(t), t) else null,
            Leitura(Pid.RPM, 2_000.0, t),
            Leitura(Pid.COLETOR, if (t < 4_000) 40.0 else (40.0 + (t - 4_000) * 0.1).coerceAtMost(170.0), t),
        )
    }

    @Test fun `pisada conta a partir do repouso do pedal`() {
        val r = respostaTurbo(pisada { if (it < 4_000) 8.0 else 48.0 })
        assertEquals(1, r.eventos.size)
        assertTrue(r.eventos.single().tempoS in 0.9..1.6, "${r.eventos}")
    }

    @Test fun `leitura no meio do curso nao aumenta a duvida`() {
        // O pedal passa de 18% em 3,97 s e a pressão chega ao alvo em 5,16 s. Lido: 8, 23 e 71%.
        val e = respostaTurbo(pisada { (8.0 + (it - 3_900) * 0.15).coerceIn(8.0, 71.0) }).eventos.single()
        assertTrue(abs(e.tempoS - 1.19) <= e.incertezaS && e.incertezaS <= 0.3, "$e")
    }

    @Test fun `pisada gradual nao vira tempo do turbo`() {
        val r = respostaTurbo(pisada { (8.0 + (it - 3_000) * 0.012).coerceIn(8.0, 48.0) })
        assertEquals(0, r.eventos.size + r.descartadasPorTaxa)
    }

    @Test fun `carga zero com motor girando vira falta de leitura`() {
        val l = listOf(
            Leitura(Pid.CARGA, 0.0, 0), Leitura(Pid.RPM, 900.0, 100), Leitura(Pid.CARGA, 0.0, 200), Leitura(Pid.CARGA, 40.0, 300),
            Leitura(Pid.RPM, 0.0, 400), Leitura(Pid.CARGA, 0.0, 500),
        )
        assertEquals(listOf(0L, 300L, 500L), semCargaFalsa(l).filter { it.pid == Pid.CARGA }.map { it.instanteMs })
    }
}
