package br.vrumeter.nucleo

import kotlin.math.abs
import kotlin.math.floor

// ---------- Mapa do turbo ----------

/** Tempo e carga acumulados por célula de RPM x pressão. */
class MapaTurbo private constructor(private val tempo: LongArray, private val cargaTempo: DoubleArray, private val tempoComCarga: LongArray) {
    constructor() : this(LongArray(COLUNAS * LINHAS), DoubleArray(COLUNAS * LINHAS), LongArray(COLUNAS * LINHAS))

    fun tempoMs(coluna: Int, linha: Int) = tempo[linha * COLUNAS + coluna]

    /** Média ponderada pelo tempo, ou null se a célula não tem carga medida. */
    fun cargaMedia(coluna: Int, linha: Int): Double? =
        (linha * COLUNAS + coluna).let { if (tempoComCarga[it] == 0L) null else cargaTempo[it] / tempoComCarga[it] }

    val totalMs get() = tempo.sum()
    val maiorTempoMs get() = tempo.max()

    operator fun plus(outro: MapaTurbo) = MapaTurbo(
        LongArray(tempo.size) { tempo[it] + outro.tempo[it] },
        DoubleArray(tempo.size) { cargaTempo[it] + outro.cargaTempo[it] },
        LongArray(tempo.size) { tempoComCarga[it] + outro.tempoComCarga[it] },
    )

    companion object {
        const val RPM_INICIO = 500.0
        const val RPM_PASSO = 500.0
        const val COLUNAS = 13
        const val BAR_INICIO = -0.8
        const val BAR_PASSO = 0.2
        const val LINHAS = 11

        fun de(leituras: List<Leitura>): MapaTurbo = MapaTurbo().apply {
            for (q in quadros(leituras, Pid.COLETOR)) {
                val rpm = q[Pid.RPM] ?: continue
                val turbo = q.turbo ?: continue
                if (rpm < RPM_INICIO) continue
                // Fora da grade, conta na célula da borda.
                val coluna = floor((rpm - RPM_INICIO) / RPM_PASSO).toInt().coerceIn(0, COLUNAS - 1)
                val linha = floor((turbo - BAR_INICIO) / BAR_PASSO + 1e-9).toInt().coerceIn(0, LINHAS - 1)
                val i = linha * COLUNAS + coluna
                tempo[i] += q.duracaoMs
                q[Pid.CARGA]?.let { cargaTempo[i] += it * q.duracaoMs; tempoComCarga[i] += q.duracaoMs }
            }
        }
    }
}

// ---------- CVT ----------

data class PontoCvt(val kmh: Double, val rpm: Double, val carga: Double?)

fun pontosCvt(leituras: List<Leitura>): List<PontoCvt> = quadros(leituras, Pid.VELOCIDADE).mapNotNull { q ->
    val kmh = q[Pid.VELOCIDADE]!!
    val rpm = q[Pid.RPM] ?: return@mapNotNull null
    if (kmh <= 0 || rpm <= 0) null else PontoCvt(kmh, rpm, q[Pid.CARGA])
}

// ---------- Resposta do turbo ----------

/** Tempo entre pisar e a pressão chegar a [alvoBar], com a incerteza das leituras espaçadas. */
data class Resposta(
    val instanteMs: Long,
    val rpmInicial: Double,
    val alvoBar: Double,
    val tempoS: Double,
    val incertezaS: Double,
)

data class RespostaTurbo(
    val eventos: List<Resposta>,
    /** Pisadas encontradas cuja taxa de leitura não permite um número honesto. */
    val descartadasPorTaxa: Int,
    /** PID do acelerador usado, ou null se o carro não informa nenhum. */
    val acelerador: Pid?,
    /** Intervalo típico entre leituras do acelerador, em ms. */
    val intervaloAceleradorMs: Long?,
)

/** Acima disso a dúvida é grande demais perto do tempo que se quer medir. */
const val INCERTEZA_MAXIMA_S = 0.4

/**
 * Procura pisadas rápidas e mantidas, contadas a partir do repouso do pedal, e mede até 80% da
 * maior pressão dos 4 s seguintes. O repouso não é zero: no 208 o pedal solto marca 7,8%, e com
 * 48% a carga já chega a 100%. A pisada começa quando o pedal sai do repouso, não quando chega
 * ao fundo. Os dois instantes só são conhecidos dentro do intervalo
 * entre duas leituras, e daí sai a incerteza.
 */
fun respostaTurbo(leituras: List<Leitura>): RespostaTurbo {
    val acelerador = listOf(Pid.PEDAL, Pid.BORBOLETA).firstOrNull { p -> leituras.any { it.pid == p } }
        ?: return RespostaTurbo(emptyList(), 0, null, null)
    val pedal = leituras.filter { it.pid == acelerador }
    val pressao = quadros(leituras, Pid.COLETOR).filter { it.turbo != null }
    val intervalo = pedal.zipWithNext { a, b -> b.instanteMs - a.instanteMs }.sorted().let { it.getOrNull(it.size / 2) }
    val repouso = pedal.minOf { it.valor }
    val eventos = mutableListOf<Resposta>()
    var descartadas = 0
    var solto: Leitura? = null
    var saida: Leitura? = null
    for ((i, p) in pedal.withIndex()) {
        if (p.valor < repouso + 10) { solto = p; saida = null; continue }
        val antes = solto ?: continue
        val saiu = saida ?: p.also { saida = it }
        if (p.valor < repouso + 25) continue
        solto = null
        // Pisada gradual mediria o pé do motorista, não o turbo. Uma leitura no meio do curso é normal.
        if (p.instanteMs - antes.instanteMs > 2.5 * intervalo!!) continue
        val fim = pedal.drop(i).takeWhile { it.valor >= repouso + 20 }.last().instanteMs.coerceAtMost(p.instanteMs + 4_000)
        if (fim - p.instanteMs < 1_000) continue
        val janela = pressao.filter { it.instanteMs in antes.instanteMs..fim }
        val inicio = pressao.lastOrNull { it.instanteMs <= antes.instanteMs } ?: janela.firstOrNull() ?: continue
        val alvo = 0.8 * (janela.maxOfOrNull { it.turbo!! } ?: continue)
        // Sem subida clara de pressão positiva não há o que medir.
        if (alvo < 0.24 || inicio.turbo!! > alvo - 0.2) continue
        val chegou = janela.first { it.turbo!! >= alvo }
        val abaixo = pressao.last { it.instanteMs < chegou.instanteMs }
        val minimo = (abaixo.instanteMs - saiu.instanteMs).coerceAtLeast(0) / 1000.0
        val maximo = (chegou.instanteMs - antes.instanteMs) / 1000.0
        val incerteza = (maximo - minimo) / 2
        if (incerteza > INCERTEZA_MAXIMA_S) { descartadas++; continue }
        eventos += Resposta(p.instanteMs, inicio[Pid.RPM] ?: continue, alvo, (maximo + minimo) / 2, incerteza)
    }
    return RespostaTurbo(eventos, descartadas, acelerador, intervalo)
}

// ---------- Calor na admissão ----------

data class SeriesCalor(val ar: List<Ponto>, val turbo: List<Ponto>, val avanco: List<Ponto>, val externo: List<Ponto> = emptyList()) {
    /** Quanto o ar da admissão passou do ar de fora, em média. O resto é calor do dia. */
    val acimaDoExternoC: Double?
        get() = if (ar.isEmpty() || externo.isEmpty()) null else ar.map { it.valor }.average() - externo.map { it.valor }.average()
}

fun seriesCalor(leituras: List<Leitura>) = SeriesCalor(
    ar = leituras.filter { it.pid == Pid.AR_ADMISSAO }.map { Ponto(it.instanteMs, it.valor) },
    turbo = quadros(leituras, Pid.COLETOR).mapNotNull { q -> q.turbo?.let { Ponto(q.instanteMs, it) } },
    avanco = leituras.filter { it.pid == Pid.AVANCO }.map { Ponto(it.instanteMs, it.valor) },
    externo = leituras.filter { it.pid == Pid.AR_EXTERNO }.map { Ponto(it.instanteMs, it.valor) },
)

/** Reduz a série guardando o menor e o maior de cada faixa de tempo, para nenhum pico sumir do gráfico. */
fun reduzir(pontos: List<Ponto>, faixas: Int): List<Ponto> {
    if (pontos.size <= faixas * 2) return pontos
    val inicio = pontos.first().instanteMs
    val largura = (pontos.last().instanteMs - inicio) / faixas + 1
    return pontos.groupBy { (it.instanteMs - inicio) / largura }.values.flatMap { g ->
        listOf(g.minBy { it.valor }, g.maxBy { it.valor }).distinct().sortedBy { it.instanteMs }
    }
}

// ---------- Comparar ----------

/** Pressão média por faixa de giro, só com carga alta, e quanto tempo sustenta cada valor. */
data class FaixaGiro(val rpmCentro: Double, val turboMedio: Double, val tempoMs: Long)

data class LadoComparado(
    val trajetos: Int,
    val duracaoMs: Long,
    val curva: List<FaixaGiro>,
    val picoTurbo: Double?,
    val giroMax: Double?,
    val cargaAltaPct: Double?,
    val arMedioC: Double?,
    /** Mediana dos tempos de resposta e quantas medições há por trás dela. */
    val respostaS: Double?,
    val respostas: Int,
    val zeroEstimado: Boolean,
)

/** Faixas com menos tempo que isso não entram na curva. */
const val TEMPO_MINIMO_FAIXA_MS = 1_000L

fun compararLado(trajetos: List<Pair<List<Leitura>, Resumo>>): LadoComparado {
    val soma = sortedMapOf<Int, Pair<Double, Long>>()
    val ares = mutableListOf<Double>()
    val respostas = mutableListOf<Double>()
    for ((leituras, _) in trajetos) {
        for (q in quadros(leituras, Pid.COLETOR)) {
            val rpm = q[Pid.RPM] ?: continue
            if ((q[Pid.CARGA] ?: continue) < CARGA_ALTA) continue
            val faixa = floor(rpm / 500).toInt()
            val (s, t) = soma[faixa] ?: (0.0 to 0L)
            soma[faixa] = s + q.turbo!! * q.duracaoMs to t + q.duracaoMs
        }
        leituras.filter { it.pid == Pid.AR_ADMISSAO }.mapTo(ares) { it.valor }
        respostaTurbo(leituras).eventos.mapTo(respostas) { it.tempoS }
    }
    val resumos = trajetos.map { it.second }
    val duracao = resumos.sumOf { it.duracaoMs }
    val cargas = resumos.filter { it.cargaAltaMs != null }
    return LadoComparado(
        trajetos = trajetos.size,
        duracaoMs = duracao,
        curva = soma.filter { it.value.second >= TEMPO_MINIMO_FAIXA_MS }
            .map { (f, v) -> FaixaGiro(f * 500 + 250.0, v.first / v.second, v.second) },
        picoTurbo = resumos.mapNotNull { it.picoTurbo?.valor }.maxOrNull(),
        giroMax = resumos.mapNotNull { it.giroMax?.valor }.maxOrNull(),
        cargaAltaPct = cargas.sumOf { it.duracaoMs }.takeIf { it > 0 }?.let { t -> cargas.sumOf { it.cargaAltaMs!! } * 100.0 / t },
        arMedioC = ares.takeIf { it.isNotEmpty() }?.average(),
        respostaS = mediana(respostas),
        respostas = respostas.size,
        zeroEstimado = resumos.any { it.zeroEstimado },
    )
}

fun mediana(valores: List<Double>): Double? = valores.sorted().let {
    when {
        it.isEmpty() -> null
        it.size % 2 == 1 -> it[it.size / 2]
        else -> (it[it.size / 2 - 1] + it[it.size / 2]) / 2
    }
}

/** Leitura mais próxima de um instante, para o cursor dos gráficos. */
fun maisProximo(pontos: List<Ponto>, instanteMs: Long): Ponto? = pontos.minByOrNull { abs(it.instanteMs - instanteMs) }
