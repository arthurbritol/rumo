# Ajustes da navegação: layout em paisagem e limite estimado — desenho

Data: 2026-12-03. Estado: aprovado pelo dono no chat (layout C dos mockups). Itens "(palpite)" são decisões do desenho, não pedidos.

## Por quê

Em teste na v0.7.39 o dono viu, em paisagem, o cartão da manobra e a barra de baixo grandes e apertados, e o limite da via não apareceu. Causa do limite: o OpenStreetMap no Brasil tem `maxspeed` incompleto; o servidor devolve a aresta sem `speed_limit` e o selo some (comportamento "nunca chuta" da v0.7.38).

## Decisões do dono

- Layout em paisagem = opção C: faixa fina no topo (ícone da manobra, distância, texto da via, e à direita hora de chegada, tempo e km); canto de baixo à esquerda uma pílula com velocidade atual grande + selo do limite; canto de baixo à direita botões Mudo e Encerrar menores; mapa livre no resto.
- Quando o mapa não tem o limite, usar um limite estimado pela classe da via.

## Palpites (decisão minha)

- Retrato não muda (o selo continua flutuante como hoje).
- Classe da via vem do próprio `/trace_attributes` (`edge.road_class`), sem serviço novo. Tabela estimada: `motorway` 100, `trunk` 80, `primary` 60, `secondary` 60, `tertiary` 40, `unclassified` 40, `residential` 30, `service_other` 30; classe desconhecida ou ausente: sem estimativa.
- Estimado aparece com "~" antes do número e borda tracejada; **não** fica vermelho e **não** avisa excesso. Só limite real (do mapa) avisa excesso.
- Limite real sempre vence a estimativa no mesmo trecho.

## Não objetivos

Alerta de voz de limite, limite no modo livre, mudança no retrato, mudança de servidor.

## Riscos

- Estimativa errada em rodovias de pista simples (ex.: BR-101 `primary` 60 pode ser 80/100): por isso o "~" e sem alerta; tabela fácil de ajustar (constante única) depois do teste de campo.
- Largura da faixa do topo não pode cobrir a coluna de botões flutuantes da direita (reservar ~72 dp no fim).
