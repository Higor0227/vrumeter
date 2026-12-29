package br.vrumeter.app

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.vrumeter.nucleo.Diagnostico
import br.vrumeter.nucleo.Etapa
import br.vrumeter.nucleo.Pid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val DataLog = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm")

private val Pid.nomeCurto: String
    get() = when (this) {
        Pid.RPM -> "Giro"
        Pid.COLETOR -> "Pressão do coletor"
        Pid.PEDAL -> "Pedal"
        Pid.BORBOLETA -> "Borboleta"
        Pid.CARGA -> "Carga"
        Pid.VELOCIDADE -> "Velocidade"
        Pid.AVANCO -> "Avanço da ignição"
        Pid.AGUA -> "Água"
        Pid.AR_ADMISSAO -> "Ar da admissão"
        Pid.VOLTAGEM -> "Voltagem"
        Pid.OLEO -> "Óleo"
        Pid.ATMOSFERICA -> "Atmosférica"
        Pid.CONSUMO -> "Consumo"
        Pid.MISTURA_CURTA -> "Mistura, curta"
        Pid.MISTURA_LONGA -> "Mistura, longa"
        Pid.TANQUE -> "Tanque"
        Pid.AR_EXTERNO -> "Ar externo"
        Pid.CATALISADOR -> "Catalisador"
    }

@Composable
fun TelaDiagnostico(central: Central, agoraMs: Long, aoPermitir: () -> Unit) {
    val origem by central.origem.collectAsStateWithLifecycle()
    val diagnostico by central.diagnostico.collectAsStateWithLifecycle()
    var escolhendo by rememberSaveable { mutableStateOf(false) }
    if (escolhendo) return EscolhaDaOrigem(origem, aoPermitir, { escolhendo = false }) { central.mudarOrigem(it); escolhendo = false }

    val contexto = LocalContext.current
    val escopo = rememberCoroutineScope()
    var aviso by remember { mutableStateOf<String?>(null) }
    val destino = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) escopo.launch {
            aviso = try {
                withContext(Dispatchers.IO) {
                    val saida = contexto.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("sem saída")
                    saida.use(central::exportarDiario)
                }
                "Log salvo."
            } catch (e: IOException) {
                Log.w("Vrumeter", "Falha ao exportar o log", e)
                "Não foi possível salvar o log."
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) { Titulo("DIAGNÓSTICO", "Fonte: ${origem.rotulo}. O Vrumeter só lê dados do carro.") }
            Botao("TROCAR FONTE") { escolhendo = true }
            Botao("EXPORTAR LOG") {
                if (central.diarioVazio) aviso = "Ainda não há log. Ele começa ao usar um adaptador."
                else { aviso = null; destino.launch("vrumeter_log_${DataLog.format(LocalDateTime.now())}.txt") }
            }
        }
        aviso?.let { Texto(it, cor = Cores.Texto) }
        val d = diagnostico
        if (d == null) Texto("Os dados são inventados pelo aplicativo. Para ler o carro, toque em TROCAR FONTE.", Modifier.padding(top = 12.dp), 20.dp)
        else {
            Situacao(d, agoraMs)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(24.dp)) {
                Resumo(d, Modifier.width(210.dp))
                Tabela(d, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Situacao(d: Diagnostico, agoraMs: Long) {
    Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Rotulo(d.etapa.rotulo, 26.dp, cor = if (d.etapa == Etapa.LENDO) Cores.Bom else Cores.Pressao)
        val espera = d.retomaEmMs?.let { ((it - agoraMs + 999) / 1000).coerceAtLeast(0) }
        val partes = listOfNotNull(d.motivo?.replaceFirstChar { it.uppercase() }, espera?.let { "Nova tentativa em $it s" })
        Texto(partes.joinToString(". "), Modifier.weight(1f), 18.dp, Cores.Texto)
    }
}

@Composable
private fun Resumo(d: Diagnostico, modifier: Modifier) = Column(modifier) {
    Rotulo("LEITURAS POR SEGUNDO", 16.dp)
    NumeroFixo(if (d.etapa == Etapa.LENDO) decimal(d.leiturasPorSegundo) else SEM_LEITURA, 48.dp)
    Texto("Adaptador: ${d.adaptador ?: SEM_LEITURA}", tamanho = 16.dp)
    if (d.recusados.isNotEmpty()) Texto("Ajustes recusados: ${d.recusados.joinToString { it.texto }}. A leitura segue sem eles.", tamanho = 16.dp)
    if (d.falhas.isEmpty() && d.adaptador != null) Texto("Nenhuma falha nesta ligação.", tamanho = 16.dp)
    for ((falha, vezes) in d.falhas.entries.sortedByDescending { it.value }) Texto("${falha.rotulo.replaceFirstChar { it.uppercase() }}: $vezes", tamanho = 16.dp)
}

@Composable
private fun Tabela(d: Diagnostico, modifier: Modifier) = Row(modifier, Arrangement.spacedBy(20.dp)) {
    // Primeiro os rápidos: são eles que dizem se o adaptador dá conta.
    val pids = Pid.entries
    for (coluna in pids.chunked((pids.size + 1) / 2)) Column(Modifier.weight(1f)) {
        for (pid in coluna) LinhaPid(pid, d)
    }
}

@Composable
private fun LinhaPid(pid: Pid, d: Diagnostico) {
    val aceito = d.aceitos?.contains(pid)
    val contagem = d.porPid[pid]
    val (texto, cor) = when {
        aceito == null -> SEM_LEITURA to Cores.Rotulo
        !aceito -> "não informa" to Cores.Velho
        contagem == null || contagem.respostas == 0 -> "não lido" to Cores.Rotulo
        d.etapa != Etapa.LENDO -> SEM_LEITURA to Cores.Rotulo
        else -> "${decimal(contagem.porSegundo)}/s" to Cores.Texto
    }
    Row(Modifier.fillMaxWidth().height(28.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Rotulo("%02X".format(pid.codigo), 16.dp, Modifier.width(24.dp))
        Box(Modifier.weight(1f)) { Rotulo(pid.nomeCurto, 17.dp, cor = if (aceito == false) Cores.Velho else Cores.Texto) }
        Rotulo(texto, 17.dp, cor = cor)
    }
}

@Composable
private fun EscolhaDaOrigem(atual: Origem, aoPermitir: () -> Unit, aoVoltar: () -> Unit, aoEscolher: (Origem) -> Unit) {
    val contexto = LocalContext.current
    val adaptadores = remember { pareados(contexto) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Titulo("DE ONDE LER", "Aparelhos já pareados no Android. Para parear o adaptador, use as configurações de Bluetooth.")
            }
            if (adaptadores == null) Botao("PERMITIR", aoTocar = aoPermitir)
            Botao("VOLTAR", Modifier.padding(start = 12.dp), aoTocar = aoVoltar)
        }
        if (adaptadores == null) Texto("Sem a permissão de aparelhos próximos não dá para ver os pareados.", cor = Cores.Pressao)
        LazyColumn {
            items(adaptadores.orEmpty() + Origem.Simulacao + Origem.Teste) { o ->
                Box(Modifier.fillMaxWidth().height(48.dp).clickable { aoEscolher(o) }, Alignment.CenterStart) {
                    Rotulo(o.rotulo, 20.dp, cor = if (o == atual) Cores.Pressao else Cores.Texto)
                }
            }
        }
    }
}
