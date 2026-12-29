package br.vrumeter.nucleo

import kotlin.test.Test
import kotlin.test.assertEquals

class AlertasTest {
    private val limites = Limites()
    private fun painel(vararg v: Pair<Pid, Double>) =
        v.fold(Painel()) { p, (pid, valor) -> p.aplicar(Leitura(pid, valor, 0), limites) }

    @Test fun `agua quente alerta, mas nao com leitura velha`() {
        val p = painel(Pid.AGUA to 112.0)
        assertEquals(setOf(Alerta.AGUA_QUENTE), p.alertas(limites, 0))
        assertEquals(emptySet(), p.alertas(limites, 60_000))
    }

    @Test fun `voltagem so alerta com motor girando`() {
        assertEquals(emptySet(), painel(Pid.RPM to 0.0, Pid.VOLTAGEM to 11.5).alertas(limites, 0))
        assertEquals(setOf(Alerta.VOLTAGEM_BAIXA), painel(Pid.RPM to 900.0, Pid.VOLTAGEM to 11.5).alertas(limites, 0))
        assertEquals(setOf(Alerta.VOLTAGEM_ALTA), painel(Pid.RPM to 900.0, Pid.VOLTAGEM to 15.6).alertas(limites, 0))
    }

    @Test fun `tudo normal nao alerta`() = assertEquals(
        emptySet(),
        painel(Pid.RPM to 900.0, Pid.VOLTAGEM to 14.1, Pid.AGUA to 90.0, Pid.AR_ADMISSAO to 40.0).alertas(limites, 0),
    )
}
