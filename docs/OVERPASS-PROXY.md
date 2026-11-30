# Servidor do Overpass

Perigos (radares, lombadas etc.) e lugares ("rolê por perto") vêm do **Overpass**, a API pública do OpenStreetMap. Os
servidores públicos limitam e caem com frequência. Para o app não depender deles, existe um **servidor intermediário**
(Cloudflare Worker, em `workers/overpass-proxy`): o app pede a ele e ele pergunta ao Overpass, guardando as respostas.

```
app  ──▶  Worker (Cloudflare)  ──▶  Overpass (overpass-api.de, maps.mail.ru, overpass.kumi.systems, nessa ordem)
              │ guarda a última resposta boa de cada quadrado de 0,1° (um Durable Object por quadrado)
```

**Como ele responde** (`GET /v1/{perigos|lugares}/{ix}/{iy}`, quadrado de 0,1° dentro do Brasil):

1. Tem cópia **fresca** (24 h para perigos, 7 dias para lugares)? Devolve na hora (`x-rumo-origem: cache`).
2. Senão, pergunta aos espelhos do Overpass em ordem; o primeiro que responder bem vale, fica guardado e é devolvido
   (`x-rumo-origem: fresco`). Espelho que falha fica de lado por 10 minutos.
3. Se todos falharem e houver cópia de até 30 dias, devolve essa cópia **antiga** (`x-rumo-origem: antigo`).
4. Sem nada disso: erro 502 (o app então tenta os servidores públicos por conta própria).

O servidor só faz consultas fixas, iguais às do app (não existe consulta livre), **não usa segredo nem token** e a
resposta é pública. O armazenamento é um Durable Object com SQLite (funciona em `workers.dev` e é suportado no plano
gratuito da Cloudflare; a Cache API da Cloudflare não guarda nada em `workers.dev`, por isso não é usada).

Sem o endereço configurado, o app continua funcionando: usa os servidores públicos do Overpass direto.

## Configuração (uma vez só)

1. **Cloudflare**: se ainda não fez para o servidor de trânsito (veja `docs/TRANSITO.md`), crie a conta gratuita em
   <https://dash.cloudflare.com>, escolha o subdomínio `workers.dev`, copie o **Account ID** e crie um token pelo modelo
   **"Edit Cloudflare Workers"**.
2. **GitHub** (repositório `arthurbritol/rumo` → Settings → Secrets and variables → Actions): os segredos
   `CLOUDFLARE_API_TOKEN` e `CLOUDFLARE_ACCOUNT_ID` são os mesmos do servidor de trânsito. Se já existem, não precisa
   fazer nada. Este servidor não tem outros segredos.
3. **Publicar**: todo push na `main` que mexe em `workers/overpass-proxy/**` (ou no workflow) testa e publica sozinho. Para
   publicar agora: *Actions → Servidor do Overpass → Run workflow*.
4. **Achar o endereço**: no log do passo "Publicar na Cloudflare" aparece o endereço publicado, no formato
   `https://rumo-overpass.<seu-subdominio>.workers.dev`. Sem os dois segredos o workflow só roda os testes e mostra um aviso
   amarelo.
5. **Testar** (troque pelo seu endereço):

   ```
   curl -i https://rumo-overpass.<seu-subdominio>.workers.dev/v1/perigos/1250/687
   ```

   Deve vir `200`, um JSON com `elements` e o cabeçalho `x-rumo-origem: fresco`. Repita o comando: agora vem
   `x-rumo-origem: cache`. (Outras respostas: `404` fora do Brasil ou rota errada, `502` se nenhum espelho respondeu e não
   há cópia.) Para lugares, use `/v1/lugares/1250/687`.
6. **Ligar no app**: em *Settings → Secrets and variables → Actions → Variables → New repository variable*:
   `OVERPASS_PROXY_URL` = o endereço (sem barra no final). O `release.yml` repassa a variável ao app na hora de montar o APK:
   depois de criá-la, a próxima release (qualquer mudança no app na `main` gera uma) já usa o servidor, que o app pede
   primeiro, caindo nos servidores públicos se ele falhar. Para ligar sem esperar uma mudança no app: *Actions → Release →
   Run workflow*.

## Desligar

Apague a variável `OVERPASS_PROXY_URL` (Settings → Secrets and variables → Actions → Variables) e gere uma release nova. O
app volta a usar os servidores públicos do Overpass sozinho. O Worker pode continuar publicado sem custo ou ser removido no
painel da Cloudflare (Workers & Pages → rumo-overpass → Settings → Delete).

## Acompanhar o uso

No painel da Cloudflare (Workers & Pages → rumo-overpass → Metrics) aparecem as requisições e os erros. O plano gratuito da Cloudflare tem cota diária de requisições (hoje, 100.000 por dia para Workers) e limites próprios
para Durable Objects; confira no painel. 
**Cota compartilhada.** A cota gratuita (100.000 requisições por dia para Workers e os limites próprios dos Durable
Objects) vale para a **conta Cloudflare inteira**, dividida com os outros Workers (rolê por perto, trânsito). Cada pedido
ao proxy custa 1 requisição de Worker mais 1 a 2 de Durable Object, e uma busca de lugares com "Ver mais longe" pode
fazer algumas centenas. Se a cota acabar, a parte do Overpass degrada sem quebrar (o app cai nos servidores públicos),
mas o Rolê por perto mostra "indisponível" até as 00:00 UTC.

**Limites conhecidos.**
- Um valor do Durable Object guarda no máximo ~2 MB: quadrados muito densos são respondidos normalmente, mas **não ficam
  guardados** (nem há cópia antiga para eles).
- Se o Overpass estiver muito lento, as primeiras requisições podem esperar até ~22 s antes de o app cair nos servidores
  públicos.

**Depois de publicar**, rode `curl` duas vezes num quadrado denso (por exemplo `/v1/lugares/1333/664`) e confira na página
Metrics se há erros de CPU excedida (o plano gratuito dá ~10 ms de CPU por requisição).
