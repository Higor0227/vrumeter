package br.vrumeter.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.vrumeter.nucleo.Limites

@Composable
fun TelaAjustes(
    central: Central, limites: Limites, segundoPlano: Boolean, gravacao: Boolean, aoAbrirHud: () -> Unit, aoPermitir: () -> Unit,
) {
    val preco by central.precoLitro.collectAsStateWithLifecycle()
    val gatilho by central.gatilho.collectAsStateWithLifecycle()
    val aoMudar = central::mudarLimites
    var escolhendo by rememberSaveable { mutableStateOf(false) }
    if (escolhendo) return EscolhaDoGatilho(gatilho, aoPermitir, { escolhendo = false }) { central.mudarGatilho(it); escolhendo = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Texto("Gravar trajetos", tamanho = 20.dp, cor = Cores.Texto)
                Texto(
                    if (gravacao) "Começa sozinha quando o motor liga. Desligar encerra e guarda o trajeto atual."
                    else "Nenhum trajeto é guardado. As telas ao vivo e o log continuam.",
                    tamanho = 16.dp,
                )
            }
            Botao("LIGADA", ativo = gravacao) { central.mudarGravacao(true) }
            Botao("DESLIGADA", ativo = !gravacao) { central.mudarGravacao(false) }
        }
        Opcao(
            "Iniciar sozinho",
            gatilho?.let { "Começa a ler quando o celular conecta em ${it.nome}, se a fonte for o adaptador." }
                ?: "Escolha a central multimídia do carro. O adaptador não serve, porque espera ser chamado.",
        ) {
            Botao(if (gatilho == null) "ESCOLHER" else "TROCAR") { escolhendo = true }
            if (gatilho != null) Botao("DESLIGAR") { central.mudarGatilho(null) }
        }
        Opcao("Modo HUD", "Imagem invertida para refletir no para-brisa à noite.") { Botao("ABRIR", aoTocar = aoAbrirHud) }
        Ajuste("Preço da gasolina, por litro", "R$", preco, 0.05, 3.0..12.0, 2, central::mudarPreco)
        Titulo("ALERTAS", "Valores iniciais do Vrumeter para os alertas. Não são limites oficiais da Peugeot.")
        if (!segundoPlano && gravacao) Row(verticalAlignment = Alignment.CenterVertically) {
            Texto("Sem a permissão de aparelhos próximos, só grava com o app aberto.", Modifier.weight(1f), cor = Cores.Pressao)
            Botao("PERMITIR", aoTocar = aoPermitir)
        }
        Ajuste("Água ideal a partir de", "°C", limites.aguaIdealC, 5.0, 40.0..limites.aguaQuenteC - 10) { aoMudar(limites.copy(aguaIdealC = it)) }
        Ajuste("Água quente a partir de", "°C", limites.aguaQuenteC, 1.0, limites.aguaIdealC + 10..125.0) { aoMudar(limites.copy(aguaQuenteC = it)) }
        Ajuste("Óleo pronto a partir de", "°C", limites.oleoProntoC, 5.0, 50.0..100.0) { aoMudar(limites.copy(oleoProntoC = it)) }
        Ajuste("Ar da admissão quente a partir de", "°C", limites.arQuenteC, 5.0, 25.0..80.0) { aoMudar(limites.copy(arQuenteC = it)) }
        Ajuste("Voltagem baixa, abaixo de", "V", limites.voltagemBaixa, 0.1, 10.5..13.5, 1) { aoMudar(limites.copy(voltagemBaixa = it)) }
        Ajuste("Voltagem alta, acima de", "V", limites.voltagemAlta, 0.1, 14.5..16.0, 1) { aoMudar(limites.copy(voltagemAlta = it)) }
        Ajuste("Giro em vermelho a partir de", "rpm", limites.giroAlerta, 100.0, 4_000.0..limites.giroCorte) { aoMudar(limites.copy(giroAlerta = it)) }
        Botao("VOLTAR AOS VALORES INICIAIS") { aoMudar(Limites()) }
    }
}

@Composable
private fun Opcao(nome: String, explicacao: String, botoes: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Texto(nome, tamanho = 20.dp, cor = Cores.Texto)
            Texto(explicacao, tamanho = 16.dp)
        }
        botoes()
    }
}

@Composable
private fun EscolhaDoGatilho(atual: Origem.Adaptador?, aoPermitir: () -> Unit, aoVoltar: () -> Unit, aoEscolher: (Origem.Adaptador) -> Unit) {
    val contexto = LocalContext.current
    val aparelhos = remember { pareados(contexto) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) { Titulo("INICIAR SOZINHO", "Quando o celular conectar neste aparelho, o Vrumeter começa a ler o carro.") }
            if (aparelhos == null) Botao("PERMITIR", aoTocar = aoPermitir)
            Botao("VOLTAR", aoTocar = aoVoltar)
        }
        if (aparelhos == null) Texto("Sem a permissão de aparelhos próximos não dá para ver os pareados.", cor = Cores.Pressao)
        else if (aparelhos.isEmpty()) Texto("Nenhum aparelho pareado neste celular.")
        LazyColumn {
            items(aparelhos.orEmpty()) { o ->
                Box(Modifier.fillMaxWidth().height(48.dp).clickable { aoEscolher(o) }, Alignment.CenterStart) {
                    Rotulo(o.rotulo, 20.dp, cor = if (o.endereco == atual?.endereco) Cores.Pressao else Cores.Texto)
                }
            }
        }
    }
}

@Composable
private fun Ajuste(
    nome: String, unidade: String, valor: Double, passo: Double, faixa: ClosedFloatingPointRange<Double>, casas: Int = 0, aoMudar: (Double) -> Unit,
) {
    fun mudar(sinal: Int) = aoMudar((Math.round((valor + sinal * passo) * 100) / 100.0).coerceIn(faixa))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Texto(nome, Modifier.weight(1f), 20.dp, Cores.Texto)
        Botao("−") { mudar(-1) }
        Row(Modifier.width(112.dp), Arrangement.End, Alignment.CenterVertically) {
            NumeroFixo(if (casas == 0) inteiro(valor) else decimal(valor, casas), 28.dp)
            Rotulo(unidade, 18.dp, Modifier.width(38.dp).padding(start = 6.dp))
        }
        Botao("+") { mudar(1) }
    }
}
