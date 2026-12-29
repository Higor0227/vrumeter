package br.vrumeter.nucleo

import kotlin.test.Test
import kotlin.test.assertEquals

class MovimentoTest {
    private fun a(kmh: Double) = Painel().aplicar(Leitura(Pid.VELOCIDADE, kmh, 0))

    @Test fun `libera ate 5 km por hora e bloqueia acima`() {
        assertEquals(Acesso.LIBERADO, a(5.0).acesso(0, false))
        assertEquals(Acesso.EM_MOVIMENTO, a(6.0).acesso(0, false))
    }

    @Test fun `passageiro nao vence velocidade real`() = assertEquals(Acesso.EM_MOVIMENTO, a(40.0).acesso(0, true))

    @Test fun `sem velocidade conta como movimento ate o passageiro confirmar`() {
        val casos = listOf(Painel() to 0L, a(0.0) to 10_000L, a(0.0).copy(aceitos = setOf(Pid.RPM)) to 0L)
        for ((painel, agora) in casos) {
            assertEquals(Acesso.SEM_VELOCIDADE, painel.acesso(agora, false))
            assertEquals(Acesso.LIBERADO, painel.acesso(agora, true))
        }
    }
}
