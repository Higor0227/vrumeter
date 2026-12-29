package br.vrumeter.nucleo

import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

enum class Etapa(val rotulo: String) {
    PARADO("PARADO"),
    CONECTANDO("CONECTANDO"),
    PREPARANDO("PREPARANDO"),
    PROCURANDO_CARRO("BUSCANDO CARRO"),
    LENDO("LENDO"),
    ESPERANDO("SEM CONEXÃO"),
}

class ContagemPid(val respostas: Int, val falhas: Int, val porSegundo: Double)

/** O que a tela de diagnóstico mostra sobre a ligação atual. */
data class Diagnostico(
    val etapa: Etapa = Etapa.PARADO,
    val motivo: String? = null,
    /** Quando será a próxima tentativa, se estiver esperando. */
    val retomaEmMs: Long? = null,
    /** Como o adaptador se apresentou ao reiniciar. */
    val adaptador: String? = null,
    /** Ajustes que o adaptador não aceitou. A leitura segue sem eles. */
    val recusados: List<Comando> = emptyList(),
    val aceitos: Set<Pid>? = null,
    val porPid: Map<Pid, ContagemPid> = emptyMap(),
    val leiturasPorSegundo: Double = 0.0,
    val falhas: Map<Falha, Int> = emptyMap(),
)

/** Lê o carro por um ELM327, um comando por vez, e reconecta sozinha. */
class FonteElm327(
    private val conector: Conector,
    private val relogio: Relogio,
    private val diario: Diario = Diario(relogio),
    override val simulada: Boolean = false,
) : FonteDeDados {
    private val _pidsAceitos = MutableStateFlow<Set<Pid>?>(null)
    override val pidsAceitos: StateFlow<Set<Pid>?> = _pidsAceitos.asStateFlow()

    private val _diagnostico = MutableStateFlow(Diagnostico())
    val diagnostico: StateFlow<Diagnostico> = _diagnostico.asStateFlow()

    override val leituras: Flow<Leitura> = channelFlow {
        var quedas = 0
        var motivo: String? = null
        try {
            while (true) {
                // Mantém à vista por que a tentativa anterior falhou.
                etapa(Etapa.CONECTANDO, motivo)
                motivo = try {
                    conector.usar { canal -> Sessao(canal) { quedas = 0; send(it) }.executar() }
                    "a ligação terminou"
                } catch (e: IOException) {
                    e.message ?: "falha na ligação"
                }
                val espera = ESPERAS_MS[quedas.coerceAtMost(ESPERAS_MS.lastIndex)]
                quedas++
                diario.anotar("# ligação perdida: $motivo; nova tentativa em ${espera / 1000} s")
                etapa(Etapa.ESPERANDO, motivo, relogio.agoraMs() + espera)
                delay(espera)
            }
        } finally {
            etapa(Etapa.PARADO)
        }
    }

    private fun etapa(e: Etapa, motivo: String? = null, retomaEmMs: Long? = null) = _diagnostico.update {
        // Fora da leitura não há ritmo nenhum: o número antigo pareceria atual.
        it.copy(etapa = e, motivo = motivo, retomaEmMs = retomaEmMs, leiturasPorSegundo = 0.0)
    }

    private fun aceitar(pids: Set<Pid>) {
        _pidsAceitos.value = pids
        _diagnostico.update { it.copy(aceitos = pids) }
    }

    private inner class Sessao(private val canal: Canal, private val aoLer: suspend (Leitura) -> Unit) {
        private val respostas = mutableMapOf<Pid, Int>()
        private val falhasPid = mutableMapOf<Pid, Int>()
        private val recentes = ArrayDeque<Pair<Long, Pid>>()
        private var inicioLeituraMs = 0L

        suspend fun executar() {
            preparar()
            while (true) {
                val aceitos = descobrir()
                aceitar(aceitos)
                ler(aceitos)
                diario.anotar("# o carro parou de responder")
            }
        }

        private suspend fun preparar() {
            etapa(Etapa.PREPARANDO)
            // O que tiver sobrado de uma ligação anterior não pode virar resposta.
            sincronizar()
            val inicio = perguntar(Comando.REINICIAR, 5_000)
            if (inicio.falha == Falha.SEM_RESPOSTA) throw IOException("o adaptador não respondeu")
            val recusados = Comando.configuracao.filter { perguntar(it, 2_000).falha != null }
            _diagnostico.update {
                it.copy(adaptador = inicio.linhas.lastOrNull(), recusados = recusados, porPid = emptyMap(), falhas = emptyMap())
            }
        }

        /** Insiste até o carro responder: com a ignição desligada o adaptador está vivo, e o carro não. */
        private suspend fun descobrir(): Set<Pid> {
            etapa(Etapa.PROCURANDO_CARRO)
            var espera = 2_000L
            var mudo = 0
            var primeiro: Set<Int>?
            while (true) {
                // A primeira pergunta faz o adaptador procurar o protocolo, o que pode levar vários segundos.
                val r = perguntar(Comando.SUPORTE_00, 15_000)
                primeiro = r.suporte(0x00)
                if (primeiro != null) break
                mudo = if (r.falha == Falha.SEM_RESPOSTA) mudo + 1 else 0
                if (mudo >= 3) throw IOException("o adaptador parou de responder")
                etapa(Etapa.PROCURANDO_CARRO, (r.falha ?: Falha.ILEGIVEL).rotulo)
                delay(espera)
                espera = (espera * 2).coerceAtMost(10_000)
            }
            val codigos = primeiro.orEmpty().toMutableSet()
            val duvida = mutableSetOf<Pid>()
            for ((comando, base) in listOf(Comando.SUPORTE_20 to 0x20, Comando.SUPORTE_40 to 0x40)) {
                if (base !in codigos) break
                var bloco: Set<Int>? = null
                repeat(3) { if (bloco == null) bloco = perguntar(comando, 3_000).suporte(base) }
                bloco?.let { codigos += it }
                // Sem a lista, tenta ler; os que nunca responderem saem durante a leitura.
                if (bloco == null) { duvida += Pid.entries.filter { it.codigo > base }; break }
            }
            return Pid.entries.filterTo(mutableSetOf()) { it.codigo in codigos } + duvida
        }

        /** Volta quando o carro para de responder. Lança IOException se quem sumiu foi o adaptador. */
        private suspend fun ler(iniciais: Set<Pid>) {
            var aceitos = iniciais
            var escalonador = Escalonador(aceitos)
            if (escalonador.proximo(relogio.agoraMs()) == null) {
                etapa(Etapa.PROCURANDO_CARRO, "o carro não informa nenhum dado que o Vrumeter usa")
                return delay(10_000)
            }
            escalonador = Escalonador(aceitos)
            etapa(Etapa.LENDO)
            inicioLeituraMs = relogio.agoraMs()
            recentes.clear()
            val responderam = mutableSetOf<Pid>()
            val semDados = mutableMapOf<Pid, Int>()
            var seguidas = 0
            var mudo = 0
            while (true) {
                val pid = escalonador.proximo(relogio.agoraMs()) ?: return
                val r = perguntar(Comando.de(pid), 2_000)
                val valor = r.valor(pid)
                contar(pid, valor != null)
                if (valor != null) {
                    seguidas = 0
                    mudo = 0
                    responderam += pid
                    aoLer(Leitura(pid, valor, relogio.agoraMs()))
                    continue
                }
                mudo = if (r.falha == Falha.SEM_RESPOSTA) mudo + 1 else 0
                if (mudo >= 3) throw IOException("o adaptador parou de responder")
                if (r.falha == Falha.SEM_CARRO || ++seguidas >= 8) return
                if (r.falha != Falha.SEM_DADOS && r.falha != Falha.RECUSADO) continue
                // Anunciado mas nunca respondido, enquanto outros respondem: na prática o carro não informa.
                if (pid in responderam || responderam.isEmpty()) continue
                semDados.merge(pid, 1, Int::plus)
                if (semDados.getValue(pid) >= 5) {
                    diario.anotar("# $pid nunca respondeu e saiu da leitura")
                    aceitos = aceitos - pid
                    aceitar(aceitos)
                    escalonador = Escalonador(aceitos)
                }
            }
        }

        private fun contar(pid: Pid, respondeu: Boolean) {
            val agora = relogio.agoraMs()
            if (respondeu) recentes += agora to pid
            while (recentes.isNotEmpty() && agora - recentes.first().first > JANELA_MS) recentes.removeFirst()
            (if (respondeu) respostas else falhasPid).merge(pid, 1, Int::plus)
            val segundos = (agora - inicioLeituraMs).coerceIn(1_000, JANELA_MS) / 1000.0
            val vezes = recentes.groupingBy { it.second }.eachCount()
            _diagnostico.update { d ->
                d.copy(
                    porPid = (respostas.keys + falhasPid.keys).associateWith {
                        ContagemPid(respostas[it] ?: 0, falhasPid[it] ?: 0, (vezes[it] ?: 0) / segundos)
                    },
                    leiturasPorSegundo = recentes.size / segundos,
                )
            }
        }

        /** Envia um comando e lê até o sinal ">", que é quando o ELM327 aceita o próximo. */
        private suspend fun perguntar(comando: Comando, esperaMs: Long): RespostaElm {
            while (canal.recebido.tryReceive().isSuccess) { /* sobra antiga */ }
            val inicio = relogio.agoraMs()
            canal.enviar(comando)
            val bruto = StringBuilder()
            val completa = withTimeoutOrNull(esperaMs) { while ('>' !in bruto) bruto.append(receber()); true } == true
            diario.anotar("${comando.texto} | $bruto | ${relogio.agoraMs() - inicio} ms${if (completa) "" else " | incompleta"}")
            if (!completa) {
                sincronizar()
                return RespostaElm(emptyList(), Falha.SEM_RESPOSTA).also(::anotarFalha)
            }
            val r = RespostaElm.interpretar(bruto.toString(), comando)
            if (!comando.texto.startsWith("01") || r.responde(comando)) return r
            // Chegou outra coisa, como a resposta atrasada da pergunta anterior: descarta tudo e segue alinhado.
            val falha = r.falha ?: Falha.ILEGIVEL.also { sincronizar() }
            return RespostaElm(r.linhas, falha).also(::anotarFalha)
        }

        private fun anotarFalha(r: RespostaElm) {
            val falha = r.falha ?: return
            _diagnostico.update { it.copy(falhas = it.falhas + (falha to (it.falhas[falha] ?: 0) + 1)) }
        }

        /** Joga fora o que chegar até haver silêncio. */
        private suspend fun sincronizar() {
            withTimeoutOrNull(3_000) { while (withTimeoutOrNull(300) { receber() } != null) { /* descarta */ } }
        }

        private suspend fun receber(): String = try {
            canal.recebido.receive()
        } catch (e: ClosedReceiveChannelException) {
            throw IOException("a ligação foi fechada", e)
        }
    }

    companion object {
        val ESPERAS_MS = listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L)
        private const val JANELA_MS = 10_000L
    }
}
