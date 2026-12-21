package chat.simplex.app

// Nova Chat: rozpoznawanie mowy z nagranej głosówki – wyłącznie na urządzeniu (offline).
// Wymaga Androida 13+ i rozpoznawania mowy na urządzeniu (pakiet języka pobrany w telefonie).
// Plik kopiowany do kodu aplikacji przez nova/apply.py.

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import chat.simplex.common.views.chat.NovaSpeech
import java.io.ByteArrayOutputStream
import java.util.Locale

object NovaTranscriber {

  /** Włącza funkcję „głosówka na tekst”, jeśli telefon ma rozpoznawanie mowy offline. */
  fun install(context: Context) {
    if (Build.VERSION.SDK_INT < 33) return
    val ctx = context.applicationContext
    val available = try { SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) } catch (e: Exception) { false }
    if (!available) return
    NovaSpeech.transcriber = { path, done -> transcribe(ctx, path, done) }
  }

  private fun transcribe(ctx: Context, path: String, done: (String?) -> Unit) {
    val main = Handler(Looper.getMainLooper())
    Thread {
      val decoded = try { decodeToPcm(path) } catch (e: Exception) { null }
      if (decoded == null) {
        main.post { done(null) }
      } else {
        main.post { recognize(ctx, decoded.first, decoded.second, done) }
      }
    }.start()
  }

  private fun recognize(ctx: Context, pcm: ByteArray, sampleRate: Int, done: (String?) -> Unit) {
    if (Build.VERSION.SDK_INT < 33) { done(null); return }
    val main = Handler(Looper.getMainLooper())
    val recognizer = try { SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) } catch (e: Exception) { null }
    if (recognizer == null) { done(null); return }
    val pipe = ParcelFileDescriptor.createPipe()
    val readEnd = pipe[0]
    val writeEnd = pipe[1]
    val parts = StringBuilder()
    var finished = false

    fun finish(result: String?) {
      if (finished) return
      finished = true
      main.removeCallbacksAndMessages(null)
      try { recognizer.destroy() } catch (e: Exception) { }
      try { readEnd.close() } catch (e: Exception) { }
      done(result?.trim()?.takeIf { it.isNotEmpty() })
    }

    fun addResults(bundle: Bundle?) {
      val list = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
      val best = list?.firstOrNull()?.trim()
      if (!best.isNullOrEmpty()) {
        if (parts.isNotEmpty()) parts.append(' ')
        parts.append(best)
      }
    }

    recognizer.setRecognitionListener(object : RecognitionListener {
      override fun onReadyForSpeech(params: Bundle?) {}
      override fun onBeginningOfSpeech() {}
      override fun onRmsChanged(rmsdB: Float) {}
      override fun onBufferReceived(buffer: ByteArray?) {}
      override fun onEndOfSpeech() {}
      override fun onPartialResults(partialResults: Bundle?) {}
      override fun onEvent(eventType: Int, params: Bundle?) {}
      override fun onError(error: Int) { finish(parts.toString()) }
      override fun onResults(results: Bundle?) { addResults(results); finish(parts.toString()) }
      override fun onSegmentResults(segmentResults: Bundle) { addResults(segmentResults) }
      override fun onEndOfSegmentedSession() { finish(parts.toString()) }
    })

    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
      putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
      putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd)
      putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
      putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
      putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, sampleRate)
      putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
    }
    // zabezpieczenie: po 2 minutach kończymy z tym, co jest
    main.postDelayed({ finish(parts.toString()) }, 120_000L)
    try {
      recognizer.startListening(intent)
    } catch (e: Exception) {
      finish(null)
      return
    }
    Thread {
      try {
        ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { it.write(pcm) }
      } catch (e: Exception) {
      }
    }.start()
  }

  /** Dekoduje głosówkę (m4a/AAC) do PCM 16-bit mono. Zwraca (dane, częstotliwość próbkowania). */
  private fun decodeToPcm(path: String): Pair<ByteArray, Int>? {
    val ex = MediaExtractor()
    ex.setDataSource(path)
    var track = -1
    for (i in 0 until ex.trackCount) {
      if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
    }
    if (track < 0) { ex.release(); return null }
    ex.selectTrack(track)
    val fmt = ex.getTrackFormat(track)
    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: run { ex.release(); return null }
    var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    val codec = MediaCodec.createDecoderByType(mime)
    codec.configure(fmt, null, null, 0)
    codec.start()
    val out = ByteArrayOutputStream()
    val info = MediaCodec.BufferInfo()
    var inputDone = false
    var outputDone = false
    while (!outputDone) {
      if (!inputDone) {
        val inIdx = codec.dequeueInputBuffer(10_000L)
        if (inIdx >= 0) {
          val buf = codec.getInputBuffer(inIdx)
          val n = if (buf != null) ex.readSampleData(buf, 0) else -1
          if (n < 0) {
            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
          } else {
            codec.queueInputBuffer(inIdx, 0, n, ex.sampleTime, 0)
            ex.advance()
          }
        }
      }
      val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
      if (outIdx >= 0) {
        val buf = codec.getOutputBuffer(outIdx)
        if (buf != null && info.size > 0) {
          val chunk = ByteArray(info.size)
          buf.position(info.offset)
          buf.get(chunk)
          out.write(chunk)
        }
        codec.releaseOutputBuffer(outIdx, false)
        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
      } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
        val nf = codec.outputFormat
        rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        channels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
      }
    }
    codec.stop()
    codec.release()
    ex.release()
    var pcm = out.toByteArray()
    if (channels > 1) {
      // bierzemy pierwszy kanał
      val frame = 2 * channels
      val mono = ByteArray(pcm.size / channels)
      var o = 0
      var i = 0
      while (i + 1 < pcm.size && o + 1 < mono.size) {
        mono[o] = pcm[i]
        mono[o + 1] = pcm[i + 1]
        o += 2
        i += frame
      }
      pcm = mono
    }
    return pcm to rate
  }
}
