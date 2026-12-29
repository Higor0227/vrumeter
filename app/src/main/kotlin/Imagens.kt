package br.vrumeter.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import br.vrumeter.nucleo.Fatia
import br.vrumeter.nucleo.Ponto
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Desenha fora da tela, sempre com 3 pixels por dp, para a imagem não depender do aparelho. */
private fun imagem(larguraDp: Int, alturaDp: Int, desenho: DrawScope.() -> Unit): ImageBitmap {
    val mapa = ImageBitmap(larguraDp * 3, alturaDp * 3)
    CanvasDrawScope().draw(Density(3f), LayoutDirection.Ltr, Canvas(mapa), Size(mapa.width.toFloat(), mapa.height.toFloat())) {
        drawRect(Cores.Fundo)
        desenho()
    }
    return mapa
}

private fun DrawScope.escrever(medidor: TextMeasurer, texto: String, x: Dp, y: Dp, tamanho: Dp, cor: Color = Cores.Rotulo, centro: Boolean = false) {
    val medido = medidor.measure(texto, estilo(tamanho, cor), softWrap = false, maxLines = 1, density = this)
    drawText(medido, topLeft = Offset(x.toPx() - if (centro) medido.size.width / 2f else 0f, y.toPx()))
}

/**
 * O trajeto dá uma volta no sentido do relógio, começando em cima. O giro empurra o anel para
 * fora, a pressão vira o raio amarelo e o vácuo, o azul para dentro.
 */
private fun DrawScope.impressao(fatias: List<Fatia?>, centro: Offset, raio: Float) {
    val meia = PI / fatias.size
    val petala = Path()
    fun ponto(angulo: Double, r: Float) = centro + Offset(cos(angulo).toFloat(), sin(angulo).toFloat()) * r
    fatias.forEachIndexed { i, f ->
        if (f == null) return@forEachIndexed
        val angulo = 2 * PI * i / fatias.size - PI / 2
        val anel = raio * (0.42f + 0.30f * (f.rpm / RPM_ESCALA).toFloat().coerceIn(0f, 1f))
        // Uma sobra mínima entre vizinhas evita frestas do arredondamento.
        fun encher(outro: Float, cor: Color) {
            petala.rewind()
            for ((k, p) in listOf(ponto(angulo - meia * 1.08, anel), ponto(angulo - meia * 1.08, outro), ponto(angulo + meia * 1.08, outro), ponto(angulo + meia * 1.08, anel)).withIndex()) {
                if (k == 0) petala.moveTo(p.x, p.y) else petala.lineTo(p.x, p.y)
            }
            petala.close()
            drawPath(petala, cor)
        }
        val vacuo = (-f.turboMin).toFloat().coerceIn(0f, 1f)
        val pressao = f.turboMax.toFloat().coerceIn(0f, 1f)
        if (vacuo > 0) encher(anel - raio * 0.32f * vacuo, lerp(Color(0xFF0E2A3A), Cores.Vacuo, vacuo))
        if (pressao > 0) encher(anel + raio * 0.28f * pressao, lerp(Color(0xFF8A5600), Color(0xFFFFC74D), pressao))
        drawCircle(Cores.Texto, raio * 0.006f, ponto(angulo, anel))
    }
}

private fun papelDeParede(a: AnaliseDoTrajeto, medidor: TextMeasurer) = imagem(360, 780) {
    impressao(a.impressao, Offset(size.width / 2, size.height * 0.52f), size.width * 0.47f)
    escrever(medidor, "${a.trajeto.data} · ${tempo(a.trajeto.duracaoMs ?: 0)}${if (a.trajeto.simulado) " · SIMULADO" else ""}", 180.dp, 640.dp, 13.dp, Cores.Velho, centro = true)
}

private fun cartao(a: AnaliseDoTrajeto, medidor: TextMeasurer) = imagem(360, 450) {
    val t = a.trajeto
    inset(20.dp.toPx(), 14.dp.toPx(), size.width - 54.dp.toPx(), size.height - 48.dp.toPx()) { marca(1f) }
    escrever(medidor, "VRUMETER", 60.dp, 20.dp, 20.dp, Cores.Texto)
    escrever(medidor, t.data + if (t.simulado) " · SIMULADO" else "", 190.dp, 23.dp, 14.dp, if (t.simulado) Cores.Pressao else Cores.Rotulo)
    escrever(medidor, "PICO DO TURBO", 20.dp, 66.dp, 14.dp)
    escrever(medidor, "${bar(t.picoTurbo)} bar", 20.dp, 80.dp, 52.dp, Cores.Texto)
    val m = t.medidas
    val dados = listOfNotNull(
        "GIRO MÁXIMO" to "${inteiro(t.giroMax)} rpm",
        "DURAÇÃO" to tempo(t.duracaoMs ?: 0),
        m.distanciaKm?.let { "DISTÂNCIA" to "${decimal(it)} km" },
        m.kmPorLitro?.let { "CONSUMO" to "${decimal(it)} km/l" },
        m.respostaS?.let { "RESPOSTA DO TURBO" to "${decimal(it)} ± ${decimal(m.respostaDuvidaS)} s" },
        m.potenciaCv?.let { "POTÊNCIA ESTIMADA" to "${inteiro(it)} cv" },
    )
    dados.forEachIndexed { i, (nome, valor) ->
        val x = if (i % 2 == 0) 20.dp else 190.dp
        val y = 156.dp + 50.dp * (i / 2)
        escrever(medidor, nome, x, y, 13.dp)
        escrever(medidor, valor, x, y + 13.dp, 25.dp, Cores.Texto)
    }
    escrever(medidor, "PRESSÃO DO TURBO NO TRAJETO", 20.dp, 314.dp, 13.dp)
    curva(a.calor.turbo, t.duracaoMs ?: 0, Offset(20.dp.toPx(), 350.dp.toPx()), Size(320.dp.toPx(), 82.dp.toPx()))
}

/** Em degraus, como nas outras telas: nada é inventado entre duas leituras. */
private fun DrawScope.curva(pontos: List<Ponto>, duracaoMs: Long, canto: Offset, area: Size) {
    if (pontos.isEmpty() || duracaoMs <= 0) return
    val minimo = pontos.minOf { it.valor }
    val maximo = pontos.maxOf { it.valor }.coerceAtLeast(minimo + 0.01)
    fun x(ms: Long) = canto.x + area.width * ms / duracaoMs
    fun y(v: Double) = canto.y + area.height * (1 - ((v - minimo) / (maximo - minimo)).toFloat())
    if (minimo < 0 && maximo > 0) drawLine(Cores.Velho, Offset(canto.x, y(0.0)), Offset(canto.x + area.width, y(0.0)), 1.dp.toPx())
    val linha = Path()
    pontos.forEachIndexed { i, p ->
        val antes = pontos.getOrNull(i - 1)
        if (antes == null || p.instanteMs - antes.instanteMs > maxOf(4_000, duracaoMs / 100)) linha.moveTo(x(p.instanteMs), y(p.valor))
        else { linha.lineTo(x(p.instanteMs), y(antes.valor)); linha.lineTo(x(p.instanteMs), y(p.valor)) }
    }
    drawPath(linha, Cores.Pressao, style = Stroke(1.5.dp.toPx()))
    pontos.maxBy { it.valor }.let { marcadorPico(Offset(x(it.instanteMs), y(it.valor) - 2.dp.toPx())) }
}

@Composable
fun TelaImagens(a: AnaliseDoTrajeto) {
    if (a.impressao.isEmpty()) return Vazio("Este trajeto não tem giro e pressão para desenhar.")
    val medidor = rememberTextMeasurer()
    val contexto = LocalContext.current
    val escopo = rememberCoroutineScope()
    var imagens by remember(a) { mutableStateOf<Pair<ImageBitmap, ImageBitmap>?>(null) }
    var aviso by remember(a) { mutableStateOf<String?>(null) }
    LaunchedEffect(a) { imagens = withContext(Dispatchers.Default) { papelDeParede(a, medidor) to cartao(a, medidor) } }
    val (digital, resumo) = imagens ?: return Vazio("Desenhando…")
    fun enviar(mapa: ImageBitmap, nome: String) {
        escopo.launch { aviso = if (compartilhar(contexto, mapa, nome)) null else "Não foi possível criar a imagem." }
    }
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(20.dp)) {
        Image(digital, "Impressão digital do trajeto", Modifier.fillMaxHeight().aspectRatio(360f / 780).border(1.dp, Cores.Grade))
        Image(resumo, "Cartão do trajeto", Modifier.fillMaxHeight().aspectRatio(360f / 450).border(1.dp, Cores.Grade))
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Rotulo("IMAGENS", 24.dp, cor = Cores.Texto)
            Texto("A digital é uma volta no relógio: o anel é o giro, amarelo é pressão e azul é vácuo.", tamanho = 15.dp)
            Botao("ENVIAR DIGITAL", Modifier.fillMaxWidth()) { enviar(digital, "vrumeter_digital") }
            Botao("ENVIAR CARTÃO", Modifier.fillMaxWidth()) { enviar(resumo, "vrumeter_cartao") }
            Texto("O trajeto é o escolhido em TRAJETOS.", tamanho = 15.dp)
            aviso?.let { Texto(it, cor = Cores.Pressao) }
        }
    }
}

/** Abre a folha de compartilhamento do Android: é a pessoa que escolhe para onde vai. */
private suspend fun compartilhar(contexto: Context, mapa: ImageBitmap, nome: String): Boolean = try {
    val arquivo = withContext(Dispatchers.IO) {
        val pasta = File(contexto.cacheDir, "imagens").apply { mkdirs() }
        File(pasta, "$nome.png").also { f -> f.outputStream().use { mapa.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    val uri = FileProvider.getUriForFile(contexto, "${contexto.packageName}.imagens", arquivo)
    val envio = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // A prévia da folha também precisa da permissão de leitura.
    envio.clipData = ClipData.newRawUri(null, uri)
    contexto.startActivity(Intent.createChooser(envio, null))
    true
} catch (e: IOException) {
    Log.w("Vrumeter", "Falha ao criar a imagem", e)
    false
} catch (e: ActivityNotFoundException) {
    Log.w("Vrumeter", "Nada para compartilhar", e)
    false
}
