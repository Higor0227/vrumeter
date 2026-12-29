package br.vrumeter.nucleo

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Trecho do trajeto simulado. [ligado] falso é ignição ligada com o motor parado. */
data class Fase(
    val nome: String,
    val duracaoS: Int,
    val alvoKmh: Double,
    val pedalMax: Double,
    val ligado: Boolean = true,
)

val TRAJETO_SIMULADO: List<Fase> = buildList {
    fun fase(nome: String, s: Int, kmh: Int, pedal: Double) = add(Fase(nome, s, kmh.toDouble(), pedal))
    add(Fase("IGNIÇÃO", 4, 0.0, 0.0, ligado = false))
    fase("MOTOR FRIO", 35, 0, 0.0)
    fase("MOTOR FRIO", 35, 38, 0.35)
    fase("TRÂNSITO", 12, 0, 0.0)
    for ((s, kmh) in listOf(14 to 22, 10 to 0, 18 to 35, 14 to 0, 15 to 28, 12 to 0, 20 to 42, 15 to 0)) {
        fase("TRÂNSITO", s, kmh, 0.40)
    }
    fase("AVENIDA", 45, 60, 0.45)
    fase("RETOMADA", 9, 95, 1.0)
    fase("AVENIDA", 35, 70, 0.35)
    fase("RETOMADA", 9, 105, 0.85)
    fase("ESTRADA", 90, 108, 0.50)
    fase("RETOMADA", 7, 120, 1.0)
    fase("ESTRADA", 60, 105, 0.50)
    fase("AVENIDA", 25, 40, 0.35)
    fase("RETOMADA", 9, 90, 1.0)
    fase("AVENIDA", 40, 45, 0.35)
    fase("MARCHA LENTA", 60, 0, 0.0)
    // Passa dos 2 minutos sem giro, então a gravação termina sozinha antes de recomeçar.
    add(Fase("MOTOR DESLIGADO", 130, 0.0, 0.0, ligado = false))
}

/**
 * Modelo simplificado e determinístico de um 1.0 turbo com CVT. Serve para
 * desenvolver e testar; não foi calibrado com dados de um 208 real.
 */
class MotorSimulado(private val fases: List<Fase> = TRAJETO_SIMULADO, private val variacao: Variacao = Variacao()) {
    // Conta passos inteiros: somar 0,02 acumularia erro e prenderia a troca de trecho.
    private var passos = 0
    val tempoS get() = passos / PASSOS_POR_S
    private var kmh = 0.0
    private var rpm = 0.0
    private var pedal = 0.0
    private var coletor = ATM
    private var sopro = 0.0
    private var agua = 27.0
    private var ar = variacao.ambienteC

    val duracaoS = fases.sumOf { it.duracaoS }
    val terminou get() = tempoS >= duracaoS

    val indiceFase: Int
        get() {
            var fim = 0
            return fases.indexOfFirst { fim += it.duracaoS; tempoS < fim }.let { if (it < 0) fases.lastIndex else it }
        }
    val fase get() = fases[indiceFase]

    fun avancarAte(alvoS: Double) { while (tempoS + PASSO / 2 < alvoS) passo() }

    fun inicioDaFase(indice: Int): Double = fases.take(indice).sumOf { it.duracaoS }.toDouble()

    private fun passo() {
        val f = fase
        dirigir(f)
        girar(f.ligado)
        encher(f.ligado)
        mover()
        aquecer(f.ligado)
        passos++
    }

    private fun dirigir(f: Fase) {
        val falta = f.alvoKmh - kmh
        val desejado = when {
            f.alvoKmh == 0.0 || !f.ligado -> 0.0
            f.pedalMax >= 0.8 -> if (falta > 0) f.pedalMax else 0.12
            else -> (0.08 + kmh * 0.0016 + falta * 0.02).coerceIn(0.0, f.pedalMax)
        }
        pedal += (desejado - pedal).coerceIn(-5.0 * PASSO, 3.0 * PASSO)
    }

    private fun girar(ligado: Boolean) {
        val lenta = 1250 - 400 * fracao(agua, 27.0, 70.0)
        val alvo = when {
            !ligado -> 0.0
            kmh < 2 && pedal < 0.02 -> lenta + 15 * sin(tempoS * 2.1)
            else -> {
                // Pisando fundo, o câmbio simula marchas: o giro sobe e cai em degraus.
                val pedido = if (pedal > 0.8) 5_000 + 1_250 * ((kmh % 24) / 24) else 1_250 + 4_300 * pedal.pow(1.4)
                val minimo = max(lenta, kmh / 45 * 1_000)
                val maximo = max(minimo, min(6_300.0, 1_900 + kmh / 9 * 1_000))
                pedido.coerceIn(minimo, maximo)
            }
        }
        rpm = seguir(rpm, alvo, if (alvo > rpm) 0.30 else 0.45)
        if (!ligado && rpm < 60) rpm = 0.0
    }

    private fun encher(ligado: Boolean) {
        val aspirado = when {
            !ligado || rpm < 300 -> ATM
            pedal < 0.02 && rpm > 1_500 -> ATM * 0.24
            else -> ATM * (0.33 + 0.67 * (pedal / 0.42).coerceAtMost(1.0))
        }
        val alvoSopro = if (!ligado) 0.0 else {
            variacao.soproMaxKpa * fracao(pedal, 0.35, 0.85) * fracao(rpm, 1_300.0, 2_300.0) * (1 - 0.12 * fracao(rpm, 5_000.0, 6_300.0))
        }
        sopro = seguir(sopro, alvoSopro, if (alvoSopro > sopro) variacao.tauSoproS else 0.18)
        coletor = seguir(coletor, aspirado + sopro, 0.10)
    }

    private val cargaRelativa get() = fracao(coletor, 20.0, ATM + SOPRO_MAX)

    private fun potenciaW() = min(200 * cargaRelativa * rpm * 2 * PI / 60, 95_600.0)

    private fun mover() {
        val ms = kmh / 3.6
        val tracao = when {
            pedal > 0.02 -> min(potenciaW() * 0.65 / max(ms, 3.0), 4_800.0)
            ms > 0.3 -> -250.0
            else -> 0.0
        }
        val resistencia = if (ms > 0.1) 130 + 0.42 * ms * ms else 0.0
        val excesso = kmh - fase.alvoKmh
        val freio = if (excesso > 2 && pedal < 0.05) min(2.2, excesso * 0.15 + 0.4) else 0.0
        kmh = ((ms + ((tracao - resistencia) / 1_300 - freio) * PASSO) * 3.6).coerceAtLeast(0.0)
        if (fase.alvoKmh == 0.0 && kmh < 0.8) kmh = 0.0
    }

    private fun aquecer(ligado: Boolean) {
        val calor = if (ligado) 0.09 + rpm * 0.00005 + 0.45 * potenciaW() / 95_600 else -0.01
        val radiador = if (agua > 88) (agua - 88) * 0.12 * (0.4 + kmh / 70) else 0.0
        agua += (calor - radiador) * PASSO
        val cofre = fracao(agua, 27.0, 88.0) * 24 * exp(-kmh / 35)
        ar = seguir(ar, variacao.ambienteC + cofre + sopro * 0.09, 22.0)
    }

    fun valor(pid: Pid): Double = pid.quantizar(
        when (pid) {
            Pid.RPM -> rpm
            Pid.COLETOR -> coletor
            Pid.ATMOSFERICA -> ATM
            Pid.VELOCIDADE -> kmh
            Pid.CARGA -> if (rpm == 0.0) 0.0 else 12 + 88 * cargaRelativa
            Pid.PEDAL -> pedal * 100
            Pid.BORBOLETA -> 14 + pedal * 70
            Pid.AGUA -> agua
            Pid.AR_ADMISSAO -> ar
            Pid.OLEO -> agua - 5
            Pid.AVANCO -> if (rpm < 1_300) 10.0 else (32 - 26 * cargaRelativa + (rpm - 2_000) / 500).coerceIn(-5.0, 38.0)
            // Sem pedal e com giro alto, a injeção corta: é quando o gasto zera de verdade.
            Pid.CONSUMO -> if (rpm == 0.0 || (pedal < 0.02 && rpm > 1_500)) 0.0 else 0.35 + potenciaW() / (CV_POR_LITRO_HORA * 735.5)
            Pid.MISTURA_CURTA -> if (rpm == 0.0) 0.0 else 2.5 * sin(tempoS * 0.7)
            Pid.MISTURA_LONGA -> 1.6
            Pid.TANQUE -> 62.0 - tempoS / 300
            Pid.AR_EXTERNO -> variacao.ambienteC
            Pid.CATALISADOR -> 60 + 640 * fracao(tempoS, 0.0, 120.0) * (0.7 + 0.3 * cargaRelativa)
            Pid.VOLTAGEM -> if (rpm < 400) 12.4 else 14.1 + 0.15 * sin(tempoS / 13) - 0.3 * pedal
        },
    )

    private fun seguir(atual: Double, alvo: Double, tauS: Double) = atual + (alvo - atual) * (1 - exp(-PASSO / tauS))

    private fun fracao(x: Double, de: Double, ate: Double) = ((x - de) / (ate - de)).coerceIn(0.0, 1.0)

    private companion object {
        const val PASSOS_POR_S = 50.0
        const val PASSO = 1 / PASSOS_POR_S
        const val ATM = 94.0
        const val SOPRO_MAX = 110.0
    }
}
