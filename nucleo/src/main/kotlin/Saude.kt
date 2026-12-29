package br.vrumeter.nucleo

import kotlin.math.abs

/** Sinais acompanhados de um trajeto para o outro. [folga] é o quanto variar sem chamar atenção. */
enum class Sinal(val folga: Double, val valor: (Medidas) -> Double?) {
    MISTURA(5.0, { it.misturaPct }),
    VOLTAGEM(0.3, { it.voltagemV }),
    AGUA(5.0, { it.aguaC }),
    // Trajeto curto nem aquece o óleo, e a máxima dele não diz nada sobre o motor.
    OLEO(10.0, { m -> m.oleoMaxC?.takeIf { it >= 70 } }),
}

enum class Situacao { SEM_LEITURA, APRENDENDO, NORMAL, FORA }

data class Saude(
    val sinal: Sinal,
    val situacao: Situacao,
    val atual: Double?,
    /** Faixa em que este carro costuma ficar, ou null enquanto aprende. */
    val normal: ClosedFloatingPointRange<Double>?,
    val historico: List<Double>,
)

/** Trajetos anteriores necessários para dizer o que é normal neste carro. */
const val TRAJETOS_PARA_APRENDER = 5

/**
 * Compara o trajeto mais recente com o costume do próprio carro, não com um valor de fábrica.
 * [medidas] vem do mais antigo ao mais novo. Usa a mediana e o desvio mediano, que um trajeto
 * estranho no meio do histórico não consegue puxar.
 */
fun avaliarSaude(medidas: List<Medidas>): List<Saude> = Sinal.entries.map { s ->
    val valores = medidas.mapNotNull(s.valor)
    val atual = valores.lastOrNull() ?: return@map Saude(s, Situacao.SEM_LEITURA, null, null, emptyList())
    val antes = valores.dropLast(1).takeLast(30)
    if (antes.size < TRAJETOS_PARA_APRENDER) return@map Saude(s, Situacao.APRENDENDO, atual, null, valores)
    val centro = mediana(antes)!!
    val folga = maxOf(s.folga, 4.5 * mediana(antes.map { abs(it - centro) })!!)
    val normal = centro - folga..centro + folga
    Saude(s, if (atual in normal) Situacao.NORMAL else Situacao.FORA, atual, normal, antes.takeLast(19) + atual)
}
