# Sugestões de lugares do rolê — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ao abrir um rolê com alcance calculado, listar e mostrar no mapa lugares (comida, bebida, passeios) do OpenStreetMap que cabem no menor orçamento do grupo, dentro do alcance sugerido.

**Architecture:** Lógica pura e rede no módulo `navigation` (novo pacote `app.hunter.nav.lugares`, reaproveitando `Http`, `TileId`, espelhos do Overpass e o padrão de cache em arquivo dos perigos). O app orquestra por rolê num ViewModel próprio, mostra a lista em `RoleDetailScreen` e uma camada no `HunterMap`. Tudo local: sem Worker, sem Firestore.

**Tech Stack:** Kotlin, kotlinx.serialization, coroutines/Flow, Compose, MapLibre, JUnit.

**Spec:** `docs/superpowers/specs/2026-11-30-sugestoes-de-lugares-do-role-design.md` (inclui a seção "Decisões de detalhe").

## Global Constraints

- Textos de tela em português do Brasil; faixa sempre rotulada "estimada"; nunca preço exato.
- Só rede para o Overpass (espelhos de `OverpassPerigoSource.ESPELHOS`); enviar só retângulo de `TileId` (0,1°, 4 casas), nunca a posição exata. Um quadrado por vez; falha de espelho/`remark` = falha.
- Cache em arquivo (`lugares-v1/{ix}_{iy}.json`, escrita atômica, versão no conteúdo, corrompido = ausente), validade `VALIDADE_CACHE_MS` (30 dias). Não usar Room.
- Só lugares com `name`. Menor orçamento ignora membros sem valor; sem nenhum valor, sem sugestões.
- Faixas aceitas pelo menor orçamento M: M < 120 → `$`; 120 ≤ M < 300 → `$`,`$$`; M ≥ 300 → `$`,`$$`,`$$$`.
- Raio inicial 25 km, "ver mais longe": 25 → 50 → 100 → alcance do rolê (nunca passa do alcance); máximo 40 sugestões exibidas (as mais próximas do conjunto já buscado).
- Horário: só o texto cru de `opening_hours`; não filtrar por aberto/fechado.
- Commits sem `.github/workflows/*` junto de código do app. Testes: `./gradlew.bat :navigation:test` e `:app:testDebugUnitTest` (usar `JAVA_HOME` do Android Studio JBR; rodar em segundo plano, é lento).
- Não tocar no `VeiculoUi.kt` nem em arquivos de rolê por perto/Pod.

## Review Focus

- Orçamento exatamente nos limites (119,99 / 120 / 299,99 / 300) escolhe a faixa certa.
- Rolê sem alcance, sem orçamentos ou sem nenhuma posição: mostra o motivo, não lista vazia muda nem erro.
- Overpass fora do ar / `remark`: cai no cache vencido ou mostra "sem conexão", sem travar nem repetir sem recuo.
- Resposta com elemento sem `name`, só `way`/`relation` (usa `center`), coordenadas fora do raio: ignora ou posiciona certo sem quebrar.
- Alcance enorme (200 km) com um só tile: nunca dispara centenas de consultas de uma vez.

---

### Task 1: Modelo, classificação e filtro (puro)

**Files:**
- Create: `navigation/src/main/kotlin/app/hunter/nav/lugares/Lugar.kt`
- Create: `navigation/src/main/kotlin/app/hunter/nav/lugares/LugarTags.kt`
- Test: `navigation/src/test/kotlin/app/hunter/nav/lugares/LugarTagsTest.kt`

**Interfaces:**
- Produces:
  - `enum class TipoLugar { COMIDA, BEBIDA, PASSEIO }`
  - `enum class FaixaPreco(val rotulo: String) { BARATO("$"), MEDIO("$$"), CARO("$$$") }`
  - `data class Lugar(val id: String, val nome: String, val lat: Double, val lon: Double, val tipo: TipoLugar, val faixa: FaixaPreco, val horario: String?)`
  - `fun classificar(tags: Map<String, String>): Pair<TipoLugar, FaixaPreco>?` (null = não interessa ou sem `name`)
  - `fun faixasAceitas(menorOrcamento: Double): Set<FaixaPreco>`
  - `fun menorOrcamento(orcamentos: List<Double?>): Double?` (ignora nulos e ≤ 0; null se nada sobra)
  - `fun filtrarOrdenar(lugares: List<Lugar>, centroLat: Double, centroLon: Double, raioKm: Double, aceitas: Set<FaixaPreco>, tipo: TipoLugar?, limite: Int = 40): List<LugarComDistancia>` com `data class LugarComDistancia(val lugar: Lugar, val distanciaKm: Double)`; distância por Haversine; só dentro do raio; ordem crescente de distância.

- [ ] **Step 1: Write the failing tests** em `LugarTagsTest`: `fast_food` → (COMIDA, BARATO); `restaurant` simples → (COMIDA, MEDIO); `restaurant` + `cuisine=steak_house` → CARO; `cafe` → (COMIDA, BARATO); `bar` → (BEBIDA, MEDIO); `tourism=viewpoint` → (PASSEIO, BARATO); `leisure=park` → BARATO; `tourism=museum` sem `fee` → MEDIO e com `fee=no` → BARATO; `tourism=theme_park` → CARO; `historic=memorial` com nome → null e `historic=castle` com nome → PASSEIO; qualquer um sem `name` → null; `faixasAceitas` nos limites 119.99/120/299.99/300; `menorOrcamento(listOf(null, 150.0, 80.0, 0.0))` = 80.0 e `listOf(null)` = null; `filtrarOrdenar` corta por raio, ordena por distância, respeita `tipo` e `limite`.
- [ ] **Step 2: Run** `./gradlew.bat :navigation:test --tests "*LugarTagsTest*"` — Expected: FAIL (símbolos não existem).
- [ ] **Step 3: Implement** os tipos e funções acima nos dois arquivos. `historic` aceito: `castle|monument|ruins|fort|archaeological_site|church|building`. `restaurant` com `cuisine` em `steak_house|sushi|japanese|french|italian_fine` ou `price_range`/`charge` alto → CARO.
- [ ] **Step 4: Run** o mesmo comando — Expected: PASS.
- [ ] **Step 5: Commit** `feat(lugares): modelo, classificacao por etiqueta e filtro por orcamento`.

---

### Task 2: Fonte Overpass e cache em arquivo

**Files:**
- Create: `navigation/src/main/kotlin/app/hunter/nav/lugares/LugarOverpass.kt`
- Create: `navigation/src/main/kotlin/app/hunter/nav/lugares/LugarCache.kt`
- Test: `navigation/src/test/kotlin/app/hunter/nav/lugares/LugarOverpassTest.kt`
- Test: `navigation/src/test/kotlin/app/hunter/nav/lugares/LugarCacheTest.kt`

**Interfaces:**
- Consumes: `Http`, `HttpFailure`, `OverpassRemark`, `TileId`, `VALIDADE_CACHE_MS`, `OverpassPerigoSource.ESPELHOS`/`PAUSA_ESPELHO_MS` (padrão de espelhos copiado, ver `PerigoOverpass.kt`), `classificar` (Task 1).
- Produces:
  - `interface LugarSource { suspend fun buscar(tile: TileId): List<Lugar> }`
  - `class OverpassLugarSource(http: Http, espelhos: List<String> = OverpassPerigoSource.ESPELHOS, agora: () -> Long = System::currentTimeMillis) : LugarSource` com `companion fun consulta(t: TileId): String` e `fun parse(json: String): List<Lugar>`
  - `data class LugarQuadrado(val buscadoEm: Long, val lugares: List<Lugar>) { fun valido(agora: Long): Boolean }`
  - `interface LugarCacheStore { fun ler(tile: TileId): LugarQuadrado?; fun gravar(tile: TileId, q: LugarQuadrado) }` e `class ArquivoLugarCache(raiz: File) : LugarCacheStore`

- [ ] **Step 1: Write the failing tests.** Overpass: `consulta` contém o bbox com 4 casas e as etiquetas `amenity`, `tourism`, `leisure`, `natural`, `historic`, com `out center`; `parse` de uma resposta gravada (um `node` restaurante, um `way` parque com `center`, um nó sem `name`, um `historic=memorial`) devolve só os 2 primeiros com tipo/faixa certos e `horario` do `opening_hours`; resposta com `remark` lança `OverpassRemark`; primeiro espelho falha e o segundo responde (usa o segundo). Cache: gravar e ler devolve o mesmo; arquivo corrompido e versão diferente = null; `valido` fora de ±30 dias = false; quadrado vazio também é guardado.
- [ ] **Step 2: Run** `./gradlew.bat :navigation:test --tests "*Lugar*"` — Expected: FAIL.
- [ ] **Step 3: Implement** seguindo `PerigoOverpass.kt` e `PerigoCache.kt` (mesmo esquema de espelhos com pausa de 10 min, `ignoreUnknownKeys`, escrita atômica, pasta `lugares-v1`). `id` = `"${type}/${id}"` do OSM. Ponto de `way/relation` vem de `center`.
- [ ] **Step 4: Run** o mesmo comando — Expected: PASS.
- [ ] **Step 5: Commit** `feat(lugares): fonte Overpass e cache em arquivo`.

---

### Task 3: Repositório e orquestração por rolê

**Files:**
- Create: `navigation/src/main/kotlin/app/hunter/nav/lugares/LugarRepositorio.kt`
- Create: `app/src/main/kotlin/app/hunter/app/social/LugaresDoRoleViewModel.kt`
- Test: `navigation/src/test/kotlin/app/hunter/nav/lugares/LugarRepositorioTest.kt`
- Test: `app/src/test/kotlin/app/hunter/app/social/LugaresDoRoleViewModelTest.kt`

**Interfaces:**
- Consumes: Task 1 e 2; `NoReach`, `Member.budget`, `RolePlanner.plan` (sync-core); posições ao vivo dos participantes que aceitaram (já existem para o mapa de amigos: localizar em `SocialViewModel`/`MapScreen` o fluxo de `LiveLocation` por uid e expor ao novo ViewModel; só amigos que compartilham aparecem, o resto é ignorado) e a posição do próprio aparelho.
- Produces:
  - `class LugarRepositorio(source: LugarSource, cache: LugarCacheStore, agora: () -> Long)` com `suspend fun carregar(centroLat: Double, centroLon: Double, raioKm: Double, offline: Boolean = false): ResultadoLugares` (quadrados do centro para fora, um por vez; cache válido não vai à rede; falha usa cache vencido; sem nada = erro) e `sealed interface ResultadoLugares { Ok(lugares: List<Lugar>, incompleto: Boolean); Erro }`.
  - `fun centroDoGrupo(posicoes: List<Pair<Double, Double>>, propria: Pair<Double, Double>?): Pair<Double, Double>?` (média; vazio → própria; nada → null).
  - `data class LugaresUi(val estado: EstadoLugares, val itens: List<LugarComDistancia>, val raioKm: Double, val podeAmpliar: Boolean, val tipo: TipoLugar?, val menorOrcamento: Double?)` e `enum class EstadoLugares { SEM_ALCANCE, SEM_ORCAMENTO, SEM_POSICAO, CARREGANDO, OK, VAZIO, ERRO, OFFLINE }`.
  - `class LugaresDoRoleViewModel` com `val ui: StateFlow<LugaresUi>`, `fun atualizar(members: List<Member>, plan: RolePlan, posicoes: List<Pair<Double, Double>>, propria: Pair<Double, Double>?)`, `fun ampliar()`, `fun filtrar(tipo: TipoLugar?)`. Refaz a busca só se o centro andou > 2 km do último buscado ou o orçamento/alcance mudou. Passos de raio 25/50/100/alcance.

- [ ] **Step 1: Write the failing tests.** Repositório: cache válido não chama a fonte; quadrados pedidos em ordem de proximidade ao centro e só os que tocam o círculo; falha da fonte com cache vencido devolve `Ok(incompleto=true)`; falha sem cache devolve `Erro`; nunca mais que um quadrado em andamento. ViewModel: `NoReach.NO_BUDGETS` → `SEM_ORCAMENTO`; sem alcance → `SEM_ALCANCE`; nada de posição → `SEM_POSICAO`; orçamentos 150 e null → menor 150 → faixas `$`/`$$`; `ampliar` vai 25→50→100→alcance e `podeAmpliar` falso no alcance; mover o centro 1 km não refaz a busca, 3 km refaz; alcance 200 km no primeiro carregamento busca só até 25 km (conta chamadas à fonte). `centroDoGrupo` com 2 posições, vazio com própria, nada.
- [ ] **Step 2: Run** `./gradlew.bat :navigation:test --tests "*LugarRepositorio*"` e `:app:testDebugUnitTest --tests "*LugaresDoRole*"` — Expected: FAIL.
- [ ] **Step 3: Implement** repositório e ViewModel; quadrados do raio por varredura de `TileId.de` numa grade em volta do centro, ordenados pela distância do centro do quadrado ao centro do grupo, descartando os que ficam fora do círculo.
- [ ] **Step 4: Run** os mesmos comandos — Expected: PASS.
- [ ] **Step 5: Commit** `feat(lugares): repositorio e orquestracao por role`.

---

### Task 4: Lista na tela do rolê

**Files:**
- Modify: `app/src/main/kotlin/app/hunter/app/ui/RoleScreens.kt` (`RoleDetailScreen`: nova seção após o alcance sugerido)
- Create: `app/src/main/kotlin/app/hunter/app/ui/LugaresSection.kt`
- Modify: `app/src/main/kotlin/app/hunter/app/MainActivity.kt` (ligar o `LugaresDoRoleViewModel` ao rolê aberto e à rota "ir até lá")
- Test: `app/src/test/kotlin/app/hunter/app/ui/LugaresTextosTest.kt`

**Interfaces:**
- Consumes: `LugaresUi` e `LugaresDoRoleViewModel` (Task 3).
- Produces: `@Composable fun LugaresSection(ui: LugaresUi, onFiltro: (TipoLugar?) -> Unit, onAmpliar: () -> Unit, onIr: (Lugar) -> Unit, onSelecionar: (Lugar) -> Unit, modifier: Modifier = Modifier)`; `fun textoDoEstado(e: EstadoLugares, ui: LugaresUi): String` (puro, testável); `fun rotuloFaixa(f: FaixaPreco): String` = `"$$ estimado"` etc. `RoleDetailScreen` ganha o parâmetro `lugares: @Composable () -> Unit` ou os mesmos callbacks, sem quebrar os parâmetros existentes.

- [ ] **Step 1: Write the failing test** `LugaresTextosTest`: texto de cada `EstadoLugares` (SEM_ORCAMENTO reutiliza a mensagem de `NoReach.NO_BUDGETS` do planejador; VAZIO: "Nada encontrado no alcance"; OFFLINE: "Sem conexão. Mostrando o último dado carregado."; OK mostra "Faixa de preço estimada para o menor orçamento do grupo: R$ X"), `rotuloFaixa(MEDIO)` = "$$ estimado", aviso de cobertura incompleta do OpenStreetMap presente no estado OK.
- [ ] **Step 2: Run** `./gradlew.bat :app:testDebugUnitTest --tests "*LugaresTextos*"` — Expected: FAIL.
- [ ] **Step 3: Implement** a seção: chips de filtro (Todos/Comida/Bebida/Passeios), cartões (nome, tipo, `$`-estimado, distância em km, horário cru se houver, botão "Ir até lá" → rota existente do veículo ativo), botão "Ver mais longe" quando `podeAmpliar`, estados de carregando/vazio/erro/offline. Seguir o estilo de `ParticipantCard`.
- [ ] **Step 4: Run** o teste e `:app:compileDebugKotlin` — Expected: PASS, compila.
- [ ] **Step 5: Commit** `feat(lugares): secao de sugestoes na tela do role`.

---

### Task 5: Camada no mapa

**Files:**
- Modify: `app/src/main/kotlin/app/hunter/app/ui/HunterMap.kt` (parâmetro `lugares`, fonte/camada/ícones por tipo, toque), seguindo `perigos-src` (`SRC_PERIGOS`, `perigosFeatures`, imagens por tipo)
- Modify: `app/src/main/kotlin/app/hunter/app/ui/MapScreen.kt` (passar a lista quando um rolê está aberto)
- Create: `app/src/main/kotlin/app/hunter/app/ui/LugarMarkers.kt` (bitmap por `TipoLugar`)
- Test: `app/src/test/kotlin/app/hunter/app/ui/LugarMarkersTest.kt`

**Interfaces:**
- Consumes: `LugarComDistancia`, `TipoLugar` (Task 1), lista do `LugaresDoRoleViewModel`.
- Produces: `fun lugarIconId(t: TipoLugar): String` (`"lugar-comida"`, `"lugar-bebida"`, `"lugar-passeio"`); `fun lugaresFeatures(itens: List<LugarComDistancia>): FeatureCollection` com propriedades só `icon` e `id` (sem texto no mapa, como os perigos); `HunterMap(..., lugares: List<LugarComDistancia> = emptyList(), onLugarClick: (String) -> Unit = {})`. O toque abre o mesmo cartão da lista (mesmo `id`).

- [ ] **Step 1: Write the failing test** `LugarMarkersTest`: `lugarIconId` distinto por tipo; `lugaresFeatures` de 3 itens gera 3 pontos com `icon` e `id` certos e lista vazia gera coleção vazia.
- [ ] **Step 2: Run** `./gradlew.bat :app:testDebugUnitTest --tests "*LugarMarkers*"` — Expected: FAIL.
- [ ] **Step 3: Implement** a camada abaixo dos pinos de posto e acima do fundo, sem interferir nos toques existentes; ligada só quando há rolê aberto e itens; ícones desenhados em bitmap como `perigoBitmap`.
- [ ] **Step 4: Run** o teste e `:app:compileDebugKotlin` — Expected: PASS, compila.
- [ ] **Step 5: Commit** `feat(lugares): camada de sugestoes no mapa`.

---

### Task 6: Docs, roteiro de teste e release

**Files:**
- Modify: `docs/ARQUITETURA.md` (seção "Sugestões de lugares")
- Create: `docs/TESTES-MANUAIS-LUGARES.md`
- Modify: `CHANGELOG.md`, `README.md` (uma linha em recursos)

**Interfaces:** nenhuma (documentação).

- [ ] **Step 1: Write** o roteiro de teste manual: rolê com 2 orçamentos (80 e 250) → só `$`; subir o menor para 150 → `$$` aparece; sem orçamento → mensagem; modo avião → cache e "sem conexão"; "Ver mais longe" amplia; toque no pino abre o cartão; "Ir até lá" traça a rota; moto e carro iguais.
- [ ] **Step 2: Update** ARQUITETURA, CHANGELOG (nova versão), README.
- [ ] **Step 3: Run** `./gradlew.bat :navigation:test :sync-core:test :app:testDebugUnitTest` (segundo plano) — Expected: tudo passa.
- [ ] **Step 4: Commit** `docs(lugares): arquitetura, roteiro de teste e changelog`. Publicar (push em `main` e verificação do release) só com o OK do dono, como nas versões anteriores.
