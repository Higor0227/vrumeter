package br.vrumeter.nucleo

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MedidasTest {
    /** Constante por [minutos], com cada PID no ritmo dado. */
    private fun viagem(minutos: Int, kmh: Double, litrosHora: Double, carga: Double = 30.0) = (0L..minutos * 60_000L step 500).flatMap { t ->
        listOfNotNull(
            Leitura(Pid.RPM, 2_000.0, t), Leitura(Pid.VELOCIDADE, kmh, t), Leitura(Pid.CARGA, carga, t), Leitura(Pid.COLETOR, 60.0, t),
            Leitura(Pid.CONSUMO, litrosHora, t).takeIf { t % 1_500 == 0L },
            Leitura(Pid.AGUA, 90.0, t).takeIf { t % 3_000 == 0L },
        )
    }

    @Test fun `uma hora a 60 gastando 5 litros da 12 km por litro`() {
        val m = medir(viagem(60, 60.0, 5.0))
        assertEquals(60.0, m.distanciaKm!!, 0.05)
        assertEquals(5.0, m.litros!!, 0.01)
        assertEquals(12.0, m.kmPorLitro!!, 0.05)
    }

    @Test fun `buraco na leitura nao vira distancia nem gasto`() {
        val furada = viagem(20, 60.0, 5.0).filterNot { it.instanteMs in 300_000..360_000 }
        val m = medir(furada)
        assertEquals(19.0, m.distanciaKm!!, 0.1)
        assertEquals(12.0, m.kmPorLitro!!, 0.2)
    }

    @Test fun `consumo absurdo parado ou com pouca cobertura nao e mostrado`() {
        assertNotNull(medir(viagem(5, 0.0, 0.8)).litros)
        assertNull(medir(viagem(5, 0.0, 40.0)).litros)
        assertNull(medir(viagem(5, 0.0, 0.0)).litros)
        assertNull(medir(viagem(20, 60.0, 5.0).filterNot { it.pid == Pid.CONSUMO && it.instanteMs > 300_000 }).litros)
        assertNull(medir(emptyList()).distanciaKm)
    }

    @Test fun `potencia so com carga alta`() {
        assertNull(medir(viagem(5, 60.0, 20.0)).potenciaCv)
        assertEquals(66.0, medir(viagem(5, 60.0, 20.0, carga = 95.0)).potenciaCv!!, 0.01)
    }

    @Test fun `exemplo simulado da numeros de carro popular`() {
        val m = medir(trajetoDeExemplo())
        println("medidas do exemplo: $m, ${m.kmPorLitro} km/l")
        assertTrue(m.kmPorLitro!! in 7.0..20.0)
        assertTrue(m.potenciaCv!! in 60.0..150.0)
        assertTrue(abs(m.misturaPct!! - 1.6) < 1.5)
    }

    @Test fun `painel ao vivo soma igual ao resumo`() {
        val l = trajetoDeExemplo()
        val p = l.fold(Painel()) { p, x -> p.aplicar(x) }
        val m = medir(l)
        assertEquals(m.distanciaKm!!, p.distanciaKm!!, 1e-6)
        assertEquals(m.litros!!, p.litros!!, 1e-6)
    }

    @Test fun `pode pisar espera o oleo`() {
        var p = Painel()
        fun ler(pid: Pid, v: Double, t: Long) { p = p.aplicar(Leitura(pid, v, t)) }
        ler(Pid.AGUA, 60.0, 0); ler(Pid.OLEO, 50.0, 1)
        ler(Pid.AGUA, 85.0, 2)
        assertEquals(false, p.pronto)
        assertNull(p.aquecidoEmMs)
        ler(Pid.OLEO, 76.0, 3)
        assertEquals(true, p.pronto)
        assertEquals(3L, p.aquecidoEmMs)
        ler(Pid.OLEO, 74.0, 4)
        assertEquals(true, p.pronto)
        ler(Pid.OLEO, 70.0, 5)
        assertEquals(false, p.pronto)
    }

    @Test fun `replay em qualquer ponto e igual ao painel ao vivo`() {
        val l = trajetoDeExemplo()
        val r = Replay(l, true, Limites())
        fun aoVivo(ms: Long) = l.takeWhile { it.instanteMs <= ms }
            .fold(Painel(simulada = true, aceitos = l.map { it.pid }.toSet(), referencia = referenciaInicial(l))) { p, x -> p.aplicar(x) }
        for (ms in listOf(5_000L, 400_000, 120_000, 121_000, 0, r.duracaoMs, 60_000)) assertEquals(aoVivo(ms), r.em(ms), "em $ms")
    }

    @Test fun `impressao digital e estavel e nao inventa`() {
        val l = trajetoDeExemplo()
        val f = impressaoDigital(l)
        assertEquals(360, f.size)
        assertEquals(f, impressaoDigital(l))
        assertTrue(f.count { it != null } > 350)
        assertEquals(resumir(l, 0).picoTurbo!!.valor, f.filterNotNull().maxOf { it.turboMax }, 1e-9)
        val curto = (0L..20_000 step 200).flatMap { t -> if (t in 5_000..15_000) emptyList() else listOf(Leitura(Pid.RPM, 900.0, t), Leitura(Pid.COLETOR, 40.0, t)) }
        assertTrue(impressaoDigital(curto).count { it == null } in 120..190, "${impressaoDigital(curto).count { it == null }}")
        assertTrue(impressaoDigital(emptyList()).isEmpty())
    }

    @Test fun `saude aprende primeiro e depois avisa o que fugiu`() {
        val volts = listOf(14.4, 14.3, 14.5, 14.4, 14.4, 13.4).map { Medidas(voltagemV = it) }
        fun v(n: Int) = avaliarSaude(volts.take(n)).first { it.sinal == Sinal.VOLTAGEM }
        assertEquals(Situacao.APRENDENDO, v(5).situacao)
        assertEquals(Situacao.FORA, v(6).situacao)
        assertEquals(Situacao.NORMAL, avaliarSaude(volts.take(5) + Medidas(voltagemV = 14.3)).first { it.sinal == Sinal.VOLTAGEM }.situacao)
        assertEquals(Situacao.SEM_LEITURA, avaliarSaude(listOf(Medidas(oleoMaxC = 40.0))).first { it.sinal == Sinal.OLEO }.situacao)
        assertEquals(Situacao.SEM_LEITURA, avaliarSaude(volts).first { it.sinal == Sinal.OLEO }.situacao)
    }

    @Test fun `recordes escolhem o melhor de cada e ignoram consumo de trajeto curto`() {
        fun r(pico: Double, m: Medidas) = Resumo(0, Ponto(0, pico), null, null, null, false, m)
        val t = mapOf(
            "a" to r(0.7, Medidas(distanciaKm = 20.0, litros = 2.0, respostaS = 2.1, respostaDuvidaS = 0.3)),
            "b" to r(0.8, Medidas(distanciaKm = 1.0, litros = 0.03, respostaS = 1.4, respostaDuvidaS = 0.2)),
        )
        val x = recordes(t.keys.toList()) { t.getValue(it) }.associateBy { it.tipo }
        assertEquals("b", x.getValue(TipoRecorde.PRESSAO).dono)
        assertEquals("b" to 0.2, x.getValue(TipoRecorde.RESPOSTA).let { it.dono to it.duvida })
        assertEquals("a" to 10.0, x.getValue(TipoRecorde.CONSUMO).let { it.dono to it.valor })
        assertEquals(null, x[TipoRecorde.POTENCIA])
    }
}
