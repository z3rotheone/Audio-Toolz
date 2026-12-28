package com.z3rotheone.audiotoolz.dsp

import kotlin.math.abs
import kotlin.math.exp

/** Look-ahead peak limiter, so an effect that adds level never clips. Silent below [ceiling]. */
class Limiter(sampleRate: Int, private val ceiling: Float = 0.97f) : Effect {
    private val look = maxOf(16, sampleRate / 250)
    private val release = 1f - exp(-1f / (0.08f * sampleRate))
    private val delay = FloatArray(look * 2)
    private val need = FloatArray(look) { 1f }
    private val smooth = FloatArray(look) { 1f }
    private var sum = look.toDouble()
    private var at = 0
    private var env = 1f
    private var minVal = 1f
    private var minAge = 0
    private var held = 0

    override val pendingFrames: Int get() = held

    override fun reset() {
        delay.fill(0f)
        need.fill(1f)
        smooth.fill(1f)
        sum = look.toDouble()
        at = 0
        env = 1f
        minVal = 1f
        minAge = 0
        held = 0
    }

    override fun process(input: FloatBuf, out: FloatBuf) {
        out.ensure(input.size)
        var k = 0
        while (k < input.size) {
            tick(input.data[k], input.data[k + 1], out)
            k += 2
        }
    }

    override fun flush(out: FloatBuf) {
        repeat(held) { tick(0f, 0f, out, draining = true) }
        held = 0
    }

    private fun tick(l: Float, r: Float, out: FloatBuf, draining: Boolean = false) {
        val peak = maxOf(abs(l), abs(r))
        val g = if (peak > ceiling) ceiling / peak else 1f
        need[at] = g
        // Running minimum over the look-ahead window.
        if (g <= minVal) {
            minVal = g
            minAge = 0
        } else if (++minAge >= look) {
            minVal = 1f
            for (j in 0 until look) {
                val age = (at - j + look) % look
                if (need[j] < minVal || (need[j] == minVal && age < minAge)) {
                    minVal = need[j]
                    minAge = age
                }
            }
        }
        env = if (minVal < env) minVal else minOf(minVal, env + (1f - env) * release)
        sum += env - smooth[at]
        smooth[at] = env
        val gain = (sum / look).toFloat()

        val next = if (at + 1 == look) 0 else at + 1
        delay[at * 2] = l
        delay[at * 2 + 1] = r
        if (held >= look - 1) {
            out.add(delay[next * 2] * gain, delay[next * 2 + 1] * gain)
        } else if (!draining) {
            held++
        }
        at = next
    }
}
