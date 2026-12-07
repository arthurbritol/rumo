# Rolê por perto

O "Rolê por perto" mostra, em tempo quase real, outros motociclistas do Rumo que estão por perto procurando o mesmo tipo de rolê (ritmo, distância e parada que combinam), **sem revelar quem são nem onde estão de verdade**: cada pessoa aparece só com um id aleatório de sessão e uma posição com desvio de 50 a 100 m. Dá para propor um ponto de encontro, entrar na proposta de outra pessoa, bloquear e denunciar, e virar amigo depois do encontro (se os dois quiserem).

O servidor é um Cloudflare Worker com Durable Objects (pasta `workers/nearby`). O app abre uma conexão WebSocket por quadrado de 1° x 1° que o raio escolhido toca. Documentos relacionados: [spec](superpowers/specs/2026-11-11-role-por-perto-design.md), [roteiro de testes com aparelhos](TESTES-MANUAIS-ROLE-POR-PERTO.md), [conferência da lista "está pronto"](ROLE-POR-PERTO-PRONTO.md).

## Arquitetura

```mermaid
flowchart LR
    app["App Android<br/>(pacote app.hunter.nearby)"]
    fb[("Firebase Auth<br/>(ID token)")]
    w["Worker rumo-nearby<br/>src/index.js<br/>confere o token, valida o quadrado"]
    c1["Durable Object Celula<br/>quadrado -21:-41<br/>presença, propostas, encontros"]
    c2["Durable Object Celula<br/>outro quadrado"]
    ct["Durable Object Conta<br/>uma por uid<br/>espera, bloqueios, denúncias,<br/>marcas de amizade, suspensão"]
    ow["Dono do Rumo<br/>/admin/denuncias<br/>/admin/suspensao"]

    app -- "obtém o ID token" --> fb
    app == "WebSocket /ws?cell=...&t=token<br/>(um por quadrado tocado)" ==> w
    w -- "x-rumo-uid / x-rumo-exp<br/>(só do token verificado)" --> c1
    w --> c2
    c1 <-- "fetch interno" --> ct
    c2 <-- "fetch interno" --> ct
    ow -- "Bearer ADMIN_TOKEN" --> w
    w -- "rotas do dono" --> ct
```

- **Celula**: um Durable Object por quadrado de 1° x 1° (cerca de 111 km). Guarda quem está procurando (sessão anônima, posição real só em memória e nos anexos do socket, posição aproximada para os outros), as propostas e os encontros cujo ponto cai no quadrado. Usa a API de hibernação dos WebSockets e um alarme de 30 s que expira quem ficou 2 minutos sem sinal.
- **Conta**: um Durable Object por `uid`, para o que vale em qualquer lugar: espera de 5 min entre propostas, bloqueios (simétricos), denúncias, marcas de "quero ser amigo" (24 h) e suspensão. Há ainda uma Conta reservada que serve de índice de denúncias para o dono.
- O Firestore **não** participa da posição nem dos encontros; continua cuidando só de conta, amigos e rolês em grupo. A única ponte é o fim do encontro, que entrega o `uid` de quem marcou "quero ser amigo" aos dois lados para o app usar o convite de amizade que já existia.
- O servidor nunca envia `uid`, nome, e-mail, modelo da moto nem posição exata a quem não deve; os clientes só conhecem o id aleatório da sessão.

## Protocolo

Mensagens JSON, uma conexão por quadrado. Limite de 2 KB por mensagem; qualquer coisa fora do formato vira `erro` `mensagem_invalida`. Atualização de posição: **30 s** procurando e **10 s** em encontro (o servidor ignora posições com menos de 10 s de intervalo).

| Do app para o servidor | Campos | Para quê |
|---|---|---|
| `procurar` | `ritmo`, `distancia`, `parada`, `raioKm` (5 a 20) | liga a busca |
| `parar` | | desliga a busca (quem está visível continua como boneco) |
| `visivel` | `v` (booleano) | liga (`true`) ou desliga (`false`, "invisível") o boneco; ver [Bonecos por perto](#bonecos-por-perto) |
| `posicao` | `lat`, `lon`, `rumo`, `vel`, `distKm`, `etaMin` | posição real; vira posição aproximada para os vizinhos |
| `proposta` | `lat`, `lon`, `vagas` (2 a 8) | propõe um encontro no ponto (quadrado do ponto) |
| `cancelar` / `entrar {id}` / `sair` | | gerencia a participação |
| `bloquear {sessao}` / `denunciar {sessao, motivo}` | motivo: `incomodo`, `comportamento`, `falso`, `outro` | segurança; só o id opaco da sessão |
| `amigo {sessao}` / `amigo_ack {uid}` | | "quero ser amigo" e confirmação de entrega |

| Do servidor para o app | Conteúdo |
|---|---|
| `vizinhos` | lista de `{sessao, lat, lon, rumo, veiculo, procurando, combina}` (posição aproximada; rumo arredondado a 10°); quem procura rolê leva também `ritmo`, `distancia`, `parada` |
| `propostas` | propostas abertas no raio: ponto, vagas livres e total, preferências, `combina`; nunca quem propôs |
| `encontro` | ponto, vagas livres, `eu` e participantes (ids opacos; posição aproximada, real a menos de 1 km do ponto; distância e tempo) |
| `fim` | motivo: chegaram, cancelado, expirou, ninguém chegou, saiu |
| `amigo_confirmado` | `uid` do outro, só quando os dois marcaram |
| `erro` | `codigo`: por exemplo `mensagem_invalida`, `nao_procurando`, `posicao_implausivel`, `cheio`, `espera`, `ja_tem_proposta`, `ja_em_encontro`, `ponto_invalido`, `inexistente`, `limite`, `suspenso`, `indisponivel`, `somente_leitura`, `invisivel` |

Conexão: `GET /ws?cell=<lat>:<lon>[&v=m|c][&ro=1]&t=<ID token>` (e `&enc=<id>` para a conexão extra de um encontro; `ro=1` é o leitor do tipo oposto dos bonecos, exige `v` explícito e não combina com `enc`: 400). Respostas: 401 sem token ou token inválido, 404 quadrado malformado ou fora do Brasil, 426 sem `Upgrade`, 500 `server not configured`. O token vale 1 h: o app renova e reconecta; o servidor fecha a conexão que passar do `exp` (com tolerância de 300 s para relógio errado).

## Decisões e por que o Firestore não serve

**Por que não o Firestore.** Cada pessoa que escreve a posição precisa ser lida por todos os vizinhos. Com N pessoas na mesma região, cada uma escrevendo a cada 30 s, são N escritas e N x N leituras por intervalo; contando as duas pontas, cerca de 2 x N² leituras por minuto. Com N = 100 isso dá 20.000 leituras por minuto, e a cota gratuita do Firestore (50 mil leituras por dia) acaba em cerca de 3 minutos. Mesmo no plano pago o custo cresce com o quadrado de N. No servidor em tempo real, cada mensagem **enviada pelo celular** é cobrada (20 mensagens = 1 requisição) e as que o servidor **devolve** aos vizinhos não são: o custo cresce com N.

Outras decisões:

- **Quadrados de 1° x 1°, um Durable Object por quadrado**: um raio de até 20 km toca no máximo 4 quadrados (1 na maioria dos casos). Escala acrescentando quadrados, sem reescrever.
- **Estado global por pessoa numa Conta por `uid`**: espera, bloqueios e suspensão valem em qualquer quadrado.
- **Cada encontro vive na Celula do quadrado do ponto**; os participantes abrem uma conexão extra para ela.
- **Posição aproximada**: desvio de 50 a 100 m (antes dos bonecos por perto era de 200 a 400 m; hoje é um único desvio por pessoa, o mesmo para rolê, encontro e boneco) calculado por HMAC do `uid`, da data e de um segredo do servidor, estável por pessoa e por dia (ligar e desligar não dá desvios diferentes para tirar a média).
- **Posição real só a menos de 1 km do ponto**, dentro do encontro, e só enquanto ele durar.
- **Servidor decide a chegada** (menos de 100 m do ponto) e rejeita posição com velocidade acima de 250 km/h ou salto de mais de 50 km em menos de 60 s.
- **Sem notificação com o app fechado** e sem permissão de localização em segundo plano: o app usa o serviço em primeiro plano que já existia.

## Custo e capacidade medidos

### Limites do plano gratuito (conferidos na página de preços da Cloudflare em 19/11/2026)

| Recurso (Workers/Durable Objects, plano gratuito) | Limite diário |
|---|---|
| Requisições | 100.000 |
| Duração | 13.000 GB-s |
| Linhas lidas no SQLite | 5 milhões |
| Linhas gravadas no SQLite | 100.000 |
| Dados armazenados (SQL), total | 5 GB |

Passando de um limite, as operações daquele tipo **falham com erro** até as 00:00 UTC; o app mostra "Rolê por perto indisponível agora" e tenta de novo. Mensagens de WebSocket recebidas pelo Durable Object contam 20 para 1; as enviadas pelo servidor e os pings de protocolo não são cobrados.

### Como o teste foi feito

`workers/nearby/loadtest/simulate.js`, **local**: sobe `wrangler dev` (workerd, na mesma máquina) com `loadtest/worker.js`, que é o roteador de produção aceitando uma chave de teste no lugar das chaves do Google. O simulador gera um par RSA, assina ID tokens RS256 (um `uid` por conexão) e abre 100 WebSockets no mesmo quadrado (`-21:-41`, posições espalhadas em cerca de 4 km, raio 5 km). Cada um manda `procurar` e depois `posicao` a cada 30 s (desfasados), com deslocamento de até 50 m, e 3 encontros são exercitados (propor, 2 entradas por conexão extra, posição a cada 10 s, cancelar). 5 conexões mandam também uma mensagem inválida a cada 10 s só para medir o tempo de ida e volta (o servidor responde `erro` na hora); essas "sondas" ficam fora das contas de custo.

```
cd workers/nearby
npm install
node loadtest/simulate.js                                   # 100 conexões, 300 s, 3 encontros
node loadtest/simulate.js --conexoes 100 --duracao 300 --json resultado.json
```

Opções: `--conexoes`, `--duracao` (s), `--encontros`, `--intervalo` (s entre posições de quem procura), `--porta`, `--limite-diario`, `--json`. Ele nunca fala com o servidor publicado (a produção exige token real do Firebase e o plano gratuito tem cota diária). Os arquivos `loadtest/.dev.vars` e a pasta de estado temporária são apagados ao fim.

### Resultado (execução completa de 5 minutos, 100 conexões, na máquina de desenvolvimento, Windows 11)

| Medida | Valor |
|---|---|
| Conexões abertas (+ extras de encontro) | 100 (+6) |
| Duração | 304,7 s |
| Mensagens enviadas, como o app | 1.402 (média 276 por minuto: 414, 248, 248, 247, 245; o 1º minuto inclui a abertura e os 3 encontros) |
| Por tipo | `procurar` 100, `posicao` 1.290, `proposta` 3, `entrar` 6, `cancelar` 3 |
| Por pessoa | 2,76 mensagens por minuto (2,45 em regime, sem a abertura) |
| Mensagens recebidas pelos clientes | 15.434 (`vizinhos` 14.269, `propostas` 654, `encontro` 357, `fim` 9, `erro` 145 das sondas) |
| Volume recebido / enviado | cerca de 247 MB / 169 KB (cada lista de vizinhos leva ~100 motos) |
| Erros | **0** (aberturas, sockets, quedas antes da hora, erros de protocolo) |
| Vizinhos vistos por conexão no fim | 98,2 de 99 possíveis |
| Tempo de resposta (ida e volta de uma mensagem inválida, 145 amostras) | p50 56 ms, p95 477 ms, máximo 1.115 ms |
| Abrir uma conexão (inclui conferir o token RS256) | p50 1,15 s, p95 3,68 s (100 conexões abrindo em lotes de 20 num servidor local) |
| Da abertura à 1ª lista de vizinhos | p50 0,52 s, p95 2,61 s |

Uma execução anterior com a mesma configuração (antes de eu corrigir um erro do simulador: os participantes extras saltavam centenas de metros entre posições e o servidor, corretamente, respondia `posicao_implausivel`) teve 1.397 mensagens enviadas, 0 erros de conexão e valores semelhantes.

### Conta de custo (regra 20 para 1)

- No teste de 5 min: 1.402 mensagens / 20 = **70 requisições** de Durable Object, mais 106 conexões abertas = **176 requisições**.
- Projeção para 100 pessoas procurando 3 h por dia, com a taxa medida por pessoa (2,76 mensagens por minuto): 49.700 mensagens por dia = 2.485 requisições + 100 conexões = **cerca de 2.585 requisições por dia, ou 2,6% do limite de 100.000**. A estimativa da spec (2 posições por minuto, 1.800 requisições) é a mesma ordem de grandeza; a diferença vem das propostas, entradas e da abertura incluídas no teste.
- Mesmo com 10 vezes mais pessoas (1.000), a estimativa seria cerca de 25.850 requisições por dia, abaixo do limite de 100.000.

### O que NÃO foi medido (e por quê)

- **Nenhuma medição contra a Cloudflare de verdade.** O tempo de resposta acima é de uma máquina local, sem rede de internet no meio; o tempo real de um celular em 4G será maior.
- **Alarmes e chamadas Celula para Conta** (contam como requisições na Cloudflare): o alarme roda a cada 30 s por Celula ativa (cerca de 2 por minuto, ou 360 em 3 h por quadrado) e há chamadas à Conta ao procurar, propor e entrar e nas releituras de bloqueio a cada 5 min. O simulador local não conta requisições internas; são estimativas pequenas perto das mensagens, mas **não foram medidas**.
- **Duração (GB-s) e linhas gravadas/lidas do SQLite**: não medidas. A cada atualização de posição o servidor reconstrói e envia a lista de vizinhos a cada vizinho (no máximo uma vez a cada 2 s por conexão); com N pessoas na mesma região isso cresce com N² em **CPU e banda do servidor** (os 247 MB recebidos em 5 min acima são isso), embora não em requisições cobradas. A cota de duração de 13.000 GB-s só será confirmada com uso real.
- **Mais de uma região** e o comportamento perto do limite diário.

## Modelo de ameaças

| Ameaça | O que o sistema faz | Limite / o que não impede |
|---|---|---|
| **Posição falsa (GPS falso)** | O servidor rejeita velocidade acima de 250 km/h e saltos impossíveis, e decide a chegada pela posição enviada | **Não impede** quem usa um app de GPS falso: a posição é a que o celular informa. Quem finge estar no ponto pode "chegar" sem estar lá. Fica registrado como limitação desta versão |
| **Descobrir a posição real de desconhecidos** | O servidor só envia posição aproximada (desvio de 50 a 100 m, estável por pessoa e por dia); a posição real só vai a participantes de encontro a menos de 1 km do ponto; o raio compara a posição real de quem pergunta com a aproximada do alvo, então sondar a borda só revela o que já é público | Quem entra num encontro e chega a menos de 1 km de alguém vê a posição real dela, que também revela o desvio do dia dessa pessoa |
| **Seguir alguém (repetição)** | Desvio estável por `uid` e dia (a média de várias leituras não melhora a precisão); 1 proposta aberta por pessoa; espera de 5 min depois de recusa, expiração ou cancelamento, aplicada por `uid` (ligar e desligar não zera); limite de taxa por conexão; piso de 10 s entre posições | **Reduz, não elimina**: uma pessoa determinada ainda pode combinar propostas e encontros com paciência |
| **Identificar a pessoa** | O servidor nunca envia `uid`, nome, modelo nem e-mail; sessões aleatórias novas a cada vez que liga; o `uid` só é entregue quando as duas pessoas marcam "quero ser amigo" | Quem marca amizade de volta aceita ser identificado por essa pessoa |
| **Assédio** | Bloquear (simétrico: some para os dois, não revela quem bloqueou) e denunciar sem saber quem é, também depois do encontro (24 h); a Conta registra denunciante, denunciado, motivo e posição aproximada | Não há tela para desbloquear nesta versão; o dono lê as denúncias pela rota `/admin/denuncias` (sem painel) |
| **Suspensão automática** | 3 denúncias de pessoas **diferentes**, em 7 dias, **feitas por quem esteve em encontro com o denunciado**, suspendem a pessoa de procurar, propor e entrar até o dono decidir (`/admin/suspensao?acao=tirar`; depois disso só denúncias novas contam). Denúncias feitas só pelo mapa continuam registradas para o dono, mas não contam | Contas descartáveis que entrem juntas num encontro podem suspender uma vítima (o dono reverte); a suspensão pode levar até 5 min para valer em conexões já abertas em outros quadrados; se a Conta não responde, a pessoa pode procurar (falha aberta); há teto de 200 denúncias por Conta |
| **Contas descartáveis** | O login com Firebase exige conta real, e a espera de 5 min e os bloqueios valem por `uid` | Criar várias contas contorna espera e bloqueio. Não há verificação de identidade nem idade mínima de conta |
| **Usar o servidor sem login** | Sem ID token RS256 válido do projeto Firebase não há conexão; o Worker apaga qualquer cabeçalho `x-rumo-*` vindo do cliente e só ele define o `uid` | O token vale 1 h; o servidor fecha a conexão que passar do `exp` |
| **Rotas do dono** | Exigem `Authorization: Bearer <ADMIN_TOKEN>` (comparação em tempo constante); o `uid` do índice é reservado | O `uid` vai na query string (aparece nos logs da Cloudflare) |
| **Esgotar a cota gratuita** | Limite de taxa por conexão; o app mostra "indisponível agora" quando o servidor falha | Muitas contas enviando posição em excesso poderiam gastar a cota diária de todos |

## Como foi testado

- **Unitários (Node, `npm test`)**: geometria e desvio, verificação do ID token, protocolo, "combina", presença, máquina de estados dos encontros, `Conta` (bloqueios, denúncias, amigos, suspensão) e rotas do dono.
- **Integração (`npm run test:int`)**: Durable Objects de verdade no workerd (`@cloudflare/vitest-pool-workers`), com WebSockets reais: privacidade (nenhuma mensagem contém `uid`), expiração por falta de sinal e por `exp` do token, hibernação, encontros (vaga única disputada, entrada por conexão extra, cancelar, sair, expirar), bloqueios e denúncias (inclusive o aviso na hora às Celulas do quadrado vizinho; a seleção dos quadrados tem teste unitário em `test/celula.bloqueio.test.js`), marcas de amizade, suspensão e bonecos por perto (`test/int/celula.visivel.int.test.js`: moto e carro pelo leitor `ro`, invisível na hora, limite de 500, kill switch, cliente antigo).
- **App**: testes de JVM do `sync-core` (estado, mapeamento, quadrados) e do `app` (cliente WebSocket com servidor falso, ViewModel, reconexão).
- **Carga**: `loadtest/simulate.js`, descrito acima.
- **Aparelhos reais**: o roteiro [TESTES-MANUAIS-ROLE-POR-PERTO.md](TESTES-MANUAIS-ROLE-POR-PERTO.md) (cenários 1 a 10) ainda precisa ser executado pelo dono com dois ou mais aparelhos; nada do lado do app foi visto em tela por quem escreveu o código.

## Bonecos por perto

Qualquer pessoa logada com o app aberto no mapa ou em navegação aparece para quem está por perto como um **boneco anônimo** (tipo de veículo, posição desviada e rumo), com opção de ficar invisível. Reaproveita esta mesma infraestrutura; desenho em [superpowers/specs/2026-12-03-bonecos-por-perto-design.md](superpowers/specs/2026-12-03-bonecos-por-perto-design.md). Esta seção descreve o protocolo e o servidor; o comportamento do app está em [ARQUITETURA.md](ARQUITETURA.md) (seção "Bonecos por perto").

**Protocolo.**

- `visivel {v:true}`: cria o registro "só visível" na presença da Celula do quadrado e do tipo de veículo da pessoa (registro de presença com `rolê = null`). Depois disso a pessoa manda `posicao` como quem procura (15 s andando, 30 s devagar; o piso de 10 s e a rejeição acima de 250 km/h continuam). `procurar` usa o **mesmo registro e a mesma sessão** (uma pessoa = um id de sessão, trocado a cada conexão); `parar` volta a só visível.
- `visivel {v:false}` ("invisível"): tira a pessoa da presença na hora e **empurra a lista nova a todos sem esperar o intervalo de 2 s**; para a busca de rolê e cancela a proposta aberta dela (sem participantes). A conexão continua **vendo os outros** (a posição que ela manda passa a servir só para a lista dela, nunca é publicada) e `procurar` responde `erro invisivel`. Num encontro em andamento ela continua vista pelos participantes até ele acabar.
- **Sair do invisível troca o id de sessão** (decisão): `visivel:true` depois de `visivel:false` cria um registro novo, com sessão nova, para quem viu o boneco antes não ligar o "antes" ao "depois". Bloquear/denunciar pela sessão antiga deixa de funcionar a partir daí.
- No máximo 1 `visivel:true` a cada 2 s por conexão: acima disso `erro espera {restanteMs}` e nada muda. `visivel:false` **nunca espera** (mas conta para o próximo `visivel:true`). Repetir o estado atual (visível de novo, invisível de novo) não muda nada nem empurra lista; repetir invisível nunca responde erro.
- Erros de `visivel`: `indisponivel` (bonecos desligados; se a conexão estava invisível, deixa de estar, para `procurar` voltar a ser aceito), `cheio` (já há 500 pessoas na presença do quadrado), `suspenso` (conta suspensa), `espera`.
- **Leitor do tipo oposto**: `GET /ws?cell=...&v=<tipo oposto>&ro=1&t=...`. Moto e carro têm Celulas separadas; cada pessoa publica na do seu tipo e lê a do outro por esta conexão. O leitor só manda `posicao` (a posição de quem olha), `bloquear` e `denunciar` (o resto: `erro somente_leitura`), não entra na presença, não conta para o limite de 500 nem para a expiração, e recebe os bonecos sem anel (`combina:false`). Quadrados: a pessoa publica no quadrado onde está e lê de todos os quadrados que o raio de 5 km toca (no máximo 4), dos dois tipos. **O leitor deve mandar `posicao` com frequência baixa**: o app manda a cada ~60 s ou ao andar mais de 300 m (a posição de quem olha só decide o raio de 5 km). O servidor não tem piso próprio para o leitor além do piso comum de 10 s, então a economia depende do app.
- **Bloqueio entre moto e carro e entre quadrados**: ao bloquear, a Celula avisa na hora (`POST /interno/bloqueio`, só alcançável de outra Celula) a Celula do tipo oposto do mesmo quadrado **e** as Celulas dos dois tipos dos demais quadrados que o raio de 5 km da posição de quem bloqueia toca (`cellsInRadius`; no máximo 7 chamadas perto de uma esquina, 1 no meio do quadrado). As chamadas vão em paralelo, com um prazo único de 2 s; quem recebe só aplica às conexões dela nos dois sentidos e não repassa (sem loop). Falha ou prazo só ficam no log: lá o bloqueio chega na releitura de 5 min da Conta. Sem posição conhecida de quem bloqueia, só o tipo oposto do mesmo quadrado é avisado. Quadrados fora do raio de 5 km (rolê com raio maior, até 20 km) continuam na releitura de 5 min.
- **Lista `vizinhos`** de quem está visível ou é leitor: até **5 km** (quem procura rolê continua vendo quem procura até o raio do rolê, 5 a 20 km), no máximo **60**, os mais próximos primeiro, no máximo 1 lista a cada 2 s por conexão (exceto a remoção de quem ficou invisível e os bloqueios). Cada item: `{sessao, lat, lon, rumo, veiculo: "moto"|"carro", procurando, combina}`; quem procura aparece **uma vez**, com `procurando:true` (e `ritmo`, `distancia`, `parada`). `combina` só é `true` entre duas pessoas do mesmo tipo que procuram rolê e combinam.
- **Cliente antigo** (`v=m`/sem `v`, sem `ro` e sem `visivel`): igual a antes; recebe só quem procura rolê, no raio do rolê (os campos novos `veiculo` e `procurando` vêm a mais).

**Privacidade.**

- Um único desvio de **50 a 100 m** por pessoa e por dia (HMAC do `uid`, da data e de `NEARBY_SECRET`), o mesmo para boneco, rolê e encontro; a rota de encontro continua mostrando a real só a menos de 1 km do ponto. **Risco conhecido**: por ser um só no dia, o desvio é descobrível por quem conhece a posição real da pessoa uma vez (no encontro, a menos de 1 km, ou vendo-a na rua); a partir daí essa pessoa vê a posição real do boneco dela no resto do dia.
- O raio de 5 km, o corte em 60 e a ordem usam a **posição desviada** do alvo comparada com a real de quem pergunta (a posição desviada de cada alvo é calculada uma vez por rodada de envio, então não há mais o descarte grosseiro pela posição real com `MARGEM_DESVIO_M`): um alvo a 4,95 km reais mas a 5,05 km desviado não aparece, e sondar a borda só revela a posição desviada, que já é pública.
- **Parado**: se a posição real se deslocou menos de 30 m nos últimos 5 min, a pessoa some da lista dos outros até voltar a andar (evita mostrar onde alguém parou, por exemplo em casa). **Falta de histórico conta como parado**: quem acabou de ficar visível só aparece depois de se afastar 30 m da primeira posição (não aparece em casa ao abrir o app); depois disso vale a janela de 5 min. Quem procura rolê ou está num encontro desta Celula não some. **Limitação**: quem está num encontro de **outro** quadrado (conexão extra noutra Celula), sem procurar rolê e parado há 5 min, some do mapa de bonecos (continua no encontro normalmente), porque a Celula da presença não sabe desse encontro. O motivo nunca vai ao cliente. O histórico curto para essa regra (amostras a cada 20 s, ~5 min) fica só em memória e no anexo do socket, como a posição real.
- Nunca vai ao cliente: `uid`, nome, velocidade, histórico, posição real. Bloqueios valem para os bonecos nos dois sentidos (também para o leitor) e suspensão tira a pessoa da presença; o leitor suspenso não recebe ninguém. `bloquear`/`denunciar` aceitam a sessão de quem está só visível.
- Quem está só visível e fica 2 min sem mandar posição some das listas (não é desconectado: volta com a próxima posição); quem procura rolê continua sendo desconectado pelo alarme como antes.

**Limites e kill switch.**

- No máximo **500** pessoas com sinal na presença de cada Celula (quadrado e tipo de veículo); a 501ª recebe `erro cheio` (o app deve mostrar "muitas pessoas na região"). O limite vale também para quem está só visível e volta depois de mais de 120 s sem sinal: a `posicao` dessa volta responde `cheio` e a pessoa sai da presença (o app tenta `visivel` de novo depois). Quem só procura rolê pelo app antigo não é barrado.
- Variável do Worker **`BONECOS_LIGADO`** (`wrangler.toml`, `[vars]`, padrão `"1"`). Com `"0"` (ou `false`/`off`/`nao`), sem republicar o app: `visivel:true` e a `posicao` de quem está só visível respondem `indisponivel` (o app para de publicar), os bonecos somem das listas (quem procura rolê continua aparecendo como antes) e o leitor `ro` responde `indisponivel` e recebe lista vazia. Para desligar: mudar a variável no painel da Cloudflare (ou no `wrangler.toml` e publicar o Worker). Mudar no painel **publica uma versão nova** do Worker: todas as conexões (inclusive encontros) caem e reconectam. O próximo `deploy-nearby` **sobrescreve** o valor do painel com o `"1"` do `wrangler.toml`; para manter desligado, mude também o arquivo.
- **Quem olha não tem teto**: leitores `ro` e invisíveis não entram na presença nem no limite de 500; num quadrado cheio, cada um recebe listas de ~8 KB (60 bonecos) a cada 2 s.
- O alarme de 30 s continua sendo rearmado enquanto houver qualquer conexão, inclusive só leitores `ro` sem encontro: ele também expira tokens e relê os bloqueios feitos noutras Celulas, e as posições do próprio leitor (a cada ~60 s) já acordam a Celula; deixar de rearmá-lo para leitores economizaria pouca duração e tiraria essas duas garantias (decisão: mantido).

**Custo (estimativa, não medida).** Há duas cotas diárias que importam: requisições e **duração**. Requisições: cada `posicao` do celular é uma mensagem cobrada (20 = 1 requisição); as listas devolvidas não são cobradas, mas custam CPU e banda do Durable Object (a cada rodada de envio a Celula percorre os sockets uma vez e resolve os alvos uma vez, com a posição desviada e a regra de parado, e reaproveita para cada pessoa que olha; o filtro por pessoa ainda é proporcional ao número de alvos, então o trabalho por rodada cresce com quem olha x alvos; o limite de 500 e o corte de 60 seguram o pior caso). Por pessoa visível andando: 4 posições por minuto (15 s) na conexão própria; com 30 s devagar, metade; mais ~1 por minuto em cada leitor do tipo oposto (~60 s ou ao andar 300 m). Exemplo: 300 pessoas visíveis 1 h por dia a 15 s, com um leitor cada: 300 x 60 x (4 + 1) = 90.000 mensagens = **4.500 requisições por dia** (4,5% do limite de 100.000), mais aberturas e alarmes. Perto de uma esquina de quadrados a pessoa abre até 1 + 3 + 4 conexões (no meio do quadrado, 1 + 1). **Duração (GB-s), provavelmente a primeira a acabar**: a cota grátis de 13.000 GB-s por dia, a 128 MB por Durable Object, é **~29 h de Celula acordada por dia**, somando todas. Uma Celula com conexões fica acordada: as posições e as listas a acordam e o alarme de 30 s a acorda mesmo sem mensagem. Cada pessoa com o mapa aberto abre **pelo menos 2 Celulas** (a do seu tipo e a do tipo oposto pelo leitor; perto de esquina, até 8), então poucas dezenas de pessoas espalhadas, com o mapa aberto 1 h por dia, já passam da cota. Estourar a duração faz o **Worker inteiro** falhar até 00:00 UTC: rolê por perto, encontros e Avisos, não só os bonecos. **Dados no aparelho**: cada lista de 60 bonecos tem ~8 KB e pode chegar a cada 2 s por conexão: até **~14 MB por hora por conexão** num quadrado cheio, e o leitor do tipo oposto dobra isso. O teste de carga acima ainda não exercita os bonecos: medir antes de crescer (roteiro `docs/TESTES-MANUAIS-BONECOS.md`, cenário 17).

## Endpoints

- `GET /health`: responde `200 ok`.
- `GET /ws?cell=<id>[&v=m|c][&ro=1]&t=<token>` (com `Upgrade: websocket`; opcional `&enc=<id>`): descrito acima.
- `GET /admin/denuncias[?uid=<uid>]` e `POST /admin/suspensao?uid=<uid>&acao=tirar|por`, com `Authorization: Bearer <ADMIN_TOKEN>`: rotas do dono, nunca usadas pelo app.
- `GET /avisos`, `POST /avisos` e `POST /avisos/<id>/voto`: avisos da comunidade, descritos abaixo.

## Avisos da comunidade

Usuários logados avisam **blitz, acidente, buraco, obstáculo na pista e via alagada**; quem está por perto vê o aviso e diz se ele ainda está lá. Desenho: [specs/2026-12-03-avisos-da-comunidade-design.md](superpowers/specs/2026-12-03-avisos-da-comunidade-design.md).

**Onde roda.** No mesmo Worker `rumo-nearby`, em um Durable Object `Avisos` por quadrado de 1° x 1° (o mesmo quadrado de `cellId`), com um registro por aviso no storage SQLite do DO (chave `a:<id>`). Nada no Firestore. Binding `AVISOS`, migração `v2` (`new_sqlite_classes = ["Avisos"]`) no `wrangler.toml`. A cota de criação fica na `Conta` (uma por pessoa), então vale para todos os quadrados.

**Contrato.** Todas as rotas exigem `Authorization: Bearer <ID token do Firebase>` (a mesma conferência do `/ws`; token ausente ou inválido: `401`; o uid reservado do índice é recusado). O Worker não repassa os cabeçalhos do cliente: cria um pedido interno novo, só com `x-rumo-uid` e `x-rumo-cell` definidos por ele (mais `If-None-Match` no `GET` e `content-type`), então nenhum `x-rumo-*` do cliente nem o token chega ao DO. Corpo até 2 KB; JSON malformado ou corpo maior: `400 mensagem_invalida`. Erros vêm como `{"erro": "<código>"}`.

| Rota | Corpo | Respostas |
|---|---|---|
| `GET /avisos?cell=<lat>:<lon>` (com `If-None-Match` opcional) | — | `200 {avisos:[...]}` com `ETag`; `304` sem corpo se o `ETag` não mudou; quadrado malformado ou fora do Brasil: `404` |
| `POST /avisos` | `{tipo, lat, lon, rumo?}` | `201 {aviso}`; `200 {aviso, existente:true}` quando virou voto "sim" numa duplicata; `400 tipo_invalido\|posicao_invalida\|mensagem_invalida`; `403 suspenso`; `429 {erro:"espera", espera:<segundos>}` (com `Retry-After`) |
| `POST /avisos/<lat>:<lon>:<16 hex>/voto` | `{voto:"sim"\|"nao", lat, lon}` | `200 {aviso}`; `200 {removido:true}` no 6º "não"; `404 inexistente` (id malformado, de quadrado fora do Brasil, apagado ou expirado; o id só vale em minúsculas, como o servidor gera); `422 longe`; `400`; `403 suspenso`; `429 espera` (cota de votos) |

Cada aviso na resposta é `{id, tipo, lat, lon, rumo, criadoEm, confirmadoEm, sim, nao, meuVoto}` (tempos em ms desde 1970; `meuVoto` é `"sim"`, `"nao"` ou `null`; `rumo` é inteiro em graus arredondado a 10°, de 0 a 350, ou `null`). **Nunca contém `uid`** de ninguém: quem avisou e quem votou ficam só no servidor (para impedir voto duplo) e são apagados junto com o aviso. O `ETag` depende também do `meuVoto`, então é por pessoa.

O id do aviso carrega o quadrado onde ele foi criado; o voto vai ao DO desse quadrado, mesmo que quem vota esteja no quadrado vizinho (a regra dos 2 km usa a posição enviada).

**Regras.**

- Tipos: `blitz`, `acidente`, `buraco`, `obstaculo`, `alagamento`. Posição: números finitos dentro do retângulo do Brasil (o mesmo do `/ws`); string, `NaN` ou fora do Brasil: `400 posicao_invalida`, sem criar nada.
- Validade sem nenhum "sim" novo, contada do último "sim" (ou da criação): blitz 3 h, acidente 3 h, obstáculo 6 h, via alagada 12 h, buraco 14 dias. Cada "sim" renova a validade inteira; "não" não renova.
- O autor conta como um "sim". Um voto por pessoa por aviso; trocar de voto vale (trocar de "não" para "sim" tira a pessoa da conta dos "não"; o autor também pode trocar).
- Só um "sim" **novo** da pessoa renova a validade (primeiro voto dela ou troca de "não" para "sim"). Repetir o mesmo voto (inclusive o autor criando de novo no mesmo ponto) é idempotente: não renova, não grava e não gasta cota; devolve o aviso como está. Assim ninguém mantém um aviso vivo sozinho.
- Com **6 ou mais pessoas diferentes** em "não", o aviso é apagado na hora (5 mantém).
- Duplicata: criar um aviso do **mesmo tipo** e do **mesmo sentido** (algum dos dois sem `rumo`, ou ângulo entre os rumos menor que 90°) a até **150 m** de outro ativo no mesmo quadrado vira um voto "sim" nele (resposta `existente:true`) e não gasta a cota de avisos, só a de votos (e nenhuma se a pessoa já tinha "sim" nele). Caso raro: se a duplicata só aparece na segunda conferência (outro pedido a criou enquanto a `Conta` liberava a cota de avisos), o "sim" é gravado com a cota de avisos já gasta (não é devolvida). Perto da divisa de quadrado pode sobrar um duplicado (aceito). Pista oposta a menos de 150 m (rumo a 90° ou mais) cria aviso próprio, para não sumir do sentido certo.
- Rumo opcional (sentido da via de quem avisa): `rumo` número finito de 0 a 359,99; ausente, `null`, string, negativo, 360 ou mais vira "sem rumo" (`null`) e **nunca** é motivo de erro. Guardado como veio, sai arredondado a 10° (355 vira 0) em `GET`, criação e voto. O rumo também decide a duplicata (abaixo): quando ela acontece, o rumo de quem confirma não é gravado e vale o do original (inclusive `null`). Avisos guardados antes do campo existir saem com `rumo: null` (o registro é um objeto no storage do DO, sem esquema: não há migração; o campo ausente vale `null`). App antigo ignora o campo novo e continua mandando só `{tipo, lat, lon}`.
- Voto só com a posição enviada a até **2 km** do aviso (senão `422 longe`).
- Criação: **1 a cada 60 s e 10 por hora por pessoa**, contados pela `Conta` (`POST /cota-aviso?uid=<uid>` -> `{ok:true}` ou `409 {ok:false, espera}`; só o DO chama). Recusa não gasta cota.
- Votos (inclusive a duplicata que vira "sim"): **20 por minuto por pessoa**, pela `Conta` (`POST /cota-voto?uid=<uid>`, mesmo formato); excedeu: `429 {erro:"espera", espera}`. Só gasta quando o voto muda algo.
- Conta suspensa (`Conta /suspensao`) não cria nem vota (`403 suspenso`); a leitura segue livre. Sem resposta clara da `Conta` (fora do ar ou lenta, prazo de 3 s), criar e votar falham fechados com `503 indisponivel`.
- `GET` devolve no máximo **300** avisos, os de `confirmadoEm` mais recente primeiro. Aviso expirado ou desmentido **nunca** sai no `GET` nem aceita voto, mesmo antes da varredura.
- Varredura: o alarme do DO roda a cada **10 min** enquanto houver avisos guardados e apaga os expirados e desmentidos.
- Teto de armazenamento: no máximo **1000** avisos guardados por quadrado. Criar com o quadrado cheio apaga antes os vencidos e desmentidos ainda não varridos e, se faltar espaço, os ativos de `confirmadoEm` mais antigo; o cliente não vê erro nenhum (só `201`). Duplicata (voto "sim") não ocupa lugar novo. A lista lida na segunda conferência de duplicata é reaproveitada para o teto (criar lista o quadrado duas vezes, antes e depois da cota).

**Limites conhecidos.** Num quadrado cheio, um aviso novo derruba o ativo menos confirmado do quadrado, mesmo que seja um buraco ainda válido (aceito: 1000 avisos ativos num quadrado já é muito mais do que os 300 que o `GET` mostra). O `GET`, a busca de duplicata e a criação com o quadrado cheio leem todos os avisos guardados do quadrado (no máximo 1000).

**Testes.** Unitários (`npm test`): `test/avisos-regras.test.js` (regras puras: validade nos limites exatos, votos, desmentido, visão sem uid, validação, rumo) e `test/avisos.test.js` (DO, cota da `Conta`, rotas do Worker com tokens de teste, teto de 1000 por quadrado e contrato do `rumo`). Integração (`npm run test:int`): `test/int/avisos.int.test.js` (DO de verdade com SQLite, alarme e `Conta` real).

## O que o dono precisa fazer

1. No GitHub, em Settings > Secrets and variables > Actions > Secrets, criar dois segredos com textos longos e aleatórios (por exemplo 40 caracteres ou mais): `NEARBY_SECRET` e `ADMIN_TOKEN`. Os segredos `CLOUDFLARE_API_TOKEN` e `CLOUDFLARE_ACCOUNT_ID` são os mesmos já usados no servidor de trânsito.
2. Em Actions, rodar o workflow "Servidor de rolê por perto" (Run workflow). Ao final, o log imprime o endereço do servidor (algo como `https://rumo-nearby.<conta>.workers.dev`).
3. Em Settings > Secrets and variables > Actions > Variables, criar a variável de repositório `NEARBY_URL` com esse endereço, sem barra no final.

Sem os segredos o workflow roda os testes e pula a publicação, com um aviso.
