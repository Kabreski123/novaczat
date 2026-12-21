package chat.simplex.app

// Nova Chat: ochrona ekranu na stałe + znak wodny z nazwą profilu i datą.
// Plik kopiowany do kodu aplikacji przez nova/apply.py.

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import chat.simplex.common.model.ChatModel
import chat.simplex.common.model.NovaScreen
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object NovaProtect {
  private const val WATERMARK_TAG = "nova_watermark"

  /** Blokuje zrzuty i nagrywanie ekranu oraz nakłada znak wodny. Wywołać po setContent. */
  /** Przy pierwszym uruchomieniu: najważniejsze wskazówki (bateria/autostart, zapraszanie). */
  private fun showWelcomeOnce(activity: Activity) {
    try {
      val prefs = activity.getSharedPreferences("nova", Context.MODE_PRIVATE)
      if (prefs.getBoolean("welcome_shown", false)) return
      prefs.edit().putBoolean("welcome_shown", true).apply()
      AlertDialog.Builder(activity)
        .setTitle("Witaj w Nova Chat")
        .setMessage(
          "Kilka rzeczy na start:\n\n" +
          "🔋 Żeby wiadomości przychodziły od razu, ustaw dla Nova Chat: Autostart – włączony, " +
          "Oszczędzanie baterii – bez ograniczeń, Powiadomienia – włączone.\n\n" +
          "🔗 Znajomych dodajesz linkiem z przycisku ＋. Link wklejaj w Nova Chat (＋ → Wklej link), nie otwieraj go w przeglądarce.\n\n" +
          "🔒 Rozmowy idą tylko przez prywatne serwery Nova i są szyfrowane end-to-end."
        )
        .setPositiveButton("Ustawienia aplikacji") { _, _ ->
          try {
            activity.startActivity(
              Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + activity.packageName))
            )
          } catch (_: Exception) { }
        }
        .setNegativeButton("Później", null)
        .show()
    } catch (_: Exception) { }
  }

  /** Po każdej nowej instalacji pokazuje raz wersję, żeby było widać, że wgrała się nowa. */
  private fun showVersionOnce(activity: Activity) {
    try {
      val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
      val name = info.versionName ?: "?"
      val prefs = activity.getSharedPreferences("nova", Context.MODE_PRIVATE)
      if (prefs.getString("shown_version", null) == name) return
      prefs.edit().putString("shown_version", name).apply()
      android.widget.Toast.makeText(activity, "Nova Chat – wersja $name", android.widget.Toast.LENGTH_LONG).show()
    } catch (_: Exception) { }
  }

  fun apply(activity: Activity) {
    if (activity is MainActivity) { showVersionOnce(activity); showWelcomeOnce(activity) }
    NovaUpdate.check(activity)
    NovaTranscriber.install(activity)
    if (activity is MainActivity) {
      val ref = java.lang.ref.WeakReference(activity)
      NovaScreen.onChange = { allowed ->
        ref.get()?.runOnUiThread {
          val w = ref.get()?.window ?: return@runOnUiThread
          if (allowed) w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
          else w.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        }
      }
    }
    activity.window.setFlags(
      WindowManager.LayoutParams.FLAG_SECURE,
      WindowManager.LayoutParams.FLAG_SECURE
    )
    val decor = activity.window.decorView as ViewGroup
    if (decor.findViewWithTag<View>(WATERMARK_TAG) == null) {
      val watermark = NovaWatermarkView(activity)
      watermark.tag = WATERMARK_TAG
      decor.addView(
        watermark,
        ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
      )
    }
  }
}

/**
 * Sprawdzanie aktualizacji z własnego serwera (bez Sklepu Play).
 * Plik JSON pod UPDATE_URL: {"versionCode": 1000012, "versionName": "...", "arm64": "https://.../NovaChat-arm64.apk",
 *  "armv7a": "https://.../NovaChat-armv7a-32bit.apk", "notes": "co nowego"}
 */
object NovaUpdate {
  private const val UPDATE_URL = "__NOVA_UPDATE_URL__"
  private var checked = false

  fun check(activity: Activity) {
    if (checked || !UPDATE_URL.startsWith("https://")) return
    checked = true
    Thread { runCheck(activity) }.start()
  }

  private fun runCheck(activity: Activity) {
      try {
        val conn = URL(UPDATE_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val json = JSONObject(body)
        val remoteCode = json.optLong("versionCode", 0L)
        val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
        @Suppress("DEPRECATION")
        val localCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (remoteCode <= localCode) return
        val is64 = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
        val apkUrl = json.optString(if (is64) "arm64" else "armv7a", "")
        if (!apkUrl.startsWith("https://")) return
        val notes = json.optString("notes", "")
        val name = json.optString("versionName", "")
        activity.runOnUiThread {
          if (activity.isFinishing) return@runOnUiThread
          AlertDialog.Builder(activity)
            .setTitle("Nowa wersja Nova Chat" + if (name.isNotEmpty()) " ($name)" else "")
            .setMessage(if (notes.isNotEmpty()) notes else "Dostępna jest aktualizacja aplikacji.")
            .setPositiveButton("Pobierz") { _, _ ->
              try { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))) } catch (e: Exception) { }
            }
            .setNegativeButton("Później", null)
            .show()
        }
      } catch (e: Exception) {
        // brak sieci albo serwera – spróbujemy przy następnym uruchomieniu
      }
  }
}

/** Półprzezroczysty, ukośny napis „nazwa profilu • data godzina” powtarzany na całym ekranie. Nie przechwytuje dotyku. */
class NovaWatermarkView(context: Context) : View(context) {
  private val density = resources.displayMetrics.density
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = Color.argb(22, 128, 128, 128)
    textSize = 13f * density
    typeface = Typeface.DEFAULT_BOLD
  }
  private val dateFormat = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
  private val refreshHandler = Handler(Looper.getMainLooper())
  private val refresh = object : Runnable {
    override fun run() {
      invalidate()
      refreshHandler.postDelayed(this, 30_000L)
    }
  }

  init {
    isClickable = false
    isFocusable = false
    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    setWillNotDraw(false)
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    refreshHandler.post(refresh)
  }

  override fun onDetachedFromWindow() {
    refreshHandler.removeCallbacks(refresh)
    super.onDetachedFromWindow()
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val name = ChatModel.currentUser.value?.displayName ?: return
    val text = "$name • ${dateFormat.format(Date())}"
    val w = width.toFloat()
    val h = height.toFloat()
    if (w <= 0f || h <= 0f) return
    val stepX = paint.measureText(text) + 150f * density
    val stepY = 190f * density
    canvas.save()
    canvas.rotate(-30f, w / 2f, h / 2f)
    var y = -h
    var row = 0
    while (y < h * 2f) {
      var x = -w + (row % 2) * stepX / 2f
      while (x < w * 2f) {
        canvas.drawText(text, x, y, paint)
        x += stepX
      }
      y += stepY
      row++
    }
    canvas.restore()
  }
}
