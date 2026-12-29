package br.vrumeter.app

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.vrumeter.nucleo.Leitura
import br.vrumeter.nucleo.Limites
import br.vrumeter.nucleo.OrigemReferencia
import br.vrumeter.nucleo.Painel
import br.vrumeter.nucleo.Pid
import kotlin.math.cos
import kotlin.math.sin

const val TURBO_MIN = -1.0
const val TURBO_MAX = 1.5
const val RPM_ESCALA = 7_000.0

@Composable
fun TelaTurbo(painel: Painel, agoraMs: Long, limites: Limites) {
    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        if (painel.existe(Pid.COLETOR)) {
            Manometro(painel, agoraMs, Modifier.fillMaxHeight().weight(1.12f))
            Spacer(Modifier.width(28.dp))
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(vertical = 10.dp), Arrangement.SpaceBetween) {
            if (painel.existe(Pid.RPM)) Giro(painel.ultimas[Pid.RPM], agoraMs, limites, painel.pronto)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                if (painel.existe(Pid.CARGA)) Medida("CARGA", "%", painel.ultimas[Pid.CARGA], agoraMs, 78.dp)
                if (painel.existe(Pid.VELOCIDADE)) Medida("VELOCIDADE", "km/h", painel.ultimas[Pid.VELOCIDADE], agoraMs, 78.dp)
            }
        }
    }
}

@Composable
private fun Manometro(painel: Painel, agoraMs: Long, modifier: Modifier) {
    val leitura = painel.ultimas[Pid.COLETOR]
    val velha = leitura?.velha(agoraMs) ?: true
    // O ponteiro desliza até a última leitura real e para; o número mostra sempre a leitura.
    val ponteiro = animateFloatAsState(
        (painel.turbo?.valor ?: 0.0).toFloat(),
        spring(Spring.DampingRatioNoBouncy, stiffness = 500f),
        label = "ponteiro",
    )
    val densidade = LocalDensity.current
    val medidor = rememberTextMeasurer()
    val rotulos = remember(densidade) {
        listOf(-1.0, -0.5, 0.0, 0.5, 1.0, 1.5).map {
            it to medidor.measure(decimal(it, if (it % 1.0 == 0.0) 0 else 1), densidade.estilo(24.dp))
        }
    }
    Box(modifier, Alignment.Center) {
        Box(Modifier.aspectRatio(1.24f)) {
            Canvas(Modifier.fillMaxSize()) {
                // Arco de 240 graus: a altura usada é 1,5 raio.
                val raio = minOf(size.width / 2, size.height / 1.55f) - 14.dp.toPx()
                val centro = Offset(size.width / 2, raio + 16.dp.toPx())
                fun ponto(angulo: Float, r: Float) =
                    Math.toRadians(angulo.toDouble()).let { centro + Offset(cos(it).toFloat() * r, sin(it).toFloat() * r) }

                val espessura = 20.dp.toPx()
                val meio = raio - espessura / 2
                fun arco(de: Float, ate: Float, cor: androidx.compose.ui.graphics.Color) = drawArc(
                    cor, de, ate - de, false, centro - Offset(meio, meio), Size(meio * 2, meio * 2), style = Stroke(espessura),
                )
                arco(anguloTurbo(TURBO_MIN), anguloTurbo(TURBO_MAX), Cores.Trilho)
                val valor = ponteiro.value.toDouble()
                if (leitura != null) {
                    val cor = if (velha) Cores.Velho else if (valor < 0) Cores.Vacuo else Cores.Pressao
                    arco(anguloTurbo(0.0), anguloTurbo(valor), cor)
                }
                for (i in 0..25) {
                    val v = TURBO_MIN + i * 0.1
                    val grande = i % 5 == 0
                    val a = anguloTurbo(v)
                    drawLine(
                        if (grande) Cores.Texto else Cores.Velho,
                        ponto(a, raio - espessura - 4.dp.toPx()),
                        ponto(a, raio - espessura - (if (grande) 18 else 11).dp.toPx()),
                        (if (grande) 3.5f else 2f).dp.toPx(),
                    )
                }
                for ((v, texto) in rotulos) {
                    val p = ponto(anguloTurbo(v), raio - espessura - 43.dp.toPx())
                    drawText(texto, topLeft = p - Offset(texto.size.width / 2f, texto.size.height / 2f))
                }
                painel.picoTurbo?.let {
                    val a = anguloTurbo(it.valor)
                    marcadorPico(ponto(a, raio - espessura), a + 90f, 19.dp.toPx())
                }
                if (leitura != null) {
                    rotate(anguloTurbo(valor), centro) {
                        val meia = 7.dp.toPx()
                        drawPath(
                            Path().apply {
                                moveTo(centro.x - 26.dp.toPx(), centro.y - meia)
                                lineTo(centro.x + raio - espessura - 6.dp.toPx(), centro.y - 1.5.dp.toPx())
                                lineTo(centro.x + raio - espessura - 6.dp.toPx(), centro.y + 1.5.dp.toPx())
                                lineTo(centro.x - 26.dp.toPx(), centro.y + meia)
                                close()
                            },
                            if (velha) Cores.Velho else Cores.Texto,
                        )
                    }
                    drawCircle(Cores.Fundo, 13.dp.toPx(), centro)
                    drawCircle(Cores.Texto, 13.dp.toPx(), centro, style = Stroke(4.dp.toPx()))
                }
            }
            Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                NumeroFixo(bar(painel.turbo?.valor), 76.dp, cor = if (velha) Cores.Velho else Cores.Texto, celulas = 5)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Rotulo("bar", 24.dp, Modifier.padding(end = 14.dp))
                    when {
                        leitura != null && velha -> Idade(leitura, agoraMs)
                        painel.picoTurbo != null -> Rotulo("PICO ${bar(painel.picoTurbo?.valor)}", 24.dp, cor = Cores.Alerta)
                        else -> Rotulo("PICO $SEM_LEITURA", 24.dp)
                    }
                    if (painel.referencia.origem == OrigemReferencia.ESTIMADA) {
                        Rotulo("ZERO ESTIMADO", 18.dp, Modifier.padding(start = 14.dp))
                    }
                }
            }
        }
    }
}

private fun anguloTurbo(bar: Double): Float =
    (150 + 240 * ((bar.coerceIn(TURBO_MIN, TURBO_MAX) - TURBO_MIN) / (TURBO_MAX - TURBO_MIN))).toFloat()

@Composable
private fun Giro(leitura: Leitura?, agoraMs: Long, limites: Limites, pronto: Boolean?) {
    val velha = leitura?.velha(agoraMs) ?: true
    val alto = !velha && leitura.valor >= limites.giroAlerta
    val nivel = animateFloatAsState(
        (leitura?.valor ?: 0.0).toFloat(), spring(Spring.DampingRatioNoBouncy, 500f), label = "giro",
    )
    val densidade = LocalDensity.current
    val medidor = rememberTextMeasurer()
    val rotulos = remember(densidade) { (0..7).map { medidor.measure("$it", densidade.estilo(20.dp, Cores.Rotulo)) } }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            val cor = if (velha) Cores.Velho else if (alto) Cores.Alerta else Cores.Texto
            NumeroFixo(inteiro(leitura?.valor), 112.dp, cor = cor, celulas = 4)
            Column(Modifier.padding(start = 10.dp, bottom = 18.dp)) {
                if (leitura != null && velha) Idade(leitura, agoraMs)
                else if (pronto == false) Rotulo("FRIO, VÁ LEVE", 20.dp, cor = Cores.Vacuo)
                Rotulo("rpm", 26.dp)
            }
        }
        Canvas(Modifier.fillMaxWidth().height(72.dp)) {
            val altura = 40.dp.toPx()
            val segmentos = 56
            val passo = size.width / segmentos
            for (i in 0 until segmentos) {
                val inicio = i * RPM_ESCALA / segmentos
                val aceso = leitura != null && nivel.value > inicio
                val cor = when {
                    !aceso -> Cores.Trilho
                    velha -> Cores.Velho
                    inicio >= limites.giroAlerta -> Cores.Alerta
                    else -> Cores.Texto
                }
                drawRect(cor, Offset(i * passo, 0f), Size(passo - 2.dp.toPx(), altura))
            }
            val corte = (limites.giroCorte / RPM_ESCALA).toFloat() * size.width - 1.dp.toPx()
            drawLine(Cores.Pressao, Offset(corte, 0f), Offset(corte, altura + 10.dp.toPx()), 3.dp.toPx(), StrokeCap.Butt)
            rotulos.forEachIndexed { mil, texto ->
                val x = (size.width * mil / 7f - texto.size.width / 2f).coerceIn(0f, size.width - texto.size.width)
                drawText(texto, topLeft = Offset(x, altura + 6.dp.toPx()))
            }
        }
    }
}

@Composable
fun Medida(rotulo: String, unidade: String, leitura: Leitura?, agoraMs: Long, tamanho: Dp) {
    val velha = leitura?.velha(agoraMs) ?: true
    Column {
        if (leitura != null && velha) Idade(leitura, agoraMs) else Rotulo(rotulo, 20.dp)
        Row(verticalAlignment = Alignment.Bottom) {
            NumeroFixo(inteiro(leitura?.valor), tamanho, cor = if (velha) Cores.Velho else Cores.Texto, celulas = 3)
            Rotulo(unidade, 24.dp, Modifier.padding(start = 6.dp, bottom = 12.dp))
        }
    }
}

/** Marca de dado velho, com a idade da última leitura. */
@Composable
fun Idade(leitura: Leitura, agoraMs: Long) =
    Rotulo("VELHO ${(agoraMs - leitura.instanteMs) / 1000} s", 20.dp, cor = Cores.Pressao)
