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
- Concluído nesta etapa: aba ARRANJADOR dedicada; motor inicial de sequência em 16 passos; sete estilos (Pop, Rock, Forró, Sertanejo, Gospel, Samba e Reggae); BPM ajustável de 40 a 240; play/stop, introdução, virada, variação A/B e ending; seleção das PARTs de bateria e baixo; volumes separados; carregamento de SF2 por PART; linha de baixo baseada na nota fundamental do acorde tocado; roteamento de notas por PART e isolamento das PARTs de acompanhamento das notas ao vivo.
- Pendências: validar a compilação e o áudio no aparelho; aperfeiçoar padrões e viradas por estilo; adicionar seleção de compasso; ampliar o reconhecimento de acordes e as linhas de baixo; criar edição/programação de padrões; revisar precisão do relógio e comportamento de transições durante execução.
- Status: Em andamento — primeira implementação integrada ao app; ainda não considerar concluída até build verde e teste físico.
