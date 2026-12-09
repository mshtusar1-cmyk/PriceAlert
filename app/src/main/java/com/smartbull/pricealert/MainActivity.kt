package com.smartbull.pricealert

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {

    private class Row(
        val line: LinearLayout,
        val pair: Spinner,
        val tf: Spinner,
        val price: EditText,
        val mode: Button,
        var buy: Boolean
    )

    private val rows = ArrayList<Row>()
    private var loading = true
    private lateinit var list: LinearLayout
    private val tfNames = Cfg.TFS.keys.toList()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun spAdapter(items: List<String>): ArrayAdapter<String> {
        val a = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.textSize = 13f
                v.setPadding(dp(4), 0, 0, 0)
                return v
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getDropDownView(position, convertView, parent) as TextView
                v.textSize = 15f
                return v
            }
        }
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        return a
    }

    private fun paint(r: Row) {
        r.mode.text = if (r.buy) "BUY" else "SELL"
        r.mode.setBackgroundColor(if (r.buy) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
        r.mode.setTextColor(Color.WHITE)
    }

    private fun save() {
        if (loading) return
        val arr = JSONArray()
        for (r in rows) {
            arr.put(
                JSONObject()
                    .put("pair", r.pair.selectedItem as String)
                    .put("tf", r.tf.selectedItem as String)
                    .put("price", r.price.text.toString().trim())
                    .put("buy", r.buy)
            )
        }
        getSharedPreferences("cfg", 0).edit().putString("signals", arr.toString()).apply()
    }

    private fun addRow(pair: String, tf: String, price: String, buy0: Boolean) {
        val line = LinearLayout(this)
        line.orientation = LinearLayout.HORIZONTAL
        line.gravity = Gravity.CENTER_VERTICAL

        val ps = Spinner(this)
        ps.adapter = spAdapter(Cfg.PAIRS)
        ps.setSelection(Cfg.PAIRS.indexOf(pair).coerceAtLeast(0))

        val ts = Spinner(this)
        ts.adapter = spAdapter(tfNames)
        ts.setSelection(tfNames.indexOf(tf).coerceAtLeast(0))

        val pe = EditText(this)
        pe.hint = "Price"
        pe.textSize = 13f
        pe.setSingleLine(true)
        pe.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        pe.setText(price)

        val mb = Button(this)
        mb.textSize = 11f
        mb.minWidth = 0
        mb.minimumWidth = 0
        mb.minHeight = 0
        mb.minimumHeight = dp(40)
        mb.setPadding(dp(2), 0, dp(2), 0)

        val xb = Button(this)
        xb.text = "X"
        xb.textSize = 12f
        xb.minWidth = 0
        xb.minimumWidth = 0
        xb.minHeight = 0
        xb.minimumHeight = dp(40)
        xb.setPadding(dp(2), 0, dp(2), 0)

        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        line.addView(ps, LinearLayout.LayoutParams(0, wrap, 1.35f))
        line.addView(ts, LinearLayout.LayoutParams(0, wrap, 1.0f))
        line.addView(pe, LinearLayout.LayoutParams(0, wrap, 1.35f))
        line.addView(mb, LinearLayout.LayoutParams(0, wrap, 0.95f))
        line.addView(xb, LinearLayout.LayoutParams(0, wrap, 0.55f))

        val row = Row(line, ps, ts, pe, mb, buy0)
        paint(row)

        mb.setOnClickListener {
            row.buy = !row.buy
            paint(row)
            save()
        }
        xb.setOnClickListener {
            list.removeView(line)
            rows.remove(row)
            save()
        }
        val sel = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                save()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        ps.onItemSelectedListener = sel
        ts.onItemSelectedListener = sel
        pe.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { save() }
        })

        rows.add(row)
        list.addView(line)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val p = getSharedPreferences("cfg", 0)
        val pad = dp(10)
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(pad, pad, pad, pad)

        val title = TextView(this)
        title.text = "Price Alert"
        title.textSize = 20f
        root.addView(title, LinearLayout.LayoutParams(match, wrap))

        // API key: saved once, kept across restarts
        val keyEt = EditText(this)
        keyEt.hint = "Twelve Data API key (saved)"
        keyEt.setSingleLine(true)
        keyEt.inputType = InputType.TYPE_CLASS_TEXT
        keyEt.setText(p.getString("key", ""))
        keyEt.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                p.edit().putString("key", s.toString().trim()).apply()
            }
        })
        root.addView(keyEt, LinearLayout.LayoutParams(match, wrap))

        val head = TextView(this)
        head.text = "Pair  |  TF  |  Price  |  Mode  |  Delete"
        head.textSize = 11f
        head.setPadding(0, pad, 0, 0)
        root.addView(head, LinearLayout.LayoutParams(match, wrap))

        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        root.addView(list, LinearLayout.LayoutParams(match, wrap))

        // load saved signals
        try {
            val arr = JSONArray(p.getString("signals", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                addRow(o.getString("pair"), o.getString("tf"), o.optString("price"), o.getBoolean("buy"))
            }
        } catch (e: Exception) {
        }
        if (rows.isEmpty()) {
            addRow("XAUUSD", "M5", p.getString("price", "") ?: "", p.getBoolean("buy", true))
        }

        val addBtn = Button(this)
        addBtn.text = "+ ADD SIGNAL"
        addBtn.setOnClickListener {
            addRow("XAUUSD", "M5", "", true)
            save()
        }
        root.addView(addBtn, LinearLayout.LayoutParams(match, wrap))

        val status = TextView(this)
        status.setPadding(0, pad, 0, 0)
        if (p.getBoolean("running", false)) status.text = "Running"

        val btns = LinearLayout(this)
        btns.orientation = LinearLayout.HORIZONTAL
        val startBtn = Button(this)
        startBtn.text = "START"
        val stopBtn = Button(this)
        stopBtn.text = "STOP"
        btns.addView(startBtn, LinearLayout.LayoutParams(0, wrap, 1f))
        btns.addView(stopBtn, LinearLayout.LayoutParams(0, wrap, 1f))
        root.addView(btns, LinearLayout.LayoutParams(match, wrap))
        root.addView(status, LinearLayout.LayoutParams(match, wrap))

        startBtn.setOnClickListener {
            if (keyEt.text.toString().trim().isEmpty()) {
                status.text = "Enter API key"
                return@setOnClickListener
            }
            val valid = rows.count { it.price.text.toString().trim().toDoubleOrNull() != null }
            if (valid == 0) {
                status.text = "Enter at least one price"
                return@setOnClickListener
            }
            save()
            p.edit().putBoolean("running", true).apply()
            stopService(Intent(this, AlertService::class.java))
            startForegroundService(Intent(this, AlertService::class.java))
            status.text = "Running: " + valid + " signals"
        }
        stopBtn.setOnClickListener {
            p.edit().putBoolean("running", false).apply()
            stopService(Intent(this, AlertService::class.java))
            status.text = "Stopped"
        }

        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)
        loading = false
    }
}
