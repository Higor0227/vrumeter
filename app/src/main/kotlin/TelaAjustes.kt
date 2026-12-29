package br.vrumeter.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import br.vrumeter.nucleo.Limites

@Composable
fun TelaAjustes(
    limites: Limites, segundoPlano: Boolean, gravacao: Boolean,
    aoGravar: (Boolean) -> Unit, aoMudar: (Limites) -> Unit, aoPermitir: () -> Unit,
) {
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
            Botao("LIGADA", ativo = gravacao) { aoGravar(true) }
            Botao("DESLIGADA", ativo = !gravacao) { aoGravar(false) }
        }
        Titulo("ALERTAS", "Valores iniciais do Vrumeter para os alertas. Não são limites oficiais da Peugeot.")
        if (!segundoPlano && gravacao) Row(verticalAlignment = Alignment.CenterVertically) {
            Texto("Sem a permissão de aparelhos próximos, só grava com o app aberto.", Modifier.weight(1f), cor = Cores.Pressao)
            Botao("PERMITIR", aoTocar = aoPermitir)
        }
        Ajuste("Água ideal a partir de", "°C", limites.aguaIdealC, 5.0, 40.0..limites.aguaQuenteC - 10) { aoMudar(limites.copy(aguaIdealC = it)) }
        Ajuste("Água quente a partir de", "°C", limites.aguaQuenteC, 1.0, limites.aguaIdealC + 10..125.0) { aoMudar(limites.copy(aguaQuenteC = it)) }
        Ajuste("Ar da admissão quente a partir de", "°C", limites.arQuenteC, 5.0, 25.0..80.0) { aoMudar(limites.copy(arQuenteC = it)) }
        Ajuste("Voltagem baixa, abaixo de", "V", limites.voltagemBaixa, 0.1, 10.5..13.5, 1) { aoMudar(limites.copy(voltagemBaixa = it)) }
        Ajuste("Voltagem alta, acima de", "V", limites.voltagemAlta, 0.1, 14.5..16.0, 1) { aoMudar(limites.copy(voltagemAlta = it)) }
        Ajuste("Giro em vermelho a partir de", "rpm", limites.giroAlerta, 100.0, 4_000.0..limites.giroCorte) { aoMudar(limites.copy(giroAlerta = it)) }
        Botao("VOLTAR AOS VALORES INICIAIS") { aoMudar(Limites()) }
    }
}

@Composable
private fun Ajuste(
    nome: String, unidade: String, valor: Double, passo: Double, faixa: ClosedFloatingPointRange<Double>, casas: Int = 0, aoMudar: (Double) -> Unit,
) {
    fun mudar(sinal: Int) = aoMudar((Math.round((valor + sinal * passo) * 10) / 10.0).coerceIn(faixa))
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
