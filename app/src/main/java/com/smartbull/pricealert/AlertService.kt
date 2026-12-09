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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class Candle(val t: Long, val open: String, val high: Double, val low: Double, val close: Double)

class AlertService : Service() {

    @Volatile private var running = false
    private var worker: Thread? = null
    private var wl: PowerManager.WakeLock? = null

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

    private fun loop() {
        while (running) {
            try {
                val p = getSharedPreferences("cfg", 0)
                val tf = Cfg.TFS[p.getString("tf", "M5")] ?: Cfg.TFS.getValue("M5")
                val period = tf.minutes * 60_000L
                val next = (System.currentTimeMillis() / period + 1) * period
                val wake = next + 2000
                while (running && System.currentTimeMillis() < wake) {
                    Thread.sleep(minOf(1000L, wake - System.currentTimeMillis()).coerceAtLeast(1L))
                }
                if (!running) break
                check(next)
            } catch (e: InterruptedException) {
                if (!running) break
            } catch (e: Exception) {
                status("Error " + now() + ": " + e.message)
            }
        }
    }

    private fun check(boundary: Long) {
        val p = getSharedPreferences("cfg", 0)
        val price = p.getString("price", "")?.toDoubleOrNull()
        if (price == null) { status("Set a price"); return }
        val buy = p.getBoolean("buy", true)
        val pair = p.getString("pair", "XAUUSD") ?: "XAUUSD"
        val tfName = p.getString("tf", "M5") ?: "M5"
        val tf = Cfg.TFS[tfName] ?: Cfg.TFS.getValue("M5")
        val key = p.getString("key", "") ?: ""

        var cur: Candle? = null
        var closed: Candle? = null
        try {
            for (n in 1..8) {
                val list = fetch(pair, tf, key)
                val i = list.indexOfFirst { it.t == boundary }
                if (i >= 0 && i + 1 < list.size) {
                    cur = list[i]; closed = list[i + 1]; break
                }
                if (n == 8 && list.isNotEmpty() && list[0].t == boundary - tf.minutes * 60_000L) {
                    // current candle not published yet: use last close as its open
                    closed = list[0]
                    cur = Candle(boundary, list[0].close.toString(), list[0].high, list[0].low, list[0].close)
                    break
                }
                Thread.sleep(5000)
            }
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            status("Error " + now() + ": " + e.message)
            return
        }

        val c = closed
        val o = cur
        if (c == null || o == null) { status("No candle data " + now()); return }

        val hit = if (buy) c.low <= price && c.close > price
                  else c.high >= price && c.close < price
        status("Checked " + now() + " | " + (if (buy) "Buy" else "Sell") + " " + pair + " " + tfName + " @ " + price)
        if (hit) alert((if (buy) "Buy" else "Sell") + " " + pair + " " + tfName + " @ " + o.open)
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
        nm.notify((System.currentTimeMillis() % 100000).toInt() + 10, n)

        val r = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
        r.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        r.play()
        Handler(Looper.getMainLooper()).postDelayed({ r.stop() }, 8000)
    }
}
