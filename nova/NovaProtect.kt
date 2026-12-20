package chat.simplex.app

// Nova Chat: ochrona ekranu na stałe + znak wodny z nazwą profilu i datą.
// Plik kopiowany do kodu aplikacji przez nova/apply.py.

import android.app.Activity
import android.content.Context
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object NovaProtect {
  private const val WATERMARK_TAG = "nova_watermark"

  /** Blokuje zrzuty i nagrywanie ekranu oraz nakłada znak wodny. Wywołać po setContent. */
  fun apply(activity: Activity) {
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

/** Półprzezroczysty, ukośny napis „nazwa profilu • data godzina” powtarzany na całym ekranie. Nie przechwytuje dotyku. */
class NovaWatermarkView(context: Context) : View(context) {
  private val density = resources.displayMetrics.density
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = Color.argb(34, 128, 128, 128)
    textSize = 15f * density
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
    val stepX = paint.measureText(text) + 70f * density
    val stepY = 110f * density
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
