package br.vrumeter.nucleo

/** Um pedaço do trajeto no desenho. Null onde não houve leitura: o traço falha, não inventa. */
data class Fatia(val rpm: Double, val turboMin: Double, val turboMax: Double)

/** Divide o trajeto em [quantas] partes iguais de tempo. O mesmo trajeto dá sempre o mesmo desenho. */
fun impressaoDigital(leituras: List<Leitura>, quantas: Int = 360): List<Fatia?> {
    val q = quadros(leituras, Pid.COLETOR).filter { it.turbo != null && (it[Pid.RPM] ?: 0.0) > 0 }
    if (q.isEmpty()) return emptyList()
    val inicio = q.first().instanteMs
    val total = (q.last().instanteMs - inicio + 1).coerceAtLeast(1)
    val grupos = q.groupBy { ((it.instanteMs - inicio) * quantas / total).toInt() }
    // Trajeto curto tem menos leituras que fatias; a leitura anterior vale até a próxima, se ainda for atual.
    var ultimo: Quadro? = null
    return List(quantas) { i ->
        val g = grupos[i]
        if (g != null) { ultimo = g.last(); Fatia(g.map { it[Pid.RPM]!! }.average(), g.minOf { it.turbo!! }, g.maxOf { it.turbo!! }) }
        else ultimo?.takeIf { inicio + i * total / quantas - it.instanteMs <= Pid.COLETOR.prioridade.validadeMs }
            ?.let { Fatia(it[Pid.RPM]!!, it.turbo!!, it.turbo) }
    }
}
