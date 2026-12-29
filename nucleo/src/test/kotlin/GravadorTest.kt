package br.vrumeter.nucleo

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GravadorTest {
    private class Memoria : Armazem {
        val trajetos = mutableListOf<MutableList<Leitura>>()
        val fins = mutableMapOf<Long, Long>()
        override suspend fun abrir(inicioMs: Long): Long { trajetos += mutableListOf<Leitura>(); return trajetos.lastIndex.toLong() }
        override suspend fun gravar(trajeto: Long, leituras: List<Leitura>) { trajetos[trajeto.toInt()] += leituras }
        override suspend fun fechar(trajeto: Long, fimRelativoMs: Long) { fins[trajeto] = fimRelativoMs }
    }

    private val memoria = Memoria()
    private val gravador = Gravador(memoria)
    private suspend fun rpm(v: Double, t: Long) = gravador.receber(Leitura(Pid.RPM, v, t))

    @Test fun `so comeca com giro e leva o que veio logo antes`() = runTest {
        gravador.receber(Leitura(Pid.COLETOR, 90.0, 1_000))
        gravador.receber(Leitura(Pid.COLETOR, 94.0, 20_000))
        rpm(0.0, 20_100)
        assertTrue(memoria.trajetos.isEmpty())
        rpm(900.0, 21_000)
        gravador.tique(21_500)
        assertEquals(listOf(0L, 100L, 1_000L), memoria.trajetos.single().map { it.instanteMs })
        assertEquals(20_000, gravador.inicioMs.value)
    }

    @Test fun `parada curta nao divide, dois minutos sem giro encerram`() = runTest {
        rpm(900.0, 0)
        for (t in 1_000L..100_000 step 1_000) rpm(0.0, t)
        rpm(900.0, 101_000)
        assertNotNull(gravador.inicioMs.value)
        for (t in 102_000L..225_000 step 1_000) rpm(0.0, t)
        assertNull(gravador.inicioMs.value)
        assertEquals(mapOf(0L to 101_000L), memoria.fins)
        rpm(900.0, 230_000)
        assertEquals(2, memoria.trajetos.size)
    }

    @Test fun `fonte muda tambem encerra`() = runTest {
        rpm(900.0, 0)
        gravador.tique(119_999)
        assertTrue(memoria.fins.isEmpty())
        gravador.tique(120_000)
        assertEquals(1, memoria.fins.size)
    }

    @Test fun `depois de encerrar nada da fonte anterior entra no proximo trajeto`() = runTest {
        gravador.receber(Leitura(Pid.COLETOR, 50.0, 1_000))
        gravador.encerrar()
        rpm(900.0, 2_000)
        gravador.tique(2_100)
        assertEquals(listOf(Pid.RPM), memoria.trajetos.single().map { it.pid })
    }

    @Test fun `se o app morrer perde no maximo o ultimo segundo e uma leitura`() = runTest {
        for (t in 0L..60_000 step 60) {
            rpm(2_000.0, t)
            assertTrue(t - (memoria.trajetos[0].lastOrNull()?.instanteMs ?: 0) <= 1_060)
        }
    }

    @Test fun `desligar fecha o trajeto sem perder o que ja veio, e religar abre outro`() = runTest {
        for (t in 0L..5_000 step 100) rpm(900.0, t)
        gravador.ligar(false)
        for (t in 5_100L..9_000 step 100) rpm(900.0, t)
        assertNull(gravador.inicioMs.value)
        assertEquals(mapOf(0L to 5_000L), memoria.fins)
        assertEquals(51, memoria.trajetos.single().size)
        gravador.ligar(true)
        rpm(900.0, 9_100)
        gravador.tique(9_200)
        assertEquals(9_100, gravador.inicioMs.value)
        assertEquals(1, memoria.trajetos[1].size)
    }

    @Test fun `desligar fecha mesmo sem chegar leitura`() = runTest {
        rpm(900.0, 0)
        gravador.ligar(false)
        gravador.tique(500)
        assertEquals(1, memoria.fins.size)
    }

    @Test fun `comecando desligado nao grava nada`() = runTest {
        val g = Gravador(memoria, ligado = false)
        for (t in 0L..5_000 step 100) g.receber(Leitura(Pid.RPM, 900.0, t))
        g.tique(6_000)
        assertTrue(memoria.trajetos.isEmpty())
    }
}
