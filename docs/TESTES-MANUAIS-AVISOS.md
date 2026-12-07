# Roteiro de testes manuais: avisos da comunidade

Para fazer com **dois aparelhos, cada um com uma conta diferente** (Ana e Beto), com um build que tenha `NEARBY_URL` configurado e o servidor `workers/nearby` **já publicado com os avisos** (workflow `deploy-nearby`; veja `docs/ROLE-POR-PERTO.md`, seção "Avisos da comunidade"). Os testes automatizados cobrem as regras (validade, votos, cotas, ETag, voz); **aqui está o que só se confirma no aparelho**: botão, folha, pinos, cartão, mensagens, voz e o layout em retrato e paisagem. Nada disso foi visto em tela por quem escreveu o código. Marque cada item e anote o que falhar, com a orientação e o que apareceu.

Preparação:

1. Aparelhos A (Ana) e B (Beto), ambos logados, com localização permitida ao app. Pode ser carro ou moto ativa (o aviso é o mesmo).
2. Para os testes de distância use localização simulada nos aparelhos (ou ande). Anote a posição de A ao criar cada aviso.
3. Um aviso novo aparece para os outros em até ~1 minuto (o app busca a cada 60 s, só com o mapa visível ou a navegação ativa).
4. Os limites de taxa são por pessoa: 1 aviso a cada 60 s, 10 por hora, 20 votos por minuto. Espere entre os cenários 1 e 2 ou use contas diferentes para não esbarrar neles sem querer.

## 1. Criar cada um dos 5 tipos

- [ ] 1.1 Com a conta logada e o servidor configurado, o mapa mostra o botão **Avisar** (triângulo amarelo). Sem conta (ou sem `NEARBY_URL`) ele não existe.
- [ ] 1.2 Toque em **Avisar** pela primeira vez: a folha explica que o aviso fica visível para todos por perto, sem nome, com o botão **Entendi**. Depois de "Entendi" aparecem **cinco botões grandes**: Blitz, Acidente, Buraco, Obstáculo na pista e Via alagada. Nas vezes seguintes a explicação não volta.
- [ ] 1.3 Toque em **Blitz**: a folha fecha e aparece "Aviso enviado". Um pino de blitz surge no ponto onde você está, no seu aparelho, com ícone próprio, diferente dos de radar e lombada.
- [ ] 1.4 Repita para **Acidente**, **Buraco**, **Obstáculo na pista** e **Via alagada**, esperando **60 s entre um e outro** (limite de 1 aviso por 60 s), em pontos a mais de 150 m uns dos outros. Cada tipo tem um pino de cor e desenho distintos e legíveis no mapa claro e no escuro.
- [ ] 1.5 Sem posição (localização desligada ou sem fix): o botão **Avisar** fica apagado e, ao tocar, explica "Sem a sua posição atual. Ligue a localização para avisar".

## 2. Aparecer no segundo aparelho

- [ ] 2.1 Com o mapa de B aberto e visível a poucos km de A, os cinco pinos criados por A aparecem em até ~1 min, sem B fazer nada.
- [ ] 2.2 Toque num pino no aparelho de B: o cartão mostra o tipo, "Avisado há N min · a X km", "N confirmaram" (o autor conta como 1), a última confirmação e os botões **Ainda está aqui** e **Não está mais**. **Nada de nome ou de quem avisou.**
- [ ] 2.3 Toque em área vazia do mapa ou no X: o cartão fecha. O botão voltar também fecha.
- [ ] 2.4 Um aviso criado por B aparece para A do mesmo jeito (ida e volta).

## 3. "Ainda está aqui"

- [ ] 3.1 Com B a **menos de 2 km** do aviso, toque em **Ainda está aqui**: aparece "Obrigado por confirmar", o botão fica marcado com ✓ e "N confirmaram" sobe.
- [ ] 3.2 Toque de novo em **Ainda está aqui** (mesmo voto): nada muda (voto repetido não renova nem soma).
- [ ] 3.3 Troque para **Não está mais**: "Obrigado por avisar que não está mais", o ✓ passa para o outro botão e a contagem acompanha. Volte para "Ainda está aqui" e confira que a pessoa saiu da conta dos "não".
- [ ] 3.4 O voto dado continua marcado ao fechar e reabrir o cartão e depois de uma nova busca (até ~1 min).

## 4. Seis desmentidos removem o aviso

Precisa de 6 contas diferentes (ou combine com amigos). O servidor conta pessoas distintas, não toques.

- [ ] 4.1 Com 5 pessoas diferentes votando **Não está mais**, o aviso continua no mapa (5 mantém).
- [ ] 4.2 O 6º "não" de uma pessoa diferente apaga o aviso: aparece "Aviso removido. Obrigado!" e o pino some para quem votou e, em até ~1 min, para os outros aparelhos.
- [ ] 4.3 Votar (**Ainda está aqui** ou **Não está mais**) num aviso que acabou de ser removido por outra pessoa mostra "Esse aviso não existe mais" e o pino some (só tocar no pino abre o cartão normalmente, até a próxima busca tirá-lo).

## 5. Voto a mais de 2 km

- [ ] 5.1 Com o aparelho a **mais de 2 km** do aviso, abra o cartão: **Ainda está aqui** e **Não está mais** ficam desligados, com a explicação "Chegue perto para confirmar". "a X km" mostra a distância.
- [ ] 5.2 Aproxime-se (ou mude a localização simulada) para menos de 2 km: os botões ligam sozinhos.
- [ ] 5.3 Sem posição do aparelho: o cartão diz "Sem a sua posição. Chegue perto para confirmar" e os botões ficam desligados.

## 6. Expiração

As validades reais são longas (blitz e acidente 3 h, obstáculo 6 h, via alagada 12 h, buraco 14 dias); confira pelo menos a blitz esperando 3 h, ou peça ao dono para conferir os registros no servidor.

- [ ] 6.1 Um aviso de blitz sem nenhum "sim" novo some do mapa depois de 3 h (no máximo ~1 min de atraso do polling), e nunca volta.
- [ ] 6.2 Um "Ainda está aqui" de outra pessoa renova a validade inteira: o aviso passa das 3 h originais.
- [ ] 6.3 Quando o último "sim" passa de metade da validade, o pino ganha o anel cinza (aviso antigo).
- [ ] 6.4 O próprio autor tocar de novo em Blitz no mesmo ponto não renova a validade (confira que o aviso ainda expira no prazo original).

## 7. Sem rede e lista antiga

- [ ] 7.1 Com os pinos na tela, ligue o modo avião: os pinos **ficam**, com anel cinza (lista desatualizada), e o cartão diz "Sem atualização agora: mostrando o último recebido". Nenhuma tela de erro.
- [ ] 7.2 Em modo avião, toque em **Avisar** e escolha um tipo: "Não foi possível enviar. Confira a internet". Votar em modo avião dá o mesmo texto.
- [ ] 7.3 Desligue o modo avião: em até ~1 min a lista atualiza e o anel cinza some dos avisos recentes.
- [ ] 7.4 Mande o app para segundo plano (ou abra outra aba sem navegar) por alguns minutos e volte ao mapa: ele busca de novo ao voltar (o polling só roda com o mapa visível ou navegando).

## 8. Conta suspensa

Peça ao dono para suspender uma conta de teste (rota de administração descrita em `docs/ROLE-POR-PERTO.md`).

- [ ] 8.1 Com a conta suspensa, **Avisar** e votar dão "Sua conta está suspensa e não pode enviar avisos".
- [ ] 8.2 A suspensa continua **vendo** os avisos no mapa (a leitura é livre).
- [ ] 8.3 Tirada a suspensão, voltam a funcionar.

## 9. Limites de taxa e duplicata

- [ ] 9.1 **1 aviso por 60 s**: crie um aviso e tente criar outro (de outro tipo, em outro ponto) em menos de 60 s: aparece "Muitos avisos seguidos. Tente de novo em N s". Depois de 60 s funciona.
- [ ] 9.2 **Duplicata a 150 m**: com um aviso de Buraco ativo, crie outro **Buraco** a menos de 150 m: aparece "Esse aviso já existia, confirmado" e **não surge um segundo pino** (o existente ganha 1 "sim" se for outra pessoa). A mais de 150 m, ou de outro tipo, o aviso é novo.
- [ ] 9.3 A duplicata não gasta o limite de 60 s: logo depois de confirmar uma duplicata, criar um aviso novo funciona.
- [ ] 9.4 **10 por hora**: o 11º aviso novo em uma hora (com 60 s entre cada) dá a mensagem de muitos avisos seguidos com espera de alguns minutos.
- [ ] 9.5 **20 votos por minuto**: votar em mais de 20 avisos diferentes em 1 minuto dá a mesma mensagem (difícil de fazer à mão; opcional).

## 10. Interruptor e voz da navegação

Precisa de navegação com rota. Use um aviso de blitz a poucos metros da rota e passe por ele (ou localização simulada).

- [ ] 10.1 Perfil > Avisos na estrada tem o interruptor **Avisos da comunidade**, **ligado por padrão** (instalação nova ou conta limpa).
- [ ] 10.2 Com ele ligado e **Voz** ativa, ao se aproximar de um aviso **à frente na rota** (até 40 m do traçado) a voz fala: blitz a 800 m e 300 m, acidente a 500 m, obstáculo na pista a 300 m, buraco a 150 m, via alagada a 300 m. O cartão de aviso do mapa mostra o aviso.
- [ ] 10.3 Aviso fora da rota (a mais de ~40 m do traçado) e aviso **atrás** de você não falam.
- [ ] 10.4 Em **Mudo** a voz não fala (o cartão continua).
- [ ] 10.5 Desligue o interruptor: a voz e o cartão dos avisos da comunidade param (radares e lombadas seguem conforme as próprias chaves). Ligue de novo e volte a ouvir.
- [ ] 10.6 **Sem rota** (só o mapa livre ou só gravando): avisos da comunidade não falam; os pinos aparecem normalmente.
- [ ] 10.7 Aviso **vencido por validade** não fala nem aparece no cartão (a prova prática é demorada; marque se não for possível testar).
- [ ] 10.8 Nunca há **pino duplicado** no mapa, nem um pino de perigo fixo sobre o de aviso, ao navegar perto de um aviso.
- [ ] 10.9 Limitação conhecida: com a tela apagada ou o mapa fora da tela o polling para; um aviso desmentido nesse tempo ainda pode ser falado até vencer. Anote se isso incomodar.

## 10A. Rumo do aviso e pista oposta

Precisa do servidor com o campo `rumo` (veja `docs/ROLE-POR-PERTO.md`). Use uma via de mão dupla (ou localização simulada com rumo).

- [ ] 10A.1 A cria um aviso de blitz **andando a 10 km/h ou mais** no sentido norte. B navega com rota **no mesmo sentido** passando pelo aviso: a voz fala (800 e 300 m) e o cartão aparece.
- [ ] 10A.2 B navega com rota pelo **sentido oposto** da mesma via: a voz **não** fala esse aviso e o cartão não o mostra (o pino continua no mapa).
- [ ] 10A.3 A cria um aviso **parado** (ou abaixo de 10 km/h): ele vai sem rumo e fala para B nos **dois** sentidos, como antes.
- [ ] 10A.4 Compatibilidade: com o servidor ainda sem o campo `rumo`, criar avisos continua funcionando (sem erro) e todos falam nos dois sentidos; um app antigo cria e vê avisos normalmente contra o servidor novo.

## 10B. Busca pela rota

- [ ] 10B.1 Navegue (ou simule) com uma rota que entra num quadrado de 1° vizinho entre ~20 e 30 km à frente (perto de uma divisa de latitude ou longitude inteira). Com um aviso criado por B logo depois da divisa, ele aparece no mapa e no cartão **antes** de você chegar a 20 km dele (em até ~1 minuto depois que o ponto da rota fica a 30 km à frente).
- [ ] 10B.2 Sem rota (mapa livre), o mesmo aviso só aparece ao chegar a ~20 km dele, como antes.
- [ ] 10B.3 Com o mapa fora da tela e sem navegação, nenhuma busca acontece (o polling de 60 s continua só com o mapa visível ou a navegação ativa).

## 11. Layout em retrato

- [ ] 11.1 Mapa livre: **Avisar** embaixo à direita, acima do cartão de baixo ("Pronto para rodar"), sem cobrir a coluna de botões do topo (postos, trânsito, rolê, localização); com pouca altura a coluna mostra menos botões e o "mais" em vez de colidir com ele.
- [ ] 11.2 Com outro cartão aberto (moto, proposta, posto, lugar, prévia de rota) o botão **Avisar** some ou cede; ao abrir o cartão de um aviso, ele ocupa o lugar dos outros cartões embaixo e **não** sobrepõe o botão.
- [ ] 11.3 **Gravando** sem navegar: **Avisar** fica ao lado do cartão de perigo, sem sobrepor.
- [ ] 11.4 **Navegando**: o botão fica na mesma coluna do **Centralizar**, embaixo à direita acima da barra fina; o cartão do aviso abre **no alto, abaixo do banner de manobra**, com altura limitada e rolável, sem cobrir o selo de limite nem o cartão de radar/lombada (em tela de uns 640 dp de altura confira especialmente); com a pílula do encontro ele desce abaixo dela.
- [ ] 11.5 A folha **Avisar** cabe na tela com os 5 botões (grade de 2 colunas, texto de "Obstáculo na pista" em até 2 linhas sem cortar) e respeita a barra de gestos.
- [ ] 11.6 As mensagens ("Aviso enviado" etc.) aparecem em Toast curto e não escondem de vez os botões de baixo.

## 12. Layout em paisagem

- [ ] 12.1 Mapa livre: o cartão do aviso aparece **no topo da coluna esquerda** (que esconde os atalhos), e **Avisar** fica na borda direita embaixo, sem colidir com os botões da direita nem com as abas (trilho vertical à esquerda).
- [ ] 12.2 **Navegando em paisagem** (arranjo C): confira juntos, sem nenhuma sobreposição:
  - a **faixa do topo** (manobra, distância, via, chegada) e a folga de 72 dp à direita;
  - a **pílula** embaixo à esquerda (velocidade + selo de limite);
  - os botões **Mudo/Voz** e **Encerrar** embaixo à direita;
  - **Avisar** e **Centralizar** na coluna da direita, **acima** de Mudo/Encerrar;
  - o cartão de radar/lombada (`PerigoCard`, ~230 dp) acima da pílula.
- [ ] 12.3 Ainda navegando em paisagem, toque num pino: o cartão do aviso abre no canto superior direito, **à direita do cartão de radar e da pílula do encontro** e **à esquerda** da coluna Avisar/Centralizar, abaixo da faixa do topo (e abaixo da pílula do encontro, se houver), com altura que **não desce sobre Mudo/Encerrar**. Em janelas de 600 a 640 dp de largura ele fica estreito (~260 dp): o texto e os dois botões de voto precisam continuar legíveis (rola se faltar altura).
- [ ] 12.4 Toque no X, no vazio do mapa ou no voltar: o cartão fecha e a navegação continua.
- [ ] 12.5 **Gire** (retrato para paisagem e de volta) com o cartão aberto e navegando: a navegação continua; o cartão volta a abrir ou fecha sem travar nem sobrepor (a seleção do aviso pode ser perdida na rotação; anote o que acontece).
- [ ] 12.6 Começar a navegar fecha o cartão de aviso aberto.
- [ ] 12.7 Em tela dividida (janela deitada com menos de 600 dp) valem as regras de retrato.

## Se algo falhar

Anote: aparelho, retrato ou paisagem, navegando ou não, o que apareceu e o que era esperado. Mensagens de erro de rede aparecem só como Toast; o app nunca registra posição nem token. Para falhas de servidor, veja `docs/ROLE-POR-PERTO.md` (Testes e Endpoints) e peça ao dono o log do Worker `rumo-nearby`.
