package br.vrumeter.nucleo

import kotlin.test.Test
import kotlin.test.assertEquals

class TurboTest {
    private fun l(pid: Pid, v: Double, t: Long = 0) = Leitura(pid, v, t)

    @Test fun `pressao relativa inclui vacuo`() {
        val ref = Referencia(94.0, OrigemReferencia.MEDIDA)
        assertEquals(1.1, turboBar(204.0, ref), 1e-9)
        assertEquals(-0.64, turboBar(30.0, ref), 1e-9)
    }

    @Test fun `pid 33 tem preferencia sobre tudo`() {
        val r = atualizarReferencia(Referencia(95.0, OrigemReferencia.IGNICAO), l(Pid.ATMOSFERICA, 93.0), null)
        assertEquals(Referencia(93.0, OrigemReferencia.MEDIDA), r)
        assertEquals(r, atualizarReferencia(r, l(Pid.COLETOR, 95.0), l(Pid.RPM, 0.0)))
    }

    @Test fun `sem pid 33 usa coletor com motor parado`() {
        val r = atualizarReferencia(Referencia.PADRAO, l(Pid.COLETOR, 95.0), l(Pid.RPM, 0.0))
        assertEquals(Referencia(95.0, OrigemReferencia.IGNICAO), r)
    }

    @Test fun `motor girando, rpm velho ou desconhecido mantem estimado`() {
        for (rpm in listOf(l(Pid.RPM, 850.0, 9_000), l(Pid.RPM, 0.0, 0), null)) {
            assertEquals(Referencia.PADRAO, atualizarReferencia(Referencia.PADRAO, l(Pid.COLETOR, 60.0, 9_000), rpm))
        }
    }

    @Test fun `leitura absurda nao vira referencia`() {
        assertEquals(Referencia.PADRAO, atualizarReferencia(Referencia.PADRAO, l(Pid.ATMOSFERICA, 0.0), null))
    }
}
