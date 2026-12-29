package br.vrumeter.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

enum class Secao(val rotulo: String) {
    TRAJETOS("TRAJETOS"), MAPA("MAPA"), CVT("CVT"), RESPOSTA("RESPOSTA"), CALOR("CALOR"), COMPARAR("COMPARAR"), AJUSTES("AJUSTES"),
    DIAGNOSTICO("DIAGNÓSTICO")
}

@Composable
fun AreaAnalises(
    central: Central, modelo: AnalisesViewModel, simulada: Boolean, agoraMs: Long, secao: Secao,
    aoMudar: (Secao) -> Unit, aoExportar: (Trajeto) -> Unit, aoPermitir: () -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(140.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
            for (s in Secao.entries) Box(
                Modifier.fillMaxWidth().height(44.dp).background(if (s == secao) Cores.Trilho else Cores.Fundo)
                    .semantics { selected = s == secao }.clickable(role = Role.Tab) { aoMudar(s) }.padding(start = 20.dp),
                Alignment.CenterStart,
            ) { Rotulo(s.rotulo, 18.dp, cor = if (s == secao) Cores.Pressao else Cores.Texto) }
        }
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
            when (secao) {
                Secao.TRAJETOS -> {
                    val gravacao by central.gravacaoLigada.collectAsStateWithLifecycle()
                    TelaTrajetos(modelo, simulada, gravacao, aoExportar)
                }
                Secao.MAPA -> {
                    val mapa by modelo.mapa.collectAsStateWithLifecycle()
                    mapa?.let { (quantos, m) -> TelaMapa(quantos, m) } ?: Vazio("Somando os trajetos…")
                }
                Secao.COMPARAR -> {
                    val c by modelo.comparacao.collectAsStateWithLifecycle()
                    val opcoes by modelo.opcoes.collectAsStateWithLifecycle()
                    TelaComparar(c, opcoes, modelo::escolherLado)
                }
                Secao.AJUSTES -> {
                    val limites by central.limites.collectAsStateWithLifecycle()
                    val segundoPlano by central.segundoPlano.collectAsStateWithLifecycle()
                    val gravacao by central.gravacaoLigada.collectAsStateWithLifecycle()
                    TelaAjustes(limites, segundoPlano, gravacao, central::mudarGravacao, central::mudarLimites, aoPermitir)
                }
                Secao.DIAGNOSTICO -> TelaDiagnostico(central, agoraMs, aoPermitir)
                Secao.CVT, Secao.RESPOSTA, Secao.CALOR -> {
                    val trajetos by modelo.trajetos.collectAsStateWithLifecycle()
                    val analise by modelo.analise.collectAsStateWithLifecycle()
                    val a = analise
                    when {
                        trajetos?.isEmpty() == true -> Vazio("Nenhum trajeto gravado ainda.")
                        a == null -> Vazio("Calculando…")
                        secao == Secao.CVT -> TelaCvt(a)
                        secao == Secao.RESPOSTA -> TelaResposta(a)
                        else -> TelaCalor(a)
                    }
                }
            }
        }
    }
}
