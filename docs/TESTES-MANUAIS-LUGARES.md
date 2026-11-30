# Roteiro de testes manuais: sugestões de lugares do rolê

Para fazer com **um aparelho (ou emulador) logado**, com um rolê em grupo e acesso à internet. Os testes automáticos cobrem a classificação, o filtro por orçamento, o cache, o repositório e o ViewModel; **aqui está o que só se confirma no aparelho**: pinos e cartão no MapLibre, rota, modo avião e o layout. Marque cada item e anote o que falhar, com o passo e o que apareceu. Desenho: [spec](superpowers/specs/2026-11-30-sugestoes-de-lugares-do-role-design.md).

Preparação:
- Moto ativa (e, no cenário 9, um carro cadastrado), numa região com lugares no OpenStreetMap (cidade). Localização permitida.
- Um rolê em grupo (Amigos), com você e, se possível, um amigo com localização compartilhada. Para dois orçamentos, use duas contas ou edite o seu e o do convidado.
- Lembrete: o OpenStreetMap é incompleto; faltar um lugar que você conhece não é defeito. A faixa (`$`, `$$`, `$$$`) é estimada pelo tipo do lugar.

## Cenário 1: orçamentos 80 e 250 (só `$`)

- [ ] 1.1 No rolê, orçamentos 80 e 250. A tela do rolê mostra a seção de sugestões de lugares (comida, bebida, passeios) com raio inicial de 25 km ou o alcance, o que for menor.
- [ ] 1.2 A lista carrega aos poucos (resultados parciais) e todos os lugares têm faixa `$`. Nenhum `$$` nem `$$$`.
- [ ] 1.3 Os filtros por tipo (comida, bebida, passeio) mudam a lista sem nova espera.
- [ ] 1.4 Os lugares vêm ordenados do mais perto para o mais longe, com a distância; só aparecem lugares com nome.

## Cenário 2: subir o menor orçamento

- [ ] 2.1 Mude o menor orçamento de 80 para 150 (o outro continua 250). A lista refaz e passam a aparecer lugares `$$` (além dos `$`).
- [ ] 2.2 Suba o menor para 300 ou mais: aparecem todas as faixas.

## Cenário 3: sem orçamento

- [ ] 3.1 Rolê em que ninguém informou orçamento: a seção mostra a mensagem pedindo um orçamento e não lista lugares nem faz busca.

## Cenário 4: sem internet (modo avião)

- [ ] 4.1 Com os lugares já carregados, ligue o modo avião e reabra o rolê: a lista continua (cache). Com o cache todo recente a seção mostra a lista normal; o aviso "Sem conexão" na seção só aparece quando algum quadrado não pôde ser buscado (cache vencido ou região parcialmente carregada).
- [ ] 4.2 Em uma região nunca carregada, sem internet: erro com o botão "Tentar de novo". Desligue o modo avião e toque nele (ou volte ao app): a lista carrega.
- [ ] 4.3 Servidor do Overpass fora do ar ou lento: a lista mostra o que já veio e o aviso, sem travar a tela.

## Cenário 5: "Ver mais longe"

- [ ] 5.1 Com alcance maior que 25 km, toque em "Ver mais longe": o raio passa por 25, 50, 100 km e por fim o alcance; a lista cresce aos poucos. Ao chegar no alcance o botão some.
- [ ] 5.2 O raio ampliado se mantém quando o alcance muda só um pouco (menos de 0,5 km).
- [ ] 5.3 Com alcance abaixo de 25 km, o raio é o próprio alcance e o botão não aparece.

## Cenário 6: pinos e cartão no mapa

- [ ] 6.1 Abra a aba Mapa: os lugares da lista aparecem como pinos.
- [ ] 6.2 Toque num pino: abre o cartão sobre o mapa com nome, tipo, faixa `$`, distância e o botão "Ir até lá". Não empilha com outro cartão, a busca ou a gravação.
- [ ] 6.3 Toque em outro pino: o cartão troca. Feche o cartão: ele some.
- [ ] 6.4 Lugar com horário no OSM mostra o texto cru; sem horário, nada.

## Cenário 7: "Ir até lá"

- [ ] 7.1 No cartão, toque em "Ir até lá": abre a prévia da rota até o lugar, com o perfil do veículo ativo.
- [ ] 7.2 Inicie a navegação: o cartão e os pinos não atrapalham.

## Cenário 8: pinos só na aba Mapa

- [ ] 8.1 Mude para as outras abas (Garagem, Perfil, etc.): os pinos de lugares **não** aparecem (nem o cartão).
- [ ] 8.2 Aba Amigos: a tela cobre o mapa, então os pinos não se veem ali; com o rolê aberto eles persistem e aparecem na aba Mapa.
- [ ] 8.3 Durante a navegação e a gravação de viagem, nenhum pino de lugar aparece (e voltam ao terminar).
- [ ] 8.4 Volte ao Mapa: os pinos voltam.

## Cenário 9: moto e carro

- [ ] 9.1 Repita os cenários 1, 2, 6 e 7 com moto ativa e depois com carro ativo: mesmo comportamento (listas, faixas, pinos, cartão e rota), mudando só o perfil da rota.

## Cenário 10: lugar sem nome ou estranho

- [ ] 10.1 Lugares sem nome no OSM (por exemplo, um bar sem placa no mapa) **não** aparecem na lista nem como pinos.
- [ ] 10.2 Nenhum item com nome vazio ou só espaços; tipos fora de comida, bebida e passeio não aparecem.

## Cenário 11: paisagem (item ainda não verificado)

- [ ] 11.1 Gire o aparelho para paisagem com o cartão do lugar aberto: o cartão não cobre a coluna de botões da esquerda nem fica cortado. **Este item ainda não foi conferido em aparelho**; anote o resultado.

## Resultado

Anote aqui o que falhou, o passo e o que apareceu (versão do app, aparelho, região).
