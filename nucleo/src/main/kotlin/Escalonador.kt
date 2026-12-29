package br.vrumeter.nucleo

/**
 * Decide o próximo PID, um por vez. RPM e coletor entram em todo ciclo; os de
 * frequência média se revezam; os lentos entram quando vence o intervalo.
 */
class Escalonador(aceitos: Set<Pid>) {
    private val altas = aceitos.filter { it.prioridade == Prioridade.ALTA }
    private val medias = aceitos.filter { it.prioridade == Prioridade.MEDIA }
        // Com o pedal disponível, a borboleta só gastaria tempo de leitura.
        .filterNot { it == Pid.BORBOLETA && Pid.PEDAL in aceitos }
    private val lentas = aceitos.filter { it.prioridade == Prioridade.BAIXA || it.prioridade == Prioridade.RARA }
    private val ultima = mutableMapOf<Pid, Long>()
    private val fila = ArrayDeque<Pid>()
    private var vezMedia = 0

    fun proximo(agoraMs: Long): Pid? {
        if (fila.isEmpty()) montarCiclo(agoraMs)
        return fila.removeFirstOrNull()?.also { ultima[it] = agoraMs }
    }

    private fun montarCiclo(agoraMs: Long) {
        fila += altas
        if (medias.isNotEmpty()) fila += medias[vezMedia++ % medias.size]
        // No máximo uma lenta por ciclo, a mais atrasada, para não furar o ritmo das rápidas.
        lentas.filter { agoraMs - (ultima[it] ?: Long.MIN_VALUE / 2) >= intervalo(it) }
            .minByOrNull { ultima[it] ?: Long.MIN_VALUE / 2 }
            ?.let { fila += it }
    }

    private fun intervalo(pid: Pid): Long = if (pid.prioridade == Prioridade.RARA) 10_000 else 3_000
}
