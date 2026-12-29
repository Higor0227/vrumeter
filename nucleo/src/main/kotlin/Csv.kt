package br.vrumeter.nucleo

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val Pid.nome: String
    get() = when (this) {
        Pid.RPM -> "Giro"
        Pid.COLETOR -> "Pressão absoluta do coletor"
        Pid.PEDAL -> "Pedal do acelerador"
        Pid.BORBOLETA -> "Borboleta"
        Pid.CARGA -> "Carga"
        Pid.VELOCIDADE -> "Velocidade"
        Pid.AVANCO -> "Avanço de ignição"
        Pid.AGUA -> "Temperatura da água"
        Pid.AR_ADMISSAO -> "Temperatura do ar da admissão"
        Pid.VOLTAGEM -> "Voltagem"
        Pid.OLEO -> "Temperatura do óleo"
        Pid.ATMOSFERICA -> "Pressão atmosférica"
        Pid.CONSUMO -> "Consumo"
        Pid.MISTURA_CURTA -> "Correção curta da mistura"
        Pid.MISTURA_LONGA -> "Correção longa da mistura"
        Pid.TANQUE -> "Nível do tanque"
        Pid.AR_EXTERNO -> "Temperatura do ar externo"
        Pid.CATALISADOR -> "Temperatura do catalisador"
    }

val Pid.unidade: String
    get() = when (this) {
        Pid.RPM -> "rpm"
        Pid.COLETOR, Pid.ATMOSFERICA -> "kPa"
        Pid.PEDAL, Pid.BORBOLETA, Pid.CARGA, Pid.TANQUE, Pid.MISTURA_CURTA, Pid.MISTURA_LONGA -> "%"
        Pid.VELOCIDADE -> "km/h"
        Pid.AVANCO -> "graus"
        Pid.AGUA, Pid.AR_ADMISSAO, Pid.OLEO, Pid.AR_EXTERNO, Pid.CATALISADOR -> "°C"
        Pid.CONSUMO -> "L/h"
        Pid.VOLTAGEM -> "V"
    }

/**
 * Uma linha por leitura, no horário em que ela chegou. Usa ponto e vírgula e vírgula
 * decimal, que o Excel em português abre direto. O turbo calculado acompanha o coletor.
 */
fun csv(leituras: List<Leitura>, inicioEpochMs: Long, simulado: Boolean, fuso: ZoneId): Sequence<String> = sequence {
    val hora = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(fuso)
    fun numero(v: Double, casas: Int) = "%.${casas}f".format(java.util.Locale.ROOT, v).replace('.', ',')
    yield("\uFEFFhorario;tempo_s;pid;nome;valor;unidade;turbo_bar;origem")
    val turbos = quadros(leituras, Pid.COLETOR).iterator()
    val origem = if (simulado) "SIMULADO" else "OBD2"
    for (l in leituras) {
        val turbo = if (l.pid == Pid.COLETOR) numero(turbos.next().turbo!!, 2) else ""
        yield(
            listOf(
                hora.format(Instant.ofEpochMilli(inicioEpochMs + l.instanteMs)), numero(l.instanteMs / 1000.0, 3),
                "%02X".format(l.pid.codigo), l.pid.nome, numero(l.valor, 3), l.pid.unidade, turbo, origem,
            ).joinToString(";"),
        )
    }
}
