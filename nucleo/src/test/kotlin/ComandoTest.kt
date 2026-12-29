package br.vrumeter.nucleo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Prova que só ajuste do adaptador e leitura do modo 01 saem do aplicativo. */
class ComandoTest {
    private val ajustes = setOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")
    // Escrito à mão, para o teste não depender da própria lista que verifica.
    private val leituras = setOf(
        "0100", "0120", "0140", "0104", "0105", "010B", "010C", "010D", "010E", "010F", "0111", "0133", "0142", "0149", "015C",
        "0106", "0107", "012F", "013C", "0146", "015E",
    )

    @Test fun `a lista e exatamente esta`() = assertEquals(ajustes + leituras, Comando.entries.map { it.texto }.toSet())

    @Test fun `todo par de modo e pid fora da lista e recusado`() {
        for (modo in 0..0xFF) {
            assertNull(Comando.permitir("%02X".format(modo)))
            for (pid in 0..0xFF) {
                val texto = "%02X%02X".format(modo, pid)
                assertEquals(texto in leituras, Comando.permitir(texto) != null, texto)
            }
        }
    }

    @Test fun `apagar falhas, escrever, codificar e acionar sao recusados`() {
        val proibidos = listOf(
            "04", "0400", "08", "0800", "1001", "1003", "1101", "14FFFFFF", "2701", "2E F190 00", "2EF19000", "2F000003", "3101FF00", "3D", "85", "3E00",
            "ATSH7E0", "ATMA", "ATPP0CSV23", "ATWM", "ATCRA", "ATBRD23", "ATSP6", "ATD", "ATWS", "AT", "STPX",
        )
        for (c in proibidos) assertNull(Comando.permitir(c), c)
    }

    @Test fun `comando permitido com qualquer coisa junto e recusado`() {
        for (base in ajustes + leituras) for (extra in listOf("\r", "\n", " ", "0", "1", ";", "\r04", "\r14FFFFFF", ">")) {
            assertNull(Comando.permitir(base + extra))
            assertNull(Comando.permitir(extra + base))
        }
        assertNull(Comando.permitir(""))
        assertNull(Comando.permitir("010c"))
        assertNull(Comando.permitir("atz"))
    }

    @Test fun `todo pid tem o seu comando`() {
        for (pid in Pid.entries) assertEquals("01%02X".format(pid.codigo), Comando.de(pid).texto)
    }
}
