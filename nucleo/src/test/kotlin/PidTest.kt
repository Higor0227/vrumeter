package br.vrumeter.nucleo

import kotlin.test.Test
import kotlin.test.assertEquals

class PidTest {
    @Test fun `formulas do modo 01`() {
        assertEquals(1726.0, Pid.RPM.converter(0x1A, 0xF8))
        assertEquals(101.0, Pid.COLETOR.converter(101))
        assertEquals(94.0, Pid.ATMOSFERICA.converter(94))
        assertEquals(120.0, Pid.VELOCIDADE.converter(120))
        assertEquals(100.0, Pid.CARGA.converter(255))
        assertEquals(0.0, Pid.BORBOLETA.converter(0))
        assertEquals(50.0, Pid.PEDAL.converter(127), 0.3)
        assertEquals(-40.0, Pid.AGUA.converter(0))
        assertEquals(90.0, Pid.AR_ADMISSAO.converter(130))
        assertEquals(60.0, Pid.OLEO.converter(100))
        assertEquals(-64.0, Pid.AVANCO.converter(0))
        assertEquals(10.0, Pid.AVANCO.converter(148))
        assertEquals(14.2, Pid.VOLTAGEM.converter(0x37, 0x78), 1e-9)
        assertEquals(1.0, Pid.CONSUMO.converter(0, 20), 1e-9)
        assertEquals(0.0, Pid.MISTURA_CURTA.converter(128), 1e-9)
        assertEquals(-100.0, Pid.MISTURA_LONGA.converter(0), 1e-9)
        assertEquals(100.0, Pid.TANQUE.converter(255), 1e-9)
        assertEquals(31.0, Pid.AR_EXTERNO.converter(71))
        assertEquals(400.0, Pid.CATALISADOR.converter(0x11, 0x30), 1e-9)
        for (p in Pid.entries) for (n in listOf(0, 1, 77, 200)) {
            assertEquals(n, p.codificar(if (p.bytes == 2) p.converter(n shr 8, n and 0xFF) else p.converter(n)), "$p")
        }
    }

    @Test fun `quantizar respeita a resolucao e os limites do protocolo`() {
        assertEquals(850.25, Pid.RPM.quantizar(850.2))
        assertEquals(94.0, Pid.COLETOR.quantizar(94.4))
        assertEquals(0.0, Pid.COLETOR.quantizar(-8.0))
        assertEquals(255.0, Pid.VELOCIDADE.quantizar(900.0))
        assertEquals(14.123, Pid.VOLTAGEM.quantizar(14.1231), 1e-9)
    }
}
