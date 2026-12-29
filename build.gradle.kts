import java.util.Properties

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

// Opcional: "vrumeter.saida" em local.properties leva o build para um caminho curto.
// Necessário no Windows quando a pasta do projeto já é muito longa.
val locais = Properties().apply {
    val arquivo = rootDir.resolve("local.properties")
    if (arquivo.exists()) arquivo.inputStream().use { load(it) }
}
locais.getProperty("vrumeter.saida")?.let { saida ->
    allprojects {
        layout.buildDirectory.set(File(saida, if (this == rootProject) "raiz" else name))
    }
}
