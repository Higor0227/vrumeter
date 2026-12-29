package br.vrumeter.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.vrumeter.nucleo.Recorde
import br.vrumeter.nucleo.Saude
import br.vrumeter.nucleo.Sinal
import br.vrumeter.nucleo.Situacao
import br.vrumeter.nucleo.TRAJETOS_PARA_APRENDER
import br.vrumeter.nucleo.TipoRecorde

private class Exibicao(val nome: String, val explicacao: String, val unidade: String, val casas: Int)

private val Sinal.exibicao: Exibicao
    get() = when (this) {
        Sinal.MISTURA -> Exibicao("MISTURA", "Correção média do combustível, com o motor quente", "%", 1)
        Sinal.VOLTAGEM -> Exibicao("VOLTAGEM", "Valor típico com o motor ligado", "V", 1)
        Sinal.AGUA -> Exibicao("ÁGUA", "Temperatura típica depois de aquecer", "°C", 0)
        Sinal.OLEO -> Exibicao("ÓLEO", "Maior temperatura do trajeto", "°C", 0)
    }

@Composable
fun TelaSaude(modelo: AnalisesViewModel) {
    val saude by modelo.saude.collectAsStateWithLifecycle()
    val lista = saude ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Titulo("SAÚDE DO MOTOR", "A leitura mais recente comparada com o costume do seu carro. Não é diagnóstico nem usa limites da Peugeot.")
        for (s in lista) LinhaSaude(s)
    }
}

@Composable
private fun LinhaSaude(s: Saude) {
    val e = s.sinal.exibicao
    val (estado, cor) = when (s.situacao) {
        Situacao.SEM_LEITURA -> "SEM LEITURA" to Cores.Velho
        Situacao.APRENDENDO -> "APRENDENDO, ${s.historico.size} DE ${TRAJETOS_PARA_APRENDER + 1}" to Cores.Vacuo
        Situacao.NORMAL -> "NORMAL" to Cores.Bom
        Situacao.FORA -> "FORA DO COSTUME" to Cores.Alerta
    }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.width(300.dp)) {
            Rotulo(e.nome, 20.dp, cor = Cores.Texto)
            Texto(e.explicacao, tamanho = 15.dp)
        }
        Column(Modifier.width(110.dp)) {
            Rotulo(s.atual?.let { "${decimal(it, e.casas)} ${e.unidade}" } ?: SEM_LEITURA, 26.dp, cor = Cores.Texto)
        }
        Column(Modifier.weight(1f)) {
            Rotulo(estado, 20.dp, cor = cor)
            s.normal?.let { Rotulo("costuma ficar entre ${decimal(it.start, e.casas)} e ${decimal(it.endInclusive, e.casas)}", 15.dp) }
            if (s.historico.size > 1) Historico(s)
        }
    }
}

/** Um ponto por trajeto, com a faixa do costume atrás. */
@Composable
private fun Historico(s: Saude) = Canvas(Modifier.fillMaxWidth().height(26.dp).padding(top = 4.dp)) {
    val n = s.normal
    val menor = minOf(s.historico.min(), n?.start ?: Double.MAX_VALUE)
    val maior = maxOf(s.historico.max(), n?.endInclusive ?: -Double.MAX_VALUE).coerceAtLeast(menor + 0.1)
    val folga = 5.dp.toPx()
    fun y(v: Double) = size.height - folga - (size.height - 2 * folga) * ((v - menor) / (maior - menor)).toFloat()
    if (n != null) drawRect(Cores.Trilho, Offset(0f, y(n.endInclusive)), Size(size.width, y(n.start) - y(n.endInclusive)))
    s.historico.forEachIndexed { i, v ->
        val ultimo = i == s.historico.lastIndex
        val cor = if (!ultimo) Cores.Velho else if (s.situacao == Situacao.FORA) Cores.Alerta else Cores.Texto
        drawCircle(cor, (if (ultimo) 4.5f else 3f).dp.toPx(), Offset(folga + (size.width - 2 * folga) * i / s.historico.lastIndex, y(v)))
    }
}

@Composable
fun TelaRecordes(modelo: AnalisesViewModel, aoAbrir: (Trajeto) -> Unit) {
    val recordes by modelo.recordes.collectAsStateWithLifecycle()
    val lista = recordes ?: return
    if (lista.isEmpty()) return Vazio("Nenhum recorde ainda. Eles saem dos trajetos gravados.")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Titulo("RECORDES DO CARRO", "O melhor de todos os trajetos. Toque para rever aquele trajeto.")
        for (r in lista) Row(
            Modifier.fillMaxWidth().clickable { aoAbrir(r.dono) }.padding(vertical = 9.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
        ) {
            val (nome, valor) = r.textos()
            Rotulo(nome, 20.dp, Modifier.weight(1f))
            Rotulo(valor, 30.dp, Modifier.width(220.dp), Cores.Texto)
            Rotulo(r.dono.data, 18.dp, Modifier.width(110.dp))
        }
    }
}

private fun Recorde<Trajeto>.textos(): Pair<String, String> = when (tipo) {
    TipoRecorde.PRESSAO -> "MAIOR PRESSÃO DO TURBO" to "${bar(valor)} bar"
    TipoRecorde.RESPOSTA -> "RESPOSTA MAIS RÁPIDA" to "${decimal(valor)} ± ${decimal(duvida)} s"
    TipoRecorde.CONSUMO -> "MELHOR CONSUMO, DE 5 KM OU MAIS" to "${decimal(valor)} km/l"
    TipoRecorde.POTENCIA -> "MAIOR POTÊNCIA ESTIMADA" to "${inteiro(valor)} cv"
    TipoRecorde.DISTANCIA -> "TRAJETO MAIS LONGO" to "${decimal(valor)} km"
}
