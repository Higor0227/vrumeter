package br.vrumeter.nucleo

enum class OrigemReferencia { MEDIDA, IGNICAO, ESTIMADA }

/** Pressão atmosférica usada como zero do manômetro, e de onde ela veio. */
data class Referencia(val kpa: Double, val origem: OrigemReferencia) {
    companion object { val PADRAO = Referencia(101.0, OrigemReferencia.ESTIMADA) }
}

fun turboBar(coletorKpa: Double, referencia: Referencia): Double = (coletorKpa - referencia.kpa) / 100.0

/**
 * Prefere o PID 33. Sem ele, usa o coletor lido com a ignição ligada e o motor
 * parado. Sem nenhum dos dois, fica no padrão estimado.
 */
fun atualizarReferencia(atual: Referencia, nova: Leitura, rpm: Leitura?): Referencia = when {
    nova.pid == Pid.ATMOSFERICA && nova.valor in 50.0..110.0 -> Referencia(nova.valor, OrigemReferencia.MEDIDA)
    nova.pid == Pid.COLETOR && atual.origem != OrigemReferencia.MEDIDA &&
        rpm != null && rpm.valor == 0.0 && !rpm.velha(nova.instanteMs) &&
        nova.valor in 50.0..110.0 -> Referencia(nova.valor, OrigemReferencia.IGNICAO)
    else -> atual
}
