package br.vrumeter.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.vrumeter.nucleo.Acesso

private enum class Secao(val rotulo: String) {
    TRAJETOS("TRAJETOS"), MAPA("MAPA"), CVT("CVT"), RESPOSTA("RESPOSTA"), CALOR("CALOR"), COMPARAR("COMPARAR"), AJUSTES("AJUSTES")
}

@Composable
fun AreaAnalises(central: Central, simulada: Boolean, aoPermitir: () -> Unit) {
    val modelo = viewModel<AnalisesViewModel>()
    var secao by rememberSaveable { mutableStateOf(Secao.TRAJETOS) }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(132.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
            for (s in Secao.entries) Box(
                Modifier.fillMaxWidth().height(48.dp).background(if (s == secao) Cores.Trilho else Cores.Fundo)
                    .semantics { selected = s == secao }.clickable(role = Role.Tab) { secao = s }.padding(start = 20.dp),
                Alignment.CenterStart,
            ) { Rotulo(s.rotulo, 18.dp, cor = if (s == secao) Cores.Pressao else Cores.Texto) }
        }
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
            when (secao) {
                Secao.TRAJETOS -> TelaTrajetos(modelo, simulada)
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
                    TelaAjustes(limites, segundoPlano, central::mudarLimites, aoPermitir)
                }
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

/** Tela no lugar das análises enquanto o carro anda ou não se sabe se anda. */
@Composable
fun Bloqueio(acesso: Acesso, aoVoltar: () -> Unit, aoConfirmar: () -> Unit, aoEstacionarSimulacao: (() -> Unit)?) {
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        val semVelocidade = acesso == Acesso.SEM_VELOCIDADE
        Rotulo(if (semVelocidade) "VELOCIDADE DESCONHECIDA" else "CARRO EM MOVIMENTO", 44.dp, cor = Cores.Texto)
        Texto(
            if (semVelocidade) "Sem saber a velocidade, o Vrumeter considera que o carro está andando."
            else "Análises e ajustes abrem com o carro parado.",
            Modifier.padding(vertical = 10.dp), 22.dp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Botao("VOLTAR", aoTocar = aoVoltar)
            if (semVelocidade) Botao("SOU PASSAGEIRO", aoTocar = aoConfirmar)
            if (aoEstacionarSimulacao != null) Botao("ESTACIONAR SIMULAÇÃO", aoTocar = aoEstacionarSimulacao)
        }
    }
}
