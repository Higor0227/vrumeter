package br.vrumeter.nucleo

data class Ponto(val instanteMs: Long, val valor: Double)

/** Tudo o que as telas ao dirigir precisam. Imutável: cada leitura gera outro painel. */
data class Painel(
    val simulada: Boolean = false,
    val aceitos: Set<Pid>? = null,
    val ultimas: Map<Pid, Leitura> = emptyMap(),
    val referencia: Referencia = Referencia.PADRAO,
    val turbo: Ponto? = null,
    val picoTurbo: Ponto? = null,
    val faixaAgua: Faixa? = null,
    val faixaAr: Faixa? = null,
    /** Água e óleo já quentes o bastante para exigir do motor. Null sem leitura da água. */
    val pronto: Boolean? = null,
    /** Quando ficou [pronto], tendo sido visto frio neste trajeto. */
    val aquecidoEmMs: Long? = null,
    val ultimoGiroMs: Long? = null,
    /** Somados desde a partida, ou desde que o app abriu. Null enquanto o carro não informou. */
    val distanciaKm: Double? = null,
    val litros: Double? = null,
    val histTurbo: List<Ponto> = emptyList(),
    val histRpm: List<Ponto> = emptyList(),
    val histAcelerador: List<Ponto> = emptyList(),
) {
    /** PID do acelerador em uso: pedal se houver, senão borboleta. */
    val pidAcelerador: Pid?
        get() = when {
            existe(Pid.PEDAL) -> Pid.PEDAL
            existe(Pid.BORBOLETA) -> Pid.BORBOLETA
            else -> null
        }

    /** Falso só quando o carro já disse que não informa o PID. */
    fun existe(pid: Pid): Boolean = aceitos == null || pid in aceitos

    fun aplicar(nova: Leitura, limites: Limites = Limites()): Painel {
        val rpmAntes = ultimas[Pid.RPM]
        val girou = nova.pid == Pid.RPM && nova.valor > 0
        // Mesmo critério do gravador: desligar por menos de 2 minutos não começa outro trajeto.
        val trajetoNovo = girou && ultimoGiroMs != null && nova.instanteMs - ultimoGiroMs >= ESPERA_FIM_MS
        val base = (if (trajetoNovo) novoTrajeto() else this).let { if (girou) it.copy(ultimoGiroMs = nova.instanteMs) else it }
        val comUltima = base.copy(
            ultimas = base.ultimas + (nova.pid to nova),
            referencia = atualizarReferencia(base.referencia, nova, rpmAntes),
        )
        return when (nova.pid) {
            Pid.COLETOR -> comUltima.comTurbo(nova)
            Pid.RPM -> comUltima.copy(histRpm = comUltima.histRpm.mais(nova))
            comUltima.pidAcelerador -> comUltima.copy(histAcelerador = comUltima.histAcelerador.mais(nova))
            Pid.AGUA -> comUltima.copy(faixaAgua = classificar(nova.valor, limites.aguaIdealC, limites.aguaQuenteC, faixaAgua)).comPronto(nova.instanteMs, limites)
            Pid.OLEO -> comUltima.comPronto(nova.instanteMs, limites)
            Pid.VELOCIDADE -> comUltima.copy(distanciaKm = (base.distanciaKm ?: 0.0) + porHora(ultimas[Pid.VELOCIDADE], nova))
            Pid.CONSUMO -> comUltima.copy(litros = (base.litros ?: 0.0) + porHora(ultimas[Pid.CONSUMO], nova))
            Pid.AR_ADMISSAO -> comUltima.copy(
                faixaAr = classificar(nova.valor, limites.arIdealC, limites.arQuenteC, faixaAr),
            )
            else -> comUltima
        }
    }

    private fun novoTrajeto() = copy(picoTurbo = null, aquecidoEmMs = null, distanciaKm = null, litros = null)

    private fun comTurbo(nova: Leitura): Painel {
        val ponto = Ponto(nova.instanteMs, turboBar(nova.valor, referencia))
        // Com o motor parado o coletor lê a atmosfera, e isso não é pico do trajeto.
        val girando = (ultimas[Pid.RPM]?.valor ?: 0.0) > 0
        val superou = girando && ponto.valor > (picoTurbo?.valor ?: Double.NEGATIVE_INFINITY)
        return copy(
            turbo = ponto,
            picoTurbo = if (superou) ponto else picoTurbo,
            histTurbo = histTurbo.mais(ponto),
        )
    }

    private fun comPronto(agoraMs: Long, limites: Limites): Painel {
        val agua = faixaAgua ?: return this
        // Sem óleo informado, vale só a água.
        val piso = if (pronto == true) limites.oleoProntoC - 2 else limites.oleoProntoC
        val agora = agua != Faixa.FRIO && (ultimas[Pid.OLEO]?.let { it.valor >= piso } ?: true)
        return copy(pronto = agora, aquecidoEmMs = if (pronto == false && agora) agoraMs else aquecidoEmMs)
    }

    private fun List<Ponto>.mais(nova: Leitura) = mais(Ponto(nova.instanteMs, nova.valor))

    private fun List<Ponto>.mais(ponto: Ponto): List<Ponto> {
        // Guarda um ponto além da janela para a linha entrar pela borda esquerda.
        val corte = indexOfFirst { it.instanteMs >= ponto.instanteMs - JANELA_MS }.let { if (it < 0) size else it }
        return subList((corte - 1).coerceAtLeast(0), size) + ponto
    }

    companion object { const val JANELA_MS = 60_000L }
}
