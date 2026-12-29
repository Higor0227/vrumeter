package br.vrumeter.nucleo

/**
 * Referência inicial de um trajeto gravado: a primeira pressão atmosférica medida
 * vale também para o trecho anterior a ela.
 */
fun referenciaInicial(leituras: List<Leitura>): Referencia =
    leituras.firstOrNull { it.pid == Pid.ATMOSFERICA && it.valor in 50.0..110.0 }
        ?.let { Referencia(it.valor, OrigemReferencia.MEDIDA) } ?: Referencia.PADRAO

/** Foto do motor no instante de uma leitura, com a última leitura ainda válida de cada PID. */
class Quadro(
    val instanteMs: Long,
    /** Até a próxima leitura do mesmo PID, limitado à validade: buraco não conta como tempo medido. */
    val duracaoMs: Long,
    val turbo: Double?,
    private val valores: Map<Pid, Double>,
) {
    operator fun get(pid: Pid): Double? = valores[pid]
}

/** Um quadro por leitura de [gatilho]. PID ausente ou velho fica nulo, nunca zero. */
fun quadros(leituras: List<Leitura>, gatilho: Pid): List<Quadro> {
    val ultimas = arrayOfNulls<Leitura>(Pid.entries.size)
    var referencia = referenciaInicial(leituras)
    val proximo = LongArray(leituras.size)
    var seguinte = -1L
    for (i in leituras.indices.reversed()) if (leituras[i].pid == gatilho) {
        proximo[i] = seguinte
        seguinte = leituras[i].instanteMs
    }
    return buildList {
        leituras.forEachIndexed { i, nova ->
            referencia = atualizarReferencia(referencia, nova, ultimas[Pid.RPM.ordinal])
            ultimas[nova.pid.ordinal] = nova
            if (nova.pid != gatilho) return@forEachIndexed
            val validos = java.util.EnumMap<Pid, Double>(Pid::class.java)
            for (l in ultimas) if (l != null && !l.velha(nova.instanteMs)) validos[l.pid] = l.valor
            val duracao = if (proximo[i] < 0) 0 else (proximo[i] - nova.instanteMs).coerceIn(0, gatilho.prioridade.validadeMs)
            add(Quadro(nova.instanteMs, duracao, validos[Pid.COLETOR]?.let { turboBar(it, referencia) }, validos))
        }
    }
}
