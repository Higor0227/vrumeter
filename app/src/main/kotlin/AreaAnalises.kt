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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.vrumeter.nucleo.Situacao

enum class Secao(val rotulo: String) {
    TRAJETOS("TRAJETOS"), SAUDE("SAÚDE"), RECORDES("RECORDES"), IMAGENS("IMAGENS"), MAPA("MAPA"), CVT("CVT"), RESPOSTA("RESPOSTA"), CALOR("CALOR"), COMPARAR("COMPARAR"), AJUSTES("AJUSTES"),
    DIAGNOSTICO("DIAGNÓSTICO")
}

@Composable
fun AreaAnalises(
    central: Central, modelo: AnalisesViewModel, simulada: Boolean, agoraMs: Long, secao: Secao,
    aoMudar: (Secao) -> Unit, aoExportar: (Trajeto) -> Unit, aoRever: (Trajeto) -> Unit, aoAbrirHud: () -> Unit, aoPermitir: () -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        val rolagem = rememberScrollState()
        val item = with(LocalDensity.current) { 44.dp.roundToPx() }
        // Uma seção aberta por outro caminho, como o selo, pode estar fora da parte visível.
        LaunchedEffect(secao) {
            val topo = secao.ordinal * item
            if (topo < rolagem.value) rolagem.animateScrollTo(topo)
            else if (topo + item > rolagem.value + rolagem.viewportSize) rolagem.animateScrollTo(topo + item - rolagem.viewportSize)
        }
        val foraDoCostume by modelo.saude.collectAsStateWithLifecycle()
        Column(Modifier.width(140.dp).fillMaxHeight().verticalScroll(rolagem)) {
            for (s in Secao.entries) Box(
                Modifier.fillMaxWidth().height(44.dp).background(if (s == secao) Cores.Trilho else Cores.Fundo)
                    .semantics { selected = s == secao }.clickable(role = Role.Tab) { aoMudar(s) }.padding(start = 20.dp),
                Alignment.CenterStart,
            ) {
                val avisar = s == Secao.SAUDE && foraDoCostume?.any { it.situacao == Situacao.FORA } == true
                Rotulo(if (avisar) "SAÚDE !" else s.rotulo, 18.dp, cor = if (avisar) Cores.Alerta else if (s == secao) Cores.Pressao else Cores.Texto)
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
            when (secao) {
                Secao.TRAJETOS -> {
                    val gravacao by central.gravacaoLigada.collectAsStateWithLifecycle()
                    TelaTrajetos(modelo, simulada, gravacao, aoExportar, aoRever)
                }
                Secao.SAUDE -> TelaSaude(modelo)
                Secao.RECORDES -> TelaRecordes(modelo) { modelo.escolher(it.id); aoRever(it) }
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
                    TelaAjustes(central, limites, segundoPlano, gravacao, aoAbrirHud, aoPermitir)
                }
                Secao.DIAGNOSTICO -> TelaDiagnostico(central, agoraMs, aoPermitir)
                Secao.CVT, Secao.RESPOSTA, Secao.CALOR, Secao.IMAGENS -> {
                    val trajetos by modelo.trajetos.collectAsStateWithLifecycle()
                    val analise by modelo.analise.collectAsStateWithLifecycle()
                    val a = analise
                    when {
                        trajetos?.isEmpty() == true -> Vazio("Nenhum trajeto gravado ainda.")
                        a == null -> Vazio("Calculando…")
                        secao == Secao.CVT -> TelaCvt(a)
                        secao == Secao.RESPOSTA -> TelaResposta(a)
                        secao == Secao.IMAGENS -> TelaImagens(a)
                        else -> TelaCalor(a)
                    }
                }
            }
        }
    }
}
