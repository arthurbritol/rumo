<p align="center">
  <img src="docs/assets/banner.png" alt="Rumo — navegação, viagens, garagem e amigos para a sua moto ou carro" width="100%">
</p>

<p align="center">
  <a href="https://github.com/arthurbritol/rumo/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/arthurbritol/rumo/actions/workflows/ci.yml/badge.svg"></a>
  <img alt="Licença" src="https://img.shields.io/badge/licen%C3%A7a-Apache--2.0-FF7A1A">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/Jetpack%20Compose-UI-4285F4?logo=jetpackcompose&logoColor=white">
</p>

# Rumo

App Android para quem anda de moto ou de carro: mapa com busca de destino, rotas pensadas para o seu veículo,
navegação curva a curva com voz, gravação de viagens, controle de abastecimento e manutenção, mapas offline,
**amigos e rolê em grupo** e, para quem tem moto, conexão com o painel por Bluetooth. Você cadastra vários veículos
(moto e/ou carro) na Garagem e troca o veículo ativo na hora; o painel suportado hoje é o **Tripper Pod** da Royal
Enfield (só aparece com moto ativa), e outras marcas entram no catálogo de conexões aos poucos. Funciona sem
conta (tudo no celular); com conta opcional, seus dados ficam guardados na nuvem. Não modifica o Waze.

<p align="center">
  <img src="docs/assets/recursos.png" alt="Recursos do Rumo: mapa e rotas, viagens, garagem, amigos, rolê em grupo e conexões" width="90%">
</p>

> Capturas de tela do app: em breve (a interface ainda vai passar por uma rodada de redesenho).

## Recursos

**Mapa e navegação**
- Mapa em tela cheia (MapLibre + OpenFreeMap, sem chave de API), claro ou escuro conforme o sistema.
- Busca de destino (Photon/OpenStreetMap) com favoritos e recentes instantâneos, distância até cada resultado e
  atalhos (posto, restaurante, mecânica…). Toque longo no mapa escolhe um ponto.
- Rotas (Valhalla) para o veículo ativo. Moto: *mais rápida*, *estradas e curvas*, *sem pedágio* e *sem terra*; carro: *mais rápida*, *sem pedágio* e *evitar balsa*; com alternativas.
- Navegação curva a curva com voz em pt-BR, recálculo ao sair da rota e gravação automática da viagem.
- Funciona com GPS, Wi-Fi ou antenas; avisa quando está sem internet e refaz a rota sozinho quando ela volta.

**Viagens**
- Histórico com mapa do trajeto colorido por velocidade, altimetria e estatísticas (distância, tempo em
  movimento, paradas, velocidade média e máxima). Também grava viagem livre, sem destino.

**Garagem**
- Hodômetro, combustível (km/l, custo por km, autonomia, gráfico) e manutenção por km e/ou dias.
- Lembretes por notificação ao chegar perto do vencimento e ao vencer.
- Mapas offline: uma região ao redor de você ou o corredor de uma rota (estilos claro e escuro).

**Paradas por autonomia**
- Na pré-visualização, o app estima o combustível restante (último tanque cheio + consumo) e, se a rota não cabe
  na autonomia (com 15% de folga), sugere onde abastecer, lista postos perto desse ponto e recalcula a rota
  passando pelo escolhido.

**Conta e sincronização (opcional)**
- Entrar com Google ou e-mail e senha. Sem conta o app funciona igual, mas desinstalar apaga tudo.
- Com conta, ficam salvos na nuvem: perfil, veículos, hodômetro, abastecimentos, manutenção, locais favoritos, resumo
  das viagens e a preferência de voz. Edite offline: sincroniza quando a internet volta. Reinstalar e entrar
  recupera tudo, menos o trajeto completo (mapa) das viagens, que fica só no aparelho.
- Sair e apagar a conta (dados da nuvem inclusos) ficam no perfil, pelo ícone no topo da Garagem.
- Precisa de um projeto Firebase próprio: veja [docs/FIREBASE.md](docs/FIREBASE.md). Sem o
  `app/google-services.json` o app compila e roda normalmente, só sem login.
- Roteiro de teste no aparelho: [docs/TESTES-MANUAIS-CONTA.md](docs/TESTES-MANUAIS-CONTA.md).

**Amigos e rolê (precisa de conta)**
- Aba Amigos: busque pelo nome, convide, aceite e veja o veículo e os km da semana de cada amigo; quem está de carro aparece no mapa com ícone de carro. Dá para desfazer a
  amizade ou bloquear, e escolher se você aparece na busca (Perfil).
- Rolê em grupo: até 10 pessoas, cada uma informa quanto quer gastar; o app mostra a média e até onde o grupo
  vai com o custo por km de cada um. O rolê some sozinho em 7 dias.
- Sugestões de lugares: a tela do rolê lista onde comer, beber e passear dentro do alcance do grupo, só com o que cabe no menor orçamento, e o mapa mostra pinos (o toque abre o cartão com "Ir até lá"). Dados do OpenStreetMap, cobertura incompleta, faixa de preço estimada. Roteiro: [docs/TESTES-MANUAIS-LUGARES.md](docs/TESTES-MANUAIS-LUGARES.md).
- Exige publicar as regras e o TTL no Firebase: [docs/FIREBASE.md](docs/FIREBASE.md). Roteiro de teste com duas
  contas: [docs/TESTES-MANUAIS-AMIGOS.md](docs/TESTES-MANUAIS-AMIGOS.md).

**Rolê por perto (moto com moto, carro com carro; precisa de conta e do servidor `workers/nearby`)**
- "Procurando rolê": escolha ritmo, distância e parada; quem está por perto no mesmo tipo de veículo (moto ou carro, conforme o veículo ativo) aparece no mapa como moto ou carro
  anônimo (posição aproximada, sem nome nem modelo), com destaque para quem combina com você. Raio de 5 a 20 km.
- Proponha um ponto de encontro (2 a 8 vagas), entre numa proposta, veja a distância e o tempo de cada um; a posição
  real só aparece a menos de 1 km do ponto. Ao fim, "Quero ser amigo" (só vira convite se os dois marcarem).
- Bloquear e denunciar sem saber quem é; 3 denúncias de pessoas que estiveram no mesmo encontro suspendem a busca
  até o dono decidir. Documentação e custo medido: [docs/ROLE-POR-PERTO.md](docs/ROLE-POR-PERTO.md);
  roteiro com dois aparelhos: [docs/TESTES-MANUAIS-ROLE-POR-PERTO.md](docs/TESTES-MANUAIS-ROLE-POR-PERTO.md).

**Tripper Pod (só para moto)**
- Conexão Bluetooth, PIN no primeiro uso, reconexão automática e bússola.
- Na navegação, o Pod mostra a manobra, a distância e a chegada, o tempo ou a distância restantes.
- O protocolo foi validado apenas no Pod da Meteor 350. Em outras Royal Enfield (como a Hunter 350) a
  compatibilidade é esperada, mas não verificada: teste com a moto parada antes de depender dele.
- Outras marcas: o catálogo de conexões por marca está planejado; até lá, você informa os dados do veículo à mão.

## Instalação

Baixe o APK na aba [Releases](https://github.com/arthurbritol/rumo/releases) (ou gere o seu, abaixo) e instale:

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

Requer Android 8.0+ e celular arm64. Instala direto, sem Play Store. Depois da primeira instalação o app avisa
sozinho quando sai uma release nova (consulta o GitHub toda vez que o app volta para a frente, no máximo a cada 15 min, e há "Buscar atualização" no Perfil) e atualiza com um toque.

## Desenvolvimento

Requer JDK 17+ (o JBR do Android Studio serve) e o Android SDK 36.

```bash
./gradlew test                  # testes unitários (JVM)
./gradlew :app:assembleRelease  # APK em app/build/outputs/apk/release/
```

O Gradle 8.14 não roda no JDK 25: se o `java` do PATH for o 25, defina `JAVA_HOME` para um JDK 17–21.

Mais de 400 testes cobrem o protocolo do Pod (vetores reais), o motor de navegação (com respostas reais das
APIs), as estatísticas de viagem, combustível, manutenção, lembretes e a sincronização (mesclagem, motor, conta). O CI roda tudo a cada push.

## Versões e releases

Cada push na `main` que altera o app publica uma release nova: `0.3.1`, `0.3.2`, `0.3.3`… O número do meio vem de
[`version.txt`](version.txt). Para uma mudança grande, edite esse arquivo (`0.5`) e a contagem recomeça em `0.5.1`.

## Arquitetura

Módulos JVM puros (`core-model`, `pod-protocol`, `navigation`, `sync-core`) concentram a lógica e são testáveis sem aparelho;
o Android entra em `pod-ble`, `trips`, `maintenance` e `app`. Detalhes, diagrama e decisões em
[docs/ARQUITETURA.md](docs/ARQUITETURA.md).

## Serviços e créditos

Gratuitos e de uso justo; para uso intenso, hospede o seu próprio Valhalla e Photon.

- Mapas: [OpenFreeMap](https://openfreemap.org) e [MapLibre](https://maplibre.org), dados © contribuidores do
  [OpenStreetMap](https://www.openstreetmap.org/copyright)
- Rotas: [Valhalla](https://github.com/valhalla/valhalla) (servidor público do OSM)
- Busca: [Photon](https://photon.komoot.io) (Komoot)
- Protocolo do Pod: baseado no [WazeTripper](https://github.com/jnsdias/wazetripper) (Apache-2.0) — veja
  [NOTICE.md](NOTICE.md)

## Contribuir

Veja [CONTRIBUTING.md](CONTRIBUTING.md). As mudanças estão no [CHANGELOG](CHANGELOG.md); problemas de
segurança, em [SECURITY.md](SECURITY.md).

## Licença

[Apache-2.0](LICENSE). Projeto independente, sem afiliação com a Royal Enfield, a Yamaha ou outras fabricantes.
