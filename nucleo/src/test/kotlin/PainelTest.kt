package br.vrumeter.nucleo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PainelTest {
    private fun Painel.com(pid: Pid, v: Double, t: Long) = aplicar(Leitura(pid, v, t))

    @Test fun `pico e o maior do trajeto e zera em nova partida`() {
        var p = Painel().com(Pid.ATMOSFERICA, 94.0, 0).com(Pid.RPM, 0.0, 1).com(Pid.COLETOR, 94.0, 2)
        assertNull(p.picoTurbo, "motor parado nao gera pico")
        p = p.com(Pid.RPM, 3000.0, 3).com(Pid.COLETOR, 194.0, 4).com(Pid.COLETOR, 120.0, 5)
        assertEquals(1.0, p.picoTurbo!!.valor, 1e-9)
        assertEquals(4, p.picoTurbo.instanteMs)
        p = p.com(Pid.RPM, 0.0, 6).com(Pid.RPM, 900.0, 60_000)
        assertNotNull(p.picoTurbo, "parada curta continua o trajeto")
        p = p.com(Pid.RPM, 0.0, 60_001).com(Pid.RPM, 900.0, 180_000)
        assertNull(p.picoTurbo)
    }

    @Test fun `historico guarda 60 s e um ponto alem da borda`() {
        var p = Painel()
        for (t in 0..100_000L step 200) p = p.com(Pid.RPM, 1000.0, t)
        assertEquals(39_800, p.histRpm.first().instanteMs)
        assertEquals(100_000, p.histRpm.last().instanteMs)
    }

    @Test fun `acelerador usa pedal e cai para borboleta`() {
        val semPedal = Painel(aceitos = setOf(Pid.BORBOLETA)).com(Pid.BORBOLETA, 20.0, 1)
        assertEquals(Pid.BORBOLETA, semPedal.pidAcelerador)
        assertEquals(1, semPedal.histAcelerador.size)
        val comPedal = Painel(aceitos = setOf(Pid.BORBOLETA, Pid.PEDAL)).com(Pid.BORBOLETA, 20.0, 1)
        assertEquals(Pid.PEDAL, comPedal.pidAcelerador)
        assertTrue(comPedal.histAcelerador.isEmpty())
        assertNull(Painel(aceitos = emptySet()).pidAcelerador)
    }

    @Test fun `pid nao aceito some, desconhecido nao`() {
        assertTrue(Painel().existe(Pid.OLEO))
        assertFalse(Painel(aceitos = setOf(Pid.RPM)).existe(Pid.OLEO))
    }

    @Test fun `aquecimento so e avisado se o motor foi visto frio`() {
        assertNull(Painel().com(Pid.AGUA, 90.0, 1).aquecidoEmMs)
        val p = Painel().com(Pid.AGUA, 40.0, 1).com(Pid.AGUA, 75.0, 2).com(Pid.AGUA, 80.0, 3)
        assertEquals(2, assertNotNull(p.aquecidoEmMs))
    }

    @Test fun `nova partida nao apaga a faixa da agua ja lida`() {
        val p = Painel().com(Pid.AGUA, 27.0, 0).com(Pid.RPM, 0.0, 1).com(Pid.RPM, 900.0, 2)
        assertEquals(Faixa.FRIO, p.faixaAgua)
    }

    @Test fun `faixa de temperatura tem histerese`() {
        assertEquals(Faixa.FRIO, classificar(74.0, 75.0, 108.0, Faixa.FRIO))
        assertEquals(Faixa.IDEAL, classificar(74.0, 75.0, 108.0, Faixa.IDEAL))
        assertEquals(Faixa.IDEAL, classificar(107.0, 75.0, 108.0, Faixa.IDEAL))
        assertEquals(Faixa.QUENTE, classificar(107.0, 75.0, 108.0, Faixa.QUENTE))
        assertEquals(Faixa.FRIO, classificar(20.0, 75.0, 108.0, Faixa.QUENTE))
    }

    @Test fun `leitura envelhece conforme a prioridade`() {
        assertFalse(Leitura(Pid.RPM, 1.0, 0).velha(1_000))
        assertTrue(Leitura(Pid.RPM, 1.0, 0).velha(1_001))
        assertFalse(Leitura(Pid.AGUA, 1.0, 0).velha(10_000))
    }
}
