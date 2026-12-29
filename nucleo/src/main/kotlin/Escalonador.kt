package br.vrumeter.nucleo

/**
 * Decide o próximo PID, um por vez. RPM e coletor entram em todo ciclo; os de
 * frequência média se revezam; os lentos entram quando vence o intervalo.
 */
class Escalonador(aceitos: Set<Pid>) {
    private val altas = aceitos.filter { it.prioridade == Prioridade.ALTA }
    private val medias: List<Pid>
    private val lentas = aceitos.filter { it.prioridade.intervaloMs != null }
    private val ultima = mutableMapOf<Pid, Long>()
    private val fila = ArrayDeque<Pid>()
    private var vezMedia = 0

    init {
        // Com o pedal disponível, a borboleta só gastaria tempo de leitura.
        val acelerador = listOf(Pid.PEDAL, Pid.BORBOLETA).firstOrNull { it in aceitos }
        val outras = aceitos.filter { it.prioridade == Prioridade.MEDIA && it != Pid.PEDAL && it != Pid.BORBOLETA }
        // O acelerador entra um ciclo sim, um não: a resposta do turbo depende dessa taxa.
        medias = when {
            acelerador == null -> outras
            outras.isEmpty() -> listOf(acelerador)
            else -> outras.flatMap { listOf(acelerador, it) }
        }
    }

    fun proximo(agoraMs: Long): Pid? {
        if (fila.isEmpty()) montarCiclo(agoraMs)
        return fila.removeFirstOrNull()?.also { ultima[it] = agoraMs }
    }

    private fun montarCiclo(agoraMs: Long) {
        fila += altas
        if (medias.isNotEmpty()) fila += medias[vezMedia++ % medias.size]
        // No máximo uma lenta por ciclo, a mais atrasada, para não furar o ritmo das rápidas.
        lentas.filter { agoraMs - (ultima[it] ?: Long.MIN_VALUE / 2) >= it.prioridade.intervaloMs!! }
            .maxByOrNull { atraso(it, agoraMs) }
            ?.let { fila += it }
    }

    /** Quantos intervalos já se passaram desde a última leitura. */
    private fun atraso(pid: Pid, agoraMs: Long): Double =
        ultima[pid]?.let { (agoraMs - it).toDouble() / pid.prioridade.intervaloMs!! } ?: Double.MAX_VALUE
}
