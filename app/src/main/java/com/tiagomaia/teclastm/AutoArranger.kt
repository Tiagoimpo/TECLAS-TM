package com.tiagomaia.teclastm

import android.os.Handler
import android.os.Looper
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

    private val handler = Handler(Looper.getMainLooper())
    private val activeNotes = mutableMapOf<Long, ActiveNote>()
    private var nextNoteId = 1L
    private var playing = false
    private var bpm = 110
    private var style = ArrangerStyle.POP
    private var drumPart = 10
    private var bassPart = 11
    private var drumLevel = 1f
    private var bassLevel = 0.85f
    private var chordRoot = 0
    private var chordHeld = emptySet<Int>()
    private var step = 0
    private var bar = 0
    private var section = ArrangerSection.MAIN_A
    private var returnAfterFill = ArrangerSection.MAIN_A
    private var pendingFill = false
    private var pendingEnding = false
    private var nextTickNs = 0L

    private val clock = object : Runnable {
        override fun run() {
            if (!playing) return
            processStep()
            nextTickNs += stepDurationNs()
            val remainingMs = (nextTickNs - SystemClock.elapsedRealtimeNanos()) / 1_000_000L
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
        bassLevelValue: Float = bassLevel
    ) {
        bpm = tempo.coerceIn(40, 240)
        style = rhythm
        drumPart = drums.coerceIn(4, 11)
        bassPart = bass.coerceIn(4, 11).let { if (it == drumPart) if (it == 11) 10 else it + 1 else it }
        drumLevel = drumsLevel.coerceIn(0f, 1f)
        bassLevel = bassLevelValue.coerceIn(0f, 1f)
    }

    @Synchronized
    fun updateChord(notes: Set<Int>) {
        chordHeld = notes.map { it.coerceIn(0, 127) }.toSet()
        if (chordHeld.isNotEmpty()) {
            val lowest = chordHeld.minOrNull() ?: 48
            chordRoot = lowest % 12
        }
    }

    @Synchronized
    fun start(withIntro: Boolean = true) {
        if (playing) return
        playing = true
        step = 0
        bar = 0
        section = if (withIntro) ArrangerSection.INTRO else ArrangerSection.MAIN_A
        pendingFill = false
        pendingEnding = false
        nextTickNs = SystemClock.elapsedRealtimeNanos()
        onPlaybackChanged(true)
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
        onPlaybackChanged(false)
    }

    @Synchronized
    fun requestFill() {
        if (playing) pendingFill = true
    }

    @Synchronized
    fun toggleVariation() {
        if (!playing) {
            section = if (section == ArrangerSection.MAIN_A) ArrangerSection.MAIN_B else ArrangerSection.MAIN_A
        } else if (section == ArrangerSection.MAIN_A || section == ArrangerSection.MAIN_B) {
            returnAfterFill = if (section == ArrangerSection.MAIN_A) ArrangerSection.MAIN_B else ArrangerSection.MAIN_A
            pendingFill = true
        }
    }

    @Synchronized
    fun requestEnding() {
        if (playing) pendingEnding = true
    }

    @Synchronized
    fun isPlaying(): Boolean = playing

    private fun stepDurationNs(): Long = 60_000_000_000L / (bpm.toLong() * 4L)

    private fun processStep() {
        synchronized(this) {
            if (!playing) return
            if (step == 0) applyBarTransitions()
            playDrumsForStep(step)
            playBassForStep(step)
            step++
            if (step >= 16) {
                step = 0
                bar++
                if (section == ArrangerSection.INTRO) section = ArrangerSection.MAIN_A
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
            if (section == ArrangerSection.MAIN_A || section == ArrangerSection.MAIN_B) {
                returnAfterFill = if (returnAfterFill == ArrangerSection.MAIN_A && section == ArrangerSection.MAIN_A) {
                    ArrangerSection.MAIN_A
                } else section
            }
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
            ArrangerSection.INTRO -> if (s % 4 == 0) listOf(Hit(s, 42, 38)) else emptyList()
            ArrangerSection.FILL -> when (s) {
                0, 2, 4, 6, 8, 10, 12, 14 -> listOf(Hit(s, if (s >= 8) 47 else 45, 88))
                15 -> listOf(Hit(s, 49, 112))
                else -> emptyList()
            }
            ArrangerSection.ENDING -> when (s) {
                0 -> listOf(Hit(s, 36, 112), Hit(s, 49, 108))
                8 -> listOf(Hit(s, 38, 100))
                else -> emptyList()
            }
            else -> drumPattern(style, s, section == ArrangerSection.MAIN_B)
        }
        hits.forEach { emit(drumPart, it.note, it.velocity, 0.22f) }
    }

    private fun drumPattern(style: ArrangerStyle, s: Int, variationB: Boolean): List<Hit> {
        val hits = mutableListOf<Hit>()
        fun add(note: Int, velocity: Int) { hits += Hit(s, note, velocity) }
        val kick = when (style) {
            ArrangerStyle.POP -> setOf(0, 8)
            ArrangerStyle.ROCK -> setOf(0, 6, 8, 14)
            ArrangerStyle.FORRO -> setOf(0, 6, 8, 14)
            ArrangerStyle.SERTANEJO -> setOf(0, 8, 10)
            ArrangerStyle.GOSPEL -> setOf(0, 8)
            ArrangerStyle.SAMBA -> setOf(0, 6, 8, 14)
            ArrangerStyle.REGGAE -> setOf(0, 8)
        }
        val snare = when (style) {
            ArrangerStyle.FORRO, ArrangerStyle.SERTANEJO -> setOf(4, 12)
            ArrangerStyle.SAMBA -> setOf(4, 12)
            ArrangerStyle.REGGAE -> setOf(4, 12)
            else -> setOf(4, 12)
        }
        if (s in kick || (variationB && style != ArrangerStyle.REGGAE && s == 14)) add(36, 104)
        if (s in snare) add(if (style == ArrangerStyle.SAMBA) 40 else 38, 94)
        when (style) {
            ArrangerStyle.REGGAE -> if (s % 4 == 2) add(42, 58)
            ArrangerStyle.SAMBA -> if (s % 2 == 1) add(42, 66)
            ArrangerStyle.FORRO -> if (s % 2 == 0) add(42, 62)
            else -> if (s % 2 == 0) add(42, if (variationB) 76 else 62)
        }
        if (variationB && s in setOf(3, 7, 11, 15)) add(46, 72)
        if (s == 0 && variationB) add(49, 84)
        return hits
    }

    private fun playBassForStep(s: Int) {
        if (section == ArrangerSection.INTRO) return
        if (section == ArrangerSection.FILL) {
            if (s == 12 || s == 14) emit(bassPart, bassNote(7), 72, 0.35f)
            return
        }
        if (section == ArrangerSection.ENDING) {
            if (s == 0) emit(bassPart, bassNote(0), 105, 0.8f)
            return
        }
        val offsets = when (style) {
            ArrangerStyle.SAMBA -> mapOf(0 to 0, 3 to 7, 6 to 0, 8 to 7, 11 to 0, 14 to 7)
            ArrangerStyle.FORRO -> mapOf(0 to 0, 4 to 7, 8 to 0, 12 to 7)
            ArrangerStyle.SERTANEJO -> mapOf(0 to 0, 4 to 0, 8 to 7, 12 to 0)
            ArrangerStyle.REGGAE -> mapOf(0 to 0, 8 to 7)
            else -> mapOf(0 to 0, 4 to 0, 8 to 7, 12 to 0)
        }
        val offset = offsets[s] ?: return
        val passing = if (section == ArrangerSection.MAIN_B && s == 12) 2 else offset
        emit(bassPart, bassNote(passing), if (offset == 0) 100 else 82, 0.72f)
    }

    private fun bassNote(interval: Int): Int = (36 + chordRoot + interval).coerceIn(28, 55)
}
