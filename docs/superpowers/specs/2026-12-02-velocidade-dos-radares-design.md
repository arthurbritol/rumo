# Velocidade dos radares no mapa e no cartão — desenho

Data: 2026-12-02. Estado: **aprovado pelo dono em chat (itens 1 e 2)**; "(decisão minha)" = palpite do desenho.

## Por quê
Os radares já carregam `limiteKmh` (Pardal `limit_kmh` e OSM `maxspeed`) e o aviso por proximidade já fala/mostra o limite, mas o mapa não mostra a velocidade e o cartão fica mudo quando o limite não é conhecido.

## Decisões do dono
1. O pino do radar no mapa mostra a velocidade quando conhecida.
2. O cartão de aviso fica mais claro: limite e distância em destaque; "limite desconhecido" quando faltar.

## Não objetivos
- Lista "radares à frente", usar o limite da via no lugar do radar, aviso novo por voz, mudar regras de alerta (margem de 2 km/h continua).

## Comportamento (decisão minha, salvo indicação)
- Pino: só radares de velocidade com `limiteKmh` conhecido (`Perigo.RADAR` e `RADAR_DE_TRECHO`, onde o limite faz sentido) mostram o número no pino (ícone com o limite como rótulo/legenda, legível no tema claro/escuro, sem poluir em zoom baixo: aparece a partir do mesmo zoom em que o pino aparece). Sem limite: pino como hoje, sem número.
- Cartão (`PerigoCard`): destaca "limite N km/h" e a distância; radar de velocidade sem limite mostra "limite desconhecido"; lombada e demais perigos não mostram linha de limite. Texto "acima do limite" e cor continuam como hoje.
- Radar de trecho: o número é a velocidade média do trecho (já tratado na voz: "média de N km/h"); mantenha a mesma redação no pino/cartão.

## Testes
Lógica pura (rótulo do pino por perigo; texto do cartão por perigo/limite/acima) testada; sem teste de Compose.

## Plano
1. Pino com velocidade (mapa). 2. Cartão mais claro. 3. Docs, roteiro manual, CHANGELOG.
