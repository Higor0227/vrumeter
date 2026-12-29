package br.vrumeter.nucleo

/**
 * Refaz o painel de um trajeto gravado em qualquer instante, com as mesmas contas do ao vivo.
 * Não é uma [FonteDeDados]: assim o replay nunca entra na gravação nem para a leitura do carro.
 * Não é seguro para uso por duas corrotinas ao mesmo tempo.
 */
class Replay(private val leituras: List<Leitura>, simulada: Boolean, private val limites: Limites) {
    val duracaoMs: Long = leituras.lastOrNull()?.instanteMs ?: 0
    private val zero = Painel(simulada = simulada, aceitos = leituras.map { it.pid }.toSet(), referencia = referenciaInicial(leituras))
    // O painel é imutável, então guardar um a cada meio minuto deixa voltar no tempo barato.
    private val marcos = sortedMapOf(0 to zero)
    private var indice = 0
    private var painel = zero

    fun em(ms: Long): Painel {
        if (indice > 0 && leituras[indice - 1].instanteMs > ms) {
            indice = marcos.keys.last { it == 0 || leituras[it - 1].instanteMs <= ms }
            painel = marcos.getValue(indice)
        }
        while (indice < leituras.size && leituras[indice].instanteMs <= ms) {
            painel = painel.aplicar(leituras[indice++], limites)
            if (indice % 450 == 0) marcos[indice] = painel
        }
        return painel
    }
}
