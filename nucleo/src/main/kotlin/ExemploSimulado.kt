package br.vrumeter.nucleo

/** Diferenças inventadas entre trajetos de exemplo, para as telas de comparação terem o que mostrar. */
data class Variacao(val soproMaxKpa: Double = 110.0, val ambienteC: Double = 29.0, val tauSoproS: Double = 0.55)

/** Gera de uma vez as leituras de um trajeto simulado inteiro, no mesmo ritmo da fonte ao vivo. */
fun trajetoDeExemplo(variacao: Variacao = Variacao(), msPorLeitura: Long = 60): List<Leitura> {
    val motor = MotorSimulado(variacao = variacao)
    val escalonador = Escalonador(Pid.entries.toSet() - Pid.OLEO)
    val fim = (motor.inicioDaFase(TRAJETO_SIMULADO.lastIndex) * 1000).toLong()
    return (0..fim step msPorLeitura).mapNotNull { t ->
        motor.avancarAte(t / 1000.0)
        escalonador.proximo(t)?.let { Leitura(it, motor.valor(it), t) }
    }
}
