package br.vrumeter.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

private const val QUADRO = 108f
private val Vertice = Offset(49f, 78f)

/** O mesmo V do ícone. [cheio] vai de 0 (ponteiro deitado) a 1 (V completo). */
fun DrawScope.marca(cheio: Float) = scale(size.minDimension / QUADRO, Offset.Zero) {
    val abertura = 60f
    drawArc(
        Color(0xFF7A5200), -5f, -40f * cheio, false,
        Vertice - Offset(27f, 27f), Size(54f, 54f), style = Stroke(4f),
    )
    drawPath(
        Path().apply {
            moveTo(27.2f, 39.5f); lineTo(36.8f, 35.5f); lineTo(54f, 74f); lineTo(49f, 83f); lineTo(45f, 79f); close()
        },
        Cores.Texto,
    )
    rotate(abertura * (1 - cheio), Vertice) {
        drawPath(
            Path().apply { moveTo(44.3f, 75f); lineTo(75f, 32.2f); lineTo(77.6f, 33.7f); lineTo(54.6f, 81f); close() },
            Cores.Pressao,
        )
        drawCircle(Cores.Pressao, 6f, Vertice)
    }
}

/** Marcador de pico: um V com a ponta exatamente em [ponta]. */
fun DrawScope.marcadorPico(ponta: Offset, graus: Float = 0f, tamanho: Float = 11.dp.toPx()) = rotate(graus, ponta) {
    drawPath(
        Path().apply {
            moveTo(ponta.x - tamanho * 0.6f, ponta.y - tamanho)
            lineTo(ponta.x, ponta.y)
            lineTo(ponta.x + tamanho * 0.8f, ponta.y - tamanho * 1.35f)
        },
        Cores.Alerta,
        style = Stroke(tamanho * 0.36f, cap = StrokeCap.Butt, join = StrokeJoin.Miter),
    )
}

/** Abertura de 0,6 s: o ponteiro sobe e completa o V. */
@Composable
fun Abertura(aoTerminar: () -> Unit) {
    val cheio = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        cheio.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
        aoTerminar()
    }
    Box(Modifier.fillMaxSize().background(Cores.Fundo), Alignment.Center) {
        Canvas(Modifier.size(288.dp)) { marca(cheio.value) }
    }
}
