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
      val decoded = try { decodeToPcm(path)?.let { to16k(it.first, it.second) } } catch (e: Exception) { null }
      main.post {
        if (decoded == null) {
          NovaSpeech.lastError = "Nie udało się odczytać nagrania."
          done(null)
        } else {
          // 1. próba: sesja z segmentami (całe nagranie); 2. próba: zwykła, gdy telefon nie obsługuje segmentów
          recognize(ctx, decoded, 16000, segmented = true) { text, err ->
            if (text != null || err == 12 || err == 13) finishWith(ctx, text, err, done)
            else recognize(ctx, decoded, 16000, segmented = false) { t2, e2 -> finishWith(ctx, t2, e2 ?: err, done) }
          }
        }
      }
    }.start()
  }

  private fun finishWith(ctx: Context, text: String?, err: Int?, done: (String?) -> Unit) {
    if (text == null) {
      NovaSpeech.lastError = describe(err)
      if ((err == 12 || err == 13) && Build.VERSION.SDK_INT >= 33) {
        try {
          val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
          r.triggerModelDownload(baseIntent())
          Handler(Looper.getMainLooper()).postDelayed({ try { r.destroy() } catch (_: Exception) { } }, 5000L)
          NovaSpeech.lastError = "Brak pakietu mowy dla języka ${Locale.getDefault().displayLanguage} na telefonie. " +
            "Uruchomiłem jego pobieranie – spróbuj ponownie za kilka minut (najlepiej na Wi-Fi). " +
            "Możesz też pobrać go ręcznie: Ustawienia → Google → Rozpoznawanie mowy offline."
        } catch (_: Exception) { }
      }
    }
    done(text)
  }

  private fun describe(err: Int?): String = when (err) {
    null -> "Nie rozpoznano żadnych słów."
    3 -> "Błąd odczytu dźwięku (kod 3)."
    5 -> "Rozpoznawanie mowy na telefonie nie przyjęło nagrania (kod 5)."
    6, 7 -> "Nie rozpoznano żadnych słów – mów wyraźniej albo bliżej telefonu."
    8 -> "Rozpoznawanie mowy jest zajęte – spróbuj za chwilę (kod 8)."
    9 -> "Brak uprawnień do rozpoznawania mowy (kod 9)."
    12, 13 -> "Brak pakietu mowy dla tego języka na telefonie."
    else -> "Rozpoznawanie mowy na telefonie zwróciło błąd (kod $err)."
  }

  private fun baseIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
  }

  /** wynik: (tekst albo null, kod błędu albo null) */
  private fun recognize(ctx: Context, pcm: ByteArray, sampleRate: Int, segmented: Boolean, done: (String?, Int?) -> Unit) {
    if (Build.VERSION.SDK_INT < 33) { done(null, null); return }
    val main = Handler(Looper.getMainLooper())
    val recognizer = try { SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) } catch (e: Exception) { null }
    if (recognizer == null) { done(null, 5); return }
    val pipe = ParcelFileDescriptor.createPipe()
    val readEnd = pipe[0]
    val writeEnd = pipe[1]
    val parts = StringBuilder()
    var finished = false
    var timeout: Runnable? = null

    fun finish(err: Int?) {
      if (finished) return
      finished = true
      timeout?.let { main.removeCallbacks(it) }
      try { recognizer.destroy() } catch (e: Exception) { }
      try { readEnd.close() } catch (e: Exception) { }
      val text = parts.toString().trim().takeIf { it.isNotEmpty() }
      done(text, if (text == null) err else null)
    }
    timeout = Runnable { finish(null) }

    fun addResults(bundle: Bundle?) {
      val best = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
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
      override fun onError(error: Int) { finish(error) }
      override fun onResults(results: Bundle?) { addResults(results); finish(null) }
      override fun onSegmentResults(segmentResults: Bundle) { addResults(segmentResults) }
      override fun onEndOfSegmentedSession() { finish(null) }
    })

    val intent = baseIntent().apply {
      putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd)
      putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
      putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
      putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, sampleRate)
      if (segmented) putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
    }
    // zabezpieczenie: po 2 minutach kończymy z tym, co jest
    main.postDelayed(timeout!!, 120_000L)
    try {
      recognizer.startListening(intent)
    } catch (e: Exception) {
      finish(5)
      return
    }
    Thread {
      try {
        ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
          // podajemy dźwięk w tempie zbliżonym do mowy na żywo (część telefonów tego wymaga)
          val chunk = sampleRate / 10 * 2 // 100 ms
          var i = 0
          while (i < pcm.size) {
            val n = minOf(chunk, pcm.size - i)
            out.write(pcm, i, n)
            i += n
            Thread.sleep(25)
          }
          // chwila ciszy na końcu, żeby rozpoznawanie domknęło ostatnie zdanie
          out.write(ByteArray(sampleRate * 2))
        }
      } catch (e: Exception) {
      }
    }.start()
  }

  /** Przelicza PCM 16-bit mono na 16 kHz (tego oczekuje większość rozpoznawania mowy). */
  private fun to16k(pcm: ByteArray, rate: Int): ByteArray {
    if (rate == 16000 || rate <= 0) return pcm
    val inSamples = pcm.size / 2
    val outSamples = (inSamples.toLong() * 16000 / rate).toInt()
    val out = ByteArray(outSamples * 2)
    for (o in 0 until outSamples) {
      val pos = o.toDouble() * rate / 16000
      val i = pos.toInt().coerceAtMost(inSamples - 1)
      val j = (i + 1).coerceAtMost(inSamples - 1)
      val f = pos - i
      val a = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xff))
      val b = ((pcm[2 * j + 1].toInt() shl 8) or (pcm[2 * j].toInt() and 0xff))
      val v = (a + (b - a) * f).toInt().coerceIn(-32768, 32767)
      out[2 * o] = (v and 0xff).toByte()
      out[2 * o + 1] = ((v shr 8) and 0xff).toByte()
    }
    return out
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
