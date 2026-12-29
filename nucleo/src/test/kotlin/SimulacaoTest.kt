package br.vrumeter.nucleo

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SimulacaoTest {
    private class Amostra(val t: Double, val fase: String, val v: Map<Pid, Double>) {
        operator fun get(p: Pid) = v.getValue(p)
        val turbo get() = (this[Pid.COLETOR] - this[Pid.ATMOSFERICA]) / 100
    }

    private val trajeto: List<Amostra> = MotorSimulado().let { m ->
        buildList {
            while (!m.terminou) {
                add(Amostra(m.tempoS, m.fase.nome, Pid.entries.associateWith(m::valor)))
                m.avancarAte(m.tempoS + 0.2)
            }
        }
    }

    @Test fun `resumo do trajeto`() {
        for ((fase, a) in trajeto.groupBy { it.fase }) {
            fun f(p: Pid) = "%.0f..%.0f".format(a.minOf { it[p] }, a.maxOf { it[p] })
            println("%-16s %4.0fs rpm %-10s km/h %-8s turbo %.2f..%.2f carga %-7s agua %-7s ar %s".format(
                fase, a.size * .2, f(Pid.RPM), f(Pid.VELOCIDADE), a.minOf { it.turbo }, a.maxOf { it.turbo },
                f(Pid.CARGA), f(Pid.AGUA), f(Pid.AR_ADMISSAO)))
        }
    }

    @Test fun `dura cerca de dez minutos, mais a espera desligado`() = assertTrue(trajeto.last().t in 690.0..790.0, "${trajeto.last().t}")

    @Test fun `valores ficam em faixas plausiveis`() {
        assertTrue(trajeto.maxOf { it[Pid.RPM] } in 5_500.0..6_500.0)
        assertTrue(trajeto.maxOf { it.turbo } in 0.8..1.3)
        assertTrue(trajeto.minOf { it.turbo } in -0.85..-0.55)
        assertTrue(trajeto.maxOf { it[Pid.VELOCIDADE] } in 105.0..125.0)
        assertTrue(trajeto.maxOf { it[Pid.AGUA] } in 85.0..100.0)
        assertTrue(trajeto.maxOf { it[Pid.AR_ADMISSAO] } in 38.0..60.0)
    }

    @Test fun `motor parte frio e aquece no meio do caminho`() {
        assertTrue(trajeto.first()[Pid.AGUA] < 30)
        assertTrue(trajeto.first { it[Pid.AGUA] >= 75 }.t in 150.0..400.0)
    }

    @Test fun `pressao sobe depois do pedal na retomada`() {
        val r = trajeto.dropWhile { it.fase != "RETOMADA" }
        val pisou = r.first { it[Pid.PEDAL] >= 80 }.t
        val encheu = r.first { it.turbo >= 0.8 }.t
        assertTrue(encheu - pisou in 0.2..2.5, "${encheu - pisou}")
    }

    @Test fun `marcha lenta tem vacuo e carro parado`() {
        val fim = trajeto.filter { it.fase == "MARCHA LENTA" }.takeLast(100)
        assertTrue(fim.all { it[Pid.VELOCIDADE] == 0.0 && it[Pid.RPM] in 800.0..950.0 && it.turbo < -0.5 })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `fonte alimenta o painel pela interface`() = runTest {
        val fonte = FonteSimulada({ currentTime })
        val telemetria = Telemetria(fonte)
        val tarefa = launch { telemetria.executar() }
        advanceTimeBy(20_000)
        val p = telemetria.painel.value
        assertTrue(p.simulada)
        assertEquals(OrigemReferencia.MEDIDA, p.referencia.origem)
        assertTrue(p.ultimas.getValue(Pid.RPM).valor > 700)
        assertTrue(!p.existe(Pid.OLEO) && Pid.OLEO !in p.ultimas)
        repeat(11) { fonte.pularTrecho() }
        advanceTimeBy(1_000)
        assertEquals("AVENIDA", fonte.fase.value)
        assertNotNull(p.turbo)
        tarefa.cancel()
    }
}
