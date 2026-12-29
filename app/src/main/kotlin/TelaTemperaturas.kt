package br.vrumeter.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.vrumeter.nucleo.Alerta
import br.vrumeter.nucleo.Faixa
import br.vrumeter.nucleo.Leitura
import br.vrumeter.nucleo.Limites
import br.vrumeter.nucleo.Painel
import br.vrumeter.nucleo.Pid
import br.vrumeter.nucleo.alertas

@Composable
fun TelaTemperaturas(painel: Painel, agoraMs: Long, limites: Limites) {
    // O óleo só aparece quando o carro confirma que informa.
    val oleo = painel.aceitos?.contains(Pid.OLEO) == true
    val numero = if (oleo) 84.dp else 112.dp
    val alertas = painel.alertas(limites, agoraMs)
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(32.dp)) {
            val coluna = Modifier.weight(1f)
            if (painel.existe(Pid.AGUA)) {
                Instrumento(
                    "ÁGUA", "°C", painel.ultimas[Pid.AGUA], agoraMs, numero, painel.faixaAgua.texto(), painel.faixaAgua.cor(),
                    20.0..130.0, limites.aguaIdealC, limites.aguaQuenteC, coluna,
                )
            }
            if (painel.existe(Pid.AR_ADMISSAO)) {
                Instrumento(
                    "AR DA ADMISSÃO", "°C", painel.ultimas[Pid.AR_ADMISSAO], agoraMs, numero, painel.faixaAr.texto(), painel.faixaAr.cor(),
                    0.0..80.0, limites.arIdealC, limites.arQuenteC, coluna,
                    nota = painel.ultimas[Pid.AR_EXTERNO]?.takeUnless { it.velha(agoraMs) }?.let { "FORA ${inteiro(it.valor)} °C" },
                )
            }
            if (oleo) {
                val oleoPronto = (painel.ultimas[Pid.OLEO]?.valor ?: 0.0) >= limites.oleoProntoC
                Instrumento("ÓLEO", "°C", painel.ultimas[Pid.OLEO], agoraMs, numero, if (oleoPronto) "PRONTO" else "FRIO", if (oleoPronto) Cores.Bom else Cores.Vacuo, 20.0..150.0, limites.oleoProntoC, null, coluna)
            }
            if (painel.existe(Pid.VOLTAGEM)) {
                val (texto, cor) = when {
                    Alerta.VOLTAGEM_BAIXA in alertas -> "BAIXA" to Cores.Alerta
                    Alerta.VOLTAGEM_ALTA in alertas -> "ALTA" to Cores.Alerta
                    painel.ultimas[Pid.RPM]?.valor == 0.0 -> "MOTOR PARADO" to Cores.Rotulo
                    else -> "NORMAL" to Cores.Bom
                }
                Instrumento(
                    "VOLTAGEM", "V", painel.ultimas[Pid.VOLTAGEM], agoraMs, numero, texto, cor,
                    10.0..16.0, limites.voltagemBaixa, limites.voltagemAlta, coluna, casas = 1,
                )
            }
        }
        if (painel.existe(Pid.AGUA)) EstadoDoMotor(painel, agoraMs)
    }
}

@Composable
private fun EstadoDoMotor(painel: Painel, agoraMs: Long) {
    val leitura = painel.ultimas[Pid.AGUA]
    val oleo = painel.ultimas[Pid.OLEO]
    val (texto, cor) = when {
        leitura == null || leitura.velha(agoraMs) -> "SEM LEITURA RECENTE DA ÁGUA" to Cores.Velho
        painel.faixaAgua == Faixa.QUENTE -> "ÁGUA MUITO QUENTE" to Cores.Alerta
        oleo != null && oleo.velha(agoraMs) -> "SEM LEITURA RECENTE DO ÓLEO" to Cores.Velho
        painel.pronto == true -> "PODE PISAR" to Cores.Bom
        painel.faixaAgua == Faixa.IDEAL -> "ÓLEO AINDA FRIO, VÁ LEVE" to Cores.Vacuo
        else -> "MOTOR FRIO, VÁ LEVE" to Cores.Vacuo
    }
    Box(Modifier.fillMaxWidth(), Alignment.CenterStart) { Rotulo(texto, 40.dp, cor = cor) }
}

private fun Faixa?.texto() = this?.name ?: SEM_LEITURA
private fun Faixa?.cor() = when (this) {
    Faixa.FRIO -> Cores.Vacuo
    Faixa.IDEAL -> Cores.Bom
    Faixa.QUENTE -> Cores.Alerta
    null -> Cores.Rotulo
}

@Composable
private fun Instrumento(
    nome: String, unidade: String, leitura: Leitura?, agoraMs: Long, numero: Dp, estado: String, cor: Color,
    escala: ClosedFloatingPointRange<Double>, ideal: Double?, alto: Double?, modifier: Modifier, casas: Int = 0, nota: String? = null,
) {
    val velha = leitura?.velha(agoraMs) ?: true
    Column(modifier) {
        Rotulo(nome, 24.dp)
        Row(verticalAlignment = Alignment.Bottom) {
            val texto = if (casas == 0) inteiro(leitura?.valor) else decimal(leitura?.valor, casas)
            NumeroFixo(texto, numero, cor = if (velha) Cores.Velho else Cores.Texto, celulas = if (casas == 0) 3 else 4)
            Rotulo(unidade, 26.dp, Modifier.padding(start = 6.dp, bottom = 18.dp))
        }
        Canvas(Modifier.fillMaxWidth().height(26.dp)) {
            fun x(v: Double) = size.width * ((v.coerceIn(escala) - escala.start) / (escala.endInclusive - escala.start)).toFloat()
            val altura = 16.dp.toPx()
            drawRect(Cores.Trilho, size = Size(size.width, altura))
            if (leitura != null) drawRect(if (velha) Cores.Velho else cor, size = Size(x(leitura.valor), altura))
            for (marca in listOfNotNull(ideal, alto)) {
                drawLine(Cores.Texto, Offset(x(marca), 0f), Offset(x(marca), size.height), 3.dp.toPx())
            }
        }
        if (leitura != null && velha) Idade(leitura, agoraMs)
        else Rotulo(if (leitura == null) SEM_LEITURA else estado, 32.dp, Modifier.padding(top = 4.dp), cor)
        if (nota != null) Rotulo(nota, 20.dp)
    }
}
