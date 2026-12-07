# Arquitetura

Projeto Gradle multi-módulo. A lógica de negócio vive em módulos **JVM puros**, testáveis sem aparelho; o
Android entra só nas bordas (GPS, Bluetooth, banco, interface).

```mermaid
flowchart TD
    app["app<br/>UI Compose · mapa · Room · lembretes"]
    trips["trips<br/>gravação · TrackingService"]
    maint["maintenance<br/>combustível · manutenção"]
    ble["pod-ble<br/>BLE · PodService"]
    nav["navigation (JVM)<br/>rotas · busca · NavEngine"]
    proto["pod-protocol (JVM)<br/>pacotes · PodSession"]
    core["core-model (JVM)<br/>estatísticas · combustível · lembretes"]
    sync["sync-core (JVM)<br/>motor de sincronização · mesclagem · fluxo de entrada"]
    fb[("Firebase<br/>Auth · Firestore")]

    app --> trips & maint & ble & nav & core & sync
    app -.-> fb
    trips --> core & nav
    maint --> core
    ble --> proto & nav & trips
    nav --> core
```

## Módulos

| Módulo | Responsabilidade |
|---|---|
| `core-model` | `TrackPoint`, `TripStatsAccumulator` (filtros de GPS, distância, tempo em movimento, paradas, altimetria com histerese), `FuelMath`, `MaintenanceMath`, `FuelPlanner`, `FuelParityMath`, `MaintenanceReminders`, `GeoBox` |
| `pod-protocol` | Pacotes de 20 bytes do Tripper Pod (18 de payload + CRC-16/CCITT-FALSE), handshake/PIN/hora, bússola, navegação, ícones, `PodSession` (keepalive e escritas serializadas) |
| `pod-ble` | `BlePodLink` (cliente GATT **e** servidor GATT local), `PodService` em primeiro plano com reconexão automática |
| `navigation` | `ValhallaClient` (custo `motorcycle`), `PhotonGeocoder`, `FuelStationFinder` (Overpass), `AnpFuelPayload` (DTOs e parser JSON), `NavEngine` (projeção na polilinha, fora de rota, recálculo), `NavAnnouncer` (voz), `PodManeuvers` (Valhalla → ícones do Pod) |
| `trips` | Entidades Room, `TripRecorder`, `TrackingService` (serviço de localização em primeiro plano), `AndroidLocationSource` |
| `maintenance` | Entidades e DAO de abastecimento, itens de manutenção e hodômetro |
| `sync-core` | JVM puro: pacote `app.hunter.social` (amigos, rolê e localização compartilhada com `LiveLocation`, `LocationPermission`) e `SyncEngine` (baixa, mescla e sobe), `merge`/`mergeOdometer` (último a escrever vence, sem duplicar), `LocalStore`/`RemoteStore` (interfaces), `OnboardingFlow` (ordem da primeira abertura), `BikeCatalog` |
| `app` | `AppDatabase` (Room v4), `HunterViewModel`, telas Compose (Design System Novare e ícones Font Awesome), `HunterMap` (MapLibre, marcadores de amigos e postos ANP), `FuelPriceRepository`, `FuelPriceSyncWorker`, `FuelStationCard`, `OfflineMaps`, `ReminderWorker`; conta e sincronização (`AccountGraph`, `AuthRepository`, `FirebaseAuthGateway`, `RoomLocalStore`, `FirestoreRemoteStore`, `SyncScheduler`), social e localização compartilhada (`SocialGraph`, `LiveLocationPublisher`, `FirestoreSocialStore`) e telas de entrada e perfil |

## Decisões

- **Um banco só.** O `AppDatabase` mora no `app` e reúne as entidades dos módulos; os serviços acham o
  `TripStore` pela `Application`.
- **Estado compartilhado por singletons** (`TrackingStatus`, `PodStatus`, `NavStatus`): a UI e os serviços em
  primeiro plano observam os mesmos fluxos, sem acoplamento direto.
- **Mapa sempre montado.** O `MapView` fica sob todas as abas; trocar de aba não recria o mapa nem refaz os tiles.
- **Rede tolerante.** Tempos limite separados (conexão 8 s, leitura 25 s; busca 8 s), novas tentativas com pausa
  crescente, conexão reaproveitada e cache da busca. Mapa baixado e gravação funcionam sem internet.
- **GPS em duas camadas.** O mapa aceita posição de rede e a última conhecida; a gravação usa só GPS.

## Conta e sincronização

A conta é **opcional**. O `sync-core` não conhece Room nem Firestore: o `app` fornece os adaptadores
(`RoomLocalStore`, `FirestoreRemoteStore`) e o `SyncEngine` só compara versões.

- **Dados na conta** (Firestore, `usuarios/{uid}`): perfil e moto, hodômetro, abastecimentos, itens de manutenção,
  locais favoritos, resumo de cada viagem (sem os pontos) e a preferência de voz. Regras em
  `firebase/firestore.rules`: só o dono lê e grava, com testes de emulador.
- **Só no aparelho:** o trajeto completo das viagens (pontos do GPS), locais recentes, mapas offline, o pareamento
  do Pod e as demais preferências. Uma viagem restaurada da nuvem aparece no histórico sem o mapa.
- **Registros sincronizáveis** têm id global (`gid`), data de alteração e marca "sujo" (Room v3). Apagar deixa uma
  lápide, para a exclusão também chegar aos outros aparelhos. A marca é limpa por versão: uma edição feita durante
  a sincronização continua pendente.
- **Mesclagem:** último a escrever vence (por data da alteração, com limite para relógio no futuro); registros
  iguais criados em aparelhos diferentes (mesma chave) viram um só. Quem usava sem conta e entra numa conta mantém
  os dados.
- **Quando sincroniza:** `AccountGraph` liga um observador no banco (qualquer alteração local com algo pendente
  pede um sync), o `SyncScheduler` agrupa pedidos em 5 s e roda um sync por vez, e a volta da internet dispara um
  sync. Sem usuário logado nada sincroniza. Offline o app funciona normalmente e tudo sobe depois.
- **Uma instância por processo:** o `PerUserRemoteStore` resolve o uid a cada chamada e recria o armazenamento
  remoto quando a conta muda.
- **Sair** só é permitido sem nada pendente e limpa os dados do aparelho; **apagar a conta** exige reautenticar a
  MESMA conta (o Google usa `reauthenticate`, que recusa outra conta), roda com o uid fixado, usa uma marca local (com
  o uid) e outra na nuvem, e é retomada ao abrir o app se for interrompida, antes de qualquer sync. A marca na nuvem
  (`config/exclusao`, só `pending: true`) é **permanente**: um segundo aparelho ainda logado na conta apagada nunca
  reenvia os dados dele; ao ver a marca ele conclui a exclusão e sai da conta localmente.
- **Sem `google-services.json`** o Firebase não é inicializado (`AccountConfig.isAvailable` falso): o app é só
  visitante e o login fica desabilitado.

## Amigos e rolê

Também opcional e só com conta. A lógica mora no `sync-core` (pacote `app.hunter.social`): `SocialStore` (interface),
`SocialEngine` (busca, convites, amizades, bloqueios, rolês), `RolePlanner` (média, alcance sugerido e avisos),
`WeekMath` (semana de segunda a domingo no fuso de quem lê) e `SearchKey` (chave de busca sem acento, minúscula).
O `app` (pacote `app.hunter.app.social`) traz o `FirestoreSocialStore` (adaptador), o `SocialPublisher` (publica
perfil público e atividade), o `SocialGraph` (ponto único: só cria a sessão com Firebase disponível, usuário logado e
sem exclusão pendente), o `SocialViewModel`/`SocialUiMapper` e as telas (`FriendsScreen`, `RoleScreens`).

- **Coleções** (Firestore, fora de `usuarios/`): `busca/{uid}` (índice por nome, leitura por qualquer conta, consulta
  limitada a 20), `perfisPublicos/{uid}` e `atividade/{uid}` (só o dono e amigos leem), `convites/{de_para}`,
  `amizades/{a_b}` (par ordenado; criada só por quem recebeu o convite, no mesmo lote que apaga o convite),
  `bloqueios/{quem_bloqueado}` (só quem bloqueia enxerga) e `roles/{id}` com a subcoleção `membros/{uid}`
  (estado, orçamento e custo por km de cada um).
- **Segurança só por regras:** não há servidor nem Functions; tudo é validado em `firebase/firestore.rules` e
  coberto por testes de emulador por caminho. Limites: 50 amigos, 10 pessoas por rolê.
- **Rolê:** criado num lote único (rolê + membros); o campo `expiraEm` (7 dias) tem política de TTL, e o app também
  fecha rolês vencidos e renova o do criador ao abri-lo.
- **Sem internet** a aba mostra o último dado e um aviso; nada social é guardado no Room.
- **Apagar conta** remove também o conteúdo social, de forma retomável. A marca de exclusão
  (`usuarios/{uid}/config/exclusao`) é permanente e as regras negam escrever `busca`, `perfisPublicos` e `atividade`
  depois dela; no aparelho, a limpeza espera a publicação em andamento terminar (trinco do `SocialGraph`).
- **Busca por nome:** ao abrir (e antes de publicar) o aparelho confere `perfisPublicos.searchable`; só `true` conta como
  "Sim" já dado em outro aparelho (e é adotado). `false` não prova resposta, pois o perfil sai com `false` enquanto ninguém
  respondeu; então a pergunta continua para quem nunca respondeu e o perfil segue privado.
- **Custo de leituras:** na partida só convites e rolês são observados (o marcador precisa deles). Os amigos
  (2 consultas mais 2 leituras por amigo) só carregam com a aba na tela e são relidos ao voltar ao app ou reabrir a aba,
  no mínimo a cada 60 s; a busca usa os amigos em memória e um cache de bloqueados.

### Limitações conhecidas do social

Decisões adiadas de propósito (backlog); nenhuma expõe dados que as regras não permitam.

- **Validade do rolê (M2):** o rolê vencido mostra "abra para renovar", mas o app o encerra na próxima abertura; e a
  validade conta da criação ou da última abertura do criador, não de "7 dias sem atividade".
- **Custo por km (M6):** é a média histórica de R$/km dos abastecimentos (`avgCostPerKm`), não o consumo km/l com o
  preço do último abastecimento.
- **Dados órfãos (M7):** quando o TTL do Firestore apaga um rolê, os documentos de `membros` (orçamento e custo) ficam
  órfãos, inclusive de quem apagou a conta. Hoje são ilegíveis pelas regras; a limpeza exigiria uma Cloud Function.
- **Desbloquear (M8):** não há tela para desbloquear. Bloquear quem já está bloqueado faz `set` em documento existente
  (um update que as regras negam), e o app mostra "Não deu para concluir".
- **Bloqueio e rolês em comum (M10):** bloquear não tira ninguém dos rolês em comum; o bloqueado continua vendo o que
  os participantes publicaram ali.
- **Nome do membro (M13):** o próprio membro pode mudar `nome` no rolê para qualquer texto (as regras só validam
  tamanho); só o criador deveria gravá-lo.
- **Criação de rolê (M14):** `createRole` lê os perfis dos amigos (`friends()`, 2 leituras por amigo) só para pegar nomes
  que o `SocialViewModel` já tem em memória.
- **Convite de quem não está na busca (M9):** aparece como "Alguém quer ser seu amigo"; mostrar o nome exigiria um
  campo `deNome` no convite e mudar a regra.
- **Escolha da busca sem data:** um "Não" não é visível na nuvem (fica igual a "nunca respondeu"), então outro aparelho
  pergunta de novo; e um "Sim" publicado em outro aparelho vale ao abrir, mesmo que este tenha respondido "Não" antes.

## Localização compartilhada com amigos (Projeto 3)

Compartilhamento de posição geográfica em tempo real com amigos autorizados. A posição só é transmitida com o **Tripper Pod conectado** OU com o **app aberto, em primeiro plano** (GPS do celular, sem Pod); em segundo plano sem o Pod nada é transmitido (o app não usa `ACCESS_BACKGROUND_LOCATION`).

### Coleções no Firestore
- **`permissoesLocalizacao/{deUid_paraUid}`**: concessão unidirecional em que `deUid` autoriza `paraUid` a ver sua localização.
  - Campos: `de` (string), `para` (string), `criadoEm` (epoch ms opcional).
  - Regras: criação restrita a usuários autenticados onde `de == request.auth.uid`, `de != para` e existe amizade mútua (`amigos(de, para)`). Leitura e exclusão permitidas a ambas as pontas (`de` ou `para`).
- **`localizacoes/{uid}`**: coordenada ativa da moto do usuário `uid`.
  - Campos: `latitude` (-90..90), `longitude` (-180..180), `bearing` (0..360 ou nulo), `speedKmh` (>= 0 ou nulo) e `updatedAtMs` (epoch ms recente).
  - Regras: escrita e exclusão restritas ao dono (`request.auth.uid == uid`), negadas se houver exclusão de conta pendente. Leitura permitida apenas para o dono ou amigos mútuos que possuam documento ativo em `permissoesLocalizacao/{uid_leitor}`.

### Ciclo de vida e `LiveLocationPublisher`
O `LiveLocationPublisher` (no módulo `app`, gerenciado pelo `SocialGraph`) opera de forma totalmente reativa:
1. **Gatilhos de transmissão**:
   - Condição: `(Pod conectado OU app em primeiro plano) E há permissão concedida a algum amigo`. O primeiro plano vem de `SocialGraph.setAppForeground` (ON_START/ON_STOP da `MainActivity`, via `SocialViewModel.onForeground/onBackground`), injetado como `Flow<Boolean>`.
   - Observa `PodStatus.state` (`PodPhase.CONNECTED`) e `observeGrantedPermissions` (`grantedPermissions.isNotEmpty()`).
   - Ao sair do primeiro plano sem o Pod (após 5 s de tolerância, para girar a tela não apagar a posição), ao desconectar o Pod sem o app aberto ou ao esvaziar as permissões, o publisher cancela a coleta e executa `SocialStore.clearLocation()`, deletando `localizacoes/{uid}`.
   - Parado (velocidade < 1 m/s e sem sair do lugar) republica a cada 4 min (a posição vale 5 min); pontos de rede com precisão pior que 1 km são descartados. Só conta quem ainda é amigo (autorizações órfãs são ignoradas; desfazer amizade e bloquear apagam `permissoesLocalizacao` do par).
   - Fonte: `AndroidLocationSource` com GPS e, para o primeiro fix e ambientes fechados, a rede (`includeNetwork = true`); pontos com mais de 2 min (pelo `elapsedRealtimeNanos`, não pela hora do aparelho) são descartados (a "última posição conhecida" não sai com a hora de agora).
   - Robustez: falha no fluxo de permissões, `SecurityException` do GPS (permissão concedida depois) e erros de coleta são logados (`Rumo/LiveLoc`) e refeitos com recuo exponencial (2 s até 60 s). O listener de cada amigo no `SocialViewModel` faz o mesmo (`Rumo/social`), exceto em PERMISSION_DENIED: aí a escuta para (com log) e só volta quando o app volta à frente.
2. **Filtragem e cota (Spark)**:
   - Coleta pontos de GPS via `LocationSource` (`AndroidLocationSource`).
   - Primeiro ponto na hora; depois só emite se decorreram pelo menos **30 segundos** desde a última escrita OU o deslocamento foi superior a **100 metros**, com piso de **10 s**.
3. **Tolerância a desconexões abruptas**:
   - Se o aparelho desligar sem rede ou sem chance de invocar `clearLocation()`, o leitor no cliente descarta qualquer coordenada com `updatedAtMs` mais antigo que **5 minutos** (critério de inatividade), ocultando o marcador de amigo offline.

### Visualização na UI
- **Aba Amigos (`FriendsScreen`)**:
  - Cada card de amigo possui um interruptor individual de "Compartilhar localização" que cria ou apaga o documento `permissoesLocalizacao/{meuUid_amigoUid}`.
  - Amigos que estão com moto conectada e nos autorizaram exibem o badge destacado **"Na estrada"** e o botão **"Ver no mapa"**.
- **Aba Mapa (`HunterMap` / `MapScreen`)**:
  - O mapa observa as localizações ativas dos amigos autorizados enquanto a aba estiver visível.
  - Desenha marcadores com ícone estilizado de moto apontando no sentido do deslocamento (`bearing`), acompanhados pelo nome do amigo e texto relativo de tempo decorrido (ex: "Ana • agora", "há 1 min", etc.).
  - Tocar em "Ver no mapa" na aba Amigos dispara um evento via `SocialViewModel.focusFriendOnMapEvent` que alterna para a aba Mapa e centraliza suavemente a câmera na coordenada da moto.

### "Visto por último" (`presenca/{uid}`)
- Documento `{ lastSeenMs }` (relógio do aparelho de quem grava; sobrescreve). Gravado ao voltar ao primeiro plano (laço próprio no `SocialGraph`, que regrava a cada 60 s enquanto o app está na frente; nunca nasce do `publishSoon` de segundo plano) e ao sair (melhor esforço: espera 3 s para a rotação de tela passar, no máximo uma gravação em voo, limite de 5 s). Ao sair da conta (`AuthRepository.signOut` -> `SocialGraph.stopSharing`, ainda logado) a posição e o `presenca` são apagados.
- Regras: só o dono grava (apenas `lastSeenMs`, número; sem exclusão de conta pendente); leem o dono e os amigos que receberam autorização de localização dele (mesma condição de `localizacoes`).
- O app só escuta a presença de quem me autorizou (mesmo conjunto de `observeReceivedPermissions`). No cartão do amigo: com localização ao vivo vale o selo ("Na estrada" acima de 5 km/h; parado, "Ao vivo agora") e o "visto" não aparece; senão "online agora" (menos de 2 min) ou "Visto há N min/h/dias". Se as regras ainda não foram publicadas, o `PERMISSION_DENIED` é logado uma vez e a escuta para até o app voltar à frente; só não aparece o texto.

### Reciprocidade na UI
- O cartão mostra "Você compartilha com X" (interruptor) e "X compartilha com você" / "X ainda não compartilha com você" (`observeReceivedPermissions`). Só vê o amigo no mapa quem foi autorizado por ele.

### Exclusão de conta
- No fluxo de exclusão de conta (`deleteAllUserData`), `FirestoreSocialStore.deleteAllSocial` apaga os documentos `localizacoes/{uid}` e `presenca/{uid}` e remove todas as concessões em `permissoesLocalizacao` onde o usuário é remetente (`de`) ou destinatário (`para`), não deixando dados órfãos.

## Preços de combustíveis e dados da ANP (Projeto 6)

Integração com a Série Histórica de Preços de Combustíveis da ANP (Agência Nacional do Petróleo, Gás Natural e Biocombustíveis) para fornecer referências de preços e identificação de postos com operação 100% offline, projetada especificamente para o uso em viagens e estradas sem conectividade.

### Arquitetura Offline-First (Room v4)
- **Fonte Primária Local:** Diferente de abordagens baseadas em consultas dinâmicas à Overpass API (que sofrem com rate limits/HTTP 429 e dependência de sinal móvel), todos os postos georreferenciados e as estatísticas de preços residem localmente no `AppDatabase` (versão 4 via `MIGRATION_3_4`).
- **Tabelas do Banco Local:**
  - `anp_stations`: armazena postos com coordenadas (`lat`, `lon`), bandeira, endereço e os preços coletados na bomba (gasolina comum, aditivada, etanol e diesel S10).
  - `anp_city_stats`: médias municipais consolidadas por chave da cidade (`cityKey`), com centróides geográficos e valores médios/mínimos/máximos de cada combustível.
  - `anp_state_stats`: médias estaduais consolidadas por UF, com centróides para referência regional em rodovias ou municípios sem amostragem direta.
- **Consultas Espaciais Eficientes:** O mapa executa consultas por *Bounding Box* (`latMin <= lat <= latMax AND lonMin <= lon <= lonMax`) indexadas em `(lat, lon)` e `cityKey`, retornando entidades em poucos milissegundos sem bloquear a thread principal de renderização.

### Hierarquia de Resolução de Preços em 3 Níveis
Para garantir transparência e precisão em qualquer ponto do território nacional, o sistema adota uma resolução em cascata:
1. **Nível 1 (Posto Individual ANP):** Caso o posto selecionado conste na amostragem semanal da ANP, exibe os valores exatos apurados na bomba e a data da última coleta.
2. **Nível 2 (Média Municipal):** Caso o posto pertença a um município coberto pela pesquisa mas não tenha sido visitado na semana, calcula e exibe a média apurada para a cidade (ex: `"~R$ 5,82 · Média de Recife/PE"`).
3. **Nível 3 (Média Estadual / UF):** Em áreas rurais, rodovias interestaduais ou municípios não contemplados na amostragem semanal, utiliza o centróide mais próximo para determinar o Estado e exibe a média estadual consolidada (ex: `"~R$ 5,85 · Média estadual (PE)"`).

### Pipeline ETL e GitHub Actions
- **Script ETL (`scripts/sync_anp_fuel.py`):** Script em Python executado no backend de CI que realiza:
  - Download automático das séries históricas de preços dos portais de dados abertos do governo federal (`gov.br/anp`).
  - Cruzamento de dados com o extrato de postos do OpenStreetMap Brasil (`amenity=fuel`) e bases de centróides municipais do IBGE.
  - Agregação estatística de médias, mínimos e máximos por município e por UF.
  - Compactação dos dados tratados em formato GZIP (`anp-fuel-latest.json.gz`), resultando em um payload ultraleve (< 1.5 MB) para distribuição.
- **Workflow Semanal (`.github/workflows/sync-anp.yml`):** Executado automaticamente aos domingos via GitHub Actions (com suporte a `workflow_dispatch` manual), publicando o asset atualizado via GitHub Releases sem custos de infraestrutura ou servidores dedicados.
- **Seed Inicial Embarcado:** O aplicativo inclui nos assets (`assets/anp_fuel_seed.json.gz`) um pacote pré-carregado com as 27 capitais e estados, garantindo dados disponíveis imediatamente na primeira instalação, mesmo antes de qualquer sincronização de rede.

### Termômetro de Paridade Etanol vs. Gasolina (`FuelParityMath`)
- Localizado no módulo `core-model` (JVM puro), implementa a regra energética dos 70% de paridade (`PARITY_THRESHOLD = 0.70`):
  - Razão calculada como `etanolPrice / gasolinaPrice`.
  - Se a razão for $\le 0.70$, o etanol é vantajoso financeiramente em relação ao rendimento calórico médio dos motores flex.
  - Provê funções semânticas (`formatParityDescription`) para exibição em badges visuais Novare (`StatusPill`), informando ao motociclista a porcentagem exata e qual combustível compensa (ex: *"Etanol a 68% da gasolina · Etanol compensa"* ou *"Etanol a 73% da gasolina · Gasolina compensa"*).

### Repositório e Sincronização (`FuelPriceRepository` e `FuelPriceSyncWorker`)
- **`FuelPriceRepository` (`app.hunter.app.fuel`):**
  - Gerencia o acesso ao `AnpFuelDao` e coordena a hierarquia de resolução em 3 níveis.
  - Executa resolução por raio esférico (`Geo.distanceM`) para identificar o município ou estado mais próximo a partir da coordenada GPS do dispositivo.
  - Provê métodos reativos baseados em corrotinas para busca por *Bounding Box*, enriquecimento de postos do mapa e sugestões para a garagem.
- **`FuelPriceSyncWorker`:**
  - `CoroutineWorker` do Android Jetpack WorkManager com execução periódica (semanal) configurada para rodar preferencialmente em redes Wi-Fi e com bateria recarregando.
  - Realiza o download seguro do arquivo `anp-fuel-latest.json.gz`, descompacta o fluxo de bytes em memória usando `GZIPInputStream` e persiste os novos lotes no Room via transações atômicas no `AnpFuelDao`.

### Componentes de Interface (Design System Novare)
- **Marcadores no `HunterMap`:**
  - Renderizados com o ícone Font Awesome `fa_gas_pump` e balão de preço contrastante em cores Midnight Navy / Clean Slate.
  - Integração com `FuelMapCoordinator` para gerenciar a visibilidade da camada de postos e atualizar o conjunto de marcadores conforme a câmera do mapa se desloca.
  - Toque no marcador seleciona o posto e abre imediatamente o card de detalhes sem recarregar o mapa.
- **Card Detalhado (`FuelStationCard`):**
  - Componente de bottom sheet construído sobre o `HCard` do Novare Design System.
  - Cabeçalho com nome do posto, bandeira com `SquircleIcon`, endereço e distância em tempo real em relação ao usuário.
  - Tabela comparativa de combustíveis em grid com suporte a Gasolina Comum, Aditivada, Etanol e Diesel S10.
  - Termômetro de paridade com `StatusPill` verde/âmbar contextualizando a relação Etanol x Gasolina.
  - Ações diretas com botões Novare (`RumoPrimaryButton` para "Navegar até o posto" via `NavEngine` e `RumoSecondaryButton` para "Adicionar parada").
- **Sugestão Inteligente na Garagem (`AddFuelDialog` em `GarageScreen`):**
  - Ao abrir o diálogo de registro de abastecimento com GPS disponível, o app busca a cidade ou estado mais próximo via `FuelPriceRepository.getNearestCityStats`.
  - Exibe um chip interativo com a média recente de preço do litro (ex: *"Preço médio recente em Recife: R$ 5,82/L"*).
  - Um único toque no chip preenche o campo de preço por litro no formulário, agilizando o registro e prevenindo erros de digitação.

## Interface e Design System (Novare)

A interface do Rumo é desenvolvida em Jetpack Compose e adota os padrões do **Design System Novare**:

- **Paleta Semântica Novare**:
  - **Midnight Navy (Tema Escuro)**: otimizado para pilotagem noturna e ambientes de baixa luminosidade. Fundo principal azul-marinho profundo (`#0B111D`), superfícies em camadas tonais (`#141C2B`, `#1E2D44`), texto primário de alto contraste (`#F8FAFC`) e acentos funcionais em laranja (`#FF7A1A`), ciano (`#38BDF8`) e âmbar (`#F59E0B`).
  - **Clean Slate (Tema Claro)**: projetado para visibilidade sob luz solar direta em suporte de guidão. Fundo neutro arejado (`#F1F5F9`), superfícies claras contrastantes (`#FFFFFF`, `#E2E8F0`), texto escuro (`#0F172A`) e cores com contraste ajustado para superfícies claras (`#EA580C`, `#0284C7`).
- **Formas e Geometria**:
  - Cantos arredondados contínuos com `SquircleIcon` (squircle 44dp, raio 12dp), `HCard` (cantos 22dp), botões (16dp), campos de busca (14dp) e badges (pílula 50%/10dp), eliminando cantos pontiagudos ou quinas duras.
- **Componentes Base Unificados (`app.hunter.app.ui.Components`)**:
  - `HCard`: container com cantos arredondados de 22dp, fundo de superfície tonal e micro-borda suave (`outline` com opacidade 0.5f).
  - `SquircleIcon`: container quadrado arredondado (44dp, cantos 12dp) para ícones Font Awesome ou Material com fundo colorido.
  - `HeroMetricCard`: cartão hero para grandes instrumentos (hodômetro, resumo do rolê, autonomia) com suporte a ação contextual alinhada à direita.
  - `RumoSearchField`: campo de busca estilizado de 48dp com cantos de 14dp, área de toque acessível (36dp) e ícone Font Awesome integrado.
  - `RumoPrimaryButton`: botão de ação primária com altura de 54dp, cantos de 16dp, gradiente Novare (`#FF7A1A` -> `#EA580C`) e suporte a ícone e estado desabilitado.
  - `RumoSecondaryButton`: botão de ação secundária com altura de 50dp, outline tonal, cantos de 16dp e atenuação de 0.38f para texto e borda quando desabilitado.
  - `StatusPill`: pílula compacta de status/tendência com fundo colorido e tipografia destacada.
  - `RumoBadge`: badge compacto com cantos arredondados para identificadores contextuais (ex: "Você").
- **Ícones Vetoriais Font Awesome 6 (`app/src/main/res/drawable/fa_*.xml`)**:
  - Coleção vetorial em arquivos XML de recursos (`app/src/main/res/drawable/fa_*.xml`) com mais de 40 glifos de alta legibilidade para navegação, telemetria, controles e ações.
  - Cobre navegação (bússola, rota, velocímetro, camadas, postos), status da moto (combustível, bateria, chave inglesa, odômetro), social (amigos, capacete, grupo, sino de notificações) e ações gerais (busca, engrenagem, fechar, voltar).

## Pod (BLE)

Dispositivo `RE_DISP`, serviço `01FF0100-BA5E-F4EE-5CA1-EB1E5E4B1CE0`. O celular é cliente GATT e também expõe
um servidor GATT local. Handshake de retomada (`21 00` → hora → 2× ping) ou de pareamento novo (`21 01` + PIN);
watchdog de ~5 s (ping após 2 s ocioso, tela reenviada a cada 2 s). O protocolo vem do
[WazeTripper](https://github.com/jnsdias/wazetripper) (Apache-2.0) e foi validado apenas num Pod da Meteor 350.

## Rolê por perto (servidor em tempo real)

Único ponto do Rumo com servidor próprio de tempo real: `workers/nearby`, um Cloudflare Worker com Durable Objects
(uma `Celula` por quadrado de 1° x 1° para presença e encontros, uma `Conta` por pessoa para espera, bloqueios,
denúncias, marcas de amizade e suspensão). O app (pacote `app.hunter.nearby`, regras puras no `sync-core`) abre um
WebSocket por quadrado tocado pelo raio, autenticado com o ID token do Firebase; o Firestore não participa da
posição. Detalhes, protocolo, custo medido e modelo de ameaças em [ROLE-POR-PERTO.md](ROLE-POR-PERTO.md).

## Bonecos por perto

Com a conta logada, o servidor configurado, a localização permitida e o mapa (ou a navegação) na tela, o Rumo mostra **bonecos anônimos** de quem está por perto, de moto ou de carro, mesmo sem ninguém procurar rolê. Cada boneco mostra só o tipo de veículo, a posição desviada e o rumo (seta); nunca nome, modelo ou identificador de conta. Quem procura rolê e combina com você ganha o anel laranja; tocar abre o cartão do rolê (mesmo tipo de veículo e procurando) ou um cartão mínimo (tipo, distância aproximada, Bloquear, Denunciar). Desenho em [spec](superpowers/specs/2026-12-03-bonecos-por-perto-design.md); protocolo e servidor em [ROLE-POR-PERTO.md](ROLE-POR-PERTO.md) (seção "Bonecos por perto"); roteiro de teste em [TESTES-MANUAIS-BONECOS.md](TESTES-MANUAIS-BONECOS.md).

- **Desvio**: um único desvio de **50 a 100 m** por pessoa e por dia (HMAC do `uid`, da data e de `NEARBY_SECRET`), o mesmo do boneco, do rolê, do encontro e da posição gravada na denúncia. A posição real nunca sai do servidor.
- **Quando a pessoa some**: (1) **parada**: sem se afastar 30 m da posição de 5 min atrás (sem histórico, só depois de andar 30 m da primeira posição, para não aparecer em casa ao abrir o app); quem procura rolê ou está num encontro não some por isso; (2) **invisível**: sai da presença na hora, a lista nova vai a todos sem esperar os 2 s; (3) **sem sinal**: 2 min sem posição some das listas (a conexão não cai); (4) app fora do mapa, sem aceite da explicação, suspensão, kill switch ou limite de 500 (veja abaixo).
- **Invisível continua vendo**: a pessoa invisível segue com as conexões abertas e recebe os outros; a posição que ela manda serve só para a lista dela e nunca é publicada. Procurar rolê exige estar visível (o servidor responde `erro invisivel`; o app mostra "Ligue a visibilidade para procurar rolê"). "Agora não" na explicação deixa a pessoa invisível vendo os outros. Sair do invisível troca o id de sessão. Se ficar invisível durante um encontro, a pessoa continua no encontro até ele acabar (a busca de rolê para: a faixa e a folha do rolê mostram "Encontro em andamento. Você está invisível no mapa." em vez de "Procurando", sem lista de vizinhos nem propostas; `NearbyUiState.Procurando.encontroInvisivel`); uma proposta ainda sem participantes é cancelada.
- **Protocolo**: `{"t":"visivel","v":true|false}` marca a conexão como boneco (registro de presença só visível, mesma sessão do `procurar`); no máximo 1 `visivel` a cada 2 s por conexão (visível para invisível nunca espera). O leitor do tipo oposto é uma segunda conexão `ro=1` (moto e carro têm Celulas separadas) que só manda `posicao`, `bloquear` e `denunciar`. Compatibilidade: o app antigo contra o servidor novo recebe só quem procura rolê e ignora o campo `veiculo`, então desenha carros como moto; o app novo contra o servidor antigo recebe `mensagem_invalida` ao `visivel` e, se ela chega até 3 s depois do `visivel`, pausa os bonecos por 10 min sem aviso (tenta de novo a cada 10 min com o mapa na tela); os `nao_procurando` às posições de quem só tem boneco são reenviados no máximo 3 vezes por quadrado e 1 a cada 2 s (a contagem zera quando chega uma lista), para não virar um vai e vem de mensagens cobradas; a busca de rolê segue normal e, nas listas, `veiculo` ausente vale moto e `procurando` ausente vale verdadeiro. Por isso o servidor deve ser publicado **antes** do app.
- **Casa de publicação e histerese**: a pessoa publica (`visivel:true` e posição a cada 15 s andando a 10 km/h ou mais, 30 s devagar) em **um** quadrado, a "casa"; nos outros quadrados que o raio de 5 km toca (no máximo 4) só olha (`visivel:false`). A casa só troca quando a pessoa passa de 300 m da divisa (cada troca é um id de sessão novo). Leitor do tipo oposto em todos os quadrados do raio, posição a cada ~60 s ou 300 m. Perto de uma esquina de quadrados a pessoa abre até 1 + 3 + 4 conexões (no meio do quadrado, 1 + 1).
- **Dedupe 25 m**: boneco de Celulas diferentes, do mesmo veículo e a até 25 m viram um só (fica o que procura rolê, depois o do próprio tipo); bloquear qualquer cópia esconde o grupo. Duas pessoas realmente juntas no mesmo quadrado continuam duas; moto e carro nunca se juntam.
- **Custo**: são duas cotas diárias do plano gratuito, **requisições** e **duração**. (1) Requisições: cada `posicao` é uma mensagem cobrada (20 = 1 requisição); o leitor dobra aproximadamente as mensagens de quem está visível. Estimativa (não medida): 300 pessoas visíveis 1 h por dia a 15 s com um leitor cada = ~4.500 requisições/dia (4,5% do limite gratuito). O leitor tem o mesmo piso de 10 s do servidor, então a economia (60 s / 300 m) depende do app. A lista custa CPU do Durable Object (O(quem olha x alvos) por rodada de 2 s, com o desvio e a regra de parado resolvidos uma vez por rodada). (2) **Duração dos Durable Objects** (provavelmente a cota que acaba primeiro): 13.000 GB-s por dia grátis; cada Celula acordada conta 128 MB, então são só **~29 h de Celula acordada por dia** somando todas. Uma Celula com alguém conectado não hiberna de verdade: as posições (a cada 10 a 60 s) e as listas a cada 2 s a acordam, e o alarme de 30 s a acorda mesmo sem mensagem. Cada pessoa com o mapa aberto abre **pelo menos 2 Celulas** (a do seu tipo e a do tipo oposto pelo leitor; perto de esquina, até 8). Exemplo: 30 pessoas em quadrados diferentes com o mapa aberto 1 h por dia já somam ~60 h-Celula, o dobro da cota. Estourar a duração derruba o **Worker inteiro** até 00:00 UTC, incluindo o rolê por perto e os Avisos, não só os bonecos. Medir a "Duration" no painel (roteiro 17.3) antes de divulgar. (3) **Dados no aparelho**: quem olha **não tem teto** (o limite de 500 é só da presença; leitores e invisíveis não contam); cada lista de 60 bonecos tem ~8 KB e pode chegar a cada 2 s, até **~14 MB por hora por conexão** num quadrado cheio, e o leitor do tipo oposto dobra isso. No app, a animação de 2 s redesenha a fonte do mapa a ~15 quadros/s a cada lista nova.
- **Limites**: **500** pessoas com sinal por Celula (a 501ª recebe `cheio` e o app mostra "Muitas pessoas na região: você não aparece no mapa agora", tentando de novo em 60 s); lista de **60** bonecos, os mais próximos primeiro, num raio de **5 km** (quem procura rolê continua vendo quem procura até o raio do rolê).
- **Kill switch `BONECOS_LIGADO`** (`workers/nearby/wrangler.toml`, `[vars]`, padrão `"1"`): com `"0"`, `false`, `off` ou `nao`, `visivel:true` e a `posicao` de quem está só visível respondem `indisponivel`, os bonecos somem das listas e o leitor recebe lista vazia, sem republicar o app (o app pausa os bonecos por 10 min sem aviso e a busca de rolê segue). Mudar a variável no painel da Cloudflare ou no `wrangler.toml` e publicar o Worker (workflow `deploy-nearby`, só com a confirmação do dono). Atenção: mudar no painel **publica uma versão nova** do Worker (todas as conexões caem e reconectam, inclusive encontros em andamento), e o próximo `deploy-nearby` **sobrescreve** o valor do painel com o `"1"` do `wrangler.toml`; para manter desligado, mude também o `wrangler.toml`.
- **Privacidade (texto sugerido; já copiado para [POLITICA-DE-PRIVACIDADE.md](POLITICA-DE-PRIVACIDADE.md), mantenha os dois iguais)**: "Com o Rumo aberto no mapa, outras pessoas por perto (até 5 km) podem ver um boneco anônimo seu: tipo de veículo, uma posição aproximada, deslocada de 50 a 100 metros e a mesma durante o dia, e o sentido em que você anda. Não mostramos nome, foto, modelo nem identificador de conta, e quem está parado há cerca de 5 minutos deixa de aparecer. Você pode ficar invisível a qualquer momento pelo botão no mapa; invisível, você ainda vê os outros, mas não aparece. O servidor usa a posição exata só para decidir quem aparece para quem, mantendo-a apenas na memória e no estado temporário da conexão, e não a grava em banco; se você denunciar alguém, a posição aproximada de quem foi denunciado fica guardada com a denúncia. Você pode bloquear e denunciar qualquer boneco. O deslocamento é o mesmo durante todo o dia: quem souber onde você está de verdade num momento (por exemplo, num encontro ou vendo você) pode deduzi-lo e, até o fim do dia, saber a sua posição exata a partir do boneco."
- **Riscos conhecidos**: nos Avisos, o pino não mostra o sentido do aviso: quem vai no sentido oposto pode votar "não está mais" num aviso que vale só para o outro sentido (6 votos apagam o aviso); o desvio é **um só por pessoa e por dia**, então é descobrível: quem conhece a posição real da pessoa uma vez (no encontro, a menos de 1 km do ponto, a rota mostra a real; ou vendo a pessoa na rua) calcula o desvio e passa a ver a **posição real** do boneco dela no resto do dia; a posição desviada de 50 a 100 m também não impede a identificação de alguém que se conhece por perto (casa, trabalho), nem o cruzamento de várias observações ao longo do dia, apesar da regra de parado; sondar a borda dos 5 km só revela a posição desviada; quem está num encontro de outro quadrado, sem procurar e parado há 5 min, some do mapa; o bloqueio avisa na hora as Celulas (moto e carro) dos quadrados que o raio de 5 km de quem bloqueia toca; só as além desse raio (o rolê vai até 20 km) esperam a releitura de 5 min; perto de divisas pode haver boneco duplicado fora da regra de 25 m; quem olha não tem teto (leitores e invisíveis não contam no limite de 500), então a CPU, a duração e os dados de um quadrado cheio crescem com quem olha; o kill switch mudado no painel volta a `"1"` no próximo `deploy-nearby`; custo (requisições e duração em GB-s), dados móveis, CPU por quadrado e animação ainda **não medidos** em aparelho/produção; bitmaps, botão Invisível e layouts não foram vistos em tela por quem escreveu o código.

## Avisos de radar, lombada e travessia

Pacote `app.hunter.nav.perigos` (módulo `:navigation`, JVM puro, testado). Fonte: OpenStreetMap via Overpass (cobertura no Brasil
incompleta; sem radar móvel). `PerigoTags` mapeia tags para o enum `Perigo`; `OverpassPerigoSource` consulta por quadrado fixo de
0,1° (`TileId`) e `ArquivoPerigoCache` guarda um JSON versionado por quadrado (30 dias; vazio também; sem Room). O
`PerigoRepositorio` serializa as consultas (1 por vez, 2 s entre elas, recuo exponencial, espelho alternativo) e é alimentado pela mudança de
quadrado da posição (3x3) pela prévia de rota (10 primeiros quadrados da rota escolhida) e pela janela de ~25 km à frente na navegação, nunca pelo movimento do mapa. Espelhos: overpass-api.de, maps.mail.ru e kumi.systems, com pausa de 10 min para o que falhou; `remark` do Overpass é falha e não vai ao cache. A cada ~1 s o `PerigoMonitor`
(dentro do `TrackingService`, no fluxo de GPS que já existe) usa `PerigosAdiante`/`AvisadorDePerigos` (com rota: ao longo do traçado até
1,5 km a ≤30 m; sem rota: 600 m a ±35° do rumo) para falar pelo mesmo TTS e publicar o `AlertaPerigo` em `PerigoStatus` (cartão do mapa).
O mapa desenha a camada `hazards` (zoom 13+) a partir de uma fonte GeoJSON atualizada só quando os quadrados mudam. Interruptores por categoria
em Perfil (`PerigoPrefs`). Design completo: [spec](superpowers/specs/2026-11-24-radares-lombadas-design.md).

**Velocidade dos radares.** Só radar de velocidade (`RADAR` e `RADAR_DE_TRECHO`) mostra número. `rotuloVelocidadeDoRadar(PerigoPonto)` (puro, em `Perigo.kt`) devolve o limite como texto ("60") ou nulo (sem limite, limite inválido, semáforo com câmera, lombada e demais); no mapa o pino vira uma placa (disco branco de aro vermelho com o número, `perigoLimiteBitmap`), com imagem por (tipo, limite) registrada sob demanda no estilo (`perigoIconId(tipo, rotulo)`; poucos limites distintos, então poucas imagens) e sem número o pino é o de sempre. `textoLimiteDoRadar(AlertaPerigo)` (puro, em `AvisadorDePerigos.kt`) alimenta a linha em destaque do cartão: "Limite 60 km/h", "Média de 60 km/h" (trecho), "Limite desconhecido" (radar de velocidade sem limite) ou nenhuma linha. Voz e regras de alerta não mudam. Design: [spec](superpowers/specs/2026-12-02-velocidade-dos-radares-design.md).

## Dados do Pardal (radares, lombadas e pontos de atenção)

Fonte principal dos avisos de perigo; o Overpass vira reserva. Dados de [murkiriel/pardal](https://github.com/murkiriel/pardal) (base derivada do OpenStreetMap, ODbL 1.0; DNIT, PRF, ANTT, Inmetro, órgãos estaduais e municipais). Atribuição em Perfil > Avisos na estrada > Dados de radares e em `NOTICE-DADOS.md`. Design: [spec](superpowers/specs/2026-11-24-integracao-pardal-design.md).

- **Ordem das fontes por quadrado de 0,1°** (`PerigoRepositorio`): Pardal se **todas** as UFs cujo bbox toca o quadrado estão baixadas e **recentes (até 14 dias)**; senão cache do Overpass (30 dias); senão consulta ao Overpass. Nunca mistura as duas no mesmo quadrado (o Pardal já inclui o OSM). Estado não baixado ou vencido cai no Overpass sem o usuário notar. **Cobertura por fronteira**: o bbox de uma UF é grosseiro (o de SP cobre o sul de MG, o de GO contém o DF), então os bbox de TODAS as UFs do catálogo ficam em disco (`catalogo-bbox.json`, gravado a cada catálogo carregado) e `PardalSource.cobre` exige todas as UFs que tocam o quadrado; sem bbox conhecido (catálogo nunca carregado) não cobre nada. `PardalAtualizador.ufsPara` devolve todas as UFs que contêm o ponto e o gatilho baixa todas. **Reserva**: sem cache para o quadrado e com o Overpass falhando ou em recuo, o Pardal vale mesmo vencido (se a UF está em disco). Desligar o Pardal ou remover uma UF tira os quadrados do Pardal da memória e recarrega pelo caminho antigo (`aoPardalAtualizado`).
- **Frescor**: "recente" = baixado/renovado há até 14 dias (`PardalSource.RECENTE_MS`); o gatilho pede atualização quando passa de 7 dias (`PardalGatilho.VENCE_MS`), com no máximo uma verificação por UF por hora.
- **Formato em disco** (`PardalArmazenamento`, `files/pardal-v1/`): `<UF>.csv` (TSV nosso: id, tipo, lat, lon, limite, direção, sentido, fim lat/lon) e `<UF>.meta` (JSON: `artifact_built_at`, sha256 dos CSVs de origem, `baixadoEm`, contagens, bbox, sha256 e total do nosso csv). Escrita em temporários, relidos e só então renomeados; leitura tolerante (arquivo ruim = UF não baixada). `remover(uf)` apaga os arquivos da UF.
- **Download** (`PardalAtualizador`): lê `catalogo.json` (pequeno), compara `artifact_built_at` e sha256 com o `.meta` e só baixa `pardal-<UF>.zip` se mudou; zip lido em fluxo (limites, buracos etc. descartados), sha256 conferido contra o catálogo, um download por vez. Exige o bloco de radares no catálogo da UF. Teto de 60 MB **comprimidos** lidos da rede (medido em 24/11/2026: SP 10,5 MB, MG 11,2 MB, PE 1,6 MB, AC 0,16 MB) e de 20 MB descomprimidos só nas 3 entradas guardadas. Rede: redirecionamentos seguidos à mão, só https e só `github.com` / `*.githubusercontent.com`; `callTimeout` de 5 min no zip e 30 s no catálogo (limitado a 2 MB); cancelar a coroutine cancela a chamada. Recuo exponencial **por UF**. Fora do Wi-Fi (ou em Wi-Fi medido: `NET_CAPABILITY_NOT_METERED` ausente) sem permissão não toca a rede (nem catálogo nem HEAD). O catálogo carrega sem esperar a trava de download.
- **Gatilhos** (`PardalGatilho`, montado em `PardalGraph`): mudança de quadrado de 0,1° da posição (todas as UFs cujo bbox contém o ponto; cada UF é verificada no máximo 1 vez por hora, o que também pega o Wi-Fi que voltou), prévia/início de rota (todas as UFs da rota) e "Atualizar agora"/"Escolher estados" no Perfil. Só com `pardalAtivo`, alguma categoria ligada e fora da economia de dados do sistema. Por padrão só Wi-Fi (`pardalSoWifi`). Os gatilhos **automáticos** fora do Wi-Fi não perguntam nada: esperam a próxima oportunidade. Só a ação **manual** publica um `pedido` (lista de UFs, soma dos bytes conhecidos) e a raiz do app mostra "Usar dados móveis para baixar ...?" (nunca navegando ou gravando); confirmar baixa todas as UFs do pedido. Toque repetido na mesma UF não duplica o download.
- **Sentido**: `direction_deg` do Pardal vale como sentido de verdade (`PerigoPonto.sentido`); aviso só se o rumo estiver a até 60° dele. OSM continua valendo só como eixo. Confirmado no README do Pardal: `direction_deg` é o "rumo do trânsito que o radar fiscaliza" (não para onde a câmera aponta), então não há inversão. Radar de trecho sem `direction_deg` usa o rumo entrada→fim com tolerância de 100° e fala "média de X km/h" ("acima da média" quando a velocidade passa). Linha de CSV com número de campos diferente do cabeçalho é descartada.
- **Privacidade**: o app só baixa arquivos públicos de estado inteiro (catálogo e zips do GitHub Releases) e não envia posição: a UF é escolhida localmente pelo bbox do catálogo. O servidor vê só o que qualquer download HTTPS expõe (IP, `User-Agent` com a versão do app). Com o Pardal baixado, o Overpass deixa de receber consultas por posição naquelas UFs. O app não republica o banco.

## Sugestões de lugares do rolê

Dentro do rolê em grupo (seção "Amigos e rolê"), a tela do rolê sugere onde comer, beber e passear dentro do alcance
do grupo, e o mapa mostra os mesmos lugares como pinos. Sem servidor próprio e sem conta extra: a fonte é o
OpenStreetMap via Overpass. Desenho completo na
[spec](superpowers/specs/2026-11-30-sugestoes-de-lugares-do-role-design.md); roteiro de teste em
[TESTES-MANUAIS-LUGARES.md](TESTES-MANUAIS-LUGARES.md).

- **`:navigation`, pacote `app.hunter.nav.lugares`** (JVM puro, testado): `Lugar.kt` (`TipoLugar` comida, bebida ou
  passeio; `FaixaPreco` `$`, `$$`, `$$$`; `Lugar`, `LugarComDistancia`), `LugarTags.kt` (classifica pelas etiquetas do
  OSM e só aceita lugar com nome; `faixasAceitas`, `menorOrcamento`, `filtrarOrdenar` por distância),
  `LugarOverpass.kt` (`OverpassLugarSource`: espelhos, pausa e `Retry-After` como a fonte dos perigos; consulta
  `amenity`, `tourism`, `leisure`, `natural` e `historic` com `["name"]` e `out center tags`), `LugarCache.kt`
  (`ArquivoLugarCache`) e `LugarRepositorio.kt` (`centroDoGrupo`, `quadradosNoRaio`, `carregar`).
- **`:app`**: `social/LugaresDoRoleViewModel` (estados `SEM_ALCANCE`, `SEM_ORCAMENTO`, `SEM_POSICAO`, `CARREGANDO`,
  `OK`, `VAZIO`, `ERRO`, `OFFLINE`), `ui/LugaresSection`/`LugarCard` (lista na tela do rolê), `ui/LugarMarkers` e
  `HunterMap` (camada de pinos; o cartão do lugar fica sobre o mapa).
- **Fluxo**: o centro é a média das posições ao vivo dos amigos que aceitaram o rolê e a do próprio aparelho (só a sua, se não houver amigo ao vivo); o raio é o
  alcance do rolê, ampliado por "Ver mais longe" em passos de 25, 50, 100 km e o alcance. O repositório varre os
  quadrados de 0,1° que tocam o círculo, do centro para fora, um por vez, com intervalo mínimo e recuo exponencial
  após falha; cada quadrado novo publica um resultado parcial (a lista cresce enquanto carrega). Cache válido não vai
  à rede. Erro ou offline mostra "Tentar de novo".
- **Filtro de preço**: pelo menor orçamento do rolê, para ninguém ficar de fora: abaixo de R$ 120 só `$`; de 120 a
  300 `$` e `$$`; a partir de 300 todas. A faixa é estimada pelo tipo de lugar (não é preço real); o horário de
  funcionamento é só o texto cru do OSM.
- **Cache `lugares-v1`**: arquivos `lugares-v1/{ix}_{iy}.json` na pasta de arquivos do app (`filesDir`, não a de cache), um por quadrado de 0,1°,
  versionados, gravados de forma atômica e válidos por 30 dias; arquivo corrompido ou de outra versão vale como
  ausente. Sem Room. Nada é removido automaticamente (arquivos vencidos só são sobrescritos quando o quadrado é buscado de novo). Sem rede ou em recuo, usa o cache mesmo vencido e o estado fica `OFFLINE` ("Sem conexão", mostra
  o último dado).
- **Pinos no mapa**: aparecem na aba Mapa enquanto um rolê está aberto (persistem ao trocar da aba Amigos, que cobre o mapa), e não durante navegação ou gravação; tocar num pino abre o cartão sobre o mapa com "Ir até lá",
  que abre a prévia da rota até o lugar.
- **Privacidade**: para o Overpass vai só o retângulo do quadrado de 0,1° (caixa de coordenadas arredondada); nunca a
  posição exata, o id do rolê, os orçamentos ou quem participa. Nada é enviado ao Firebase nem ao servidor do rolê
  por perto.
- **Limites**: a cobertura do OpenStreetMap é incompleta (lugar real pode faltar e o dado pode estar velho); alcance
  grande significa muitos quadrados, por isso a busca é progressiva, só amplia por ação do usuário e é cancelável.

## Proxy do Overpass

Servidor intermediário entre o app e o Overpass, para o app não depender dos servidores públicos (que limitam e caem).
Cloudflare Worker em `workers/overpass-proxy`, publicado pelo workflow `deploy-overpass-proxy.yml`; passo a passo do dono em
[OVERPASS-PROXY.md](OVERPASS-PROXY.md). Desenho em [spec](superpowers/specs/2026-11-30-proxy-overpass-design.md).

- **Rota**: `GET /v1/{perigos|lugares}/{ix}/{iy}`, quadrado de 0,1° dentro do Brasil; devolve o JSON cru do Overpass.
  Só há consultas fixas (iguais às do app), sem consulta livre e sem segredo ou token.
- **Armazém**: um Durable Object com SQLite por quadrado (`ARMAZEM`/`ArmazemTile`; a Cache API não guarda nada em
  `workers.dev`). Cópia fresca por 24 h (perigos) ou 7 dias (lugares) responde na hora; vencida, o Worker pergunta aos
  espelhos (overpass-api.de, maps.mail.ru, overpass.kumi.systems, nessa ordem; o que falha fica de lado 10 min) e guarda a
  resposta. Se todos falham, devolve a cópia antiga de até 30 dias; sem nada, 502. O cabeçalho `x-rumo-origem` diz
  `cache`, `fresco` ou `antigo`. Valor acima de ~1,9 MB (quadrado muito denso) é servido mas não guardado. A gravação
  roda fora do caminho da resposta (`ctx.waitUntil`).
- **Cota**: a cota gratuita da Cloudflare (100.000 requisições/dia de Worker, mais limites de Durable Objects) é da conta
  toda, dividida com os outros Workers; cada pedido custa 1 de Worker e 1 a 2 de Durable Object. Sem cota, o app cai nos
  servidores públicos e o Rolê por perto fica "indisponível" até 00:00 UTC.
- **Lado do app** (`app.hunter.nav.overpass`, módulo `:navigation`): `ProxyOverpass` (cliente, uma instância para perigos
  e lugares), `PerigoProxyOuEspelhos` e `LugarProxyOuEspelhos` (fontes compostas, ligadas no `HunterApp`). O app tenta o
  proxy primeiro; falha de rede, HTTP ruim (exceto 404, quadrado fora do Brasil, que só leva aquele quadrado aos servidores públicos), JSON inválido ou `remark` põe o proxy de lado por 5 min e a consulta cai nos
  servidores públicos como antes. Cancelar a coroutine não conta como falha. O endereço vem de
  `BuildConfig.OVERPASS_PROXY_URL` (propriedade Gradle `overpassProxyUrl`, a variável `OVERPASS_PROXY_URL` do repositório
  no `release.yml`); vazio ou que não seja http(s) = proxy desligado.
- **Privacidade**: o proxy recebe só os índices inteiros do quadrado de 0,1° (nunca a posição exata, o rolê ou a conta);
  é o mesmo dado que já ia ao Overpass. A resposta é pública e igual para todos.
- **O que o dono precisa fazer**: publicar o Worker (push na `main` ou *Run workflow*; segredos `CLOUDFLARE_API_TOKEN` e
  `CLOUDFLARE_ACCOUNT_ID`), criar a variável `OVERPASS_PROXY_URL` e gerar uma release. Sem isso o app usa os servidores
  públicos direto.

## Desempenho da navegação

Plano em `docs/superpowers/plans/2026-12-02-pacote-de-desempenho-da-navegacao.md`.

- **Progresso inicial**: ao confirmar a rota, `HunterViewModel.commitNavigation` calcula `progressoInicial` (função pura em `navigation`, `ProgressoInicial.kt`) com a última posição conhecida e já publica o primeiro progresso em `NavStatus`; a tela não fica vazia até o serviço entrar. Sem posição ou com rota inválida, nada é publicado e vale o primeiro ponto do serviço.
- **Ordem no serviço**: o laço do `TrackingService` entrega cada ponto por `RoteadorDePontos` na ordem navegação, avisos e só então gravação (banco), para que a gravação lenta não atrase a instrução na tela.
- **Fonte de rede só para navegar**: durante a navegação o `LocationSource` também aceita a posição de rede e a última posição conhecida (primeiro fix mais rápido, e quando o GPS fica mudo). Esses pontos saem com `TrackPoint.apenasNavegacao = true` e o roteador nunca os grava: a viagem gravada continua só com GPS.
- **Rota em duas etapas**: `carregarRotasEmDuasEtapas` (`PreviaDeRotas.kt`) pede primeiro só a rota principal (0 alternativas) e a publica; depois pede 2 alternativas em segundo plano e as anexa. Falha das alternativas é silenciosa (fica só a principal); com parada intermediária (`via`) não há alternativas.
- **Limites do Http de rotas**: `NavServices.router` usa leitura de 15 s e 2 tentativas (antes: leitura 25 s e 3 tentativas), reduzindo o tempo e o número de tentativas para não esperar uma conexão presa por muito tempo.
- **Descarte por idade**: ponto `apenasNavegacao` (rede/última posição conhecida) com mais de 10 s (`elapsedRealtimeNanos` vs. relógio do aparelho; sem o campo, idade desconhecida = descarta) é descartado em `RoteadorDePontos` antes de navegação, avisos e gravação; pontos de GPS normais nunca são descartados por idade.
- **Medição**: logs `Log.d` com a tag `RumoMed` (só tempos em ms, sem posição) no app: "iniciar navegacao -> primeiro progresso", "pedido de rota -> principal" e "-> alternativas". Os módulos puros não usam `android.util.Log`. Roteiro em `docs/TESTES-MANUAIS-NAVEGACAO.md` (seção 7).

## Limite de velocidade da via

Plano em `docs/superpowers/plans/2026-12-02-limite-de-velocidade-da-via.md`.

- **Fluxo**: a cada nova rota com a navegação ativa (mudança de `routeVersion`), o `BuscaDeLimites` (no `TrackingService`) chama `ValhallaClient.limites`, que consulta o `/trace_attributes` do Valhalla com a geometria da rota e devolve `LimitesDaRota` (intervalos em metros ao longo da rota com o `speed_limit` de cada via). O resultado vai para `NavStatus.limites` e a `MapScreen` mostra o selo `LimiteSelo`, vermelho quando a velocidade passa do limite + 5 km/h. Sem aviso por voz nesta versão.
- **Fatias**: a geometria é dividida em fatias de até 1000 pontos (`PONTOS_POR_FATIA`) e ~100 km (`METROS_POR_FATIA`; o servidor público recusa traço acima de 200 km), cada uma repetindo o último ponto da anterior. Os índices de forma das arestas não são usados (referem-se à forma do servidor): cada aresta é posicionada pelo `edge.length` acumulado desde o início da fatia, normalizado para a distância da fatia; soma que diverge mais de 15% (ou aresta sem comprimento) deixa a fatia desconhecida.
- **Publicação progressiva**: `limites` chama `aoProgresso` após cada fatia com os intervalos acumulados e o `BuscaDeLimites` publica cada parcial (versão velha descartada); trecho ainda não buscado fica sem selo.
- **Falha silenciosa**: fatia que falha (rede, servidor, forma inválida) deixa aquele trecho sem limite; se nenhuma fatia traz limites o resultado é nulo. Erros nunca derrubam a navegação nem mostram aviso; só o cancelamento é propagado. Limite ausente ou 0 é "desconhecido": mostra-se o estimado pela classe da via e, sem estimativa, o selo some.
- **Versão da rota**: o resultado é publicado com a `routeVersion` da rota que o originou e `NavStatus.setLimites` descarta versão velha; uma nova rota (recálculo) cancela a busca anterior e dispara outra, então o selo nunca mostra limites de uma rota antiga.
- **Fonte**: o limite vem do OpenStreetMap via Valhalla e pode divergir da placa real (veja o roteiro em `docs/TESTES-MANUAIS-NAVEGACAO.md`, seção 8).
- **Limite estimado**: quando a via não tem `speed_limit` no mapa, `LimitesDaRota.estimadoEm` devolve um valor deduzido da classe da via (`ValhallaClient` guarda a classe por intervalo). `limiteParaSelo` prefere o real e cai no estimado, devolvendo `LimiteExibido(kmh, estimado)`; o selo mostra "~N" com borda tracejada e o estimado nunca é considerado excesso (`excedeu(kmh, limite.takeIf { !estimado })`). Sem real nem classe, o selo some.
- **Layout da navegação em paisagem (arranjo C)**: em paisagem navegando, `MapScreen` usa `NavTopoPaisagem` (faixa no topo, com folga de 72 dp à direita e largura máxima de 640 dp; a pílula do encontro fica abaixo dela), `NavPilulaVelocidade` (embaixo à esquerda: velocidade 34 sp + `LimiteSelo` de 46 dp) e `NavBotoesPaisagem` (embaixo à direita: Mudo/Voz e Encerrar de 40 dp, com `ConfirmStopDialog`). O selo flutuante não é desenhado nesse modo, o `PerigoCard` sobe para ~96 dp (acima da pílula) e o botão de centralizar fica acima dos botões. Retrato continua com `NavBannerCompact`, `NavBarCompact` e o selo flutuante.

## Avisos da comunidade

Quem está na estrada avisa **blitz, acidente, buraco, obstáculo na pista e via alagada** e os outros veem o pino no mapa, votam "Ainda está aqui" ou "Não está mais" e, navegando, ouvem o aviso. Desenho: [spec](superpowers/specs/2026-12-03-avisos-da-comunidade-design.md); contrato completo do servidor em [ROLE-POR-PERTO.md](ROLE-POR-PERTO.md) (seção "Avisos da comunidade"); roteiro de teste em [TESTES-MANUAIS-AVISOS.md](TESTES-MANUAIS-AVISOS.md).

**Onde roda.** No servidor `rumo-nearby` (`workers/nearby`), em um Durable Object `Avisos` por quadrado de 1° x 1° (o mesmo `cellId` do rolê), com um registro por aviso no storage SQLite do DO. A cota de criação e a de votos ficam na `Conta` (uma por pessoa, vale para todos os quadrados). Nada no Firestore, sem servidor nem variável novos (usa `NEARBY_URL`). No app: `navigation` (`app.hunter.nav.avisos`: `AvisoComunitario`, `AvisoNaVoz`, JVM puro), `app` (`app.hunter.app.avisos`: `AvisosClient`, `AvisosViewModel`, `AvisosRegras`; UI em `AvisarSheet`, `AvisoCard`, `AvisoIcons`, camada `avisos-symbol` do `HunterMap`) e a voz em `app.hunter.nav.perigos`.

**Contrato.** `GET /avisos?cell=<lat>:<lon>` (ETag por pessoa, `304` sem corpo), `POST /avisos {tipo, lat, lon, rumo?}` e `POST /avisos/<id>/voto {voto, lat, lon}`, todos com `Authorization: Bearer <ID token do Firebase>`. O aviso volta como `{id, tipo, lat, lon, criadoEm, confirmadoEm, sim, nao, meuVoto, rumo}`, **sem nenhum `uid`**. **Rumo**: ao criar, o app manda o rumo do aparelho (0..359) só andando a 10 km/h ou mais (`rumoParaEnviar`); parado, devagar ou sem rumo, omite o campo. O servidor devolve `rumo` inteiro 0..350 em múltiplos de 10 ou `null`; o app lê como `AvisoComunitario.rumo` (ausente, `null` ou fora de 0..359 viram `null`), então app antigo e servidor antigo continuam funcionando (o servidor antigo ignora o campo e não devolve rumo: tudo fala nos dois sentidos). O id é `<lat>:<lon>:<16 hex>` e leva o quadrado, então o voto vai ao DO do quadrado do aviso. Erros do cliente (`AvisosClient`): `Longe` (422), `Espera` (429, com `Retry-After`), `Suspenso` (403), `SemSessao` (401 persistente) e `Falha` (inclui `503 indisponivel`, tratado como falha **temporária**, nunca como espera).

**Ciclo de vida.** Validade contada do último "sim" (ou da criação): blitz 3 h, acidente 3 h, obstáculo 6 h, via alagada 12 h, buraco 14 dias. Só um "sim" **novo** de uma pessoa renova; repetir o mesmo "sim" (inclusive o autor criando de novo no mesmo ponto) é idempotente: não renova, não grava e não gasta cota. O autor conta como um "sim". **6 ou mais** pessoas diferentes em "não" apagam o aviso na hora (5 mantém); trocar de "não" para "sim" tira a pessoa da conta. Expirado ou desmentido nunca sai no `GET` nem aceita voto; o alarme do DO varre a cada 10 min. Voto só com a posição da pessoa a menos de 2 km do aviso (`422 longe`; no app, os botões ficam desligados com "Chegue perto para confirmar", regra `podeVotar`). Criar um aviso do mesmo tipo a até 150 m de outro ativo no quadrado vira um "sim" nele (sem pino duplicado, resposta `existente:true`, sem gastar a cota de criação).

**Limites de taxa (na `Conta`).** Criar: 1 a cada 60 s e 10 por hora por pessoa. Votar: **20 por minuto por pessoa**, só quando o voto muda algo. Excedeu: `429 espera`, que o app mostra como "Muitos avisos seguidos. Tente de novo em ...". Conta suspensa: `403`, não cria nem vota (a leitura segue livre). `Conta` sem resposta em 3 s: `503 indisponivel` (falha fechada, só em escrita).

**Polling no app.** `AvisosViewModel` busca a cada **60 s**, **só com o mapa visível ou a navegação ativa** (`MapScreen.mapaVisivel`; com outra aba por cima e sem navegação, o polling para e a lista em memória fica para a volta). A área é um **raio de 20 km** ao redor do aparelho (ou do centro da tela com o mapa solto) e, **navegando com rota, também a rota à frente**: `pontosDaRotaAdiante` amostra o traçado a cada 1 km até **30 km** adiante da posição na rota, e `quadradosParaBusca(lat, lon, raio, rotaAdiante)` põe primeiro o quadrado do aparelho, depois os da rota na ordem em que ela entra neles, e por fim os demais do raio, do mais perto ao mais longe. Sempre no máximo **4 quadrados** por rodada; sem rota (ou fora da navegação), só o raio, como antes. Quem sai da área é esquecido junto com o ETag. Cache só em memória, ETag por quadrado e por pessoa (`If-None-Match`; `304` não reprocessa). Sem rede ou sem sessão, mantém a lista e liga `desatualizado`: os pinos ganham o anel cinza e o cartão avisa "Sem atualização agora: mostrando o último recebido". Sair da conta limpa tudo; um resultado de escrita que chega depois de `limpar()` é descartado (contador de geração). O pino também ganha o anel cinza quando o último "sim" passou de metade da validade.

**Voz.** Nova categoria `CategoriaPerigo.COMUNIDADE` ("Avisos da comunidade"), **ligada por padrão**, interruptor em Perfil > Avisos na estrada (chave `perigo_comunidade`). O `AvisosViewModel` publica a lista em `PerigoStatus.definirComunidade`, e o `PerigoMonitor` (no `TrackingService`) a junta aos perigos fixos só com a categoria ligada, reaproveitando `PerigosAdiante`/`AvisadorDePerigos` e o mesmo TTS (Voz/Mudo da navegação). Falam **só durante a navegação com rota**, para avisos a até **40 m da rota à frente**, nunca para os atrás nem sem rota. Aviso **com rumo** (vira `PerigoPonto.direcaoGraus`) só fala se o sentido do traçado ali difere **menos de 90°** do rumo de quem avisou (`PerigosAdiante.vale`), então a pista oposta de via dupla não fala; aviso **sem rumo** fala nos dois sentidos, como antes (quem passa pode votar "não está mais"). Distâncias: blitz 800 e 300 m, acidente 500 m, obstáculo 300 m, buraco 150 m, via alagada 300 m. Aviso **vencido por validade** (relógio do aparelho contra `confirmadoEm` + validade, a cada passada do monitor) não fala nem aparece no cartão `PerigoCard`. Os pinos do mapa vêm só da lista do `AvisosViewModel` (o `perigosNoMapa` nunca recebe avisos), então não há pino duplicado.

**Riscos e limites conhecidos.**
- Trote e spam: mitigados por login, cota de criação e de votos, duplicata a 150 m, voto só até 2 km e suspensão da `Conta`; sem moderação manual no v1.
- A validade (3 h para blitz etc.) é palpite; ajustar com o uso. Cobertura vazia no início: botão sem nenhum pino, sem aviso falso.
- Aviso **sem rumo** (criado parado, abaixo de 10 km/h, sem rumo do GPS, por app antigo ou antes do servidor novo): na pista oposta pode falar (aceito). Com rumo, o limite de 90° usa o sentido do traçado; uma via que cruza em ângulo agudo perto da rota ainda pode falar.
- Na rota, só os quadrados até 30 km à frente entram na busca (no máximo 4); um aviso além disso só aparece ao chegar mais perto. Rota que passa por mais de 3 quadrados novos nesse trecho (raro: um quadrado tem ~111 km) fica com os primeiros.
- Aviso **desmentido** pelos votos com o polling parado (mapa fora da tela, ex.: navegando com a tela apagada) **pode tocar até vencer**, porque a voz usa a última lista recebida; só a validade a descarta.
- Perto da divisa de quadrado pode sobrar um aviso duplicado (inofensivo, ambos expiram). `GET` devolve no máximo 300 avisos por quadrado (os de confirmação mais recente).
- O storage do quadrado tem teto de 1000 avisos (ao criar com ele cheio saem antes os vencidos e desmentidos e depois os ativos de confirmação mais antiga); o `GET` lê tudo do quadrado.
- Custo: até 4 `GET` por minuto por usuário ativo (um por quadrado, no máximo 4; tipicamente 1 ou 2), ou seja, até 240 por hora (tipicamente 60 a 120); com muitos usuários exigirá reduzir a frequência ou passar a push por WebSocket.
- O relógio do aparelho define "há N min" e o vencimento; relógio muito errado distorce ambos.
- Layout do botão "Avisar", do cartão e dos ícones só foi conferido pelo código, não em aparelho: validar com o roteiro de teste.
- **Publicação**: o servidor (workflow `deploy-nearby`, migração `v2`) precisa estar publicado **antes** do app; o app antigo não conhece os avisos; o novo sem o servidor novo mostra "Não foi possível enviar o aviso. Tente de novo." ao avisar e a lista fica desatualizada (pinos como antigos).

## Serviços externos

| Serviço | Uso |
|---|---|
| OpenFreeMap | Tiles vetoriais e estilos (claro e escuro) |
| Valhalla (valhalla1.openstreetmap.de) | Rotas para moto, com alternativas e paradas; limites de velocidade da via (`/trace_attributes`) |
| Photon (photon.komoot.io) | Busca de endereços e lugares |
| Overpass | Lugares do rolê (comida, bebida e passeios; só o retângulo do quadrado de 0,1°), postos de combustível (`amenity=fuel`) sob demanda e radares, lombadas e travessias de trem (cache por quadrado de 0,1°, 30 dias) |
| Cloudflare Workers + Durable Objects (plano gratuito), `workers/overpass-proxy` | Proxy do Overpass: guarda por quadrado as respostas de perigos e lugares; o app cai nos servidores públicos se ele falhar |
| Pardal (GitHub Releases) | Catálogo e zips por estado de radares, lombadas e pontos de atenção (arquivos públicos, baixados no Wi-Fi e guardados no aparelho); reserva: Overpass |
| Dados Abertos ANP / GitHub Releases | Série histórica de preços de combustíveis compactada (`anp-fuel-latest.json.gz`) |
| Cloudflare Workers + Durable Objects (plano gratuito), `workers/nearby` | Rolê por perto: posições aproximadas, encontros, bloqueios e denúncias em tempo real; avisos da comunidade (blitz, acidente, buraco, obstáculo, via alagada) |
| Firebase (Authentication + Firestore, plano gratuito) | Conta, sincronização e amigos/rolê, só quando o `google-services.json` está no build; sem Storage nem Functions |

Todos são gratuitos e de uso justo; para uso intenso, hospede o seu próprio Valhalla e Photon.

## Testes

Mais de 450 testes unitários na JVM (mais os testes das regras do Firestore, no emulador): vetores reais do protocolo do Pod, motor de navegação percorrendo uma rota
real, respostas reais gravadas das APIs, estatísticas de viagem, combustível, manutenção, lembretes, hodômetro, mesclagem e motor de sincronização, regras de conta,
paridade energética de combustíveis (`FuelParityMath`), parser de payload da ANP, migração Room v3 -> v4 (`Migration3To4`), resolução em 3 níveis do repositório
de postos e componentes visuais do mapa, card de detalhes e tela de garagem.
Rodam no CI a cada push.
