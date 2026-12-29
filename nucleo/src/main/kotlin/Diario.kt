package br.vrumeter.nucleo

/** Registro da conversa com o adaptador, esvaziado de tempos em tempos para um arquivo. */
class Diario(private val relogio: Relogio, private val limite: Int = 20_000) {
    private val linhas = ArrayDeque<String>()

    fun anotar(texto: String) {
        val visivel = texto.replace("\r", "\\r").replace("\n", "\\n").replace("\u0000", "\\0")
        val ms = relogio.agoraMs()
        synchronized(linhas) {
            linhas += "${ms / 1000}.${"%03d".format(ms % 1000)} $visivel"
            if (linhas.size > limite) linhas.removeFirst()
        }
    }

    /** Entrega o que ainda não foi entregue. */
    fun retirar(): List<String> = synchronized(linhas) { linhas.toList().also { linhas.clear() } }
}
