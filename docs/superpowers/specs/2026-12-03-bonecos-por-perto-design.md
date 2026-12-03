# Bonecos dos usuários por perto — desenho

Data: 2026-12-03. Estado: **proposta para aprovação, nada implementado**. Itens "(decisão minha)" são palpites do desenho, não pedidos do dono.

## Por quê

O dono quer ver, como no Waze, **quem mais está usando o Rumo por perto**, representado por um boneco original do Rumo. Hoje o Rolê por perto já mostra motos anônimas, mas só de quem está "procurando rolê", em cinza, e com desvio de 200 a 400 m.

## Decisões do dono

- **Qualquer usuário do Rumo por perto** aparece, com **opção de ficar invisível**.
- Só o **boneco anônimo**, com o **tipo de veículo** (moto ou carro): sem nome, velocidade, histórico ou qualquer outro dado.
- Posição **com desvio de 50 a 100 m**.
- Os bonecos **substituem as motos cinzas** do Rolê por perto.
- Estilo visual: **opção C** dos mockups: um bonequinho de frente (cabeça com capacete, ombros) sobre uma base redonda, com uma **seta na base** apontando a direção. Moto: capacete laranja; carro: boné/viseira cinza-claro. Anel laranja tracejado ao redor de quem procura rolê e combina com a pessoa (como o anel de hoje).

## Objetivos, não objetivos e anti-objetivos

- Objetivo: ver os usuários próximos no mapa em poucos segundos, com atualização suave, sem custo que estoure o plano gratuito; ficar invisível funciona na hora e vale para todos.
- Não objetivo: nome, foto, mensagens, "seguir" alguém, histórico de trilhas, ranking, aparecer para quem não está com o app aberto.
- Anti-objetivo: revelar a posição real de alguém (média de várias leituras, rastreio de uma pessoa ao longo do dia, ligar boneco a conta); mostrar alguém que se declarou invisível; virar ferramenta de perseguição.

## Quando uma pessoa aparece (decisão minha)

- Só com o app **aberto no mapa ou em navegação**, e com **conta logada**; some sozinha ao fechar o app, parar de publicar ou perder o sinal (≈ 2 min sem atualização, como a presença do Rolê por perto).
- **Padrão: visível**, com uma explicação única na primeira vez (como a dos avisos): "Outros usuários por perto veem um boneco seu, sem nome, a uma posição aproximada. Dá para ficar invisível no mapa." A pessoa confirma antes de começar a aparecer.
- **Chave "Invisível"** à mão no mapa (botão com olho). Ligada: para de publicar posição e some na hora dos mapas dos outros; continua vendo os outros. A escolha fica guardada no aparelho.
- **Procurar rolê** exige estar visível (invisível: a folha "Procurando rolê" avisa "Ligue a visibilidade para procurar rolê").
- Parado (velocidade quase zero) por mais de 5 min: some do mapa dos outros até voltar a andar (evita mostrar onde alguém parou, ex. em casa). (decisão minha)

## Privacidade e anti-rastreio (decisão minha)

- Desvio **50 a 100 m**, calculado por HMAC do `uid`, da data e de um segredo do servidor (a mesma técnica de `fuzzOffset` do Rolê por perto, agora com faixa menor), **estável por pessoa e por dia**: ligar e desligar não dá desvios diferentes para tirar a média.
- Posição real **só em memória** do servidor e nos anexos do socket, nunca gravada em disco/histórico; o que os outros recebem é só a posição desviada, o rumo (arredondado a 10°) e o tipo de veículo; id de sessão aleatório (o mesmo registro do Rolê por perto, ver "Decisões de detalhe") trocado a cada conexão (não dá para seguir alguém de uma sessão para outra).
- Aviso de privacidade na explicação única; texto citado em `ARQUITETURA.md` para a política de privacidade do dono.

## Como funciona (decisão minha)

- **Reaproveita o servidor em tempo real** (`rumo-nearby`: WebSocket com hibernação, uma `Celula` por quadrado de 1° x 1°, login pelo ID token do Firebase, bloqueios, denúncias e suspensão). A `Celula` passa a conhecer **dois tipos de presença**: quem **procura rolê** (como hoje) e quem **só está visível** (novo). Mensagem nova do app: `visivel` (liga/desliga a publicação) e `posicao` continua publicando.
- O servidor devolve a cada conexão uma lista de **bonecos** (`vizinhos` estendido): `{sessao, lat, lon, rumo, veiculo, procurando, combina}`, só dos que estão a até **5 km** (raio de visibilidade, decisão minha) e no máximo **60** por conexão, os mais próximos primeiro; no máximo 1 lista a cada 2 s por conexão.
- **Moto e carro**: hoje a `Celula` de moto e a de carro são separadas e nunca se veem. Para os bonecos "de todo mundo", cada pessoa **publica** no quadrado do **seu** tipo e **recebe** dos dois tipos (conexão extra só de leitura ao tipo oposto, quando visível). Para quem procura rolê, nada muda (moto só vê moto procurando).
- **Bloqueios** e **suspensão** valem também para os bonecos (quem eu bloqueei some do meu mapa e vice-versa).
- Custo: cada atualização de posição é uma mensagem do celular; as listas devolvidas aos vizinhos não são cobradas. Atualização de posição a cada **15 s** andando (30 s com baixa velocidade). Cobertura e custo detalhados em `docs/ROLE-POR-PERTO.md`.

## App (decisão minha)

- Camada de bonecos no mapa substituindo as motos cinzas (`nearby` já tem a camada; trocar o ícone e os dados): um ícone por (veículo, anel combina sim/não) × (tema claro/escuro), com a **seta da base** girando com o rumo e o boneco **sempre de frente** (o boneco não gira de ponta-cabeça). Tamanho ~40 dp. Tocar abre o cartão que já existe para quem procura rolê; para quem está só visível, **sem cartão** (não há o que mostrar além do boneco) exceto "Bloquear" e "Denunciar" no toque.
- Botão "Invisível" (olho) junto aos botões do mapa, no mapa livre e em navegação, sem sobrepor a faixa do topo/pílula/botões da navegação em paisagem nem o botão Avisar.
- Posição própria nunca aparece como boneco (só a seta atual da pessoa).
- Atualização suave: o boneco anda entre uma lista e a seguinte (interpolação), sem pulos.
- Textos em português; leitor de tela anuncia "N pessoas por perto".

## Decisões de detalhe (decisão minha, resultado da checagem do desenho)

- **Divisas de quadrado:** a pessoa publica no quadrado onde está e lê de **todos os quadrados que o raio de 5 km toca** (no máximo 4), como o Rolê por perto já faz com o raio da busca. A leitura do tipo oposto de veículo repete a lista de quadrados, então o pior caso perto de uma esquina é 1 de publicar + 3 de ler do próprio tipo + 4 do tipo oposto; no meio do quadrado são 1 + 1. A leitura do tipo oposto só roda com o app visível.
- **Uma pessoa, um registro e um id de sessão:** o id aleatório de sessão é o mesmo da presença do Rolê por perto (trocado a cada conexão, como hoje); **retiro** a frase de "id diferente do Rolê por perto". Quem procura rolê aparece **uma vez** na lista, com `procurando: true`. Quem está só visível é o mesmo registro de presença **sem os parâmetros de rolê** (`rolê = null`): a busca por par, a proposta de encontro e o alarme de expiração os ignoram. `resolverSessao` (cartão, Bloquear, Denunciar) aceita os dois tipos, pois é a mesma tabela de presença.
- **Filtro e ordem sem vazar a posição real:** o raio de 5 km, o corte de 60 e a ordem usam a **posição desviada** do alvo (a do que os outros recebem), com a margem de desvio que a presença já usa (`MARGEM_DESVIO_M`), para não dar para localizar a posição real por tentativa. A regra de "parado" também decide só pelo servidor, nunca expõe o motivo ao cliente.
- **Parado:** o servidor compara posições reais consecutivas; deslocamento menor que 30 m em 5 min esconde a pessoa da lista dos outros (o tremor do GPS fica abaixo disso). Quem procura rolê ou está em encontro **não** é escondido (pode estar esperando no ponto marcado). A velocidade é calculada pelas posições; a regra de rejeitar mais de 250 km/h continua valendo.
- **Leitor do tipo oposto:** conexão de somente leitura (parâmetro novo, ex.: `ro=1&v=<tipo oposto>`): não publica, não conta como presença nem para expiração, não entra em bloqueios; os bonecos do outro tipo aparecem **sem o anel** de combina (só quem procura do mesmo tipo tem anel). O padrão antigo (`v=m`, sem `ro`) continua igual.
- **Invisível na hora:** `visivel:false` tira a pessoa da presença e **empurra a lista nova na hora** aos vizinhos (a remoção não espera o intervalo de 2 s). Ligar invisível para a busca de rolê e cancela as propostas da pessoa; se ela está em um encontro, continua vista pelos participantes do encontro até ele acabar (é o que a pessoa combinou). Invisível não aparece nem como boneco nem como procurando.
- **Movimento:** o boneco anima até a posição nova em 2 s e fica parado até a próxima atualização (15 s andando / 30 s devagar); sem extrapolação (a lista não leva velocidade).
- **Custo e botão de emergência:** no máximo **500** visíveis por quadrado (acima disso, quem entra depois não aparece e o app mostra "muitas pessoas na região"); variável do Worker `BONECOS_LIGADO` (padrão ligado) funciona como botão de desligar sem republicar o app (desligada, `visivel` é recusado com `indisponivel`).
- **Reinstalação:** o estado "invisível" fica só no aparelho; reinstalar volta ao padrão "visível após a explicação". É intencional (o servidor não guarda preferência por pessoa).

## Fora desta etapa

Aparecer com o app em segundo plano; chat; ver a rota de outra pessoa; filtros ("só motos").

## Plano de tarefas (cada uma com testes e revisão)

1. **Servidor**: presença "visível" na `Celula` (mensagem `visivel`, tipo de veículo, desvio 50–100 m por pessoa/dia, parado >5 min some, raio de 5 km, limite 60, id de sessão por conexão), testes unitários e de integração, doc em `docs/ROLE-POR-PERTO.md`.
2. **App, dados**: protocolo (mensagens novas), ligação ao `NearbyClient`/`NearbyViewModel` (conexão de leitura ao tipo oposto), preferência "invisível", explicação única; testes.
3. **App, visual**: desenho do boneco opção C (ícones por veículo × anel × tema), camada no mapa substituindo as motos cinzas, interpolação, botão Invisível, toque com Bloquear/Denunciar.
4. **Docs, roteiro de teste manual, CHANGELOG**.

Ordem: 1 → (publicar servidor, só com confirmação do dono) → 2 → 3 → 4.

## Riscos

- Aparecer para desconhecidos é sensível: mitigado por desvio estável, só em memória, id trocado por conexão, some parado, invisível imediato e explicação clara. Sem moderação manual além das denúncias já existentes.
- Rastreio pela diferença de posição entre sessões: id novo a cada conexão e desvio fixo por dia reduzem, não eliminam; aceito para o v1.
- Cota gratuita: mensagens de posição de todos os usuários ativos; calcular antes de crescer (ver teste de carga em `docs/ROLE-POR-PERTO.md`).
- Duas conexões (própria + tipo oposto) por quadrado dobram conexões; a leitura do tipo oposto só roda com o app visível.
