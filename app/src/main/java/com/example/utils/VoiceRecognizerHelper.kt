package com.example.utils

import android.content.Context
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import java.io.File
import java.util.Locale

class VoiceRecognizerHelper(
  private val context: Context,
  private val onPartial: (String) -> Unit,
  private val onFinal: (String) -> Unit,
  private val onRms: (Float) -> Unit,
  private val onError: (String) -> Unit,
  private val onFinished: () -> Unit,
  private val onAudioRecorded: ((String, String) -> Unit)? = null,
) {
  private var recognizer: SpeechRecognizer? = null
  private var recorder: MediaRecorder? = null
  private var outputFile: File? = null
  private var isRecordingFallback = false
  private var hasReceivedLiveText = false
  private val handler = Handler(Looper.getMainLooper())

  private val amplitudeRunnable =
    object : Runnable {
      override fun run() {
        if (!isRecordingFallback) return
        val maxAmp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        val normalized = (maxAmp / 12000f).coerceIn(0.08f, 1f)
        onRms(normalized)
        handler.postDelayed(this, 90L)
      }
    }

  fun startListening() {
    cancelAll()
    hasReceivedLiveText = false

    if (SpeechRecognizer.isRecognitionAvailable(context)) {
      startLiveSpeechRecognizer()
    } else {
      startFallbackRecorder()
    }
  }

  private fun startLiveSpeechRecognizer() {
    try {
      val sr = SpeechRecognizer.createSpeechRecognizer(context)
      recognizer = sr
      sr.setRecognitionListener(
        object : RecognitionListener {
          override fun onReadyForSpeech(params: Bundle?) {}

          override fun onBeginningOfSpeech() {}

          override fun onRmsChanged(rmsdB: Float) {
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
            onRms(normalized)
          }

          override fun onBufferReceived(buffer: ByteArray?) {}

          override fun onEndOfSpeech() {}

          override fun onError(error: Int) {
            destroyLiveRecognizer()
            if (!hasReceivedLiveText &&
              error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS &&
              error != SpeechRecognizer.ERROR_NO_MATCH &&
              error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            ) {
              // সিস্টেম সার্ভিস ব্যর্থ হলে অটোমেটিক MediaRecorder + Gemini ফলব্যাকে যাবে
              startFallbackRecorder()
              return
            }
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
              onError("Microphone permission required")
            }
            onFinished()
          }

          override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
              hasReceivedLiveText = true
              onFinal(spoken)
            }
            destroyLiveRecognizer()
            onFinished()
          }

          override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val partial = matches?.firstOrNull()?.trim().orEmpty()
            if (partial.isNotEmpty()) {
              hasReceivedLiveText = true
              onPartial(partial)
            }
          }

          override fun onEvent(eventType: Int, params: Bundle?) {}
        }
      )

      val intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
          putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
          )
          putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
          putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
      sr.startListening(intent)
    } catch (_: Exception) {
      destroyLiveRecognizer()
      startFallbackRecorder()
    }
  }

  private fun startFallbackRecorder() {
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
      isRecordingFallback = true
      handler.post(amplitudeRunnable)
    } catch (e: Exception) {
      cancelAll()
      onError("Could not start microphone: ${e.message ?: "Error"}")
      onFinished()
    }
  }

  fun stopListening() {
    if (recognizer != null) {
      runCatching { recognizer?.stopListening() }
      return
    }

    if (!isRecordingFallback) {
      cancelAll()
      onFinished()
      return
    }

    isRecordingFallback = false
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
        onAudioRecorded?.invoke(base64, "audio/mp4")
      } else {
        onError("Could not process recorded audio.")
      }
    } else {
      file?.delete()
      onError("Speak a bit longer before stopping.")
    }
    onFinished()
  }

  private fun destroyLiveRecognizer() {
    runCatching {
      recognizer?.destroy()
    }
    recognizer = null
  }

  fun cancelAll() {
    destroyLiveRecognizer()
    isRecordingFallback = false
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
