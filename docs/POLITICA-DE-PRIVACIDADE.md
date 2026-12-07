# Política de privacidade do Rumo

> **Rascunho para revisão do dono.** Foi escrito a partir do que o código e os docs técnicos fazem hoje
> ([ARQUITETURA.md](ARQUITETURA.md), [ROLE-POR-PERTO.md](ROLE-POR-PERTO.md), [FIREBASE.md](FIREBASE.md)). Itens marcados com
> **[CONFERIR]** são dados que o dono precisa preencher ou confirmar (nome do responsável, e-mail de contato, serviços de
> terceiros, prazos). Não é aconselhamento jurídico: antes de publicar, vale uma revisão de quem entende da LGPD.
> A seção "Bonecos por perto" e a sua cópia em [ARQUITETURA.md](ARQUITETURA.md) devem ficar iguais.

Última atualização: **[CONFERIR: data da publicação]**.

## Quem somos

O Rumo é um aplicativo para Android de apoio a quem viaja de moto ou de carro (navegação, garagem, manutenção, amigos e
rolês). O responsável pelo tratamento dos dados é **[CONFERIR: nome ou razão social do responsável]**. Para falar sobre
privacidade: **[CONFERIR: e-mail de contato]**.

## Resumo em poucas linhas

- A conta é **opcional**. Sem conta, o Rumo funciona no aparelho e nada vai para a nuvem.
- Sua posição exata **não é gravada** em banco no servidor do Rolê por perto, dos bonecos e dos avisos.
- Outros usuários nunca veem seu nome, e-mail ou foto nos bonecos nem nos avisos.
- Você pode ficar **invisível**, desligar a voz dos avisos, bloquear e denunciar pessoas, e **apagar a conta** com todos os
  dados pelo próprio app.

## Que dados o Rumo usa

### 1. Dados que ficam só no aparelho

Trajeto completo das viagens (pontos do GPS), locais recentes, mapas e bancos offline, pareamento com o Pod (Bluetooth) e
as preferências do app. Não saem do aparelho.

### 2. Conta e sincronização (opcional)

Se você criar uma conta (Google ou e-mail e senha, via Firebase Authentication), o Rumo guarda no Firebase (Firestore),
numa área que só você lê e grava:

- perfil e dados da moto ou do carro, hodômetro, abastecimentos, itens de manutenção;
- locais favoritos, o **resumo** de cada viagem (sem os pontos do trajeto) e a preferência de voz.

Para amigos e rolês, o app publica também: nome de exibição e um índice de busca por nome (qualquer usuário com conta pode
procurar pelo nome), perfil público, convites, amizades, bloqueios e os rolês de que você participa (com orçamento e custo
por pessoa). Rolês vencidos são apagados automaticamente pelo Firestore, com atraso de até cerca de 24 h.

### 3. Localização

O app pede a localização **precisa** do aparelho para navegar, mostrar sua posição no mapa e os recursos abaixo. A
localização é usada enquanto o app está em uso (e durante a navegação ativa, quando o serviço em primeiro plano mostra a
notificação).

- **Compartilhar a localização com amigos (opcional):** só vale entre amigos que se autorizaram mutuamente. Sua posição
  ao vivo é publicada no Firestore enquanto o app está aberto (ou com o Pod conectado) e há ao menos um amigo autorizado. Ao
  fechar o app, perder a permissão ou desfazer a amizade, essa posição é **apagada**.
- **Rolê por perto, bonecos e avisos:** usam o servidor próprio do Rumo (Cloudflare), descritos abaixo. Esse servidor não
  usa o Firestore para posição.

### 4. Rolê por perto (opcional)

Para procurar um rolê com quem está por perto, o app envia ao servidor sua posição (a cada 15 a 30 s), o tipo de veículo e
o que você quer combinar (por exemplo, orçamento). O servidor mostra aos outros uma **posição aproximada** (desvio de 50 a
100 m), nunca a real, sem nome, e só enquanto você procura. A posição exata fica **só na memória** do servidor e no estado
temporário da conexão, nunca em banco. Quando duas pessoas aceitam um encontro, os participantes veem a posição real um
do outro quando estão a menos de 1 km do ponto combinado.

### 5. Bonecos por perto

Com o Rumo aberto no mapa, outras pessoas por perto (até 5 km) podem ver um boneco anônimo seu: tipo de veículo, uma posição aproximada, deslocada de 50 a 100 metros e a mesma durante o dia, e o sentido em que você anda. Não mostramos nome, foto, modelo nem identificador de conta, e quem está parado há cerca de 5 minutos deixa de aparecer.

Você pode ficar invisível a qualquer momento pelo botão no mapa; invisível, você ainda vê os outros, mas não aparece.

O servidor usa a posição exata só para decidir quem aparece para quem, mantendo-a apenas na memória e no estado temporário da conexão, e não a grava em banco; se você denunciar alguém, a posição aproximada de quem foi denunciado fica guardada com a denúncia. Você pode bloquear e denunciar qualquer boneco.

O deslocamento é o mesmo durante todo o dia: quem souber onde você está de verdade num momento (por exemplo, num encontro ou vendo você) pode deduzi-lo e, até o fim do dia, saber a sua posição exata a partir do boneco.

A explicação aparece na primeira vez; até você aceitar, você não aparece. "Agora não" deixa você invisível. A escolha de
ficar invisível fica só no aparelho (ao reinstalar o app, volta ao padrão e a explicação aparece de novo).

### 6. Avisos da comunidade

Você pode avisar blitz, acidente, buraco, obstáculo na pista ou via alagada. O aviso guarda o tipo e **a posição do ponto
avisado** (não o seu trajeto), mais o sentido em que você se movia ao avisar (só se estava a 10 km/h ou mais; os outros veem esse sentido arredondado a 10°), e fica visível para todos por perto, **sem nome e sem qualquer identificador seu**. O
servidor guarda o identificador da sua conta só para impedir voto repetido e limitar o ritmo de avisos e votos; esse
identificador nunca é enviado a outros usuários e é apagado junto com o aviso. Avisos expiram sozinhos (blitz e acidente em
3 h, obstáculo em 6 h, via alagada em 12 h, buraco em 14 dias) e somem quando 6 pessoas ou mais votam que o perigo não
existe mais. Os avisos são informações de outros usuários e podem estar errados; não os use como incentivo a infringir a
lei de trânsito.

### 7. Bloqueios e denúncias

Você pode bloquear e denunciar usuários (bonecos, rolê, avisos). O bloqueio vale nos dois sentidos. A denúncia guarda o
motivo e a posição **aproximada** de quem foi denunciado; denúncias repetidas de pessoas diferentes podem suspender a
conta denunciada. **[CONFERIR: por quanto tempo as denúncias ficam guardadas]**.

### 8. Serviços de terceiros

Para funcionar, o app se comunica com serviços externos, que recebem dados técnicos como o endereço IP e o que for
necessário para o serviço:

- **Google / Firebase** (login, Firestore): conta e dados sincronizados, conforme a seção 2.
- **Cloudflare** (servidor do Rolê por perto, bonecos e avisos): recebe seu ID de login (token) e as posições descritas acima.
- **Cálculo de rotas e limites de velocidade** (servidor público de roteamento, Valhalla/OpenStreetMap): recebe os pontos da
  rota que você calcula ou segue. **[CONFERIR: provedor dos mapas/tiles e do endereço/busca de lugares, e o que cada um recebe]**
- **Perigos fixos (radares, lombadas, travessias)** do OpenStreetMap (Overpass) e do Pardal: o Overpass recebe só o
  retângulo arredondado do quadrado de 0,1° e, com o Pardal baixado, deixa de receber consultas por posição naquela UF.
- **Preços de combustível (ANP), catálogos e mapas offline**: baixados como arquivos públicos (GitHub Releases); o app não
  envia sua posição nesses downloads (o servidor vê apenas o que qualquer download expõe, como IP e a versão do app).
- **Trânsito:** **[CONFERIR: se há provedor de trânsito ativo e o que ele recebe]**.

O Rumo **[CONFERIR: confirmar que não há anúncios, rastreadores de terceiros nem Google Analytics/Crashlytics no build]**.

## Para que usamos os dados

Para fazer o app funcionar (navegar, sincronizar sua garagem entre aparelhos, conectar amigos, procurar rolê, mostrar quem
está por perto e os avisos), proteger a comunidade (bloqueios, denúncias, limites contra spam e suspensão) e manter o
serviço dentro do plano gratuito (limites de taxa). Não vendemos dados nem os usamos para publicidade.
**[CONFERIR: base legal LGPD — em geral execução do serviço pedido e consentimento para localização e compartilhamento.]**

## Com quem os dados são vistos

- **Seus dados da conta:** só você (regras do Firestore).
- **Amigos:** o nome, o perfil público e, se você autorizar, a localização ao vivo.
- **Pessoas por perto:** apenas o boneco anônimo (seção 5) e, se você procurar rolê, o que combina o rolê (seção 4).
- **Todos:** os avisos que você criar, sem identificação (seção 6).

## Por quanto tempo guardamos

- **Conta e dados sincronizados:** até você apagar a conta.
- **Localização ao vivo para amigos:** apagada ao parar de compartilhar, fechar o app ou perder a permissão.
- **Posição para rolê, bonecos e avisos:** a posição exata não é gravada; some da memória do servidor quando você sai,
  fica invisível ou passa cerca de 2 minutos sem sinal.
- **Avisos:** até expirarem ou serem desmentidos (seção 6).
- **Rolês:** vencem e são apagados automaticamente.
- **Denúncias e suspensões:** **[CONFERIR: prazo]**.

## Seus direitos e controles

- **Ficar invisível** pelo botão no mapa; **desligar a voz dos avisos** da comunidade em Perfil > Avisos na estrada.
- **Bloquear e denunciar** qualquer pessoa.
- **Apagar a conta e os dados** em Garagem > perfil > apagar conta: remove o perfil, os dados sincronizados e a
  localização ao vivo. Fica apenas um marcador técnico de exclusão pendente, de propósito, sem dados pessoais.
- **Negar ou retirar a permissão de localização** nas configurações do Android (os recursos que dependem dela deixam de
  funcionar).
- Pela LGPD você também pode pedir confirmação do tratamento, acesso, correção, portabilidade e informação sobre
  compartilhamento, escrevendo para **[CONFERIR: e-mail de contato]**.

## Segurança

O acesso aos dados do Firestore é protegido por regras testadas, e o servidor do Rolê por perto confere o token de login a
cada conexão. Nenhum sistema é totalmente seguro; veja também o risco do desvio fixo do dia na seção 5.

## Crianças

O Rumo não é direcionado a menores de 18 anos. **[CONFERIR: se a idade mínima do app deve ser outra.]**

## Mudanças nesta política

Quando esta política mudar, o app e esta página mostram a data da última atualização. **[CONFERIR: como os usuários serão avisados de mudanças relevantes.]**
