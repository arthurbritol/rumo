# Velocidade dos radares — plano

> Executores: subagent-driven-development. Commits locais, sem push. Spec: `docs/superpowers/specs/2026-12-02-velocidade-dos-radares-design.md` (autoridade).
**Build:** `export JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"`; `./gradlew.bat` em background; nunca `gradlew --stop`; se classes.jar travar, repita.

## Global Constraints
Sem push/release/workflows; textos em português; testes existentes passam; não mudar regras/voz de alerta; `navigation` sem android.*.

## Review Focus
- Radar sem limite, lombada e outros perigos: nada de número no pino nem "limite desconhecido" fora de radar de velocidade.
- Câmera de semáforo (RED_LIGHT) não mostra limite.
- Pino legível em claro/escuro e sem poluir; ícones gerados em cache não explodem em quantidade (limites distintos são poucos).

### Task 1: Pino com velocidade
Onde os perigos aparecem no mapa: `navigation/.../perigos/PerigosNoMapa.kt`, `app/.../ui/HunterMap.kt`, e geração de ícones/bitmaps (veja como `lugarBitmap`/ícones dos perigos são registrados). Crie função pura `rotuloVelocidadeDoRadar(perigo): String?` (ex.: "60"; nulo se não é radar de velocidade ou sem limite) e use-a para mostrar o limite no pino (propriedade da feature + camada de símbolo/texto ou ícone composto, o que combinar com a estrutura atual; cache de bitmaps por limite). Testes da função pura e do filtro. Commit.

### Task 2: Cartão mais claro
`app/.../ui/MapScreen.kt` `PerigoCard` (~l.1398) e, se houver, textos em `AvisadorDePerigos`/`rotuloPerigo`: extraia função pura `textoLimiteDoRadar(perigo/alerta): String?` ("Limite 60 km/h", "Média de 60 km/h" para trecho, "Limite desconhecido" para radar de velocidade sem limite, nulo para os demais) e use no cartão com destaque (tamanho maior/negrito) junto da distância. Testes da função pura. Commit.

### Task 3: Docs
`docs/ARQUITETURA.md`, `docs/TESTES-MANUAIS-NAVEGACAO.md` (ou o roteiro de perigos existente), `CHANGELOG.md` (não mexer na linha `undefined`); rodar `./gradlew.bat test` completo; commit.
