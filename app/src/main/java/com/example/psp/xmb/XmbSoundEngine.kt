package com.example.psp.xmb

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.exp
import kotlin.math.sin

class XmbSoundEngine {
  @Volatile var enabled: Boolean = true

  fun playTick() {
    if (!enabled) return
    playSynth(durationMs = 28) { t ->
      val env = exp(-t * 140.0)
      (sin(2.0 * Math.PI * 1650.0 * t) * 0.65 + sin(2.0 * Math.PI * 3300.0 * t) * 0.25) * env * 3400.0
    }
  }

  fun playConfirm() {
    if (!enabled) return
    playSynth(durationMs = 110) { t ->
      val freq = if (t < 0.045) 1174.66 else 1567.98
      val env = exp(-t * 28.0)
      sin(2.0 * Math.PI * freq * t) * env * 4200.0
    }
  }

  fun playBack() {
    if (!enabled) return
    playSynth(durationMs = 85) { t ->
      val freq = 980.0 - t * 3200.0
      val env = exp(-t * 36.0)
      sin(2.0 * Math.PI * freq * t) * env * 3800.0
    }
  }

  fun playColdbootChord() {
    if (!enabled) return
    playSynth(durationMs = 520) { t ->
      val env = (1.0 - exp(-t * 18.0)) * exp(-t * 3.8)
      val c = sin(2.0 * Math.PI * 261.63 * t)
      val g = sin(2.0 * Math.PI * 392.00 * t)
      val d5 = sin(2.0 * Math.PI * 587.33 * t)
      val e5 = sin(2.0 * Math.PI * 659.25 * t)
      (c + g * 0.8 + d5 * 0.6 + e5 * 0.5) * env * 2200.0
    }
  }

  private fun playSynth(durationMs: Int, sampleAt: (tSec: Double) -> Double) {
    Thread {
      try {
        val sampleRate = 22050
        val count = (sampleRate * durationMs) / 1000
        val buf = ShortArray(count)
        for (i in 0 until count) {
          val t = i.toDouble() / sampleRate
          buf[i] = sampleAt(t).toInt().coerceIn(-32767, 32767).toShort()
        }
        val track = AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
              .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
              .build(),
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(sampleRate)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build(),
          )
          .setBufferSizeInBytes(buf.size * 2)
          .setTransferMode(AudioTrack.MODE_STATIC)
          .build()
        track.write(buf, 0, buf.size)
        track.play()
        Thread.sleep(durationMs.toLong() + 30L)
        track.release()
      } catch (_: Throwable) {
      }
    }.start()
  }
}
