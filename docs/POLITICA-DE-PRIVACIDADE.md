# Política de privacidade do Rumo

> **Rascunho.** Hoje o projeto só tem a seção abaixo (bonecos por perto). As demais seções (conta e sincronização, localização,
> Rolê por perto, avisos da comunidade, dados guardados, contato e direitos do titular) ainda não foram escritas. O texto
> precisa ser validado pelo dono antes de ser publicado, e os pontos técnicos se baseiam em
> [ARQUITETURA.md](ARQUITETURA.md) (seção "Bonecos por perto") e [ROLE-POR-PERTO.md](ROLE-POR-PERTO.md).

## Bonecos por perto

Com o Rumo aberto no mapa, outras pessoas por perto (até 5 km) podem ver um boneco anônimo seu: tipo de veículo, uma posição aproximada, deslocada de 50 a 100 metros e a mesma durante o dia, e o sentido em que você anda. Não mostramos nome, foto, modelo nem identificador de conta, e quem está parado há cerca de 5 minutos deixa de aparecer.

Você pode ficar invisível a qualquer momento pelo botão no mapa; invisível, você ainda vê os outros, mas não aparece.

O servidor usa a posição exata só para decidir quem aparece para quem, mantendo-a apenas na memória e no estado temporário da conexão, e não a grava em banco; se você denunciar alguém, a posição aproximada de quem foi denunciado fica guardada com a denúncia. Você pode bloquear e denunciar qualquer boneco.

O deslocamento é o mesmo durante todo o dia: quem souber onde você está de verdade num momento (por exemplo, num encontro ou vendo você) pode deduzi-lo e, até o fim do dia, saber a sua posição exata a partir do boneco.
