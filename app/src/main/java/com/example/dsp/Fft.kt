package com.example.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** In-place radix-2 complex FFT with tables built once per size. */
class Fft(val n: Int) {
    private val cosT: DoubleArray
    private val sinT: DoubleArray
    private val rev: IntArray

    init {
        require(n >= 2 && (n and (n - 1)) == 0) { "FFT size must be a power of two" }
        val half = n / 2
        cosT = DoubleArray(half) { i -> cos((2.0 * PI * i) / n) }
        sinT = DoubleArray(half) { i -> sin((2.0 * PI * i) / n) }

        var bits = 0
        while ((1 shl bits) < n) bits++
        rev = IntArray(n) { i ->
            var r = 0
            for (b in 0 until bits) {
                if ((i and (1 shl b)) != 0) r = r or (1 shl (bits - 1 - b))
            }
            r
        }
    }

    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                val tr = re[i]
                re[i] = re[j]
                re[j] = tr
                val ti = im[i]
                im[i] = im[j]
                im[j] = ti
            }
        }
        val sign = if (inverse) 1.0 else -1.0
        var size = 2
        while (size <= n) {
            val half = size shr 1
            val step = n / size
            var i = 0
            while (i < n) {
                var j = i
                var k = 0
                while (j < i + half) {
                    val wr = cosT[k]
                    val wi = sign * sinT[k]
                    val l = j + half
                    val tr = re[l] * wr - im[l] * wi
                    val ti = re[l] * wi + im[l] * wr
                    re[l] = re[j] - tr
                    im[l] = im[j] - ti
                    re[j] += tr
                    im[j] += ti
                    j++
                    k += step
                }
                i += size
            }
            size = size shl 1
        }
        if (inverse) {
            val s = 1.0 / n
            for (i in 0 until n) {
                re[i] *= s
                im[i] *= s
            }
        }
    }
}

fun nextPow2(n: Int): Int {
    var p = 2
    while (p < n) p = p shl 1
    return p
}
