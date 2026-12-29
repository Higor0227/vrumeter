package br.vrumeter.app

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.vrumeter.nucleo.Alerta
import br.vrumeter.nucleo.Etapa
import br.vrumeter.nucleo.alertas
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val central get() = (application as VrumeterApp).central

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            var abrindo by rememberSaveable { mutableStateOf(true) }
            if (abrindo) Abertura { abrindo = false } else NaEscalaDaTela { Instrumentos(central) }
        }
    }

    override fun onStart() { super.onStart(); central.aoAbrirTela() }
    override fun onStop() { central.aoFecharTela(); super.onStop() }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** O painel foi desenhado para 880 x 400 dp; telas menores ou maiores recebem o mesmo desenho em escala, já sem o recorte da câmera. */
@Composable
private fun NaEscalaDaTela(conteudo: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Cores.Fundo).windowInsetsPadding(WindowInsets.displayCutout)) {
        val escala = minOf(maxWidth / 880.dp, maxHeight / 400.dp).coerceIn(0.6f, 2f)
        val densidade = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(densidade.density * escala, densidade.fontScale),
            content = conteudo,
        )
    }
}

/** Abre os ajustes do app: depois de uma recusa definitiva, o Android ignora novos pedidos. */
private fun paginaDePermissoes(contexto: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", contexto.packageName, null))

private val Telas = listOf("TURBO", "AO VIVO", "TEMPERATURAS", "CONSUMO")
private const val AVISO_AQUECIDO_MS = 10_000L

@Composable
private fun Instrumentos(central: Central) {
    val painel by central.painel.collectAsStateWithLifecycle()
    val fase by central.simulador.fase.collectAsStateWithLifecycle()
    val diagnostico by central.diagnostico.collectAsStateWithLifecycle()
    val contexto = LocalContext.current
    val limites by central.limites.collectAsStateWithLifecycle()
    val gravandoDesde by central.gravandoDesdeMs.collectAsStateWithLifecycle()
    val gravacaoLigada by central.gravacaoLigada.collectAsStateWithLifecycle()
    val pedido = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { central.aoAbrirTela() }
    var pediu by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!pediu && ServicoTelemetria.permissoes.isNotEmpty()) pedido.launch(ServicoTelemetria.permissoes.toTypedArray())
        pediu = true
    }
    var relogioMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { relogioMs = SystemClock.elapsedRealtime(); delay(250) } }
    // As leituras podem ser mais novas que o último tique do relógio.
    val agoraMs = relogioMs
    val alertas = painel.alertas(limites, agoraMs)
    val aqueceuAgora = painel.aquecidoEmMs?.let { agoraMs - it < AVISO_AQUECIDO_MS } == true
    Sons(alertas, aqueceuAgora)

    var analisando by rememberSaveable { mutableStateOf(false) }
    var secao by rememberSaveable { mutableStateOf(Secao.TRAJETOS) }
    val analises = viewModel<AnalisesViewModel>()
    var exportando by rememberSaveable { mutableStateOf<Long?>(null) }
    val destino = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val id = exportando
        if (uri != null && id != null) analises.exportar(id, uri)
        exportando = null
    }
    val exportar = { t: Trajeto -> exportando = t.id; destino.launch(t.arquivoCsv) }
    BackHandler(analisando) { analisando = false }
    val preco by central.precoLitro.collectAsStateWithLifecycle()
    var hud by rememberSaveable { mutableStateOf(false) }
    var revendo by rememberSaveable { mutableStateOf<Long?>(null) }
    if (hud) return TelaHud(painel, agoraMs, limites) { hud = false }
    revendo?.let { id -> return TelaReplay(id, analises, limites, preco) { revendo = null } }

    val paginas = rememberPagerState { Telas.size }
    val escopo = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row {
                Telas.forEachIndexed { i, nome ->
                    val atual = !analisando && paginas.currentPage == i
                    Box(
                        Modifier.fillMaxHeight()
                            .clickable(role = Role.Tab) { analisando = false; escopo.launch { paginas.animateScrollToPage(i) } }
                            .padding(horizontal = 10.dp),
                        Alignment.Center,
                    ) { Rotulo(nome, 20.dp, cor = if (atual) Cores.Pressao else Cores.Rotulo) }
                }
                Box(
                    Modifier.fillMaxHeight().clickable(role = Role.Tab) { analisando = true }.padding(horizontal = 10.dp),
                    Alignment.Center,
                ) { Rotulo("ANÁLISES", 20.dp, cor = if (analisando) Cores.Pressao else Cores.Rotulo) }
            }
            when {
                alertas.isNotEmpty() -> Rotulo(alertas.first().texto, 26.dp, cor = Cores.Alerta)
                aqueceuAgora -> Rotulo("PODE PISAR", 26.dp, cor = Cores.Bom)
                !gravacaoLigada || gravandoDesde != null -> Box(
                    Modifier.fillMaxHeight().clickable(onClickLabel = "Abrir a opção de gravação") { secao = Secao.AJUSTES; analisando = true }
                        .padding(horizontal = 8.dp),
                    Alignment.Center,
                ) {
                    if (gravacaoLigada) Rotulo("GRAVANDO ${tempo((agoraMs - (gravandoDesde ?: agoraMs)).coerceAtLeast(0))}", 18.dp, cor = Cores.Texto)
                    else Rotulo("GRAVAÇÃO DESLIGADA", 18.dp)
                }
            }
            // Com aviso na barra, o selo encolhe para os dois caberem.
            val comAviso = alertas.isNotEmpty() || aqueceuAgora
            val d = diagnostico
            if (d == null) Selo("SIMULADO", Cores.Pressao, fase.takeUnless { comAviso || !gravacaoLigada }, "Pular para o próximo trecho", central.simulador::pularTrecho)
            else Selo(
                if (painel.simulada) "SIMULADO" else "OBD2", if (painel.simulada) Cores.Pressao else Cores.Rotulo,
                // Sem leitura, a situação aparece mesmo com alerta: os números na tela podem estar parados.
                d.etapa.rotulo.takeIf { d.etapa != Etapa.LENDO }, "Abrir o diagnóstico",
            ) { secao = Secao.DIAGNOSTICO; analisando = true }
        }
        if (analisando) Box(Modifier.weight(1f)) {
            AreaAnalises(central, analises, painel.simulada, agoraMs, secao, { secao = it }, exportar, { revendo = it.id }, { hud = true }) { contexto.startActivity(paginaDePermissoes(contexto)) }
        } else HorizontalPager(paginas, Modifier.weight(1f)) { pagina ->
            when (pagina) {
                0 -> TelaTurbo(painel, agoraMs, limites)
                1 -> TelaAoVivo(painel, agoraMs, SystemClock::elapsedRealtime)
                2 -> TelaTemperaturas(painel, agoraMs, limites)
                else -> TelaConsumo(painel, agoraMs, preco)
            }
        }
    }
}

/** Diz de onde vêm os dados e, se for o caso, em que situação. */
@Composable
private fun Selo(titulo: String, cor: Color, fase: String?, acao: String, aoTocar: () -> Unit) {
    Box(Modifier.fillMaxHeight().clickable(onClickLabel = acao, onClick = aoTocar), Alignment.Center) {
        Row(Modifier.border(2.dp, cor).padding(horizontal = 10.dp, vertical = 3.dp)) {
            Rotulo(titulo, 20.dp, cor = cor)
            if (fase != null) Rotulo(" · $fase", 20.dp)
        }
    }
}

@Composable
private fun Sons(alertas: Set<Alerta>, aqueceuAgora: Boolean) {
    // Alguns aparelhos recusam o gerador de tons; o aviso visual continua valendo.
    val tons = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }.getOrNull() }
    DisposableEffect(tons) { onDispose { tons?.release() } }
    LaunchedEffect(alertas) { if (alertas.isNotEmpty()) tons?.startTone(ToneGenerator.TONE_CDMA_ABBR_ALERT, 600) }
    LaunchedEffect(aqueceuAgora) { if (aqueceuAgora) tons?.startTone(ToneGenerator.TONE_PROP_ACK, 200) }
}
