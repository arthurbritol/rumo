# Proxy do Overpass — desenho e plano

Data: 2026-11-30. Estado: **implementado na branch `feat/overpass-proxy`, pendente de publicação**. Itens marcados "(decisão minha)" são palpites do desenho, não pedidos do dono.

## Por quê

O app consulta o Overpass (OpenStreetMap) direto dos servidores públicos (`overpass-api.de`, `maps.mail.ru`, `overpass.kumi.systems`) para os avisos de perigo (`OverpassPerigoSource`) e para as sugestões de lugares (`OverpassLugarSource`). Esses servidores caem, dão 502/429 e estouram o tempo; hoje o único amortecedor é o cache local por aparelho. O dono sentiu **falhas e quedas** como o problema principal.

## Decisões do dono

- Objetivo: falhar menos e cair menos.
- Se o proxy cair, o app **volta a consultar os servidores públicos** diretamente, como hoje.
- Um Worker novo no Cloudflare, na conta já usada (publicação pelo GitHub Actions, como `workers/traffic-proxy`).
- Passam pelo proxy as duas buscas de hoje, perigos e lugares, sempre por quadrado de 0,1°.
- O Worker **não aceita consulta livre**: só os dois tipos de busca, montados por ele a partir do quadrado; assim não vira um Overpass aberto.
- Sem login: funciona também para quem não entrou na conta. Não recebe posição exata nem identificação de conta.
- Resiliência: tenta os 3 espelhos em ordem; guarda a resposta no cache do Cloudflare; se todos falharem, entrega a última resposta guardada, marcada como antiga.

## Objetivos, não objetivos e anti-objetivos

- Objetivo: reduzir erros de busca vistos pelo usuário; um quadrado já pedido por alguém na mesma região não toca o Overpass de novo; o app nunca fica pior do que hoje.
- Não objetivo: hospedar nosso próprio Overpass; login ou cota por usuário; novos tipos de consulta; mudar o cache local de 30 dias do app; mudar o que o app mostra.
- Anti-objetivo: o proxy virar um relay aberto do Overpass (consulta livre, quadrados gigantes, fora do Brasil); o app depender dele a ponto de quebrar quando ele cair; guardar resposta incompleta (`remark`, vazia por erro) como se fosse boa.

## Contrato do Worker (decisão minha)

- Nome `rumo-overpass`, pasta `workers/overpass-proxy`, estilo e testes (`node --test`) como `workers/traffic-proxy`.
- `GET /v1/{tipo}/{ix}/{iy}` onde `tipo` é `perigos` ou `lugares` e `ix,iy` são os índices inteiros do quadrado de 0,1° (o mesmo `TileId` do app: `sul = iy/10 - 90`, `oeste = ix/10 - 180`). O Worker calcula o retângulo com 4 casas e monta a consulta OverpassQL **igual** à do app (mesmos filtros), com `[out:json][timeout:25]` e `out center tags`.
- Valida: método GET/HEAD, tipo conhecido, índices inteiros dentro do retângulo do Brasil (como o `traffic-proxy`), senão 404/400. Qualquer outro caminho: 404.
- Resposta 200: o JSON do Overpass sem alteração, com `content-type: application/json`, `access-control-allow-origin: *` e `x-rumo-origem: fresco|cache|antigo`. Falha total sem cópia guardada: 502 `{"erro": ...}` com `cache-control: no-store`.
- Espelhos: mesma lista e ordem do app, tempo máximo por tentativa (~12 s, abaixo do limite do Worker), 429/502/504, timeout e JSON com `remark` contam como falha; um espelho que falhou fica de lado por 10 minutos dentro do isolado (melhor esforço; sem estado durável).
- Cache (Durable Object, ver "Decisão posterior"): cópia "fresca" com validade de **24 h para perigos e 7 dias para lugares** e cópia "antiga" com 30 dias. Ordem: fresca → espelhos → antiga → 502. Só grava resposta 200 que seja JSON válido, sem `remark` e com `elements` (lista, pode ser vazia).
- Limites do plano grátis do Cloudflare (100 mil pedidos/dia) não são problema nesta escala; o cache reduz as chamadas aos espelhos.

## App (decisão minha)

- `BuildConfig.OVERPASS_PROXY_URL` (vem do CI pela variável `OVERPASS_PROXY_URL`; vazio = proxy desligado e tudo como hoje), no mesmo padrão de `TRAFFIC_TILE_URL`/`NEARBY_URL`.
- Uma fonte composta `ProxyOuEspelhos` (no módulo `navigation`) para perigos e lugares: com URL configurada, pede `GET {base}/v1/{tipo}/{ix}/{iy}` pelo `Http` do app; qualquer falha (rede, 5xx, 4xx inesperado, JSON inválido, `remark`) cai para a fonte de espelhos atual, com o mesmo recuo e pausa de hoje. Sucesso do proxy passa pelo mesmo `parse` de hoje. O proxy fica "de lado" por alguns minutos depois de falhar para não atrasar cada busca.
- Nada muda nos repositórios, nos caches locais, no Pardal ou nas telas.
- Resposta marcada como antiga pelo proxy é tratada como boa (no máximo 30 dias, a mesma validade do cache local).

## Publicação (ordem importa)

1. Worker novo e workflow de publicação (commit só de workflow, separado do app, regra do projeto). O push na `main` publica sozinho se os segredos `CLOUDFLARE_API_TOKEN` e `CLOUDFLARE_ACCOUNT_ID` existirem (já usados pelo trânsito). **Ação do dono:** ver o endereço `https://rumo-overpass.<subdominio>.workers.dev` no log do workflow e criar a variável do repositório `OVERPASS_PROXY_URL` com esse endereço; testar com um `curl`.
2. Depois, o release do app (o `release.yml` passa a repassar `OVERPASS_PROXY_URL`; mudança de workflow em commit separado).
3. App sem a variável configurada continua como hoje (compatível).

## Plano de tarefas (cada uma com testes e revisão)

1. **Worker `overpass-proxy`**: validação, montagem das consultas (idênticas às do app), espelhos com recuo, cache fresca/antiga, testes com `fetch` e cache simulados; README curto.
2. **Workflow de publicação** (`deploy-overpass-proxy.yml`, só ele no commit) e documento `docs/OVERPASS-PROXY.md` com os passos do dono.
3. **App: cliente e fonte composta** no módulo `navigation`: `ProxyOuEspelhos` para perigos e lugares, `BuildConfig.OVERPASS_PROXY_URL`, ligação em `HunterApp`/onde as fontes são criadas; testes (proxy ok, proxy falha → espelhos, proxy fica de lado, URL vazia = como hoje).
4. **Release workflow** (`ORG_GRADLE_PROJECT_overpassProxyUrl`, commit só do workflow) + documentação, CHANGELOG, roteiro de teste e release do app.

Ordem: 1 → 2 → (publicar Worker, dono cria a variável) → 3 → 4.

## Riscos

- Consultas do Worker e do app divergirem com o tempo (duplicação): mitigado por um teste no Worker com as consultas esperadas e por citar o arquivo do app em comentário; o app sempre pode cair nos espelhos.
- Armazém por Durable Object: um valor guarda ~2 MB no máximo, então quadrados muito densos são servidos mas não guardados.
- O proxy depende dos mesmos 3 servidores públicos: ele reduz queda percebida (cache, cópia antiga), não elimina a causa.
- Limite de CPU/tempo do Worker no plano grátis: sem processamento do corpo além de validar JSON; teto de tempo por espelho.

## Decisões de detalhe (decisão minha, resultado da revisão do desenho)

- **Cópia antiga**: o app ignora `x-rumo-origem` (o cabeçalho existe só para depuração e testes do Worker) e trata qualquer 200 válido do proxy como bom, gravando no cache local com a hora atual. Pior caso: um perigo com até 30 dias (a validade que o cache local já tem hoje); aceito porque a alternativa é erro.
- **Consultas iguais às do app**: as duas consultas do app são função pura do quadrado (`TileId`, retângulo com `%.4f`, `Locale.ROOT`); o Worker as replica caractere a caractere e um teste do Worker compara com as strings esperadas (copiadas de `PerigoOverpass.consulta` e `LugarOverpass.consulta`).
- **Tempos**: o `Http` do app usa conexão 6 s e leitura 25 s com 1 tentativa; o Worker limita cada espelho a ~14 s e o total a ~22 s (3 espelhos), para o proxy responder antes do app desistir.
- **Brasil**: reaproveitar exatamente `BRAZIL` do `traffic-proxy` (já tem folga nas fronteiras), aplicado ao quadrado.
- **Janelas**: espelho que falhou fica de lado 10 min dentro do isolado do Worker (como no app); no app, o proxy que falhou fica de lado 5 min (relógio injetável nos testes) e as buscas vão direto aos espelhos nesse período.

## Decisão posterior

O cache é um armazém em Durable Object (a Cache API não funciona em `workers.dev`): uma entrada por quadrado, global, com o
corpo cru e o instante da gravação; fresca ou antiga é decidido no Worker. A gravação roda em `ctx.waitUntil`.
