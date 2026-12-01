package com.winsmediatama.solanasniperai

import org.json.JSONObject
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL

data class ApiToken(
    val symbol: String, val name: String, val score: Int, val price: String,
    val move: String, val liquidity: String, val volume: String, val signal: String
)

object BackendApi {
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile var baseUrl: String = "http://10.0.2.2:8000"

    fun monitorPaper(callback: (Result<String>) -> Unit) {\n        Thread {\n            var connection: HttpURLConnection? = null\n            try {\n                connection = (URL(baseUrl.trimEnd('/') + "/api/v1/paper/monitor").openConnection() as HttpURLConnection).apply {\n                    requestMethod = "POST"; doOutput = true; connectTimeout = 8000; readTimeout = 20000\n                }\n                if (connection.responseCode !in 200..299) throw IllegalStateException("Backend HTTP ${connection.responseCode}")\n                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })\n                val count = json.optInt("checked", 0)\n                val exits = json.optJSONArray("triggered_exits")?.length() ?: 0\n                mainHandler.post { callback(Result.success("Checked $count open position(s); simulated exit(s): $exits")) }\n            } catch (error: Exception) {\n                mainHandler.post { callback(Result.failure(error)) }\n            } finally { connection?.disconnect() }\n        }.start()\n    }\n\n    fun scan(query: String = "SOL", callback: (Result<List<ApiToken>>) -> Unit) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val endpoint = baseUrl.trimEnd('/') + "/api/v1/market/search?q=" +
                    java.net.URLEncoder.encode(query, "UTF-8") +
                    "&min_liquidity_usd=5000&min_score=0&limit=25&include_rejected=false"
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 10000
                }
                if (connection.responseCode !in 200..299) throw IllegalStateException("Backend HTTP ${connection.responseCode}")
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val pairs = JSONObject(body).optJSONArray("pairs")
                val tokens = mutableListOf<ApiToken>()
                if (pairs != null) for (i in 0 until pairs.length()) {
                    val item = pairs.optJSONObject(i) ?: continue
                    val riskLevel = item.optJSONObject("risk_assessment")?.optString("market_risk_level", "UNKNOWN") ?: "UNKNOWN"
                    tokens.add(ApiToken(
                        symbol = item.optString("symbol", "TOKEN"),
                        name = item.optString("name", "Unknown token"),
                        score = item.optInt("momentum_score", 0),
                        price = item.optString("price_usd", "—"),
                        move = "${item.optDouble("price_change_1h_pct", 0.0)}%",
                        liquidity = "\${item.optDouble("liquidity_usd", 0.0).toInt()}",
                        volume = "\${item.optDouble("volume_24h_usd", 0.0).toInt()}",
                        signal = "${item.optString("scanner_status", "WATCH")} · RISK $riskLevel"
                    ))
                }
                mainHandler.post { callback(Result.success(tokens)) }
            } catch (error: Exception) {
                mainHandler.post { callback(Result.failure(error)) }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }
}
