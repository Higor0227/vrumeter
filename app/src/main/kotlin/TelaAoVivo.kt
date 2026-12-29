package br.vrumeter.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import br.vrumeter.nucleo.Leitura
import br.vrumeter.nucleo.Painel
import br.vrumeter.nucleo.Pid
import br.vrumeter.nucleo.Ponto

@Composable
fun TelaAoVivo(painel: Painel, agoraMs: Long, relogio: () -> Long) {
    // Só o desenho lê este relógio, então a linha corre sem recompor a tela.
    var quadro by remember { mutableLongStateOf(relogio()) }
    LaunchedEffect(relogio) { while (true) { withFrameNanos { }; quadro = relogio() } }

    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, bottom = 4.dp)) {
        val faixa = Modifier.fillMaxWidth()
        if (painel.existe(Pid.COLETOR)) {
            Traco(
                "TURBO", "bar", bar(painel.turbo?.valor), painel.ultimas[Pid.COLETOR], agoraMs, painel.histTurbo,
                TURBO_MIN..TURBO_MAX, Cores.Pressao, { quadro }, faixa.weight(1.5f), marcarPico = true,
            )
        }
        if (painel.existe(Pid.RPM)) {
            val rpm = painel.ultimas[Pid.RPM]
            Traco("GIRO", "rpm", inteiro(rpm?.valor), rpm, agoraMs, painel.histRpm, 0.0..RPM_ESCALA, Cores.Texto, { quadro }, faixa.weight(1f))
        }
        painel.pidAcelerador?.let { pid ->
            val pedal = painel.ultimas[pid]
            val nome = if (pid == Pid.PEDAL) "ACELERADOR" else "BORBOLETA"
            Traco(nome, "%", inteiro(pedal?.valor), pedal, agoraMs, painel.histAcelerador, 0.0..100.0, Cores.Vacuo, { quadro }, faixa.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(end = 190.dp)) {
            Rotulo("−60 s", 18.dp, Modifier.weight(1f))
            Rotulo("−30 s", 18.dp, Modifier.weight(1f))
            Rotulo("agora", 18.dp)
        }
    }
}

@Composable
private fun Traco(
    nome: String, unidade: String, valor: String, leitura: Leitura?, agoraMs: Long, pontos: List<Ponto>,
    escala: ClosedFloatingPointRange<Double>, cor: Color, quadro: () -> Long, modifier: Modifier, marcarPico: Boolean = false,
) {
    val velha = leitura?.velha(agoraMs) ?: true
    val validade = leitura?.pid?.prioridade?.validadeMs ?: 0
    val linha = remember { Path() }
    Row(modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            val fim = quadro()
            fun x(t: Long) = size.width * (1 - (fim - t).toFloat() / Painel.JANELA_MS)
            fun y(v: Double) = size.height * (1 - ((v.coerceIn(escala) - escala.start) / (escala.endInclusive - escala.start)).toFloat())

            for (i in 0..6) {
                val gx = size.width * i / 6f
                drawLine(Cores.Grade, Offset(gx, 0f), Offset(gx, size.height), 1.dp.toPx())
            }
            drawLine(Cores.Grade, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
            drawLine(Cores.Grade, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            if (escala.start < 0) drawLine(Cores.Velho, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1.5.dp.toPx())

            // Degraus: cada leitura vale até a próxima. Sem leitura nova, a linha se interrompe.
            linha.rewind()
            pontos.forEachIndexed { i, p ->
                val anterior = pontos.getOrNull(i - 1)
                if (anterior == null || p.instanteMs - anterior.instanteMs > validade) linha.moveTo(x(p.instanteMs), y(p.valor))
                else linha.lineTo(x(p.instanteMs), y(p.valor))
                val proximo = pontos.getOrNull(i + 1)?.instanteMs ?: fim
                linha.lineTo(x(minOf(proximo, p.instanteMs + validade)), y(p.valor))
            }
            drawPath(linha, cor, style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Bevel))

            if (marcarPico) {
                pontos.filter { it.instanteMs >= fim - Painel.JANELA_MS }.maxByOrNull { it.valor }
                    ?.takeIf { it.valor > 0 }
                    ?.let { marcadorPico(Offset(x(it.instanteMs), y(it.valor) - 3.dp.toPx()), tamanho = 15.dp.toPx()) }
            }
        }
        Column(Modifier.width(190.dp).padding(start = 16.dp)) {
            if (leitura != null && velha) Idade(leitura, agoraMs) else Rotulo(nome, 20.dp, cor = cor)
            Row(verticalAlignment = Alignment.Bottom) {
                NumeroFixo(valor, 54.dp, cor = if (velha) Cores.Velho else Cores.Texto, celulas = if (marcarPico) 5 else 4)
                Rotulo(unidade, 20.dp, Modifier.padding(start = 5.dp, bottom = 8.dp))
            }
        }
    }
}
