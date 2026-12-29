package br.vrumeter.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import java.util.Locale

object Cores {
    val Fundo = Color.Black
    val Texto = Color(0xFFF4F6F8)
    val Rotulo = Color(0xFFB4BCC4)
    val Velho = Color(0xFF7C858E)
    val Trilho = Color(0xFF22272C)
    val Grade = Color(0xFF2E353B)
    val Pressao = Color(0xFFFFB21A)
    val Vacuo = Color(0xFF5CC8FF)
    val Bom = Color(0xFF5BE38A)
    /** Só para pico e alerta. */
    val Alerta = Color(0xFFFF3B30)
}

private val Condensada = FontFamily(
    Font(DeviceFontFamilyName("sans-serif-condensed"), weight = FontWeight.Medium),
    Font(DeviceFontFamilyName("sans-serif-condensed"), weight = FontWeight.Bold),
)

/** Tamanho em dp de propósito: o instrumento ocupa a tela toda e não pode ser cortado pela escala de fonte. */
fun Density.estilo(tamanho: Dp, cor: Color = Cores.Texto, peso: FontWeight = FontWeight.Bold) =
    TextStyle(color = cor, fontSize = tamanho.toSp(), fontFamily = Condensada, fontWeight = peso)

@Composable
fun Rotulo(texto: String, tamanho: Dp, modifier: Modifier = Modifier, cor: Color = Cores.Rotulo) {
    BasicText(texto, modifier, LocalDensity.current.estilo(tamanho, cor, FontWeight.Medium), maxLines = 1, softWrap = false)
}

/** Cada caractere ocupa uma célula fixa, então o número não dança quando muda. */
@Composable
fun NumeroFixo(texto: String, tamanho: Dp, modifier: Modifier = Modifier, cor: Color = Cores.Texto, celulas: Int = texto.length) {
    val densidade = LocalDensity.current
    val medidor = rememberTextMeasurer()
    val estilo = densidade.estilo(tamanho, cor)
    val (digito, virgula) = remember(tamanho, densidade) {
        val neutro = densidade.estilo(tamanho)
        fun largura(s: String) = with(densidade) { medidor.measure(s, neutro).size.width.toDp() }
        ('0'..'9').maxOf { largura(it.toString()) } to largura(",")
    }
    Row(modifier.clearAndSetSemantics { contentDescription = texto.trim() }) {
        for (c in texto.padStart(celulas)) {
            Box(Modifier.width(if (c == ',' || c == ':') virgula else digito), Alignment.Center) {
                BasicText(c.toString(), style = estilo, softWrap = false)
            }
        }
    }
}

private val Brasil = Locale.forLanguageTag("pt-BR")
const val SEM_LEITURA = "—"

fun inteiro(v: Double?): String = v?.let { Math.round(it).toString().replace('-', '−') } ?: SEM_LEITURA
fun decimal(v: Double?, casas: Int = 1): String = v?.let { String.format(Brasil, "%.${casas}f", it).replace('-', '−') } ?: SEM_LEITURA

fun reais(v: Double): String = "R$ " + decimal(v, 2)

fun bar(v: Double?): String = when {
    v == null -> SEM_LEITURA
    Math.round(v * 100) > 0 -> "+" + decimal(v, 2)
    Math.round(v * 100) == 0L -> "0,00"
    else -> decimal(v, 2)
}
