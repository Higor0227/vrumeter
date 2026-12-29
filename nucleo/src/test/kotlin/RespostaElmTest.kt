package br.vrumeter.nucleo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RespostaElmTest {
    private fun rpm(bruto: String) = RespostaElm.interpretar(bruto, Comando.LER_RPM)

    @Test fun `aceita os formatos que o adaptador usa`() {
        val formas = listOf(
            "410C1AF8\r\r>", "41 0C 1A F8 \r\r>", "010C\r41 0C 1A F8\r\n\r\n>", "SEARCHING...\r410C1AF8\r\r>",
            "SEARCHING...410C1AF8\r\r>", "BUS INIT: ...OK\r\n41 0C 1A F8\r\n>", "\u0000410C1AF8\r\r>", "410c1af8\r\r>",
        )
        for (f in formas) assertEquals(1726.0, rpm(f).valor(Pid.RPM), f)
    }

    @Test fun `reconhece as falhas e nunca devolve zero no lugar`() {
        val casos = mapOf(
            "NO DATA" to Falha.SEM_DADOS, "STOPPED" to Falha.INTERROMPIDA, "?" to Falha.RECUSADO,
            "SEARCHING...\rUNABLE TO CONNECT" to Falha.SEM_CARRO, "CAN ERROR" to Falha.BARRAMENTO, "BUS INIT: ...ERROR" to Falha.BARRAMENTO,
            "BUFFER FULL" to Falha.BARRAMENTO, "410C1A" to null, "410B5E" to null, "410CZZZZ" to null, "" to null,
        )
        for ((texto, falha) in casos) rpm("$texto\r\r>").let {
            assertEquals(falha, it.falha, texto)
            assertNull(it.valor(Pid.RPM), texto)
        }
    }

    @Test fun `varios modulos, usa o primeiro valor e soma os pids aceitos`() {
        assertEquals(1726.0, rpm("410C1AF8\r410C0000\r\r>").valor(Pid.RPM))
        assertEquals(1726.0, rpm("NO DATA\r410C1AF8\r\r>").valor(Pid.RPM))
        val r = RespostaElm.interpretar("410080000000\r4100 00000001\r\r>", Comando.SUPORTE_00)
        assertEquals(setOf(0x01, 0x20), r.suporte(0x00))
        assertNull(rpm("NO DATA\r>").suporte(0x00))
    }

    @Test fun `carga zero de outro modulo perde para a medida, em qualquer ordem`() {
        for (r in listOf("410400\r410480\r\r>", "410480\r410400\r\r>")) {
            assertEquals(Pid.CARGA.converter(0x80), RespostaElm.interpretar(r, Comando.LER_CARGA).valor(Pid.CARGA))
        }
        assertEquals(0.0, RespostaElm.interpretar("410400\r410400\r\r>", Comando.LER_CARGA).valor(Pid.CARGA))
    }

    @Test fun `mapa de suporte conhecido`() {
        val r = RespostaElm.interpretar("4100BE3FA813\r\r>", Comando.SUPORTE_00).suporte(0x00)!!
        assertEquals(setOf(1, 3, 4, 5, 6, 7, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x15, 0x1C, 0x1F, 0x20), r)
    }
}
