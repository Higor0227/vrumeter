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
    /** Quando a água chegou à faixa ideal, tendo sido vista fria neste trajeto. */
    val aquecidoEmMs: Long? = null,
    val ultimoGiroMs: Long? = null,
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
            Pid.AGUA -> comUltima.comAgua(nova, limites)
            Pid.AR_ADMISSAO -> comUltima.copy(
                faixaAr = classificar(nova.valor, limites.arIdealC, limites.arQuenteC, faixaAr),
            )
            else -> comUltima
        }
    }

    private fun novoTrajeto() = copy(picoTurbo = null, aquecidoEmMs = null)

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

    private fun comAgua(nova: Leitura, limites: Limites): Painel {
        val faixa = classificar(nova.valor, limites.aguaIdealC, limites.aguaQuenteC, faixaAgua)
        val aqueceu = faixaAgua == Faixa.FRIO && faixa == Faixa.IDEAL
        return copy(faixaAgua = faixa, aquecidoEmMs = if (aqueceu) nova.instanteMs else aquecidoEmMs)
    }

    private fun List<Ponto>.mais(nova: Leitura) = mais(Ponto(nova.instanteMs, nova.valor))

    private fun List<Ponto>.mais(ponto: Ponto): List<Ponto> {
        // Guarda um ponto além da janela para a linha entrar pela borda esquerda.
        val corte = indexOfFirst { it.instanteMs >= ponto.instanteMs - JANELA_MS }.let { if (it < 0) size else it }
        return subList((corte - 1).coerceAtLeast(0), size) + ponto
    }

    companion object { const val JANELA_MS = 60_000L }
}
