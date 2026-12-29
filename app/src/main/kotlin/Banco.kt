package br.vrumeter.app

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import br.vrumeter.nucleo.Armazem
import br.vrumeter.nucleo.Leitura
import br.vrumeter.nucleo.Momento
import br.vrumeter.nucleo.Pid
import br.vrumeter.nucleo.Ponto
import br.vrumeter.nucleo.Relogio
import br.vrumeter.nucleo.Resumo
import br.vrumeter.nucleo.resumir
import br.vrumeter.nucleo.semCargaFalsa
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

enum class Combustivel(val rotulo: String) { ETANOL("ETANOL"), GASOLINA("GASOLINA"), MISTURA("MISTURA") }

@Entity(tableName = "trajeto")
data class Trajeto(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val inicioEpochMs: Long,
    /** Nulo enquanto grava, ou se o app morreu antes de fechar. */
    val duracaoMs: Long? = null,
    val simulado: Boolean,
    /** O app morreu durante a gravação e o trajeto foi fechado na abertura seguinte. */
    val interrompido: Boolean = false,
    val combustivel: Combustivel? = null,
    val etiqueta: String = "",
    val observacoes: String = "",
    val picoTurbo: Double? = null,
    val picoTurboMs: Long? = null,
    val giroMax: Double? = null,
    val giroMaxMs: Long? = null,
    val cargaAltaMs: Long? = null,
    val forteMs: Long? = null,
    val forteRpm: Double? = null,
    val forteTurbo: Double? = null,
    val forteKmh: Double? = null,
    val zeroEstimado: Boolean = false,
) {
    val resumo: Resumo
        get() = Resumo(
            duracaoMs = duracaoMs ?: 0,
            picoTurbo = picoTurbo?.let { Ponto(picoTurboMs ?: 0, it) },
            giroMax = giroMax?.let { Ponto(giroMaxMs ?: 0, it) },
            cargaAltaMs = cargaAltaMs,
            maisForte = forteMs?.let { Momento(it, forteRpm ?: 0.0, forteTurbo ?: 0.0, forteKmh) },
            zeroEstimado = zeroEstimado,
        )

    fun com(r: Resumo) = copy(
        duracaoMs = r.duracaoMs, picoTurbo = r.picoTurbo?.valor, picoTurboMs = r.picoTurbo?.instanteMs,
        giroMax = r.giroMax?.valor, giroMaxMs = r.giroMax?.instanteMs, cargaAltaMs = r.cargaAltaMs,
        forteMs = r.maisForte?.instanteMs, forteRpm = r.maisForte?.rpm, forteTurbo = r.maisForte?.turbo,
        forteKmh = r.maisForte?.kmh, zeroEstimado = r.zeroEstimado,
    )
}

@Entity(
    tableName = "amostra",
    indices = [Index("trajetoId")],
    foreignKeys = [ForeignKey(Trajeto::class, ["id"], ["trajetoId"], onDelete = ForeignKey.CASCADE)],
)
data class Amostra(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trajetoId: Long,
    val instanteMs: Long,
    /** Código do PID, estável mesmo se a ordem do enum mudar. */
    val pid: Int,
    val valor: Double,
)

@Dao
interface TrajetoDao {
    @Query("SELECT * FROM trajeto WHERE duracaoMs IS NOT NULL ORDER BY inicioEpochMs DESC, id DESC")
    fun fechados(): Flow<List<Trajeto>>

    @Query("SELECT * FROM trajeto WHERE duracaoMs IS NULL")
    suspend fun abertos(): List<Trajeto>

    @Query("SELECT * FROM trajeto WHERE id = :id")
    suspend fun trajeto(id: Long): Trajeto?

    @Insert suspend fun inserir(trajeto: Trajeto): Long

    @Query(
        "UPDATE trajeto SET duracaoMs = :duracaoMs, interrompido = :interrompido, picoTurbo = :pico, picoTurboMs = :picoMs, " +
            "giroMax = :giro, giroMaxMs = :giroMs, cargaAltaMs = :cargaAltaMs, forteMs = :forteMs, forteRpm = :forteRpm, " +
            "forteTurbo = :forteTurbo, forteKmh = :forteKmh, zeroEstimado = :zeroEstimado WHERE id = :id",
    )
    suspend fun gravarResumo(
        id: Long, duracaoMs: Long, interrompido: Boolean, pico: Double?, picoMs: Long?, giro: Double?, giroMs: Long?,
        cargaAltaMs: Long?, forteMs: Long?, forteRpm: Double?, forteTurbo: Double?, forteKmh: Double?, zeroEstimado: Boolean,
    )

    @Query("UPDATE trajeto SET combustivel = :combustivel WHERE id = :id")
    suspend fun mudarCombustivel(id: Long, combustivel: Combustivel?)

    @Query("UPDATE trajeto SET etiqueta = :etiqueta, observacoes = :observacoes WHERE id = :id")
    suspend fun mudarTextos(id: Long, etiqueta: String, observacoes: String)

    @Query("DELETE FROM trajeto WHERE id = :id")
    suspend fun excluir(id: Long)

    @Insert suspend fun inserir(amostras: List<Amostra>)

    @Query("SELECT * FROM amostra WHERE trajetoId = :trajeto ORDER BY instanteMs, id")
    suspend fun amostras(trajeto: Long): List<Amostra>

    @Query("DELETE FROM amostra WHERE trajetoId = :trajeto AND instanteMs > :depoisDeMs")
    suspend fun cortar(trajeto: Long, depoisDeMs: Long)

    @Transaction
    suspend fun inserirCompleto(trajeto: Trajeto, amostras: List<Leitura>) {
        val id = inserir(trajeto)
        inserir(amostras.map { it.amostra(id) })
    }
}

fun Leitura.amostra(trajeto: Long) = Amostra(trajetoId = trajeto, instanteMs = instanteMs, pid = pid.codigo, valor = valor)

@Database(entities = [Trajeto::class, Amostra::class], version = 1)
abstract class Banco : RoomDatabase() {
    abstract fun trajetos(): TrajetoDao

    companion object {
        fun abrir(contexto: Context) = Room.databaseBuilder(contexto, Banco::class.java, "vrumeter.db").build()
    }
}

private val PidPorCodigo = Pid.entries.associateBy { it.codigo }

class Repositorio(private val dao: TrajetoDao, private val simulada: () -> Boolean, private val relogio: Relogio) : Armazem {
    val fechados: Flow<List<Trajeto>> = dao.fechados()

    override suspend fun abrir(inicioMs: Long): Long {
        val inicioEpoch = System.currentTimeMillis() - (relogio.agoraMs() - inicioMs)
        return dao.inserir(Trajeto(inicioEpochMs = inicioEpoch, simulado = simulada()))
    }

    override suspend fun gravar(trajeto: Long, leituras: List<Leitura>) = dao.inserir(leituras.map { it.amostra(trajeto) })

    override suspend fun fechar(trajeto: Long, fimRelativoMs: Long) = fechar(trajeto, fimRelativoMs, interrompido = false)

    private suspend fun fechar(id: Long, fimMs: Long, interrompido: Boolean) {
        // Tira a espera com o motor parado, deixando uma folga para o fim aparecer nos gráficos.
        dao.cortar(id, fimMs + 2_000)
        val leituras = leituras(id)
        val r = withContext(Dispatchers.Default) { resumir(leituras, fimMs) }
        dao.gravarResumo(
            id, r.duracaoMs, interrompido, r.picoTurbo?.valor, r.picoTurbo?.instanteMs, r.giroMax?.valor, r.giroMax?.instanteMs,
            r.cargaAltaMs, r.maisForte?.instanteMs, r.maisForte?.rpm, r.maisForte?.turbo, r.maisForte?.kmh, r.zeroEstimado,
        )
    }

    /** Fecha o que ficou aberto quando o app morreu, com tudo que já estava gravado. */
    suspend fun recuperar() {
        for (t in dao.abertos()) {
            val fim = leituras(t.id).lastOrNull { it.pid == Pid.RPM && it.valor > 0 }?.instanteMs
            if (fim == null) dao.excluir(t.id) else fechar(t.id, fim, interrompido = true)
        }
    }

    suspend fun trajeto(id: Long): Trajeto? = dao.trajeto(id)

    suspend fun leituras(id: Long): List<Leitura> =
        semCargaFalsa(dao.amostras(id).mapNotNull { a -> PidPorCodigo[a.pid]?.let { Leitura(it, a.valor, a.instanteMs) } })

    /** Recalcula os resumos do carro. As leituras guardadas não mudam. */
    suspend fun refazerResumos() {
        for (t in dao.fechados().first()) if (!t.simulado) t.duracaoMs?.let { fechar(t.id, it, t.interrompido) }
    }

    suspend fun mudarCombustivel(id: Long, c: Combustivel?) = dao.mudarCombustivel(id, c)
    suspend fun mudarTextos(id: Long, etiqueta: String, observacoes: String) = dao.mudarTextos(id, etiqueta.trim(), observacoes.trim())
    suspend fun excluir(id: Long) = dao.excluir(id)

    suspend fun inserirExemplo(trajeto: Trajeto, leituras: List<Leitura>) {
        val r = withContext(Dispatchers.Default) { resumir(leituras, leituras.last { it.pid == Pid.RPM && it.valor > 0 }.instanteMs) }
        dao.inserirCompleto(trajeto.com(r), leituras)
    }
}
