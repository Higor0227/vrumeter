package br.vrumeter.app

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import br.vrumeter.nucleo.FonteSimulada
import br.vrumeter.nucleo.Gravador
import br.vrumeter.nucleo.Limites
import br.vrumeter.nucleo.Relogio
import br.vrumeter.nucleo.Telemetria
import br.vrumeter.nucleo.Variacao
import br.vrumeter.nucleo.trajetoDeExemplo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VrumeterApp : Application() {
    val central by lazy { Central(this) }
}

/** Dona da fonte, do painel e da gravação. Vive no processo, e o serviço só o mantém de pé. */
class Central(private val app: Application) {
    private val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val relogio = Relogio(SystemClock::elapsedRealtime)
    private val ajustes = Ajustes(app)
    val limites: StateFlow<Limites> = ajustes.limites
    fun mudarLimites(l: Limites) = ajustes.salvar(l)

    /** Só a parte de simulação da interface usa isto; o resto fala com [Telemetria]. */
    val simulador = FonteSimulada(relogio)
    val repositorio = Repositorio(Banco.abrir(app).trajetos(), simulador.simulada, relogio)
    private val gravador = Gravador(repositorio)
    private val telemetria = Telemetria(simulador, { limites.value }, gravador::receber)
    val painel = telemetria.painel
    val gravandoDesdeMs = gravador.inicioMs

    private val _segundoPlano = MutableStateFlow(true)
    /** Falso quando o Android não deixou o serviço iniciar: só grava com o app aberto. */
    val segundoPlano: StateFlow<Boolean> = _segundoPlano.asStateFlow()

    private val recuperacao = escopo.launch { repositorio.recuperar() }
    private var trabalho: Job? = null
    private var encerramento: Job? = null
    @Volatile private var visivel = false

    @Synchronized
    fun aoAbrirTela() {
        visivel = true
        if (trabalho?.isActive != true) {
            val anterior = encerramento
            trabalho = escopo.launch { anterior?.join(); executar() }
        }
        _segundoPlano.value = ServicoTelemetria.iniciar(app)
    }

    fun aoFecharTela() { visivel = false }

    private suspend fun executar() = coroutineScope {
        recuperacao.join()
        launch { telemetria.executar() }
        var ociosoDesde = relogio.agoraMs()
        while (true) {
            delay(1_000)
            gravador.tique(relogio.agoraMs())
            if (visivel || gravandoDesdeMs.value != null) ociosoDesde = relogio.agoraMs()
            // Fora da tela e sem trajeto não há por que gastar bateria.
            if (relogio.agoraMs() - ociosoDesde > 60_000) { encerrar(); break }
        }
    }

    /** Fecha o trajeto, para a leitura e tira o serviço do ar. */
    @Synchronized
    fun encerrar() {
        val atual = trabalho
        trabalho = null
        app.stopService(Intent(app, ServicoTelemetria::class.java))
        encerramento = escopo.launch {
            atual?.cancelAndJoin()
            gravador.encerrar()
        }
    }

    suspend fun criarExemplos() = withContext(Dispatchers.Default) {
        val agora = System.currentTimeMillis()
        val nota = "Trajeto de exemplo. As diferenças entre eles são inventadas."
        val exemplos = listOf(
            Triple(Combustivel.ETANOL, "antes", Variacao()),
            Triple(Combustivel.GASOLINA, "antes", Variacao(soproMaxKpa = 98.0, ambienteC = 33.0)),
            Triple(Combustivel.ETANOL, "depois", Variacao(soproMaxKpa = 116.0, ambienteC = 25.0, tauSoproS = 0.45)),
        )
        exemplos.forEachIndexed { i, (combustivel, etiqueta, variacao) ->
            val inicio = agora - (exemplos.size - i) * 3_600_000L
            repositorio.inserirExemplo(
                Trajeto(inicioEpochMs = inicio, simulado = true, combustivel = combustivel, etiqueta = etiqueta, observacoes = nota),
                trajetoDeExemplo(variacao),
            )
        }
    }
}

private class Ajustes(contexto: Context) {
    private val prefs = contexto.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    private val _limites = MutableStateFlow(ler())
    val limites: StateFlow<Limites> = _limites.asStateFlow()

    private fun ler(): Limites {
        val p = Limites()
        fun v(chave: String, padrao: Double) = prefs.getFloat(chave, padrao.toFloat()).toDouble()
        return p.copy(
            aguaIdealC = v("aguaIdeal", p.aguaIdealC), aguaQuenteC = v("aguaQuente", p.aguaQuenteC),
            arQuenteC = v("arQuente", p.arQuenteC), voltagemBaixa = v("voltagemBaixa", p.voltagemBaixa),
            voltagemAlta = v("voltagemAlta", p.voltagemAlta), giroAlerta = v("giroAlerta", p.giroAlerta),
        )
    }

    fun salvar(l: Limites) {
        prefs.edit {
            putFloat("aguaIdeal", l.aguaIdealC.toFloat()); putFloat("aguaQuente", l.aguaQuenteC.toFloat())
            putFloat("arQuente", l.arQuenteC.toFloat()); putFloat("voltagemBaixa", l.voltagemBaixa.toFloat())
            putFloat("voltagemAlta", l.voltagemAlta.toFloat()); putFloat("giroAlerta", l.giroAlerta.toFloat())
        }
        _limites.value = l
    }
}

/** Mantém o processo vivo com a tela apagada ou em outro app, com notificação. */
class ServicoTelemetria : Service() {
    private val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observador: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val central = (application as VrumeterApp).central
        if (intent?.action == ENCERRAR) {
            central.encerrar()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(this, AVISO, aviso(false), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: RuntimeException) {
            // Permissão retirada entre a checagem e o início: segue gravando só com o app aberto.
            Log.w("Vrumeter", "Serviço em segundo plano recusado", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (observador == null) observador = escopo.launch {
            central.gravandoDesdeMs.collect { inicio ->
                getSystemService(NotificationManager::class.java).notify(AVISO, aviso(inicio != null, inicio))
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { observador?.cancel() }

    private fun aviso(gravando: Boolean, inicioMs: Long? = null): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, getString(R.string.canal_gravacao), NotificationManager.IMPORTANCE_LOW),
        )
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val encerrar = PendingIntent.getService(
            this, 1, Intent(this, ServicoTelemetria::class.java).setAction(ENCERRAR), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_v_mono)
            .setContentTitle(getString(if (gravando) R.string.gravando else R.string.aguardando))
            .setContentText(if ((application as VrumeterApp).central.painel.value.simulada) getString(R.string.dados_simulados) else null)
            .setContentIntent(abrir)
            .setOngoing(true)
            .setSilent(true)
            .setUsesChronometer(gravando)
            .setShowWhen(gravando)
            .setWhen(inicioMs?.let { System.currentTimeMillis() - (SystemClock.elapsedRealtime() - it) } ?: 0)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.encerrar), encerrar)
            .build()
    }

    companion object {
        private const val CANAL = "gravacao"
        private const val AVISO = 1
        private const val ENCERRAR = "br.vrumeter.app.ENCERRAR"

        /** Permissões a pedir conforme a versão do Android. */
        val permissoes: List<String> = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }

        /** O tipo connectedDevice exige a permissão de Bluetooth já concedida. */
        fun iniciar(contexto: Context): Boolean {
            val liberado = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(contexto, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            if (!liberado) return false
            return try {
                ContextCompat.startForegroundService(contexto, Intent(contexto, ServicoTelemetria::class.java))
                true
            } catch (e: IllegalStateException) {
                Log.w("Vrumeter", "Serviço em segundo plano recusado", e)
                false
            }
        }
    }
}
