# Ajustes da navegação (paisagem + limite estimado) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Limite da via estimado quando o mapa não tem o dado, e navegação em paisagem no arranjo C (faixa fina no topo, pílula velocidade+limite embaixo à esquerda, botões embaixo à direita).

**Architecture:** O `/trace_attributes` passa a pedir também `edge.road_class`; o parser guarda um limite estimado por intervalo, separado do real. A UI mostra o estimado com "~" e borda tracejada, sem alerta de excesso. Em paisagem a MapScreen troca banner+barra por três peças novas.

**Tech Stack:** Kotlin, Compose, kotlinx.serialization, JUnit.

**Spec:** `docs/superpowers/specs/2026-12-03-ajustes-navegacao-paisagem-design.md`

## Global Constraints

- Build: `export JAVA_HOME="C:\\Program Files\\Android\\Android Studio\\jbr"` antes de `./gradlew.bat`; lento → background; nunca `gradlew --stop`.
- Textos em português; commits terminam com `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`.
- Nada de `.github/workflows/*` no mesmo commit; não publicar (push/release é com o dono).
- Retrato não muda. `limiteEm` (só limite real) mantém o comportamento atual.
- Tabela estimada (constante única): motorway 100, trunk 80, primary 60, secondary 60, tertiary 40, unclassified 40, residential 30, service_other 30; outra/ausente = sem estimativa.

## Review Focus

- Aresta com `speed_limit` e `road_class`: vence o real; estimado fica null.
- Aresta sem classe conhecida e sem limite: continua desconhecida (selo some).
- Estimado nunca deixa `excedeu` verdadeiro.
- Texto da via longo no topo em paisagem: não corta o ícone nem cobre os botões da direita.
- Cartão de radar em paisagem não sobrepõe a pílula.

---

### Task 1: Limite estimado por classe da via (módulo navigation)

**Files:**
- Modify: `navigation/src/main/kotlin/app/hunter/nav/LimitesDaRota.kt`, `navigation/src/main/kotlin/app/hunter/nav/ValhallaClient.kt`
- Test: `navigation/src/test/kotlin/app/hunter/nav/LimitesDaRotaTest.kt` (e o teste de parse existente do ValhallaClient, onde estiver `parseLimites`)

**Interfaces:**
- Produces: `Intervalo(deM: Double, ateM: Double, limiteKmh: Int?, estimadoKmh: Int? = null)`; `LimitesDaRota.estimadoEm(alongM: Double): Int?` (mesma busca do `limiteEm`, devolve `estimadoKmh` do trecho; null se houver limite real no trecho); `ValhallaClient.limiteEstimadoDaClasse(roadClass: String?): Int?` (companion, pela tabela das Global Constraints).

- [ ] **Step 1: Testes** (falhando): em `LimitesDaRotaTest`: `estimadoEm` devolve o estimado em trecho sem limite real; devolve null em trecho com limite real; null fora/antes/depois e NaN, como `limiteEm`; `limiteEm` ignora o estimado. No teste de parse: resposta com `{"speed_limit":50,"road_class":"secondary","length":..}` → limiteKmh 50, estimadoKmh null; `{"road_class":"residential","length":..}` → limiteKmh null, estimadoKmh 30; `{"road_class":"bridleway",...}` e sem classe → ambos null; `limiteEstimadoDaClasse` para as 8 classes da tabela e para null/"xyz".
- [ ] **Step 2:** Rodar `:navigation:testDebugUnitTest --tests "*LimitesDaRotaTest*"` e ver falhar.
- [ ] **Step 3:** Implementar. Em `buildLimitesRequest` incluir `"edge.road_class"` em `attributes`. Em `parseLimites` ler `road_class` (string) e preencher `estimadoKmh` só quando `speed_limit` for null. Implementar `estimadoEm` reaproveitando a busca binária (extrair função privada comum que devolve o `Intervalo?`). Atualizar o teste de `buildLimitesRequest` se checar o corpo.
- [ ] **Step 4:** Rodar `:navigation:testDebugUnitTest` completo; deve passar.
- [ ] **Step 5:** Commit `feat(limite): limite estimado pela classe da via quando o mapa nao tem o dado`.

### Task 2: Selo estimado e uso na tela (módulo app)

**Files:**
- Modify: `app/src/main/kotlin/app/hunter/app/ui/LimiteSelo.kt`, `app/src/main/kotlin/app/hunter/app/ui/MapScreen.kt` (bloco "Selo do limite da via", ~linhas 726-742)
- Test: `app/src/test/kotlin/app/hunter/app/ui/LimiteSeloTest.kt`

**Interfaces:**
- Consumes: `LimitesDaRota.limiteEm`, `estimadoEm` (Task 1).
- Produces: `data class LimiteExibido(val kmh: Int, val estimado: Boolean)`; `limiteParaSelo(limites: LimitesDaRota?, alongM: Double?): LimiteExibido?` (real primeiro, senão estimado, senão null); `LimiteSelo(limite: Int, excedendo: Boolean, modifier: Modifier = Modifier, estimado: Boolean = false, tamanho: Dp = 60.dp)`.

- [ ] **Step 1: Testes**: `limiteParaSelo` devolve real `LimiteExibido(50,false)`, estimado `LimiteExibido(30,true)`, null sem limites/sem posição/trecho sem nada; adaptar os testes atuais que esperavam `Int?`. `excedeu` inalterado (continua recebendo `Int?`).
- [ ] **Step 2:** Rodar `:app:testDebugUnitTest --tests "*LimiteSeloTest*"` e ver falhar.
- [ ] **Step 3:** Implementar. `LimiteSelo` estimado: texto "~N", fundo branco, borda tracejada (Canvas com `PathEffect.dashPathEffect`), nunca vermelho (ignora `excedendo`); descrição de acessibilidade "Limite estimado da via: N quilômetros por hora". Em `MapScreen` usar `LimiteExibido` no selo flutuante (retrato) e calcular `excedeu(kmh, limite.kmh.takeIf { !limite.estimado })`.
- [ ] **Step 4:** Rodar `:app:testDebugUnitTest` completo; passa.
- [ ] **Step 5:** Commit `feat(ui): selo do limite estimado (~, borda tracejada, sem alerta)`.

### Task 3: Layout C em paisagem + docs

**Files:**
- Modify: `app/src/main/kotlin/app/hunter/app/ui/MapScreen.kt` (blocos de navegação ~744-764 e funções `NavBannerCompact`/`NavBarCompact` ~1364-1451), `ARQUITETURA.md`, `TESTES-MANUAIS-NAVEGACAO.md`, `CHANGELOG.md`
- Test: `app/src/test/kotlin/app/hunter/app/ui/LayoutDoMapaTest.kt` (se houver regra pura extraível)

**Interfaces:**
- Consumes: `LimiteExibido`, `LimiteSelo(..., estimado, tamanho)` (Task 2); `NavSurface`, `ManeuverGlyph`, `fmtDist`, `fmtArrival`, `fmtEta`, `NavVoiceToggle`, `NavStopButton`, `ConfirmStopDialog`, `vm.toggleVoice`.
- Produces (privadas em MapScreen.kt): `NavTopoPaisagem(vm, modifier)`, `NavPilulaVelocidade(kmh: Int, limite: LimiteExibido?, excedendo: Boolean, modifier)`, `NavBotoesPaisagem(voice: Boolean, onVoice: () -> Unit, onStop: () -> Unit, modifier)`.

- [ ] **Step 1:** Em paisagem navegando (`landscape && navigating`): no lugar de `NavBannerCompact` e `NavBarCompact` mostrar (a) `NavTopoPaisagem`: faixa `Alignment.TopStart`, largura até o fim da tela menos ~72 dp à direita (a coluna de botões flutuantes fica livre), uma linha só: ícone da manobra 40 dp, distância 22 sp, texto da via (1 linha, elipse, `weight(1f)`), à direita hora de chegada 18 sp + "tempo · km" pequeno; estados `rerouting`/`progress == null` usam `NavWaiting` como hoje; (b) `NavPilulaVelocidade` `BottomStart`: velocidade 34 sp + `LimiteSelo(tamanho = 46.dp)` quando houver `LimiteExibido`; (c) `NavBotoesPaisagem` `BottomEnd`: Mudo/Voz (40 dp) e Encerrar (altura 40 dp) com `ConfirmStopDialog` e `windowInsetsPadding` de Bottom+End. Retrato inalterado (continua com `NavBannerCompact`, `NavBarCompact`, selo flutuante).
- [ ] **Step 2:** Em paisagem navegando, **não** desenhar o selo flutuante (ele agora vive na pílula) e ajustar o `PerigoCard` para ficar acima da pílula (`bottom` ≈ 84 dp, sem o deslocamento extra do selo).
- [ ] **Step 3:** Extrair para função pura testável só se houver regra (ex.: `limiteNaPilula`); senão sem teste novo. Rodar `:app:testDebugUnitTest` e `:app:assembleDebug` (background); passam.
- [ ] **Step 4:** Docs: `ARQUITETURA.md` (limite estimado e layout paisagem), `TESTES-MANUAIS-NAVEGACAO.md` (conferir paisagem: faixa do topo sem cobrir botões, pílula, botões; selo "~" em via sem limite), `CHANGELOG.md` (entrada da próxima versão).
- [ ] **Step 5:** Commit `feat(ui): navegacao em paisagem no arranjo C` e outro `docs: ...`.
