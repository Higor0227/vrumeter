package br.vrumeter.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Texto corrido das análises, que pode quebrar linha. */
@Composable
fun Texto(texto: String, modifier: Modifier = Modifier, tamanho: Dp = 17.dp, cor: Color = Cores.Rotulo) =
    BasicText(texto, modifier, LocalDensity.current.estilo(tamanho, cor, FontWeight.Medium))

@Composable
fun Botao(texto: String, modifier: Modifier = Modifier, ativo: Boolean = false, cor: Color = Cores.Texto, aoTocar: () -> Unit) {
    // Alvo de 48 dp com moldura menor.
    Box(
        modifier.height(48.dp).semantics { selected = ativo }.clickable(role = Role.Button, onClick = aoTocar),
        Alignment.Center,
    ) {
        Box(
            Modifier.height(38.dp).widthIn(min = 44.dp)
                .background(if (ativo) Cores.Pressao else Cores.Fundo)
                .border(1.5.dp, if (ativo) Cores.Pressao else Cores.Velho)
                .padding(horizontal = 12.dp),
            Alignment.Center,
        ) { Rotulo(texto, 18.dp, cor = if (ativo) Cores.Fundo else cor) }
    }
}

@Composable
fun Titulo(texto: String, explicacao: String) {
    Column {
        Rotulo(texto, 24.dp, cor = Cores.Texto)
        Texto(explicacao, tamanho = 16.dp)
    }
}

@Composable
fun Vazio(texto: String, conteudo: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Texto(texto, tamanho = 22.dp)
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(12.dp)) { conteudo() }
    }
}

/** Rampa de um só matiz, do escuro ao claro. */
fun rampa(fracao: Float): Color = fracao.coerceIn(0f, 1f).let {
    if (it < 0.6f) lerp(Color(0xFF5C3D00), Color(0xFFFFB21A), it / 0.6f) else lerp(Color(0xFFFFB21A), Color(0xFFFFF6E0), (it - 0.6f) / 0.4f)
}

/** 83 s vira "1:23". */
fun tempo(ms: Long): String = (ms / 1000).let { s ->
    if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
