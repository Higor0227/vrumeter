package br.vrumeter.app

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import br.vrumeter.nucleo.Limites
import br.vrumeter.nucleo.Painel
import br.vrumeter.nucleo.Pid
import br.vrumeter.nucleo.alertas
import kotlinx.coroutines.delay

/**
 * Imagem invertida para refletir no para-brisa, com o celular deitado no painel e brilho no máximo.
 * O reflexo troca o alto pelo baixo; "virado" atende quem deita o celular no outro sentido.
 */
@Composable
fun TelaHud(painel: Painel, agoraMs: Long, limites: Limites, aoSair: () -> Unit) {
    BackHandler(onBack = aoSair)
    val janela = LocalActivity.current?.window
    DisposableEffect(janela) {
        fun brilho(v: Float) = janela?.let { it.attributes = it.attributes.apply { screenBrightness = v } }
        brilho(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL)
        onDispose { brilho(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }
    var virado by rememberSaveable { mutableStateOf(false) }
    var controles by remember { mutableStateOf(true) }
    LaunchedEffect(controles, virado) { if (controles) { delay(6_000); controles = false } }
    Box(Modifier.fillMaxSize().background(Cores.Fundo).clickable(onClickLabel = "Mostrar os botões") { controles = true }) {
        Column(
            Modifier.fillMaxSize().graphicsLayer { if (virado) scaleX = -1f else scaleY = -1f }.padding(horizontal = 40.dp, vertical = 14.dp),
            Arrangement.SpaceBetween,
        ) {
            fun atual(pid: Pid) = painel.ultimas[pid]?.takeUnless { it.velha(agoraMs) }?.valor
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                Row(verticalAlignment = Alignment.Bottom) {
                    NumeroFixo(inteiro(atual(Pid.VELOCIDADE)), 200.dp, celulas = 3)
                    Rotulo("km/h", 32.dp, Modifier.padding(start = 8.dp, bottom = 32.dp))
                }
                Column(horizontalAlignment = Alignment.End) {
                    NumeroFixo(bar(atual(Pid.COLETOR)?.let { painel.turbo?.valor }), 104.dp, cor = Cores.Pressao, celulas = 5)
                    Rotulo("bar", 28.dp)
                }
            }
            val alerta = painel.alertas(limites, agoraMs).firstOrNull()
            Rotulo(alerta?.texto ?: if (painel.simulada) "SIMULADO" else " ", 34.dp, cor = if (alerta != null) Cores.Alerta else Cores.Rotulo)
            val rpm = atual(Pid.RPM)
            Canvas(Modifier.fillMaxWidth().height(54.dp)) {
                val partes = 35
                val passo = size.width / partes
                for (i in 0 until partes) {
                    val inicio = i * RPM_ESCALA / partes
                    val cor = if (rpm == null || rpm <= inicio) Cores.Trilho else if (inicio >= limites.giroAlerta) Cores.Alerta else Cores.Texto
                    drawRect(cor, Offset(i * passo, 0f), Size(passo - 4.dp.toPx(), size.height))
                }
            }
        }
        if (controles) Row(
            Modifier.align(Alignment.Center).background(Cores.Trilho).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Texto("Deite o celular no painel. O texto deve ficar certo no vidro.", cor = Cores.Texto)
            Botao("VIRAR") { virado = !virado }
            Botao("SAIR", aoTocar = aoSair)
        }
    }
}
