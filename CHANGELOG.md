# Mudanças

Formato baseado em [Keep a Changelog](https://keepachangelog.com/pt-BR/1.1.0/).

## [Não lançado]

### Adicionado
- **Servidor (avisos e bloqueios)**: cada quadrado guarda no máximo 1000 avisos (saem antes os vencidos e desmentidos, depois os ativos de confirmação mais antiga); o aviso passa a guardar, de forma opcional, o sentido de quem avisou (arredondado a 10°) e a duplicata a 150 m só vale para o mesmo sentido; e o bloqueio passa a valer na hora também nos quadrados vizinhos (raio de 5 km). Compatível com app antigo e novo; publicar o servidor antes do app é recomendado, mas não obrigatório.
- **Bonecos por perto**: com a conta logada, o servidor configurado, a localização permitida e o mapa (ou a navegação) na tela, o mapa mostra **bonecos anônimos** de quem está por perto, de moto ou de carro, mesmo sem procurar rolê (tipo de veículo, posição desviada de 50 a 100 m e seta de rumo; quem procura rolê e combina ganha anel laranja; o boneco fica sempre de frente e só a seta gira; temas claro e escuro). Tocar abre o cartão do rolê (quem procura, do mesmo tipo) ou um cartão mínimo com **Bloquear** e **Denunciar**, também para o tipo oposto. Um botão **Invisível** (olho) no mapa e na navegação some da lista dos outros na hora, mas continua vendo os outros; a primeira vez abre uma explicação única ("Entendi, aparecer" / "Agora não", que deixa invisível). Procurar rolê exige estar visível. Quem está parado (menos de 30 m em 5 min, ou ainda sem andar 30 m ao abrir o app) ou sem sinal por 2 min não aparece. Raio de 5 km, 60 bonecos por lista, 500 pessoas por quadrado e tipo (acima disso o app avisa "Muitas pessoas na região"). O Centralizar nunca vai para o menu "mais". **Requer publicar o servidor ANTES do app**: o workflow `deploy-nearby` (Servidor de rolê por perto) só deve rodar com a confirmação do dono; com o app saindo antes, o app novo contra o servidor antigo recebe `mensagem_invalida` ao `visivel` e pausa os bonecos por 10 min sem aviso (tenta de novo a cada 10 min com o mapa na tela; os `nao_procurando` às posições são reenviados no máximo 3 vezes por quadrado, 1 a cada 2 s), a busca de rolê segue normal e nenhum boneco aparece; no sentido inverso (apps antigos contra o servidor novo), os **carros aparecem desenhados como moto**. Dá para desligar sem republicar o app pela variável `BONECOS_LIGADO` do Worker (`"0"`); mudar no painel publica uma versão nova do Worker (as conexões caem e reconectam) e é sobrescrito pelo `"1"` do `wrangler.toml` no próximo `deploy-nearby`. **Atenção**: a posição desviada ainda permite reconhecer quem se conhece por perto, e o desvio é um só por dia: quem souber a posição real da pessoa uma vez (encontro a menos de 1 km ou vendo-a) descobre o desvio e passa a ver a posição real do boneco dela no resto do dia; o custo de **duração** dos Durable Objects (13.000 GB-s/dia grátis, ~29 h de Celula acordada; estourar derruba o Worker inteiro, inclusive Rolê e Avisos) e os dados móveis (~14 MB/h por conexão em quadrado cheio) ainda precisam ser medidos; atualize a política de privacidade (texto sugerido em `docs/ARQUITETURA.md`); o desenho, o botão Invisível, a animação, o custo no aparelho e a CPU do servidor **não foram vistos nem medidos em aparelho**. Roteiro com dois aparelhos em `docs/TESTES-MANUAIS-BONECOS.md`, arquitetura em `docs/ARQUITETURA.md`, protocolo em `docs/ROLE-POR-PERTO.md`, design em `docs/superpowers/specs/2026-12-03-bonecos-por-perto-design.md`.
- **Avisos da comunidade (blitz, acidente, buraco, obstáculo e via alagada)**: com a conta logada e o servidor configurado, o botão **Avisar** do mapa (triângulo amarelo; no mapa livre e navegando, em carro ou moto) abre uma folha com cinco botões grandes; um toque registra o aviso na sua posição atual, sem digitar nada e sem nome (a primeira vez explica que o aviso fica visível para todos por perto). Os avisos aparecem como pinos próprios no mapa (zoom 8+), com anel cinza quando o último "sim" é antigo ou a lista está desatualizada; tocar abre o cartão com o tipo, "Avisado há N min", "N confirmaram" e **Ainda está aqui** / **Não está mais** (só a menos de 2 km do aviso; longe, os botões ficam desligados com "Chegue perto para confirmar"). Um "sim" novo renova a validade (blitz e acidente 3 h, obstáculo 6 h, via alagada 12 h, buraco 14 dias); repetir o mesmo "sim" não renova; **6 pessoas diferentes** dizendo "não está mais" apagam o aviso; avisar o mesmo tipo a menos de 150 m de outro vira uma confirmação dele (sem pino duplicado). Limites por pessoa: 1 aviso a cada 60 s, 10 por hora e **20 votos por minuto**; conta suspensa não avisa nem vota. O app busca a cada 60 s, **só com o mapa visível ou a navegação ativa**, num raio fixo de 20 km ao redor do aparelho (ou do centro da tela), até 4 quadrados, com ETag por pessoa; sem rede mostra os últimos recebidos como antigos. Navegando **com rota**, a voz avisa os avisos a até 40 m da rota à frente (blitz a 800 e 300 m, acidente 500 m, obstáculo 300 m, buraco 150 m, via alagada 300 m), pela nova categoria **Avisos da comunidade** em Perfil > Avisos na estrada (**ligada por padrão**); aviso vencido por validade não fala. **Atenção**: o aviso não tem sentido da via (na pista oposta pode falar); um aviso desmentido pelos votos com o polling parado (mapa fora da tela) pode tocar até vencer; a validade é um palpite a ajustar com o uso; a cobertura depende de haver usuários; o layout em aparelho ainda não foi conferido. **Requer publicar o servidor ANTES do app**: o workflow `deploy-nearby` (Servidor de rolê por perto) publica o Durable Object `Avisos` (migração `v2`) e só deve rodar com a confirmação do dono; o app sem o servidor novo mostra "Não foi possível enviar o aviso. Tente de novo." ao avisar e a lista fica desatualizada. Roteiro em `docs/TESTES-MANUAIS-AVISOS.md`, arquitetura em `docs/ARQUITETURA.md`, contrato em `docs/ROLE-POR-PERTO.md`, design em `docs/superpowers/specs/2026-12-03-avisos-da-comunidade-design.md`.
- **Navegação em paisagem (arranjo C) e limite estimado**: com o celular deitado a navegação usa uma faixa fina no topo (manobra, distância, via em uma linha, chegada e tempo · km; sem cobrir a pílula do encontro), uma pílula embaixo à esquerda com a velocidade grande e o selo do limite, e Mudo/Voz e Encerrar pequenos embaixo à direita, deixando o mapa livre; o aviso de radar fica acima da pílula. Retrato não mudou. Onde o mapa não traz o limite, o selo mostra um valor estimado pela classe da via (rodovia, avenida, rua...) como "~N", com borda tracejada, e nunca fica vermelho nem alerta; só some quando nem a classe é conhecida. **Atenção**: o valor estimado é aproximado, confira a placa. Roteiro em `docs/TESTES-MANUAIS-NAVEGACAO.md` (seção 8), design em `docs/superpowers/specs/2026-12-03-ajustes-navegacao-paisagem-design.md`.
- **Velocidade dos radares no mapa e no cartão**: o pino do radar de velocidade (e do radar de trecho) com limite conhecido mostra o número numa placa (sem limite, igual a antes; semáforo com câmera, lombada e demais perigos nunca mostram número), e o cartão de aviso destaca "Limite N km/h" (ou "Média de N km/h" em radar de trecho) junto da distância, com "Limite desconhecido" quando o radar de velocidade não tem limite. Voz e regras de alerta não mudaram. Roteiro em `docs/TESTES-MANUAIS-NAVEGACAO.md` (seção 5), design em `docs/superpowers/specs/2026-12-02-velocidade-dos-radares-design.md`.
- **Limite de velocidade da via na navegação**: durante a navegação um selo mostra o limite da via atual, vermelho quando a velocidade passa do limite + 5 km/h, e some onde o limite é desconhecido (ou mostra o estimado pela classe da via, veja a entrada seguinte). Os limites são buscados no Valhalla (`trace_attributes`, em fatias de até 1000 pontos e 100 km, posicionadas pelo comprimento das vias) a cada nova rota, em segundo plano, com o selo aparecendo trecho a trecho, à medida que cada fatia chega; sem internet ou com servidor lento a navegação segue normal, só sem o selo. Sem aviso por voz nesta versão. **Atenção**: o limite vem do OpenStreetMap/Valhalla e pode divergir da placa real. Roteiro em `docs/TESTES-MANUAIS-NAVEGACAO.md` (seção 8), plano em `docs/superpowers/plans/2026-12-02-limite-de-velocidade-da-via.md`.
- **Proxy do Overpass**: perigos (radares, lombadas) e lugares do rolê passam a ser pedidos primeiro a um servidor intermediário (Cloudflare Worker, `workers/overpass-proxy`) que guarda a resposta de cada quadrado de 0,1° (24 h para perigos, 7 dias para lugares, com cópia antiga de até 30 dias se o Overpass cair) e divide com quem está na mesma região; o app cai nos servidores públicos do Overpass se ele falhar (e deixa o proxy de lado por 5 min). Só os índices do quadrado são enviados, nunca a posição exata. Ligado pela variável `OVERPASS_PROXY_URL` do repositório (sem ela, tudo como antes). **Requer publicar o Worker** (veja `docs/OVERPASS-PROXY.md`).
- **Sugestões de lugares do rolê**: a tela do rolê sugere comida, bebida e passeios dentro do alcance do rolê (raio inicial de 25 km ou o alcance, o que for menor, com "Ver mais longe" em passos de 25, 50, 100 km e o alcance), pelo menor orçamento do grupo: abaixo de R$ 120 só `$`, de 120 a 300 `$` e `$$`, a partir de 300 todas. A faixa ($/$$/$$$) é estimada pelo tipo do lugar (sem preço exato; o horário é o texto cru do OpenStreetMap). Lista com filtro por tipo e pinos na aba Mapa enquanto um rolê está aberto (persistem ao trocar da aba Amigos); tocar num pino abre o cartão com "Ir até lá", que abre a rota. Os resultados aparecem aos poucos, ficam em cache no aparelho por 30 dias e, sem internet, mostram o último dado com "Sem conexão" e "Tentar de novo". Dados do OpenStreetMap via Overpass (cobertura incompleta); só o retângulo de 0,1° é enviado, nunca a posição exata. Veja a [spec](docs/superpowers/specs/2026-11-30-sugestoes-de-lugares-do-role-design.md) e o [roteiro de teste](docs/TESTES-MANUAIS-LUGARES.md).
- **Textos e ícones neutros, Pod e rolê só para moto**: os textos seguem o veículo ativo (moto/carro, "Motorista"/"Motociclista"; introdução e permissões neutras), a aba Pod, o Bluetooth e o rolê por perto só existem com moto ativa (trocar para carro desconecta o Pod e desliga o rolê), e a Garagem mostra o ícone do carro.
- **Rota, combustível e manutenção por tipo de veículo**: com carro ativo a rota usa o custo `auto` do Valhalla com perfis Mais rápida, Sem pedágio e Evitar balsa (moto mantém os 4 de hoje; trocar de veículo com a prévia aberta ajusta o perfil e recalcula); o carro ganha manutenção padrão própria (óleo, filtros, pneus, freios, correia dentada, velas, bateria, revisão), consumo padrão ~12 km/L (ou o informado no veículo) até haver abastecimentos, e o cadastro de carro não grava marca/modelo no perfil.
- **Garagem com vários veículos (moto e carro)**: cadastro com escolha do tipo (Moto ou Carro), apelido opcional, marca e modelo de um catálogo (motos e carros comuns no Brasil, com texto livre para o que não estiver na lista), ano e tanque (padrão 13 L moto, 45 L carro). Na Garagem, cartão do veículo ativo no topo: toque para trocar, adicionar, editar ou remover (os registros do veículo removido ficam guardados, escondidos); o Perfil ganha a linha "Veículo ativo" para trocar rápido. O onboarding passa a pedir "seu veículo" e pula o cadastro de quem já tem qualquer veículo na conta.
- **Dados do Pardal para radares, lombadas e pontos de atenção**: o app baixa por estado (Wi-Fi por padrão; com dados móveis pergunta o tamanho antes) os dados públicos do Pardal (DNIT, PRF, ANTT, Inmetro, órgãos estaduais e municipais, base derivada do OpenStreetMap), guarda no aparelho e usa como fonte principal dos avisos: mais radares e lombadas, radar de trecho, limite e sentido da via (em pista dupla avisa só o sentido fiscalizado). Funciona sem internet. Estado não baixado ou com mais de 14 dias continua usando o OpenStreetMap (Overpass). Nova categoria "Pontos de atenção" (curvas, cruzamentos perigosos, escolas, animais, queda de pedras...), desligada por padrão. Perfil > Avisos na estrada > Dados de radares: "Usar dados do Pardal", "Baixar só no Wi-Fi", estados baixados ("SP: atualizado há 2 dias · 3.412 pontos"), "Atualizar agora", "Escolher estados" (baixar ou remover) e atribuição ODbL com links. O app só baixa arquivos públicos de estado inteiro e não envia posição; não republica o banco (`NOTICE-DADOS.md`). Na divisa entre estados só vale o Pardal quando todas as UFs que tocam o quadrado estão baixadas (senão Overpass); dado vencido serve de reserva sem internet; fora do Wi-Fi o download automático apenas espera (só a ação manual pergunta, com a lista de estados); radar de trecho fala a média. Roteiro em `docs/TESTES-MANUAIS-NAVEGACAO.md` (seção 6), design em `docs/superpowers/specs/2026-11-24-integracao-pardal-design.md`.
- **Avisos de radar, lombada e travessia de trem**: durante a navegação e a gravação o Rumo avisa por voz (mesmo Voz/Mudo da navegação), com um cartão compacto (ícone, distância e limite) e ícones no mapa (zoom 13+). Radar: 800 m, 300 m e "Radar adiante"; semáforo com câmera: 400 e 150 m; lombada: 300 e 100 m; faixa sonora: 150 m; travessia de trem: 400 m, uma vez cada por passagem. Em radar com limite no mapa, avisa "acima do limite" quando a velocidade passa dele. Com rota, avisa o que está à frente no traçado até 1,5 km; sem rota, até 600 m e ±35° do rumo. Perfil > Avisos na estrada liga e desliga Radares e semáforos com câmera, Lombadas e Travessias de trem (padrão ligado). Fonte: OpenStreetMap (Overpass), por quadrados de 0,1° com cache de 30 dias, funciona sem internet depois de visitado o trecho (na rota carrega só uns 25 km à frente por vez). **Atenção**: a cobertura do OpenStreetMap no Brasil é incompleta e radares móveis não existem nessa fonte; o aviso é um auxílio. Design em `docs/superpowers/specs/2026-11-24-radares-lombadas-design.md`, roteiro em `docs/TESTES-MANUAIS-NAVEGACAO.md` (seção 5).
- **Rolê por perto, etapa 1 (ver quem procura rolê)**: botão da moto no mapa (só com o servidor configurado e conta logada) abre a folha "Procurando rolê" com ritmo (Tranquilo, Moderado, Animado), distância (Até 50 km, 50 a 150 km, Mais de 150 km), parada (Café ou lanche, Mirante, Só estrada, Sem parada) e raio de 5 a 20 km. Ao procurar, um serviço em primeiro plano com a notificação "Procurando rolê" (botão "Parar") mantém o app publicando a posição, sem pedir localização em segundo plano. Os outros aparecem como motos anônimas (cinza; com anel laranja claro quando combinam com você), giram com o rumo, e ao tocar mostram a distância aproximada e as três escolhas, sem nome nem modelo. Faixa no mapa: "Procurando rolê · N pessoas por perto". Parar de procurar encerra o serviço e as conexões.
- Quadrados de 1° x 1° do raio calculados no app (`cellsInRadius`), com a mesma regra do servidor.
- Roteiro de teste com dois aparelhos em `docs/TESTES-MANUAIS-ROLE-POR-PERTO.md`.
- **Rolê por perto, etapa 2 (encontros, lado do app)**: com a procura ligada, segurar no mapa marca um ponto; o cartão deixa escolher as vagas (2 a 8, contando com você) e "Propor encontro". As propostas dos vizinhos aparecem como pontos com "N de M" (ocupadas de total); tocar mostra ritmo, distância, parada e vagas livres, com "Entrar". A tela do encontro mostra o ponto marcado, as motos dos participantes e, por pessoa, "X km · Y min" (a rota e o tempo vêm do roteador do app, com linha reta a 40 km/h se ele falhar; a posição vai a cada 10 s). Erros do servidor viram texto ("Esse encontro já está cheio", "Espere X min para propor de novo"...). Nada de nome ou identificador de conta aparece.
- **Rolê por perto, etapa 3 (bloquear e denunciar, lado do app)**: no cartão da moto, na tela do encontro (por participante) e no cartão de fim do encontro há "Bloquear" (pede confirmação: "Você não verá mais essa pessoa e ela não verá você") e "Denunciar" (Incômodo, Comportamento, Perfil falso, Outro). O app envia só o id aleatório da sessão (e o motivo), pelo quadrado onde ela vive. A moto some na hora e continua escondida enquanto a busca durar (nada é salvo no aparelho; a lista de bloqueados fica no servidor). "Denúncia enviada" confirma; erros viram avisos curtos (e "indisponível" é tentado de novo uma vez). Se a conta for suspensa por denúncias, a busca desliga com "Recurso indisponível por denúncias. Fale com o dono do Rumo.".
- **Rolê por perto, etapa 4 (virar amigo, lado do app e servidor)**: no cartão "Encontro encerrado", cada participante ("Motociclista N") tem "Quero ser amigo"; vira "Marcado" depois que o servidor confirma. O servidor só revela a identidade quando as duas pessoas marcam (a marca vale 24 h e uma confirmação pendente fica 72 h); então o app envia o convite de amizade uma vez, mostra "Convite de amizade enviado" (ou "Vocês agora são amigos" se a outra pessoa já tinha convidado) e confirma o recebimento. Quem já é amigo ou está bloqueado é ignorado sem aviso. A confirmação chega com a busca ligada.

undefined
- **Rolê por perto: aviso ao propor longe** e **"Ir até o ponto"**: ao marcar um ponto a mais que o seu raio de busca de você, o cartão avisa "Esse ponto fica a X km de você. Só quem estiver a até R km do ponto vê o encontro." (sem bloquear). No cartão do encontro em andamento, o botão "Ir até o ponto" abre a prévia de rota do app até o ponto (durante a navegação o cartão vira a pílula de resumo, então o botão não aparece).

- **Localização compartilhada agora também com o app aberto**: a posição dos amigos autorizados é publicada com o Rumo aberto (GPS do celular), sem precisar do Tripper Pod; com o Pod conectado continua publicando mesmo em segundo plano. Ao sair do app sem o Pod a posição é apagada (sem localização em segundo plano). O primeiro ponto usa também a rede para sair mais rápido.
- **Amigos: reciprocidade e explicação**: a aba Amigos explica quando a localização é publicada e cada amigo mostra "Você compartilha com X" e "X compartilha com você" / "X ainda não compartilha com você".
- **"Visto por último"**: quem recebeu autorização de localização vê "online agora" ou "Visto há N min/h/dias" no cartão do amigo (novo documento `presenca/{uid}`), gravado só com o app na frente e renovado a cada minuto; ao sair da conta o "visto" e a posição são apagados. **Requer publicar as regras** (`firebase deploy --only firestore:rules`); sem isso o app só não mostra o texto.

### Alterado
- **Avisos da comunidade pela rota**: navegando com rota, a busca dos avisos inclui também os quadrados da rota até 30 km à frente (além do raio de 20 km em volta do aparelho), sempre no máximo 4 quadrados por rodada, priorizando o do aparelho e os primeiros da rota; o polling de 60 s continua só com o mapa visível ou a navegação. Sem rota, como antes.
- **Avisos da comunidade com sentido**: ao avisar andando a 10 km/h ou mais, o app envia o rumo do aparelho (campo opcional `rumo`; parado ou devagar, vai sem rumo). Na navegação, um aviso com rumo só é falado (e mostrado no cartão) para quem anda a menos de 90° dele, então a pista oposta de via dupla não ouve; aviso sem rumo fala nos dois sentidos, como antes. App e servidor antigos continuam funcionando.
- **Rolê por perto: invisível durante um encontro**: em vez de continuar dizendo "Procurando" com a lista parada, a faixa e a folha do rolê mostram "Encontro em andamento. Você está invisível no mapa." até o encontro acabar.
- **Navegação mais rápida para começar**: a rota principal aparece primeiro e as alternativas chegam depois, em segundo plano (falha delas não atrapalha); ao tocar em Iniciar a tela já mostra o primeiro progresso com a última posição conhecida; no serviço, cada ponto vai primeiro para a navegação e os avisos e só depois para a gravação; durante a navegação a posição de rede (e a última conhecida) acelera o primeiro fix, mas esses pontos nunca entram na viagem gravada; os pedidos de rota usam leitura de 15 s com 2 tentativas. Tempos medidos por logs de depuração (`RumoMed`); roteiro em `docs/TESTES-MANUAIS-NAVEGACAO.md` (seção 7). Pontos de rede/última posição conhecida com mais de 10 s são descartados pelo serviço (GPS normal nunca é descartado por idade), e confirmar a navegação cancela o pedido de rotas alternativas.
- **Correções da revisão de carro e moto**: a sincronização não apaga mais itens iguais de veículos diferentes (a chave de duplicata inclui o veículo: abastecimento, manutenção e viagem); a primeira moto de um aparelho sem veículos usa o id do veículo migrado, então uma conta antiga restaurada fica com uma só moto com todo o histórico (os veículos do aparelho entram na escolha do dono do histórico antigo e documentos antigos sobem à nuvem já com o veículo); o recálculo de rota na navegação mantém o tipo (moto/carro) e cai em "Mais rápida" se o perfil não existe nele; a Garagem sem veículo mostra só "Adicionar veículo" e o último veículo não pode ser removido ("Mantenha ao menos um veículo"); viagens gravadas sem veículo vão para o primeiro veículo criado depois; editar o tanque do veículo atualiza a autonomia; marca, modelo e ano editados no Perfil valem para o veículo ativo (carro não mexe no perfil); o rolê por perto desliga ao trocar para carro em qualquer aba; o aviso de manutenção cobre todos os veículos (com o nome do veículo quando há mais de um); o nome padrão sem veículo volta a ser "Motociclista"; o ano do cadastro volta a valer de 1950 até o ano seguinte.
- **Telas adaptativas (retrato e paisagem)**: os elementos flutuantes respeitam as áreas seguras (barra de status, recortes, barras de navegação e laterais) e nada mais fica sobre a barra de status. Mapa em retrato: busca "Para onde?" no topo, faixa de atalhos rolável logo abaixo (nunca sobreposta), coluna de botões (postos, trânsito, rolê, localização) à direita abaixo dos atalhos e "Pronto para rodar" como cartão de uma linha (até ~96 dp) com "Gravar viagem". A pilha de botões mede a altura livre (descontando o cartão de baixo) e, quando falta altura, mostra menos botões e um "mais" com mini menu. Mapa em paisagem (largura >= 600 dp): coluna esquerda rolável de 300 dp (360 dp em tablet) com busca, até 3 atalhos, o cartão "Pronto para rodar" compacto e, no TOPO da coluna, os cartões de moto, proposta, encontro, posto e rota (que escondem os atalhos; a coluna volta ao topo ao selecionar algo; a rota usa a rolagem da coluna); o mapa ocupa o resto da largura e toda a altura; botões na borda direita; as abas viram um trilho vertical na borda esquerda. Janelas deitadas mais estreitas que 600 dp (tela dividida) usam o layout de retrato. A navegação enxuta em paisagem usa a mesma largura da coluna, com manobra, velocidade e chegada maiores. Viagens, Garagem, Amigos, Pod, Perfil, login e apresentação respeitam os insets (status, gestos, laterais, recorte, teclado), têm largura máxima centralizada (640 dp; 720 dp em tablet) e rolam em telas baixas; o mapa do detalhe da viagem encolhe deitado. O aviso de versão e o de criar conta (que somem navegando e gravando) ficam embaixo, ao lado da coluna, em paisagem, e acima dos cartões do mapa em retrato; o de versão rola por dentro quando é longo. Cartões com rolagem própria (encontro) não a usam dentro da coluna rolável. Ao girar o celular a tela é recriada: continuam a moto e a proposta tocadas, o ponto marcado, a folha de rolê, o modo de busca aberto e o "seguir"; reiniciam o texto da busca, o diálogo de preços de posto e o encontro minimizado (reabre expandido). Decisões de layout em funções puras testadas (`NavLayout.kt`). Roteiro em `docs/TESTES-MANUAIS-TELAS.md`.
- **Movimento do mapa na navegação estilo Waze**: a câmera e o marcador deixam de pular a cada segundo (GPS a 1 Hz) e passam a se mover a cada quadro (até 60 fps): predição do ponto entre os fixes (no máximo ~1,5 s), suavização sem teleporte, rumo com filtro circular (caminho mais curto nas curvas, histerese de velocidade, rumo ausente nunca vira norte), marcador e câmera sobre o traçado com o rumo da rota quando você está a menos de 25 m dela, zoom que se aproxima parado (~18) e abre a ~90 km/h (~16), e câmera à frente do marcador (terço inferior). Fixes velhos (>5 s, pelo relógio monotônico) ou imprecisos (>50 m, salvo GPS mudo) não vão para o desenho, e a última posição conhecida velha (>10 s) não aparece mais no mapa. Fora da navegação o comportamento é o de antes. Roteiro em `docs/TESTES-MANUAIS-NAVEGACAO.md` (seção 4).
- **Navegação enxuta**: com o GPS ativo a tela mostra só o essencial. Em retrato: banner baixo de manobra no topo (ícone, distância e via) e barra fina embaixo (velocidade, chegada, tempo e distância restantes, Voz/Mudo e Encerrar). Em paisagem: um painel à esquerda com a mesma largura da coluna do mapa (300 dp; 360 dp em tablet) com manobra, via, a manobra seguinte, velocidade grande, chegada, Voz/Mudo e Encerrar, e o mapa ocupando o resto da tela. Busca, faixas, botões de postos/trânsito/rolê, cartões, a barra de abas e os avisos de versão e de conta ficam ocultos e voltam ao encerrar; permanecem o botão Centralizar (quando o mapa é movido), a pílula do encontro (se houver) e o cartão do próximo radar/lombada. Respeita as áreas seguras do sistema. Roteiro em `docs/TESTES-MANUAIS-NAVEGACAO.md`.

### Corrigido
- **Amigo não aparecia no mapa mesmo com o compartilhamento ligado**: a posição só era publicada com o Pod conectado; agora também com o app aberto.
- **Selo do amigo**: com localização ao vivo mas parado aparece "Ao vivo agora"; "Na estrada" só com velocidade acima de 5 km/h.
- **Autorizações órfãs**: desfazer a amizade ou bloquear apaga as autorizações de localização do par (nos dois sentidos), e a publicação só considera amigos atuais. Sair da conta para a publicação e apaga a posição.
- **Localização parada**: com a moto parada a posição é republicada só a cada 4 min (em movimento, o ritmo de antes); pontos de rede com precisão pior que 1 km ou velhos (medidos pelo relógio monotônico) são descartados.
- **Robustez da localização compartilhada**: erro ao observar um amigo ou as permissões era engolido e nunca refeito; agora é registrado e tentado de novo com recuo (até 60 s). GPS sem permissão concedida na hora volta a tentar depois.
- **Rolê por perto: proposta não aparecia no outro aparelho**: os rótulos do ponto da proposta ("N de M") e dos amigos no mapa não tinham fonte definida; o estilo do mapa (OpenFreeMap) não serve a fonte padrão, então o símbolo (ícone e texto) podia nem ser desenhado. Agora essas camadas usam "Noto Sans Bold", como as de combustível.

## [0.7.19]

### Adicionado
- **Camada de trânsito** (botão do semáforo no mapa): imagens de fluxo da TomTom pedidas a um servidor intermediário (Cloudflare Worker em `workers/traffic-proxy`) que esconde a chave, exige o token do app, só atende o Brasil (zoom 8 a 16) e guarda cada imagem por 2 minutos para dividir as requisições entre todos da mesma região. O botão só aparece quando o servidor está configurado (veja `docs/TRANSITO.md`). Começa desligada.
- Workflow `Servidor de trânsito` testa e publica o servidor; sem os segredos ele só testa.

## [0.7.18]

### Corrigido
- **Base de preços da ANP nunca carregava no app instalado ("base ANP: 0 postos")**: o build de release do Android remove o `.gz` dos arquivos embarcados e os descompacta (`anp_fuel_seed.json`), mas o app procurava `anp_fuel_seed.json.gz`, não achava e desistia sem avisar. Agora tenta os dois nomes, aceita arquivo compactado ou não, e mostra "arquivo da base não encontrado no app" no aviso do mapa se faltar.

## [0.7.17]

### Corrigido
- **Base de preços da ANP vazia no aparelho ("base ANP: 0 postos")**: a carga da base rodava em três lugares ao mesmo tempo; uma delas podia apagar a tabela de postos e ser cancelada antes de regravar, e o app considerava a base carregada. Agora a carga é uma de cada vez, valida o arquivo antes de apagar, apaga e grava sem poder ser cancelada no meio, e recarrega sozinha se encontrar a base vazia. A busca de postos espera a carga terminar.
- O aviso do mapa mostra o erro de carga da base, se houver.
- **Mapa limpo**: postos sem preço aparecem só com o pino (sem etiqueta), e os com preço ficam por cima.

## [0.7.16]

### Adicionado
- **Médias por município da ANP**: o ETL lê as planilhas oficiais `mensal-municipios-desde-jan2026.xlsx` (base) e `semanal-municipios-2026.xlsx` (atualização), e vale a coleta mais recente de cada município e combustível (gasolina, aditivada, etanol e diesel S10). Posição dos municípios vinda do IBGE (antes, 10 cidades do ES dividiam o mesmo ponto).
- **Mapa em três níveis**: média do estado (zoom bem aberto), média do município (zoom intermediário) e postos com preço próprio (zoom de rua).
- **Cartão do posto sem preço**: mostra a média do município como referência, deixando claro que não é o preço do posto.
- O CSV `ultimas-4-semanas-gasolina-etanol.csv` passa a ser a fonte das semanas recentes dos postos (com as planilhas semanais como reserva).

## [0.7.15]

### Alterado
- O aviso do mapa agora diz quantos postos da base da ANP estão carregados no aparelho (ex.: "20 postos no mapa (9 com preço da ANP) · base ANP: 8587 postos"), para diagnosticar quando nenhum posto aparece com preço.

## [0.7.14]

### Alterado
- **Novo visual dos postos no mapa**: cada posto aparece com um pino na cor e letra da bandeira (Shell, Ipiranga, BR, Ale ou bomba para as demais) e, ao lado, a etiqueta branca com o preço ("sem preço" quando a ANP não pesquisou o posto).
- **Novo cartão do posto**: gasolina comum em destaque (verde), etanol/aditivada/diesel em linhas e o botão principal "Ver rotas".

## [0.7.13]

### Corrigido
- **Nenhum posto com preço**: a ligação entre o posto do mapa e o da ANP escolhia "as 3 cidades mais próximas", mas a base da ANP usa o centro do estado como posição de quase todas as cidades (10 cidades do ES no mesmo ponto), então a escolha era sorteio. Agora compara com os postos do estado (os 2 estados mais próximos) e usa o CEP para não misturar cidades. Em teste com postos reais da Grande Vitória, 25 de 77 casaram com o preço do próprio posto.

## [0.7.12]

### Corrigido
- **Postos com o mesmo preço (R$ 5,95) por todo o mapa**: versões antigas gravaram postos com id `osm_...` usando a média da cidade como se fosse o preço do posto, e o mapa os misturava com os postos novos. Os postos sem preço da ANP agora usam o id `semp_...`; os `osm_...` antigos são apagados a cada abertura e nunca aparecem. A base local é refeita uma vez (versão 4).

## [0.7.11]

### Corrigido
- **Postos não apareciam no mapa**: o mapa só mostrava postos ligados a um posto da ANP, e a ANP pesquisa só uma parte deles (em Serra/ES, 29 de ~90). Agora **todos os postos achados aparecem**; os que a ANP pesquisou mostram o preço próprio deles, e os demais aparecem sem preço (nunca uma média), com o cartão oferecendo "Informar preços". O aviso do mapa diz quantos postos há e quantos têm preço da ANP.

## [0.7.10]

### Corrigido
- **Postos do mapa recebiam o preço de outro posto**: a regra "só um posto da ANP na rua" dava o mesmo preço a vários postos do mapa na mesma avenida. Removida; agora cada ligação exige um único candidato e, se dois postos do mapa caem no mesmo da ANP, fica o de ligação mais forte.
- **Mais postos com preço**: novo casamento pelo **nome do posto** (ex.: "Posto Coliseu", "Posto Solemar") e por CEP + bandeira, para quando a rua do mapa difere da cadastrada na ANP.
- Ao atualizar, as ligações antigas do mapa são descartadas e refeitas com as regras novas.

## [0.7.9]

### Alterado
- **Base de preços da ANP ampliada**: a base embarcada agora vem da **série histórica de 12 meses** (nov/2025 a out/2026) da ANP, com **8.587 postos** (antes 4.628, só de uma semana), cada um com o preço da coleta mais recente por combustível.
- **Atualização semanal por cima da base**: `sync_anp_fuel.py` baixa as 4 planilhas semanais mais recentes (`revendas_lpc_*.xlsx`) e aplica sobre a série histórica; a coleta mais nova de cada posto vence. O workflow semanal publica o resultado em `anp-data-latest`.
- Postos do mapa já ligados à ANP recebem o preço novo a cada atualização da base (um preço informado pelo usuário vale até a ANP coletar depois).
- Médias de cidade e estado usam só coletas dos últimos 45 dias da base.

### Corrigido
- O CNPJ (coluna 0 do XLSX semanal) era ignorado; agora é o id estável do posto (`anp_<cnpj>`).
- Testes Python do ETL estavam desatualizados e falhavam; reescritos.

## [0.7.4]

### Adicionado e Corrigido
- **Integração direta com o Levantamento Semanal da ANP (`sync_anp_fuel.py`)**: crawler e extrator nativo em Python que acessa diretamente a página oficial de últimas semanas pesquisadas da ANP, processa o relatório semanal de revendas (`revendas_lpc_*.xlsx`) e extrai estritamente **Gasolina Comum**, **Gasolina Aditivada** e **Etanol** de todo o Brasil (405 cidades, 27 estados e 4.628 postos pesquisados), gerando o asset comprimido `anp_fuel_seed.json.gz`.
- **Descoberta por proximidade estrita (`FuelStationFinder`)**: raio máximo rigoroso (`<= 8 km`) e ordenação automática por menor distância geométrica (`Geo.distanceM`), eliminando o bug de postos distantes aparecerem antes dos locais no mapa.
- **Informe manual de preços na bomba (`EditFuelPricesDialog` e `FuelStationCard`)**: motociclistas podem informar ou atualizar em tempo real os preços praticados na bomba para Gasolina Comum, Aditivada e Etanol, com gravação persistente no Room (`updateStationPrices`) e atualização imediata nos cards e marcadores.
- **Busca sob demanda na área visível (`MapScreen` e `FuelMapCoordinator`)**: botão flutuante estilizado Novare "Buscar postos nesta área" permitindo explorar livremente outras regiões do mapa sem depender apenas do deslocamento automático.
- **Sincronização imediata de câmera com GPS no mapa (`HunterMap`)**: câmera posiciona na coordenada real do usuário na abertura em vez de reter coordenadas padrão.

## [0.7.3]

### Corrigido e Aprimorado
- **Busca ultra-rápida de postos de combustível (`FuelStationFinder`)**: integração com o Komoot Photon como provedor primário (`osm_tag=amenity:fuel`), retornando postos em menos de 1 segundo (em substituição ao Overpass que sofria com timeouts de mais de 15 segundos).
- **Persistência garantida e carregamento imediato (0ms)**: postos encontrados são salvos imediatamente no banco Room (`anp_stations`) e, em acessos futuros na mesma região, são carregados instantaneamente da base local sem requisições de rede.
- **Não-cancelamento da busca durante movimento de câmera**: a busca online em background agora executa desacoplada de cancelamento por arrasto de mapa ou updates de GPS (`collectLatest`), garantindo que a requisição finalize e popule o banco mesmo durante a pilotagem.
- **Carga do seed embarcado para bases pré-existentes**: o método `ensureSeedLoaded()` agora confere se a base de cidades está completa (ao menos 40 cidades polo), garantindo que atualizações de versões anteriores recebam todas as médias municipais e postos de referência imediatamente.

## [0.7.2]

### Corrigido e Aprimorado
- **Busca dinâmica de postos reais no mapa (`HunterMap` + `FuelStationFinder`)**: quando o cache local de uma área não possui postos, o app busca postos reais do OpenStreetMap via Overpass, cruza instantaneamente com as médias da ANP em 3 níveis e salva no Room para consultas offline subsequentes.
- **Feedback de busca de postos**: pílula visual Novare indicando "Buscando postos próximos..." enquanto a consulta ao OpenStreetMap é executada.
- **Sincronização da ANP no GitHub**: URL de download corrigida para `arthurbritol/rumo` e script ETL com suporte automático a arquivos `.zip` e `.csv` dos Dados Abertos Gov.br da ANP.
- **Atualização manual de preços no Perfil (`ProfileScreen`)**: nova seção "Preços de Combustíveis (ANP)" com informações de cobertura e botão para disparar a sincronização imediata.
- **Resiliência na sugestão da Garagem (`AddFuelupDialog`)**: fallback de localização (GPS quente, LocationManager, última viagem gravada ou marco zero estadual), garantindo que a sugestão de preço sempre apareça.
- **Seed inicial embarcado ampliado**: base com todas as 27 UFs e cidades polo adicionais (Campinas, Santos, Ribeirão Preto, São José dos Campos, Sorocaba, Uberlândia, Juiz de Fora, Niterói, Londrina, Maringá, Joinville, Caxias do Sul, Feira de Santana, Caruaru, Petrolina, Campina Grande).

## [0.7.0]

### Adicionado
- **Integração com a Série Histórica de Preços de Combustíveis da ANP**: levantamento de preços da Agência Nacional do Petróleo integrado para consulta e apoio ao motociclista em todo o território nacional.
- **Marcadores de postos com badge de preço e ícone Font Awesome `fa_gas_pump` na aba Mapa (`HunterMap`)**: visualização de postos no mapa com carregamento 100% offline via Room v4, sem travamentos e sem requisições de rede contínuas durante a pilotagem.
- **Card detalhado de posto (`FuelStationCard`) em Design System Novare (`HCard`)**: painel de detalhes com tabela comparativa de combustíveis (Gasolina Comum, Aditivada, Etanol e Diesel S10) e termômetro de paridade Etanol x Gasolina (regra dos 70%).
- **Hierarquia de cobertura em 3 níveis**: resolução inteligente de preços: Posto individual pesquisado pela ANP -> Média municipal -> Média estadual (UF), assegurando referências confiáveis mesmo em rodovias ou municípios sem coleta direta.
- **Apoio no registro de abastecimento na Garagem (`AddFuelDialog`)**: chip inteligente sugerindo o preço médio da cidade/estado atual a partir do GPS com preenchimento em 1 toque.
- **Pipeline ETL semanal em Python (`scripts/sync_anp_fuel.py`) e workflow agendado no GitHub Actions**: ingestão e enriquecimento de dados da ANP com cruzamento de coordenadas OSM e IBGE gerando payload compactado (`anp-fuel-latest.json.gz`).
- **Seed inicial embarcado com as 27 UFs e capitais brasileiras**: arquivo comprimido nos assets para operação offline imediata desde o primeiro boot.
- **Migração de banco de dados Room `MIGRATION_3_4`**: adição das tabelas `anp_stations`, `anp_city_stats` e `anp_state_stats`.

## [0.6.0]

### Adicionado
- **Design System Novare**: paleta semântica completa com variantes Midnight Navy (modo escuro profundo em camadas com base azul-marinho `#0B111D`, superfícies `#141C2B`/`#1E2D44` e acentos ciano e âmbar) e Clean Slate (modo claro contrastante e arejado com bordas tonais sutis).
- **Tipografia e Geometria refinadas**: cantos arredondados contínuos com `SquircleIcon`, `HCard` e elevações sutis via micro-bordas tonais.
- **Biblioteca de Ícones Nativos Font Awesome 6**: coleção vetorial em `app/src/main/res/drawable/fa_*.xml` com mais de 40 glifos de alta legibilidade para navegação, telemetria, controles e ações (Solid, Regular e Brand).
- **Componentes Base Unificados (`app.hunter.app.ui.Components`)**:
  - `HCard`: container com cantos arredondados de 22dp, preenchimento de superfície e micro-borda tonal suave.
  - `SquircleIcon`: container quadrado arredondado para ícones Font Awesome ou Material com fundo colorido.
  - `HeroMetricCard`: cartão hero para grandes instrumentos (hodômetro, resumo do rolê, autonomia) com alinhamento refinado de ações.
  - `RumoSearchField`: campo de busca estilizado de 48dp com cantos de 14dp, área de toque acessível e ícone Font Awesome integrado.
  - `RumoPrimaryButton`: botão de ação primária com altura de 54dp, cantos de 16dp e gradiente Novare (`#FF7A1A` -> `#EA580C`).
  - `RumoSecondaryButton`: botão de ação secundária com outline, cantos de 16dp e suporte a estado desabilitado.
  - `StatusPill`: pílula compacta de status/tendência com fundo colorido e tipografia destacada.
  - `RumoBadge`: badge compacto com cantos arredondados e cor configurável.

### Alterado
- **Navegação e Interface Global**: substituição de Material Icons padrão por glifos vetoriais Font Awesome 6 (`fa_*.xml`) em todas as telas (`MapScreen`, `TripsScreen`, `GarageScreen`, `FriendsScreen`, `RoleScreens`, `ProfileScreen`, `OnboardingScreen`, `OfflineMapsScreen`).
- **Aba Mapa e HUD**: controles flutuantes com `SquircleIcon` (camadas, busca, centralização, bússola), HUD de navegação e badges de telemetria refinados.
- **Garagem e Manutenção**: cartões de status e métricas de moto reestilizados com `HCard`, badges de alerta tonalizados e formulários modernizados.
- **Histórico e Detalhes de Viagem**: cards de viagem modernizados em `TripsScreen` com `LazyColumn` ponderado, layout compacto e estatísticas organizadas com `HeroMetricCard`.
- **Social e Amigos**: cards de amigos e rolês em grupo com avatares em squircle, chips de status ("Na estrada"), sino de notificações interativo com rolagem contextual e botões de ação consistentes.
- **Onboarding e Telas de Apoio**: apresentação inicial com ilustrações harmonizadas, tipografia equilibrada e transições elegantes.

## [0.5.2]

### Adicionado
- **Localização compartilhada com amigos**: acompanhe amigos em tempo real durante passeios e viagens com a moto conectada via Bluetooth (Tripper Pod).
- **Controle seletivo amigo por amigo**: ative ou desative o compartilhamento individualmente para cada amigo através de um interruptor dedicado na aba Amigos.
- **Transmissão atrelada à moto**: a localização só é transmitida para a nuvem quando a moto estiver conectada (`PodPhase.CONNECTED`) e houver ao menos um amigo autorizado. Ao desligar a moto ou desconectar o Pod, a localização é apagada do Firestore imediatamente.
- **Status "Na estrada" na aba Amigos**: amigos autorizados que estiverem pilotando mostram o badge destacado "Na estrada" e o botão "Ver no mapa".
- **Marcadores de moto no mapa principal**: motos de amigos autorizados são desenhadas no `HunterMap` com ícone orientado pelo rumo (`bearing`), nome do amigo e tempo decorrido desde a última leitura (ex: "agora", "há 1 min").
- **Centralização suave de câmera**: tocar em "Ver no mapa" na aba Amigos alterna para a aba Mapa e centraliza a visualização na coordenada exata da moto do parceiro.
- **Regras de segurança no Firestore**: novas coleções `permissoesLocalizacao` e `localizacoes` protegidas por regras estritas — somente amigos mútuos com permissão explícita ativa conseguem ler coordenadas.
- **Limpeza completa ao apagar a conta**: ao excluir a conta, todos os registros de localização e permissões de localização (enviadas e recebidas) são limpos da nuvem.

### Alterado
- Regras de segurança do Firestore atualizadas com as novas coleções de localização: é necessário republicá-las com `firebase deploy --only firestore:rules`. Veja [docs/FIREBASE.md](docs/FIREBASE.md).

## [0.5.0]

### Adicionado
- Aba **Amigos** (precisa de conta): busca por nome (a partir de 3 letras, até 20 resultados), convites (enviar, aceitar, recusar, cancelar), desfazer amizade e bloquear. Cada amigo mostra a moto e os km rodados na semana (de segunda a domingo). Limite de 50 amigos.
- "Aparecer na busca": pergunta única na primeira vez que você abre a aba e interruptor no Perfil. Desligado, ninguém te acha pelo nome (amigos continuam te vendo).
- **Rolê em grupo**: crie um rolê com até 9 amigos; cada um informa o próprio orçamento e o app calcula a média, o alcance sugerido (km) pelo custo por km de cada um e avisa quem não tem dados de consumo. Quem aceitou pode sair; o criador remove participantes ou encerra. Rolês expiram em 7 dias (política de TTL no Firestore).
- Marcador na aba Amigos com convites e rolês pendentes. Sem internet a aba mostra um aviso e o botão "Tentar de novo".
- Apagar a conta também apaga o que é social (perfil público, atividade, convites, amizades, bloqueios e participação em rolês), com retomada se for interrompido.
- Pacote `app.hunter.social` no `sync-core` (motor, semana, planejador de rolê, chave de busca) e adaptador `FirestoreSocialStore` no app. Novas regras do Firestore, com testes de emulador por caminho.

### Alterado
- Sem conta (ou sem `google-services.json`) a aba Amigos só mostra o convite para entrar; nada social roda.
- Regras do Firestore ampliadas: é preciso republicá-las (`firebase deploy --only firestore:rules`) e ativar o TTL de `roles.expiraEm`. Veja [docs/FIREBASE.md](docs/FIREBASE.md).

## [0.4.0]

### Adicionado
- Aviso de atualização mais esperto: o app procura versão nova toda vez que volta para a frente (no máximo a cada 15 minutos) e o Perfil ganhou "Buscar atualização", com a versão instalada e o resultado da busca.
- Conta opcional (Firebase): entrar com Google ou e-mail e senha (com confirmação de e-mail e "esqueci a senha"). O app continua funcionando sem conta.
- Sincronização com a conta: perfil, moto, hodômetro, abastecimentos, manutenção, locais favoritos, resumo das viagens e a preferência de voz. Funciona sem internet (edita offline e sincroniza ao reconectar); a edição mais recente vence e nada é duplicado.
- Quem usava sem conta e cria uma conta mantém os dados (mesclados, sem duplicar). Reinstalar e entrar recupera tudo, exceto o trajeto completo das viagens, que fica só no aparelho (a viagem volta no histórico, sem mapa).
- Apresentação na primeira abertura (4 telas, com "Pular"), login, permissões uma a uma (sem localização em segundo plano) e cadastro da moto, completo ou curto. "Rever apresentação" fica no perfil.
- Perfil (ícone no topo da Garagem): sair da conta (bloqueado enquanto houver algo sem enviar), apagar meus dados e minha conta (digitar APAGAR, com retomada se for interrompido) e avisos para visitante e e-mail não confirmado.
- Módulo `sync-core` (JVM puro) com o motor de sincronização, a mesclagem e o fluxo de apresentação, mais regras do Firestore com testes de emulador.

### Alterado
- Banco do app na versão 3 (migração automática, sem perder dados): id global, data de alteração e marca de pendente nos registros.
- Quem já usava o app não vê a apresentação nem login forçado: entra direto no mapa e recebe um aviso discreto para criar conta.
- Ao voltar a internet o app sincroniza sozinho.
- Sem `google-services.json` no build o login fica desabilitado e o app funciona como antes.

## [0.3.0]

### Adicionado
- Atualização pelo próprio app: avisa quando há release nova no GitHub, mostra as alterações e baixa/instala o APK.
- Nome **Rumo**, ícone adaptativo (com versão monocromática) e identidade visual.
- Busca de destino com favoritos e recentes instantâneos, distância até cada resultado e atalhos.
- Aviso de falta de internet e novo cálculo automático da rota quando a conexão volta.
- Posição por Wi-Fi/antenas e última posição conhecida no mapa (funciona em ambiente fechado).
- Botão do Android volta ao mapa a partir das outras abas; barra de abas some durante a navegação.

### Alterado
- Mapa fica sempre montado (trocar de aba não recarrega tiles); estilo claro mais leve.
- Rede: tempos limite separados, 3 tentativas com pausa crescente, conexão reaproveitada e cache da busca.
- APK de release no lugar do de debug (bem mais fluido).

## [0.2.0]

### Adicionado
- Mapa MapLibre com rotas para moto (Valhalla), navegação curva a curva com voz e recálculo.
- Planejador de paradas por autonomia, mapas offline e lembretes de manutenção.
- Histórico de viagens com traçado colorido por velocidade, garagem (combustível, manutenção, hodômetro).

## [0.1.0]

### Adicionado
- Protocolo do Tripper Pod (`pod-protocol`), conexão BLE, gravação de viagens em segundo plano.
