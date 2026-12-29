package br.vrumeter.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import br.vrumeter.nucleo.Limites
import br.vrumeter.nucleo.Painel
import br.vrumeter.nucleo.Replay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Velocidades = listOf(1, 4, 16)

/** Um trajeto gravado nos mesmos instrumentos. A leitura e a gravação ao vivo continuam por trás, sem se misturar. */
@Composable
fun TelaReplay(id: Long, modelo: AnalisesViewModel, limites: Limites, precoLitro: Double, aoSair: () -> Unit) {
    BackHandler(onBack = aoSair)
    var aberto by remember(id) { mutableStateOf<Pair<Trajeto, Replay>?>(null) }
    var falhou by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) { aberto = modelo.replay(id); falhou = aberto == null }
    val (trajeto, replay) = aberto ?: return Vazio(if (falhou) "Este trajeto não existe mais." else "Abrindo o trajeto…") { Botao("VOLTAR", aoTocar = aoSair) }

    var posicaoMs by rememberSaveable(id) { mutableLongStateOf(0) }
    var tocando by rememberSaveable(id) { mutableStateOf(true) }
    var vezes by rememberSaveable { mutableIntStateOf(1) }
    var tela by rememberSaveable { mutableIntStateOf(0) }
    // Painel e instante andam juntos, para a idade de cada leitura ser a daquele momento.
    var foto by remember(id) { mutableStateOf<Pair<Painel, Long>?>(null) }
    LaunchedEffect(replay, tocando, vezes) {
        var antes = withFrameMillis { it }
        while (tocando) {
            val agora = withFrameMillis { it }
            posicaoMs = (posicaoMs + (agora - antes) * vezes).coerceAtMost(replay.duracaoMs)
            antes = agora
            if (posicaoMs >= replay.duracaoMs) tocando = false
        }
    }
    LaunchedEffect(replay) {
        snapshotFlow { posicaoMs }.map { it / 50 * 50 }.distinctUntilChanged().conflate().collect { ms ->
            foto = withContext(Dispatchers.Default) { replay.em(ms) } to ms
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Rotulo("REPLAY ${trajeto.data}${if (trajeto.simulado) " · SIMULADO" else ""}", 20.dp, Modifier.weight(1f), Cores.Pressao)
            listOf("TURBO", "AO VIVO", "TEMP.", "CONSUMO").forEachIndexed { i, nome -> Botao(nome, ativo = tela == i) { tela = i } }
            Botao("SAIR", aoTocar = aoSair)
        }
        val (painel, instante) = foto ?: return@Column
        // Os instrumentos foram desenhados para a tela inteira; aqui sobra menos altura.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            val escala = (maxHeight / 352.dp).coerceAtMost(1f)
            val densidade = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(densidade.density * escala, densidade.fontScale)) {
                Box(Modifier.width(856.dp).height(352.dp)) {
                    when (tela) {
                        0 -> TelaTurbo(painel, instante, limites)
                        1 -> TelaAoVivo(painel, instante) { instante }
                        2 -> TelaTemperaturas(painel, instante, limites)
                        else -> TelaConsumo(painel, instante, trajeto.precoLitro ?: precoLitro)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Botao(if (tocando) "PAUSAR" else "TOCAR", Modifier.width(96.dp)) {
                if (!tocando && posicaoMs >= replay.duracaoMs) posicaoMs = 0
                tocando = !tocando
            }
            Botao("${vezes}x", Modifier.width(60.dp)) { vezes = Velocidades[(Velocidades.indexOf(vezes) + 1) % Velocidades.size] }
            Rotulo(tempo(posicaoMs), 18.dp, Modifier.width(52.dp), Cores.Texto)
            Linha(posicaoMs, replay.duracaoMs, trajeto.picoTurboMs, Modifier.weight(1f)) { posicaoMs = it }
            Rotulo(tempo(replay.duracaoMs), 18.dp)
            // Três segundos antes, para ver a pressão subir.
            trajeto.picoTurboMs?.let { pico -> Botao("PICO") { posicaoMs = (pico - 3_000).coerceAtLeast(0); tocando = true } }
        }
    }
}

@Composable
private fun Linha(posicaoMs: Long, duracaoMs: Long, picoMs: Long?, modifier: Modifier, aoMudar: (Long) -> Unit) {
    fun em(x: Float, largura: Int) = (duracaoMs * (x / largura).coerceIn(0f, 1f)).toLong()
    Canvas(
        modifier.height(48.dp)
            .pointerInput(duracaoMs) { detectTapGestures { aoMudar(em(it.x, size.width)) } }
            .pointerInput(duracaoMs) { detectHorizontalDragGestures { m, _ -> aoMudar(em(m.position.x, size.width)) } },
    ) {
        val total = duracaoMs.coerceAtLeast(1).toFloat()
        val y = size.height / 2
        val altura = 6.dp.toPx()
        drawRect(Cores.Trilho, Offset(0f, y - altura / 2), Size(size.width, altura))
        drawRect(Cores.Pressao, Offset(0f, y - altura / 2), Size(size.width * posicaoMs / total, altura))
        picoMs?.let { marcadorPico(Offset(size.width * it / total, y - altura / 2)) }
        drawCircle(Cores.Texto, 9.dp.toPx(), Offset(size.width * posicaoMs / total, y))
    }
}
