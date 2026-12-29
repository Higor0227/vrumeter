package br.vrumeter.nucleo

import kotlinx.coroutines.channels.ReceiveChannel

/** Ligação aberta com o adaptador. Só aceita [Comando], então texto livre não chega ao carro. */
interface Canal {
    suspend fun enviar(comando: Comando)

    /** Texto recebido, nos pedaços em que chegar. Fecha com IOException quando a ligação cai. */
    val recebido: ReceiveChannel<String>
}

interface Conector {
    /** Abre a ligação, executa [bloco] e fecha sempre, inclusive em erro e cancelamento. */
    suspend fun usar(bloco: suspend (Canal) -> Unit)
}
