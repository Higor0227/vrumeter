package br.vrumeter.nucleo

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

fun interface Relogio { fun agoraMs(): Long }

/** De onde vêm as leituras. As telas não sabem qual implementação está em uso. */
interface FonteDeDados {
    /** Verdadeiro quando os dados não vêm de um carro; a interface mostra um selo. */
    val simulada: Boolean

    /** PIDs que a fonte informa, ou null enquanto ainda não se sabe. */
    val pidsAceitos: StateFlow<Set<Pid>?>

    /** Leituras na ordem em que chegam. Coletar inicia a fonte, cancelar encerra. */
    val leituras: Flow<Leitura>
}
