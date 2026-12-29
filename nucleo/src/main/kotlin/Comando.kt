package br.vrumeter.nucleo

/**
 * Lista fechada de tudo o que o Vrumeter pode enviar ao adaptador: ajustes do próprio
 * ELM327 e leitura de dados atuais (modo 01). Por ser um enum, nenhum outro comando
 * pode ser criado em tempo de execução, e [Canal] só aceita este tipo.
 *
 * Nunca acrescentar outro modo aqui: apagar falhas, escrever, codificar e acionar estão proibidos.
 */
enum class Comando(val texto: String) {
    REINICIAR("ATZ"),
    SEM_ECO("ATE0"),
    SEM_QUEBRA("ATL0"),
    SEM_ESPACOS("ATS0"),
    SEM_CABECALHO("ATH0"),
    PROTOCOLO_AUTOMATICO("ATSP0"),
    SUPORTE_00("0100"),
    SUPORTE_20("0120"),
    SUPORTE_40("0140"),
    LER_CARGA("0104"),
    LER_AGUA("0105"),
    LER_COLETOR("010B"),
    LER_RPM("010C"),
    LER_VELOCIDADE("010D"),
    LER_AVANCO("010E"),
    LER_AR_ADMISSAO("010F"),
    LER_BORBOLETA("0111"),
    LER_ATMOSFERICA("0133"),
    LER_VOLTAGEM("0142"),
    LER_PEDAL("0149"),
    LER_OLEO("015C"),
    LER_CONSUMO("015E"),
    LER_MISTURA_CURTA("0106"),
    LER_MISTURA_LONGA("0107"),
    LER_TANQUE("012F"),
    LER_AR_EXTERNO("0146"),
    LER_CATALISADOR("013C");

    companion object {
        val configuracao = listOf(SEM_ECO, SEM_QUEBRA, SEM_ESPACOS, SEM_CABECALHO, PROTOCOLO_AUTOMATICO)

        private val porTexto = entries.associateBy { it.texto }

        /** O comando com exatamente este texto, ou null: tudo que está fora da lista é recusado. */
        fun permitir(texto: String): Comando? = porTexto[texto]

        fun de(pid: Pid): Comando =
            checkNotNull(permitir("01%02X".format(pid.codigo))) { "$pid não está na lista de comandos" }
    }
}
