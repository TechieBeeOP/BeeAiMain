package com.example.utils

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import java.io.File

class VoiceRecognizerHelper(
  private val context: Context,
  private val onPartial: (String) -> Unit,
  private val onFinal: (String) -> Unit,
  private val onRms: (Float) -> Unit,
  private val onError: (String) -> Unit,
  private val onFinished: () -> Unit,
  private val onAudioRecorded: ((String, String) -> Unit)? = null,
) {
  private var recorder: MediaRecorder? = null
  private var outputFile: File? = null
  private var isRecording = false
  private val handler = Handler(Looper.getMainLooper())

  private val amplitudeRunnable =
    object : Runnable {
      override fun run() {
        if (!isRecording) return
        val maxAmp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        val normalized = (maxAmp / 12000f).coerceIn(0.08f, 1f)
        onRms(normalized)
        handler.postDelayed(this, 90L)
      }
    }

  fun startListening() {
    cancelRecording()
    try {
      val file = File(context.cacheDir, "bee_voice_${System.currentTimeMillis()}.m4a")
      outputFile = file

      val mr =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          MediaRecorder(context)
        } else {
          @Suppress("DEPRECATION")
          MediaRecorder()
        }

      mr.apply {
        setAudioSource(MediaRecorder.AudioSource.MIC)
        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        setAudioSamplingRate(16000)
        setAudioEncodingBitRate(32000)
        setOutputFile(file.absolutePath)
        prepare()
        start()
      }

      recorder = mr
      isRecording = true
      onPartial("Listening... Tap mic again to send")
      handler.post(amplitudeRunnable)
    } catch (e: Exception) {
      cancelRecording()
      onError("Could not start microphone: ${e.message ?: "Error"}")
      onFinished()
    }
  }

  fun stopListening() {
    if (!isRecording) {
      cancelRecording()
      return
    }
    isRecording = false
    handler.removeCallbacks(amplitudeRunnable)

    val file = outputFile
    runCatching {
      recorder?.stop()
      recorder?.release()
    }
    recorder = null

    if (file != null && file.exists() && file.length() > 800L) {
      val base64 = runCatching {
        Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
      }.getOrNull()
      file.delete()

      if (!base64.isNullOrBlank()) {
        onPartial("")
        onAudioRecorded?.invoke(base64, "audio/mp4")
      } else {
        onPartial("")
        onError("Could not process recorded audio.")
      }
    } else {
      file?.delete()
      onPartial("")
      onError("Hold or speak a bit longer before stopping.")
    }
    onFinished()
  }

  fun cancelRecording() {
    isRecording = false
    handler.removeCallbacks(amplitudeRunnable)
    runCatching {
      recorder?.stop()
      recorder?.release()
    }
    recorder = null
    outputFile?.delete()
    outputFile = null
  }
}
