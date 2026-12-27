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
