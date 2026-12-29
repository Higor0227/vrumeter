package br.vrumeter.nucleo

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Repete o trajeto simulado em tempo real, entregando um PID por vez, no ritmo
 * de um adaptador comum. O óleo fica de fora para exercitar o PID ausente.
 */
class FonteSimulada(
    private val relogio: Relogio,
    private val msPorLeitura: Long = 60,
    private val inicioS: Double = 0.0,
) : FonteDeDados {
    override val simulada = true
    override val pidsAceitos: StateFlow<Set<Pid>?> = MutableStateFlow(Pid.entries.toSet() - Pid.OLEO).asStateFlow()

    private val _fase = MutableStateFlow("")
    val fase: StateFlow<String> = _fase.asStateFlow()
    private val saltos = AtomicInteger(0)

    private val _estacionada = MutableStateFlow(false)
    /** Carro parado com o motor desligado, e a simulação esperando para continuar. */
    val estacionada: StateFlow<Boolean> = _estacionada.asStateFlow()
    fun estacionar(sim: Boolean) { _estacionada.value = sim }

    /** Adianta a simulação até o começo do próximo trecho. */
    fun pularTrecho() { saltos.incrementAndGet() }

    override val leituras: Flow<Leitura> = flow {
        val escalonador = Escalonador(pidsAceitos.value!!)
        var motor = MotorSimulado().apply { avancarAte(inicioS) }
        var anterior = relogio.agoraMs()
        while (true) {
            delay(msPorLeitura)
            val agora = relogio.agoraMs()
            val parada = _estacionada.value
            if (!parada) motor.avancarAte(motor.tempoS + (agora - anterior) / 1000.0)
            anterior = agora
            repeat(saltos.getAndSet(0)) { motor.avancarAte(motor.inicioDaFase(motor.indiceFase + 1)) }
            if (motor.terminou) motor = MotorSimulado()
            _fase.value = if (parada) "ESTACIONADO" else motor.fase.nome
            escalonador.proximo(agora)?.let { emit(Leitura(it, if (parada) motor.valorDesligado(it) else motor.valor(it), agora)) }
        }
    }
}
