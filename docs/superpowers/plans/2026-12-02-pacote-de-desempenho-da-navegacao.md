# Pacote de desempenho da navegação — plano

> Para executores: subagent-driven-development. Cada tarefa tem testes; commits locais (sem push).

**Goal:** setas e rota aparecem mais rápido na navegação.
**Spec:** `docs/superpowers/specs/2026-12-02-pacote-de-desempenho-da-navegacao-design.md` (autoridade; conflitos resolvem por ele).
**Stack:** Kotlin, coroutines, módulos `navigation`, `trips`, `app`. Build: `export JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"`; `./gradlew.bat` (lento: rode em background; nunca `gradlew --stop`; se `app/build` classes.jar travar, use `-Pkotlin.incremental=false`).

## Global Constraints
- Nada de push, release ou mudança em `.github/workflows`.
- Textos de UI/comentários em português; testes existentes continuam passando.
- Nunca perder nem reordenar pontos de viagem; nunca falar a mesma instrução duas vezes.
- `Http` de geocodificação, Overpass e demais usos mantêm seus valores atuais.

## Review Focus
- Ponto de rede (impreciso) não entra na viagem gravada.
- Alternativas atrasadas não sobrescrevem a rota escolhida, nem a de outro destino/perfil/posto.
- Sem posição ao iniciar: comportamento de hoje, sem crash.
- Rota recalculada (offRoute) não é afetada por A/D.

### Task 1: Progresso imediato ao iniciar (A)
**Files:** `app/src/main/kotlin/app/hunter/app/HunterViewModel.kt` (`commitNavigation`, ~l.746), teste em `app/src/test/...` (siga o padrão dos testes de ViewModel existentes; se o ViewModel for difícil de testar, extraia uma função pura, p.ex. `progressoInicial(route, live: TrackPoint?): NavProgress?`, em arquivo próprio testável).
- Produz `progressoInicial` (puro) e a chamada em `commitNavigation`: após `NavStatus.start(...)`, se `_live.value` existe, `NavStatus.setProgress(NavEngine(route).update(LatLon(lat, lon), accuracyM))` dentro de try/catch (rota sem manobras lança `require`; nesse caso não publica).
- Testes: com posição → progresso preenchido (upcomingIndex, distanceToUpcomingM coerentes); sem posição → null; rota inválida → null sem lançar.
- Nenhuma frase é falada aqui (só o serviço fala). Commit.

### Task 2: Laço do serviço (B + C)
**Files:** `trips/src/main/kotlin/app/hunter/trips/service/TrackingService.kt` (laço l.~119), `trips/.../recording/LocationSource.kt`, `TripRecorder.kt` se preciso; testes em `trips/src/test`.
- B: no `collect`, chamar `nav.onPoint(p)` e `perigos.onPoint` antes de `recorder.onPoint(p)`, preservando a ordem dos pontos.
- C: durante a navegação o serviço usa fonte com `includeNetwork = true` (última posição conhecida na hora). Pontos de rede **não podem ser gravados na viagem**: separar com um sinal no `TrackPoint`/fonte (p.ex. campo `origem`/`apenasNavegacao`, ou filtrar no serviço antes de `recorder.onPoint`) de modo que a gravação continue só com GPS. `locationSourceFactory` existente deve continuar injetável nos testes.
- Testes: ordem preservada; ponto de rede/`apenasNavegacao` chega à navegação e não à gravação; ponto GPS chega aos dois. Se a assinatura de `TrackPoint` mudar, ajuste todos os usos (compilar tudo).
- Se C não puder ficar limpo, entregue só B e registre o motivo no relatório. Commit.

### Task 3: Rota principal primeiro, alternativas depois (D)
**Files:** `app/.../HunterViewModel.kt` (`loadRoutes` ~l.707, estado `PreviewUi`), `navigation/.../ValhallaClient.kt`, `navigation/.../Http.kt` ou construção do cliente em `NavStatus.kt` (`NavServices.router`), testes em `navigation/src/test` e `app/src/test`.
- `loadRoutes`: primeiro `route(..., alternates = 0)`; publicar a prévia com a principal (`loading = false`, `selected = 0`); depois, em coroutine do mesmo job, pedir alternativas (`alternates = 2`) e anexar **somente** se a prévia ainda for do mesmo `place`/`profile`/`via` e o usuário não mudou a rota selecionada para outra (`selected` continua apontando para a principal; as alternativas vêm depois dela). Falha das alternativas é silenciosa (principal permanece). Com `via` não há alternativas (já é assim).
- Rotas usam `UrlConnectionHttp(readTimeoutMs = 15_000, attempts = 2)` via `NavServices.router`; os demais clientes ficam como estão.
- Testes: ordem (principal publicada antes das alternativas), alternativas descartadas se destino/perfil/via mudou, falha das alternativas mantém a principal, `buildRequest` com `alternates=0`. Commit.

### Task 4: Medição, docs e fechamento
**Files:** `docs/ARQUITETURA.md`, `docs/TESTES-MANUAIS-NAVEGACAO.md`, `CHANGELOG.md` (não mexer na linha `undefined`), código de log.
- Logs de depuração (`Log.d`, sem dados pessoais): ms de "iniciar → primeiro progresso" (em `commitNavigation`/`NavStatus.setProgress` do primeiro), e de "pedido de rota → principal" e "→ alternativas".
- Docs: descrever o novo fluxo; roteiro manual para cronometrar antes/depois (com e sem internet boa); entrada no CHANGELOG da próxima versão.
- Rodar a suíte completa (`./gradlew.bat test` em background). Commit.
