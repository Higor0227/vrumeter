# Vrumeter

Telemetria de motor via OBD2 para Android (Peugeot 208 T200). Falar com o usuário em pt-BR.

## Estado
- Etapa 1 (simulador, ícone, telas 1 a 3): pronta.
- Etapa 2 (gravação, trajetos, telas 4 a 9, ajustes): pronta.
- Etapa 3 (ELM327, diagnóstico, log): pronta. Lida no 208 real em 29/12/2026, com o clone V1.5: cerca de 15 leituras/s, sem falhas.
- Etapa 4 (ajustes com log do carro): carga conferida no segundo trajeto do carro. O início da pisada foi corrigido com ele (0.5.2).
- 0.6.0: consumo, "pode pisar", replay, saúde, recordes, imagens, HUD e início sozinho. As leituras novas (06, 07, 2F, 3C, 46, 5E) ainda não foram conferidas no carro.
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
- Somente leitura no carro: `Comando` é um enum com 6 AT de configuração e PIDs do modo 01, e `Canal` só aceita esse tipo. `ComandoTest` prova a recusa do resto. Nunca acrescentar outro modo.
- No 208, dois módulos respondem a 04, 05, 0C, 0D e 42, em ordem alternada. O outro informa carga sempre 0: vale a maior. `semCargaFalsa` limpa os trajetos antigos na leitura, sem alterar o banco.
- No 208, o pedal solto marca 7,8% e 48% já dá carga 100%: pisada se mede a partir do repouso, desde a primeira leitura fora dele.
- Só `ConectorBluetooth` escreve no socket. `AdaptadorFalso` imita o ELM327 nos testes e no app (ADAPTADOR DE TESTE, conta como simulado).
- Um comando por vez até o ">". Após tempo esgotado ou resposta de outro PID, descarta até haver silêncio: resposta atrasada nunca vira valor.
- Carro mudo (NO DATA, UNABLE TO CONNECT) mantém o Bluetooth e volta a procurar. Adaptador mudo ou queda reconecta em 1, 2, 4, 8, 16, 30 s.
- Trocar de fonte fecha o trajeto e esvazia o gravador antes. Log em `files/diario.txt`, até 8 MB por arquivo, sem endereço nem nome do adaptador.
- PID não aceito some da tela, sem leitura mostra "—", dado velho fica cinza com a idade. Nunca zero no lugar.
- Gráficos em degraus: não interpolar entre leituras. O ponteiro anima até a última leitura e para.
- Vermelho só para pico e alerta. Limites são valores iniciais nossos, não oficiais da Peugeot.
- Tamanhos de texto em dp, com o painel desenhado para 880 x 400 dp e escalado à tela.
- Trajeto: abre com giro, fecha após 2 min sem giro, grava em lotes de 1 s, aberto órfão é recuperado na abertura.
- Gravação liga e desliga em AJUSTES (`Gravador.ligado`, lembrada). Desligar fecha o trajeto; as telas ao vivo e o log do adaptador continuam.
- O banco guarda leituras cruas. Turbo e resumo são calculados; simulado e real nunca se misturam numa análise.
- `quadros()` junta grandezas rápidas pela leitura mais próxima, no máximo a 0,5 s. Carga atrasada distorce o mapa.
- Resposta do turbo não calcula com incerteza acima de ±0,4 s. O pedal é lido em ciclos alternados por causa disso.
- Análises e ajustes abrem também com o carro andando, para uso do carona (decisão do usuário). Não recriar o bloqueio.
- O usuário só usa gasolina: trajeto do carro já nasce GASOLINA e não há escolha na tela.
- Leituras novas entram com intervalo próprio (`Prioridade.intervaloMs`), no máximo uma lenta por ciclo, para não atrasar giro e pressão.
- Consumo só vale com 80% do trajeto coberto e marcha lenta plausível; senão fica nulo. Potência é estimativa (3,3 cv por L/h, carga de 60% ou mais).
- `Medidas` fica gravada no trajeto. Mudou a conta: subir `CONTAS` em `Central.kt`, e os antigos são refeitos na abertura.
- Replay não é `FonteDeDados`: roda numa cópia do painel, para nunca entrar na gravação.
- Saúde compara com o costume do próprio carro (mediana), após 5 trajetos. Recordes não premiam velocidade.
- Início sozinho dispara pela central multimídia (ACL_CONNECTED): o adaptador espera ser chamado e não serve de gatilho.
- Repositório público: nada de dado pessoal, log do carro ou APK. PR e merge a cada implementação.
