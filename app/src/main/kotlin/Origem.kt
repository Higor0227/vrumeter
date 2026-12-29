package br.vrumeter.app

import android.bluetooth.BluetoothManager
import android.content.Context
import java.io.File
import java.io.OutputStream

/** De onde o usuário escolheu receber os dados. */
sealed interface Origem {
    val rotulo: String

    data object Simulacao : Origem { override val rotulo = "SIMULAÇÃO" }

    /** Um ELM327 de mentira, para exercitar conexão e diagnóstico sem carro. */
    data object Teste : Origem { override val rotulo = "ADAPTADOR DE TESTE" }

    data class Adaptador(val endereco: String, val nome: String) : Origem { override val rotulo get() = nome.uppercase() }
}

private val NomesComuns = Regex("OBD|ELM|V-?LINK|VGATE|CAN", RegexOption.IGNORE_CASE)

/** Aparelhos já pareados no Android, com os que parecem OBD2 na frente. Null sem permissão. */
fun pareados(contexto: Context): List<Origem.Adaptador>? = try {
    contexto.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
        .map { Origem.Adaptador(it.address, it.name ?: "Sem nome") }
        .sortedWith(compareBy({ !NomesComuns.containsMatchIn(it.nome) }, { it.nome.lowercase() }))
} catch (_: SecurityException) {
    null
}

/** Log da conversa com o adaptador, guardado só no aparelho, em dois arquivos que se revezam. */
class ArquivoDiario(private val pasta: File) {
    private val atual get() = File(pasta, "diario.txt")
    private val anterior get() = File(pasta, "diario_anterior.txt")

    @Synchronized
    fun acrescentar(linhas: List<String>) {
        if (linhas.isEmpty()) return
        if (atual.length() > LIMITE) atual.renameTo(anterior.also { it.delete() })
        atual.appendText(linhas.joinToString("\n", postfix = "\n"))
    }

    @Synchronized
    fun exportar(saida: OutputStream) {
        for (f in listOf(anterior, atual)) if (f.exists()) f.inputStream().use { it.copyTo(saida) }
    }

    val vazio: Boolean get() = !atual.exists()

    private companion object { const val LIMITE = 8_000_000L }
}
