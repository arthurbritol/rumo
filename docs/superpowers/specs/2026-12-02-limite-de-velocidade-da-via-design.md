# Limite de velocidade da via na navegação — desenho

Data: 2026-12-02. Estado: **aprovado pelo dono em chat (opção 1)**; itens "(decisão minha)" são palpites do desenho.

## Por quê
O dono quer ver, durante a navegação, qual o limite da via e se está acima dele. Os radares já carregam `limiteKmh`; o limite da via em si não existe no app.

## Decisões do dono
- Só durante a navegação com rota (não no modo livre).
- Fonte: Valhalla `trace_attributes` (mesmo servidor público das rotas), consultado uma vez por rota e guardado com ela.

## Objetivos / não objetivos / anti-objetivos
- Objetivo: selo com o limite da via sob a posição atual, que fica destacado quando a velocidade passa do limite; limite desconhecido nunca é chutado.
- Não objetivo: modo livre sem rota (Overpass), aviso por voz (v1 fica de fora; decisão minha, para não irritar e reduzir escopo), multa/valores, mudar roteamento.
- Anti-objetivo: mostrar limite errado de outra via; bloquear navegação esperando o limite; alarmar por erro de GPS.

## Funcionamento (decisão minha, salvo indicação)
- Quando o traçado da navegação muda (início e recálculo), o serviço de navegação pede ao Valhalla `POST /trace_attributes` com a geometria da rota (`shape` codificado, `shape_match: "edge_walk"`, `filters.attributes`: `edge.speed_limit`, `edge.length`), com o mesmo costing da rota (moto/carro). Rota longa é fatiada em trechos de no máximo ~1000 pontos e ~100 km (o servidor público recusa traço acima de 200 km). Os índices de forma das arestas não são usados (referem-se à forma montada pelo servidor): cada aresta é posicionada acumulando o `edge.length` desde o início da fatia, normalizado para a distância da fatia; se a soma divergir mais de 15% da distância da fatia, ou faltar comprimento, a fatia fica "desconhecida". A publicação é progressiva: cada fatia pronta é publicada (acumulado até então; o que ainda não foi buscado é desconhecido), do início ao fim da rota. Falha de um trecho deixa aquele trecho "desconhecido" e não derruba nada.
- Resultado: `LimitesDaRota`, lista de intervalos (distância ao longo da rota início..fim em metros, limite km/h ou nulo), com busca `limiteEm(alongM)`. Limite 0/ausente = desconhecido.
- `NavStatus` guarda `limites` junto com a versão da rota; resposta de uma versão antiga é descartada.
- UI: selo redondo com o limite na tela de navegação (retrato e paisagem), usando `progress.alongM`; fica vermelho quando velocidade > limite + 5 km/h (margem para erro do GPS); desconhecido: selo some. Sem rede/falha: nada aparece (como hoje).
- Sem custo novo: usa o servidor de rotas já usado; uma chamada por fatia de rota com `Http` de rotas.

## Riscos
- O servidor público pode recusar rota muito longa ou demorar: por isso fatias e falha silenciosa.
- Cobertura do `maxspeed` no OpenStreetMap é incompleta no Brasil; o Valhalla completa por tipo de via, às vezes com valor padrão (pode divergir da placa). A tela não afirma mais do que o dado.

## Plano
1. Núcleo (módulo `navigation`): `LimitesDaRota`, requisição/parse do `trace_attributes`, fatiamento; testes.
2. Ligação: `NavStatus.limites`, busca no serviço a cada nova rota, descarte de versão velha; testes.
3. UI: selo (retrato/paisagem), cor de excesso, testes da lógica pura.
4. Docs, roteiro de teste manual, CHANGELOG, release.
