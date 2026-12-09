package com.smartbull.pricealert

object Cfg {
    data class Tf(val api: String, val minutes: Long)

    val PAIRS = listOf(
        "XAUUSD", "XAGUSD", "EURUSD", "GBPUSD", "USDJPY",
        "AUDUSD", "USDCAD", "USDCHF", "NZDUSD", "BTCUSD"
    )

    val TFS = linkedMapOf(
        "M1" to Tf("1min", 1),
        "M5" to Tf("5min", 5),
        "M15" to Tf("15min", 15),
        "M30" to Tf("30min", 30),
        "H1" to Tf("1h", 60),
        "H4" to Tf("4h", 240),
        "D1" to Tf("1day", 1440)
    )
}
