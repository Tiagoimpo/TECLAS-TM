# PEDIDOS — TECLAS-TM

## 001 — Interface workstation: teclado e mixer de 8 canais
- Data: 26/12/2026
- Resumo: reorganizar a tela para exibir o teclado acima e o mixer abaixo; apresentar CH1–CH8 e MASTER sem cortes, com visor compacto, controle de volume circular, percentual e botão ON/MUTE na base; aplicar visual workstation grafite com anel LED verde nos controles ativos; manter atalhos compactos para segundo teclado, arranjador e oitava; preservar áudio nativo e roteamento MIDI/CC.
- Concluído nesta etapa: atalho persistente para segundo teclado (duas faixas de teclas lado a lado) e transposição de oitava -2 a +2 aplicada ao teclado virtual do módulo, sem alterar a entrada MIDI externa.
- Pendências: implementar o arranjador com controles reais de sequência/ritmo; validar compilação Android e conferir a disposição em tela física.
- Status: Em andamento — teclado duplo e oitava implementados; arranjador e validação de build pendentes.


## 002 — Arranjador musical completo
- Data: 26/12/2026
- Resumo: transformar a área/aba de arranjo em um arranjador funcional, com bateria e baixo automáticos sincronizados; seleção de ritmos/estilos; BPM e compasso; play/stop; introdução, viradas, variações e finalização; volumes independentes; acompanhamento harmônico guiado pelas notas/acordes tocados no teclado; persistência das configurações; integração com o motor de áudio e roteamento por PART sem interferir no teclado ao vivo nem no MIDI externo.
- Requisitos técnicos: sequenciador com relógio estável; eventos de nota direcionados a PARTs específicos; bateria e baixo com timbres SF2 selecionáveis; padrões editáveis/expansíveis; transições musicais sincronizadas ao compasso; preservar estéreo, velocity, sustain, pitch bend, mixer, biblioteca SF2 e todas as funções existentes.
- Concluído nesta etapa: aba ARRANJADOR dedicada; motor inicial de sequência em 16 passos; sete estilos (Pop, Rock, Forró, Sertanejo, Gospel, Samba e Reggae); BPM ajustável de 40 a 240; play/stop, introdução, virada, variação A/B e ending; seleção das PARTs de bateria e baixo; volumes separados; carregamento de SF2 por PART; roteamento de notas por PART e isolamento das PARTs de acompanhamento das notas ao vivo.
- Melhorias desta rodada: relógio do arranjador movido da thread principal para uma HandlerThread com prioridade de áudio; padrões de bateria com acentos, chimbal fechado/aberto, ghost notes, percussões e viradas específicas por estilo; encerramento seguro da thread ao destruir a Activity. Nesta atualização: reconhecimento ampliado para acordes com 6ª, 7ª, 9ª, add9, m7b5, diminuto com 7ª e dominante suspenso; identificação de inversões com baixo indicado no rótulo; linha de baixo com condução por proximidade de notas entre mudanças de acorde e variações de frase por estilo; classificação de acordes menores separada corretamente de maj7/maj9; baixo respeita a inversão na fundamental e calcula terça/quinta a partir da raiz harmônica. Introduções e finais específicos para os sete estilos, com entrada gradual de bateria/baixo e chamada de encerramento; a introdução respeita a variação A/B selecionada.
- Validação: build Android aprovado na execução #254 para o commit 7fb80ea; execuções #252 e #253 também concluídas com sucesso.
- Pendências: validar esta nova implementação de introduções/finais com build; auditar comportamento do relógio sob carga e transições; criar edição/programação de padrões e seleção de compasso; testar reprodução real com SoundFonts no aparelho.
- Status: Em andamento — build #254 aprovado; novas introduções/finais aguardando compilação; teste físico de áudio ainda pendente.

## Atualização — 27/12/2026 — bateria/baixo/arranjador
- Diagnóstico: a execução #255 não iniciou a compilação Kotlin/C++; falhou na etapa de download do TinySoundFont porque a URL upstream usava a branch inexistente `master`.
- Correção aplicada: workflow atualizado para baixar `tsf.h` da branch `main`; execução #256 e builds posteriores disparados para validação.
- Implementado nesta rodada: seleção de compasso 3/4 ou 4/4 na tela do arranjador, persistência da escolha e ajuste do comprimento do compasso para 12 ou 16 passos, mantendo a grade de padrões de 16 passos proporcionalmente mapeada.
- Validação pendente: builds #256–#259 em execução/fila; não marcar como concluído até confirmar build verde.
- Próximas tarefas: editor visual dos passos de bateria com gravação/persistência de padrões; auditoria do relógio e das transições; teste físico de bateria/baixo com SF2.

- Atualização — 27/12/2026: builds #259 e #260 concluídos com sucesso após a correção do callback de compasso; build #258 falhou por ter sido iniciado entre commits de integração e apontou ausência temporária de `onMeterChange`. A compilação final da sequência anterior (#260) está verde.
- Implementação nova: editor visual de bateria com pistas independentes de bumbo, caixa e chimbal; passos selecionáveis; padrão inicial derivado do estilo escolhido; 12 passos em compasso 3/4 e 16 passos em 4/4; restauração do groove original do estilo; máscaras de passos persistidas em SharedPreferences e enviadas ao AutoArranger. O editor substitui apenas as três pistas editáveis, preservando pratos abertos e percussões específicas de cada estilo.
- Validação pendente desta implementação: builds #261–#265 em andamento; não declarar concluído até build verde.
- Próxima etapa após validação: auditar relógio/transições sob mudança de BPM/compasso e ampliar o editor para padrões/variações A/B sem alterar a bateria ao vivo nem MIDI externo.


- Atualização — 27/12/2026: auditoria inicial do relógio identificou risco de rajada de passos quando a thread de áudio atrasasse mais que um intervalo (o agendamento tentava executar imediatamente todos os passos atrasados). Correção aplicada em `AutoArranger.kt`: após atraso acima de um passo, o próximo prazo é reancorado no tempo monotônico atual + duração do passo, evitando catch-up em rajada e mantendo bateria/baixo juntos. Commit: `9429a5f`.
- Validação desta correção: aguardando GitHub Actions. Próximo ponto da auditoria: validar transições de INTRO/FILL/ENDING e mudança de BPM/compasso durante reprodução; em seguida ampliar edição para variações A/B.

## 003 — Refatoração da tela principal e mixer
- Data: 26/12/2026
- Resumo: consolidar navegação, temas e status MIDI em uma única faixa superior; destacar PANIC com divisor; manter ações do lado direito; corrigir distribuição vertical para teclado e mixer sem cortar knobs; diferenciar canais ativos, MUTE e SEM TIMBRE; trocar símbolos musicais genéricos por pictogramas de categoria; integrar o marcador de nível MASTER ao anel.
- Implementado na branch `feat/mixer-workstation-layout`: barra superior única com MÓDULOS, PALCO, ARRANJO, TIMBRES, MIDI, FADERS, 2º TECLADO, VS (atalho para SPLIT), PANIC destacado, seletor de TEMAS, status MIDI compacto e AJUSTES; removidas as barras duplicadas internas; redistribuída a altura entre teclado e canais; canais sem timbre ou em MUTE ficam atenuados e exibem estado textual; ícones vetoriais próprios para piano, guitarra, órgão, pad e cordas; MASTER substituído por controle circular com arco e marcador integrado.
- Limitações identificadas nesta versão: CIFRAS e PAUSA aparecem desabilitados porque ainda não existem telas/ações correspondentes no código atual. O indicador MASTER acompanha o nível de volume configurado; ainda não é um medidor de pico de áudio vindo do motor nativo.
- Preservação: nenhuma alteração no motor Oboe/TinySoundFont, no processamento de notas, nem no roteamento MIDI/CC.
- Validação: build #264 verde antes da refatoração; compilação da nova versão aguardando GitHub Actions. Teste visual em aparelho ainda pendente.
- Status: Em andamento — implementação enviada; aguardando build verde e validação visual.

## 004 — Motor de áudio nativo, arranjador real, banco GM, MIDI e UI workstation completa
- Data: 27/12/2026
- Repositório/branch de destino: `Tiagoimpo/TECLAS-TM` — `feat/engine-v2-clean`.
- Regra obrigatória de implementação: código de produção real e executável. Proibido entregar stub, mock, placeholder, TODO, função vazia, simulação ou declarar concluído sem compilação e evidência. Preservar funcionalidades existentes e corrigir as causas reais, sem esconder erros de compilação/linkedição.

### 004.1 — Motor de áudio e build nativo (engine_v2 + FluidLiteBridge + Oboe)
- [ ] Corrigir `app/src/main/cpp/CMakeLists.txt`, headers e fontes para compilar e ligar `fluidlite_bridge.cpp`, `fluidlite_jni.cpp` e o alvo nativo `teclastm` sem erros, símbolos indefinidos ou bibliotecas ausentes.
- [ ] Resolver o include e a geração/instalação reais de `fluidlite/version.h` a partir da versão do FluidLite; não fabricar header de versão com conteúdo placeholder no CMake.
- [ ] Configurar Oboe com tentativa LowLatency/Exclusive e fallback seguro para Shared quando o dispositivo não suportar o modo solicitado.
- [ ] Definir buffer e estratégia de recuperação estáveis para diferentes dispositivos Android.
- [ ] Garantir callback de áudio sem alocação dinâmica, mutex/locks, I/O ou operações bloqueantes.
- [ ] Implementar limiter/anti-clipping no barramento MASTER.
- [ ] Garantir Note Off/All Notes Off limpo em PANIC, pausa, interrupção do áudio e desconexão USB/MIDI.

### 004.2 — Arranjador inteligente ligado ao motor
- [ ] Ligar o ARRANJADOR INTELIGENTE a um scheduler real no motor de áudio, com eventos sincronizados e roteamento independente para bateria, baixo e harmonia/levada.
- [ ] Detectar acordes em tempo real a partir das notas ativas do teclado virtual e da entrada MIDI, incluindo Novation Launchkey MK4.
- [ ] Implementar BASS LOCK ON de verdade: condução de baixo coerente com a fundamental/inversão detectada e sem saltos desnecessários.
- [ ] Implementar transições musicais reais de INTRO, VERSE, CHORUS, BRIDGE, FILL, FILL IN, BREAK e ENDING.
- [ ] Fazer - COMP/+ COMP e DENSIDADE alterarem de fato a complexidade/atividade do acompanhamento, sem apenas trocar rótulos ou estado visual.
- [ ] Manter relógio, BPM, compasso e mudanças de seção estáveis, sem rajadas de eventos, notas presas ou bloqueio da thread de áudio.

### 004.3 — Kit base de fábrica
- [ ] Adicionar ao repositório um SoundFont General MIDI compacto, válido e redistribuível em `app/src/main/assets/soundfonts/`; registrar origem, licença e tamanho real.
- [ ] Verificar o tamanho do SF2 e do APK/artefato de release para evitar crescimento excessivo.
- [ ] Implementar cópia/extração atómica do SF2 para a pasta interna de timbres na primeira abertura, sem sobrescrever banco já existente do usuário.
- [ ] Carregar automaticamente o banco de fábrica no arranque e oferecer fallback interno funcional se a extração ou leitura falhar.
- [ ] Validar assinatura/estrutura SF2 e reportar erro compreensível quando o arquivo estiver corrompido.

### 004.4 — MIDI completo e estado único
- [ ] Implementar e validar Note On/Off com velocity, CC64 Sustain, Pitch Bend, CC1 Modulation, CC7 Volume, CC10 Pan, CC11 Expression, Program Change e All Notes Off CC120/CC123.
- [ ] Garantir limpeza de notas e sustain em PANIC, desconexão, troca de dispositivo, pausa e encerramento.
- [ ] Centralizar o estado do mixer, canais, segundo teclado e arranjador em estado persistente único, resistente a rotação, recomposição e abertura/fecho de modais.
- [ ] Evitar divergência entre UI, estado Kotlin e estado do motor nativo; alterações devem refletir-se nos três lados sem duplicação de eventos.

### 004.5 — Interface real nas telas solicitadas
- [ ] Tela principal limpa, com teclado + CH1–CH8 + MASTER; colocar botão Home na coluna MASTER, próximo do acesso ao segundo teclado.
- [ ] Mover funções e abas para o menu Home, sem remover recursos existentes.
- [ ] Modal PALCO OLED com anel central funcional que abre a biblioteca, knobs iluminados reais de Volume e Pan e ações acessíveis sem cortes.
- [ ] Corrigir segundo teclado: remover rótulos duplicados em VOL/REL e impedir cortes em Importar, Temas e rodapé.
- [ ] Biblioteca de Timbres em lista única real, agregando arquivos SF2, WAV e timbres internos de todas as pastas suportadas.
- [ ] Um toque deve pré-ouvir e ativar imediatamente o timbre no slot selecionado; dois toques ou ação Fechar devem confirmar e retornar, sem perder a seleção.
- [ ] Preservar navegação, acessibilidade, estado dos canais e funcionamento em retrato/paisagem.

### 004.6 — Prova de execução e entrega
- [ ] Fazer commit e push na branch `feat/engine-v2-clean`.
- [ ] Disparar especificamente o workflow `.github/workflows/android-build.yml`.
- [ ] Confirmar no GitHub Actions o `run_id`, o commit SHA, os jobs/etapas concluídos e estado final `success`.
- [ ] Confirmar que o APK foi produzido e publicado como artefato; registrar nome, tamanho e SHA-256.
- [ ] Registrar resumo exato dos arquivos alterados e resultados da compilação CMake/NDK, Kotlin e Gradle.
- [ ] Não marcar testes físicos de áudio, MIDI, arranjador, importação ou interface como concluídos sem teste real no Android e evidência correspondente.

- Status: **Registrado — implementação e validação ainda pendentes.** Este pedido exige alterações funcionais reais no código do repositório e build Android verde; a simples presença de arquivos, rótulos, controles visuais ou código que não seja chamado pelo fluxo real não satisfaz os requisitos.


## 005 — Safe area e botões da Biblioteca de Timbres
- Data: 27/12/2026
- Resumo: corrigir o cabeçalho e a área de toque da Biblioteca de Timbres para respeitar os insets reais de status bar e display cutout em retrato/paisagem; impedir que botões invadam a faixa de notificações/Wi-Fi ou sejam cortados nas bordas; manter ARQUIVO, PASTA e FECHAR visíveis, nomeados e com área de toque confortável.
- Preservação obrigatória: manter a lista unificada de timbres, prévia/ativação com um toque, confirmação/retorno com dois toques ou Fechar, além da coluna MASTER com Home e 2º sem alterações.
- Implementado: container da Biblioteca passou a aplicar safeDrawing no topo e laterais, statusBars/displayCutout/navigation insets e margem superior adicional; cabeçalho reorganizado em duas linhas sem rolagem horizontal, com ARQUIVO, PASTA e FECHAR em áreas de toque mínimas de 48 dp.
- Arquivos alterados: `app/src/main/java/com/tiagomaia/teclastm/SoundFontLibrarySheet.kt`.
- Validação: aguardando compilação Android via GitHub Actions; validação visual em aparelho em retrato/paisagem ainda pendente.
- Status: **Implementado no código — aguardando build verde e teste visual físico.**


## 006 — Importação SAF de pasta/arquivo com progresso na Biblioteca
- Data: 27/12/2026
- Resumo: corrigir ARQUIVO e PASTA para persistir permissões SAF, importar SF2/WAV, varrer subpastas recursivamente, indexar os arquivos na lista unificada e exibir progresso/resultado imediato, com erros claros e Logcat.
- Implementado no código:
  - PASTA abre `OpenDocumentTree`, persiste `FLAG_GRANT_READ_URI_PERMISSION` com `takePersistableUriPermission` e percorre recursivamente `DocumentFile.fromTreeUri(...).listFiles()`.
  - ARQUIVO usa `OpenDocument` e também persiste a permissão antes da leitura.
  - SF2 e WAV válidos são copiados para armazenamento privado do app e registrados na lista unificada; o índice valida RIFF/SF2 e RIFF/WAVE.
  - Varredura ocorre em `Dispatchers.IO`; estado observável apresenta indicador, contador de arquivos e resultado; atualização da lista é disparada imediatamente no Compose.
  - Falhas de permissão/leitura/importação são registradas com `Log.e` e exibidas na Biblioteca.
  - Dependência AndroidX DocumentFile adicionada.
- Limitação funcional explicitada na UI: arquivos WAV são importados e indexados, mas o motor atual não possui reprodução WAV; carregamento/ativação de timbre continua disponível para SF2. Não declarar WAV como reproduzível até integrar um sampler WAV real.
- Arquivos alterados: `MainActivity.kt`, `SoundFontLibrary.kt`, `SoundFontLibrarySheet.kt`, `app/build.gradle.kts`.
- Validação: aguardando GitHub Actions; teste físico com pasta SAF contendo arquivos em subpastas e importação individual ainda pendentes.
- Status: **Implementado no código — aguardando build verde e teste físico.**


### Validação adicional do Pedido 006 — 27/12/2026
- A execução #324 falhou na compilação Kotlin por imports ausentes em `SoundFontLibrarySheet.kt`: `safeDrawing` e `heightIn` não resolvidos.
- Correção aplicada: adicionados os imports de `androidx.compose.foundation.layout.safeDrawing` e `heightIn`.
- Commit da correção: `1b4938a2cdc939135235afe9a1ff8ceb89ec9203`.
- Status: aguardando nova execução do GitHub Actions para confirmar compilação; teste físico Android continua pendente.

- Atualização da validação — 27/12/2026: execução #325 (`run_id` 52141237195), commit `1b4938a2cdc939135235afe9a1ff8ceb89ec9203`: etapa **Build Debug APK** concluída com sucesso; preparação do APK e upload do artefato também concluídos. Artefato `teclas-tm-debug-apk`, 14.839.403 bytes (aprox. 14,8 MB), SHA-256 `5125d1314cd334eb7a8933a758e0486c88bfc21176483418e40f6b1b635bce8f`. Na última conferência, a etapa de publicação na release `v1.2.0` ainda estava em andamento; por isso o workflow completo ainda não foi declarado finalizado. Teste físico Android permanece pendente.


- Atualização final da validação — 27/12/2026: execução #327 (`run_id` 52141522354), commit `744aa8bb3b218220a68d1e1bf68f3e4443e2ad14` na branch `feat/engine-v2-clean`: workflow completo concluído com `success`. Job `build` e todas as etapas concluídos, incluindo **Build Debug APK**, preparação do APK, upload do artefato e publicação na release `v1.2.0`. Artefato `teclas-tm-debug-apk`, 14.839.403 bytes (14,2 MiB / aproximadamente 14,8 MB), SHA-256 `838a829a86c72d5dbfb9f11cbf555a65802379eb40c6bbcc988a25903cc765cd`. Esta execução valida a compilação e publicação do APK para o estado atual do Pedido 006; não comprova o teste físico de importação SAF em aparelho. **Próxima ação:** testar no Android a importação de uma pasta SAF com subpastas e de um arquivo individual, confirmar permissões persistentes, indexação SF2/WAV, progresso e mensagens de erro. WAV permanece apenas importado/indexado, sem reprodução no motor atual.


## 007 — Renomear o aplicativo para Piano Sf2 TM
- Data: 27/12/2026
- Resumo: substituir a identidade visível e os identificadores de distribuição do app TECLAS-TM por Piano Sf2 TM, sem alterar o applicationId/namespace Android para preservar a possibilidade de atualização sobre a instalação existente.
- Alterações: nome exibido no Android; nome do projeto Gradle; versão Android elevada para 1.2.1 (versionCode 95); nome do workflow; nome do APK e do artefato; título/tag da próxima release; metadados de atualização em version.json; nome do arquivo baixado pelo atualizador e tags de Logcat.
- Preservação: package/namespace/applicationId `com.tiagomaia.teclastm` mantidos deliberadamente para não transformar a atualização em um aplicativo separado nem perder a compatibilidade de instalação/dados.
- Limites: nome do repositório GitHub permanece `TECLAS-TM`; não foi alterado automaticamente para evitar quebrar URLs e integrações. A interface, ícone e imagens de marca não foram redesenhados nesta alteração de identificação textual.
- Validação: aguardando GitHub Actions para confirmar compilação e publicação do APK com o novo nome. Teste de atualização sobre a versão instalada e inspeção visual no Android ainda pendentes.
- Status: **Alterações enviadas — aguardando build verde e teste de atualização no aparelho.**


### Correção da publicação do Pedido 007 — 27/12/2026
- Diagnóstico da execução #334 (run_id 52142672446): compilação Kotlin/NDK/Gradle e geração do APK concluídas com sucesso. A falha ocorreu depois, porque o workflow copiava o APK para `dist/Piano-Sf2-TM-debug.apk`, mas as etapas de upload e release ainda apontavam para o nome antigo `dist/TECLAS-TM-debug.apk`. O upload também estava configurado para apenas avisar quando o arquivo não existisse.
- Correção aplicada no workflow: padronizado o caminho `dist/Piano-Sf2-TM-debug.apk` na preparação, upload e publicação; adicionado teste de existência/tamanho e `if-no-files-found: error`; nome da etapa atualizado para release v1.2.1.
- Commit da correção: `048af803460237a1cbe898c61166a663815eb70d`.
- Validação: aguardando nova execução do GitHub Actions. A compilação do commit anterior #334 passou, mas a publicação falhou; não marcar o Pedido 007 como concluído até o workflow corrigido terminar com sucesso e o artefato/release serem confirmados.
- Teste de atualização sobre a instalação existente e inspeção visual do nome/ícone no Android continuam pendentes.

### Nova correção da importação SAF — 27/12/2026
- Auditoria do fluxo confirmou que a primeira versão já tinha seletor SAF, cópia para armazenamento privado, lista unificada e indicador visual; porém a varredura interrompia toda a pasta ao encontrar o primeiro arquivo inválido/ilegível, o que impedia importar os demais timbres.
- Corrigido SoundFontLibrary.importFromTreeUri: varredura recursiva continua após falhas individuais, registra cada erro no Logcat, contabiliza encontrados/importados/falhas e devolve resultado estruturado; cópia temporária é limpa e colisões de nome/tamanho são verificadas por SHA-256 antes de reutilizar o arquivo.
- Corrigido MainActivity: resultado parcial agora é exibido claramente (quantidade importada e falhas); feedback da importação individual diferencia SF2 e WAV; falha ao persistir permissão do arquivo encerra o estado de carregamento em vez de deixar a interface presa.
- Preservado: permissão SAF somente de leitura, armazenamento privado, lista unificada, indicador de progresso no modal, safe-area já implementada no Pedido 005 e coluna MASTER sem alterações.
- Commits de implementação: 8a5d12d (varredura recursiva e tratamento individual), 39ccc70 (feedback/estado UI), 8d3b502 (correção de staging).
- Validação: builds #338, #339 em andamento e #340 na fila no momento desta atualização; build verde da nova revisão ainda não confirmado.
- Teste físico pendente: selecionar pasta com SF2/WAV em subpastas e misturar arquivo válido/inválido; confirmar contador, progresso, importação parcial, lista atualizada sem fechar o modal e importação individual. WAV continua indexado, sem alegar reprodução no motor atual.
- Status: **Correção enviada — aguardando build verde e teste físico Android.**



## 008 — Biblioteca direta por slot e correção de timbre SF2 travado
- Data: 27/12/2026
- Resumo: tornar o nome do timbre em cada card L1–L8 um atalho direto para a Biblioteca, fixando a seleção no slot correspondente; eliminar a rota de reprodução compartilhada que fazia o SF2 de fábrica tocar como L1 apesar do SF2 individual carregado.
- Implementação: o nome no visor abre a Biblioteca com o índice L1–L8 selecionado; cada camada usa seu próprio handle SF2 no note-on, note-off e render; o FluidLiteBridge fica reservado ao áudio do arranjador e não substitui o instrumento de L1; a seleção nativa de preset retorna sucesso/erro e registra slot, arquivo, bank/program e resultado no Logcat; falhas mostram aviso e estado ERRO SF2.
- Preservação: dimensões e distribuição do mixer, teclado virtual, knobs PAN/CUT/RES/REV/CHO e MASTER mantidos.
- Validação: aguardando GitHub Actions após os commits; teste físico de áudio e independência entre L1–L8 ainda pendente.
- Status: **Implementação enviada — aguardando build e teste físico.**


### Auditoria do Pedido 004 — 27/12/2026
- Estado observado antes desta correção: build #354 (run_id 52146752969), SHA `8785c41e7fb7a4182156036103f7e00465879481`, workflow `android-build.yml` concluído com sucesso.
- Auditoria do CMake encontrou um fallback que fabricava manualmente `fluidlite/version.h` com versão fixa 1.2.0 caso o arquivo gerado não existisse. Isso mascarava falha de configuração e não atendia à exigência de usar a versão real do FluidLite.
- Correção: removida a geração manual; o build agora exige o `version.h` produzido por `configure_file(src/version.cmake ...)` pelo próprio FluidLite e adiciona a raiz correta do include gerado (`fluidlite_build`) para resolver `fluidlite/version.h`. Se a geração real falhar, CMake encerra com erro explícito.
- Arquivo alterado: `app/src/main/cpp/CMakeLists.txt`.
- Validação desta correção: pendente novo workflow após o commit. O sucesso do build #354 valida somente o SHA anterior.
- Pendências críticas ainda abertas no Pedido 004: callback Oboe ainda tenta adquirir mutexes de camada com `try_to_lock` (não atende ao requisito estrito de callback sem locks); o roteamento MIDI precisa validar CC por canal e CC120/123; a ponte FluidLite usa ponteiro global cuja troca/libertação precisa de proteção de tempo de vida sem bloquear o callback; kit GM de fábrica ainda não foi comprovado como presente; estado central único e testes físicos continuam pendentes.
- Status: **correção pontual enviada; Pedido 004 permanece em andamento e não pode ser declarado concluído.**


### Correção incremental do detector de acordes — 27/12/2026
- Correção implementada em `MainActivity.kt`: teclado virtual e entrada MIDI agora mantêm contagem de notas por origem; soltar uma nota em uma origem não apaga a mesma nota ainda sustentada pela outra.
- Adicionada janela de estabilidade/debounce de 60 ms antes de atualizar o acorde e enviar o estado ao arranjador.
- O reconhecimento continua testando a fundamental separadamente da nota mais grave, preserva a inversão e agora exibe o acorde junto das notas (por exemplo, `Cm • C-E♭-G`).
- Arquivo alterado: `app/src/main/java/com/tiagomaia/teclastm/MainActivity.kt`.
- Validação: compilação Kotlin e teste de teclado + MIDI simultâneos aguardam GitHub Actions e aparelho Android. Este ajuste não valida os demais requisitos do Pedido 004.
