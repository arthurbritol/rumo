# Avisos de perigo da comunidade Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Usuários logados avisam blitz, acidente, buraco, obstáculo e via alagada; todos por perto veem no mapa, confirmam ("ainda está aqui") ou desmentem ("não está mais"); o aviso some com 6 desmentidos ou ao expirar; a voz avisa ao se aproximar.

**Architecture:** Um Durable Object `Avisos` por quadrado de 1° x 1° no Worker `workers/nearby` (HTTP + ID token do Firebase, sem WebSocket), com a cota de criação global na `Conta` já existente. No app: modelo puro no módulo `navigation`, cliente HTTP no módulo `app`, UI no mapa e integração com o avisador de voz.

**Tech Stack:** Cloudflare Workers/Durable Objects (JS, `node --test`, vitest-pool-workers), Kotlin, Compose, MapLibre, kotlinx.serialization.

**Spec:** `docs/superpowers/specs/2026-12-03-avisos-da-comunidade-design.md`

## Global Constraints

- Valores do spec, literais: tipos `blitz`, `acidente`, `buraco`, `obstaculo`, `alagamento`; validade sem novo "sim": blitz 3 h, acidente 3 h, obstáculo 6 h, alagamento 12 h, buraco 14 dias (cada "sim" renova tudo); some com **6 ou mais** votantes distintos em "não"; duplicata: mesmo tipo ativo a menos de **150 m** no mesmo quadrado vira voto "sim"; voto só a menos de **2 km** (422 `longe`); criação: **1 por 60 s e 10 por hora** por pessoa, global pela `Conta` (429 `espera`); `GET` devolve no máximo **300** (maior `confirmadoEm` primeiro) e suporta ETag/304; id `<lat>:<lon>:<16 hex>` (quadrado inteiro do `cellId`); varredura de expirados a cada 10 min por alarme.
- Resposta nunca contém `uid`; conta suspensa (`Conta /suspensao`) não escreve (403); token inválido 401; quadrado fora do Brasil/malformado 404 (mesma regra `CELL_RE`/`cellNoBrasil` de `index.js`).
- Voz: blitz 800 e 300 m; acidente 500 m; obstáculo 300 m; buraco 150 m; alagamento 300 m; só avisos a até 40 m da rota à frente; categoria "Avisos da comunidade" ligada por padrão, com interruptor nas configurações.
- Polling do app: 60 s, com ETag, no máximo 4 quadrados por vez, estado só em memória.
- Textos em português. Commits terminam com `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`. Nada em `.github/workflows/*` no mesmo commit de app/servidor. **Não dar push nem publicar** (o dono confirma).
- Build do app: `export JAVA_HOME="C:\\Program Files\\Android\\Android Studio\\jbr"`; módulo `navigation` é JVM puro (`:navigation:test`), `app` usa `:app:testDebugUnitTest`; Gradle em background se lento; nunca `gradlew --stop`. Servidor: em `workers/nearby`, `npm test` e `npm run test:int`.

## Review Focus

- Voto do mesmo uid duas vezes (e troca de voto sim↔não): conta cada pessoa uma vez; trocar de "não" para "sim" tira o "não".
- 6º "não" remove; 5 "não" mantém; autor conta como "sim" e pode trocar.
- Aviso expirado nunca sai no `GET`, mesmo antes da varredura.
- Posição inválida (NaN, string, fora do Brasil) ou `tipo` inválido nunca derruba o servidor nem cria aviso.
- Corpo gigante ou JSON malformado: 400 sem exceção.
- App sem rede, 304, 401 e 429: nenhuma exceção chega à UI; pinos antigos permanecem marcados como antigos.
- Voto do usuário a mais de 2 km: botão desligado com explicação (e o servidor recusa mesmo assim).

---

### Task 1: Servidor — DO `Avisos`, rotas e cota na `Conta`

**Files:**
- Create: `workers/nearby/src/avisos-regras.js` (regras puras), `workers/nearby/src/avisos.js` (DO `Avisos`), `workers/nearby/test/avisos-regras.test.js`, `workers/nearby/test/avisos.test.js`, `workers/nearby/test/int/avisos.int.test.js`
- Modify: `workers/nearby/src/index.js` (export `Avisos`, rotas `/avisos`), `workers/nearby/src/conta.js` (rota interna `/cota-aviso`, no padrão de `/cota-denuncia`), `workers/nearby/wrangler.toml` (binding `AVISOS`, migração `v2` com `new_sqlite_classes = ["Avisos"]`), `docs/ROLE-POR-PERTO.md` (seção "Avisos da comunidade")

**Interfaces:**
- Produces (regras puras, ES modules): `TIPOS` (array dos 5), `VALIDADE_MS` (objeto tipo→ms), `LIMITE_NAO = 6`, `RAIO_DUPLICATA_M = 150`, `RAIO_VOTO_M = 2000`, `MAX_POR_CELULA = 300`; `ativo(aviso, agora): boolean`; `registrarVoto(aviso, uid, voto, agora): aviso` (puro; guarda votos por uid em `votos: {uid: "sim"|"nao"}`; renova `confirmadoEm` só em "sim"; autor entra como "sim" na criação); `desmentido(aviso): boolean`; `visao(aviso, uid): {id,tipo,lat,lon,criadoEm,confirmadoEm,sim,nao,meuVoto}` (sem uid de ninguém).
- Produces (HTTP, todas com `Authorization: Bearer <ID token>`): `GET /avisos?cell=<la>:<lo>` → `200 {avisos:[visao...]}` + `ETag`; `If-None-Match` igual → `304`. `POST /avisos` `{tipo,lat,lon}` → `201 {aviso}` (ou `200 {aviso, existente:true}` quando virou voto na duplicata); erros `400 tipo_invalido|posicao_invalida|mensagem_invalida`, `403 suspenso`, `404`, `429 espera`. `POST /avisos/<id>/voto` `{voto,lat,lon}` → `200 {aviso}` (ou `{removido:true}` no 6º "não"), `404 inexistente`, `422 longe`.
- Produces (interno `Conta`): `POST /cota-aviso?uid=<uid>` → `{ok:true}` ou `{ok:false, espera:<segundos>}`; janelas 60 s e 10/hora com relógio injetável nos testes, como a cota de denúncia.

- [ ] **Step 1: Testes das regras puras** (`avisos-regras.test.js`), com `now` injetado: `ativo` expira por tipo nos limites exatos (3 h, 6 h, 12 h, 14 d; um "sim" renova); `registrarVoto` conta pessoa uma vez, troca sim↔não, 5 "não" mantém e 6 "não" `desmentido`; `visao` não contém `uid` nem `votos` em chaves (inspecionar o JSON); validação de `tipo` e de coordenadas (NaN, string, fora do Brasil) devolve erro sem lançar.
- [ ] **Step 2:** `npm test` em `workers/nearby`; deve falhar (módulos inexistentes).
- [ ] **Step 3:** Implementar `avisos-regras.js` com as assinaturas acima.
- [ ] **Step 4: Testes do DO e do roteador** (`avisos.test.js`, `node --test`, DO simulado como em `conta.test.js`/`index.test.js`) e integração (`avisos.int.test.js`, vitest, como `celula.block.int.test.js`): criação, listagem com ETag/304, duplicata a 150 m vira voto (e a 151 m cria outro), voto longe 422, remoção no 6º "não", expirado fora do `GET` mesmo antes do alarme, limite 300 (ordem por `confirmadoEm`), `429` pela cota da `Conta` (60 s e 10/h), conta suspensa 403 nas escritas mas `GET` livre, token ausente/inválido 401, JSON malformado e corpo >2 KB 400, quadrado fora do Brasil 404, id de quadrado diferente do de quem vota roteia ao DO do id.
- [ ] **Step 5:** Implementar `avisos.js` (DO `Avisos`: armazenamento SQLite do DO; um registro por aviso; alarme a cada 10 min varre expirados e desmentidos; criação chama `Conta` `/cota-aviso` e `/suspensao`), rotas em `index.js` (mesma verificação de token do `/ws`, `x-rumo-*` do cliente apagado, uid reservado `INDICE_UID` recusado), `/cota-aviso` em `conta.js`, binding e migração em `wrangler.toml`.
- [ ] **Step 6:** `npm test` e `npm run test:int` completos; passam.
- [ ] **Step 7:** Documentar em `docs/ROLE-POR-PERTO.md` (contrato, regras, limites) e commit `feat(avisos): servidor dos avisos da comunidade (DO Avisos, rotas e cota)`.

### Task 2: App — modelo puro e cliente HTTP

**Files:**
- Create: `navigation/src/main/kotlin/app/hunter/nav/avisos/AvisoComunitario.kt`, `navigation/src/test/kotlin/app/hunter/nav/avisos/AvisoComunitarioTest.kt`, `app/src/main/kotlin/app/hunter/app/avisos/AvisosClient.kt`, `app/src/test/kotlin/app/hunter/app/avisos/AvisosClientTest.kt`

**Interfaces:**
- Produces (`navigation`, puro): `enum class TipoAviso(val id: String, val nome: String, val limiaresM: IntArray)` com `BLITZ("blitz","Blitz",[800,300])`, `ACIDENTE("acidente","Acidente",[500])`, `BURACO("buraco","Buraco",[150])`, `OBSTACULO("obstaculo","Obstáculo na pista",[300])`, `ALAGAMENTO("alagamento","Via alagada",[300])` e `fromId(id): TipoAviso?`; `enum class Voto { SIM, NAO }`; `data class AvisoComunitario(val id: String, val tipo: TipoAviso, val lat: Double, val lon: Double, val criadoEmMs: Long, val confirmadoEmMs: Long, val sim: Int, val nao: Int, val meuVoto: Voto?)`; `fun AvisoComunitario.antigo(agoraMs: Long): Boolean` (último "sim" além de metade da validade do tipo; validades como no Global Constraints); `fun quadradosParaBusca(lat: Double, lon: Double, raioKm: Double): List<String>` (ids `"la:lo"`, máx. 4, no formato do servidor).
- Produces (`app`): `class AvisosClient(baseUrl: String, tokenProvider: suspend (forceRefresh: Boolean) -> String?, http: OkHttpClient)` com `suspend fun listar(cell: String): ResultadoLista` (`Novo(avisos, etag)`, `NaoMudou`, `Falha(motivo)`), `suspend fun criar(tipo: TipoAviso, lat: Double, lon: Double): ResultadoEscrita`, `suspend fun votar(id: String, voto: Voto, lat: Double, lon: Double): ResultadoEscrita`; `ResultadoEscrita` = `Ok(aviso: AvisoComunitario?, removido: Boolean, existente: Boolean)` | `Longe` | `Espera` | `Suspenso` | `SemSessao` | `Falha(motivo)`. Mesmo padrão de token de `NearbyClient` (renova uma vez em 401). Nunca lança por falha de rede.

- [ ] **Step 1: Testes** (`navigation`): `fromId` para os 5 e inválido; `antigo` nos limites por tipo; `quadradosParaBusca` perto da divisa devolve até 4 ids e dentro do quadrado 1. (`app`) com servidor falso (`MockWebServer` se já usado no projeto; senão `OkHttpClient` com interceptor): `listar` 200→`Novo` com ETag, 304→`NaoMudou`, 401→renova token uma vez e `SemSessao` se persistir, 500→`Falha`; `criar` 201/200 existente/429→`Espera`/403→`Suspenso`; `votar` 422→`Longe`, resposta `removido:true`; nenhuma exceção por rede caída.
- [ ] **Step 2:** `:navigation:test` e `:app:testDebugUnitTest --tests "*Avisos*"`; falham.
- [ ] **Step 3:** Implementar modelo e cliente; parse com `kotlinx.serialization` (`ignoreUnknownKeys`).
- [ ] **Step 4:** Suítes completas dos dois módulos passam; commit `feat(avisos): modelo e cliente dos avisos da comunidade`.

### Task 3: App — botão Avisar, pinos no mapa e cartão de votos

**Files:**
- Create: `app/src/main/kotlin/app/hunter/app/avisos/AvisosViewModel.kt` (ou estado dentro do `HunterViewModel`, seguindo o padrão do `NearbyViewModel`), `app/src/main/kotlin/app/hunter/app/ui/AvisarSheet.kt`, `app/src/main/kotlin/app/hunter/app/ui/AvisoCard.kt`, ícones dos 5 tipos (drawables vetoriais ou bitmaps como `PerigoIcons.kt`), testes das regras puras de estado
- Modify: `app/src/main/kotlin/app/hunter/app/ui/MapScreen.kt` (botão "Avisar" e cartão), `app/src/main/kotlin/app/hunter/app/ui/HunterMap.kt` (camada de pinos), onde `BuildConfig.NEARBY_URL` já é lido (`NearbyViewModelFactory.kt`) para criar o `AvisosClient`

**Interfaces:**
- Consumes: `AvisosClient`, `AvisoComunitario`, `TipoAviso`, `Voto`, `quadradosParaBusca` (Task 2).
- Produces: `class AvisosViewModel` com `val avisos: StateFlow<List<AvisoComunitario>>`, `val mensagem: SharedFlow<String>`, `fun iniciarPolling(centro: () -> Pair<Double,Double>?)` / `fun parar()`, `fun avisar(tipo: TipoAviso, lat: Double, lon: Double)`, `fun votar(id: String, voto: Voto, lat: Double, lon: Double)`; função pura testável `fun podeVotar(distanciaM: Double?): Boolean` (verdadeiro só com posição e a menos de 2000 m) e `fun textoTempo(agoraMs: Long, desdeMs: Long): String` ("agora", "há N min", "há N h", "há N d").

- [ ] **Step 1: Testes puros**: `podeVotar` (null, 1999, 2000, 2001), `textoTempo` nos limites, e estado do ViewModel com cliente falso: polling guarda último resultado, `NaoMudou` mantém lista, falha mantém lista anterior (e marca como antiga), `avisar` com `Existente` mostra "Esse aviso já existia, confirmado", `Espera`/`Suspenso`/`SemSessao` viram mensagens em português.
- [ ] **Step 2:** `:app:testDebugUnitTest --tests "*Aviso*"`; falham.
- [ ] **Step 3:** Implementar ViewModel e funções puras. Botão "Avisar" no mapa (só com `NEARBY_URL` configurada e conta logada, no mapa livre e em navegação; desligado sem posição, com explicação); `AvisarSheet` com cinco botões grandes (um toque = envia, fecha, mostra "Aviso enviado"); primeira vez mostra uma explicação única (guardada em preferências) de que o aviso fica visível para todos por perto, sem nome; pinos por tipo na camada do mapa, com anel cinza quando `antigo`; `AvisoCard` ao tocar: tipo, tempo (`textoTempo`), "N confirmaram", botões "Ainda está aqui"/"Não está mais" (desligados com "Chegue perto para confirmar" quando `podeVotar` for falso), voto atual marcado, e a distância usa a posição do aparelho. O cartão não pode sobrepor o `PerigoCard`/pílula (siga as folgas de `MapScreen.kt` da navegação em paisagem).
- [ ] **Step 4:** Suíte completa e `:app:assembleDebug` passam; commit `feat(avisos): botao Avisar, pinos e cartao de votos`.

### Task 4: App — voz e categoria "Avisos da comunidade"

**Files:**
- Modify: `navigation/src/main/kotlin/app/hunter/nav/perigos/Perigo.kt` (nova `CategoriaPerigo.COMUNIDADE` e entradas do `Perigo` para os 5 tipos, com os limiares do Global Constraints), `app/src/main/kotlin/app/hunter/app/perigos/PerigoPrefs.kt` (chave `perigo_comunidade`), `app/src/main/kotlin/app/hunter/app/ui/ProfileScreen.kt` (interruptor e ícone), pontos de ligação ao `PerigoMonitor`/`AvisadorDePerigos` (investigar onde o monitor recebe os `PerigoPonto`)
- Test: `navigation/src/test/kotlin/app/hunter/nav/perigos/` (novo teste da regra "a 40 m da rota à frente" e dos limiares), testes de prefs existentes

**Interfaces:**
- Consumes: `AvisoComunitario`, `TipoAviso` (Task 2); estado `avisos` do `AvisosViewModel` (Task 3).
- Produces: `fun AvisoComunitario.comoPerigoPonto(): PerigoPonto` (mapeia `TipoAviso` para a entrada correspondente de `Perigo`; id estável `"a:<id>"`; sem direção) e `fun avisoNaRotaAFrente(...)` (ou reuso da regra de rota à frente que o avisador já usa) que só aceita aviso a até 40 m da rota à frente. Os avisos da comunidade alimentam o avisador de voz, **não** a camada de pinos de `PerigosNoMapa` (os pinos vêm da Task 3).

- [ ] **Step 1: Testes**: mapeamento dos 5 tipos para os limiares do Global Constraints; aviso a 39 m da rota entra e a 41 m não; aviso atrás do usuário não toca; categoria `COMUNIDADE` ligada por padrão e respeitando o interruptor; `CategoriaPerigo.values()` ainda cobre os `when` exaustivos (compila).
- [ ] **Step 2:** Rodar `:navigation:test` e `:app:testDebugUnitTest`; falham.
- [ ] **Step 3:** Implementar; garantir que os pinos de radar/lombada e a lista de "perigos à frente" não ganhem duplicatas dos avisos da comunidade (os pinos próprios são da Task 3).
- [ ] **Step 4:** Suítes e `:app:assembleDebug` passam; commit `feat(avisos): voz e interruptor dos avisos da comunidade`.

### Task 5: Docs, roteiro de teste manual e CHANGELOG

**Files:**
- Modify: `ARQUITETURA.md`, `docs/TESTES-MANUAIS-NAVEGACAO.md` (ou roteiro novo `docs/TESTES-MANUAIS-AVISOS.md`), `CHANGELOG.md`, `docs/ROLE-POR-PERTO.md` (se faltar algo da Task 1)

**Interfaces:** nenhuma.

- [ ] **Step 1:** `ARQUITETURA.md`: seção "Avisos da comunidade" (onde roda, contrato, ciclo de vida, polling, voz, limites e riscos do spec). Roteiro manual: criar cada tipo, aparecer em segundo aparelho, "ainda está aqui", 6 desmentidos, voto a mais de 2 km, expiração, sem rede, conta suspensa, interruptor de voz. `CHANGELOG.md`: entrada "Não lançado" no estilo das anteriores, avisando que o servidor deve ser publicado antes do app.
- [ ] **Step 2:** `git diff --stat` conferido; commit `docs: avisos da comunidade (arquitetura, roteiro de teste e changelog)`.
