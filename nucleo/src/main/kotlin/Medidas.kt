package br.vrumeter.nucleo

/** O que um trajeto deixa para consumo, saúde e recordes. Nulo é o que o carro não informou ou não dá para confiar. */
data class Medidas(
    val distanciaKm: Double? = null,
    val litros: Double? = null,
    /** Soma das correções curta e longa, com o motor quente. */
    val misturaPct: Double? = null,
    val voltagemV: Double? = null,
    val aguaC: Double? = null,
    val oleoMaxC: Double? = null,
    val respostaS: Double? = null,
    val respostaDuvidaS: Double? = null,
    val potenciaCv: Double? = null,
) {
    val kmPorLitro: Double? get() = kmPorLitro(distanciaKm, litros)
}

/**
 * Estimativa: gasolina brasileira com cerca de 29 MJ por litro e 30% de rendimento sob carga.
 * O rendimento real varia, então o número serve para comparar trajetos, não como medida.
 */
const val CV_POR_LITRO_HORA = 3.3

/** Com pouca carga o rendimento cai muito, e a conta não vale. */
const val CARGA_PARA_POTENCIA = 60.0

fun potenciaCv(litrosHora: Double, carga: Double?): Double? =
    if (carga == null || carga < CARGA_PARA_POTENCIA) null else litrosHora * CV_POR_LITRO_HORA

/** Null com distância ou gasto pequenos demais para uma média que signifique algo. */
fun kmPorLitro(km: Double?, litros: Double?): Double? =
    if (km == null || litros == null || km < 0.5 || litros < 0.02) null else km / litros

/** Quanto se somou de [antes] até [nova] numa grandeza por hora. Buraco maior que a validade não conta. */
fun porHora(antes: Leitura?, nova: Leitura): Double {
    val ms = nova.instanteMs - (antes ?: return 0.0).instanteMs
    return if (ms !in 0..nova.pid.prioridade.validadeMs) 0.0 else antes.valor * ms / 3_600_000.0
}

/** Em marcha lenta um 1.0 gasta de 0,3 a 1,5 L/h. Muito fora disso, o número do carro não é consumo. */
private val LENTA_PLAUSIVEL = 0.15..4.0
private const val AGUA_QUENTE_C = 70.0

fun medir(leituras: List<Leitura>): Medidas {
    val ultima = java.util.EnumMap<Pid, Leitura>(Pid::class.java)
    var km = 0.0
    var litros = 0.0
    var consumoMs = 0L
    val lenta = mutableListOf<Double>()
    val curta = mutableListOf<Double>()
    val longa = mutableListOf<Double>()
    val volts = mutableListOf<Double>()
    val agua = mutableListOf<Double>()
    var potencia: Double? = null
    for (l in leituras) {
        val girando = (ultima[Pid.RPM]?.valor ?: 0.0) > 0
        val quente = (ultima[Pid.AGUA]?.valor ?: 0.0) >= AGUA_QUENTE_C
        when (l.pid) {
            Pid.VELOCIDADE -> km += porHora(ultima[Pid.VELOCIDADE], l)
            Pid.CONSUMO -> {
                litros += porHora(ultima[Pid.CONSUMO], l)
                ultima[Pid.CONSUMO]?.let { a -> (l.instanteMs - a.instanteMs).let { if (it <= l.pid.prioridade.validadeMs) consumoMs += it } }
                if (girando && ultima[Pid.VELOCIDADE]?.valor == 0.0) lenta += l.valor
                val carga = ultima[Pid.CARGA]?.takeIf { l.instanteMs - it.instanteMs <= 1_000 }?.valor
                potenciaCv(l.valor, carga)?.let { potencia = maxOf(potencia ?: 0.0, it) }
            }
            Pid.MISTURA_CURTA -> if (girando && quente) curta += l.valor
            Pid.MISTURA_LONGA -> if (girando && quente) longa += l.valor
            Pid.VOLTAGEM -> if (girando) volts += l.valor
            Pid.AGUA -> if (girando && l.valor >= AGUA_QUENTE_C) agua += l.valor
            else -> {}
        }
        ultima[l.pid] = l
    }
    val duracao = if (leituras.isEmpty()) 0L else leituras.last().instanteMs - leituras.first().instanteMs
    // O consumo precisa cobrir quase todo o trajeto e fazer sentido parado; senão, melhor não dizer nada.
    val confiavel = consumoMs > 0 && consumoMs >= duracao * 0.8 && litros > 0 && (lenta.size < 5 || mediana(lenta)!! in LENTA_PLAUSIVEL)
    val resposta = respostaTurbo(leituras).eventos.minByOrNull { it.tempoS }
    fun media(l: List<Double>) = l.takeIf { it.size >= 3 }?.average()
    return Medidas(
        distanciaKm = km.takeIf { leituras.any { it.pid == Pid.VELOCIDADE } },
        litros = litros.takeIf { confiavel },
        misturaPct = media(longa)?.let { l -> media(curta)?.let { l + it } },
        voltagemV = mediana(volts.takeIf { it.size >= 3 }.orEmpty()),
        aguaC = mediana(agua.takeIf { it.size >= 3 }.orEmpty()),
        oleoMaxC = leituras.filter { it.pid == Pid.OLEO }.maxOfOrNull { it.valor },
        respostaS = resposta?.tempoS,
        respostaDuvidaS = resposta?.incertezaS,
        potenciaCv = potencia.takeIf { confiavel },
    )
}

// ---------- Recordes ----------

enum class TipoRecorde { PRESSAO, RESPOSTA, CONSUMO, POTENCIA, DISTANCIA }

data class Recorde<T>(val tipo: TipoRecorde, val dono: T, val valor: Double, val duvida: Double? = null)

/** Trajeto curto distorce a média: descer uma ladeira não é recorde de consumo. */
const val KM_MINIMO_RECORDE = 5.0

fun <T> recordes(trajetos: List<T>, resumo: (T) -> Resumo): List<Recorde<T>> {
    fun melhor(tipo: TipoRecorde, menor: Boolean = false, valor: (Resumo) -> Double?): Recorde<T>? {
        val todos = trajetos.mapNotNull { t -> valor(resumo(t))?.let { Recorde(tipo, t, it) } }
        return if (menor) todos.minByOrNull { it.valor } else todos.maxByOrNull { it.valor }
    }
    return listOfNotNull(
        melhor(TipoRecorde.PRESSAO) { it.picoTurbo?.valor },
        melhor(TipoRecorde.RESPOSTA, menor = true) { it.medidas.respostaS }?.let { it.copy(duvida = resumo(it.dono).medidas.respostaDuvidaS) },
        melhor(TipoRecorde.CONSUMO) { r -> r.medidas.kmPorLitro?.takeIf { r.medidas.distanciaKm!! >= KM_MINIMO_RECORDE } },
        melhor(TipoRecorde.POTENCIA) { it.medidas.potenciaCv },
        melhor(TipoRecorde.DISTANCIA) { it.medidas.distanciaKm?.takeIf { km -> km > 0 } },
    )
}
