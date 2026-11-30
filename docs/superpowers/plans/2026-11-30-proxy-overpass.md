# Proxy do Overpass — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Um Worker do Cloudflare que serve as buscas de perigos e de lugares do Overpass com espelhos, cache e cópia antiga, e o app usando-o com volta automática aos servidores públicos.

**Architecture:** Worker novo `workers/overpass-proxy` (JS, `node --test`, estilo do `workers/traffic-proxy`); no app, uma fonte composta `ProxyOuEspelhos` no módulo `navigation` que tenta o proxy e cai para as fontes de espelhos atuais.

**Tech Stack:** Cloudflare Workers (Cache API), JavaScript ESM, `node --test`; Kotlin, coroutines, JUnit; GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-11-30-proxy-overpass-design.md` (inclui "Decisões de detalhe").

## Global Constraints

- Rota do Worker: `GET /v1/{perigos|lugares}/{ix}/{iy}`; qualquer outro caminho/método (exceto HEAD) → 404/405; índices inteiros do quadrado de 0,1° (`sul = iy/10 - 90`, `oeste = ix/10 - 180`, retângulo `%.4f`), dentro de `BRAZIL = { south: -34.0, north: 6.0, west: -74.5, east: -33.5 }`.
- Consultas do Worker idênticas, caractere a caractere, às de `PerigoOverpass.consulta` e `LugarOverpass.consulta` (ler os dois arquivos Kotlin e copiar as strings); sem consulta livre.
- Espelhos, nesta ordem: `https://overpass-api.de/api/interpreter`, `https://maps.mail.ru/osm/tools/overpass/api/interpreter`, `https://overpass.kumi.systems/api/interpreter`; 8 s por espelho, ~22 s no total; 429/502/504, timeout e JSON com `remark` = falha; espelho que falhou fica de lado 10 min (em memória do isolado).
- Cache (Cache API): fresca 24 h (`perigos`) / 7 dias (`lugares`); antiga 30 dias. Ordem: fresca → espelhos → antiga → 502 `no-store`. Só grava 200 com JSON válido, sem `remark`, com `elements` lista.
- Resposta 200: corpo do Overpass inalterado, `content-type: application/json`, `access-control-allow-origin: *`, `x-rumo-origem: fresco|cache|antigo`.
- App: `BuildConfig.OVERPASS_PROXY_URL` vazio = proxy desligado (tudo como hoje); app ignora `x-rumo-origem`; proxy que falhou fica de lado 5 min (relógio injetável); `Http` atual do app: conexão 6 s, leitura 25 s, 1 tentativa.
- Mudanças em `.github/workflows/*` sempre em commit separado do código do app/Worker. Não tocar em `VeiculoUi.kt`. Textos em pt-BR. Testes: `npm test` em `workers/overpass-proxy`; `./gradlew.bat :navigation:test` (JAVA_HOME do Android Studio JBR, em segundo plano).
- Publicar o Worker e criar a variável do repositório `OVERPASS_PROXY_URL` são ações do dono; push/release só com confirmação.

## Review Focus

- Índices inválidos (negativos, decimais, fora do Brasil, gigantes) e caminhos estranhos não chegam ao Overpass.
- Resposta do Overpass com `remark`, JSON quebrado ou sem `elements` nunca é cacheada nem entregue como boa.
- Todos os espelhos fora do ar com cópia antiga: entrega a antiga; sem cópia: 502 e o app cai nos espelhos.
- Proxy fora do ar/lento no app: a busca ainda termina pelos espelhos dentro do tempo atual, sem repetir a cada quadrado (proxy de lado 5 min).
- URL do proxy vazia ou mal formada: app idêntico ao de hoje.

---

### Task 1: Worker `overpass-proxy`

**Files:**
- Create: `workers/overpass-proxy/wrangler.toml` (`name = "rumo-overpass"`, `main = "src/index.js"`, `compatibility_date = "2026-01-01"`, `workers_dev = true`), `workers/overpass-proxy/package.json` (`"type": "module"`, `"scripts": {"test": "node --test \"test/*.test.js\""}`), `workers/overpass-proxy/src/index.js`, `workers/overpass-proxy/src/consultas.js`
- Test: `workers/overpass-proxy/test/index.test.js`, `workers/overpass-proxy/test/consultas.test.js`

**Interfaces:**
- Produces:
  - `consultas.js`: `export function bbox(ix, iy): string` (`"sul,oeste,norte,leste"` com `%.4f`, ponto decimal); `export function consulta(tipo: 'perigos'|'lugares', ix: number, iy: number): string`; `export const ESPELHOS: string[]`; `export const BRAZIL`; `export function tileNoBrasil(ix, iy): boolean`.
  - `index.js`: `export default { fetch(request, env, ctx) }`; funções injetáveis para teste: `export function criarWorker({ fetchFn, cache, agora }): { fetch(request, env, ctx) }` e `export default criarWorker({ fetchFn: fetch, cache: () => caches.default, agora: Date.now })`.

- [ ] **Step 1: Write the failing tests.** `consultas.test.js`: `bbox(ix, iy)` para um quadrado conhecido (ex.: ix=1250, iy=687 → confira a conta: sul=-21.3, oeste=-55.0) com 4 casas; `consulta('perigos', ...)` e `consulta('lugares', ...)` iguais às strings esperadas (copiar de `PerigoOverpass.consulta` e `LugarOverpass.consulta` do app, trocando só `$bbox`; atenção ao `\$` do Kotlin = `$` literal); `tileNoBrasil` aceita o quadrado de São Paulo, recusa um na Europa. `index.test.js` (fetch e cache simulados): caminho/método inválidos → 404/405; tipo desconhecido → 404; índices não inteiros, negativos ou fora do Brasil → 400/404 sem chamar `fetchFn`; sucesso do primeiro espelho → 200 com `x-rumo-origem: fresco` e grava fresca+antiga; segunda chamada igual sai do cache (`cache`, sem `fetchFn`); primeiro espelho 502 e segundo ok → 200 do segundo; `remark` no corpo conta como falha e não é gravado; todos falham com antiga guardada → 200 `antigo`; todos falham sem cópia → 502 `no-store`; espelho que falhou fica de lado na chamada seguinte (relógio simulado) e volta após 10 min; HEAD funciona.
- [ ] **Step 2: Run** `npm test` em `workers/overpass-proxy` — Expected: FAIL (módulos inexistentes).
- [ ] **Step 3: Implement** `consultas.js` e `criarWorker` em `index.js` conforme os contratos e as Global Constraints; `AbortController` com 8 s por espelho e teto total ~22 s; chave de cache = URL `https://cache.rumo/v1/{tipo}/{ix}/{iy}` (fresca) e `.../antigo` (cópia antiga); `cache-control: public, max-age=<TTL>` na fresca e 30 dias na antiga; validar JSON antes de gravar.
- [ ] **Step 4: Run** `npm test` — Expected: PASS.
- [ ] **Step 5: Commit** `feat(overpass-proxy): worker com espelhos, cache e copia antiga`.

---

### Task 2: Publicação do Worker e roteiro do dono (só workflow + docs)

**Files:**
- Create: `.github/workflows/deploy-overpass-proxy.yml`
- Create: `docs/OVERPASS-PROXY.md`
- Create: `workers/overpass-proxy/README.md`

**Interfaces:**
- Consumes: Task 1 (`workers/overpass-proxy`, `npm test`).
- Produces: workflow "Servidor do Overpass" (push em `main` com `workers/overpass-proxy/**` ou o próprio arquivo, e `workflow_dispatch`) que roda `npm test` e publica com `cloudflare/wrangler-action@v3` (`command: deploy`, `workingDirectory: workers/overpass-proxy`) só quando `CLOUDFLARE_API_TOKEN` e `CLOUDFLARE_ACCOUNT_ID` existem, imitando `.github/workflows/deploy-traffic-proxy.yml` (sem `TOMTOM_KEY` nem token de app).

- [ ] **Step 1: Write** o workflow copiando a estrutura do `deploy-traffic-proxy.yml` e removendo os segredos do TomTom/app.
- [ ] **Step 2: Write** `docs/OVERPASS-PROXY.md`: o que é, como o push publica, como achar o endereço `https://rumo-overpass.<subdominio>.workers.dev` no log da ação, `curl` de teste (`/v1/perigos/1250/687` retorna JSON e o cabeçalho `x-rumo-origem`), criar a variável do repositório `OVERPASS_PROXY_URL`, e como desligar (apagar a variável e republicar o app). README do Worker curto com o contrato.
- [ ] **Step 3: Validate** o YAML (ex.: `python -c "import yaml,sys; yaml.safe_load(open(sys.argv[1]))"`) — Expected: sem erro.
- [ ] **Step 4: Commit** `ci(overpass-proxy): workflow de publicacao e documentacao` **só com esses 3 arquivos** (regra: workflow isolado do código do app).

---

### Task 3: App — fonte composta `ProxyOuEspelhos`

**Files:**
- Create: `navigation/src/main/kotlin/app/hunter/nav/overpass/ProxyOverpass.kt`
- Modify: `app/build.gradle.kts` (`buildConfigField("String", "OVERPASS_PROXY_URL", quoted("overpassProxyUrl"))`, padrão `TRAFFIC_TILE_URL`)
- Modify: `app/src/main/kotlin/app/hunter/app/HunterApp.kt` (onde `OverpassPerigoSource`/`OverpassLugarSource` são criados, ~linhas 58-67 e onde o `LugarRepositorio` é montado) para envolver as fontes
- Test: `navigation/src/test/kotlin/app/hunter/nav/overpass/ProxyOverpassTest.kt`

**Interfaces:**
- Consumes: `Http` (`suspend fun get(url): String`), `TileId` (`ix`, `iy`), `PerigoSource`/`OverpassPerigoSource.parse`, `LugarSource`/`OverpassLugarSource.parse`, `OverpassRemark`.
- Produces:
  - `class ProxyOverpass(base: String, http: Http, agora: () -> Long = System::currentTimeMillis)` com `suspend fun buscar(tipo: String, tile: TileId): String?` (devolve o corpo JSON ou `null` se o proxy está de lado/falhou; ao falhar fica de lado `PAUSA_PROXY_MS = 5 * 60_000L`; `base` vazia ou inválida → sempre `null`); `companion const val PAUSA_PROXY_MS`.
  - `class PerigoProxyOuEspelhos(proxy: ProxyOverpass, espelhos: PerigoSource) : PerigoSource` e `class LugarProxyOuEspelhos(proxy: ProxyOverpass, espelhos: LugarSource) : LugarSource`: pedem `proxy.buscar("perigos"|"lugares", tile)`, aplicam o `parse` da fonte de espelhos ao corpo (corpo ruim, `remark` ou exceção de parse = falha do proxy → lado 5 min via método `marcarFalha()` do `ProxyOverpass`) e, se `null`/falha, delegam a `espelhos.buscar(tile)`.

- [ ] **Step 1: Write the failing tests** (`Http` falso e relógio injetado): proxy ok → usa o corpo do proxy e não chama espelhos; proxy lança → cai nos espelhos e na chamada seguinte nem tenta o proxy (de lado) até 5 min depois; corpo inválido/`remark` → cai nos espelhos e marca de lado; base vazia → nunca chama o proxy; URL montada `"$base/v1/perigos/${ix}/${iy}"` (sem barra dupla se `base` termina em `/`); mesma cobertura para `lugares`; sucesso do proxy com `elements` vazio devolve lista vazia (não cai nos espelhos).
- [ ] **Step 2: Run** `./gradlew.bat :navigation:test --tests "*ProxyOverpass*"` (background, JAVA_HOME do JBR) — Expected: FAIL.
- [ ] **Step 3: Implement** as três classes; no `app`, ler `BuildConfig.OVERPASS_PROXY_URL` e, quando não vazio, envolver as fontes existentes (um só `ProxyOverpass` compartilhado pelas duas); vazio = nada muda.
- [ ] **Step 4: Run** `:navigation:test` completo e `:app:compileDebugKotlin` (usar a abordagem do init script se o `classes.jar` do app estiver bloqueado; nunca `gradlew --stop`) — Expected: PASS.
- [ ] **Step 5: Commit** `feat(overpass): app tenta o proxy e cai nos servidores publicos`.

---

### Task 4: Release workflow, documentação e fechamento

**Files:**
- Modify: `.github/workflows/release.yml` (**commit separado, só este arquivo**): em `env` do passo de build adicionar `ORG_GRADLE_PROJECT_overpassProxyUrl: ${{ vars.OVERPASS_PROXY_URL }}` junto das variáveis de trânsito
- Modify: `docs/ARQUITETURA.md` (seção do proxy), `CHANGELOG.md` (`### Adicionado` em `[Não lançado]`), `docs/OVERPASS-PROXY.md` (passo 2: o release já repassa a variável)

**Interfaces:** nenhuma (workflow e documentação).

- [ ] **Step 1: Edit** `release.yml` e commitar sozinho: `ci: release repassa OVERPASS_PROXY_URL ao app`.
- [ ] **Step 2: Write** ARQUITETURA, CHANGELOG ("Proxy do Overpass: ... cai nos servidores públicos se falhar; configurado pela variável OVERPASS_PROXY_URL"), ajuste em `docs/OVERPASS-PROXY.md`.
- [ ] **Step 3: Run** `npm test` (Worker) e `./gradlew.bat :navigation:test :app:testDebugUnitTest` (background) — Expected: tudo passa.
- [ ] **Step 4: Commit** `docs(overpass-proxy): arquitetura e changelog`. Não publicar: push, deploy do Worker, criação da variável e release dependem do dono (ver spec, "Publicação").
