package com.example.freewidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder

val DEFAULTS = mapOf(
    "x0" to 5, "y0" to 10, "s0" to 48, "c0" to -1, "v0" to 1,
    "x1" to 6, "y1" to 65, "s1" to 16, "c1" to -1, "v1" to 1,
    "x2" to 65, "y2" to 30, "s2" to 18, "c2" to -1, "v2" to 1,
    "split" to 1, "ratio" to 60, "bg1" to 0xFF1E3A5F.toInt(), "bg2" to 0xFFE07A5F.toInt(),
    "a1" to 80, "a2" to 80, "radius" to 24
)

fun prefs(c: Context) = c.getSharedPreferences("w", Context.MODE_PRIVATE)
// ウィジェット個別の値がなければ、ひな形(id=0)、初期値の順に使う
fun get(c: Context, id: Int, k: String) =
    prefs(c).getInt("$id.$k", prefs(c).getInt("0.$k", DEFAULTS.getValue(k)))

fun size(c: Context, id: Int): Pair<Int, Int> {
    val o = AppWidgetManager.getInstance(c).getAppWidgetOptions(id)
    val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
    val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
    return (if (w > 0) w else 320) to (if (h > 0) h else 160)
}

fun render(c: Context, id: Int): RemoteViews {
    val v = RemoteViews(c.packageName, R.layout.widget)
    val d = c.resources.displayMetrics.density
    val (wd, hd) = size(c, id)
    val w = wd * d
    val h = hd * d

    // 背景はメモリ節約のため最大2倍密度で描画
    val s = minOf(d, 2f)
    val bmp = Bitmap.createBitmap((wd * s).toInt(), (hd * s).toInt(), Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    val r = get(c, id, "radius") * s
    cv.clipPath(Path().apply {
        addRoundRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), r, r, Path.Direction.CW)
    })
    val split = get(c, id, "split")
    val ratio = get(c, id, "ratio") / 100f
    val p = Paint()
    fun fill(n: Int, rect: RectF) {
        p.color = get(c, id, "bg$n")
        p.alpha = get(c, id, "a$n") * 255 / 100
        cv.drawRect(rect, p)
    }
    val bw = bmp.width.toFloat()
    val bh = bmp.height.toFloat()
    val sx = if (split == 1) bw * ratio else bw
    val sy = if (split == 2) bh * ratio else bh
    fill(1, RectF(0f, 0f, sx, sy))
    if (split == 1) fill(2, RectF(sx, 0f, bw, bh))
    if (split == 2) fill(2, RectF(0f, sy, bw, bh))
    v.setImageViewBitmap(R.id.bg, bmp)

    listOf(R.id.time, R.id.date, R.id.weather).forEachIndexed { i, view ->
        v.setViewVisibility(view, if (get(c, id, "v$i") == 1) View.VISIBLE else View.GONE)
        v.setViewPadding(view, (w * get(c, id, "x$i") / 100).toInt(), (h * get(c, id, "y$i") / 100).toInt(), 0, 0)
        v.setTextViewTextSize(view, TypedValue.COMPLEX_UNIT_DIP, get(c, id, "s$i").toFloat())
        v.setTextColor(view, get(c, id, "c$i"))
    }
    for (f in listOf("setFormat12Hour", "setFormat24Hour")) {
        v.setCharSequence(R.id.time, f, if (f.contains("12")) "h:mm" else "H:mm")
        v.setCharSequence(R.id.date, f, "M月d日(E)")
    }
    v.setTextViewText(R.id.weather, prefs(c).getString("weather", "天気未設定"))
    return v
}

fun update(c: Context, id: Int) {
    val v = render(c, id)
    val i = Intent(c, EditorActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
    v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(c, id, i,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    AppWidgetManager.getInstance(c).updateAppWidget(id, v)
}

/** 通信するので別スレッドで呼ぶこと。失敗時は前回の表示を残す */
fun fetchWeather(c: Context): Boolean = runCatching {
    fun json(u: String) = URL(u).openConnection().run {
        connectTimeout = 4000; readTimeout = 4000
        JSONObject(getInputStream().bufferedReader().use { it.readText() })
    }
    val city = prefs(c).getString("city", "東京")!!
    val g = json("https://geocoding-api.open-meteo.com/v1/search?count=1&language=ja&name=" +
        URLEncoder.encode(city, "UTF-8")).getJSONArray("results").getJSONObject(0)
    val cur = json("https://api.open-meteo.com/v1/forecast?current=temperature_2m,weather_code" +
        "&latitude=${g.getDouble("latitude")}&longitude=${g.getDouble("longitude")}").getJSONObject("current")
    val sky = when (cur.getInt("weather_code")) {
        0 -> "☀ 晴れ"; 1, 2 -> "🌤 晴れ時々曇り"; 3 -> "☁ 曇り"; 45, 48 -> "🌫 霧"
        in 51..67, in 80..82 -> "☂ 雨"; in 71..77, 85, 86 -> "☃ 雪"; else -> "⚡ 雷雨"
    }
    prefs(c).edit().putString("weather",
        "$sky\n${Math.round(cur.getDouble("temperature_2m"))}℃ ${g.getString("name")}").apply()
}.isSuccess

class FreeWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        ids.forEach { update(c, it) }
        val pending = goAsync()
        Thread {
            try { if (fetchWeather(c)) ids.forEach { update(c, it) } }
            finally { pending.finish() }
        }.start()
    }
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) = update(c, id)
    override fun onDeleted(c: Context, ids: IntArray) {
        val e = prefs(c).edit()
        ids.forEach { id -> DEFAULTS.keys.forEach { e.remove("$id.$it") } }
        e.apply()
    }
}
