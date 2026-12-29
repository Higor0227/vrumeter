package br.vrumeter.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import br.vrumeter.nucleo.Leitura
import br.vrumeter.nucleo.Painel
import br.vrumeter.nucleo.Pid
import br.vrumeter.nucleo.kmPorLitro
import br.vrumeter.nucleo.potenciaCv

/** Abaixo disso o km/l instantâneo só diria que o carro está quase parado. */
private const val KMH_MINIMO = 5.0

@Composable
fun TelaConsumo(painel: Painel, agoraMs: Long, precoLitro: Double) {
    if (!painel.existe(Pid.CONSUMO)) return Vazio("O carro não informa o consumo de combustível.")
    fun atual(pid: Pid): Leitura? = painel.ultimas[pid]?.takeUnless { it.velha(agoraMs) }
    val gasto = atual(Pid.CONSUMO)?.valor
    val kmh = atual(Pid.VELOCIDADE)?.valor
    val agora = when {
        gasto == null || kmh == null || kmh < KMH_MINIMO || gasto == 0.0 -> null
        else -> kmh / gasto
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp)) {
            val coluna = Modifier.weight(1f)
            // Sem acelerar e com giro, a injeção corta e o km/l seria infinito.
            val estado = when {
                gasto == null -> "SEM LEITURA RECENTE"
                kmh != null && kmh < KMH_MINIMO -> "PARADO"
                gasto == 0.0 -> "SEM GASTAR, INJEÇÃO CORTADA"
                else -> "AGORA"
            }
            Numero(estado, decimal(agora), "km/l", 112.dp, 4, coluna)
            Numero("MÉDIA DESDE A PARTIDA", decimal(kmPorLitro(painel.distanciaKm, painel.litros)), "km/l", 112.dp, 4, coluna)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Numero("GASTO AGORA", decimal(gasto), "L/h", 56.dp, 4)
            Numero("DISTÂNCIA", decimal(painel.distanciaKm), "km", 56.dp, 4)
            Numero("CUSTO, EM R$", decimal(painel.litros?.let { it * precoLitro }, 2), "", 56.dp, 5)
            if (painel.existe(Pid.TANQUE)) Numero("TANQUE", inteiro(atual(Pid.TANQUE)?.valor), "%", 56.dp, 3)
            Numero("POTÊNCIA ESTIMADA", inteiro(gasto?.let { potenciaCv(it, atual(Pid.CARGA)?.valor) }), "cv", 56.dp, 3)
        }
        Texto("Gasolina a ${reais(precoLitro)} o litro, ajustável em AJUSTES. A potência é uma conta sobre o consumo e só aparece com carga alta.", tamanho = 16.dp)
    }
}

@Composable
private fun Numero(nome: String, valor: String, unidade: String, tamanho: Dp, celulas: Int, modifier: Modifier = Modifier) = Column(modifier) {
    Rotulo(nome, if (tamanho > 80.dp) 22.dp else 17.dp)
    Row(verticalAlignment = Alignment.Bottom) {
        NumeroFixo(valor, tamanho, cor = if (valor == SEM_LEITURA) Cores.Velho else Cores.Texto, celulas = celulas)
        Rotulo(unidade, if (tamanho > 80.dp) 26.dp else 18.dp, Modifier.padding(start = 5.dp, bottom = tamanho * 0.16f))
    }
}
