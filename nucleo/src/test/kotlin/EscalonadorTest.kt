package br.vrumeter.nucleo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EscalonadorTest {
    private fun rodar(aceitos: Set<Pid>, segundos: Int): Map<Pid, List<Long>> {
        val e = Escalonador(aceitos)
        return (0 until segundos * 1000L step 60).mapNotNull { t -> e.proximo(t)?.let { it to t } }
            .groupBy({ it.first }, { it.second })
    }

    @Test fun `rapidos em todo ciclo, medios se revezam, lentos aparecem`() {
        val r = rodar(Pid.entries.toSet(), 60)
        val maiorBuraco = { pid: Pid -> r.getValue(pid).zipWithNext { a, b -> b - a }.max() }
        assertTrue(maiorBuraco(Pid.RPM) <= 240)
        assertTrue(maiorBuraco(Pid.COLETOR) <= 240)
        // Nenhum PID pode envelhecer só por causa da ordem de leitura.
        for (pid in r.keys) assertTrue(maiorBuraco(pid) <= pid.prioridade.validadeMs, "$pid: ${maiorBuraco(pid)} ms")
        assertFalse(Pid.BORBOLETA in r, "com pedal, a borboleta nao e lida")
    }

    @Test fun `sem pedal le a borboleta e nunca pede pid nao aceito`() {
        val aceitos = setOf(Pid.RPM, Pid.COLETOR, Pid.BORBOLETA)
        assertEquals(aceitos, rodar(aceitos, 5).keys)
    }

    @Test fun `sem pids nao trava`() = assertNull(Escalonador(emptySet()).proximo(0))
}
