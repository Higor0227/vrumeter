package br.vrumeter.nucleo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Tempo sem giro que encerra um trajeto. */
const val ESPERA_FIM_MS = 120_000L

/** Onde os trajetos ficam. Os horários das leituras são relativos ao começo do trajeto. */
interface Armazem {
    suspend fun abrir(inicioMs: Long): Long
    suspend fun gravar(trajeto: Long, leituras: List<Leitura>)
    suspend fun fechar(trajeto: Long, fimRelativoMs: Long)
}

/**
 * Abre o trajeto quando o motor gira e fecha após [ESPERA_FIM_MS] sem giro.
 * Grava em lotes curtos: se o app morrer, perde no máximo o último lote.
 */
class Gravador(private val armazem: Armazem, private val loteMs: Long = 1_000, ligado: Boolean = true) {
    private class Aberto(val id: Long, val inicioMs: Long, var ultimoGiroMs: Long)

    private val _inicioMs = MutableStateFlow<Long?>(null)
    /** Começo do trajeto em gravação, ou null. */
    val inicioMs: StateFlow<Long?> = _inicioMs.asStateFlow()

    private val _ligado = MutableStateFlow(ligado)
    /** Escolha do usuário. Desligado, nada é guardado e o painel segue ao vivo. */
    val ligado: StateFlow<Boolean> = _ligado.asStateFlow()

    /** Desligar fecha o trajeto na próxima leitura ou tique. Religar com o motor girando abre outro. */
    fun ligar(v: Boolean) { _ligado.value = v }

    private val trava = Mutex()
    private var aberto: Aberto? = null
    private val antes = ArrayDeque<Leitura>()
    private val pendentes = mutableListOf<Leitura>()

    suspend fun receber(leitura: Leitura) = trava.withLock {
        if (!ligado.value) return@withLock parar()
        fecharSeParado(leitura.instanteMs)
        val girando = leitura.pid == Pid.RPM && leitura.valor > 0
        val atual = aberto
        if (atual == null) {
            // Guarda o que veio pouco antes da partida: a pressão com o motor parado serve de referência.
            antes += leitura
            while (leitura.instanteMs - antes.first().instanteMs > ANTES_MS) antes.removeFirst()
            if (girando) abrir(leitura.instanteMs)
        } else {
            if (girando) atual.ultimoGiroMs = leitura.instanteMs
            pendentes += leitura
            if (leitura.instanteMs - pendentes.first().instanteMs >= loteMs) descarregar()
        }
    }

    /** Chamar periodicamente: fecha o trajeto mesmo que a fonte tenha parado de responder. */
    suspend fun tique(agoraMs: Long) = trava.withLock {
        if (!ligado.value) return@withLock parar()
        fecharSeParado(agoraMs)
        descarregar()
    }

    /** Fecha e esquece o que veio antes, que pode ser de outra fonte. */
    suspend fun encerrar() = trava.withLock { parar() }

    private suspend fun parar() { fechar(); antes.clear() }

    private suspend fun abrir(agoraMs: Long) {
        val inicio = antes.first().instanteMs
        aberto = Aberto(armazem.abrir(inicio), inicio, agoraMs)
        pendentes += antes
        antes.clear()
        _inicioMs.value = inicio
    }

    private suspend fun fecharSeParado(agoraMs: Long) {
        aberto?.let { if (agoraMs - it.ultimoGiroMs >= ESPERA_FIM_MS) fechar() }
    }

    private suspend fun descarregar() {
        val a = aberto ?: return
        if (pendentes.isEmpty()) return
        armazem.gravar(a.id, pendentes.map { it.copy(instanteMs = it.instanteMs - a.inicioMs) })
        pendentes.clear()
    }

    private suspend fun fechar() {
        val a = aberto ?: return
        descarregar()
        armazem.fechar(a.id, a.ultimoGiroMs - a.inicioMs)
        aberto = null
        _inicioMs.value = null
    }

    private companion object { const val ANTES_MS = 10_000L }
}
