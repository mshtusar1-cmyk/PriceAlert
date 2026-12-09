package com.smartbull.pricealert

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val p = getSharedPreferences("cfg", 0)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(pad, pad, pad, pad)

        fun label(t: String): TextView {
            val tv = TextView(this)
            tv.text = t
            tv.setPadding(0, pad, 0, 0)
            return tv
        }

        // Pair
        val pairSp = Spinner(this)
        pairSp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Cfg.PAIRS)
        pairSp.setSelection(Cfg.PAIRS.indexOf(p.getString("pair", "XAUUSD")).coerceAtLeast(0))

        // Timeframe
        val tfNames = Cfg.TFS.keys.toList()
        val tfSp = Spinner(this)
        tfSp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, tfNames)
        tfSp.setSelection(tfNames.indexOf(p.getString("tf", "M5")).coerceAtLeast(0))

        // Price
        val priceEt = EditText(this)
        priceEt.hint = "Price"
        priceEt.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        priceEt.setText(p.getString("price", ""))

        // Buy / Sell toggle
        var buy = p.getBoolean("buy", true)
        val modeBtn = Button(this)
        fun paintMode() {
            modeBtn.text = if (buy) "BUY" else "SELL"
            modeBtn.setBackgroundColor(if (buy) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
            modeBtn.setTextColor(Color.WHITE)
        }
        paintMode()
        modeBtn.setOnClickListener {
            buy = !buy
            p.edit().putBoolean("buy", buy).apply()
            paintMode()
        }

        // API key
        val keyEt = EditText(this)
        keyEt.hint = "Twelve Data API key"
        keyEt.inputType = InputType.TYPE_CLASS_TEXT
        keyEt.setText(p.getString("key", ""))

        val status = TextView(this)
        status.setPadding(0, pad, 0, 0)

        val startBtn = Button(this)
        startBtn.text = "START"
        startBtn.setOnClickListener {
            val price = priceEt.text.toString().trim()
            val key = keyEt.text.toString().trim()
            if (price.toDoubleOrNull() == null) { status.text = "Enter a valid price"; return@setOnClickListener }
            if (key.isEmpty()) { status.text = "Enter API key"; return@setOnClickListener }
            p.edit()
                .putString("pair", pairSp.selectedItem as String)
                .putString("tf", tfSp.selectedItem as String)
                .putString("price", price)
                .putString("key", key)
                .putBoolean("buy", buy)
                .apply()
            stopService(Intent(this, AlertService::class.java))
            startForegroundService(Intent(this, AlertService::class.java))
            status.text = "Running: " + (if (buy) "BUY" else "SELL") + " " +
                pairSp.selectedItem + " " + tfSp.selectedItem + " @ " + price
        }

        val stopBtn = Button(this)
        stopBtn.text = "STOP"
        stopBtn.setOnClickListener {
            stopService(Intent(this, AlertService::class.java))
            status.text = "Stopped"
        }

        root.addView(label("Pair"))
        root.addView(pairSp, LinearLayout.LayoutParams(match, wrap))
        root.addView(label("Timeframe"))
        root.addView(tfSp, LinearLayout.LayoutParams(match, wrap))
        root.addView(label("Price"))
        root.addView(priceEt, LinearLayout.LayoutParams(match, wrap))
        root.addView(label("Mode (tap to switch)"))
        root.addView(modeBtn, LinearLayout.LayoutParams(match, wrap))
        root.addView(label("API key"))
        root.addView(keyEt, LinearLayout.LayoutParams(match, wrap))
        root.addView(startBtn, LinearLayout.LayoutParams(match, wrap))
        root.addView(stopBtn, LinearLayout.LayoutParams(match, wrap))
        root.addView(status, LinearLayout.LayoutParams(match, wrap))

        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
    }
}
