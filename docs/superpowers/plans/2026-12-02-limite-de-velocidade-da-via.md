# Limite de velocidade da via — plano

> Para executores: subagent-driven-development. Commits locais (sem push).

**Goal:** mostrar o limite da via e destacar excesso durante a navegação.
**Spec:** `docs/superpowers/specs/2026-12-02-limite-de-velocidade-da-via-design.md` (autoridade).
**Build:** `export JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"`; `./gradlew.bat` em background; nunca `gradlew --stop`; se classes.jar travar, repita ou use cópia limpa curta.

## Global Constraints
- Sem push/release/mudança em `.github/workflows`. Textos em português. Testes existentes continuam passando.
- Limite desconhecido nunca é chutado; falha de rede/servidor não afeta a navegação.
- `navigation` é módulo puro (sem android.*).

## Review Focus
- Resposta de rota antiga não sobrescreve a da rota nova (recálculo).
- Rota longa: fatias; um trecho falhando não zera os outros; fatias de até ~100 km e ~1000 pontos, arestas posicionadas pelo `edge.length` (não pelos índices de forma) e publicação por fatia.
- `limiteEm` nos limites dos intervalos, antes do início, depois do fim, rota sem dados.
- Selo vermelho só com velocidade confiável (> limite + 5); sem velocidade, sem vermelho.

### Task 1: Núcleo
**Files:** `navigation/src/main/kotlin/app/hunter/nav/LimitesDaRota.kt`, `ValhallaClient.kt` (novo método), `Polyline.kt` (encode, se não existir), testes em `navigation/src/test`.
- `LimitesDaRota(intervalos: List<Intervalo>)`, `Intervalo(deM: Double, ateM: Double, limiteKmh: Int?)`, `fun limiteEm(alongM: Double): Int?`.
- `ValhallaClient.limites(route: Route, tipo: TipoDeRota): LimitesDaRota?`: monta fatias da geometria (p.ex. até ~1000 pontos por fatia, sobrepondo 1 ponto), chama `POST $baseUrl/trace_attributes` (`encoded_polyline` precisão 6, `costing` moto→`motorcycle` / carro→`auto`, `shape_match: "edge_walk"`, `filters` include de `edge.speed_limit`,`edge.begin_shape_index`,`edge.end_shape_index`), converte índices de forma em distância usando `route.cumulativeM`, ignora fatia que falhar (intervalo nulo), nunca lança exceção por falha de rede (devolve o que conseguiu; null se nada).
- Funções puras testáveis: `buildLimitesRequest(...)`, `parseLimites(texto, offsetIndice, cum)`.
- Testes: parse de resposta real de exemplo (speed_limit presente/ausente/0), posicionamento por `edge.length` (soma divergente = desconhecida), fatiamento por pontos e por distância, publicação progressiva, falha de uma fatia, `limiteEm` nas bordas.

### Task 2: Ligação
**Files:** `navigation/.../NavStatus.kt` (`NavUiState.limites: LimitesDaRota?`, `setLimites(version, limites)` que ignora versão diferente da atual), `trips/.../TrackingService.kt` (coletor em `NavStatus.state` por `routeVersion` que busca `NavServices.router.limites(route, tipo)` e publica; cancela a busca anterior), testes.
- `NavStatus.start`/`setRoute`/`stop` zeram `limites`.
- Testes: versão velha descartada; setRoute zera; start/stop.

### Task 3: UI
**Files:** `app/.../ui/MapScreen.kt` (e `NavLayout.kt` se o selo precisar de lugar na paisagem), novo `app/.../ui/LimiteSelo.kt` com lógica pura `limiteParaSelo(limites, alongM)` e `excedeu(velocidadeKmh, limite)` (> limite + 5, sem velocidade = false), testes.
- Selo circular (borda vermelha branca estilo placa); texto = limite; excedendo: fundo vermelho. Visível só em navegação ativa e limite conhecido; sem sobrepor outros cartões em retrato/paisagem. Usar a velocidade já exibida na tela.

### Task 4: Docs e fechamento
`docs/ARQUITETURA.md`, `docs/TESTES-MANUAIS-NAVEGACAO.md` (roteiro: rota conhecida, conferir limites com placas, excesso, offline), `CHANGELOG.md` (não mexer na linha `undefined`); rodar `./gradlew.bat test` completo; commit.
