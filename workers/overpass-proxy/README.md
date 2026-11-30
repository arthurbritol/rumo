# rumo-overpass

Servidor intermediário do Overpass do Rumo (Cloudflare Worker). Passo a passo de publicação e uso em
`docs/OVERPASS-PROXY.md`.

## Contrato

`GET /v1/{perigos|lugares}/{ix}/{iy}` — `ix`/`iy` são índices do quadrado de 0,1° (dentro do Brasil). Não há segredo nem token.

| Resposta | Quando |
|---|---|
| `200` JSON do Overpass (`elements`) | cabeçalho `x-rumo-origem`: `cache` (cópia fresca), `fresco` (veio do Overpass agora), `antigo` (espelhos falharam, cópia de até 30 dias) |
| `404` | rota inválida ou quadrado fora do Brasil |
| `405` | método diferente de GET/HEAD |
| `502` | nenhum espelho respondeu e não há cópia |

Frescor: 24 h (perigos), 7 dias (lugares). Espelhos, em ordem: overpass-api.de, maps.mail.ru, overpass.kumi.systems. Cópias ficam no
Durable Object `ArmazemTile` (binding `ARMAZEM`, um por quadrado e tipo, SQLite).

## Desenvolvimento

```
npm test
npx wrangler dev
```
