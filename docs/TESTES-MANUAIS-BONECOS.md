# Roteiro de testes manuais: bonecos por perto

Para fazer com **dois aparelhos, cada um com uma conta diferente** (Ana e Beto), com um build que tenha `NEARBY_URL` configurado e o servidor `workers/nearby` **já publicado com os bonecos** (workflow `deploy-nearby`, só com a confirmação do dono; veja `docs/ROLE-POR-PERTO.md`, seção "Bonecos por perto"). Os testes automatizados cobrem as regras (desvio, parado, protocolo, limites, interpolação, layout em funções puras); **aqui está o que só se confirma no aparelho**: o desenho dos bonecos, o botão Invisível, a explicação, a animação, o toque, o leitor de tela e o comportamento real contra o servidor. Nada disso foi visto em tela por quem escreveu o código (não há Robolectric nem teste instrumentado). Marque cada item e anote o que falhar, com o aparelho, a orientação, o tema e o que apareceu.

Preparação:

1. Aparelhos A (Ana) e B (Beto), logados, com localização permitida. **A com moto ativa e B com carro ativo** na maioria dos cenários; troque o veículo quando o item pedir.
2. Os dois a menos de 5 km um do outro, **em movimento** (andando, de carro ou com localização simulada que se desloque mais de 30 m). Parado, o boneco não aparece (cenários 3 e 4).
3. Em ambos, aceite a explicação (cenário 6) antes dos demais cenários, exceto onde o item pede o contrário.
4. Uma mudança de posição aparece para o outro em alguns segundos (a posição vai a cada 15 s andando, 30 s devagar; a lista chega a cada 2 s).
5. Rode também com a tela do mapa livre e com a navegação ativa quando o item pedir.

## 1. Moto e carro se veem

- [ ] 1.1 Com A (moto) e B (carro) andando a menos de 5 km, no aparelho de A aparece um boneco de **carro** e no de B um boneco de **moto**, sem nenhum dos dois procurar rolê (a moto tem capacete laranja e viseira; o carro, boné). Em até ~1 min do primeiro deslocamento.
- [ ] 1.2 Dois aparelhos do mesmo tipo (duas motos) também se veem.
- [ ] 1.3 O boneco aparece a **50 a 100 m** do ponto real do outro (confira com a localização simulada), e a posição desviada é a mesma ao reabrir o app no mesmo dia.
- [ ] 1.4 Nenhum boneco mostra nome, modelo ou identificador. O toque abre só o tipo ("Moto por perto"/"Carro por perto"), a distância aproximada, **Bloquear** e **Denunciar**.
- [ ] 1.5 O marcador **próprio** nunca vira boneco no próprio mapa (continua o ponto/moto de sempre).
- [ ] 1.6 Mais de 60 pessoas por perto (se der para simular): aparecem só os 60 mais próximos.

## 2. Invisível some na hora

- [ ] 2.1 Com A e B se vendo, toque no botão **Invisível** (olho) em A: em **menos de ~3 s** o boneco de A some no aparelho de B (sem esperar o ciclo de 15 s). O botão de A mostra o olho cortado e o leitor de tela diz "Invisível no mapa".
- [ ] 2.2 **Invisível continua vendo**: com A invisível, B continua aparecendo no mapa de A, e A continua recebendo as atualizações de B.
- [ ] 2.3 Toque de novo ("Voltar a aparecer"): A volta a aparecer para B em alguns segundos. Anote se o boneco reaparece no mesmo ponto; o id de sessão muda (um bloqueio feito antes não vale mais para a nova sessão).
- [ ] 2.4 Alternar invisível/visível várias vezes seguidas e rápido não trava o botão nem mostra erro; o estado final corresponde ao último toque.
- [ ] 2.5 Sem rede por alguns segundos e com rede de volta: o estado (visível/invisível) escolhido continua valendo.

## 3. Parado sem andar 30 m não aparece

- [ ] 3.1 Abra o app em A **parado** (em casa) com B andando por perto: A **não** aparece para B (nem logo ao abrir, nem depois de minutos), porque falta histórico e ela não se afastou 30 m da primeira posição.
- [ ] 3.2 Ande mais de ~30 m com A: o boneco aparece para B (depois do próximo envio de posição).
- [ ] 3.3 Tremor de GPS parado (posição oscilando menos de 30 m) não faz A aparecer.
- [ ] 3.4 **Procurando rolê**, A aparece mesmo parada (quem procura não some por parado).

## 4. Parado 5 minutos some

- [ ] 4.1 Com A aparecendo (andou), fique **parado por 5 minutos** (ou simule sem sair de um raio de 30 m): o boneco de A some do mapa de B. Anote em quanto tempo sumiu (esperado: até ~5 min + o ciclo de posição).
- [ ] 4.2 Volte a andar mais de 30 m: o boneco reaparece.
- [ ] 4.3 Num **encontro** de rolê (veja o cenário 8) A continua visível para os participantes mesmo parada.
- [ ] 4.4 Quem está sem sinal por 2 min (app fechado, aparelho sem rede) some das listas; ao voltar, reaparece com a próxima posição.

## 5. Procurar rolê exige visível

- [ ] 5.1 Com A **invisível**, toque em procurar rolê (botão da moto): o app não conecta e mostra "Ligue a visibilidade para procurar rolê".
- [ ] 5.2 Com A visível, procurar funciona como antes: A e B (duas motos que combinam) aparecem com **anel laranja tracejado** e o cartão do rolê (ritmo, distância, parada).
- [ ] 5.3 Procurando e ficando invisível: a busca para, a proposta aberta (sem participantes) é cancelada, e a busca não volta sozinha ao voltar a ficar visível fora de um encontro (a pessoa procura de novo).
- [ ] 5.4 Quem procura rolê do **outro** tipo de veículo (moto x carro) aparece com cartão mínimo (não dá para entrar no mesmo rolê).
- [ ] 5.5 Desligar a busca com os bonecos ligados: A continua como boneco (sem anel) e a conexão da casa não cai.

## 6. Explicação única e "Agora não"

- [ ] 6.1 Com conta, servidor e localização e sem nunca ter aceito, ao abrir o mapa (fora da navegação) a folha de explicação abre sozinha. Ela **não** abre com outra folha aberta (busca, Avisar, preço de posto, cartão de encontro) nem na navegação.
- [ ] 6.2 **Entendi, aparecer**: a folha fecha, o boneco passa a aparecer para os outros e o botão fica com o olho aberto. A folha não volta (nem ao reabrir o app).
- [ ] 6.3 **Agora não** (reinstalar ou limpar os dados do app para repetir): o app fica **invisível vendo os outros**, a explicação **não volta a perguntar**, e **nunca** sai um boneco de A para B (confira no aparelho de B). O botão mostra o olho cortado; tocar nele abre a explicação para aceitar.
- [ ] 6.4 Fechar a folha sem escolher (voltar/deslizar) não bloqueia o mapa; ela volta na próxima abertura do app.
- [ ] 6.5 Sem aceite, nada é publicado nem lido (o mapa não recebe bonecos).
- [ ] 6.6 Texto da folha: claro, em português, sem termos técnicos; diz que a posição é aproximada e que dá para ficar invisível.

## 7. Bloquear e denunciar boneco

- [ ] 7.1 No aparelho de A, toque no boneco de B e **Bloquear** (confirme): o boneco some na hora para A e A some para B (nos dois sentidos).
- [ ] 7.2 O bloqueio vale com B de **tipo oposto** (A moto, B carro e o inverso): some dos dois mapas em até ~2 s; teste os dois sentidos (leitor do tipo oposto).
- [ ] 7.3 O bloqueio continua depois de ligar e desligar o rolê e de sair e voltar ao mapa na mesma abertura do app. (Em quadrado vizinho de outro tipo o bloqueio pode demorar até 5 min; anote.)
- [ ] 7.4 **Denunciar** abre os motivos (Incômodo, Comportamento, Perfil falso, Outro) e mostra "Denúncia enviada"; vale para boneco do próprio tipo e do tipo oposto.
- [ ] 7.5 Três denúncias de pessoas diferentes suspendem a conta (veja `docs/TESTES-MANUAIS-ROLE-POR-PERTO.md`, cenário 10): ao ser suspensa a pessoa deixa de aparecer, o mapa não mostra mais bonecos e aparece o aviso de recurso indisponível.
- [ ] 7.6 Depois de ficar invisível e voltar, bloquear/denunciar usando a sessão antiga do boneco não deve acertar a pessoa errada (a sessão muda).

## 8. Invisível em encontro

- [ ] 8.1 Com A e B num encontro de rolê em andamento, A fica invisível: A **continua no encontro** e continua vista pelos participantes até ele acabar; a posição do encontro segue; o encontro não cancela.
- [ ] 8.2 Quando o encontro acaba, a busca de A para sozinha e o cartão de fim (com quem estava, para bloquear/denunciar) aparece.
- [ ] 8.3 Voltar a ficar visível no meio do encontro: quando ele termina, a busca de A **continua**.
- [ ] 8.4 Uma proposta de A ainda sem participantes é cancelada ao ficar invisível.
- [ ] 8.5 Com A invisível no encontro, a faixa do rolê no topo do mapa e a folha "Procurando rolê" mostram **"Encontro em andamento. Você está invisível no mapa."** (sem a contagem de pessoas, sem as motos de quem procura e sem propostas) até o fim do encontro; a folha não mostra a dica de segurar o dedo no mapa. Voltando a ficar visível no meio do encontro, o texto volta a "Procurando rolê · ...".

## 9. Aparência: tema claro e escuro

- [ ] 9.1 No tema **escuro**: boneco de moto (capacete laranja #f08a3c, cabeça branca, viseira), boneco de carro (cinza claro, boné), base elíptica translúcida e, para quem procura e combina, o **anel tracejado**. Legíveis sobre o mapa escuro, nos zooms usuais de rua e de bairro.
- [ ] 9.2 No tema **claro**: o mesmo, com cabeça escura e viseira branca; **o carro em cinza mais escuro** (decisão sem mockup): confira o contraste sobre o mapa claro (ruas, parques, água).
- [ ] 9.3 Trocar de tema com o app aberto (o estilo do mapa recarrega): os bonecos e as setas reaparecem no tema novo, sem sumir.
- [ ] 9.4 Proporção e tamanho: o boneco (48 dp de altura) e a seta (20 dp) são legíveis sem ocupar demais o mapa; vários bonecos próximos continuam distinguíveis. Anote se a proporção/legibilidade precisa de ajuste (os bitmaps ainda não foram vistos).
- [ ] 9.5 O centro da base do boneco cai **exatamente** sobre a posição (a âncora usa `iconOffset` em dp); confira com a posição simulada fixa, com o mapa inclinado e com zoom alto.

## 10. Boneco de frente e seta que gira

- [ ] 10.1 O boneco fica **sempre de frente**, sem girar quando você gira o mapa ou muda o rumo da pessoa; só a seta gira com o rumo.
- [ ] 10.2 A seta aponta para onde a pessoa anda (confira com um aparelho andando para norte, leste, sul, oeste) e continua certa quando você gira o mapa (rotação em relação ao mapa, não à tela).
- [ ] 10.3 **Seta para cima (norte)**: a seta tem contorno e fica à frente do boneco; confira que está **legível apontando para cima** (no mockup original ela ficava escondida atrás do corpo; foi corrigido pondo a seta acima do boneco e com contorno, mas não foi visto em tela). Teste no tema claro e no escuro.
- [ ] 10.4 **Na navegação** (mapa inclinado): a seta fica deitada no chão sem distorcer demais e continua legível apontando para cima; o boneco continua de frente.
- [ ] 10.5 Dois bonecos sobrepostos: as setas ficam numa camada acima de todos os bonecos, então a seta de um nunca some sob o corpo do outro; anote se a sobreposição atrapalha a leitura.
- [ ] 10.6 Sem rumo (participante de encontro) o boneco aparece sem seta, não apontando para o norte.
- [ ] 10.7 **Animação**: quando a lista chega, os bonecos **andam** da posição antiga até a nova em ~2 s, sem pulo; quem chega aparece no lugar, quem sai some na hora. Anote se a fluidez está boa a ~15 quadros/s e se o mapa fica pesado (medição, cenário 17).

## 11. Botão Invisível: sem sobreposição

Confira com a pilha de botões do mapa, o botão Avisar e o botão Centralizar, no tema claro e no escuro.

- [ ] 11.1 **Retrato, mapa livre**: o olho está na coluna da direita entre Rolê e Centralizar, sem tocar nem cobrir os outros botões, os atalhos nem o cartão de baixo ("Pronto para rodar").
- [ ] 11.2 **Paisagem, mapa livre**: o olho está na coluna da direita, sem sobrepor botões nem a coluna esquerda.
- [ ] 11.3 **Retrato, navegando**: o olho fica no topo da coluna de baixo à direita, acima de Avisar e Centralizar, sem cobrir o banner de manobra; o cartão do aviso encolhe um pouco para ele caber.
- [ ] 11.4 **Paisagem, navegando**: o olho fica na coluna de baixo à direita, sem cobrir a faixa do topo, a pílula de velocidade nem o aviso de radar.
- [ ] 11.5 **Paisagem + pílula do encontro, navegando, em tela baixa (~360 dp de altura)**: o botão Invisível **some da navegação** (não cabe sem sobrepor) e nada fica sobreposto; volta ao parar de navegar ou sair do encontro. Confira que o resto da tela está intacto nesse caso.
- [ ] 11.6 **Tela dividida / altura curta**: faltando espaço o Invisível (e o Rolê) vão para o menu **"mais"**; o item mostra o estado (olho aberto/cortado) e a ação ("Ficar invisível"/"Voltar a aparecer") e funciona.
- [ ] 11.7 **Centralizar sempre visível**: em qualquer altura (inclusive com 2 vagas) o botão Centralizar fica **fora** do "mais"; o menu engole primeiro Rolê e Invisível.
- [ ] 11.8 Sem aceite da explicação, o olho aparece como invisível e o toque abre a explicação.
- [ ] 11.9 Girar o aparelho com o botão e o menu abertos não perde o estado de visível/invisível.

## 12. Leitor de tela

- [ ] 12.1 Com TalkBack: o botão diz "Ficar invisível" ou "Voltar a aparecer", e o estado "Aparecendo no mapa"/"Invisível no mapa".
- [ ] 12.2 O mapa anuncia "N pessoas por perto" quando muda (com os bonecos ligados e **fora** da navegação); na navegação não anuncia.
- [ ] 12.3 O cartão do boneco (mínimo) é lido com tipo, distância e os botões Bloquear e Denunciar.

## 13. Sem rede e servidor antigo

- [ ] 13.1 Sem rede: o mapa continua normal, os bonecos antigos somem ou ficam congelados sem erro na tela e sem fechar o app; com rede, volta ao normal em até ~1 min.
- [ ] 13.2 **Servidor antigo** (ainda sem os bonecos, ou com `BONECOS_LIGADO="0"`): o app não mostra erro nem trava, a busca de rolê funciona como antes e nenhum boneco aparece. Com o kill switch, o app pausa os bonecos por 10 min sem aviso. **Rajada contra o servidor antigo**: com o app novo só com boneco (sem procurar rolê) contra o servidor antigo, acompanhe `wrangler tail` (ou o painel) por 2 min: o `visivel` recebe `mensagem_invalida` e o app pausa; não pode haver um vai e vem contínuo de `visivel`/`posicao`/`nao_procurando` (no máximo 3 reenvios por quadrado, 1 a cada 2 s) nem o aviso "Algo deu errado" na tela.
- [ ] 13.3 **App antigo contra servidor novo** (se tiver um build antigo): recebe só quem procura rolê, e os carros aparecem como moto (esperado, por isso o servidor vai antes do app).
- [ ] 13.4 Aviso "Muitas pessoas na região: você não aparece no mapa agora" (só se o limite de 500 for atingido, difícil de testar; pode ser simulado em teste de integração): a pílula é discreta e some depois.
- [ ] 13.5 Perder o sinal por mais de 2 min com o app aberto: A some do mapa de B e volta com a posição seguinte.

## 14. Divisa de quadrado sem duplicata

Os quadrados são de 1° x 1°; use localização simulada perto de uma divisa de grau inteiro (por exemplo, latitude ou longitude com decimais .99x/.00x).

- [ ] 14.1 Com A e B a poucos metros um do outro, **dos dois lados da divisa**, cada um vê **um só** boneco do outro (nada de dois bonecos quase no mesmo lugar). A dedupe junta cópias a até 25 m do mesmo veículo.
- [ ] 14.2 A atravessando a divisa andando: o boneco de A não pisca nem duplica por mais de um ciclo; a "casa" só troca depois de passar 300 m da divisa.
- [ ] 14.3 Perto de uma esquina de quatro quadrados o app abre mais conexões; confira que o consumo e o mapa continuam normais.
- [ ] 14.4 Bloquear um boneco na divisa esconde todas as cópias.
- [ ] 14.5 Duas pessoas realmente próximas (menos de 25 m) no mesmo quadrado continuam sendo dois bonecos.

## 15. Privacidade (conferência)

- [ ] 15.1 Capture o tráfego do app (por exemplo, com um proxy do servidor de desenvolvimento) e confira que nenhuma mensagem de lista contém `uid`, nome, velocidade ou a posição real; só `sessao`, `lat`, `lon` desviados, `rumo`, `veiculo`, `procurando`, `combina`.
- [ ] 15.2 O rumo chega arredondado a 10°.
- [ ] 15.3 Chegar a pé a 4,95 km reais mas 5,05 km desviado: a pessoa não aparece (a borda é pela posição desviada).
- [ ] 15.4 O texto de privacidade dos bonecos (sugestão em `docs/ARQUITETURA.md`, seção "Bonecos por perto") está na política do dono antes de publicar o app, **incluindo** a frase sobre o deslocamento ser o mesmo o dia todo.
- [ ] 15.5 **Desvio descobrível** (risco conhecido, só para confirmar o tamanho): A e B num encontro, a menos de 1 km do ponto (a rota mostra a posição real); B anota a posição real de A e a do boneco de A no mesmo instante. Depois do encontro, no mesmo dia, B aplica a mesma diferença ao boneco de A: o resultado deve cair a poucos metros da posição real de A (confirma que o desvio do dia é descobrível). Registre o resultado; a política precisa avisar disso.

## 16. Verificações do servidor (só o dono)

- [ ] 16.1 **Kill switch**: mudar `BONECOS_LIGADO` para `"0"` no painel da Cloudflare (ou no `wrangler.toml` e publicar): os bonecos somem em poucos segundos sem republicar o app, o rolê por perto continua. Voltar para `"1"` restaura. Atenção: mudar no painel publica uma versão nova do Worker (todas as conexões caem e reconectam; confira que um encontro em andamento sobrevive à reconexão), e o próximo `deploy-nearby` volta o valor para o `"1"` do `wrangler.toml`.
- [ ] 16.2 `GET /health` responde `200 ok` depois da publicação, e o app novo conecta.
- [ ] 16.3 Ordem de publicação: o servidor **antes** do app (workflow `deploy-nearby`). Nunca disparar o workflow sem a confirmação do dono.

## 17. Medições que ainda não foram feitas

Estas medições **não foram realizadas** (o teste de carga do repositório não exercita os bonecos). Meça antes de crescer:

- [ ] 17.1 **Custo da animação no aparelho**: com ~30 a 60 bonecos simulados, observe uso de CPU/GPU, temperatura e bateria numa janela de 10 min (a animação redesenha a fonte do mapa a ~15 quadros/s por 2 s a cada lista). Anote o aparelho e se o mapa engasga (principalmente na navegação).
- [ ] 17.2 **CPU do servidor**: com cenas de 100 a 500 pessoas visíveis por quadrado (script de carga ou várias sessões simuladas), observe o tempo de CPU por rodada de 2 s das Celulas no painel da Cloudflare (a lista é proporcional a quem olha x alvos, sem índice espacial) e se aparece erro de CPU excedida.
- [ ] 17.3 **Mensagens cobradas e duração (GB-s)**: depois de um dia de uso real, confira no painel quantas requisições (mensagens de WebSocket / 20) os bonecos geraram e compare com a estimativa de ~4.500 por dia para 300 pessoas visíveis a 15 s com um leitor cada. Confira também a **"Duration" (GB-s) dos Durable Objects**: a cota grátis é 13.000 GB-s por dia (~29 h de Celula acordada somando todas); cada pessoa com o mapa aberto mantém pelo menos 2 Celulas acordadas e o alarme de 30 s as acorda mesmo sem mensagem. Anote quantas pessoas e horas de mapa geraram quantos GB-s. Se passar de ~50% da cota, desligue os bonecos (`BONECOS_LIGADO="0"`) antes de divulgar: estourar derruba o Worker inteiro (rolê por perto, encontros e Avisos) até 00:00 UTC.
- [ ] 17.4 **Tamanho do anexo do socket** no pior caso (a medição foi 1.689 bytes de 2 KB em teste): confira que não aparece erro de anexo em uso real.
- [ ] 17.5 **Bateria** com o app aberto 1 h no mapa com bonecos ligados e desligados (invisível não reduz o GPS nem a leitura; compare com o mapa sem aceite).
- [ ] 17.6 **Dados móveis**: zere o contador de dados móveis do app no Android (Configurações > Rede > Uso de dados) e deixe o mapa aberto 1 h com bonecos por perto; repita com poucos e com muitos bonecos (simulados). A estimativa é de ~8 KB por lista a cada 2 s, até ~14 MB por hora por conexão num quadrado cheio, e o leitor do tipo oposto dobra isso (quem olha não tem teto: o limite de 500 é só de quem aparece). Anote o consumo e o número de bonecos na tela.

## Se algo falhar

Anote: aparelho, versão do Android, orientação e tema, o cenário, o que apareceu na tela e, se possível, a hora para cruzar com os logs do servidor (`wrangler tail`). Falhas de aparência (bitmaps, seta, âncora, contraste do carro no tema claro) e de layout (sobreposição do botão Invisível) são as mais prováveis, porque nunca foram vistas em tela.
