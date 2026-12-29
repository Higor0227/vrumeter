package br.vrumeter.nucleo

/**
 * Valores iniciais escolhidos para o Vrumeter. NÃO são limites oficiais da Peugeot.
 */
data class Limites(
    val aguaIdealC: Double = 75.0,
    val aguaQuenteC: Double = 108.0,
    val arIdealC: Double = 15.0,
    val arQuenteC: Double = 60.0,
    /** O óleo esquenta mais devagar que a água e é ele que libera o motor. */
    val oleoProntoC: Double = 75.0,
    val voltagemBaixa: Double = 11.8,
    val voltagemAlta: Double = 15.2,
    val giroAlerta: Double = 6_200.0,
    val giroCorte: Double = 6_500.0,
)

enum class Faixa { FRIO, IDEAL, QUENTE }

/** A histerese evita que o estado fique piscando em cima do limite. */
fun classificar(valor: Double, ideal: Double, quente: Double, anterior: Faixa?, histerese: Double = 2.0): Faixa {
    val pisoIdeal = if (anterior == Faixa.IDEAL || anterior == Faixa.QUENTE) ideal - histerese else ideal
    val pisoQuente = if (anterior == Faixa.QUENTE) quente - histerese else quente
    return when {
        valor >= pisoQuente -> Faixa.QUENTE
        valor >= pisoIdeal -> Faixa.IDEAL
        else -> Faixa.FRIO
    }
}

enum class Alerta(val texto: String) {
    AGUA_QUENTE("ÁGUA QUENTE"),
    VOLTAGEM_BAIXA("VOLTAGEM BAIXA"),
    VOLTAGEM_ALTA("VOLTAGEM ALTA"),
    AR_QUENTE("AR QUENTE"),
}

/** Alertas em vigor. Leitura velha não gera alerta: a tela já a marca como velha. */
fun Painel.alertas(limites: Limites, agoraMs: Long): Set<Alerta> = buildSet {
    fun atual(pid: Pid) = ultimas[pid]?.takeUnless { it.velha(agoraMs) }?.valor
    if (atual(Pid.AGUA) != null && faixaAgua == Faixa.QUENTE) add(Alerta.AGUA_QUENTE)
    if (atual(Pid.AR_ADMISSAO) != null && faixaAr == Faixa.QUENTE) add(Alerta.AR_QUENTE)
    val volts = atual(Pid.VOLTAGEM)
    // Com o motor parado, a bateria sozinha fica naturalmente mais baixa.
    if (volts != null && (atual(Pid.RPM) ?: 0.0) > 500) {
        if (volts < limites.voltagemBaixa) add(Alerta.VOLTAGEM_BAIXA)
        if (volts > limites.voltagemAlta) add(Alerta.VOLTAGEM_ALTA)
    }
}
