package br.vrumeter.app

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.IntentCompat

/**
 * Acorda o app quando o aparelho escolhido conecta. O adaptador OBD2 não serve de gatilho,
 * porque espera ser chamado; a central multimídia do carro conecta no celular sozinha.
 */
class InicioAutomatico : BroadcastReceiver() {
    override fun onReceive(contexto: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val aparelho = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        (contexto.applicationContext as VrumeterApp).central.aoConectarAparelho(aparelho.address)
    }
}
