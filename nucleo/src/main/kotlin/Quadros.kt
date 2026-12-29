package br.vrumeter.nucleo

import java.util.EnumMap

/**
 * Referência inicial de um trajeto gravado: a primeira pressão atmosférica medida
 * vale também para o trecho anterior a ela.
 */
fun referenciaInicial(leituras: List<Leitura>): Referencia =
    leituras.firstOrNull { it.pid == Pid.ATMOSFERICA && it.valor in 50.0..110.0 }
        ?.let { Referencia(it.valor, OrigemReferencia.MEDIDA) } ?: Referencia.PADRAO

/**
 * Tira a carga zero lida com o motor girando. Até a versão 0.3.0 ela era gravada quando o módulo
 * que não mede carga respondia primeiro. Sem leitura é mais honesto que zero.
 */
fun semCargaFalsa(leituras: List<Leitura>): List<Leitura> {
    var girando = false
    return leituras.filter { l ->
        if (l.pid == Pid.RPM) girando = l.valor > 0
        !(l.pid == Pid.CARGA && l.valor == 0.0 && girando)
    }
}

/** Foto do motor no instante de uma leitura, com o que os outros PIDs marcavam por perto. */
class Quadro(
    val instanteMs: Long,
    /** Até a próxima leitura do mesmo PID, limitado à validade: buraco não conta como tempo medido. */
    val duracaoMs: Long,
    val turbo: Double?,
    private val valores: Map<Pid, Double>,
) {
    operator fun get(pid: Pid): Double? = valores[pid]
}

/** Distância máxima no tempo para juntar grandezas rápidas, como pressão e carga, num mesmo quadro. */
const val JUNTAR_MS = 500L

/**
 * Um quadro por leitura de [gatilho]. Grandezas rápidas entram com a leitura mais próxima no
 * tempo, antes ou depois, a no máximo [JUNTAR_MS]; as lentas, com a última ainda válida.
 * O que não tem leitura por perto fica nulo, nunca zero.
 */
fun quadros(leituras: List<Leitura>, gatilho: Pid): List<Quadro> {
    val porPid = EnumMap<Pid, MutableList<Leitura>>(Pid::class.java)
    for (l in leituras) porPid.getOrPut(l.pid) { mutableListOf() } += l
    val posicao = IntArray(Pid.entries.size)
    val gatilhos = porPid[gatilho].orEmpty()
    var referencia = referenciaInicial(leituras)
    var rpm: Leitura? = null
    var n = 0
    return buildList(gatilhos.size) {
        for (l in leituras) {
            referencia = atualizarReferencia(referencia, l, rpm)
            if (l.pid == Pid.RPM) rpm = l
            if (l.pid != gatilho) continue
            val agora = l.instanteMs
            val valores = EnumMap<Pid, Double>(Pid::class.java)
            for ((pid, serie) in porPid) {
                if (pid == gatilho) { valores[pid] = l.valor; continue }
                // Avança até a última leitura que não passa de agora.
                var i = posicao[pid.ordinal]
                while (i + 1 < serie.size && serie[i + 1].instanteMs <= agora) i++
                posicao[pid.ordinal] = i
                val antes = serie[i].takeIf { it.instanteMs <= agora }
                val rapida = pid.prioridade == Prioridade.ALTA || pid.prioridade == Prioridade.MEDIA
                val escolhida = if (rapida) {
                    val depois = if (antes == null) serie[i] else serie.getOrNull(i + 1)
                    listOfNotNull(antes, depois).minByOrNull { kotlin.math.abs(it.instanteMs - agora) }
                        ?.takeIf { kotlin.math.abs(it.instanteMs - agora) <= JUNTAR_MS }
                } else antes?.takeUnless { it.velha(agora) }
                if (escolhida != null) valores[pid] = escolhida.valor
            }
            val proximo = gatilhos.getOrNull(++n)
            val duracao = if (proximo == null) 0 else (proximo.instanteMs - agora).coerceIn(0, gatilho.prioridade.validadeMs)
            add(Quadro(agora, duracao, valores[Pid.COLETOR]?.let { turboBar(it, referencia) }, valores))
        }
    }
}
