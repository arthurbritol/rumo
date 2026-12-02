# Pacote de desempenho da navegação — desenho e plano

Data: 2026-12-02. Estado: **proposta, nada implementado**. Itens marcados "(decisão minha)" são palpites do desenho, não pedidos do dono.

## Por quê

O dono sente o app lento na navegação: as setas e as instruções demoram a aparecer depois de iniciar, e a rota demora a surgir. A leitura do código (sem medição em aparelho) apontou causas concretas, listadas abaixo. As hipóteses precisam ser confirmadas por medição de campo.

## Causas encontradas no código

1. `MapScreen.beginNav` chama `vm.commitNavigation()` (marca a navegação ativa, sem progresso) e depois `TrackingService.start`. As setas e instruções vêm de `NavStatus.state.progress`, que só é preenchido por `NavSession.onPoint` dentro do serviço. Até o primeiro ponto chegar ao serviço, não há progresso.
2. O serviço usa `AndroidLocationSource` com `includeNetwork = false`: sem `getLastKnownLocation` e sem posição de rede; antes de coletar ainda faz `recorder.startOrResume` (consulta/criação de viagem no Room) e liga a voz.
3. No laço do serviço cada ponto chama `recorder.onPoint` (insert no Room por ponto) **antes** de `nav.onPoint`, no mesmo coletor.
4. `loadRoutes` pede sempre `alternates = 2` ao Valhalla público; o `Http` espera até 25 s por tentativa com 3 tentativas e pausa crescente.

## Decisões do dono

- Fazer o pacote de desempenho (itens 1 a 4 da conversa); servidor de rotas próprio fica **fora** (custo e hospedagem).
- Cuidado com tokens e custo; nada de plano pago.

## Objetivos, não objetivos e anti-objetivos

- Objetivo: a primeira seta e a primeira instrução aparecem em poucos centésimos de segundo depois de tocar em iniciar (usando a posição que o mapa já tem); a rota principal aparece sem esperar alternativas.
- Não objetivo: trocar o servidor de rotas; mudar o cálculo de progresso, avisos de voz ou recálculo; mexer em desenho do mapa (já otimizado).
- Anti-objetivo: perder pontos de viagem gravados; falar a mesma instrução duas vezes; mostrar seta de uma rota antiga; deixar de mostrar alternativas quando o usuário as quer.

## Mudanças (decisão minha, salvo indicação)

### A. Progresso imediato ao iniciar
Em `commitNavigation()`, com a posição `_live` disponível, calcular já o primeiro `NavProgress` (`NavEngine(route).update(posição)`) e publicar com `NavStatus.setProgress`. O `NavSession` recria seu próprio motor na primeira chamada (`routeVersion` mudou), então não há dupla de estado: o progresso inicial só cobre o intervalo até o primeiro ponto do serviço. As frases faladas continuam só no serviço (sem falar duas vezes). Sem posição: comportamento de hoje.

### B. Navegação antes do banco
No laço do serviço, processar `nav.onPoint(p)` e os avisos antes de `recorder.onPoint(p)`, mantendo a ordem dos pontos. A gravação continua no mesmo coletor (não perde ponto, não reordena). Aceita: se a gravação demorar, o ponto seguinte espera como hoje, mas as setas já saíram.

### C. Posição inicial do serviço
O serviço passa a usar `includeNetwork = true` na navegação, emitindo na hora a última posição conhecida (como o mapa). A gravação de viagem só aceita fix de GPS: pontos vindos de rede **não** podem entrar na viagem gravada (a fonte de rede só entra enquanto o GPS está mudo, e o `recorder` já filtra por precisão; confirmar nos testes que um ponto de rede impreciso é rejeitado ou marcar o ponto inicial como só para navegação). Pode ser necessário um sinal separado "ponto só para navegação".

### D. Menos peso no pedido da rota
- Pedir 1 rota primeiro (principal), mostrar, e buscar as alternativas em seguida em segundo plano, sem bloquear a prévia. Alternativas chegam depois e aparecem nos botões de rota.
- `Http` das rotas: leitura 25 s → 15 s e 2 tentativas (a pausa crescente continua). Aceita: mais falhas visíveis com servidor muito lento, que hoje já esperam quase um minuto.

## Medição (parte do pacote)
Registrar tempos em log de depuração (sem dados pessoais): toque em iniciar → primeiro progresso; pedido de rota → resposta (principal e alternativas). Serve para o teste de campo antes/depois e para decidir se vale servidor próprio.

## Testes
- `commitNavigation` com posição: progresso preenchido na hora; sem posição: sem progresso (como hoje).
- Serviço: ordem dos pontos preservada; `nav.onPoint` chamado antes da gravação; ponto de rede não gravado na viagem.
- Rota: prévia mostra a principal antes das alternativas; alternativas atrasadas não sobrescrevem a rota escolhida pelo usuário nem a de outro perfil/destino.
- `Http`: 2 tentativas com leitura de 15 s para rotas; outros usos (geocodificação, Overpass de perigos) mantêm seus próprios valores.

## Riscos
- C é o item mais delicado (posição de rede suja a viagem gravada); se não ficar limpo, entra só A, B e D.
- D: alternativas em segundo plano exigem cuidado com corrida (usuário muda perfil durante a busca).
- Sem medição em aparelho, o ganho é estimado, não garantido.

## Plano de tarefas (cada uma com testes e revisão)
1. A: progresso imediato em `commitNavigation`.
2. B + C: laço do serviço (ordem, rede na navegação, gravação só com GPS).
3. D: rota principal primeiro, alternativas depois, `Http` de rotas.
4. Medição em log, docs (`ARQUITETURA.md`, roteiro de teste manual de navegação), CHANGELOG e release.

Ordem: 1 → 2 → 3 → 4. Publicar em uma versão do app.
