package br.vrumeter.nucleo

const val CARGA_ALTA = 70.0

/** Instante de maior pressão absoluta x giro, um indício de vazão de ar. Não é medida de potência. */
data class Momento(val instanteMs: Long, val rpm: Double, val turbo: Double, val kmh: Double?)

data class Resumo(
    val duracaoMs: Long,
    val picoTurbo: Ponto?,
    val giroMax: Ponto?,
    /** Nulo quando o carro não informa a carga. */
    val cargaAltaMs: Long?,
    val maisForte: Momento?,
    /** Verdadeiro se a pressão atmosférica não foi medida em nenhum momento. */
    val zeroEstimado: Boolean,
    val medidas: Medidas = Medidas(),
)

fun resumir(leituras: List<Leitura>, duracaoMs: Long): Resumo {
    val girando = quadros(leituras, Pid.COLETOR).filter { (it[Pid.RPM] ?: 0.0) > 0 }
    val comCarga = quadros(leituras, Pid.CARGA)
    var rpm: Leitura? = null
    var referencia = referenciaInicial(leituras)
    for (l in leituras) {
        referencia = atualizarReferencia(referencia, l, rpm)
        if (l.pid == Pid.RPM) rpm = l
    }
    return Resumo(
        duracaoMs = duracaoMs,
        picoTurbo = girando.filter { it.turbo != null }.maxByOrNull { it.turbo!! }?.let { Ponto(it.instanteMs, it.turbo!!) },
        giroMax = leituras.filter { it.pid == Pid.RPM && it.valor > 0 }.maxByOrNull { it.valor }
            ?.let { Ponto(it.instanteMs, it.valor) },
        cargaAltaMs = if (comCarga.isEmpty()) null
        else comCarga.filter { it[Pid.CARGA]!! >= CARGA_ALTA && (it[Pid.RPM] ?: 0.0) > 0 }.sumOf { it.duracaoMs },
        maisForte = girando.maxByOrNull { it[Pid.COLETOR]!! * it[Pid.RPM]!! }
            ?.let { Momento(it.instanteMs, it[Pid.RPM]!!, it.turbo!!, it[Pid.VELOCIDADE]) },
        zeroEstimado = referencia.origem == OrigemReferencia.ESTIMADA,
        medidas = medir(leituras),
    )
}
