package br.vrumeter.nucleo

enum class Falha(val rotulo: String) {
    SEM_DADOS("sem dados"),
    INTERROMPIDA("interrompida"),
    SEM_CARRO("sem conexão com o carro"),
    RECUSADO("comando recusado pelo adaptador"),
    BARRAMENTO("erro no barramento"),
    SEM_RESPOSTA("sem resposta a tempo"),
    ILEGIVEL("resposta ilegível"),
}

/** RespostaElm do ELM327 já sem eco, avisos de busca e espaços. */
class RespostaElm(val linhas: List<String>, val falha: Falha?) {
    /** Dados do modo 01 para [codigo], uma entrada por módulo que respondeu com tamanho suficiente. */
    fun dados(codigo: Int, bytes: Int): List<IntArray> {
        val prefixo = "41%02X".format(codigo)
        return linhas.map { it.replace(" ", "") }
            .filter { it.startsWith(prefixo) && it.length >= prefixo.length + 2 * bytes && Hexa.matches(it) }
            .map { l -> IntArray(bytes) { i -> l.substring(4 + 2 * i, 6 + 2 * i).toInt(16) } }
    }

    /** Se há alguma linha de dados para esta pergunta, e não para outra. */
    fun responde(comando: Comando): Boolean = linhas.any { it.replace(" ", "").startsWith("41" + comando.texto.drop(2)) }

    /**
     * No 208, dois módulos respondem à carga, em ordem que se alterna, e um deles informa sempre
     * zero. Vale a maior. Nos outros PIDs repetidos os dois concordam, e vale o primeiro.
     */
    fun valor(pid: Pid): Double? = dados(pid.codigo, pid.bytes).map { pid.converter(it[0], it.getOrElse(1) { 0 }) }
        .let { if (pid == Pid.CARGA) it.maxOrNull() else it.firstOrNull() }

    /** Códigos aceitos no bloco que começa em [base], somando todos os módulos, ou null se não houve resposta. */
    fun suporte(base: Int): Set<Int>? = dados(base, 4).takeIf { it.isNotEmpty() }?.flatMapTo(sortedSetOf()) { b ->
        (0 until 32).filter { b[it / 8] and (0x80 shr it % 8) != 0 }.map { base + 1 + it }
    }

    companion object {
        private val Hexa = Regex("[0-9A-F]+")
        private val Avisos = Regex("^(SEARCHING\\.*|BUS INIT: ?\\.*(OK)?)")

        private val Falhas = listOf(
            "NO DATA" to Falha.SEM_DADOS,
            "STOPPED" to Falha.INTERROMPIDA,
            "UNABLE TO CONNECT" to Falha.SEM_CARRO,
            "ERROR" to Falha.BARRAMENTO,
            "BUS BUSY" to Falha.BARRAMENTO,
            "BUFFER FULL" to Falha.BARRAMENTO,
        )

        fun interpretar(bruto: String, comando: Comando): RespostaElm {
            val linhas = bruto.replace("\u0000", "").substringBefore('>').uppercase().split('\r', '\n')
                .map { it.trim().replace(Avisos, "").trim() }
                .filter { it.isNotEmpty() && it.replace(" ", "") != comando.texto }
            val falha = linhas.firstNotNullOfOrNull { l ->
                if (l == "?") Falha.RECUSADO else Falhas.firstOrNull { it.first in l }?.second
            }
            return RespostaElm(linhas, falha)
        }
    }
}
