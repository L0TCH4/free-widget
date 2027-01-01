package com.example.freewidget

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import java.text.SimpleDateFormat
import java.util.*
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
    "a1" to 80, "a2" to 80, "radius" to 24, "tf" to 0, "en" to 0, "wen" to 0, "g0" to 0, "g1" to 0, "g2" to 0
)

fun prefs(c: Context) = c.getSharedPreferences("w", Context.MODE_PRIVATE)
// ウィジェット個別の値がなければ、ひな形(id=0)、初期値の順に使う
fun get(c: Context, id: Int, k: String) =
    prefs(c).getInt("$id.$k", prefs(c).getInt("0.$k", DEFAULTS.getValue(k)))

val TIMES = listOf("H:mm", "HH:mm", "h:mm", "h:mm a")
fun formatDate(f: String, en: Boolean) = runCatching {
    SimpleDateFormat(f, if (en) Locale.US else Locale.JAPAN).format(Date())
}.getOrDefault("書式エラー")

val IDS = listOf(
    listOf(R.id.time_l, R.id.time_c, R.id.time_r),
    listOf(R.id.date_l, R.id.date_c, R.id.date_r),
    listOf(R.id.weather_l, R.id.weather_c, R.id.weather_r))
val SKIES = listOf("☀ 晴れ" to "☀ Sunny", "🌤 晴れ時々曇り" to "🌤 Partly cloudy", "☁ 曇り" to "☁ Cloudy",
    "🌫 霧" to "🌫 Fog", "🌦 霧雨" to "🌦 Drizzle", "☂ 雨" to "☂ Rain", "🌦 にわか雨" to "🌦 Showers",
    "☃ 雪" to "☃ Snow", "⚡ 雷雨" to "⚡ Storm")
const val WFMT = "{sky}\n{temp}℃ {city}"
val STRS = listOf("fmt", "wfmt") + SKIES.indices.map { "sky$it" }
fun text(c: Context, id: Int, k: String) =
    prefs(c).getString("$id.$k", prefs(c).getString("0.$k", ""))!!

fun weatherText(c: Context, id: Int): String {
    val sp = prefs(c)
    val en = get(c, id, "wen") == 1
    val n = when (sp.getInt("code", -1)) {
        -1 -> return "天気未設定"
        0 -> 0; 1, 2 -> 1; 3 -> 2; 45, 48 -> 3; in 51..57 -> 4; in 61..67 -> 5
        in 80..82 -> 6; in 71..77, 85, 86 -> 7; else -> 8
    }
    val sky = text(c, id, "sky$n").ifEmpty { if (en) SKIES[n].second else SKIES[n].first }
    return text(c, id, "wfmt").ifEmpty { WFMT }.replace("{sky}", sky)
        .replace("{temp}", sp.getInt("temp", 0).toString())
        .replace("{city}", sp.getString(if (en) "cen" else "cja", "")!!)
}

fun allowed(c: Context) =
    c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
fun lastLocation(c: Context): Location? {
    if (!allowed(c)) return null
    val m = c.getSystemService(LocationManager::class.java)
    return m.getProviders(true).mapNotNull { runCatching { m.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
}

fun saveLocation(c: Context, l: Location) = prefs(c).edit()
    .putString("lat", l.latitude.toString()).putString("lon", l.longitude.toString()).apply()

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

    val t = TIMES[get(c, id, "tf")]
    val date = formatDate(text(c, id, "fmt").ifEmpty { "M月d日(E)" }, get(c, id, "en") == 1)
    val weather = weatherText(c, id)
    IDS.forEachIndexed { i, views ->
        val align = get(c, id, "g$i")
        // x は左揃えなら左端、中央揃えなら中心、右揃えなら右端の位置
        val x = (w * get(c, id, "x$i") / 100).toInt()
        val wi = w.toInt()
        val (l, r) = when (align) {
            0 -> x to 0
            1 -> maxOf(0, 2 * x - wi) to maxOf(0, wi - 2 * x)
            else -> 0 to wi - x
        }
        views.forEachIndexed { k, view ->
            v.setViewVisibility(view, if (k == align && get(c, id, "v$i") == 1) View.VISIBLE else View.GONE)
            v.setViewPadding(view, l, (h * get(c, id, "y$i") / 100).toInt(), r, 0)
            v.setTextViewTextSize(view, TypedValue.COMPLEX_UNIT_DIP, get(c, id, "s$i").toFloat())
            v.setTextColor(view, get(c, id, "c$i"))
            when (i) {
                0 -> { v.setCharSequence(view, "setFormat12Hour", t); v.setCharSequence(view, "setFormat24Hour", t) }
                1 -> v.setTextViewText(view, date)
                else -> v.setTextViewText(view, weather)
            }
        }
    }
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
    val sp = prefs(c)
    var lat: Double
    var lon: Double
    var name: String
    var english: String
    if (sp.getBoolean("here", false)) {
        lastLocation(c)?.let { saveLocation(c, it) }
        lat = prefs(c).getString("lat", null)!!.toDouble()
        lon = prefs(c).getString("lon", null)!!.toDouble()
        fun place(locale: Locale, fallback: String) = runCatching {
            @Suppress("DEPRECATION")
            val a = Geocoder(c, locale).getFromLocation(lat, lon, 1)!![0]
            a.locality ?: a.adminArea!!
        }.getOrDefault(fallback)
        name = place(Locale.JAPAN, "現在地")
        english = place(Locale.US, "Here")
    } else {
        val g = json("https://geocoding-api.open-meteo.com/v1/search?count=1&language=ja&name=" +
            URLEncoder.encode(sp.getString("city", "東京")!!, "UTF-8")).getJSONArray("results").getJSONObject(0)
        lat = g.getDouble("latitude")
        lon = g.getDouble("longitude")
        name = g.getString("name")
        english = runCatching {
            json("https://geocoding-api.open-meteo.com/v1/get?language=en&id=${g.getInt("id")}").getString("name")
        }.getOrDefault(name)
    }
    val cur = json("https://api.open-meteo.com/v1/forecast?current=temperature_2m,weather_code" +
        "&latitude=$lat&longitude=$lon").getJSONObject("current")
    prefs(c).edit().putInt("code", cur.getInt("weather_code"))
        .putInt("temp", Math.round(cur.getDouble("temperature_2m")).toInt())
        .putString("cja", name).putString("cen", english).apply()
}.isSuccess

fun updateAll(c: Context) = AppWidgetManager.getInstance(c)
    .getAppWidgetIds(ComponentName(c, FreeWidget::class.java)).forEach { update(c, it) }

// 日付は固定文字列なので、0時過ぎに描き直す
fun scheduleMidnight(c: Context) {
    val next = Calendar.getInstance().apply {
        add(Calendar.DATE, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 1)
    }
    val pi = PendingIntent.getBroadcast(c, 0, Intent(c, FreeWidget::class.java).setAction("REFRESH"),
        PendingIntent.FLAG_IMMUTABLE)
    c.getSystemService(AlarmManager::class.java).setWindow(AlarmManager.RTC, next.timeInMillis, 600000, pi)
}

class FreeWidget : AppWidgetProvider() {
    override fun onReceive(c: Context, i: Intent) {
        super.onReceive(c, i)
        if (i.action in listOf("REFRESH", Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) {
            updateAll(c); scheduleMidnight(c)
        }
    }
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        ids.forEach { update(c, it) }
        scheduleMidnight(c)
        val pending = goAsync()
        Thread {
            try { if (fetchWeather(c)) ids.forEach { update(c, it) } }
            finally { pending.finish() }
        }.start()
    }
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) = update(c, id)
    override fun onDeleted(c: Context, ids: IntArray) {
        val e = prefs(c).edit()
        ids.forEach { id -> DEFAULTS.keys.forEach { e.remove("$id.$it") }; STRS.forEach { e.remove("$id.$it") } }
        e.apply()
    }
}
