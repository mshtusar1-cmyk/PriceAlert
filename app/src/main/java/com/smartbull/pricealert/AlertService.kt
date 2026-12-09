package com.smartbull.pricealert

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class Candle(val t: Long, val open: String, val high: Double, val low: Double, val close: Double)
data class Sig(val pair: String, val tf: String, val price: Double, val buy: Boolean)

class AlertService : Service() {

    @Volatile private var running = false
    private var worker: Thread? = null
    private var wl: PowerManager.WakeLock? = null
    private var lastCall = 0L
    private var nid = 100
    private val done = HashMap<String, Long>()

    private val nm: NotificationManager
        get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        nm.createNotificationChannel(
            NotificationChannel("run", "Running", NotificationManager.IMPORTANCE_LOW)
        )
        val alertCh = NotificationChannel("alert", "Signals", NotificationManager.IMPORTANCE_HIGH)
        alertCh.enableVibration(true)
        alertCh.vibrationPattern = longArrayOf(0, 500, 300, 500, 300, 500)
        alertCh.setSound(null, null)
        nm.createNotificationChannel(alertCh)

        startForeground(1, ongoing("Waiting for next candle"))

        if (worker == null) {
            running = true
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pricealert:wl")
            wl?.acquire()
            worker = Thread { loop() }.also { it.start() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        worker = null
        if (wl?.isHeld == true) wl?.release()
        super.onDestroy()
    }

    private fun ongoing(text: String): Notification =
        Notification.Builder(this, "run")
            .setContentTitle("Price Alert running")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .build()

    private fun status(text: String) {
        nm.notify(1, ongoing(text))
    }

    private fun now(): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).format(System.currentTimeMillis())

    private fun loadSignals(): List<Sig> {
        val p = getSharedPreferences("cfg", 0)
        val out = ArrayList<Sig>()
        try {
            val arr = JSONArray(p.getString("signals", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val price = o.optString("price").toDoubleOrNull() ?: continue
                out.add(Sig(o.getString("pair"), o.getString("tf"), price, o.getBoolean("buy")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun loop() {
        while (running) {
            try {
                val sigs = loadSignals()
                val groups = sigs.groupBy { it.pair + "|" + it.tf }
                for ((k, list) in groups) {
                    if (!running) break
                    val tf = Cfg.TFS[list[0].tf] ?: continue
                    val period = tf.minutes * 60_000L
                    val t = System.currentTimeMillis()
                    val boundary = t / period * period
                    val last = done[k]
                    if (last == null) { done[k] = boundary; continue }
                    if (last < boundary && t >= boundary + 2000) {
                        done[k] = boundary
                        process(list[0].pair, list[0].tf, tf, boundary)
                    }
                }
                Thread.sleep(1000)
            } catch (e: InterruptedException) {
                if (!running) break
            } catch (e: Exception) {
                status("Error " + now() + ": " + e.message)
            }
        }
    }

    private fun throttle() {
        // Twelve Data free plan: max 8 calls/min
        val wait = lastCall + 8000 - System.currentTimeMillis()
        if (wait > 0) Thread.sleep(wait)
        lastCall = System.currentTimeMillis()
    }

    private fun process(pair: String, tfName: String, tf: Cfg.Tf, boundary: Long) {
        val apiKey = getSharedPreferences("cfg", 0).getString("key", "") ?: ""
        var cur: Candle? = null
        var closed: Candle? = null
        try {
            for (n in 1..6) {
                throttle()
                val list = fetch(pair, tf, apiKey)
                val i = list.indexOfFirst { it.t == boundary }
                if (i >= 0 && i + 1 < list.size) {
                    cur = list[i]; closed = list[i + 1]; break
                }
                if (n == 6 && list.isNotEmpty() && list[0].t == boundary - tf.minutes * 60_000L) {
                    // current candle not published yet: use last close as its open
                    closed = list[0]
                    cur = Candle(boundary, list[0].close.toString(), list[0].high, list[0].low, list[0].close)
                    break
                }
            }
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            status("Error " + now() + " " + pair + " " + tfName + ": " + e.message)
            return
        }

        val c = closed
        val o = cur
        if (c == null || o == null) { status("No candle data " + pair + " " + tfName + " " + now()); return }

        val sigs = loadSignals().filter { it.pair == pair && it.tf == tfName }
        for (s in sigs) {
            val hit = if (s.buy) c.low <= s.price && c.close > s.price
                      else c.high >= s.price && c.close < s.price
            if (hit) alert((if (s.buy) "Buy" else "Sell") + " " + pair + " " + tfName + " @ " + o.open)
        }
        status("Last check " + now() + " | " + loadSignals().size + " signals")
    }

    private fun fetch(pair: String, tf: Cfg.Tf, key: String): List<Candle> {
        val sym = pair.substring(0, 3) + "/" + pair.substring(3)
        val url = URL(
            "https://api.twelvedata.com/time_series?symbol=" + URLEncoder.encode(sym, "UTF-8") +
                "&interval=" + tf.api + "&outputsize=4&timezone=UTC&apikey=" + URLEncoder.encode(key, "UTF-8")
        )
        val con = url.openConnection() as HttpURLConnection
        con.connectTimeout = 15000
        con.readTimeout = 15000
        val body = try {
            val s = if (con.responseCode < 400) con.inputStream else con.errorStream
            s.bufferedReader().readText()
        } finally {
            con.disconnect()
        }
        val j = JSONObject(body)
        if (j.optString("status") == "error") throw Exception(j.optString("message"))
        val arr = j.getJSONArray("values")
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        val out = ArrayList<Candle>()
        for (i in 0 until arr.length()) {
            val v = arr.getJSONObject(i)
            var d = v.getString("datetime")
            if (d.length == 10) d += " 00:00:00"
            out.add(
                Candle(
                    f.parse(d)!!.time,
                    v.getString("open"),
                    v.getString("high").toDouble(),
                    v.getString("low").toDouble(),
                    v.getString("close").toDouble()
                )
            )
        }
        return out // newest first
    }

    private fun alert(msg: String) {
        val n = Notification.Builder(this, "alert")
            .setContentTitle(msg)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setCategory(Notification.CATEGORY_ALARM)
            .setAutoCancel(true)
            .build()
        nm.notify(nid++, n)

        val r = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
        r.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        r.play()
        Handler(Looper.getMainLooper()).postDelayed({ r.stop() }, 8000)
    }
}
