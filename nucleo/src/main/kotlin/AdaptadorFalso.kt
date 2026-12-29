package br.vrumeter.nucleo

import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** Desvio do comportamento normal do adaptador falso para um comando. */
sealed interface Reacao {
    /** Troca o corpo da resposta, ainda terminando com ">". */
    class Texto(val corpo: String, val atrasoMs: Long? = null) : Reacao
    /** Emudece e entrega esta resposta depois, já fora de hora. */
    class ForaDeHora(val corpo: String, val atrasoMs: Long) : Reacao
    data object Silencio : Reacao
    data object Queda : Reacao
}

/**
 * ELM327 de mentira ligado ao motor simulado. Imita o que atrapalha no de verdade: eco,
 * espaços, quebras de linha, busca de protocolo, resposta em pedaços e "STOPPED" quando
 * recebe um comando antes de terminar o anterior.
 */
class AdaptadorFalso(
    private val relogio: Relogio,
    private val atrasoMs: Long = 55,
    private val pedacos: Int = 1,
    private val aceitos: Set<Pid> = Pid.entries.toSet() - Pid.OLEO,
    /** Como no 208: outro módulo também responde a alguns PIDs, em ordem alternada e sempre com carga zero. */
    private val doisModulos: Boolean = false,
    /** Recebe o comando e quantas vezes ele já veio, contando esta. Null mantém o normal. */
    private val desvio: (String, Int) -> Reacao? = { _, _ -> null },
) : Conector {
    /** Tudo o que chegou pelo fio, na ordem. */
    val recebidos = mutableListOf<String>()
    var ligacoes = 0
        private set
    var motor = MotorSimulado()
        private set
    private var inicioMs: Long? = null
    private var protocoloAchado = false

    override suspend fun usar(bloco: suspend (Canal) -> Unit) = coroutineScope {
        ligacoes++
        val saida = Channel<String>(Channel.UNLIMITED)
        var eco = true
        var espacos = true
        var quebra = true
        var respondendo: Job? = null
        val ocupado = AtomicBoolean(false)
        val canal = object : Canal {
            override val recebido = saida
            override suspend fun enviar(comando: Comando) {
                val texto = comando.texto
                recebidos += texto
                val fim = { if (quebra) "\r\n" else "\r" }
                if (ocupado.getAndSet(false)) {
                    respondendo?.cancel()
                    saida.trySend("STOPPED${fim()}${fim()}>")
                    return
                }
                val reacao = desvio(texto, recebidos.count { it == texto })
                val comEco = if (eco) "$texto\r" else ""
                var espera = atrasoMs
                val corpo = when (reacao) {
                    Reacao.Silencio -> return
                    is Reacao.ForaDeHora -> { launch { delay(reacao.atrasoMs); saida.send("${reacao.corpo}${fim()}${fim()}>") }; return }
                    Reacao.Queda -> { saida.close(IOException("ligação caiu")); return }
                    is Reacao.Texto -> { espera = reacao.atrasoMs ?: espera; reacao.corpo }
                    null -> when (texto) {
                        "ATZ" -> { eco = true; espacos = true; quebra = true; espera += 700; "\r\rELM327 v1.5" }
                        "ATE0" -> { eco = false; "OK" }
                        "ATS0" -> { espacos = false; "OK" }
                        "ATL0" -> { quebra = false; "OK" }
                        "ATH0" -> "OK"
                        "ATSP0" -> { protocoloAchado = false; "OK" }
                        else -> dados(texto, espacos).let {
                            if (protocoloAchado) it else { protocoloAchado = true; espera += 1_800; "SEARCHING...${fim()}$it" }
                        }
                    }
                }
                val tudo = "$comEco$corpo${fim()}${fim()}>"
                ocupado.set(true)
                respondendo = launch {
                    delay(espera)
                    val partes = tudo.chunked((tudo.length + pedacos - 1) / pedacos)
                    partes.forEachIndexed { i, parte ->
                        if (i > 0) delay(8)
                        // Livre assim que o ">" sai: o próximo comando pode vir logo em seguida.
                        if (i == partes.lastIndex) ocupado.set(false)
                        saida.send(parte)
                    }
                }
            }
        }
        try { bloco(canal) } finally { coroutineContext.cancelChildren() }
    }

    private fun dados(texto: String, espacos: Boolean): String {
        val codigo = texto.drop(2).toInt(16)
        val bytes = if (codigo % 0x20 == 0) suporte(codigo) else {
            val pid = aceitos.firstOrNull { it.codigo == codigo } ?: return "NO DATA"
            codificar(pid, valorAgora(pid))
        }
        fun linha(b: List<Int>) = (listOf(0x41, codigo) + b).joinToString(if (espacos) " " else "") { "%02X".format(it) }
        if (!doisModulos || codigo !in setOf(0x04, 0x05, 0x0C, 0x0D, 0x42)) return linha(bytes)
        val linhas = listOf(linha(bytes), linha(if (codigo == 0x04) listOf(0) else bytes))
        return (if (recebidos.count { it == texto } % 2 == 0) linhas else linhas.reversed()).joinToString("\r")
    }

    private fun suporte(base: Int): List<Int> {
        val codigos = aceitos.map { it.codigo } + listOf(0x20, 0x40)
        return (0 until 4).map { b -> (0 until 8).sumOf { i -> if (base + 1 + b * 8 + i in codigos) 0x80 shr i else 0 } }
    }

    private fun valorAgora(pid: Pid): Double {
        val agora = relogio.agoraMs()
        val inicio = inicioMs ?: agora.also { inicioMs = it }
        if ((agora - inicio) / 1000.0 >= motor.duracaoS) { motor = MotorSimulado(); inicioMs = agora }
        motor.avancarAte((agora - (inicioMs ?: agora)) / 1000.0)
        return motor.valor(pid)
    }

    private fun codificar(pid: Pid, valor: Double): List<Int> {
        val passo = if (pid.bytes == 2) pid.converter(0, 1) else pid.converter(1) - pid.converter(0)
        val bruto = Math.round((valor - pid.converter(0)) / passo).toInt()
        return if (pid.bytes == 2) listOf(bruto shr 8 and 0xFF, bruto and 0xFF) else listOf(bruto and 0xFF)
    }
}
