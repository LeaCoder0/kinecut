package io.github.leacoder0.kinecut.assets

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh
import kotlin.random.Random

/** A generated sound. [durationMs] is the exact length [Synth.render] produces. */
data class SynthSound(val id: String, val name: String, val category: String, val durationMs: Long)

/**
 * Procedural audio library: every sound effect and music bed is synthesised in code.
 *
 * Music beds are rendered circularly: note tails wrap around to the start and effects are run to a
 * steady state before the real pass, so the last sample flows straight into the first.
 */
object Synth {
    const val SAMPLE_RATE = 44100

    private val catalog: Map<String, Entry> = (sfxEntries() + musicEntries()).associateBy { it.sound.id }

    val sfx: List<SynthSound> = catalog.values.filter { !it.loop }.map { it.sound }
    val music: List<SynthSound> = catalog.values.filter { it.loop }.map { it.sound }

    /** Deterministic: same id -> identical samples every call. Mono 16-bit PCM at [SAMPLE_RATE]. */
    fun render(id: String): ShortArray {
        val entry = catalog[id] ?: throw IllegalArgumentException("Unknown sound id: $id")
        return master(entry.render(), entry.loop)
    }

    /** Wraps PCM as a canonical 44-byte-header RIFF/WAVE (PCM, mono, 16-bit, little-endian). */
    fun wav(pcm: ShortArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val dataBytes = pcm.size * 2
        val out = ByteArray(44 + dataBytes)
        var pos = 0
        fun text(s: String) = s.forEach { out[pos++] = it.code.toByte() }
        fun int16(v: Int) { out[pos++] = v.toByte(); out[pos++] = (v shr 8).toByte() }
        fun int32(v: Int) { int16(v and 0xFFFF); int16(v ushr 16) }
        text("RIFF"); int32(36 + dataBytes); text("WAVE")
        text("fmt "); int32(16); int16(1); int16(1); int32(sampleRate); int32(sampleRate * 2); int16(2); int16(16)
        text("data"); int32(dataBytes)
        for (s in pcm) int16(s.toInt())
        return out
    }
}

// ---------------------------------------------------------------------------------------------
// Core helpers
// ---------------------------------------------------------------------------------------------

private const val SR = Synth.SAMPLE_RATE
private const val TAU = 2 * PI
private const val PEAK = 0.891 // -1 dBFS

private class Entry(val sound: SynthSound, val loop: Boolean, val render: () -> DoubleArray)

private fun durationMs(samples: Int) = (samples * 1000.0 / SR).roundToLong()
private fun sec(seconds: Double) = (seconds * SR).roundToInt()
private fun hz(midi: Int) = 440.0 * 2.0.pow((midi - 69) / 12.0)

/** Linear ramp to zero over the last [fade] samples of an [n]-sample note. */
private fun fadeEnd(i: Int, n: Int, fade: Int) = if (i >= n - fade) (n - i).toDouble() / fade else 1.0

/** Soft-clips, removes DC, fades (one-shots only) and normalises to -1 dBFS. */
private fun master(x: DoubleArray, loop: Boolean): ShortArray {
    val peak = x.maxOfOrNull { abs(it) } ?: 0.0
    if (peak == 0.0) return ShortArray(x.size)
    val drive = 1.25
    val norm = 1 / tanh(drive)
    for (i in x.indices) x[i] = tanh(drive * x[i] / peak) * norm
    val mean = x.average()
    for (i in x.indices) x[i] -= mean
    if (!loop) fadeInOut(x, fadeIn = 0.0005, fadeOut = min(0.05, x.size * 0.1 / SR))
    val gain = PEAK / x.maxOf { abs(it) }
    return ShortArray(x.size) { (x[it] * gain * 32767).roundToInt().toShort() }
}

private fun fadeInOut(x: DoubleArray, fadeIn: Double, fadeOut: Double = fadeIn) {
    val a = max(1, sec(fadeIn))
    val b = max(1, sec(fadeOut))
    for (i in 0 until min(a, x.size)) x[i] *= i.toDouble() / a
    for (i in 0 until min(b, x.size)) x[x.size - 1 - i] *= i.toDouble() / b
}

/** An output buffer. With [wrap], writes past the end continue at the start (seamless loops). */
private class Bus(val size: Int, val wrap: Boolean) {
    val data = DoubleArray(size)
}

/** Adds [count] generated samples starting at [start]. The generator is always called in order. */
private inline fun Bus.write(start: Int, count: Int, gen: (Int) -> Double) {
    var p = if (wrap) start.mod(size) else start
    for (i in 0 until count) {
        val v = gen(i)
        if (!wrap && p >= size) return
        if (p >= 0) data[p] += v
        if (++p == size && wrap) p = 0
    }
}

// --- Oscillators (phase in [0, 1), dt = phase increment per sample) ---

private enum class Wave { SINE, TRIANGLE, SAW, SQUARE, PULSE }

/** PolyBLEP residual: removes the aliasing of a hard edge at phase 0. */
private fun blep(t: Double, dt: Double): Double = when {
    t < dt -> { val x = t / dt; x + x - x * x - 1 }
    t > 1 - dt -> { val x = (t - 1) / dt; x * x + x + x + 1 }
    else -> 0.0
}

private fun saw(p: Double, dt: Double) = 2 * p - 1 - blep(p, dt)

private fun pulse(p: Double, dt: Double, duty: Double = 0.5): Double =
    (if (p < duty) 1.0 else -1.0) + blep(p, dt) - blep((p + 1 - duty) % 1.0, dt) - (2 * duty - 1)

private fun triangle(p: Double) = 1 - 4 * abs(p - 0.5)

private fun osc(wave: Wave, p: Double, dt: Double) = when (wave) {
    Wave.SINE -> sin(TAU * p)
    Wave.TRIANGLE -> triangle(p)
    Wave.SAW -> saw(p, dt)
    Wave.SQUARE -> pulse(p, dt)
    Wave.PULSE -> pulse(p, dt, 0.25)
}

private fun Random.noise() = nextDouble(-1.0, 1.0)

// --- Envelopes ---

private fun envLevel(t: Double, a: Double, d: Double, s: Double) = when {
    t < a -> t / a
    t < a + d -> 1 - (1 - s) * (t - a) / d
    else -> s
}

/** Linear ADSR; the note is held for [gate] samples and reaches zero [r] seconds later. */
private fun adsr(i: Int, gate: Int, a: Double, d: Double, s: Double, r: Double): Double {
    if (i < gate) return envLevel(i.toDouble() / SR, a, d, s)
    val released = (i - gate).toDouble() / SR
    return max(0.0, envLevel(gate.toDouble() / SR, a, d, s) * (1 - released / r))
}

// --- Filters and effects (stateful, one sample at a time) ---

private fun interface Fx {
    fun tick(x: Double): Double
}

private class OnePole(cutoff: Double, private val high: Boolean = false) : Fx {
    private val a = 1 - exp(-TAU * cutoff / SR)
    private var y = 0.0
    override fun tick(x: Double): Double {
        y += a * (x - y)
        return if (high) x - y else y
    }
}

/** Topology-preserving state-variable filter (stable under fast cutoff sweeps). */
private class Svf(cutoff: Double = 1000.0, q: Double = 0.707) {
    private var ic1 = 0.0
    private var ic2 = 0.0
    private var k = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var a3 = 0.0
    private var low = 0.0
    private var band = 0.0

    init { set(cutoff, q) }

    fun set(cutoff: Double, q: Double) {
        val g = tan(PI * cutoff.coerceIn(10.0, SR * 0.45) / SR)
        k = 1 / q
        a1 = 1 / (1 + g * (g + k))
        a2 = g * a1
        a3 = g * a2
    }

    private fun tick(x: Double) {
        val v3 = x - ic2
        val v1 = a1 * ic1 + a2 * v3
        val v2 = ic2 + a2 * ic1 + a3 * v3
        ic1 = 2 * v1 - ic1
        ic2 = 2 * v2 - ic2
        band = v1
        low = v2
    }

    fun lp(x: Double): Double { tick(x); return low }
    fun bp(x: Double): Double { tick(x); return band }
    fun hp(x: Double): Double { tick(x); return x - k * band - low }
}

/** Feedback delay with a darkening filter in the loop. */
private class Echo(seconds: Double, private val feedback: Double, private val mix: Double, damp: Double = 3500.0) : Fx {
    private val line = DoubleArray(max(1, sec(seconds)))
    private val lp = OnePole(damp)
    private var p = 0
    override fun tick(x: Double): Double {
        val o = line[p]
        line[p] = x + lp.tick(o) * feedback
        if (++p == line.size) p = 0
        return x + o * mix
    }
}

/** Small Schroeder/Freeverb-style mono reverb: parallel damped combs into series allpasses. */
private class Reverb(
    size: Double = 1.0,
    private val mix: Double = 0.25,
    private val feedback: Double = 0.84,
    private val damp: Double = 0.3,
) : Fx {
    private val combs = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491).map { DoubleArray((it * size).roundToInt()) }.toTypedArray()
    private val combPos = IntArray(combs.size)
    private val combLp = DoubleArray(combs.size)
    private val allpasses = intArrayOf(556, 441, 341).map { DoubleArray(max(1, (it * size).roundToInt())) }.toTypedArray()
    private val apPos = IntArray(allpasses.size)

    override fun tick(x: Double): Double {
        val input = x * 0.05
        var s = 0.0
        for (c in combs.indices) {
            val buf = combs[c]
            val j = combPos[c]
            val o = buf[j]
            combLp[c] = o * (1 - damp) + combLp[c] * damp
            buf[j] = input + combLp[c] * feedback
            combPos[c] = if (j + 1 == buf.size) 0 else j + 1
            s += o
        }
        for (a in allpasses.indices) {
            val buf = allpasses[a]
            val j = apPos[a]
            val o = buf[j]
            buf[j] = s + o * 0.5
            s = o - s
            apPos[a] = if (j + 1 == buf.size) 0 else j + 1
        }
        return x + s * mix
    }
}

/** Runs [chain] over the buffer in place. For loops a warm-up pass first brings every effect to steady state. */
private fun DoubleArray.process(loop: Boolean, vararg chain: Fx): DoubleArray {
    if (chain.isEmpty()) return this
    if (loop) for (x in this) { var v = x; for (f in chain) v = f.tick(v) }
    for (i in indices) {
        var v = this[i]
        for (f in chain) v = f.tick(v)
        this[i] = v
    }
    return this
}

/** Adds [x] into [out] normalised to unit RMS, then scaled by [gain]; keeps stem balance predictable. */
private fun mixInto(out: DoubleArray, x: DoubleArray, gain: Double) {
    var sum = 0.0
    for (v in x) sum += v * v
    if (sum == 0.0) return
    val g = gain / sqrt(sum / x.size)
    for (i in out.indices) out[i] += x[i] * g
}

// --- Note names and sequences ---

private fun midi(name: String): Int {
    val pc = when (name[0]) {
        'C' -> 0; 'D' -> 2; 'E' -> 4; 'F' -> 5; 'G' -> 7; 'A' -> 9; 'B' -> 11
        else -> throw IllegalArgumentException("Bad note: $name")
    }
    val acc = when (name[1]) { '#' -> 1; 'b' -> -1; else -> 0 }
    val octave = name.substring(if (acc == 0) 1 else 2).toInt()
    return 12 * (octave + 1) + pc + acc
}

private fun notes(s: String) = s.trim().split(Regex("\\s+")).map(::midi)

private class Ev(val beat: Double, val beats: Double, val midi: Int)

/** Parses "E5:1.5 D5:.5 -:1 | C5:2" (note:beats, "-" = rest, length sticks until changed, "|" ignored). */
private fun seq(s: String, offset: Double = 0.0): List<Ev> {
    val out = mutableListOf<Ev>()
    var beat = offset
    var len = 1.0
    for (token in s.split(' ', '|').filter { it.isNotBlank() }) {
        val parts = token.split(':')
        if (parts.size > 1) len = parts[1].toDouble()
        if (parts[0] != "-") out += Ev(beat, len, midi(parts[0]))
        beat += len
    }
    return out
}

// --- Song timeline ---

private class Song(bpm: Int, val bars: Int, seed: Int) {
    val spb = SR * 60.0 / bpm // samples per beat
    val beatSec = 60.0 / bpm
    val n = length(bpm, bars)
    val out = DoubleArray(n)
    val rnd = Random(seed)

    fun at(beat: Double) = (beat * spb).roundToInt()

    inline fun eachBar(action: (bar: Int, beat: Double) -> Unit) {
        for (bar in 0 until bars) action(bar, bar * 4.0)
    }

    /** Renders one instrument into its own circular bus, runs its effects and mixes it in at [gain]. */
    fun stem(gain: Double, vararg fx: Fx, play: Bus.() -> Unit) {
        val bus = Bus(n, wrap = true).apply(play)
        bus.data.process(true, *fx)
        mixInto(out, bus.data, gain)
    }

    /** Sidechain-style pumping locked to the beat. */
    fun duck(x: DoubleArray, depth: Double, release: Double = 0.16) {
        for (i in x.indices) {
            val t = (i % spb) / SR
            x[i] *= 1 - depth * min(1.0, t / 0.004) * exp(-t / release)
        }
    }

    companion object {
        fun length(bpm: Int, bars: Int) = (bars * 4 * 60.0 * SR / bpm).roundToInt()
    }
}

// ---------------------------------------------------------------------------------------------
// Instruments
// ---------------------------------------------------------------------------------------------

private val DETUNE = doubleArrayOf(0.9965, 1.0, 1.0035)

/** Warm pad: three detuned saws per note through a low-pass, slow attack. */
private fun Bus.pad(at: Int, len: Int, chord: List<Int>, vel: Double, cutoff: Double = 1600.0, attack: Double = 0.4, release: Double = 1.0) {
    for ((k, m) in chord.withIndex()) {
        val f = hz(m)
        val dt = DoubleArray(3) { f * DETUNE[it] / SR }
        val ph = doubleArrayOf(0.13 * k, 0.41, 0.77)
        val lp = Svf(cutoff, 0.6)
        write(at, len + sec(release)) { i ->
            var s = 0.0
            for (v in 0..2) {
                s += saw(ph[v], dt[v])
                ph[v] += dt[v]
                if (ph[v] >= 1) ph[v] -= 1
            }
            lp.lp(s) * adsr(i, len, attack, 0.6, 0.8, release) * vel / 3
        }
    }
}

/** Rhodes-like electric piano: 1:1 FM with a decaying index plus a short tine. */
private fun Bus.epiano(at: Int, len: Int, midi: Int, vel: Double) {
    val w = TAU * hz(midi) / SR
    val release = 0.35
    write(at, len + sec(release)) { i ->
        val t = i.toDouble() / SR
        val index = (0.4 + 1.2 * vel) * exp(-t * 5) + 0.2
        val tone = sin(w * i + index * sin(w * i))
        val tine = sin(w * 7 * i) * exp(-t * 40) * 0.15 * vel
        (tone + tine) * exp(-t * 1.2) * adsr(i, len, 0.002, 0.05, 1.0, release) * vel
    }
}

private fun Bus.bass(at: Int, len: Int, midi: Int, vel: Double, cutoff: Double = 600.0, grit: Double = 0.3, release: Double = 0.06) {
    val dt = hz(midi) / SR
    val lp = Svf(cutoff, 0.8)
    var p = 0.0
    write(at, len + sec(release)) { i ->
        val v = sin(TAU * p) + grit * saw(p, dt)
        p += dt
        if (p >= 1) p -= 1
        lp.lp(v) * adsr(i, len, 0.004, 0.25, 0.7, release) * vel
    }
}

/** General mono synth voice with optional delayed vibrato ([vibrato] = pitch ratio depth). */
private fun Bus.lead(
    at: Int, len: Int, midi: Int, vel: Double, wave: Wave,
    cutoff: Double = 3000.0, attack: Double = 0.02, decay: Double = 0.2, sustain: Double = 0.7,
    release: Double = 0.15, vibrato: Double = 0.0,
) {
    val f = hz(midi)
    val lp = Svf(cutoff, 0.8)
    var p = 0.0
    write(at, len + sec(release)) { i ->
        val t = i.toDouble() / SR
        val dt = f * (1 + vibrato * min(1.0, t / 0.3) * sin(TAU * 5.2 * t)) / SR
        val v = osc(wave, p, dt)
        p += dt
        if (p >= 1) p -= 1
        lp.lp(v) * adsr(i, len, attack, decay, sustain, release) * vel
    }
}

/** Karplus-Strong plucked string. */
private fun Bus.pluck(at: Int, midi: Int, vel: Double, rnd: Random, decay: Double = 0.996, bright: Double = 0.5, seconds: Double = 2.0) {
    val period = max(2, (SR / hz(midi) - 0.5).roundToInt())
    val line = DoubleArray(period) { rnd.noise() }
    var y = 0.0
    for (k in line.indices) { y += bright * (line[k] - y); line[k] = y }
    val mean = line.average()
    for (k in line.indices) line[k] -= mean
    val n = sec(seconds)
    val fade = sec(0.05)
    var j = 0
    write(at, n) { i ->
        val o = line[j]
        val next = if (j + 1 == period) 0 else j + 1
        line[j] = decay * 0.5 * (o + line[next])
        j = next
        o * vel * min(1.0, i / 40.0) * fadeEnd(i, n, fade)
    }
}

/** Additive voice of exponentially decaying partials (recursive sine oscillators, cheap). */
private fun Bus.partials(
    at: Int, f: Double, ratios: DoubleArray, amps: DoubleArray, decays: DoubleArray, vel: Double,
    total: Int, gate: Int = Int.MAX_VALUE, damper: Double = 0.1,
) {
    val count = ratios.size
    val c = DoubleArray(count)
    val y1 = DoubleArray(count)
    val y2 = DoubleArray(count)
    val amp = DoubleArray(count)
    val k = DoubleArray(count)
    for (j in 0 until count) {
        val w = TAU * f * ratios[j] / SR
        if (f * ratios[j] >= SR * 0.45) continue
        c[j] = 2 * cos(w)
        y1[j] = -sin(w)
        y2[j] = -sin(2 * w)
        amp[j] = amps[j] * vel
        k[j] = exp(-1 / (decays[j] * SR))
    }
    val damp = exp(-1 / (damper * SR))
    val fade = sec(0.02)
    var g = 1.0
    write(at, total) { i ->
        var s = 0.0
        for (j in 0 until count) {
            val y = c[j] * y1[j] - y2[j]
            y2[j] = y1[j]
            y1[j] = y
            s += y * amp[j]
            amp[j] *= k[j]
        }
        if (i >= gate) g *= damp
        s * g * min(1.0, i / 44.0) * fadeEnd(i, total, fade)
    }
}

private fun Bus.piano(at: Int, len: Int, midi: Int, vel: Double) {
    val f = hz(midi)
    val scale = (262.0 / f).pow(0.35)
    val ratios = DoubleArray(7) { val h = it + 1.0; h * sqrt(1 + 0.00035 * h * h) }
    val amps = DoubleArray(7) { if (it == 0) 1.0 else (0.35 + 0.65 * vel) / (it + 1.0).pow(1.3) }
    val decays = DoubleArray(7) { 2.8 * scale / (1 + 0.7 * it) }
    partials(at, f, ratios, amps, decays, vel, len + sec(0.5), gate = len, damper = 0.12)
}

private val GLOCK_RATIOS = doubleArrayOf(1.0, 2.76, 5.4, 8.93)
private val GLOCK_AMPS = doubleArrayOf(1.0, 0.4, 0.2, 0.08)
private val GLOCK_DECAYS = doubleArrayOf(1.4, 0.5, 0.25, 0.12)

private fun Bus.glock(at: Int, midi: Int, vel: Double) =
    partials(at, hz(midi), GLOCK_RATIOS, GLOCK_AMPS, GLOCK_DECAYS, vel, sec(2.5))

private val MARIMBA_RATIOS = doubleArrayOf(1.0, 3.99, 9.87)
private val MARIMBA_AMPS = doubleArrayOf(1.0, 0.25, 0.06)
private val MARIMBA_DECAYS = doubleArrayOf(0.45, 0.1, 0.03)

private fun Bus.marimba(at: Int, midi: Int, vel: Double) =
    partials(at, hz(midi), MARIMBA_RATIOS, MARIMBA_AMPS, MARIMBA_DECAYS, vel, sec(1.2))

// --- Drums ---

private fun Bus.kick(at: Int, vel: Double, rnd: Random, tone: Double = 50.0, punch: Double = 1.0, decay: Double = 0.3) {
    val n = sec(decay * 5)
    var ph = 0.0
    write(at, n) { i ->
        val t = i.toDouble() / SR
        ph += (tone + 120.0 * punch * exp(-t / 0.035)) / SR
        val body = sin(TAU * ph) * exp(-t / decay)
        val click = if (i < 90) rnd.noise() * (1 - i / 90.0) * 0.2 * punch else 0.0
        (body + click) * vel * fadeEnd(i, n, n / 5)
    }
}

private fun Bus.snare(at: Int, vel: Double, rnd: Random, tone: Double = 190.0, decay: Double = 0.14) {
    val n = sec(decay * 5)
    val hp = Svf(1800.0, 0.7)
    var ph = 0.0
    write(at, n) { i ->
        val t = i.toDouble() / SR
        ph += tone * (1 + 0.4 * exp(-t / 0.01)) / SR
        val body = sin(TAU * ph) * exp(-t / 0.05) * 0.6
        val noise = hp.hp(rnd.noise()) * exp(-t / decay)
        (body + noise) * vel * min(1.0, i / 20.0) * fadeEnd(i, n, n / 5)
    }
}

private fun Bus.hat(at: Int, vel: Double, rnd: Random, decay: Double = 0.04) {
    val n = sec(decay * 6)
    val hp = Svf(8000.0, 0.8)
    write(at, n) { i ->
        hp.hp(rnd.noise()) * exp(-i.toDouble() / SR / decay) * vel * min(1.0, i / 20.0) * fadeEnd(i, n, n / 5)
    }
}

private fun Bus.clap(at: Int, vel: Double, rnd: Random) {
    val n = sec(0.45)
    val bp = Svf(1300.0, 1.2)
    write(at, n) { i ->
        val t = i.toDouble() / SR
        val env = if (t < 0.033) exp(-(t % 0.011) / 0.004) else exp(-(t - 0.033) / 0.11)
        bp.bp(rnd.noise()) * env * vel * fadeEnd(i, n, n / 5)
    }
}

private fun Bus.shaker(at: Int, vel: Double, rnd: Random) {
    val n = sec(0.2)
    val hp = Svf(6000.0, 0.7)
    write(at, n) { i ->
        val t = i.toDouble() / SR
        val env = if (t < 0.008) t / 0.008 else exp(-(t - 0.008) / 0.04)
        hp.hp(rnd.noise()) * env * vel * fadeEnd(i, n, n / 5)
    }
}

/** Big low drum (taiko / floor tom). */
private fun Bus.tom(at: Int, freq: Double, vel: Double, rnd: Random, decay: Double = 0.5) {
    val n = sec(decay * 5)
    val lp = Svf(700.0, 0.7)
    var ph = 0.0
    write(at, n) { i ->
        val t = i.toDouble() / SR
        ph += freq * (1 + 0.6 * exp(-t / 0.04)) / SR
        val body = sin(TAU * ph) * exp(-t / decay)
        val thump = lp.lp(rnd.noise()) * exp(-t / 0.03) * 0.8
        (body + thump) * vel * min(1.0, i / 20.0) * fadeEnd(i, n, n / 5)
    }
}

/** 8-bit style sample-and-hold noise. */
private fun Bus.chipNoise(at: Int, vel: Double, rnd: Random, decay: Double, holdHz: Double) {
    val hold = max(1, (SR / holdHz).roundToInt())
    val n = sec(decay * 5)
    var v = 0.0
    write(at, n) { i ->
        if (i % hold == 0) v = if (rnd.nextBoolean()) 1.0 else -1.0
        v * exp(-i.toDouble() / SR / decay) * vel * min(1.0, i / 10.0) * fadeEnd(i, n, n / 5)
    }
}

/** Typewriter key: bright strike, body knock, and a softer type-bar return. */
private fun Bus.typeKey(at: Int, vel: Double, rnd: Random) {
    for ((offset, level) in listOf(0.0 to 1.0, 0.022 to 0.35)) {
        val n = sec(0.06)
        val hp = Svf(2500.0, 0.7)
        val bp = Svf(1200.0, 3.0)
        write(at + sec(offset), n) { i ->
            val t = i.toDouble() / SR
            val w = rnd.noise()
            val strike = hp.hp(w) * exp(-t / 0.003) + 0.6 * bp.bp(w) * exp(-t / 0.012)
            (strike + 0.4 * sin(TAU * 180 * t) * exp(-t / 0.01)) * vel * level * min(1.0, i / 10.0) * fadeEnd(i, n, 100)
        }
    }
}

/** Heart sound: a saturated low sine thump. */
private fun Bus.thump(at: Int, vel: Double, freq: Double) {
    val n = sec(0.35)
    var ph = 0.0
    write(at, n) { i ->
        val t = i.toDouble() / SR
        ph += freq * (1 + 0.5 * exp(-t / 0.02)) / SR
        val env = min(1.0, t / 0.006) * exp(-t / 0.07)
        tanh(2.5 * sin(TAU * ph) * env) / tanh(2.5) * vel * fadeEnd(i, n, n / 5)
    }
}

// ---------------------------------------------------------------------------------------------
// Sound effects
// ---------------------------------------------------------------------------------------------

private fun sfx(id: String, name: String, category: String, ms: Int, seed: Int, body: Bus.(Random) -> Unit): Entry {
    val n = ms * SR / 1000
    return Entry(SynthSound("sfx_$id", name, category, durationMs(n)), loop = false) {
        Bus(n, wrap = false).apply { body(Random(seed)) }.data
    }
}

private fun sfxEntries(): List<Entry> = listOf(
    sfx("whoosh", "Whoosh", "Transitions", 900, 101) { rnd ->
        val bp = Svf()
        val lp = Svf(400.0, 0.7)
        write(0, size) { i ->
            val shape = sin(PI * (i.toDouble() / size).pow(0.8)).pow(2)
            bp.set(250.0 + 2600.0 * shape, 1.4)
            val w = rnd.noise()
            (bp.bp(w) + 0.5 * lp.lp(w)) * shape
        }
    },
    sfx("swoosh_up", "Swoosh Up", "Transitions", 700, 102) { rnd ->
        val bp = Svf()
        var ph = 0.0
        write(0, size) { i ->
            val x = i.toDouble() / size
            bp.set(300.0 * 18.0.pow(x), 1.8)
            ph += 180.0 * 8.0.pow(x) / SR
            (bp.bp(rnd.noise()) + 0.12 * sin(TAU * ph)) * x.pow(1.6) * min(1.0, (1 - x) / 0.12)
        }
    },
    sfx("swoosh_down", "Swoosh Down", "Transitions", 700, 103) { rnd ->
        val bp = Svf()
        var ph = 0.0
        write(0, size) { i ->
            val x = i.toDouble() / size
            bp.set(5400.0 / 18.0.pow(x), 1.8)
            ph += 1440.0 / 8.0.pow(x) / SR
            (bp.bp(rnd.noise()) + 0.12 * sin(TAU * ph)) * (1 - x).pow(1.6) * min(1.0, x / 0.06)
        }
    },
    sfx("pop", "Pop", "Cartoon", 150, 104) { rnd ->
        val hp = Svf(3000.0, 0.7)
        var ph = 0.0
        write(0, size) { i ->
            val t = i.toDouble() / SR
            ph += (250.0 + 900.0 * exp(-t / 0.012)) / SR
            sin(TAU * ph) * exp(-t / 0.035) + hp.hp(rnd.noise()) * exp(-t / 0.002) * 0.2
        }
    },
    sfx("click", "Click", "UI", 100, 105) { rnd ->
        val hp = Svf(3000.0, 0.7)
        write(0, size) { i ->
            val t = i.toDouble() / SR
            hp.hp(rnd.noise()) * exp(-t / 0.0015) + 0.6 * sin(TAU * 1800 * t) * exp(-t / 0.004)
        }
    },
    sfx("ding", "Ding", "UI", 1500, 106) { _ ->
        partials(
            0, 1318.51, doubleArrayOf(1.0, 2.0, 3.01, 4.2), doubleArrayOf(1.0, 0.35, 0.15, 0.06),
            doubleArrayOf(0.9, 0.45, 0.25, 0.12), 1.0, size,
        )
    },
    sfx("bell", "Bell", "UI", 3000, 107) { _ ->
        partials(
            0, 392.0,
            doubleArrayOf(0.5, 1.0, 1.183, 1.506, 2.0, 2.514, 2.662, 3.011, 4.166),
            doubleArrayOf(0.35, 1.0, 0.6, 0.4, 0.5, 0.25, 0.2, 0.2, 0.1),
            doubleArrayOf(2.5, 2.0, 1.6, 1.3, 1.2, 0.8, 0.7, 0.6, 0.4), 1.0, size,
        )
    },
    sfx("coin", "Coin", "Cartoon", 600, 108) { _ ->
        val lp = Svf(7000.0, 0.7)
        var p = 0.0
        write(0, size) { i ->
            val t = i.toDouble() / SR
            val dt = (if (t < 0.075) 987.77 else 1318.51) / SR
            val v = pulse(p, dt)
            p += dt
            if (p >= 1) p -= 1
            lp.lp(v) * if (t < 0.075) 0.8 else exp(-(t - 0.075) / 0.16)
        }
    },
    sfx("laser", "Laser", "Cartoon", 400, 109) { _ ->
        val lp = Svf(3500.0, 2.0)
        var p = 0.0
        write(0, size) { i ->
            val t = i.toDouble() / SR
            val dt = (180.0 + 1700.0 * exp(-t / 0.07)) / SR
            val v = 0.6 * pulse(p, dt) + 0.4 * saw(p, dt)
            p += dt
            if (p >= 1) p -= 1
            lp.lp(v) * exp(-t / 0.14) * min(1.0, t / 0.002)
        }
    },
    sfx("magic_chime", "Magic Chime", "Cartoon", 2000, 110) { rnd ->
        notes("C6 E6 G6 B6 D7 G7").forEachIndexed { k, m -> glock(sec(0.07 * k), m, 0.6 + 0.08 * k) }
        repeat(40) { hat(sec(rnd.nextDouble(0.0, 0.9)), rnd.nextDouble(0.05, 0.2), rnd, decay = 0.03) }
        data.process(false, Echo(0.12, 0.35, 0.35), Reverb(0.8, 0.35))
    },
    sfx("error_buzz", "Error Buzz", "UI", 500, 111) { _ ->
        for ((start, end) in listOf(0.0 to 0.18, 0.24 to 0.44)) {
            val n = sec(end - start)
            val freqs = doubleArrayOf(110.0, 116.5)
            val ph = doubleArrayOf(0.0, 0.3)
            val lp = Svf(2200.0, 0.8)
            write(sec(start), n) { i ->
                var v = 0.0
                for (k in 0..1) {
                    val dt = freqs[k] / SR
                    v += pulse(ph[k], dt)
                    ph[k] += dt
                    if (ph[k] >= 1) ph[k] -= 1
                }
                lp.lp(v * 0.5) * min(1.0, i / 220.0) * min(1.0, (n - i) / 220.0)
            }
        }
    },
    sfx("camera_shutter", "Camera Shutter", "UI", 350, 112) { rnd ->
        for ((t0, fc, vel) in listOf(Triple(0.0, 3200.0, 1.0), Triple(0.11, 2100.0, 0.7))) {
            val n = sec(0.12)
            val bp = Svf(fc, 2.5)
            write(sec(t0), n) { i ->
                val t = i.toDouble() / SR
                val snap = bp.bp(rnd.noise()) * exp(-t / 0.006)
                val body = 0.5 * sin(TAU * 140 * t) * exp(-t / 0.018)
                (snap + body) * vel * min(1.0, i / 10.0) * fadeEnd(i, n, 200)
            }
        }
    },
    sfx("typewriter", "Typewriter", "UI", 1600, 113) { rnd ->
        var t = 0.02
        repeat(8) {
            typeKey(sec(t), rnd.nextDouble(0.7, 1.0), rnd)
            t += rnd.nextDouble(0.09, 0.15)
        }
        partials(sec(1.2), 2637.0, doubleArrayOf(1.0, 2.4), doubleArrayOf(1.0, 0.2), doubleArrayOf(0.35, 0.1), 0.5, sec(0.4))
    },
    sfx("kick", "Kick", "Percussion", 500, 114) { rnd -> kick(0, 1.0, rnd, tone = 48.0, punch = 1.2, decay = 0.09) },
    sfx("snare", "Snare", "Percussion", 400, 115) { rnd -> snare(0, 1.0, rnd, decay = 0.07) },
    sfx("clap", "Clap", "Percussion", 400, 116) { rnd -> clap(0, 1.0, rnd) },
    sfx("heartbeat", "Heartbeat", "Percussion", 2000, 117) { _ ->
        for (beat in listOf(0.05, 1.05)) {
            thump(sec(beat), 1.0, 58.0)
            thump(sec(beat + 0.28), 0.7, 66.0)
        }
    },
    sfx("applause", "Applause", "Crowd", 3000, 118) { rnd ->
        repeat(700) {
            val t0 = rnd.nextDouble(0.0, 2.95)
            val gain = min(1.0, t0 / 0.25) * min(1.0, (3.0 - t0) / 1.2) * rnd.nextDouble(0.3, 1.0)
            val bp = Svf(rnd.nextDouble(800.0, 2600.0), 1.3)
            val n = sec(0.03)
            write(sec(t0), n) { i -> bp.bp(rnd.noise()) * exp(-i.toDouble() / SR / 0.006) * gain * fadeEnd(i, n, 50) }
        }
    },
    sfx("rain", "Rain", "Nature", 4000, 119) { rnd ->
        val hp = OnePole(500.0, high = true)
        val lp = OnePole(7000.0)
        val rumble = OnePole(180.0)
        write(0, size) { _ ->
            val w = rnd.noise()
            0.35 * lp.tick(hp.tick(w)) + 0.6 * rumble.tick(w)
        }
        repeat(600) {
            val f = rnd.nextDouble(1800.0, 4500.0)
            val amp = rnd.nextDouble(0.05, 0.3)
            val n = sec(0.015)
            write(sec(rnd.nextDouble(0.0, 3.98)), n) { i ->
                val t = i.toDouble() / SR
                sin(TAU * f * t * (1 + 10 * t)) * exp(-t / 0.003) * amp
            }
        }
        fadeInOut(data, 0.4)
    },
    sfx("wind", "Wind", "Nature", 4000, 120) { rnd ->
        val low = Svf()
        val high = Svf()
        write(0, size) { i ->
            val t = i.toDouble() / SR
            val w = rnd.noise()
            val gust = 0.55 + 0.3 * sin(TAU * 0.31 * t + 0.5) + 0.15 * sin(TAU * 0.83 * t)
            low.set(350.0 + 300.0 * gust, 2.5)
            high.set(1400.0 + 600.0 * sin(TAU * 0.21 * t), 6.0)
            (low.bp(w) + 0.25 * high.bp(w)) * gust
        }
        fadeInOut(data, 0.5)
    },
)

// ---------------------------------------------------------------------------------------------
// Music beds (whole bars; everything wraps so the end flows into the start)
// ---------------------------------------------------------------------------------------------

private fun music(id: String, name: String, category: String, bpm: Int, bars: Int, seed: Int, compose: Song.() -> Unit): Entry {
    val n = Song.length(bpm, bars)
    return Entry(SynthSound("music_$id", name, category, durationMs(n)), loop = true) {
        Song(bpm, bars, seed).apply(compose).out
    }
}

private fun musicEntries(): List<Entry> = listOf(
    // D major lo-fi: Dmaj9 - Bm7 - Gmaj7 - A7 (I-vi-IV-V), swung hats, e-piano.
    music("chill_sunset", "Chill Sunset", "Chill", bpm = 84, bars = 12, seed = 11) {
        val chords = listOf(notes("F#3 A3 C#4 E4"), notes("F#3 A3 B3 D4"), notes("F#3 G3 B3 D4"), notes("G3 A3 C#4 E4"))
        val roots = notes("D2 B1 G1 A1")
        stem(0.55, OnePole(4200.0), Reverb(0.9, 0.35)) {
            eachBar { bar, b ->
                for ((hit, len) in listOf(0.0 to 2.3, 2.5 to 1.4)) {
                    chords[bar % 4].forEachIndexed { k, m -> epiano(at(b + hit) + k * sec(0.015), at(len), m, 0.55 - 0.05 * k) }
                }
            }
        }
        stem(0.5) {
            eachBar { bar, b ->
                bass(at(b), at(2.2), roots[bar % 4], 1.0, cutoff = 420.0, grit = 0.25)
                bass(at(b + 2.5), at(1.2), roots[bar % 4] + 7, 0.8, cutoff = 420.0, grit = 0.25)
            }
        }
        stem(0.45, OnePole(8000.0), Reverb(0.6, 0.15)) {
            eachBar { _, b ->
                kick(at(b), 1.0, rnd, decay = 0.25)
                kick(at(b + 2.5), 0.8, rnd, decay = 0.25)
                snare(at(b + 1), 0.6, rnd, decay = 0.18)
                snare(at(b + 3), 0.6, rnd, decay = 0.18)
                for (h in 0 until 8) hat(at(b + h * 0.5 + if (h % 2 == 1) 0.08 else 0.0), if (h % 2 == 0) 0.35 else 0.22, rnd)
            }
        }
        stem(0.35, Echo(beatSec * 0.75, 0.35, 0.35), Reverb(1.0, 0.3)) {
            val a = "A4:1.5 F#4:.5 E4:1 D4:1 | -:.5 F#4:.5 A4:.5 B4:1.5 A4:1 | D5:1.5 B4:.5 A4:1 F#4:1 | E4:2 -:2"
            val b = "A4:1.5 B4:.5 A4:1 F#4:1 | E4:1 F#4:.5 A4:1.5 -:1 | D5:1 E5:1 D5:.5 B4:1.5 | A4:3 -:1"
            for (e in seq(a, 16.0) + seq(b, 32.0)) {
                lead(at(e.beat), at(e.beats * 0.9), e.midi, 0.8, Wave.TRIANGLE, cutoff = 2400.0, attack = 0.03, vibrato = 0.004)
            }
        }
    },

    // A minor synthwave: Am - F - C - G, pumping pad, octave bass, dotted-eighth arp.
    music("neon_drive", "Neon Drive", "Retro", bpm = 105, bars = 16, seed = 22) {
        val chords = listOf(notes("A3 C4 E4"), notes("A3 C4 F4"), notes("G3 C4 E4"), notes("G3 B3 D4"))
        val roots = notes("A1 F1 C2 G1")
        stem(0.45, Reverb(1.1, 0.3)) {
            eachBar { bar, b -> pad(at(b), at(4.0), chords[bar % 4], 1.0, cutoff = 1500.0, attack = 0.15, release = 0.5) }
            duck(data, 0.55)
        }
        stem(0.6) {
            eachBar { bar, b ->
                val r = roots[bar % 4]
                for (s in 0 until 8) bass(at(b + s * 0.5), at(0.42), if (s % 2 == 0) r else r + 12, 0.9, cutoff = 900.0, grit = 0.8, release = 0.03)
            }
            duck(data, 0.3)
        }
        stem(0.3, Echo(beatSec * 0.75, 0.4, 0.45), Reverb(1.0, 0.2)) {
            eachBar { bar, b ->
                if (bar < 4) return@eachBar
                val c = chords[bar % 4]
                val up = c.map { it + 12 } + (c[0] + 24)
                for (s in 0 until 16) {
                    lead(at(b + s * 0.25), at(0.2), up[s % 4], 0.7, Wave.SAW, cutoff = 2800.0, attack = 0.003, decay = 0.12, sustain = 0.25, release = 0.06)
                }
            }
        }
        stem(0.4, Echo(beatSec * 0.75, 0.3, 0.3), Reverb(1.2, 0.3)) {
            val a = "E5:1.5 D5:.5 C5:1 D5:1 | C5:1.5 A4:.5 A4:2 | G4:1 C5:1 E5:1 G5:1 | D5:3 B4:1"
            val b = "E5:1.5 D5:.5 C5:1 E5:1 | F5:1.5 E5:.5 C5:2 | E5:1 G5:1 E5:1 C5:1 | D5:2 B4:1 G4:1"
            for (e in seq(a, 32.0) + seq(b, 48.0)) {
                lead(at(e.beat), at(e.beats * 0.95), e.midi, 0.8, Wave.SAW, cutoff = 2200.0, attack = 0.02, decay = 0.3, sustain = 0.7, release = 0.2, vibrato = 0.005)
            }
        }
        stem(0.5, OnePole(9000.0)) {
            eachBar { _, b ->
                for (q in 0 until 4) kick(at(b + q), 1.0, rnd)
                for (h in 0 until 8) hat(at(b + h * 0.5), if (h % 2 == 1) 0.4 else 0.2, rnd)
            }
        }
        stem(0.35, Reverb(1.4, 0.45, feedback = 0.8)) {
            eachBar { bar, b ->
                snare(at(b + 1), 0.9, rnd)
                snare(at(b + 3), 0.9, rnd)
                if (bar == bars - 1) listOf(3.25, 3.5, 3.75).forEachIndexed { k, x -> snare(at(b + x), 0.4 + 0.15 * k, rnd) }
            }
        }
    },

    // G major fingerpicked guitar: G - D - Em - C, whistled melody, shaker.
    music("morning_coffee", "Morning Coffee", "Acoustic", bpm = 90, bars = 12, seed = 33) {
        val shapes = listOf(notes("G2 D3 G3 B3 D4"), notes("D3 A3 D4 F#4 A4"), notes("E2 B2 E3 G3 B3"), notes("C3 G3 C4 E4 G4"))
        val roots = notes("G2 D2 E2 C2")
        val pick = intArrayOf(0, 2, 3, 4, 1, 3, 4, 3)
        stem(0.6, Reverb(0.8, 0.2)) {
            eachBar { bar, b ->
                val s = shapes[bar % 4]
                for (k in 0 until 8) pluck(at(b + k * 0.5), s[pick[k]], if (k == 0) 0.9 else 0.6, rnd, decay = 0.997, bright = 0.45)
            }
        }
        stem(0.4) {
            eachBar { bar, b ->
                bass(at(b), at(1.8), roots[bar % 4], 1.0, cutoff = 500.0, grit = 0.15)
                bass(at(b + 2), at(1.8), roots[bar % 4] + 7, 0.8, cutoff = 500.0, grit = 0.15)
            }
        }
        stem(0.3, Echo(beatSec * 0.75, 0.25, 0.25), Reverb(1.0, 0.3)) {
            val a = "B4:1 D5:1 G5:1.5 F#5:.5 | E5:1 D5:1 A4:2 | B4:1 G4:1 E5:1.5 D5:.5 | C5:1 E5:1 D5:2"
            val b = "B4:1 D5:1 G5:1 A5:1 | F#5:1.5 E5:.5 D5:2 | E5:1 D5:1 B4:1 G4:1 | A4:2 B4:1 D5:1"
            for (e in seq(a, 16.0) + seq(b, 32.0)) {
                lead(at(e.beat), at(e.beats * 0.9), e.midi, 0.8, Wave.SINE, cutoff = 4000.0, attack = 0.04, sustain = 0.8, release = 0.12, vibrato = 0.006)
            }
        }
        stem(0.3, Reverb(0.5, 0.1)) {
            eachBar { _, b ->
                for (k in 0 until 8) shaker(at(b + k * 0.5), if (k % 2 == 1) 0.5 else 0.3, rnd)
                kick(at(b), 0.6, rnd, tone = 55.0, punch = 0.6, decay = 0.2)
                kick(at(b + 2), 0.5, rnd, tone = 55.0, punch = 0.6, decay = 0.2)
                snare(at(b + 1), 0.3, rnd, tone = 330.0, decay = 0.06)
                snare(at(b + 3), 0.3, rnd, tone = 330.0, decay = 0.06)
            }
        }
    },

    // D minor trailer bed: Dm - Bb - F - C, strings, taiko, ostinato, brass line, riser into the loop.
    music("epic_rise", "Epic Rise", "Cinematic", bpm = 80, bars = 12, seed = 44) {
        val chords = listOf(notes("D3 A3 D4 F4"), notes("D3 F3 Bb3 D4"), notes("C3 F3 A3 C4"), notes("C3 E3 G3 C4"))
        val roots = notes("D2 Bb1 F1 C2")
        stem(0.55, Reverb(1.5, 0.4, feedback = 0.86)) {
            eachBar { bar, b ->
                val cutoff = 900.0 + 450.0 * (bar / 4)
                pad(at(b), at(4.0), chords[bar % 4], 1.0, cutoff = cutoff, attack = 0.6, release = 1.2)
                pad(at(b), at(4.0), listOf(roots[bar % 4], roots[bar % 4] + 12), 0.9, cutoff = 500.0, attack = 0.3, release = 1.0)
            }
        }
        stem(0.3, Reverb(1.2, 0.3)) {
            val pattern = intArrayOf(0, 0, 7, 0, 12, 0, 7, 0)
            eachBar { bar, b ->
                if (bar < 4) return@eachBar
                for (s in 0 until 16) {
                    lead(at(b + s * 0.25), at(0.2), roots[bar % 4] + 12 + pattern[s % 8], 0.8, Wave.SAW, cutoff = 1800.0, attack = 0.005, decay = 0.08, sustain = 0.2, release = 0.05)
                }
            }
        }
        stem(0.4, Reverb(1.5, 0.35)) {
            val melody = "D5:2 A4:1.5 D5:.5 | F5:2 D5:1 Bb4:1 | C5:2 F5:1 A5:1 | G5:3 E5:1"
            for (e in seq(melody, 32.0)) {
                for (octave in listOf(0, -12)) {
                    lead(at(e.beat), at(e.beats * 0.95), e.midi + octave, if (octave == 0) 0.8 else 0.5, Wave.SAW, cutoff = 1600.0, attack = 0.08, decay = 0.3, sustain = 0.8, release = 0.3, vibrato = 0.004)
                }
            }
        }
        stem(0.6, Reverb(1.6, 0.35, feedback = 0.85)) {
            eachBar { bar, b ->
                if (bar % 4 == 0) {
                    tom(at(b), 45.0, 1.0, rnd, decay = 0.9)
                    kick(at(b), 1.0, rnd, tone = 40.0)
                }
                for ((x, v) in listOf(0.0 to 0.9, 1.5 to 0.6, 2.0 to 0.8, 3.0 to 0.7, 3.5 to 0.6)) tom(at(b + x), 80.0, v, rnd, decay = 0.35)
            }
        }
        stem(0.15, Reverb(1.2, 0.3)) {
            val start = at((bars - 1) * 4.0)
            val len = n - start
            val bp = Svf()
            val fade = sec(0.02)
            write(start, len) { i ->
                val x = i.toDouble() / len
                bp.set(200.0 * 30.0.pow(x), 2.0)
                bp.bp(rnd.noise()) * x * x * fadeEnd(i, len, fade)
            }
        }
    },

    // C major ambient: slow pads Cmaj9 - Am9 - Fmaj7#11 - Gsus, sub drone, sparse echoing bells.
    music("deep_space", "Deep Space", "Ambient", bpm = 70, bars = 8, seed = 55) {
        val chords = listOf(notes("C3 G3 B3 D4 E4"), notes("A2 E3 G3 B3 C4"), notes("F2 C3 E3 A3 B3"), notes("G2 D3 G3 A3 D4"))
        val roots = notes("C2 A1 F1 G1")
        stem(0.6, Reverb(1.6, 0.5, feedback = 0.88, damp = 0.4)) {
            for (k in 0 until 4) pad(at(k * 8.0), at(8.0), chords[k], 1.0, cutoff = 1000.0, attack = 2.0, release = 3.0)
        }
        stem(0.3) {
            for (k in 0 until 4) lead(at(k * 8.0), at(8.0), roots[k], 1.0, Wave.SINE, cutoff = 400.0, attack = 1.5, decay = 0.1, sustain = 1.0, release = 2.5)
        }
        stem(0.25, Echo(beatSec * 1.5, 0.5, 0.5), Reverb(1.6, 0.5)) {
            val scale = notes("C5 D5 E5 G5 A5 C6 D6 E6")
            val steps = doubleArrayOf(1.0, 1.5, 2.0)
            var beat = 0.0
            while (beat < bars * 4.0) {
                if (rnd.nextDouble() < 0.6) glock(at(beat), scale[rnd.nextInt(scale.size)], rnd.nextDouble(0.5, 0.8))
                beat += steps[rnd.nextInt(steps.size)]
            }
        }
        stem(0.12) {
            val bp = Svf()
            val warm = sec(0.5) // filter warm-up so the noise band has no cold start at the seam
            write(-warm, n + warm) { j ->
                val phase = TAU * 2 * (j - warm) / n // two gusts per loop
                bp.set(600.0 + 400.0 * sin(phase), 3.0)
                val v = bp.bp(rnd.noise()) * (0.6 + 0.4 * sin(phase + 1.0))
                if (j < warm) 0.0 else v
            }
        }
    },

    // C major chiptune: C - G - Am - F, square lead, pulse arps, triangle bass, noise drums.
    music("8bit_adventure", "8-Bit Adventure", "Retro", bpm = 126, bars = 16, seed = 66) {
        val chords = listOf(notes("C4 E4 G4"), notes("B3 D4 G4"), notes("C4 E4 A4"), notes("C4 F4 A4"))
        val roots = notes("C3 G2 A2 F2")
        val melody = "E5:.5 G5:.5 C6:1 G5:.5 E5:.5 G5:1 | D5:.5 G5:.5 B5:1 A5:.5 G5:.5 D5:1 | " +
            "C5:.5 E5:.5 A5:1 G5:.5 E5:.5 C5:.5 E5:.5 | F5:1 E5:.5 D5:.5 C5:2 | " +
            "E5:.5 E5:.5 G5:.5 E5:.5 C6:1 B5:1 | B5:.5 A5:.5 G5:.5 A5:.5 B5:1 D6:1 | " +
            "C6:1 B5:.5 A5:.5 E5:1 A5:1 | F5:.5 A5:.5 C6:.5 A5:.5 G5:2"
        stem(0.45, Echo(beatSec * 0.5, 0.2, 0.2)) {
            for ((k, start) in listOf(0.0, 32.0).withIndex()) {
                for (e in seq(melody, start)) {
                    lead(at(e.beat), at(e.beats * 0.85), e.midi, 0.8, if (k == 0) Wave.SQUARE else Wave.PULSE, cutoff = 9000.0, attack = 0.002, decay = 0.1, sustain = 0.6, release = 0.03, vibrato = 0.003)
                }
            }
        }
        stem(0.22) {
            val order = intArrayOf(0, 1, 2, 1)
            eachBar { bar, b ->
                val c = chords[bar % 4]
                for (s in 0 until 16) lead(at(b + s * 0.25), at(0.2), c[order[s % 4]], 0.6, Wave.PULSE, cutoff = 7000.0, attack = 0.001, decay = 0.06, sustain = 0.4, release = 0.02)
            }
        }
        stem(0.5) {
            eachBar { bar, b ->
                for (s in 0 until 8) {
                    val m = roots[bar % 4] - 12 + if (s % 2 == 1) 12 else 0
                    lead(at(b + s * 0.5), at(0.45), m, 1.0, Wave.TRIANGLE, cutoff = 6000.0, attack = 0.002, decay = 0.05, sustain = 0.9, release = 0.02)
                }
            }
        }
        stem(0.35) {
            eachBar { _, b ->
                kick(at(b), 1.0, rnd, tone = 60.0, punch = 1.5, decay = 0.12)
                kick(at(b + 2.5), 0.8, rnd, tone = 60.0, punch = 1.5, decay = 0.12)
                chipNoise(at(b + 1), 0.8, rnd, decay = 0.08, holdHz = 9000.0)
                chipNoise(at(b + 3), 0.8, rnd, decay = 0.08, holdHz = 9000.0)
                for (h in 0 until 4) chipNoise(at(b + h + 0.5), 0.3, rnd, decay = 0.02, holdHz = 22050.0)
            }
        }
    },

    // G major feel-good pop: G - Em - C - D, four-on-the-floor, claps, piano stabs, whistle + glock.
    music("happy_clap", "Happy Clap", "Upbeat", bpm = 120, bars = 16, seed = 77) {
        val chords = listOf(notes("G3 B3 D4"), notes("G3 B3 E4"), notes("G3 C4 E4"), notes("F#3 A3 D4"))
        val roots = notes("G2 E2 C2 D2")
        val a = "D5:.5 G5:.5 G5:.5 A5:.5 B5:1 G5:1 | E5:1 G5:.5 E5:.5 B4:2 | C5:.5 E5:.5 G5:.5 E5:.5 C5:1 E5:1 | D5:1 F#5:1 A5:1 F#5:1"
        val b = "D5:.5 G5:.5 G5:.5 A5:.5 B5:1 D6:1 | B5:1 G5:.5 E5:.5 G5:2 | E5:.5 G5:.5 C6:.5 B5:.5 A5:1 G5:1 | A5:1.5 G5:.5 F#5:2"
        val tune = seq(a, 16.0) + seq(b, 32.0) + seq(a, 48.0)
        stem(0.45, Reverb(0.7, 0.2)) {
            eachBar { bar, b ->
                for (x in listOf(0.5, 1.5, 2.5, 3.5)) chords[bar % 4].forEach { m -> piano(at(b + x), at(0.35), m, 0.7) }
            }
        }
        stem(0.55) {
            eachBar { bar, b ->
                val r = roots[bar % 4]
                for ((x, len, oct) in listOf(Triple(0.0, 0.4, 0), Triple(0.75, 0.2, 12), Triple(1.5, 0.4, 0), Triple(2.0, 0.4, 0), Triple(2.75, 0.2, 12), Triple(3.5, 0.4, 0))) {
                    bass(at(b + x), at(len), r + oct, 0.9, cutoff = 800.0, grit = 0.5)
                }
            }
        }
        stem(0.55) { eachBar { _, b -> for (q in 0 until 4) kick(at(b + q), 1.0, rnd, decay = 0.25) } }
        stem(0.45, Reverb(0.8, 0.25)) {
            eachBar { bar, b ->
                clap(at(b + 1), 0.9, rnd)
                clap(at(b + 3), 0.9, rnd)
                if (bar % 4 == 3) clap(at(b + 3.75), 0.5, rnd)
            }
        }
        stem(0.25) {
            eachBar { _, b ->
                for (q in 0 until 4) hat(at(b + q + 0.5), 0.6, rnd, decay = 0.12)
                for (s in 0 until 16) shaker(at(b + s * 0.25), if (s % 2 == 0) 0.15 else 0.25, rnd)
            }
        }
        stem(0.35, Echo(beatSec * 0.75, 0.25, 0.25), Reverb(1.0, 0.25)) {
            for (e in tune) lead(at(e.beat), at(e.beats * 0.85), e.midi, 0.8, Wave.SINE, cutoff = 5000.0, attack = 0.03, sustain = 0.8, release = 0.1, vibrato = 0.007)
        }
        stem(0.2, Reverb(1.0, 0.3)) {
            for (e in tune) if (e.beat >= 32.0) glock(at(e.beat), e.midi + 12, 0.6)
        }
    },

    // D major tropical: D - A - Bm - G, 3-3-2 marimba, dembow drums, bright pluck hook.
    music("sunny_days", "Sunny Days", "Upbeat", bpm = 100, bars = 12, seed = 88) {
        val chords = listOf(notes("D4 F#4 A4"), notes("C#4 E4 A4"), notes("D4 F#4 B4"), notes("D4 G4 B4"))
        val roots = notes("D2 A1 B1 G1")
        val hits = doubleArrayOf(0.0, 0.75, 1.5, 2.0, 2.75, 3.5)
        val order = intArrayOf(0, 1, 2, 1, 2, 0)
        stem(0.5, Reverb(0.8, 0.2)) {
            eachBar { bar, b ->
                val c = chords[bar % 4]
                hits.forEachIndexed { k, x -> marimba(at(b + x), c[order[k]], if (k == 0 || k == 3) 0.9 else 0.65) }
                marimba(at(b), roots[bar % 4] + 24, 0.6)
            }
        }
        stem(0.5) {
            eachBar { bar, b ->
                for ((x, len) in listOf(0.0 to 0.7, 0.75 to 0.6, 2.0 to 0.7, 2.75 to 1.0)) bass(at(b + x), at(len), roots[bar % 4] + 12, 1.0, cutoff = 350.0, grit = 0.15)
            }
        }
        stem(0.35, Echo(beatSec * 0.75, 0.3, 0.3), Reverb(1.0, 0.25)) {
            val hook = "F#5:.75 F#5:.75 E5:.5 D5:1 A4:1 | C#5:.75 C#5:.75 D5:.5 E5:2 | D5:.75 D5:.75 C#5:.5 B4:1 F#4:1 | G4:.75 A4:.75 B4:.5 A4:2"
            for (e in seq(hook, 16.0) + seq(hook, 32.0)) pluck(at(e.beat), e.midi, 0.9, rnd, decay = 0.995, bright = 0.8, seconds = 1.5)
            for (e in seq(hook, 32.0)) glock(at(e.beat), e.midi + 12, 0.35)
        }
        stem(0.45, OnePole(9000.0)) {
            eachBar { _, b ->
                for (q in 0 until 4) kick(at(b + q), 0.9, rnd, decay = 0.22)
                for (x in listOf(0.75, 1.5, 2.75, 3.5)) snare(at(b + x), 0.45, rnd, tone = 220.0, decay = 0.1)
                for (q in 0 until 4) hat(at(b + q + 0.5), 0.25, rnd)
                for (s in 0 until 16) shaker(at(b + s * 0.25), 0.12, rnd)
            }
        }
    },

    // A minor piano ballad: Am - F - C - G arpeggios, string bed, singing top line.
    music("heartfelt_keys", "Heartfelt Keys", "Cinematic", bpm = 72, bars = 8, seed = 99) {
        val arps = listOf(notes("A2 E3 A3 C4 E4"), notes("F2 C3 F3 A3 C4"), notes("C3 G3 C4 E4 G4"), notes("G2 D3 G3 B3 D4"))
        val pattern = intArrayOf(0, 1, 2, 3, 4, 3, 2, 1)
        stem(0.6, Reverb(1.3, 0.35, feedback = 0.85)) {
            eachBar { bar, b ->
                val c = arps[bar % 4]
                for (k in 0 until 8) piano(at(b + k * 0.5), at(1.5), c[pattern[k]], if (k == 0) 0.65 else 0.5)
            }
            val melody = "E5:1.5 D5:.5 C5:1 B4:1 | C5:2 A4:2 | G4:1 C5:1 E5:1.5 D5:.5 | D5:3 -:1 | " +
                "E5:1.5 F5:.5 E5:1 C5:1 | A5:2 C5:2 | G5:1.5 F5:.5 E5:1 C5:1 | D5:2 B4:2"
            for (e in seq(melody)) piano(at(e.beat), at(e.beats), e.midi, 0.85)
        }
        stem(0.3, Reverb(1.5, 0.4)) {
            eachBar { bar, b -> pad(at(b), at(4.0), arps[bar % 4].drop(1), 0.6, cutoff = 900.0, attack = 1.0, release = 1.5) }
        }
    },
)
