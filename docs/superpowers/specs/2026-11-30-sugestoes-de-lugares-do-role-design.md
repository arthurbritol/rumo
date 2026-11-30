# Sugestões de lugares do rolê — desenho e plano

Data: 2026-11-30. Estado: **proposta, nada implementado**. Itens marcados "(decisão minha)" são palpites do desenho, não pedidos do dono.

## Por quê

Hoje o rolê calcula um alcance sugerido (km) a partir dos orçamentos e do custo por km do grupo, mas não diz **para onde ir**. O dono quer que, depois que o grupo define quanto cada um pode gastar, o app sugira lugares dentro desse alcance que caibam no bolso do grupo.

## Decisões do dono

- Tipos de lugar: **comida, bebida e passeios**.
- Centro da busca: **a posição atual do grupo**. Raio: **o alcance sugerido que o rolê já calcula** (`RolePlan.suggestedReachKm`), não um raio novo.
- Orçamento: o valor informado por cada pessoa é o **gasto do rolê inteiro** (como já é hoje). O filtro usa o **menor orçamento** entre os participantes que aceitaram, para ninguém ficar de fora.
- Preço: o app estima uma **faixa** ($, $$, $$$) pelo tipo de lugar, deixando claro que é estimativa. Nunca mostra valor exato.
- Onde aparece: **lista na tela de detalhes do rolê** (`RoleDetailScreen`) **e pontos no mapa**, os mesmos nos dois.
- Cada sugestão mostra: nome, tipo (comida/bebida/passeio), faixa de preço estimada, distância até o centro e botão "ir até lá" que traça a rota. Horário de funcionamento quando o OpenStreetMap tiver.

## Objetivos, não objetivos e anti-objetivos

- Objetivo: ao abrir um rolê com alcance calculado, ver sugestões coerentes com o menor orçamento, na lista e no mapa, funcionando também com cache sem rede.
- Não objetivo: preço real, avaliações, fotos, reservas, pedidos, qualquer serviço pago (plano Spark; sem Google Places), ordenar por popularidade.
- Não objetivo: mudar o cálculo do alcance ou dos avisos por membro.
- Anti-objetivo: apresentar a estimativa como preço de verdade; sugerir lugar claramente fechado quando o horário é conhecido; travar ou estourar bateria/dados por consultas gigantes.

## Fonte de dados

- OpenStreetMap via Overpass, como os postos (`FuelStationFinder`) e os perigos (`PerigoOverpass`, espelhos, pausa de espelho, `remark` = falha). Reaproveitar o `Http` e o padrão de espelhos; só enviar retângulos arredondados, nunca a posição exata.
- Etiquetas consideradas:
  - Comida: `amenity=restaurant|fast_food|food_court|ice_cream`, `amenity=cafe` (tratado como comida/bebida leve, ver mapeamento).
  - Bebida: `amenity=bar|pub|biergarten`.
  - Passeio: `tourism=attraction|viewpoint|museum|zoo|theme_park|gallery`, `leisure=park|nature_reserve`, `natural=waterfall|peak`, `historic=*` com nome.
- Só entram lugares **com nome** (`name`).
- Cobertura no Brasil é incompleta (como nos radares); a tela diz isso em uma linha.

## Estimativa de preço (decisão minha)

Faixa por tipo, com a etiqueta `fee=no`/`charge` e `cuisine` refinando quando existir:

- `$`: `fast_food`, `ice_cream`, `cafe`, `food_court`, passeios gratuitos (`fee=no`, parques, mirantes, cachoeiras sem `fee`).
- `$$`: `restaurant` sem outra informação, `bar`, `pub`, museus e atrações pagas sem outra informação.
- `$$$`: `restaurant` com `cuisine` de alto custo (ex.: `steak_house`, `sushi`, `french`) ou etiqueta de preço alta quando o OSM trouxer; `theme_park`, `zoo`.

Faixas aceitas conforme o **menor orçamento** M do rolê (valores iniciais, a ajustar no teste de campo):

- M < R$ 120: só `$`.
- R$ 120 ≤ M < R$ 300: `$` e `$$`.
- M ≥ R$ 300: `$`, `$$` e `$$$`.

A tela mostra "Faixa de preço estimada" e a regra usada ("Para o menor orçamento do grupo: R$ X").

## Alcance e centro (decisão minha)

- Sem alcance (`suggestedReachKm == null`): sem sugestões; mostra o motivo que o planejador já dá (`NoReach`).
- Centro: média das posições ao vivo dos participantes que aceitaram e compartilham localização (e não expiraram); sem nenhuma, a posição do próprio aparelho; sem isso, sem sugestões ("ative a localização").
- Alcance pode chegar a centenas de km (ex.: 200 km), o que é inviável de consultar de uma vez. Busca **dos quadrados mais próximos para os mais distantes**, até ~25 km; botão "Ver mais longe" amplia em passos até o alcance do rolê. Lista limitada às ~40 sugestões mais próximas dentro do raio buscado, ordenadas por distância.

## Comportamento

- Tela do rolê: seção "Sugestões para o rolê" com filtro por tipo (todos/comida/bebida/passeio), estado de carregando, vazio ("nada encontrado no alcance"), erro e "sem conexão, mostrando o último dado".
- Mapa: camada de pontos com ícone por tipo (e cor/rótulo da faixa), ligada quando o rolê está aberto; toque abre o mesmo cartão. Não polui o mapa fora do rolê.
- "Ir até lá": usa o roteamento existente para o veículo ativo.
- Cache por quadrado no aparelho (como os perigos, validade em dias); sem rede mostra o cache. Mudar orçamento, aceitar convite ou o centro mover mais que ~2 km recalcula (sem refazer rede quando o cache cobre).
- Veículo: moto e carro veem o mesmo; só o roteamento muda.

## Privacidade e custo

- A posição exata não sai do aparelho; o Overpass recebe só retângulos arredondados. User-Agent como hoje.
- Respeitar o Overpass público: um quadrado por vez, recuo exponencial, sem repetir consultas com cache válido.

## Plano de tarefas (cada uma com testes e revisão)

1. **Modelo e classificação (módulo puro, testável)**: `LugarSugerido` (id, nome, lat, lng, tipo, faixa, horário opcional), mapeamento de etiquetas do OSM para tipo/faixa, regra menor orçamento → faixas aceitas, filtro e ordenação por distância. Testes com etiquetas reais.
2. **Fonte Overpass e cache**: consulta por quadrado (`nwr` com as etiquetas), parser, espelhos, cache em Room (ou arquivo, seguindo o dos perigos), recuo. Testes com respostas gravadas.
3. **Orquestração por rolê**: centro (média das posições, com reserva), busca dos quadrados do mais próximo ao mais distante, expansão "ver mais longe", recálculo ao mudar orçamento/centro, estados (carregando/vazio/erro/offline). ViewModel e testes.
4. **Lista na tela do rolê**: seção, filtro por tipo, cartão com nome, tipo, faixa, distância, horário, "ir até lá"; textos em português; teste de UI/mapeamento.
5. **Camada no mapa**: ícones por tipo, toque abre o cartão, liga/desliga com o rolê aberto.
6. **Docs, roteiro de teste manual e CHANGELOG**; ajuste das faixas de preço depois do teste de campo.

Ordem: 1 → 2 → 3 → 4 → 5 → 6. Publicar em uma versão do app (sem mudar Worker nem regras do Firestore: tudo local, só rede para o Overpass).

## Riscos

- Cobertura e qualidade do OSM variam (cidades pequenas, estrada); mitigação: aviso na tela e lista vazia explicada.
- Faixa de preço estimada pode errar: sempre rotulada "estimada".
- Overpass público instável: espelhos, cache e recuo como nos perigos.
- Alcance grande: busca progressiva e limite de itens evitam consultas gigantes.

## Decisões de detalhe (decisão minha, resultado da revisão do desenho)

- **Orçamento ausente**: participantes que aceitaram e ainda não informaram valor são ignorados no "menor orçamento". Sem nenhum valor, sem sugestões e a tela mostra o motivo (`NoReach.NO_BUDGETS`, como o planejador já faz). Os orçamentos já vêm em `Member.budget` (sync-core, `SocialModels.kt`); o planejador `RolePlan` guarda médias, então o menor valor se calcula direto de `Member.budget`.
- **Quadrados**: reaproveitar `TileId` de `navigation/.../perigos/PerigoTiles.kt` (quadrado fixo de 0,1°, ~11 km, bbox com 4 casas). Para ~25 km são cerca de 25 a 30 quadrados, consultados do mais próximo ao mais distante, um por vez.
- **Cache**: seguir o `PerigoCache` (arquivo em disco, por quadrado), não Room; validade de 30 dias como `VALIDADE_CACHE_MS`. Uma chave de cache própria para lugares, sem misturar com perigos.
- **"Ver mais longe"**: passos 25 → 50 → 100 km → alcance do rolê (o menor que cobrir o alcance). O limite de ~40 sugestões vale para o total exibido (as mais próximas do conjunto já buscado), não por passo.
- **Horário**: v1 não interpreta `opening_hours`; mostra o texto cru quando existe e **não filtra** por aberto/fechado. O anti-objetivo "sugerir lugar fechado" fica para uma versão futura com parser; sem fuso horário no v1.
- **Café**: aparece como "comida" no filtro (faixa `$`). `historic=*` entra só com `name` e valores `castle|monument|ruins|fort|archaeological_site|church|building`; memoriais e cruzeiros pequenos ficam de fora.
- **Mapa**: o app usa MapLibre (`HunterMap.kt`); a camada de lugares liga quando um rolê está aberto, e o `RoleDetailScreen` expõe o rolê aberto para o mapa por estado compartilhado (detalhe da tarefa 5).
- **Centro**: calculado de novo quando a média das posições se afasta mais de ~2 km do centro da última busca; o recálculo reaproveita o cache e só vai à rede para quadrados novos.
