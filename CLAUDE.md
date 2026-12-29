# Vrumeter

Telemetria de motor via OBD2 para Android (Peugeot 208 T200). Falar com o usuário em pt-BR.

## Estado
- Etapa 1 (simulador, ícone, telas 1 a 3): pronta.
- Etapa 2 (gravação, trajetos, telas 4 a 9, ajustes, bloqueio): pronta, aguardando ok do usuário.
- Próximas: 3 ELM327 real e diagnóstico; 4 ajustes com log do carro.
- Parar ao fim de cada etapa e esperar ok. Nunca dizer que funciona no 208 antes do teste no carro.

## Build
- `JAVA_HOME` = JDK embutido do Android Studio (`<Android Studio>/jbr`). O Java 8 do PATH não serve.
- `./gradlew :nucleo:test :app:assembleDebug :app:lintDebug`
- Pasta de projeto com caminho longo no Windows: em `local.properties`, `vrumeter.saida=C\:/caminho/curto`.
- compileSdk 37.0: Compose BOM acima de 2026.09.00 exige a plataforma 37.1.
- Com 16 GB de RAM, não rodar Gradle e emulador ao mesmo tempo.

## Arquitetura
- `nucleo`: Kotlin puro, sem Android. PIDs, painel, alertas, escalonador, simulador, `Gravador`, análises, CSV. Testes aqui.
- `app`: Compose e Room. As telas não sabem qual `FonteDeDados` está em uso.
- `Central` (no processo) é dona da fonte, do painel e da gravação. `ServicoTelemetria` só mantém o processo vivo.
- Esquema do banco em `app/schemas`: mudou entidade, subir a versão e escrever migração.

## Decisões
- Somente leitura no carro: AT de configuração e modo 01, lista fechada (Etapa 3, com teste de recusa).
- PID não aceito some da tela, sem leitura mostra "—", dado velho fica cinza com a idade. Nunca zero no lugar.
- Gráficos em degraus: não interpolar entre leituras. O ponteiro anima até a última leitura e para.
- Vermelho só para pico e alerta. Limites são valores iniciais nossos, não oficiais da Peugeot.
- Tamanhos de texto em dp, com o painel desenhado para 880 x 400 dp e escalado à tela.
- Trajeto: abre com giro, fecha após 2 min sem giro, grava em lotes de 1 s, aberto órfão é recuperado na abertura.
- O banco guarda leituras cruas. Turbo e resumo são calculados; simulado e real nunca se misturam numa análise.
- `quadros()` junta grandezas rápidas pela leitura mais próxima, no máximo a 0,5 s. Carga atrasada distorce o mapa.
- Resposta do turbo não calcula com incerteza acima de ±0,4 s. O pedal é lido em ciclos alternados por causa disso.
- Análises bloqueadas acima de 5 km/h. Launchers de resultado ficam fora da área bloqueável, senão a resposta se perde.
- Repositório público: nada de dado pessoal, log do carro ou APK. PR e merge a cada implementação.
