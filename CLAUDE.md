# Vrumeter

Telemetria de motor via OBD2 para Android (Peugeot 208 T200). Falar com o usuário em pt-BR.

## Estado
- Etapa 1 (simulador, ícone, telas 1 a 3): pronta, aguardando ok do usuário.
- Próximas: 2 gravação e telas 4 a 9; 3 ELM327 real; 4 ajustes com log do carro.
- Parar ao fim de cada etapa e esperar ok. Nunca dizer que funciona no 208 antes do teste no carro.

## Build
- `JAVA_HOME` = JDK embutido do Android Studio (`<Android Studio>/jbr`). O Java 8 do PATH não serve.
- `./gradlew :nucleo:test :app:assembleDebug :app:lintDebug`
- Pasta de projeto com caminho longo no Windows: em `local.properties`, `vrumeter.saida=C\:/caminho/curto`.
- compileSdk 37.0: Compose BOM acima de 2026.09.00 exige a plataforma 37.1.

## Arquitetura
- `nucleo`: Kotlin puro, sem Android. PIDs, cálculos, painel, alertas, escalonador, simulador. Testes aqui.
- `app`: Compose. As telas recebem só `Painel` e não sabem qual `FonteDeDados` está em uso.
- `Telemetria` liga a fonte ao `StateFlow<Painel>`.

## Decisões
- Somente leitura no carro: AT de configuração e modo 01, lista fechada (Etapa 3, com teste de recusa).
- PID não aceito some da tela, sem leitura mostra "—", dado velho fica cinza com a idade. Nunca zero no lugar.
- Gráficos em degraus: não interpolar entre leituras. O ponteiro anima até a última leitura e para.
- Vermelho só para pico e alerta. Limites são valores iniciais nossos, não oficiais da Peugeot.
- Tamanhos de texto em dp de propósito, para a escala de fonte não cortar o instrumento.
- Repositório público: nada de dado pessoal, log do carro ou APK. PR e merge a cada implementação.
