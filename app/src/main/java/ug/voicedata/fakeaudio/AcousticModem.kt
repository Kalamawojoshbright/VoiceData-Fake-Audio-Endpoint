package ug.voicedata.fakeaudio

import kotlin.math.PI
import kotlin.math.cos

/**
 * Experimental acoustic modem: binary FSK over speaker/microphone.
 * 1200 Hz = bit 0, 2200 Hz = bit 1. 20 ms per bit, 16 kHz mono PCM.
 * This is an acoustic channel, not a cellular-modem interface.
 */
object AcousticModem {
    const val SAMPLE_RATE = 16000
    private const val BIT_SAMPLES = 320
    private const val FREQ_ZERO = 1200.0
    private const val FREQ_ONE = 2200.0
    private const val MAX_PAYLOAD = 96

    fun encode(payload: ByteArray): ShortArray {
        require(payload.size <= MAX_PAYLOAD) { "Message too long (max $MAX_PAYLOAD bytes)" }
        val packet = ArrayList<Int>()
        repeat(6) { packet.add(0x55) } // alternating preamble
        packet.add(0xD3)               // sync marker
        packet.add(payload.size)
        payload.forEach { packet.add(it.toInt() and 0xff) }
        val crc = crc16(payload)
        packet.add(crc ushr 8)
        packet.add(crc and 0xff)

        val bits = ArrayList<Int>()
        packet.forEach { b -> for (i in 0..7) bits.add((b ushr i) and 1) }
        // short lead-in and tail for audio hardware to settle
        val output = ShortArray(BIT_SAMPLES * (bits.size + 12))
        var p = BIT_SAMPLES * 6
        for (bit in bits) {
            val frequency = if (bit == 0) FREQ_ZERO else FREQ_ONE
            for (i in 0 until BIT_SAMPLES) {
                val ramp = minOf(1.0, i / 24.0, (BIT_SAMPLES - 1 - i) / 24.0).coerceAtLeast(0.0)
                output[p++] = (cos(2.0 * PI * frequency * i / SAMPLE_RATE) * 9000.0 * ramp).toInt().toShort()
            }
        }
        return output
    }

    /** Decode one captured PCM buffer; returns null when no complete valid packet is found. */
    fun decode(samples: ShortArray): ByteArray? {
        if (samples.size < BIT_SAMPLES * 60) return null
        val maxOffset = minOf(BIT_SAMPLES, samples.size - BIT_SAMPLES * 60)
        for (offset in 0..maxOffset) {
            val bits = ArrayList<Int>()
            var pos = offset
            while (pos + BIT_SAMPLES <= samples.size) {
                bits.add(detectBit(samples, pos))
                pos += BIT_SAMPLES
            }
            val bytes = bitsToBytes(bits)
            for (start in 0..(bytes.size - 10).coerceAtLeast(0)) {
                var preamble = true
                for (j in 0 until 6) if (bytes[start + j] != 0x55) preamble = false
                if (!preamble || bytes[start + 6] != 0xD3) continue
                val length = bytes[start + 7]
                if (length !in 0..MAX_PAYLOAD) continue
                val end = start + 8 + length + 2
                if (end > bytes.size) continue
                val payload = ByteArray(length) { bytes[start + 8 + it].toByte() }
                val expected = (bytes[end - 2] shl 8) or bytes[end - 1]
                if (crc16(payload) == expected) return payload
            }
        }
        return null
    }

    private fun detectBit(x: ShortArray, start: Int): Int {
        val e0 = goertzel(x, start, FREQ_ZERO)
        val e1 = goertzel(x, start, FREQ_ONE)
        return if (e1 > e0) 1 else 0
    }

    private fun goertzel(x: ShortArray, start: Int, frequency: Double): Double {
        val coeff = 2.0 * kotlin.math.cos(2.0 * PI * frequency / SAMPLE_RATE)
        var q0: Double
        var q1 = 0.0
        var q2 = 0.0
        for (i in 0 until BIT_SAMPLES) {
            q0 = coeff * q1 - q2 + x[start + i].toDouble()
            q2 = q1
            q1 = q0
        }
        return q1 * q1 + q2 * q2 - coeff * q1 * q2
    }

    private fun bitsToBytes(bits: List<Int>): List<Int> {
        val out = ArrayList<Int>()
        var i = 0
        while (i + 8 <= bits.size) {
            var b = 0
            for (j in 0..7) b = b or ((bits[i + j] and 1) shl j)
            out.add(b)
            i += 8
        }
        return out
    }

    private fun crc16(data: ByteArray): Int {
        var crc = 0xffff
        for (value in data) {
            crc = crc xor ((value.toInt() and 0xff) shl 8)
            repeat(8) { crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) and 0xffff else (crc shl 1) and 0xffff }
        }
        return crc
    }
}
