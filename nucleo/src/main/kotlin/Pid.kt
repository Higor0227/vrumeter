package br.vrumeter.nucleo

/** Com que frequência o PID é lido, e por quanto tempo a leitura ainda conta como atual. */
enum class Prioridade(val validadeMs: Long) {
    ALTA(1_000),
    MEDIA(3_000),
    BAIXA(12_000),
    RARA(30_000),
}

/** PIDs do modo 01 que o Vrumeter conhece. Só leitura. */
enum class Pid(val codigo: Int, val bytes: Int, val prioridade: Prioridade) {
    RPM(0x0C, 2, Prioridade.ALTA),
    COLETOR(0x0B, 1, Prioridade.ALTA),
    PEDAL(0x49, 1, Prioridade.MEDIA),
    BORBOLETA(0x11, 1, Prioridade.MEDIA),
    CARGA(0x04, 1, Prioridade.MEDIA),
    VELOCIDADE(0x0D, 1, Prioridade.MEDIA),
    AVANCO(0x0E, 1, Prioridade.BAIXA),
    AGUA(0x05, 1, Prioridade.BAIXA),
    AR_ADMISSAO(0x0F, 1, Prioridade.BAIXA),
    VOLTAGEM(0x42, 2, Prioridade.BAIXA),
    OLEO(0x5C, 1, Prioridade.BAIXA),
    ATMOSFERICA(0x33, 1, Prioridade.RARA);

    /** Converte os bytes da resposta (0..255) para a unidade de exibição. */
    fun converter(a: Int, b: Int = 0): Double = when (this) {
        RPM -> (256 * a + b) / 4.0
        COLETOR, ATMOSFERICA, VELOCIDADE -> a.toDouble()
        PEDAL, BORBOLETA, CARGA -> a * 100.0 / 255.0
        AGUA, AR_ADMISSAO, OLEO -> a - 40.0
        AVANCO -> a / 2.0 - 64.0
        VOLTAGEM -> (256 * a + b) / 1000.0
    }

    /** Arredonda um valor para o mais próximo que o OBD2 conseguiria transmitir. */
    fun quantizar(valor: Double): Double {
        val passo = converter(0, 1).takeIf { bytes == 2 } ?: (converter(1) - converter(0))
        val maximo = if (bytes == 2) 65_535 else 255
        val bruto = Math.round((valor - converter(0)) / passo).toInt().coerceIn(0, maximo)
        return if (bytes == 2) converter(bruto shr 8, bruto and 0xFF) else converter(bruto)
    }
}

/** Uma leitura com o horário em que chegou, em ms de um relógio monotônico. */
data class Leitura(val pid: Pid, val valor: Double, val instanteMs: Long) {
    fun velha(agoraMs: Long): Boolean = agoraMs - instanteMs > pid.prioridade.validadeMs
}
