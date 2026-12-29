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
import br.vrumeter.nucleo.AdaptadorFalso
import br.vrumeter.nucleo.Diagnostico
import br.vrumeter.nucleo.Diario
import br.vrumeter.nucleo.FonteDeDados
import br.vrumeter.nucleo.FonteElm327
import br.vrumeter.nucleo.FonteSimulada
import br.vrumeter.nucleo.Gravador
import br.vrumeter.nucleo.Limites
import br.vrumeter.nucleo.Painel
import br.vrumeter.nucleo.Pid
import br.vrumeter.nucleo.Relogio
import br.vrumeter.nucleo.Telemetria
import br.vrumeter.nucleo.Variacao
import br.vrumeter.nucleo.trajetoDeExemplo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDateTime

class VrumeterApp : Application() {
    val central by lazy { Central(this) }
}

/** Dona da fonte, do painel e da gravação. Vive no processo, e o serviço só o mantém de pé. */
@OptIn(ExperimentalCoroutinesApi::class)
class Central(private val app: Application) {
    private val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val relogio = Relogio(SystemClock::elapsedRealtime)
    private val ajustes = Ajustes(app)
    val limites: StateFlow<Limites> = ajustes.limites
    fun mudarLimites(l: Limites) = ajustes.salvar(l)

    val precoLitro: StateFlow<Double> = ajustes.preco
    fun mudarPreco(v: Double) = ajustes.salvarPreco(v)
    /** Aparelho cuja conexão abre a leitura sozinha. */
    val gatilho: StateFlow<Origem.Adaptador?> = ajustes.gatilho
    fun mudarGatilho(g: Origem.Adaptador?) = ajustes.salvarGatilho(g)

    /** Só a parte de simulação da interface usa isto; o resto fala com [Telemetria]. */
    val simulador = FonteSimulada(relogio)
    private val diario = Diario(relogio)
    private val arquivoDiario = ArquivoDiario(app.filesDir)
    val repositorio = Repositorio(Banco.abrir(app).trajetos(), { ligacao.value.fonte.simulada }, relogio, { ajustes.preco.value })
    private val gravador = Gravador(repositorio, ligado = ajustes.gravacao)

    /** Uma fonte escolhida e a telemetria que a acompanha. Trocar de fonte cria outra, com painel vazio. */
    private class Ligacao(val origem: Origem, val fonte: FonteDeDados, val telemetria: Telemetria)

    private fun ligar(o: Origem): Ligacao {
        val fonte = when (o) {
            Origem.Simulacao -> simulador
            Origem.Teste -> FonteElm327(AdaptadorFalso(relogio, pedacos = 3, aceitos = Pid.entries.toSet(), doisModulos = true), relogio, diario, simulada = true)
            is Origem.Adaptador -> FonteElm327(ConectorBluetooth(app, o.endereco), relogio, diario)
        }
        return Ligacao(o, fonte, Telemetria(fonte, { limites.value }, gravador::receber))
    }

    private val ligacao = MutableStateFlow(ligar(ajustes.origem))
    private fun <T> daLigacao(fluxo: (Ligacao) -> StateFlow<T>): StateFlow<T> =
        ligacao.flatMapLatest { fluxo(it) }.stateIn(escopo, SharingStarted.Eagerly, fluxo(ligacao.value).value)

    val origem: StateFlow<Origem> = daLigacao { MutableStateFlow(it.origem) }
    val painel: StateFlow<Painel> = daLigacao { it.telemetria.painel }
    /** Null na simulação, que não passa por adaptador. */
    val diagnostico: StateFlow<Diagnostico?> = daLigacao { (it.fonte as? FonteElm327)?.diagnostico ?: MutableStateFlow(null) }
    val gravandoDesdeMs = gravador.inicioMs
    val gravacaoLigada = gravador.ligado
    fun mudarGravacao(ligada: Boolean) { ajustes.gravacao = ligada; gravador.ligar(ligada) }

    private val _segundoPlano = MutableStateFlow(true)
    /** Falso quando o Android não deixou o serviço iniciar: só grava com o app aberto. */
    val segundoPlano: StateFlow<Boolean> = _segundoPlano.asStateFlow()

    private val recuperacao = escopo.launch {
        repositorio.recuperar()
        // Uma vez por versão das contas: os trajetos antigos ganham o que passou a ser calculado.
        if (ajustes.contas < CONTAS) { repositorio.refazerResumos(); ajustes.contas = CONTAS }
    }
    private var trabalho: Job? = null
    private var encerramento: Job? = null
    @Volatile private var visivel = false
    /** Até quando esperar o carro responder sem ninguém olhando. */
    @Volatile private var esperaSozinhoAteMs = 0L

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

    /**
     * O aparelho escolhido conectou. Só vale com um adaptador de verdade e a gravação ligada:
     * sem isso não haveria o que fazer com a tela fechada.
     */
    @Synchronized
    fun aoConectarAparelho(endereco: String) {
        if (gatilho.value?.endereco != endereco || ligacao.value.origem !is Origem.Adaptador || !gravacaoLigada.value) return
        esperaSozinhoAteMs = relogio.agoraMs() + 5 * 60_000
        if (trabalho?.isActive != true) {
            val anterior = encerramento
            trabalho = escopo.launch { anterior?.join(); executar() }
        }
        _segundoPlano.value = ServicoTelemetria.iniciar(app)
    }

    /** Fecha o trajeto da fonte atual antes de passar para a outra, para uma nunca entrar no trajeto da outra. */
    @Synchronized
    fun mudarOrigem(nova: Origem) {
        if (nova == ligacao.value.origem) return
        ajustes.salvarOrigem(nova)
        val atual = trabalho
        val anterior = encerramento
        trabalho = escopo.launch {
            anterior?.join()
            atual?.cancelAndJoin()
            gravador.encerrar()
            ligacao.value = ligar(nova)
            executar()
        }
        _segundoPlano.value = ServicoTelemetria.iniciar(app)
    }

    val diarioVazio: Boolean get() = arquivoDiario.vazio
    fun exportarDiario(saida: OutputStream) { guardarDiario(); arquivoDiario.exportar(saida) }
    private fun guardarDiario() = try {
        arquivoDiario.acrescentar(diario.retirar())
    } catch (e: IOException) {
        // Sem espaço, por exemplo: o log é auxiliar e não pode derrubar a leitura.
        Log.w("Vrumeter", "Falha ao guardar o log", e)
    }

    private suspend fun executar() = coroutineScope {
        recuperacao.join()
        if (ligacao.value.fonte is FonteElm327) diario.anotar(
            "# Vrumeter ${app.packageManager.getPackageInfo(app.packageName, 0).versionName}, Android ${Build.VERSION.RELEASE}, " +
                "${LocalDateTime.now()}${if (ligacao.value.fonte.simulada) ", adaptador de teste" else ""}",
        )
        launch { ligacao.value.telemetria.executar() }
        var ociosoDesde = relogio.agoraMs()
        while (true) {
            delay(1_000)
            gravador.tique(relogio.agoraMs())
            withContext(Dispatchers.IO) { guardarDiario() }
            if (visivel || gravandoDesdeMs.value != null || relogio.agoraMs() < esperaSozinhoAteMs) ociosoDesde = relogio.agoraMs()
            // Fora da tela e sem trajeto não há por que gastar bateria.
            if (relogio.agoraMs() - ociosoDesde > 60_000) { encerrar(); break }
        }
    }

    /** Fecha o trajeto, para a leitura e tira o serviço do ar. */
    @Synchronized
    fun encerrar() {
        esperaSozinhoAteMs = 0
        val atual = trabalho
        trabalho = null
        app.stopService(Intent(app, ServicoTelemetria::class.java))
        encerramento = escopo.launch {
            atual?.cancelAndJoin()
            gravador.encerrar()
            withContext(Dispatchers.IO) { guardarDiario() }
        }
    }

    suspend fun criarExemplos() = withContext(Dispatchers.Default) {
        val agora = System.currentTimeMillis()
        val nota = "Trajeto de exemplo. As diferenças entre eles são inventadas."
        val exemplos = listOf(
            Triple(Combustivel.GASOLINA, "antes", Variacao()),
            Triple(Combustivel.GASOLINA, "antes", Variacao(soproMaxKpa = 98.0, ambienteC = 33.0)),
            Triple(Combustivel.GASOLINA, "depois", Variacao(soproMaxKpa = 116.0, ambienteC = 25.0, tauSoproS = 0.45)),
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

/** Subir quando [br.vrumeter.nucleo.resumir] passar a calcular algo novo. */
private const val CONTAS = 2

private class Ajustes(contexto: Context) {
    private val prefs = contexto.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    private val _limites = MutableStateFlow(ler())
    val limites: StateFlow<Limites> = _limites.asStateFlow()

    var gravacao: Boolean
        get() = prefs.getBoolean("gravacao", true)
        set(v) = prefs.edit { putBoolean("gravacao", v) }

    var contas: Int
        get() = prefs.getInt("contas", 0)
        set(v) = prefs.edit { putInt("contas", v) }

    private val _preco = MutableStateFlow(prefs.getFloat("precoLitro", 6f).toDouble())
    val preco: StateFlow<Double> = _preco.asStateFlow()
    fun salvarPreco(v: Double) { prefs.edit { putFloat("precoLitro", v.toFloat()) }; _preco.value = v }

    private val _gatilho = MutableStateFlow(
        prefs.getString("gatilho", null)?.let { Origem.Adaptador(it, prefs.getString("gatilhoNome", null) ?: "Aparelho") },
    )
    val gatilho: StateFlow<Origem.Adaptador?> = _gatilho.asStateFlow()
    fun salvarGatilho(g: Origem.Adaptador?) {
        prefs.edit { putString("gatilho", g?.endereco); putString("gatilhoNome", g?.nome) }
        _gatilho.value = g
    }

    val origem: Origem
        get() = when (val o = prefs.getString("origem", null)) {
            null -> Origem.Simulacao
            "teste" -> Origem.Teste
            else -> Origem.Adaptador(o, prefs.getString("origemNome", null) ?: "Adaptador")
        }

    fun salvarOrigem(o: Origem) = prefs.edit {
        putString("origem", when (o) { Origem.Simulacao -> null; Origem.Teste -> "teste"; is Origem.Adaptador -> o.endereco })
        putString("origemNome", (o as? Origem.Adaptador)?.nome)
    }

    private fun ler(): Limites {
        val p = Limites()
        fun v(chave: String, padrao: Double) = prefs.getFloat(chave, padrao.toFloat()).toDouble()
        return p.copy(
            aguaIdealC = v("aguaIdeal", p.aguaIdealC), aguaQuenteC = v("aguaQuente", p.aguaQuenteC),
            oleoProntoC = v("oleoPronto", p.oleoProntoC),
            arQuenteC = v("arQuente", p.arQuenteC), voltagemBaixa = v("voltagemBaixa", p.voltagemBaixa),
            voltagemAlta = v("voltagemAlta", p.voltagemAlta), giroAlerta = v("giroAlerta", p.giroAlerta),
        )
    }

    fun salvar(l: Limites) {
        prefs.edit {
            putFloat("aguaIdeal", l.aguaIdealC.toFloat()); putFloat("aguaQuente", l.aguaQuenteC.toFloat())
            putFloat("oleoPronto", l.oleoProntoC.toFloat())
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
            // A troca de fonte e a opção de gravar também mudam o aviso.
            combine(central.gravandoDesdeMs, central.origem, central.gravacaoLigada) { inicio, _, _ -> inicio }.collect { inicio ->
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
            .setContentTitle(getString(
                when {
                    gravando -> R.string.gravando
                    !(application as VrumeterApp).central.gravacaoLigada.value -> R.string.gravacao_desligada
                    else -> R.string.aguardando
                },
            ))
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
