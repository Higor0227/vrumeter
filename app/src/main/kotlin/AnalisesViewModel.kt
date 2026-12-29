package br.vrumeter.app

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.vrumeter.nucleo.Fatia
import br.vrumeter.nucleo.LadoComparado
import br.vrumeter.nucleo.Leitura
import br.vrumeter.nucleo.MapaTurbo
import br.vrumeter.nucleo.PontoCvt
import br.vrumeter.nucleo.Recorde
import br.vrumeter.nucleo.Replay
import br.vrumeter.nucleo.RespostaTurbo
import br.vrumeter.nucleo.Saude
import br.vrumeter.nucleo.SeriesCalor
import br.vrumeter.nucleo.avaliarSaude
import br.vrumeter.nucleo.compararLado
import br.vrumeter.nucleo.csv
import br.vrumeter.nucleo.impressaoDigital
import br.vrumeter.nucleo.pontosCvt
import br.vrumeter.nucleo.recordes
import br.vrumeter.nucleo.reduzir
import br.vrumeter.nucleo.respostaTurbo
import br.vrumeter.nucleo.seriesCalor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

class AnaliseDoTrajeto(val trajeto: Trajeto, val cvt: List<PontoCvt>, val resposta: RespostaTurbo, val calor: SeriesCalor, val impressao: List<Fatia?>)

/** Um trajeto ou um grupo deles, escolhido para um lado da comparação. */
data class Lado(val rotulo: String, val ids: List<Long>)

data class Comparacao(val ladoA: Lado, val ladoB: Lado, val a: LadoComparado, val b: LadoComparado)

private val DataCurta = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault())
val Trajeto.data: String get() = DataCurta.format(Instant.ofEpochMilli(inicioEpochMs))

@OptIn(ExperimentalCoroutinesApi::class)
class AnalisesViewModel(app: Application) : AndroidViewModel(app) {
    private val central = (app as VrumeterApp).central
    private val repositorio = central.repositorio
    private fun <T> Flow<T>.estado(inicial: T): StateFlow<T> =
        flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), inicial)

    /** Null enquanto o banco ainda não respondeu. */
    val trajetos: StateFlow<List<Trajeto>?> = repositorio.fechados.map<_, List<Trajeto>?> { it }.estado(null)

    // Simulado e real nunca se misturam numa mesma análise.
    private val comparaveis = combine(
        repositorio.fechados, central.painel.map { it.simulada }.distinctUntilChanged(),
    ) { l, simulada -> l.filter { it.simulado == simulada } }

    private val escolhido = MutableStateFlow<Long?>(null)
    fun escolher(id: Long) { escolhido.value = id }

    val selecionado: StateFlow<Trajeto?> =
        combine(repositorio.fechados, escolhido) { l, id -> l.firstOrNull { it.id == id } ?: l.firstOrNull() }.estado(null)

    val analise: StateFlow<AnaliseDoTrajeto?> =
        combine(repositorio.fechados, escolhido) { l, id -> l.firstOrNull { it.id == id } ?: l.firstOrNull() }
            // Editar observações não muda as leituras, então não recalcula.
            .distinctUntilChanged { a, b -> a?.id == b?.id }
            .mapLatest { t ->
                t?.let {
                    // O banco guarda uma folga depois do último giro, que não faz parte do trajeto.
                    val leituras = repositorio.leituras(it.id).filter { l -> l.instanteMs <= (it.duracaoMs ?: 0) }
                    val calor = seriesCalor(leituras)
                    AnaliseDoTrajeto(
                        it, pontosCvt(leituras), respostaTurbo(leituras),
                        SeriesCalor(reduzir(calor.ar, 400), reduzir(calor.turbo, 400), reduzir(calor.avanco, 400), calor.externo),
                        impressaoDigital(leituras),
                    )
                }
            }.estado(null)

    /** Do mais antigo ao mais novo, para o último ser comparado com o costume. */
    val saude: StateFlow<List<Saude>?> = comparaveis.map<_, List<Saude>?> { l -> avaliarSaude(l.reversed().map { it.medidas }) }.estado(null)

    val recordes: StateFlow<List<Recorde<Trajeto>>?> = comparaveis.map<_, List<Recorde<Trajeto>>?> { l -> recordes(l) { it.resumo } }.estado(null)

    suspend fun replay(id: Long): Pair<Trajeto, Replay>? = withContext(Dispatchers.Default) {
        val t = repositorio.trajeto(id) ?: return@withContext null
        t to Replay(repositorio.leituras(id).filter { it.instanteMs <= (t.duracaoMs ?: 0) }, t.simulado, central.limites.value)
    }

    private val mapas = ConcurrentHashMap<Long, MapaTurbo>()
    val mapa: StateFlow<Pair<Int, MapaTurbo>?> = comparaveis.map { l -> l.map { it.id } }.distinctUntilChanged().mapLatest { ids ->
        var soma = MapaTurbo()
        for (id in ids) soma += mapas[id] ?: MapaTurbo.de(repositorio.leituras(id)).also { mapas[id] = it }
        ids.size to soma
    }.estado(null)

    val opcoes: StateFlow<List<Lado>> = comparaveis.map { l ->
        val combustiveis = Combustivel.entries.map { c -> Lado(c.rotulo, l.filter { it.combustivel == c }.map { it.id }) }
        val etiquetas = l.filter { it.etiqueta.isNotEmpty() }.groupBy { it.etiqueta.lowercase() }
            .map { (nome, ts) -> Lado("ETIQUETA ${nome.uppercase()}", ts.map { it.id }) }
        combustiveis.filter { it.ids.isNotEmpty() } + etiquetas + l.map { Lado("TRAJETO ${it.data}", listOf(it.id)) }
    }.estado(emptyList())

    private val rotuloA = MutableStateFlow<String?>(null)
    private val rotuloB = MutableStateFlow<String?>(null)
    fun escolherLado(primeiro: Boolean, lado: Lado) { (if (primeiro) rotuloA else rotuloB).value = lado.rotulo }

    val comparacao: StateFlow<Comparacao?> = combine(comparaveis, opcoes, rotuloA, rotuloB) { l, o, a, b ->
        val ladoA = o.firstOrNull { it.rotulo == a } ?: o.firstOrNull()
        val ladoB = o.firstOrNull { it.rotulo == b } ?: o.firstOrNull { it != ladoA }
        if (ladoA == null || ladoB == null) null else Triple(l, ladoA, ladoB)
    }.mapLatest { t ->
        t?.let { (l, a, b) -> Comparacao(a, b, medir(l, a), medir(l, b)) }
    }.estado(null)

    private suspend fun medir(todos: List<Trajeto>, lado: Lado): LadoComparado =
        compararLado(todos.filter { it.id in lado.ids }.map { repositorio.leituras(it.id) to it.resumo })

    private val _mensagem = MutableStateFlow<String?>(null)
    val mensagem: StateFlow<String?> = _mensagem
    fun limparMensagem() { _mensagem.value = null }

    fun mudarTextos(id: Long, etiqueta: String, observacoes: String) {
        viewModelScope.launch { repositorio.mudarTextos(id, etiqueta, observacoes) }
    }
    fun excluir(id: Long) { viewModelScope.launch { repositorio.excluir(id); mapas.remove(id) } }

    private var criando = false
    fun criarExemplos() {
        if (criando) return
        criando = true
        viewModelScope.launch { try { central.criarExemplos() } finally { criando = false } }
    }

    fun exportar(id: Long, destino: Uri) {
        viewModelScope.launch {
            _mensagem.value = try {
                val trajeto = repositorio.trajeto(id) ?: throw IOException("trajeto excluído")
                val leituras: List<Leitura> = repositorio.leituras(id)
                withContext(Dispatchers.IO) {
                    val saida = getApplication<Application>().contentResolver.openOutputStream(destino, "wt") ?: throw IOException("sem saída")
                    saida.bufferedWriter().use { w ->
                        for (linha in csv(leituras, trajeto.inicioEpochMs, trajeto.simulado, ZoneId.systemDefault())) w.append(linha).append("\r\n")
                    }
                }
                "CSV salvo com ${leituras.size} leituras"
            } catch (e: IOException) {
                Log.w("Vrumeter", "Falha ao exportar", e)
                "Não foi possível salvar o CSV"
            }
        }
    }
}
