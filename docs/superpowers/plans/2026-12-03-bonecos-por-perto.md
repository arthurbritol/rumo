# Bonecos dos usuários por perto Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Qualquer usuário logado do Rumo, moto ou carro, aparece como um boneco anônimo (estilo C: bonequinho de frente sobre base redonda com seta de direção) no mapa de quem está por perto, com desvio de 50 a 100 m e chave "Invisível"; os bonecos substituem as motos cinzas do Rolê por perto.

**Architecture:** A `Celula` do servidor `workers/nearby` passa a ter presença "só visível" (registro de presença sem parâmetros de rolê) e a lista `vizinhos` ganha bonecos; a conexão de leitura do tipo oposto de veículo é nova. No app, o `NearbyClient`/`NearbyViewModel` publicam a posição quando visível e a camada de motos do `HunterMap` passa a desenhar os bonecos.

**Tech Stack:** Cloudflare Workers/Durable Objects (JS, `node --test`, vitest-pool-workers), Kotlin, Compose, MapLibre.

**Spec:** `docs/superpowers/specs/2026-12-03-bonecos-por-perto-design.md` (seção "Decisões de detalhe" é vinculante)

## Global Constraints

- Desvio **50 a 100 m** (nova faixa de `fuzzOffset`, estável por pessoa e por dia, mesmo HMAC com `NEARBY_SECRET`); o desvio de 200 a 400 m do Rolê por perto para quem procura rolê **passa a ser o mesmo de 50 a 100 m** (um só desvio por pessoa; a rota de encontro "real a menos de 1 km do ponto" não muda).
- Raio de visibilidade **5 km**, no máximo **60** bonecos por conexão (mais próximos primeiro), no máximo 1 lista a cada 2 s por conexão, exceto a lista de **remoção imediata** ao ficar invisível; filtro, corte e ordem usam a **posição desviada** do alvo com `MARGEM_DESVIO_M` (reduzir para 150 m).
- Atualização de posição 15 s andando / 30 s devagar; a rejeição de mais de 250 km/h continua; "parado": deslocamento real < **30 m em 5 min** esconde a pessoa dos outros (exceto quem procura rolê ou está em encontro); posição real nunca em disco.
- Lista `vizinhos` entrega `{sessao, lat, lon, rumo (arredondado a 10°), veiculo: "moto"|"carro", procurando, combina}`; nunca `uid`, nome, velocidade.
- Uma pessoa = um registro de presença e um id de sessão (trocado a cada conexão); visível-só = registro com `rolê = null` ignorado por busca de par, proposta, encontro e alarme de expiração; `resolverSessao` aceita os dois.
- Conexão de leitura do tipo oposto: parâmetro novo `ro=1&v=<tipo oposto>`, não publica, não conta como presença nem para expiração/bloqueios; bonecos do tipo oposto sem anel. Padrão antigo (`v=m`, sem `ro`) inalterado.
- `visivel:false` tira a pessoa da presença, empurra a lista na hora, para a busca de rolê e cancela as propostas dela; em encontro ela continua vista pelos participantes até acabar. Procurar rolê exige estar visível.
- Máximo **500** visíveis por quadrado; variável do Worker `BONECOS_LIGADO` (padrão ligado; desligada, `visivel` responde `indisponivel`).
- App: padrão visível **após** a explicação única (preferências); "invisível" só no aparelho; boneco ~40 dp sempre de frente, seta da base gira com o rumo; anima até a posição nova em 2 s; a própria pessoa nunca vira boneco; anel laranja tracejado só para quem procura e combina; textos em português.
- Commits terminam com `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`; nada em `.github/workflows/*` no mesmo commit; **não dar push nem publicar**. Build do app: `export JAVA_HOME="C:\\Program Files\\Android\\Android Studio\\jbr"`; `navigation` JVM puro (`:navigation:test`), `app` `:app:testDebugUnitTest`; Gradle em background se lento; nunca `gradlew --stop`. Servidor: em `workers/nearby`, `npm test` e `npm run test:int`.

## Review Focus

- Nenhuma resposta contém `uid`; a posição devolvida é sempre a desviada; um alvo a 4,95 km real mas a 5,05 km desviado não vaza por tentativa (filtro pelo desviado).
- Invisível: some da lista de todos na hora (sem esperar 2 s) e não reaparece por mensagem `posicao` posterior.
- Quem procura rolê aparece uma vez só; visível-só nunca entra em par, proposta, encontro nem alarme de expiração.
- Leitor do tipo oposto não publica nem conta como presença; padrão antigo (`v=m`) continua funcionando com cliente antigo.
- Parado por 5 min some; tremor do GPS (< 30 m) não reaparece nem some por engano; quem procura rolê parado não some.
- App sem servidor novo, 401, sem rede: nenhum crash; sem posição própria, nada é publicado.
- Boneco de moto, carro, com e sem anel, tema claro e escuro, nunca de ponta-cabeça.

---

### Task 1: Servidor — presença visível, lista de bonecos, leitor oposto e kill switch

**Files:**
- Modify: `workers/nearby/src/presence.js`, `workers/nearby/src/celula.js`, `workers/nearby/src/protocol.js`, `workers/nearby/src/geo.js`, `workers/nearby/src/index.js`, `workers/nearby/wrangler.toml` (variável `BONECOS_LIGADO = "1"` em `[vars]`), `docs/ROLE-POR-PERTO.md`
- Test: `workers/nearby/test/geo.test.js`, `presence.test.js`, `protocol.test.js`, `index.test.js`, novos `presence.visivel.test.js` e `test/int/celula.visivel.int.test.js`

**Interfaces:**
- Produces (cliente→servidor): `{t:"visivel", v: boolean}` (liga/desliga publicação; erro `indisponivel` se `BONECOS_LIGADO` desligada, `cheio` acima de 500 visíveis no quadrado, `suspenso` para conta suspensa); `{t:"posicao", lat, lon, rumo, vel, distKm, etaMin}` continua (aceito também de quem está só visível). Conexão: `GET /ws?cell=<la:lo>[&v=m|c][&ro=1]&t=<token>` (`ro=1` exige `v` explícito; leitura).
- Produces (servidor→cliente): `vizinhos` estendido com `veiculo`, `procurando`; mesma mensagem, sem campos novos de identidade. `geo.js`: `fuzzOffset(uid, dayIso, secret)` passa a entregar 50–100 m; função `ocultarParado(historico, agoraMs)` pura (30 m em 5 min).
- Consumes: `parseClientMessage`, `Presence`, `cellsInRadius`, `distanceM`, `applyOffset`, `resolverSessao`, `Conta` (bloqueios e suspensão).

- [ ] **Step 1: Testes puros** (`geo.test.js`, `presence.visivel.test.js`, `protocol.test.js`): desvio sempre entre 50 e 100 m e estável por (uid, dia) e diferente entre dias; filtro de raio pela posição desviada (4,95 km real/5,05 km desviado não entra; margem 150 m); corte em 60 e ordem por distância desviada; `ocultarParado` (29 m em 5 min some; 31 m não; busca/encontro nunca some); registro visível-só tem `rolê = null` e é ignorado por par/proposta/expiração; `visivel` valida tipo booleano e mensagem malformada vira `mensagem_invalida`.
- [ ] **Step 2:** `npm test` em `workers/nearby`; deve falhar.
- [ ] **Step 3:** Implementar regras puras (`geo.js`, `presence.js`) com as assinaturas acima; `protocol.js` valida `visivel`.
- [ ] **Step 4: Testes de integração e do roteador** (`celula.visivel.int.test.js`, `index.test.js`): duas conexões vistas uma pela outra (moto e carro, via leitor `ro=1`), invisível empurra a lista nova na hora (sem esperar 2 s) e não reaparece com `posicao`, procurando aparece uma vez com `procurando:true`, `resolverSessao` aceita sessão visível-só em bloquear/denunciar, bloqueio simétrico some dos dois mapas, `BONECOS_LIGADO` desligada responde `indisponivel`, 501º visível `cheio`, leitor não publica nem conta como presença/expiração, `v=m` sem `ro` igual ao comportamento antigo, resposta nunca contém `uid`.
- [ ] **Step 5:** Implementar em `celula.js` (mensagem `visivel`, lista estendida, empurrão imediato na saída, parado, leitor `ro`, limite 500), `index.js` (parâmetro `ro`, validação), `wrangler.toml`. Manter o desvio de 200–400 m do Rolê por perto trocado pelo único de 50–100 m (atualizar os testes antigos que dependam dele sem esconder regressão: cada mudança de expectativa justificada no relatório).
- [ ] **Step 6:** `npm test` e `npm run test:int` completos; passam.
- [ ] **Step 7:** Documentar em `docs/ROLE-POR-PERTO.md` (protocolo novo, privacidade, limites, kill switch, custo) e commit `feat(bonecos): presenca visivel, lista de bonecos e leitor do tipo oposto no servidor`.

### Task 2: App — protocolo, preferência "invisível" e publicação

**Files:**
- Modify: `app/src/main/kotlin/app/hunter/app/nearby/NearbyLink.kt` (mensagens `visivel` e campos `veiculo`/`procurando` em `Vizinho`), `NearbyClient.kt` (conexão `ro=1` ao tipo oposto, `visivel`), `NearbyViewModel.kt`, `NearbyViewModelFactory.kt`, `NearbyMapping.kt`, onde `NearbyService` publica posição
- Create: `app/src/main/kotlin/app/hunter/app/nearby/VisibilidadePrefs.kt`
- Test: `app/src/test/kotlin/app/hunter/app/nearby/` (testes novos e dos existentes)

**Interfaces:**
- Consumes: protocolo da Task 1.
- Produces: `class VisibilidadePrefs` com `val aceitouExplicacao: Boolean`, `val invisivel: Boolean`, `fun aceitar()`, `fun definirInvisivel(Boolean)`; `data class Vizinho(..., val veiculo: Veiculo, val procurando: Boolean, ...)` com `enum class Veiculo { MOTO, CARRO }`; no `NearbyViewModel`: `val visivelAgora: StateFlow<Boolean>` (aceitou e não invisível), `val bonecos: StateFlow<List<Vizinho>>`, `fun alternarInvisivel()`; função pura `quadradosDeLeitura(lat, lon, raioKm=5, meuTipo): Set<Pair<String,TipoLeitura>>`; função pura `intervaloDePosicaoMs(velocidadeKmh: Double?): Long` (15 000 andando, 30 000 devagar/parado).

- [ ] **Step 1: Testes puros**: `quadradosDeLeitura` (meio do quadrado = 1 próprio + 1 oposto; esquina = até 4 + 4; sempre só os quadrados que o raio de 5 km toca); `intervaloDePosicaoMs` nos limites; `VisibilidadePrefs` (padrão: não aceitou, não invisível; aceitar não liga invisível); `visivelAgora` verdadeiro só com aceite, sem invisível e com posição; procurar rolê com invisível bloqueado com mensagem "Ligue a visibilidade para procurar rolê"; mensagens/campos novos do protocolo (parse de `vizinhos` com `veiculo`/`procurando`; cliente antigo sem os campos não quebra).
- [ ] **Step 2:** `:app:testDebugUnitTest --tests "*Nearby*" --tests "*Visibilidade*"`; falham.
- [ ] **Step 3:** Implementar. Quando `visivelAgora` e há posição, o app publica `posicao` mesmo sem procurar (usa o serviço/ciclo existentes; só com o mapa visível ou navegação, como o resto), liga as conexões de leitura (próprio + oposto) para os quadrados de `quadradosDeLeitura`, envia `visivel:true/false` ao alternar, desconecta tudo ao ficar invisível, sair da conta ou o app sair da tela (padrão do `NearbyService`). A lista `bonecos` vem de `vizinhos` de todas as conexões, sem o próprio id, e substitui a lista de motos cinzas existente.
- [ ] **Step 4:** Suíte completa `:app:testDebugUnitTest` e `:app:assembleDebug` passam; commit `feat(bonecos): protocolo, preferencia invisivel e publicacao no app`.

### Task 3: App — boneco C, camada no mapa, botão Invisível e explicação única

**Files:**
- Create: `app/src/main/kotlin/app/hunter/app/ui/BonecoIcons.kt` (desenho em código dos ícones), `app/src/main/kotlin/app/hunter/app/ui/InvisivelButton.kt`, `app/src/main/kotlin/app/hunter/app/ui/ExplicacaoVisibilidade.kt`, testes das regras puras
- Modify: `app/src/main/kotlin/app/hunter/app/ui/HunterMap.kt` (camada de motos anônimas vira camada de bonecos; interpolação), `app/src/main/kotlin/app/hunter/app/ui/MapScreen.kt` (botão e explicação)

**Interfaces:**
- Consumes: `Vizinho`, `Veiculo`, `NearbyViewModel.bonecos/visivelAgora/alternarInvisivel`, `VisibilidadePrefs` (Task 2).
- Produces: `fun bonecoBitmap(veiculo: Veiculo, anel: Boolean, escuro: Boolean, tamanhoPx: Int): Bitmap` (boneco de frente: moto capacete laranja, carro boné cinza-claro; base elíptica translúcida; **sem** seta, a seta é um ícone separado); `fun setaBitmap(escuro: Boolean, tamanhoPx: Int): Bitmap` (seta da base, gira com `rumo` na camada); função pura `chaveDoIcone(veiculo, anel, escuro): String`; função pura `posicaoInterpolada(de: Pair<Double,Double>, para: Pair<Double,Double>, tMs: Long, duracaoMs: Long = 2000): Pair<Double,Double>`.

- [ ] **Step 1: Testes puros**: `chaveDoIcone` distinta para as 8 combinações; `posicaoInterpolada` em t=0, metade, ≥ duração e duração 0; mapeamento de lista de `Vizinho` para features do mapa sem `uid`/nome (só `id`, `rumo`, `icone`); a própria sessão excluída.
- [ ] **Step 2:** `:app:testDebugUnitTest --tests "*Boneco*"`; falham.
- [ ] **Step 3:** Implementar: ícones desenhados em código seguindo o mockup C (cabeça, capacete/boné, ombros, base elíptica, seta separada que gira com `rumo`; **o boneco nunca gira**), um ícone por variante registrado como as motos cinzas; interpolação de 2 s entre listas; botão "Invisível" (olho; alterna `alternarInvisivel`, estado visível/invisível claro, leitor de tela "Ficar invisível"/"Voltar a aparecer") junto dos botões do mapa, no mapa livre e em navegação, sem sobrepor faixa do topo/pílula/botões da navegação em paisagem, botão Avisar nem PerigoCard (siga as folgas de `MapScreen.kt`); explicação única (folha) antes da primeira publicação: "Outros usuários por perto veem um boneco seu, sem nome, a uma posição aproximada. Dá para ficar invisível no mapa." com botões "Entendi, aparecer" e "Agora não" (agora não = invisível); tocar no boneco de quem procura rolê abre o cartão que já existe; tocar em visível-só abre um cartão mínimo com "Bloquear" e "Denunciar" (usa o fluxo existente com a sessão); faixa/leitor de tela "N pessoas por perto". Retire as motos cinzas antigas e seus ícones sem deixar código morto.
- [ ] **Step 4:** Suíte completa e `:app:assembleDebug` passam; commit `feat(bonecos): boneco do Rumo no mapa, botao Invisivel e explicacao unica`.

### Task 4: Docs, roteiro de teste manual e CHANGELOG

**Files:**
- Modify: `docs/ARQUITETURA.md`, `docs/ROLE-POR-PERTO.md` (se faltar), `CHANGELOG.md`, `docs/TESTES-MANUAIS-ROLE-POR-PERTO.md` (ou novo `docs/TESTES-MANUAIS-BONECOS.md`)

**Interfaces:** nenhuma.

- [ ] **Step 1:** `ARQUITETURA.md` seção "Bonecos por perto" (o que aparece, desvio 50–100 m, quando some, invisível, protocolo, custo, kill switch `BONECOS_LIGADO`, riscos de privacidade); roteiro manual com dois aparelhos (moto e carro se veem, invisível some na hora, parado 5 min, procurar rolê exige visível, bloquear/denunciar, explicação única, tema claro/escuro, paisagem sem sobreposição, sem rede/servidor antigo); `CHANGELOG.md` "Não lançado" avisando que o **servidor deve ser publicado antes do app** (workflow `deploy-nearby`, só com confirmação do dono). Não inventar fatos: conferir no código e nos relatórios.
- [ ] **Step 2:** `git diff --stat` conferido; commit `docs: bonecos por perto (arquitetura, roteiro de teste e changelog)`.
