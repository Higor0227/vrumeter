package br.vrumeter.app

import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import br.vrumeter.nucleo.Canal
import br.vrumeter.nucleo.Comando
import br.vrumeter.nucleo.Conector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

private val Spp: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

/** Porta serial Bluetooth de um adaptador já pareado. É o único lugar que escreve para o carro. */
class ConectorBluetooth(private val contexto: Context, private val endereco: String) : Conector {
    private var inseguro = false

    override suspend fun usar(bloco: suspend (Canal) -> Unit) = try {
        val socket = abrir()
        // Fechar o socket é o que destrava uma conexão ou leitura em andamento.
        socket.use { ligar(it); conversar(it, bloco) }
    } catch (e: SecurityException) {
        throw IOException("falta a permissão de aparelhos próximos", e)
    }

    private fun abrir(): BluetoothSocket {
        val radio = contexto.getSystemService(BluetoothManager::class.java)?.adapter ?: throw IOException("este aparelho não tem Bluetooth")
        if (!radio.isEnabled) throw IOException("o Bluetooth está desligado")
        val aparelho = radio.getRemoteDevice(endereco)
        return if (inseguro) aparelho.createInsecureRfcommSocketToServiceRecord(Spp) else aparelho.createRfcommSocketToServiceRecord(Spp)
    }

    private suspend fun ligar(socket: BluetoothSocket) = coroutineScope {
        val ligacao = async(Dispatchers.IO) { runCatching { socket.connect() } }
        val erro = try {
            ligacao.await().exceptionOrNull()
        } catch (e: Throwable) {
            socket.close()
            throw e
        }
        if (erro is SecurityException) throw erro
        if (erro != null) {
            // Alguns clones só aceitam a ligação sem autenticação: alterna a cada tentativa.
            inseguro = !inseguro
            throw IOException("o adaptador não atendeu", erro)
        }
    }

    private suspend fun conversar(socket: BluetoothSocket, bloco: suspend (Canal) -> Unit) = coroutineScope {
        val chegada = Channel<String>(Channel.UNLIMITED)
        launch(Dispatchers.IO) {
            val trecho = ByteArray(256)
            try {
                while (true) {
                    val n = socket.inputStream.read(trecho)
                    if (n < 0) throw IOException("a ligação foi encerrada")
                    chegada.trySend(String(trecho, 0, n, Charsets.ISO_8859_1))
                }
            } catch (e: IOException) {
                chegada.close(IOException("a ligação Bluetooth caiu", e))
            }
        }
        try {
            bloco(object : Canal {
                override val recebido = chegada
                override suspend fun enviar(comando: Comando) = withContext(Dispatchers.IO) {
                    socket.outputStream.write("${comando.texto}\r".toByteArray(Charsets.US_ASCII))
                }
            })
        } finally {
            socket.close()
        }
    }
}
