package br.vrumeter.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DataArquivo = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm").withZone(ZoneId.systemDefault())
val Trajeto.arquivoCsv: String
    get() = "vrumeter_${DataArquivo.format(Instant.ofEpochMilli(inicioEpochMs))}${if (simulado) "_simulado" else ""}.csv"

@Composable
fun TelaTrajetos(modelo: AnalisesViewModel, simulada: Boolean, gravacao: Boolean, aoExportar: (Trajeto) -> Unit, aoRever: (Trajeto) -> Unit) {
    val trajetos by modelo.trajetos.collectAsStateWithLifecycle()
    val atual by modelo.selecionado.collectAsStateWithLifecycle()
    var editando by rememberSaveable { mutableStateOf(false) }
    val lista = trajetos ?: return
    val exemplos = @Composable { if (simulada) Botao("CRIAR 3 EXEMPLOS", aoTocar = modelo::criarExemplos) }
    if (lista.isEmpty()) {
        Vazio(if (gravacao) "Nenhum trajeto ainda. A gravação começa sozinha quando o motor liga." else "Nenhum trajeto. A gravação está desligada em AJUSTES.") { exemplos() }
        return
    }
    val t = atual ?: return
    if (editando) {
        Edicao(t, { editando = false }) { etiqueta, obs -> modelo.mudarTextos(t.id, etiqueta, obs); editando = false }
        return
    }
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(20.dp)) {
        LazyColumn(Modifier.width(262.dp).fillMaxHeight()) {
            items(lista, key = { it.id }) { item -> Linha(item, item.id == t.id) { modelo.escolher(item.id) } }
            item { exemplos() }
        }
        Detalhes(t, modelo, aoExportar, aoRever) { editando = true }
    }
}

@Composable
private fun Linha(t: Trajeto, ativo: Boolean, aoTocar: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(onClick = aoTocar)
            .background(if (ativo) Cores.Trilho else Cores.Fundo).padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Rotulo(t.data, 20.dp, cor = Cores.Texto)
            Rotulo("${bar(t.picoTurbo)} bar", 20.dp, cor = Cores.Texto)
        }
        val partes = listOfNotNull(
            tempo(t.duracaoMs ?: 0), "SIMULADO".takeIf { t.simulado }, t.medidas.kmPorLitro?.let { "${decimal(it)} KM/L" }, t.etiqueta.uppercase().ifEmpty { null },
        )
        Rotulo(partes.joinToString(" · "), 15.dp)
    }
}

@Composable
private fun Detalhes(t: Trajeto, modelo: AnalisesViewModel, aoExportar: (Trajeto) -> Unit, aoRever: (Trajeto) -> Unit, aoEditar: () -> Unit) {
    var excluindo by remember(t.id) { mutableStateOf(false) }
    val mensagem by modelo.mensagem.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Dado("PICO DE TURBO", bar(t.picoTurbo), "bar", t.picoTurboMs)
            Dado("GIRO MÁXIMO", inteiro(t.giroMax), "rpm", t.giroMaxMs)
            if (t.cargaAltaMs != null) Dado("CARGA DE 70% OU MAIS", tempo(t.cargaAltaMs), "", null)
        }
        t.forteMs?.let { ms ->
            val kmh = t.forteKmh?.let { ", a ${inteiro(it)} km/h" }.orEmpty()
            Rotulo("MOMENTO MAIS FORTE", 16.dp, Modifier.padding(top = 6.dp))
            Rotulo("${bar(t.forteTurbo)} bar com ${inteiro(t.forteRpm)} rpm$kmh, em ${tempo(ms)}", 20.dp, cor = Cores.Texto)
            Texto("Maior pressão absoluta x giro. É um indício, não medida de potência.", tamanho = 15.dp)
        }
        if (t.zeroEstimado) Texto("Pressão com zero estimado em 101 kPa: a atmosférica não foi medida.", tamanho = 15.dp, cor = Cores.Pressao)
        if (t.interrompido) Texto("Gravação interrompida. Está aqui tudo que foi salvo até ali.", tamanho = 15.dp, cor = Cores.Pressao)
        val m = t.medidas
        if (m.litros != null) {
            Rotulo("COMBUSTÍVEL", 16.dp, Modifier.padding(top = 6.dp))
            val partes = listOfNotNull(
                m.kmPorLitro?.let { "${decimal(it)} km/l" }, m.distanciaKm?.let { "${decimal(it)} km" }, "${decimal(m.litros, 2)} L", t.custo?.let { reais(it) },
            )
            Rotulo(partes.joinToString(" · "), 20.dp, cor = Cores.Texto)
        } else m.distanciaKm?.let { Rotulo("${decimal(it)} km, sem leitura confiável de consumo", 18.dp, Modifier.padding(top = 6.dp)) }
        val notas = listOf(t.etiqueta.takeIf { it.isNotEmpty() }?.let { "Etiqueta: $it" }, t.observacoes.ifEmpty { null }).filterNotNull()
        if (notas.isNotEmpty()) Texto(notas.joinToString("\n"), Modifier.padding(vertical = 4.dp), cor = Cores.Texto)
        Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(8.dp)) {
            if (excluindo) {
                Botao("EXCLUIR DE VEZ") { modelo.excluir(t.id) }
                Botao("CANCELAR") { excluindo = false }
            } else {
                Botao("REVER", cor = Cores.Pressao) { aoRever(t) }
                Botao("ANOTAR", aoTocar = aoEditar)
                Botao("EXPORTAR CSV") { modelo.limparMensagem(); aoExportar(t) }
                Botao("EXCLUIR") { excluindo = true }
            }
        }
        mensagem?.let { Texto(it, cor = Cores.Texto) }
    }
}

@Composable
private fun Dado(nome: String, valor: String, unidade: String, quandoMs: Long?) {
    Column {
        Rotulo(nome, 16.dp)
        Row(verticalAlignment = Alignment.Bottom) {
            NumeroFixo(valor, 40.dp)
            Rotulo(unidade, 18.dp, Modifier.padding(start = 4.dp, bottom = 6.dp))
        }
        if (quandoMs != null) Rotulo("em ${tempo(quandoMs)}", 15.dp)
    }
}

@Composable
private fun Edicao(t: Trajeto, aoCancelar: () -> Unit, aoSalvar: (String, String) -> Unit) {
    var etiqueta by rememberSaveable { mutableStateOf(t.etiqueta) }
    var observacoes by rememberSaveable { mutableStateOf(t.observacoes) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Rotulo("TRAJETO ${t.data}", 22.dp, cor = Cores.Texto)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Botao("CANCELAR", aoTocar = aoCancelar)
                Botao("SALVAR", ativo = true) { aoSalvar(etiqueta, observacoes) }
            }
        }
        Texto("Etiqueta para comparar grupos, como antes ou depois")
        Campo(etiqueta, true) { etiqueta = it.take(24) }
        Texto("Observações", Modifier.padding(top = 8.dp))
        Campo(observacoes, false) { observacoes = it.take(500) }
    }
}

@Composable
private fun Campo(valor: String, umaLinha: Boolean, aoMudar: (String) -> Unit) = BasicTextField(
    valor, aoMudar,
    Modifier.fillMaxWidth().padding(top = 4.dp).border(1.5.dp, Cores.Velho).padding(12.dp),
    textStyle = LocalDensity.current.estilo(20.dp), singleLine = umaLinha, cursorBrush = SolidColor(Cores.Pressao),
)
