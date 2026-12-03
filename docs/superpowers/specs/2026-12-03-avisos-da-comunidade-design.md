# Avisos de perigo da comunidade — desenho

Data: 2026-12-03. Estado: **proposta para aprovação, nada implementado**. Itens "(decisão minha)" são palpites do desenho, não pedidos do dono.

## Por quê

O Rumo só avisa perigos fixos (radares, lombadas, travessias) vindos do OpenStreetMap e do Pardal. O dono quer o que o Waze tem: **quem está na estrada avisa** blitz, acidente, buraco, obstáculo e via alagada, e os outros usuários veem o aviso e dizem se ele ainda está lá.

## Decisões do dono

- Tipos (cinco): **blitz, acidente, buraco, obstáculo na pista, via alagada**.
- Todos os usuários por perto veem o aviso no mapa, com ícone do tipo.
- Ao tocar no aviso, a pessoa confirma "ainda está aqui" ou "não está mais".
- O aviso some quando **mais de 5 pessoas** indicam que não está mais.

## Objetivos, não objetivos e anti-objetivos

- Objetivo: avisar em poucos toques com o veículo parado ou em movimento; avisos novos aparecem para os outros em no máximo ~1 min; aviso velho ou desmentido some sozinho.
- Não objetivo: moderação manual, ranking/pontos de quem avisa, comentários, fotos, avisos de trânsito/lentidão, avisos fora do Brasil.
- Anti-objetivo: virar canal de spam ou de trote (uma pessoa criar dezenas de avisos ou derrubar avisos de longe); revelar quem avisou; custo que estoure o plano gratuito.

## Onde roda (decisão minha)

O servidor `rumo-nearby` (Cloudflare Workers + Durable Objects, pasta `workers/nearby`) já tem: conferência do ID token do Firebase (`auth.js`), quadrados de 1° x 1° (`geo.js`), a conta por `uid` (`Conta`) com bloqueios e **suspensão**, e o app já usa `NEARBY_URL` (variável do repositório, já definida). Os avisos entram nele como **um novo Durable Object `Avisos`, um por quadrado de 1° x 1°**, com armazenamento próprio (SQLite do DO). Nada no Firestore (limites do plano gratuito, ver `docs/ROLE-POR-PERTO.md`). Sem servidor novo e sem variável nova.

## Contrato do servidor (decisão minha)

Todas as rotas exigem o ID token do Firebase (`Authorization: Bearer`), como o `/ws`; token inválido 401; conta suspensa 403 (só para escrever).

- `GET /avisos?cell=<lat>:<lon>`: avisos ativos do quadrado (máx. 300), cada um `{id, tipo, lat, lon, criadoEm, confirmadoEm, sim, nao, meuVoto}`. Suporta `If-None-Match`/ETag (304 sem corpo). Nunca devolve quem avisou.
- `POST /avisos` `{tipo, lat, lon}`: cria. Se já existir aviso **ativo do mesmo tipo a menos de 150 m**, vira um voto "ainda está aqui" nele (devolve o aviso existente) em vez de criar outro. Limites por pessoa: 1 aviso por 60 s e 10 por hora; excedeu: 429 `espera`.
- `POST /avisos/{id}/voto` `{voto: "sim"|"nao", lat, lon}`: um voto por pessoa por aviso (trocar de voto vale). **Só vale com a posição da pessoa a menos de 2 km do aviso** (senão 422 `longe`), para não derrubar ou manter aviso de longe. O autor do aviso conta como um "sim".
- Posição enviada passa por validação: dentro do Brasil, números finitos (sem prova de GPS; não objetivo).
- `tipo` válido: `blitz`, `acidente`, `buraco`, `obstaculo`, `alagamento` (outro: 400 `tipo_invalido`).

## Ciclo de vida do aviso (decisão minha, valores a ajustar no campo)

- Validade sem nenhum "sim" novo (conta a partir do último "sim" ou da criação): blitz 3 h; acidente 3 h; obstáculo 6 h; via alagada 12 h; buraco 14 dias. Cada "sim" renova a validade inteira.
- Some quando **6 ou mais pessoas diferentes** votam "não" (mais de 5, como o dono pediu). Um voto trocado de "não" para "sim" tira a pessoa da conta.
- Expirado ou desmentido: removido pelo alarme do DO (a cada 10 min) e nunca devolvido por `GET`.
- Dados guardados: `uid` só para impedir voto duplo e limitar taxa, nunca enviado a ninguém; apagado junto com o aviso.

## App (decisão minha)

- Botão "Avisar" no mapa (visível com conta logada e servidor configurado, no mapa livre e em navegação), que abre uma folha com **cinco botões grandes**; um toque registra o aviso na posição atual e mostra "Aviso enviado" (ou "Esse aviso já existia, confirmado"). Sem digitar nada. Sem posição atual: botão desligado com a explicação.
- Pinos no mapa com ícone próprio por tipo (distintos dos radares/lombadas) e anel cinza quando o último "sim" é antigo (> metade da validade). Tocar abre o cartão: tipo, "há N min", "N confirmaram", botões **"Ainda está aqui"** e **"Não está mais"** (desligados com a explicação "chegue perto para confirmar" se estiver a mais de 2 km), e o voto já dado marcado.
- Busca: com o mapa aberto ou em navegação, a cada 60 s pede (com ETag) os quadrados tocados pela tela e pela rota à frente (no máximo 4 por vez); guarda só em memória. Sem rede: mostra os últimos recebidos, marcados como antigos.
- Voz durante a navegação, reaproveitando o avisador de perigos: nova categoria "Avisos da comunidade" (ligada por padrão; liga/desliga nas configurações como as outras): fala "Blitz adiante" a 800 m e 300 m, acidente 500 m, obstáculo 300 m, buraco 150 m, via alagada 300 m, só para avisos à frente na rota (não os do sentido contrário).
- Avisos continuam aparecendo ao carro e à moto (a diferença de veículo não muda o aviso).

## Privacidade e legal

Autor anônimo (nunca enviado), posição do aviso é a do ponto reportado (não a trilha). Texto do consentimento: ao primeiro "Avisar" o app explica uma vez que o aviso fica visível para todos por perto, sem nome. Aviso de blitz é só informação de outros motoristas; o texto não incentiva infração.

## Decisões de detalhe (decisão minha, resultado da checagem do desenho)

- **Id do aviso** carrega o quadrado: `<lat>:<lon>:<aleatório>`; o voto vai ao DO do quadrado do id, mesmo que quem vota esteja no quadrado vizinho (a regra dos 2 km vale pela posição enviada).
- **Duplicata a 150 m** só olha o quadrado onde o aviso é criado; perto da divisa de quadrado pode sobrar um aviso duplicado (aceito: inofensivo, ambos expiram).
- **Limite de criação** (1 por 60 s, 10 por hora) é global por pessoa: o DO `Conta` (já existe, uma por `uid`) conta, como já faz a espera de 5 min das propostas do Rolê por perto; custa uma chamada interna a mais por aviso criado.
- **Sentido da via**: o aviso não tem direção. A voz avisa quando o aviso está a até 40 m da rota à frente; na pista oposta de via dupla pode avisar sem ser o caso (aceito; quem passa pode votar "não está mais").
- **Mais de 300 avisos no quadrado** (~110 km de lado): `GET` devolve os 300 de última confirmação mais recente. Em escala atual não ocorre; revisar se passar a ocorrer.

## Fora desta etapa (etapa 3, separada)

Bonecos dos usuários por perto no mapa (com chave de invisível), que estende a presença que o Rolê por perto já tem (motos anônimas de quem procura rolê, com desvio de 200 a 400 m). Será desenhado depois destes avisos.

## Plano de tarefas (cada uma com testes e revisão)

1. **Servidor**: DO `Avisos` (criar, listar, voto, expiração, limites de taxa, duplicata a 150 m, regra dos 6 "não"), rotas no `index.js`, testes (`node --test` e integração), documentação em `docs/ROLE-POR-PERTO.md` (ou doc novo).
2. **Cliente do app (módulo de rede)**: modelo `AvisoComunitario`, cliente HTTP com token, ETag, cache em memória, testes.
3. **UI**: botão "Avisar", folha de 5 botões, pinos e cartão com votos.
4. **Voz e categoria**: integração ao avisador de perigos e às configurações.
5. **Docs, roteiro de teste manual, CHANGELOG**; publicação do servidor (workflow existente `deploy-nearby.yml`) antes do app.

Ordem: 1 → (publicar servidor, só com confirmação do dono) → 2 → 3 → 4 → 5.

## Riscos

- Trote/spam: mitigado por login, 1 aviso/60 s, duplicata a 150 m, voto só perto (2 km), suspensão da `Conta` já existente. Sem moderação manual no v1.
- Aviso de blitz some rápido na vida real: validade de 3 h é palpite; ajustar com uso.
- Cota gratuita: polling de 60 s por usuário ativo (~60 requisições/hora cada); com poucos usuários cabe, com muitos exige reduzir a frequência ou passar a push por WebSocket (decisão futura).
- Cobertura vazia no início (poucos usuários): a tela mostra o botão e nenhum aviso; sem aviso falso.
