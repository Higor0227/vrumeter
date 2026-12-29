package br.vrumeter.nucleo

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Liga uma fonte qualquer ao painel que as telas observam e a quem mais quiser as leituras. */
class Telemetria(
    private val fonte: FonteDeDados,
    private val limites: () -> Limites = { Limites() },
    private val aoLer: suspend (Leitura) -> Unit = {},
) {
    private val _painel = MutableStateFlow(Painel(simulada = fonte.simulada))
    val painel: StateFlow<Painel> = _painel.asStateFlow()

    suspend fun executar(): Unit = coroutineScope {
        launch { fonte.pidsAceitos.collect { aceitos -> _painel.update { it.copy(aceitos = aceitos) } } }
        fonte.leituras.collect { leitura ->
            _painel.update { it.aplicar(leitura, limites()) }
            aoLer(leitura)
        }
    }
}
