package br.vrumeter.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import br.vrumeter.nucleo.FaixaGiro
import br.vrumeter.nucleo.INCERTEZA_MAXIMA_S
import br.vrumeter.nucleo.LadoComparado
import br.vrumeter.nucleo.MapaTurbo
import br.vrumeter.nucleo.Pid
import br.vrumeter.nucleo.Ponto
import br.vrumeter.nucleo.maisProximo
import kotlin.math.ceil
import kotlin.math.ln

/** Área do gráfico, com espaço para os números dos eixos. */
private fun DrawScope.area(esquerda: Float = 44f, baixo: Float = 26f) =
    Rect(esquerda.dp.toPx(), 8.dp.toPx(), size.width - 10.dp.toPx(), size.height - baixo.dp.toPx())

private fun DrawScope.numeroX(m: TextMeasurer, texto: String, x: Float, topo: Float) {
    val t = m.measure(texto, estilo(16.dp, Cores.Rotulo, FontWeight.Medium))
    drawText(t, topLeft = Offset((x - t.size.width / 2f).coerceIn(0f, size.width - t.size.width), topo + 4.dp.toPx()))
}

private fun DrawScope.numeroY(m: TextMeasurer, texto: String, direita: Float, y: Float) {
    val t = m.measure(texto, estilo(16.dp, Cores.Rotulo, FontWeight.Medium))
    drawText(t, topLeft = Offset(direita - t.size.width - 6.dp.toPx(), y - t.size.height / 2f))
}

@Composable
private fun Rampa(inicio: String, fim: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Rotulo(inicio, 16.dp)
        Box(
            Modifier.padding(horizontal = 6.dp).size(90.dp, 12.dp)
                .background(Brush.horizontalGradient(List(11) { rampa(it / 10f) })),
        )
        Rotulo(fim, 16.dp)
    }
}

// ---------- 4. Mapa do turbo ----------

@Composable
fun TelaMapa(quantos: Int, mapa: MapaTurbo) {
    if (mapa.totalMs == 0L) return Vazio("Ainda não há trajetos com giro e pressão para montar o mapa.")
    var porCarga by rememberSaveable { mutableStateOf(false) }
    var celula by rememberSaveable { mutableIntStateOf(-1) }
    val medidor = rememberTextMeasurer()
    val maior = mapa.maiorTempoMs
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp)) {
        Canvas(
            Modifier.weight(1f).fillMaxHeight().pointerInput(Unit) {
                detectTapGestures { p ->
                    // Mesma conta de margens do desenho.
                    val x = (p.x - 44.dp.toPx()) / (size.width - 54.dp.toPx())
                    val y = (p.y - 8.dp.toPx()) / (size.height - 34.dp.toPx())
                    celula = if (x !in 0f..0.9999f || y !in 0f..0.9999f) -1
                    else (MapaTurbo.LINHAS - 1 - (y * MapaTurbo.LINHAS).toInt()) * MapaTurbo.COLUNAS + (x * MapaTurbo.COLUNAS).toInt()
                }
            },
        ) {
            val a = area()
            val lx = a.width / MapaTurbo.COLUNAS
            val ly = a.height / MapaTurbo.LINHAS
            val vao = 1.dp.toPx()
            for (l in 0 until MapaTurbo.LINHAS) for (c in 0 until MapaTurbo.COLUNAS) {
                val t = mapa.tempoMs(c, l)
                val fracao = when {
                    t == 0L -> null
                    porCarga -> mapa.cargaMedia(c, l)?.let { (it / 100).toFloat() }
                    else -> (ln(1 + t / 1000.0) / ln(1 + maior / 1000.0)).toFloat()
                }
                val canto = Offset(a.left + c * lx + vao, a.bottom - (l + 1) * ly + vao)
                val lado = Size(lx - 2 * vao, ly - 2 * vao)
                drawRect(if (fracao == null) Color(0xFF14181B) else rampa(fracao), canto, lado)
                if (celula == l * MapaTurbo.COLUNAS + c) drawRect(Cores.Texto, canto, lado, style = Stroke(3.dp.toPx()))
            }
            for (c in 0..MapaTurbo.COLUNAS) if (c % 2 == 1) {
                numeroX(medidor, inteiro(MapaTurbo.RPM_INICIO + c * MapaTurbo.RPM_PASSO), a.left + c * lx, a.bottom)
            }
            for (l in 0..MapaTurbo.LINHAS) if (l % 2 == 0) {
                numeroY(medidor, decimal(MapaTurbo.BAR_INICIO + l * MapaTurbo.BAR_PASSO).replace("−0,0", "0,0"), a.left, a.bottom - l * ly)
            }
            val zero = a.bottom - ((0 - MapaTurbo.BAR_INICIO) / MapaTurbo.BAR_PASSO).toFloat() * ly
            drawLine(Cores.Texto, Offset(a.left, zero), Offset(a.right, zero), 1.5.dp.toPx())
        }
        Column(Modifier.width(224.dp)) {
            Titulo("MAPA DO TURBO", "Pressão (bar) por giro (rpm), somando $quantos ${if (quantos == 1) "trajeto" else "trajetos"}")
            Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
                Botao("TEMPO", ativo = !porCarga) { porCarga = false }
                Botao("CARGA MÉDIA", ativo = porCarga) { porCarga = true }
            }
            if (porCarga) Rampa("0%", "100%") else Rampa("0 s", tempo(maior))
            if (!porCarga) Texto("Cor em escala logarítmica", tamanho = 15.dp)
            if (celula < 0) Texto("Toque numa célula para ver os valores.", Modifier.padding(top = 10.dp))
            else {
                val c = celula % MapaTurbo.COLUNAS
                val l = celula / MapaTurbo.COLUNAS
                val rpm = MapaTurbo.RPM_INICIO + c * MapaTurbo.RPM_PASSO
                val p = MapaTurbo.BAR_INICIO + l * MapaTurbo.BAR_PASSO
                val t = mapa.tempoMs(c, l)
                Column(Modifier.padding(top = 10.dp)) {
                    Rotulo("${inteiro(rpm)} a ${inteiro(rpm + MapaTurbo.RPM_PASSO)} rpm", 18.dp, cor = Cores.Texto)
                    Rotulo("${bar(p)} a ${bar(p + MapaTurbo.BAR_PASSO)} bar", 18.dp, cor = Cores.Texto)
                    if (t == 0L) Rotulo("sem dados", 18.dp)
                    else {
                        Rotulo("${decimal(t / 1000.0)} s neste ponto", 18.dp, cor = Cores.Texto)
                        Rotulo("carga média ${mapa.cargaMedia(c, l)?.let { "${inteiro(it)}%" } ?: SEM_LEITURA}", 18.dp, cor = Cores.Texto)
                    }
                }
            }
        }
    }
}

// ---------- 5. CVT ----------

@Composable
fun TelaCvt(analise: AnaliseDoTrajeto) {
    val pontos = analise.cvt
    if (pontos.isEmpty()) return Vazio("Este trajeto não tem velocidade e giro com o carro andando.")
    val medidor = rememberTextMeasurer()
    val maxKmh = remember(pontos) { (ceil(pontos.maxOf { it.kmh } / 20) * 20).coerceAtLeast(60.0) }
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp)) {
        Canvas(Modifier.weight(1f).fillMaxHeight()) {
            val a = area()
            for (i in 0..7) {
                val y = a.bottom - a.height * i / 7f
                drawLine(Cores.Grade, Offset(a.left, y), Offset(a.right, y), 1.dp.toPx())
                numeroY(medidor, "${i * 1000}", a.left, y)
            }
            for (v in 0..maxKmh.toInt() step 20) {
                val x = a.left + a.width * (v / maxKmh).toFloat()
                drawLine(Cores.Grade, Offset(x, a.top), Offset(x, a.bottom), 1.dp.toPx())
                numeroX(medidor, "$v", x, a.bottom)
            }
            // Carga maior por cima, porque é o que se procura neste gráfico.
            for (p in pontos.sortedBy { it.carga ?: -1.0 }) {
                val centro = Offset(a.left + a.width * (p.kmh / maxKmh).toFloat(), a.bottom - a.height * (p.rpm / RPM_ESCALA).toFloat().coerceAtMost(1f))
                drawCircle(Cores.Fundo, 5.dp.toPx(), centro)
                val carga = p.carga
                if (carga == null) drawCircle(Cores.Velho, 3.5.dp.toPx(), centro, style = Stroke(1.dp.toPx()))
                else drawCircle(rampa((carga / 100).toFloat()), 4.dp.toPx(), centro)
            }
        }
        Column(Modifier.width(224.dp)) {
            Titulo("CVT", "Giro (rpm) por velocidade (km/h), trajeto de ${analise.trajeto.data}")
            Column(Modifier.padding(top = 12.dp)) {
                Rotulo("CARGA", 16.dp)
                Rampa("0%", "100%")
            }
            Texto(
                "Cada ponto é uma leitura de velocidade com o giro mais recente. Pontos alinhados em rampa indicam relação quase fixa " +
                    "entre giro e velocidade.",
                Modifier.padding(top = 12.dp), 16.dp,
            )
            Rotulo("${pontos.size} pontos", 16.dp, Modifier.padding(top = 8.dp))
        }
    }
}

// ---------- 6. Resposta do turbo ----------

@Composable
fun TelaResposta(analise: AnaliseDoTrajeto) {
    val r = analise.resposta
    val medidor = rememberTextMeasurer()
    Column(Modifier.fillMaxSize()) {
        Titulo("RESPOSTA DO TURBO", "Tempo entre pisar e chegar a 80% da maior pressão da pisada, trajeto de ${analise.trajeto.data}")
        if (r.acelerador == null) return@Column Vazio("O carro não informou pedal nem borboleta neste trajeto.")
        val ritmo = r.intervaloAceleradorMs?.let { "Acelerador lido a cada $it ms. " }.orEmpty()
        val fora = when (r.descartadasPorTaxa) {
            0 -> ""
            1 -> "1 pisada sem cálculo: leitura lenta demais (dúvida acima de ±${decimal(INCERTEZA_MAXIMA_S)} s)."
            else -> "${r.descartadasPorTaxa} pisadas sem cálculo: leitura lenta demais (dúvida acima de ±${decimal(INCERTEZA_MAXIMA_S)} s)."
        }
        Texto(ritmo + fora, Modifier.padding(top = 2.dp), 16.dp, if (r.descartadasPorTaxa > 0) Cores.Pressao else Cores.Rotulo)
        if (r.eventos.isEmpty()) {
            return@Column Vazio(if (r.descartadasPorTaxa > 0) "A taxa de leitura foi baixa demais para calcular." else "Nenhuma pisada forte e mantida neste trajeto.")
        }
        val fimEscala = ceil(r.eventos.maxOf { it.tempoS + it.incertezaS }).coerceAtLeast(2.0)
        Canvas(Modifier.fillMaxWidth().padding(start = 168.dp, end = 132.dp).height(22.dp)) {
            for (s in 0..fimEscala.toInt()) numeroX(medidor, "$s s", 8.dp.toPx() + (size.width - 16.dp.toPx()) * (s / fimEscala).toFloat(), -4.dp.toPx())
        }
        LazyColumn(Modifier.weight(1f)) {
            items(r.eventos) { e ->
                Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.width(168.dp)) {
                        Rotulo("de ${inteiro(e.rpmInicial)} rpm", 18.dp, cor = Cores.Texto)
                        Rotulo("em ${tempo(e.instanteMs)}, até ${bar(e.alvoBar)} bar", 15.dp)
                    }
                    Canvas(Modifier.weight(1f).fillMaxHeight()) {
                        fun x(s: Double) = 8.dp.toPx() + (size.width - 16.dp.toPx()) * (s / fimEscala).toFloat()
                        for (s in 0..fimEscala.toInt()) drawLine(Cores.Grade, Offset(x(s.toDouble()), 0f), Offset(x(s.toDouble()), size.height), 1.dp.toPx())
                        val y = size.height / 2
                        val de = x(e.tempoS - e.incertezaS)
                        val ate = x(e.tempoS + e.incertezaS)
                        drawLine(Cores.Pressao, Offset(de, y), Offset(ate, y), 2.dp.toPx())
                        for (ponta in listOf(de, ate)) drawLine(Cores.Pressao, Offset(ponta, y - 7.dp.toPx()), Offset(ponta, y + 7.dp.toPx()), 2.dp.toPx())
                        drawCircle(Cores.Fundo, 8.dp.toPx(), Offset(x(e.tempoS), y))
                        drawCircle(Cores.Pressao, 6.dp.toPx(), Offset(x(e.tempoS), y))
                    }
                    Rotulo("${decimal(e.tempoS)} ± ${decimal(e.incertezaS)} s", 22.dp, Modifier.width(132.dp).padding(start = 14.dp), Cores.Texto)
                }
            }
        }
    }
}

// ---------- 7. Calor na admissão ----------

@Composable
fun TelaCalor(analise: AnaliseDoTrajeto) {
    val s = analise.calor
    if (s.ar.isEmpty()) return Vazio("O carro não informou a temperatura do ar da admissão neste trajeto.")
    val duracao = (analise.trajeto.duracaoMs ?: 0).coerceAtLeast(1)
    var cursor by remember(analise) { mutableStateOf<Long?>(null) }
    val medidor = rememberTextMeasurer()
    fun mover(x: Float, largura: Int) { cursor = (duracao * (x / largura).coerceIn(0f, 1f)).toLong() }
    Column(Modifier.fillMaxSize()) {
        Titulo(
            "CALOR NA ADMISSÃO",
            "Trajeto de ${analise.trajeto.data}. Arraste para ler um instante. " + (s.acimaDoExternoC?.let {
                "Em média, o ar da admissão ficou ${inteiro(it)} °C acima do ar de fora (${inteiro(s.externo.map { p -> p.valor }.average())} °C)."
            } ?: "Mudar junto não prova que um causa o outro."),
        )
        Row(Modifier.weight(1f).padding(top = 4.dp), Arrangement.spacedBy(12.dp)) {
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .pointerInput(duracao) { detectTapGestures { mover(it.x, size.width) } }
                    .pointerInput(duracao) { detectHorizontalDragGestures { m, _ -> mover(m.position.x, size.width) } },
            ) {
                val faixa = Modifier.fillMaxWidth().weight(1f)
                Serie(s.ar, duracao, Pid.AR_ADMISSAO.prioridade.validadeMs, Cores.Texto, cursor, faixa)
                if (s.turbo.isNotEmpty()) Serie(s.turbo, duracao, 4_000, Cores.Pressao, cursor, faixa, pico = true)
                if (s.avanco.isNotEmpty()) Serie(s.avanco, duracao, Pid.AVANCO.prioridade.validadeMs, Cores.Vacuo, cursor, faixa)
                Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                    for (i in 0..4) numeroX(medidor, tempo(duracao * i / 4), size.width * i / 4f, -4.dp.toPx())
                }
            }
            Column(Modifier.width(150.dp).fillMaxHeight().padding(bottom = 22.dp)) {
                val c = cursor
                fun em(p: List<Ponto>) = if (c == null) null else maisProximo(p, c)?.valor
                Leiaute("AR", "°C", s.ar, em(s.ar), Modifier.weight(1f)) { inteiro(it) }
                if (s.turbo.isNotEmpty()) Leiaute("TURBO", "bar", s.turbo, em(s.turbo), Modifier.weight(1f)) { bar(it) }
                if (s.avanco.isNotEmpty()) Leiaute("AVANÇO", "graus", s.avanco, em(s.avanco), Modifier.weight(1f)) { inteiro(it) }
            }
        }
    }
}

/** Nome, valor no cursor e a faixa do trajeto, que faz o papel de escala. */
@Composable
private fun Leiaute(nome: String, unidade: String, pontos: List<Ponto>, valor: Double?, modifier: Modifier, formato: (Double) -> String) {
    Column(modifier, Arrangement.Center) {
        Rotulo(nome, 16.dp)
        if (valor != null) Rotulo("${formato(valor)} $unidade", 28.dp, cor = Cores.Texto)
        Rotulo("${formato(pontos.minOf { it.valor })} a ${formato(pontos.maxOf { it.valor })} $unidade", if (valor != null) 15.dp else 18.dp, cor = if (valor != null) Cores.Rotulo else Cores.Texto)
    }
}

@Composable
private fun Serie(pontos: List<Ponto>, duracaoMs: Long, buracoMs: Long, cor: Color, cursor: Long?, modifier: Modifier, pico: Boolean = false) {
    val linha = remember { Path() }
    Canvas(modifier.padding(vertical = 4.dp)) {
        val minimo = pontos.minOf { it.valor }
        val maximo = pontos.maxOf { it.valor }.coerceAtLeast(minimo + 1e-6)
        // Folga em cima para o marcador de pico não sair do quadro.
        val topo = if (pico) 18.dp.toPx() else 4.dp.toPx()
        fun x(t: Long) = size.width * t / duracaoMs
        fun y(v: Double) = size.height - 3.dp.toPx() - (size.height - topo - 3.dp.toPx()) * ((v - minimo) / (maximo - minimo)).toFloat()
        drawLine(Cores.Grade, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        if (minimo < 0 && maximo > 0) drawLine(Cores.Grade, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1.dp.toPx())
        linha.rewind()
        pontos.forEachIndexed { i, p ->
            val anterior = pontos.getOrNull(i - 1)
            if (anterior == null || p.instanteMs - anterior.instanteMs > buracoMs) linha.moveTo(x(p.instanteMs), y(p.valor))
            else { linha.lineTo(x(p.instanteMs), y(anterior.valor)); linha.lineTo(x(p.instanteMs), y(p.valor)) }
        }
        drawPath(linha, cor, style = Stroke(1.8.dp.toPx()))
        if (pico) pontos.maxBy { it.valor }.let { marcadorPico(Offset(x(it.instanteMs), y(it.valor) - 2.dp.toPx())) }
        cursor?.let { drawLine(Cores.Texto, Offset(x(it), 0f), Offset(x(it), size.height), 1.5.dp.toPx()) }
    }
}

// ---------- 8. Comparar ----------

private val CorA = Color(0xFFC98500)
private val CorB = Color(0xFF3987E5)

@Composable
fun TelaComparar(c: Comparacao?, opcoes: List<Lado>, aoEscolher: (Boolean, Lado) -> Unit) {
    if (opcoes.size < 2 || c == null) return Vazio("É preciso ter ao menos dois trajetos para comparar.")
    var escolhendo by rememberSaveable { mutableIntStateOf(0) }
    if (escolhendo > 0) {
        Column(Modifier.fillMaxSize()) {
            Rotulo(if (escolhendo == 1) "ESCOLHA O LADO A" else "ESCOLHA O LADO B", 24.dp, cor = Cores.Texto)
            LazyColumn {
                items(opcoes) { o ->
                    Box(
                        Modifier.fillMaxWidth().height(48.dp).clickable { aoEscolher(escolhendo == 1, o); escolhendo = 0 },
                        Alignment.CenterStart,
                    ) { Rotulo(if (o.ids.size > 1) "${o.rotulo} (${o.ids.size} trajetos)" else o.rotulo, 20.dp, cor = Cores.Texto) }
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Escolha(CorA, false, c.ladoA) { escolhendo = 1 }
            Escolha(CorB, true, c.ladoB) { escolhendo = 2 }
        }
        Row(Modifier.weight(1f), Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Rotulo("Pressão média (bar) por giro (rpm), com carga de 70% ou mais", 16.dp)
                if (c.a.curva.isEmpty() && c.b.curva.isEmpty()) Vazio("Nenhum dos lados tem carga alta suficiente.")
                else Curvas(c.a.curva, c.b.curva, Modifier.weight(1f).fillMaxWidth())
            }
            Column(Modifier.width(292.dp)) {
                Comparado("", "A", "B", titulo = true)
                Comparado("Trajetos", "${c.a.trajetos}", "${c.b.trajetos}")
                Comparado("Tempo total", tempo(c.a.duracaoMs), tempo(c.b.duracaoMs))
                Comparado("Pico, bar", bar(c.a.picoTurbo), bar(c.b.picoTurbo))
                Comparado("Giro máximo, rpm", inteiro(c.a.giroMax), inteiro(c.b.giroMax))
                Comparado("Tempo em carga alta", porcento(c.a.cargaAltaPct), porcento(c.b.cargaAltaPct))
                Comparado("Ar médio, °C", inteiro(c.a.arMedioC), inteiro(c.b.arMedioC))
                Comparado("Resposta mediana, s", resposta(c.a), resposta(c.b))
                Texto(
                    "Entre parênteses, quantas medições. Rota, clima e jeito de dirigir também mudam estes números." +
                        if (c.a.zeroEstimado || c.b.zeroEstimado) " Há trajeto com zero de pressão estimado." else "",
                    Modifier.padding(top = 4.dp), 15.dp,
                )
            }
        }
    }
}

private fun porcento(v: Double?) = v?.let { "${decimal(it)}%" } ?: SEM_LEITURA
private fun resposta(l: LadoComparado) = l.respostaS?.let { "${decimal(it)} (${l.respostas})" } ?: SEM_LEITURA

@Composable
private fun Escolha(cor: Color, quadrado: Boolean, lado: Lado, aoTocar: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(16.dp)) { marcaLado(center, cor, quadrado) }
        Rotulo(if (quadrado) "B" else "A", 20.dp, Modifier.padding(horizontal = 8.dp), Cores.Texto)
        Botao(lado.rotulo, aoTocar = aoTocar)
    }
}

/** A é círculo e B é quadrado: a identidade não depende só da cor. */
private fun DrawScope.marcaLado(centro: Offset, cor: Color, quadrado: Boolean) {
    val r = 5.dp.toPx()
    val folga = 2.dp.toPx()
    if (quadrado) {
        drawRect(Cores.Fundo, centro - Offset(r + folga, r + folga), Size(2 * (r + folga), 2 * (r + folga)))
        drawRect(cor, centro - Offset(r, r), Size(2 * r, 2 * r))
    } else {
        drawCircle(Cores.Fundo, r + folga, centro)
        drawCircle(cor, r, centro)
    }
}

@Composable
private fun Comparado(nome: String, a: String, b: String, titulo: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.5.dp)) {
        Rotulo(nome, 17.dp, Modifier.weight(1f))
        val cor = if (titulo) Cores.Rotulo else Cores.Texto
        for (v in listOf(a, b)) Box(Modifier.width(76.dp), Alignment.CenterEnd) { Rotulo(v, 18.dp, cor = cor) }
    }
}

@Composable
private fun Curvas(a: List<FaixaGiro>, b: List<FaixaGiro>, modifier: Modifier) {
    val medidor = rememberTextMeasurer()
    Canvas(modifier) {
        val r = area()
        val todos = a + b
        val piso = minOf(0.0, kotlin.math.floor(todos.minOf { it.turboMedio } / 0.4) * 0.4)
        val teto = maxOf(1.2, ceil(todos.maxOf { it.turboMedio } / 0.4) * 0.4)
        fun x(rpm: Double) = r.left + r.width * (rpm / RPM_ESCALA).toFloat()
        fun y(v: Double) = r.bottom - r.height * ((v - piso) / (teto - piso)).toFloat()
        var v = piso
        while (v <= teto + 1e-6) {
            drawLine(if (kotlin.math.abs(v) < 1e-6) Cores.Velho else Cores.Grade, Offset(r.left, y(v)), Offset(r.right, y(v)), 1.dp.toPx())
            numeroY(medidor, decimal(if (kotlin.math.abs(v) < 1e-6) 0.0 else v), r.left, y(v))
            v += 0.4
        }
        for (mil in 1..7) numeroX(medidor, "${mil * 1000}", x(mil * 1000.0), r.bottom)
        for ((curva, cor, quadrado) in listOf(Triple(a, CorA, false), Triple(b, CorB, true))) {
            // Só liga faixas vizinhas: onde falta dado, a linha para.
            for ((p, q) in curva.zipWithNext()) {
                if (q.rpmCentro - p.rpmCentro <= 500) drawLine(cor, Offset(x(p.rpmCentro), y(p.turboMedio)), Offset(x(q.rpmCentro), y(q.turboMedio)), 2.dp.toPx())
            }
            for (p in curva) marcaLado(Offset(x(p.rpmCentro), y(p.turboMedio)), cor, quadrado)
        }
    }
}
