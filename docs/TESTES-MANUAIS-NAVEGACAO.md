# Roteiro de testes manuais: navegação enxuta

Para fazer num aparelho, com GPS, saindo de casa (ou com uma localização simulada). A lógica de visibilidade é testada em JVM (`NavLayoutTest`); **aqui está o que só se confirma na tela**: tamanhos, sobreposições, áreas seguras e a rotação. Marque cada item e anote o que falhar, com a orientação e o que apareceu.

Preparação: Rumo instalado, localização permitida; se possível, conta logada com o botão do rolê visível, trânsito e postos ligados (para ver que tudo some na navegação).

## 1. Retrato (celular em pé)

- [ ] Antes de navegar: busca "Para onde?", botões de postos, trânsito e rolê, aba inferior e painel "Pronto para rodar" aparecem como sempre.
- [ ] Escolha um destino e toque **Iniciar navegação**. A barra de abas, a busca, as faixas, os botões de postos/trânsito/rolê e o painel "Pronto para rodar" **somem**.
- [ ] No topo há **só** um banner baixo: ícone da manobra, distância ("350 m") grande e o nome da via/instrução (até 2 linhas). Nada de linha "Depois".
- [ ] Embaixo há **só** uma barra fina: velocidade (km/h) grande, horário de chegada, "N min · X km", botão **Voz/Mudo** e **Encerrar**.
- [ ] O mapa ocupa o meio da tela; a moto e a rota à frente ficam visíveis (não escondidas por banner ou barra); a barra não invade a barra de gestos do sistema.
- [ ] Mexa no mapa com o dedo: aparece só o botão redondo **Centralizar**, acima da barra inferior; tocar nele volta a seguir a moto e ele some.
- [ ] Desvie da rota: o banner vira "Recalculando rota…" e depois volta à manobra.
- [ ] **Voz/Mudo** liga e desliga o aviso falado. **Encerrar** pede confirmação ("Encerrar navegação?"); **Continuar** mantém tudo; **Encerrar** volta à tela normal (abas, busca e botões voltam sozinhos).
- [ ] Com um encontro do rolê ativo: durante a navegação só aparece a pílula "Encontro · X km · Y min" acima da barra (nenhum cartão).

## 2. Paisagem (celular deitado)

- [ ] Durante a navegação, **uma coluna estreita à esquerda** (cerca de um quarto da largura) com: ícone e distância da manobra, nome da via, velocidade, horário de chegada e "N min · X km", **Voz/Mudo** e **Encerrar**. Nada de faixa larga cobrindo a altura.
- [ ] O mapa ocupa o resto da largura e **toda a altura**; a moto aparece centrada na parte do mapa que sobrou (não escondida atrás da coluna).
- [ ] Em aparelhos com recorte da câmera (notch) ou barra de navegação lateral, a coluna e os botões não ficam sob eles.
- [ ] Todo o texto da coluna cabe (ou rola) sem cortar o botão **Encerrar**, mesmo com a barra de status.
- [ ] Mexa no mapa: surge o botão **Centralizar** no canto inferior direito; some ao tocar.
- [ ] Com encontro ativo: a pílula do encontro fica no canto superior direito.
- [ ] **Encerrar** (com confirmação) volta à tela normal, também em paisagem.

## 3. Girar durante a navegação

- [ ] Gire de retrato para paisagem e de volta no meio de uma navegação: ela continua (rota, voz, gravação); o layout troca entre banner+barra e coluna lateral sem travar.
- [ ] Ao chegar ao destino aparece "Você chegou!" com **Concluir viagem**, nas duas orientações.

## 4. Movimento do mapa (estilo Waze)

Teste em movimento real (moto ou carro), com a navegação ativa e rotação ligada.

- [ ] **Fluidez**: a moto e o mapa deslizam continuamente (sem "pulinhos" de 1 em 1 segundo); o mapa não fica atrás da moto nem a moto "corre" à frente do mapa.
- [ ] **Curva fechada** (retorno, cotovelo de 90° ou rotatória): o mapa gira pelo caminho curto, sem dar a volta longa e sem estalo; a seta fica sobre o traçado da rota e aponta no sentido da rota.
- [ ] **Parar no semáforo e voltar**: parado, o mapa e a seta ficam quietos (não giram nem andam com a deriva do GPS); ao arrancar, voltam a andar e girar sem solavanco.
- [ ] **Zoom**: devagar ou parado o mapa fica mais perto (cerca de zoom 18); a ~90 km/h fica mais aberto (cerca de zoom 16), mudando devagar. A moto fica no terço inferior da tela, mais à frente quanto mais rápido; banner e barra não a cobrem.
- [ ] **Túnel / sem GPS**: ao perder o sinal o marcador anda no máximo ~1,5 s à frente e para (não "voa"); ao voltar o sinal, ele retoma sem atravessar o mapa em disparada.
- [ ] **Rumo ausente**: ao sair de um estacionamento ou parado a seta mantém a última direção (não vira para o norte).
- [ ] **Rotação desligada**: com a rotação do mapa desligada, o norte fica para cima, o mapa só desloca (sem girar) e a seta gira sozinha.
- [ ] **Longe da rota** (mais de ~25 m, ou fora da rota): a seta segue o GPS suavizado e não fica "grudada" no traçado; ao recalcular a rota ela volta a seguir o novo traçado.
- [ ] **Mexer no mapa**: arrastar o mapa para de seguir (aparece **Centralizar**); tocar em **Centralizar** volta a seguir.
- [ ] **Segundo plano**: ir para outro app e voltar não trava nem deixa a câmera presa; o app não consome CPU em segundo plano (o laço de quadros para).
- [ ] **Desempenho e bateria**: em uma hora de navegação o aparelho não esquenta anormalmente, o mapa mantém ~60 fps e a bateria cai em ritmo parecido com o de outro app de navegação.

## 5. Avisos de radar, lombada e travessia

Fonte: OpenStreetMap. **No Brasil a cobertura é incompleta**: radar móvel/blitz nunca aparece, e muitas lombadas e travessias não estão mapeadas. Escolha um trecho onde você sabe que há radar fixo, lombada e passagem de nível; confirme no mapa se há ícone ali antes de contar com o aviso. Teste em movimento (moto ou carro), com internet, **voz ligada** e o volume audível.

- [ ] **Navegando, em rota**: ao calcular uma rota que passa por um radar/lombada mapeados, o aviso aparece e fala na ordem: radar "à frente, 800 metros", "300 metros" e "Radar adiante" (~100 m); lombada a 300 e 100 m; travessia de trem a 400 m. Cada aviso uma vez só; passou, não repete.
- [ ] **Cartão (retrato)**: aparece no canto inferior esquerdo, acima da barra fina, com ícone grande, distância (ex.: "300 m"), nome do tipo e, em radar com limite no mapa, "Limite 60 km/h". Não cobre o banner de manobra nem o botão Centralizar; some depois de passar.
- [ ] **Cartão (paisagem)**: aparece ao lado do painel lateral, no canto inferior, sem cobrir o painel.
- [ ] **Acima do limite**: em radar com limite, passar da velocidade (mais ~2 km/h) deixa a distância e o limite em vermelho, com "Acima do limite" em linha própria, e a voz diz "Você está acima do limite". Abaixo, só informa o limite.
- [ ] **Modo livre / gravando** (sem rota): com "Gravar trajeto" ligado, andando acima de ~11 km/h em direção ao radar/lombada, o aviso e o cartão aparecem a até ~600 m, só dos que estão à frente (±35° do rumo). Parado ou devagar (abaixo de ~11 km/h) não avisa. Passar por um radar na via paralela ou no sentido contrário (quando o mapa tem `direction`) não deve avisar.
- [ ] **Sem internet**: com o modo avião, depois de ter rodado o trecho antes (cache de 30 dias), os avisos continuam. Em trecho nunca visto não há avisos e o app não trava nem fica tentando sem parar.
- [ ] **Desligar categoria**: Perfil > Avisos na estrada: desligue "Lombadas"; as lombadas somem do mapa em até ~1 s, sem voz e sem cartão; radares seguem. Desligue todas: nenhum aviso. Religue: voltam. A escolha persiste ao fechar e abrir o app.
- [ ] **Velocidade no pino do radar**: com zoom 13 ou mais, radar (e radar de trecho) com limite conhecido aparece como placa branca de aro vermelho com o número (ex.: "60"), legível no tema claro e no escuro. Radar sem limite mantém o ícone de câmera, sem número. Semáforo com câmera, lombada e demais perigos nunca mostram número.
- [ ] **Cartão com limite em destaque**: perto de radar com limite, o cartão mostra a distância grande e, logo abaixo do nome, "Limite 60 km/h" em negrito ("Média de 80 km/h" em radar de trecho; vermelho, com "Acima do limite" em linha própria, quando acima). Radar de velocidade sem limite mostra "Limite desconhecido". Lombada, semáforo com câmera e travessia não mostram linha de limite.
- [ ] **Mapa com ícones**: com zoom 13 ou mais aparecem radar (câmera em disco vermelho), semáforo com câmera, lombada e faixa sonora (triângulo amarelo) e travessia (disco amarelo com X); abaixo do zoom 13 não aparecem. Tocar num posto, moto ou ponto de encontro continua funcionando com ícones por cima/perto.
- [ ] **Parar no sinal**: parado a ~100 m de uma lombada ou semáforo com câmera, o cartão continua; ao arrancar ele segue até passar e some só depois. Em pista dupla o aviso pode vir da pista contrária (limitação conhecida).
- [ ] **Sem consulta ao mexer no mapa**: arraste e dê zoom no mapa à vontade: não deve gerar consultas (só a mudança de quadrado da posição e o cálculo de rota consultam).
- [ ] **Bateria**: uma hora de navegação com os avisos ligados não pesa mais que sem eles (a checagem roda a ~1 Hz no GPS que já existe).

## 6. Dados do Pardal (radares, lombadas e pontos de atenção)

Perfil > Avisos na estrada > "Dados de radares". Use um aparelho com Wi-Fi e, para os testes de rota, um trecho de pista dupla de SP com radar fixo conhecido.

- [ ] **Baixar SP no Wi-Fi**: Perfil > Dados de radares > "Escolher estados", marque SP. A linha vira "SP: baixando…" e depois "SP: atualizado hoje · N pontos". Feche e abra o app: continua baixado.
- [ ] **Modo avião, pista dupla**: com SP baixado, ligue o modo avião e navegue numa pista dupla com radar que fiscaliza um só sentido: avisa no sentido certo e não avisa no sentido contrário (nem pelo cartão, nem pela voz).
- [ ] **Estado não baixado cai no Overpass**: remova SP (ou rode em outra UF não baixada) com internet: os avisos continuam vindo do Overpass como antes (cobertura menor, sem sentido).
- [ ] **Dados móveis pedem confirmação**: com "Baixar só no Wi-Fi" ligado, desligue o Wi-Fi e toque "Atualizar agora": aparece "Usar dados móveis para baixar? ... (cerca de X MB)". "Agora não" não baixa; repetir e "Baixar" baixa. Desligando "só no Wi-Fi" o download segue sem perguntar.
- [ ] **Nunca pergunta navegando/gravando**: cruzando para outra UF durante a navegação ou gravação com dados móveis, o diálogo não aparece (aparece depois de encerrar, se ainda pendente).
- [ ] **Fronteira SP/MG**: com SÓ SP baixado, vá a Pouso Alegre (MG), no sul de MG e dentro do retângulo de SP: os avisos continuam vindo do Overpass (sem sentido). Baixe também MG: os radares passam a vir do Pardal (a cobertura exige SP e MG). Idem Brasília (DF dentro de GO): só com DF e GO baixados. Com dados móveis, a rota que cruza as duas UFs baixa as duas.
- [ ] **Só Wi-Fi, automático**: fora do Wi-Fi com "Baixar só no Wi-Fi" ligado, rodar em UF não baixada NÃO mostra diálogo nenhum; ao voltar o Wi-Fi e entrar noutro quadrado, baixa sozinho. Wi-Fi de hotspot do celular conta como dados móveis.
- [ ] **Pedido com várias UFs**: com dados móveis, "Atualizar agora" com SP e MG baixados abre UM diálogo com as duas UFs; "Baixar" baixa as duas. Tocar várias vezes seguidas na mesma UF não duplica.
- [ ] **Reserva vencida**: com SP baixado há mais de 14 dias e sem internet, os avisos de SP ainda aparecem (dado vencido como reserva).
- [ ] **Remover estado**: "Escolher estados", desmarque SP: some da lista; os radares de SP passam a vir do Overpass; o app não trava.
- [ ] **Usar dados do Pardal desligado**: nada novo é baixado e os avisos usam só o OpenStreetMap (os quadrados já no mapa trocam de fonte na hora). A seção mostra "Espaço usado" dos estados baixados.
- [ ] **Estado desatualizado**: um estado baixado há mais de 14 dias aparece como "desatualizado" e os avisos usam o Overpass nele até atualizar.
- [ ] **Pontos de atenção**: a categoria "Pontos de atenção" vem desligada por padrão; ligando, curvas, cruzamentos, escolas etc. do Pardal aparecem no mapa e avisam; desligando, somem.
- [ ] **Atribuição**: o texto de licença aparece na seção e os botões "Pardal" e "OpenStreetMap (ODbL)" abrem o navegador.

## 7. Desempenho da navegação (cronometrar antes e depois)

Os tempos saem no logcat com a tag `RumoMed` (só milissegundos, sem posição). Com o aparelho no USB:

```
adb logcat -c
adb logcat -s RumoMed
```

Para comparar "antes", instale a versão anterior ao pacote e cronometre à mão (o log só existe na nova); para "depois", leia as linhas abaixo. Repita cada cenário 3 vezes e anote a mediana.

- [ ] **Internet boa**: escolha um destino, toque em Rotas e depois em Iniciar. Anote `pedido de rota -> principal` (a rota principal aparece sozinha, antes das alternativas), `pedido de rota -> alternativas` (maior que o anterior; as alternativas surgem depois) e `iniciar navegacao -> primeiro progresso` (deve ser de poucos ms, com "progresso inicial", sem esperar o serviço).
- [ ] **Internet ruim** (modo 2G/limitado, ou Wi-Fi com sinal fraco): repita. A rota principal deve aparecer antes das alternativas; se a rede cair, o pedido tenta de novo (leitura de 15 s, 2 tentativas) e depois mostra "O servidor de rotas não respondeu", sem travar para sempre. Falha só das alternativas não mostra erro e a principal permanece.
- [ ] **Sem internet**: "Sem internet para calcular a rota." aparece; nenhuma linha de alternativas.
- [ ] **Sem posição conhecida** (app recém-aberto, GPS frio): Iniciar mostra primeiro progresso só quando o serviço publicar (a linha diz "servico"); com posição de rede, deve ser bem mais rápido que só com GPS.
- [ ] **Ponto de rede não aparece na viagem gravada**: grave uma viagem navegando, saindo de um local fechado ou com GPS frio (para a rede entrar primeiro). Ao abrir a viagem, o traçado, a distância e o ponto inicial vêm só do GPS: nenhum ponto isolado com precisão ruim (centenas de metros) no começo do traçado. Compare com uma viagem gravada sem navegação.
- [ ] **Ordem**: ao iniciar a gravação com navegação ativa, a instrução da curva e os avisos de radar continuam fluindo sem atraso perceptível enquanto a gravação salva pontos.

## 8. Limite de velocidade da via

Atenção: o limite vem do OpenStreetMap via Valhalla e pode divergir da placa real (dado ausente, desatualizado ou de via vizinha). O selo é um auxílio, não a fonte oficial.

- [ ] **Limites ao longo do trajeto**: escolha uma rota que você conhece, com placas de limite, e inicie a navegação. Ao passar por cada placa, confira se o selo mostra o mesmo limite (anote divergências).
- [ ] **Selo some onde desconhecido**: o selo só some onde nem o limite nem a classe da via são conhecidos; onde só a classe é conhecida aparece o estimado "~N" (próximo item).
- [ ] **Vermelho acima do limite + 5**: em trecho com limite, passe de limite + 5 km/h (ex.: 60 -> acima de 65): o selo fica vermelho; abaixo disso volta ao normal. Não há aviso por voz.
- [ ] **Recálculo de rota**: saia da rota de propósito para forçar o recálculo (ou troque de rota): o selo passa a refletir os limites da nova rota, sem mostrar limites da antiga.
- [ ] **Sem internet / servidor lento**: ative o modo avião (ou rede muito fraca) antes de iniciar: a navegação segue normal (instruções, progresso, avisos), apenas sem selo; sem mensagem de erro.
- [ ] **Selo estimado "~"**: numa via sem limite no mapa (rua local, estrada vicinal), o selo aparece como "~N" com borda tracejada, fundo branco, e nunca fica vermelho, mesmo acima da velocidade. Em via com limite real, o selo é o de sempre (borda sólida).
- [ ] **Paisagem, faixa do topo**: com o celular deitado e navegando, a faixa fina do topo mostra manobra, distância, via (uma linha, com "..." se longa, sem cortar o ícone) e chegada com "tempo · km"; ela deixa uma folga à direita (72 dp) e, com a pílula do encontro ativa, esta fica abaixo da faixa; nada se sobrepõe. "Recalculando rota..." aparece na própria faixa.
- [ ] **Paisagem, pílula**: embaixo à esquerda, a velocidade grande com o selo do limite ao lado (some se não há limite). Com aviso de radar, o cartão fica acima da pílula, sem sobrepor.
- [ ] **Paisagem, botões**: embaixo à direita, Mudo/Voz e Encerrar (pede confirmação). Ao sair do modo seguir, o botão de centralizar aparece acima deles (embaixo à direita), sem sobrepor.
- [ ] **Retrato**: gire de volta: banner, barra embaixo e selo flutuante como antes.
