package br.vrumeter.nucleo

const val LIMITE_PARADO_KMH = 5.0

enum class Acesso { LIBERADO, EM_MOVIMENTO, SEM_VELOCIDADE }

/**
 * Análises e ajustes só com o carro parado. Sem velocidade confiável, conta como
 * em movimento, a menos que um passageiro confirme. A confirmação nunca vence uma
 * velocidade real acima do limite.
 */
fun Painel.acesso(agoraMs: Long, passageiroConfirmou: Boolean): Acesso {
    val velocidade = ultimas[Pid.VELOCIDADE]?.takeUnless { !existe(Pid.VELOCIDADE) || it.velha(agoraMs) }
    return when {
        velocidade != null && velocidade.valor <= LIMITE_PARADO_KMH -> Acesso.LIBERADO
        velocidade != null -> Acesso.EM_MOVIMENTO
        passageiroConfirmou -> Acesso.LIBERADO
        else -> Acesso.SEM_VELOCIDADE
    }
}
