package com.tiagomaia.teclastm

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import kotlin.math.max

enum class ArrangerStyle(val title: String) {
    POP("Pop"),
    ROCK("Rock"),
    FORRO("Forró"),
    SERTANEJO("Sertanejo"),
    GOSPEL("Gospel"),
    SAMBA("Samba"),
    REGGAE("Reggae")
}


/** Máscaras iniciais das três pistas editáveis, alinhadas aos grooves de cada estilo. */
fun defaultDrumMasks(style: ArrangerStyle): Triple<Int, Int, Int> {
    val (kick, snare, hat) = when (style) {
        ArrangerStyle.POP -> Triple(setOf(0, 8, 10), setOf(4, 12), (0..15).filter { it % 2 == 0 }.toSet())
        ArrangerStyle.ROCK -> Triple(setOf(0, 6, 8, 14), setOf(4, 12), (0..15).filter { it % 2 == 0 }.toSet())
        ArrangerStyle.FORRO -> Triple(setOf(0, 6, 8, 14), setOf(4, 12), setOf(2, 6, 10, 14))
        ArrangerStyle.SERTANEJO -> Triple(setOf(0, 8, 10), setOf(4, 12), setOf(2, 6, 10, 14))
        ArrangerStyle.GOSPEL -> Triple(setOf(0, 7, 8, 14), setOf(4, 12), (0..15).filter { it % 2 == 0 }.toSet())
        ArrangerStyle.SAMBA -> Triple(setOf(0, 3, 6, 8, 11, 14), setOf(4, 12), (0..15).filter { it % 2 == 1 }.toSet())
        ArrangerStyle.REGGAE -> Triple(setOf(0, 10), setOf(4, 12), setOf(2, 6, 10, 14))
    }
    fun mask(steps: Set<Int>) = steps.fold(0) { acc, step -> acc or (1 shl step) }
    return Triple(mask(kick), mask(snare), mask(hat))
}

enum class ArrangerSection {
    INTRO, MAIN_A, MAIN_B, FILL, ENDING
}

/**
 * Relógio e sequenciador do acompanhamento automático.
 * As notas são enviadas diretamente às PARTs de bateria/baixo, sem atravessar
 * o roteamento de notas do teclado ao vivo ou do MIDI externo.
 */
class AutoArranger(
    private val onNoteOn: (part: Int, note: Int, velocity: Int) -> Unit,
    private val onNoteOff: (part: Int, note: Int) -> Unit,
    private val onPlaybackChanged: (Boolean) -> Unit = {}
) {
    private data class Hit(val step: Int, val note: Int, val velocity: Int)
    private data class ActiveNote(val id: Long, val part: Int, val note: Int)

    private val clockThread = HandlerThread("TM-Arranger-AudioClock", Process.THREAD_PRIORITY_AUDIO).apply { start() }
    private val handler = Handler(clockThread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeNotes = mutableMapOf<Long, ActiveNote>()
    private var nextNoteId = 1L
    private var playing = false
    private var bpm = 110
    private var beatsPerBar = 4
    private var customDrumPattern = false
    private var customKickMask = 0
    private var customSnareMask = 0
    private var customHatMask = 0
    private var style = ArrangerStyle.POP
    private var drumPart = 10
    private var bassPart = 11
    private var drumLevel = 1f
    private var bassLevel = 0.85f
    private var chordRoot = 0
    private var chordQuality = "maj"
    private var chordLabel = "C"
    private var chordHeld = emptySet<Int>()
    private var chordBassPitchClass = 0
    private var lastBassMidi: Int? = null
    private var step = 0
    private var bar = 0
    private var section = ArrangerSection.MAIN_A
    private var returnAfterFill = ArrangerSection.MAIN_A
    private var selectedVariationB = false
    private var pendingFill = false
    private var pendingEnding = false
    private var nextTickNs = 0L

    private val clock = object : Runnable {
        override fun run() {
            if (!playing) return
            processStep()
            val intervalNs = stepDurationNs()
            nextTickNs += intervalNs
            val nowNs = SystemClock.elapsedRealtimeNanos()
            // Se o processamento atrasar além de um passo, reancora o relógio.
            // Isso evita disparar vários passos em sequência para "compensar" atraso,
            // o que causaria rajadas audíveis e desalinharía bateria/baixo.
            if (nextTickNs <= nowNs) nextTickNs = nowNs + intervalNs
            val remainingMs = (nextTickNs - nowNs) / 1_000_000L
            handler.postDelayed(this, max(0L, remainingMs))
        }
    }

    @Synchronized
    fun configure(
        tempo: Int = bpm,
        rhythm: ArrangerStyle = style,
        drums: Int = drumPart,
        bass: Int = bassPart,
        drumsLevel: Float = drumLevel,
        bassLevelValue: Float = bassLevel,
        meterNumerator: Int = beatsPerBar,
        customPatternEnabled: Boolean = customDrumPattern,
        kickMask: Int = customKickMask,
        snareMask: Int = customSnareMask,
        hatMask: Int = customHatMask
    ) {
        bpm = tempo.coerceIn(40, 240)
        style = rhythm
        drumPart = drums.coerceIn(4, 11)
        bassPart = bass.coerceIn(4, 11).let { if (it == drumPart) if (it == 11) 10 else it + 1 else it }
        drumLevel = drumsLevel.coerceIn(0f, 1f)
        bassLevel = bassLevelValue.coerceIn(0f, 1f)
        beatsPerBar = meterNumerator.coerceIn(3, 4)
        customDrumPattern = customPatternEnabled
        customKickMask = kickMask and 0xFFFF
        customSnareMask = snareMask and 0xFFFF
        customHatMask = hatMask and 0xFFFF
    }

    @Synchronized
    fun updateChord(notes: Set<Int>) {
        chordHeld = notes.map { it.coerceIn(0, 127) }.toSet()
        if (chordHeld.size < 2) return

        val pitchClasses = chordHeld.map { it % 12 }.toSet()
        val bassPitch = (chordHeld.minOrNull() ?: 48) % 12
        val templates = listOf(
            "maj9" to setOf(0, 2, 4, 7, 11),
            "9" to setOf(0, 2, 4, 7, 10),
            "m9" to setOf(0, 2, 3, 7, 10),
            "maj7" to setOf(0, 4, 7, 11),
            "m7b5" to setOf(0, 3, 6, 10),
            "dim7" to setOf(0, 3, 6, 9),
            "7sus4" to setOf(0, 5, 7, 10),
            "7" to setOf(0, 4, 7, 10),
            "m7" to setOf(0, 3, 7, 10),
            "6" to setOf(0, 4, 7, 9),
            "m6" to setOf(0, 3, 7, 9),
            "add9" to setOf(0, 2, 4, 7),
            "maj" to setOf(0, 4, 7),
            "m" to setOf(0, 3, 7),
            "dim" to setOf(0, 3, 6),
            "aug" to setOf(0, 4, 8),
            "sus4" to setOf(0, 5, 7),
            "sus2" to setOf(0, 2, 7)
        )
        var bestScore = Int.MIN_VALUE
        var bestRoot = bassPitch
        var bestQuality = "maj"
        for (root in 0..11) {
            val relative = pitchClasses.map { (it - root + 12) % 12 }.toSet()
            for ((quality, intervals) in templates) {
                val matched = intervals.count { it in relative }
                val missing = intervals.size - matched
                val extra = relative.count { it !in intervals }
                val rootBassBonus = if (root == bassPitch) 3 else 0
                val completeChordBonus = if (missing == 0) 2 else 0
                val score = matched * 5 - missing * 2 - extra * 2 + rootBassBonus + completeChordBonus
                if (score > bestScore) {
                    bestScore = score
                    bestRoot = root
                    bestQuality = quality
                }
            }
        }
        chordRoot = bestRoot
        chordBassPitchClass = bassPitch
        chordQuality = bestQuality
        val names = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        chordLabel = names[chordRoot] + when (chordQuality) {
            "maj" -> ""
            else -> chordQuality
        } + if (bassPitch != chordRoot) "/${names[bassPitch]}" else ""
    }

    @Synchronized
    fun currentChordLabel(): String = chordLabel

    @Synchronized
    fun start(withIntro: Boolean = true) {
        if (playing) return
        playing = true
        step = 0
        bar = 0
        section = if (withIntro) ArrangerSection.INTRO else if (selectedVariationB) ArrangerSection.MAIN_B else ArrangerSection.MAIN_A
        returnAfterFill = if (selectedVariationB) ArrangerSection.MAIN_B else ArrangerSection.MAIN_A
        pendingFill = false
        pendingEnding = false
        nextTickNs = SystemClock.elapsedRealtimeNanos()
        mainHandler.post { onPlaybackChanged(true) }
        handler.removeCallbacks(clock)
        handler.post(clock)
    }

    @Synchronized
    fun stop() {
        if (!playing && activeNotes.isEmpty()) return
        playing = false
        handler.removeCallbacks(clock)
        activeNotes.values.toList().forEach { onNoteOff(it.part, it.note) }
        activeNotes.clear()
        mainHandler.post { onPlaybackChanged(false) }
    }

    @Synchronized
    fun requestFill() {
        if (playing) {
            if (section == ArrangerSection.MAIN_A || section == ArrangerSection.MAIN_B) returnAfterFill = section
            pendingFill = true
        }
    }

    @Synchronized
    fun toggleVariation() {
        selectedVariationB = !selectedVariationB
        val target = if (selectedVariationB) ArrangerSection.MAIN_B else ArrangerSection.MAIN_A
        if (!playing) {
            section = target
            returnAfterFill = target
        } else {
            returnAfterFill = target
            pendingFill = true
        }
    }

    @Synchronized
    fun requestEnding() {
        if (playing) pendingEnding = true
    }

    @Synchronized
    fun isPlaying(): Boolean = playing

    @Synchronized
    fun close() {
        stop()
        handler.removeCallbacksAndMessages(null)
        clockThread.quitSafely()
    }

    private fun stepDurationNs(): Long = 60_000_000_000L / (bpm.toLong() * 4L)

    private fun processStep() {
        synchronized(this) {
            if (!playing) return
            if (step == 0) applyBarTransitions()
            val barSteps = beatsPerBar * 4
            val patternStep = if (customDrumPattern) step else (step * 16) / barSteps
            playDrumsForStep(patternStep)
            playBassForStep(patternStep)
            step++
            if (step >= barSteps) {
                step = 0
                bar++
                if (section == ArrangerSection.INTRO) section = if (selectedVariationB) ArrangerSection.MAIN_B else ArrangerSection.MAIN_A
                if (section == ArrangerSection.FILL) section = returnAfterFill
                if (section == ArrangerSection.ENDING) {
                    stop()
                    return
                }
            }
        }
    }

    private fun applyBarTransitions() {
        if (pendingEnding) {
            pendingEnding = false
            section = ArrangerSection.ENDING
            return
        }
        if (pendingFill) {
            pendingFill = false
            section = ArrangerSection.FILL
        }
    }

    private fun emit(part: Int, note: Int, velocity: Int, gateFraction: Float) {
        if (velocity <= 0) return
        val scaledVelocity = (velocity * if (part == drumPart) drumLevel else bassLevel).toInt().coerceIn(1, 127)
        val id = nextNoteId++
        val active = ActiveNote(id, part, note)
        activeNotes[id] = active
        onNoteOn(part, note, scaledVelocity)
        val gateMs = max(25L, (stepDurationNs() / 1_000_000.0 * gateFraction).toLong())
        handler.postDelayed({
            synchronized(this) {
                if (activeNotes.remove(id) != null) onNoteOff(part, note)
            }
        }, gateMs)
    }

    private fun playDrumsForStep(s: Int) {
        val hits = when (section) {
            ArrangerSection.INTRO -> introPattern(style, s)
            ArrangerSection.FILL -> fillPattern(style, s)
            ArrangerSection.ENDING -> endingPattern(style, s)
            else -> drumPattern(style, s, section == ArrangerSection.MAIN_B)
        }
        hits.forEach { emit(drumPart, it.note, it.velocity, 0.22f) }
    }

    private fun introPattern(style: ArrangerStyle, step: Int): List<Hit> {
        val hits = mutableListOf<Hit>()
        fun hit(note: Int, velocity: Int) { hits += Hit(step, note, velocity) }
        when (style) {
            ArrangerStyle.POP -> { if (step in setOf(0,4,8,12)) hit(42, if (step < 8) 38 else 58); if (step == 8) hit(36,72); if (step == 12) hit(38,78); if (step == 14) hit(45,88); if (step == 15) hit(49,104) }
            ArrangerStyle.ROCK -> { if (step in setOf(0,4,8,12)) hit(42,48); if (step == 8) hit(36,78); if (step == 12) hit(38,84); if (step in setOf(13,14)) hit(45,72 + (step-13)*12); if (step == 15) hit(49,112) }
            ArrangerStyle.FORRO -> { if (step % 2 == 1) hit(54, if (step > 7) 62 else 42); if (step == 8) hit(36,78); if (step == 12) hit(38,82); if (step == 14) hit(54,94); if (step == 15) hit(56,104) }
            ArrangerStyle.SERTANEJO -> { if (step in setOf(2,6,10,14)) hit(42,46+step); if (step == 8) hit(36,76); if (step == 12) hit(38,80); if (step == 15) hit(49,108) }
            ArrangerStyle.GOSPEL -> { if (step in setOf(0,4,8,12)) hit(42,42+step); if (step == 8) hit(36,76); if (step == 12) hit(38,84); if (step == 14) hit(46,82); if (step == 15) hit(49,112) }
            ArrangerStyle.SAMBA -> { if (step % 2 == 1) hit(54,42+step); if (step in setOf(6,10,14)) hit(56,54+step); if (step == 8) hit(36,80); if (step == 12) hit(40,82); if (step == 15) hit(56,108) }
            ArrangerStyle.REGGAE -> { if (step in setOf(2,6,10,14)) hit(42,44+step); if (step == 8) hit(36,76); if (step == 12) hit(37,80); if (step == 15) hit(49,108) }
        }
        return hits
    }

    private fun endingPattern(style: ArrangerStyle, step: Int): List<Hit> {
        val hits = mutableListOf<Hit>()
        fun hit(note: Int, velocity: Int) { hits += Hit(step, note, velocity) }
        when (style) {
            ArrangerStyle.POP -> { if (step == 0) { hit(36,112); hit(49,106) }; if (step == 8) hit(38,88); if (step == 12) hit(45,76) }
            ArrangerStyle.ROCK -> { if (step == 0) { hit(36,118); hit(49,112) }; if (step == 4) hit(38,92); if (step == 8) hit(36,104); if (step == 12) hit(49,98) }
            ArrangerStyle.FORRO -> { if (step == 0) { hit(36,112); hit(54,96) }; if (step == 4 || step == 12) hit(54,68); if (step == 8) hit(38,90) }
            ArrangerStyle.SERTANEJO -> { if (step == 0) { hit(36,112); hit(49,108) }; if (step == 8) hit(38,92); if (step == 12) hit(50,86) }
            ArrangerStyle.GOSPEL -> { if (step == 0) { hit(36,114); hit(49,108) }; if (step == 4) hit(38,82); if (step == 8) hit(38,94); if (step == 12) hit(49,96) }
            ArrangerStyle.SAMBA -> { if (step == 0) { hit(36,108); hit(56,104) }; if (step == 4 || step == 12) hit(40,82); if (step == 8) hit(56,90) }
            ArrangerStyle.REGGAE -> { if (step == 0) { hit(36,110); hit(49,104) }; if (step == 8) hit(37,86); if (step == 12) hit(38,92) }
        }
        return hits
    }

    private fun fillPattern(style: ArrangerStyle, step: Int): List<Hit> {
        val hits = mutableListOf<Hit>()
        fun hit(note: Int, velocity: Int) { hits += Hit(step, note, velocity) }
        when (style) {
            ArrangerStyle.POP -> when (step) {
                8 -> hit(45, 76)
                10 -> hit(47, 82)
                12 -> hit(50, 90)
                14 -> hit(38, 100)
                15 -> hit(49, 112)
            }
            ArrangerStyle.ROCK -> when (step) {
                8 -> hit(45, 82)
                9 -> hit(38, 52)
                10 -> hit(47, 88)
                11 -> hit(38, 58)
                12 -> hit(50, 96)
                13 -> hit(38, 64)
                14 -> hit(50, 108)
                15 -> hit(49, 118)
            }
            ArrangerStyle.FORRO -> when (step) {
                8, 10, 14 -> hit(54, if (step == 14) 96 else 70)
                12 -> {
                    hit(54, 82)
                    hit(38, 86)
                }
                15 -> hit(49, 108)
            }
            ArrangerStyle.SERTANEJO -> when (step) {
                8 -> hit(45, 78)
                10 -> hit(38, 66)
                12 -> hit(47, 90)
                14 -> hit(50, 102)
                15 -> hit(49, 112)
            }
            ArrangerStyle.GOSPEL -> when (step) {
                8, 10, 12, 14 -> hit(38, if (step == 14) 108 else 62)
                9, 11, 13 -> hit(38, 42)
                15 -> hit(49, 116)
            }
            ArrangerStyle.SAMBA -> when (step) {
                8, 10, 12, 14 -> hit(40, if (step == 14) 104 else 76)
                9, 11, 13 -> hit(54, 54)
                15 -> hit(56, 104)
            }
            ArrangerStyle.REGGAE -> when (step) {
                8 -> hit(37, 70)
                12 -> hit(38, 96)
                14 -> hit(45, 82)
                15 -> hit(49, 108)
            }
        }
        return hits
    }

    private fun drumPattern(style: ArrangerStyle, s: Int, variationB: Boolean): List<Hit> {
        val hits = mutableListOf<Hit>()
        fun add(note: Int, velocity: Int) { hits += Hit(s, note, velocity.coerceIn(1, 127)) }

        val kickSteps: Set<Int>
        val snareSteps: Set<Int>
        val hatSteps: Set<Int>
        val openHatSteps: Set<Int>
        when (style) {
            ArrangerStyle.POP -> {
                kickSteps = setOf(0, 8, 10)
                snareSteps = setOf(4, 12)
                hatSteps = (0..15).filter { it % 2 == 0 }.toSet()
                openHatSteps = setOf(14)
            }
            ArrangerStyle.ROCK -> {
                kickSteps = setOf(0, 6, 8, 14)
                snareSteps = setOf(4, 12)
                hatSteps = (0..15).filter { it % 2 == 0 }.toSet()
                openHatSteps = setOf(7, 15)
            }
            ArrangerStyle.FORRO -> {
                kickSteps = setOf(0, 6, 8, 14)
                snareSteps = setOf(4, 12)
                hatSteps = setOf(2, 6, 10, 14)
                openHatSteps = emptySet()
            }
            ArrangerStyle.SERTANEJO -> {
                kickSteps = setOf(0, 8, 10)
                snareSteps = setOf(4, 12)
                hatSteps = setOf(2, 6, 10, 14)
                openHatSteps = setOf(14)
            }
            ArrangerStyle.GOSPEL -> {
                kickSteps = setOf(0, 7, 8, 14)
                snareSteps = setOf(4, 12)
                hatSteps = (0..15).filter { it % 2 == 0 }.toSet()
                openHatSteps = setOf(15)
            }
            ArrangerStyle.SAMBA -> {
                kickSteps = setOf(0, 3, 6, 8, 11, 14)
                snareSteps = setOf(4, 12)
                hatSteps = setOf(1, 3, 5, 7, 9, 11, 13, 15)
                openHatSteps = emptySet()
            }
            ArrangerStyle.REGGAE -> {
                kickSteps = setOf(0, 10)
                snareSteps = setOf(4, 12)
                hatSteps = setOf(2, 6, 10, 14)
                openHatSteps = emptySet()
            }
        }

        if (s in kickSteps || (variationB && style != ArrangerStyle.REGGAE && s == 14)) {
            add(36, if (s == 0 || s == 8) 112 else 88)
        }
        if (s in snareSteps) {
            add(if (style == ArrangerStyle.SAMBA) 40 else 38, if (s == 4) 98 else 91)
        } else if (variationB && s in setOf(3, 11, 15)) {
            add(38, 48) // ghost notes nas respostas da variação B
        }

        if (s in hatSteps) {
            val accented = s % 4 == 0
            add(42, if (accented) 68 else 48)
        }
        if (s in openHatSteps) add(46, 76)

        when (style) {
            ArrangerStyle.FORRO -> if (s % 2 == 1) add(54, if (s % 4 == 1) 62 else 48)
            ArrangerStyle.SAMBA -> {
                if (s % 2 == 1) add(54, 58)
                if (s in setOf(2, 6, 10, 14)) add(56, 64)
            }
            ArrangerStyle.REGGAE -> if (s in setOf(4, 12)) add(37, 72)
            ArrangerStyle.SERTANEJO -> if (variationB && s in setOf(6, 14)) add(37, 62)
            else -> Unit
        }
        if (variationB && s == 0) add(49, 88)
        if (customDrumPattern) {
            // O editor substitui apenas bumbo, caixa e chimbal fechado.
            // Pratos abertos e percussões próprias do estilo continuam ativos.
            hits.removeAll { it.note == 36 || it.note == 38 || it.note == 40 || it.note == 42 }
            val bit = 1 shl s
            if ((customKickMask and bit) != 0) add(36, if (s % 4 == 0) 112 else 88)
            if ((customSnareMask and bit) != 0) add(if (style == ArrangerStyle.SAMBA) 40 else 38, 96)
            if ((customHatMask and bit) != 0) add(42, if (s % 4 == 0) 68 else 48)
        }
        return hits
    }

    private fun playBassForStep(s: Int) {
        if (section == ArrangerSection.INTRO) {
            when (s) {
                8 -> emit(bassPart, bassNote(0), 58, 0.72f)
                12 -> emit(bassPart, bassNote(7), 66, 0.72f)
                14 -> emit(bassPart, bassNote(0), 72, 0.45f)
            }
            return
        }
        if (section == ArrangerSection.FILL) {
            if (s == 12 || s == 14) emit(bassPart, bassNote(7), 72, 1.4f)
            return
        }
        if (section == ArrangerSection.ENDING) {
            if (s == 0) emit(bassPart, bassNote(0), 105, 3.2f)
            return
        }
        val offsets = when (style) {
            ArrangerStyle.SAMBA -> mapOf(0 to 0, 3 to 7, 6 to 0, 8 to 7, 11 to 0, 14 to 7)
            ArrangerStyle.FORRO -> mapOf(0 to 0, 4 to 7, 8 to 0, 12 to 7)
            ArrangerStyle.SERTANEJO -> mapOf(0 to 0, 4 to 0, 8 to 7, 12 to 0)
            ArrangerStyle.REGGAE -> mapOf(0 to 0, 8 to 7)
            ArrangerStyle.GOSPEL -> mapOf(0 to 0, 4 to 4, 8 to 7, 12 to 0)
            ArrangerStyle.ROCK -> mapOf(0 to 0, 4 to 7, 8 to 0, 12 to 7)
            ArrangerStyle.POP -> mapOf(0 to 0, 4 to 4, 8 to 7, 12 to 0)
        }
        val offset = offsets[s] ?: return
        val interval = when {
            offset == 7 -> 7
            offset == 4 -> if (isMinorChord() || chordQuality == "dim") 3 else 4
            section == ArrangerSection.MAIN_B && s == 12 ->
                if (isMinorChord()) 3 else 4
            else -> 0
        }
        val velocity = if (offset == 0) 100 else 82
        emit(bassPart, bassNote(interval), velocity, 0.88f)
    }

    private fun isMinorChord(): Boolean = chordQuality in setOf("m", "m6", "m7", "m9", "m7b5")

    /**
     * Escolhe a oitava mais próxima da nota de baixo anterior, evitando saltos
     * desnecessários quando o acorde muda ou quando a inversão é diferente.
     */
    private fun bassNote(interval: Int): Int {
        val pitchClass = if (interval == 0) chordBassPitchClass else (chordRoot + interval) % 12
        val candidates = (28..55).filter { it % 12 == pitchClass }
        val previous = lastBassMidi
        val chosen = if (previous == null) {
            candidates.minByOrNull { kotlin.math.abs(it - (36 + pitchClass)) }
        } else {
            candidates.minWithOrNull(
                compareBy<Int> { kotlin.math.abs(it - previous) }
                    .thenBy { it }
            )
        } ?: (36 + pitchClass).coerceIn(28, 55)
        lastBassMidi = chosen
        return chosen
    }
}
