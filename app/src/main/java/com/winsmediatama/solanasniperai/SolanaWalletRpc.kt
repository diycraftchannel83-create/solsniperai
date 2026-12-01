package com.winsmediatama.solanasniperai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking

data class WalletSwapSignal(
    val wallet: String,
    val txHash: String,
    val tokenAddress: String,
    val symbol: String,
    val side: String,
    val usdValue: Double,
    val priceUsd: Double,
    val timestamp: Long
)

data class WalletRpcScan(
    val wallet: String,
    val signatures: Int,
    val swaps: Int,
    val activeDays: Int,
    val firstSeen: Long,
    val lastSeen: Long,
    val signals: List<WalletSwapSignal>
)

object SolanaWalletRpc {
    private val endpoints = listOf(
        "https://api.mainnet.solana.com",
        "https://solana-rpc.publicnode.com"
    )

    private fun rpc(method: String, params: JSONArray): Any {
        var last: Exception? = null
        for (endpoint in endpoints) {
            try {
                val c = URL(endpoint).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 10000
                    c.readTimeout = 18000
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use {
                        it.write(
                            JSONObject()
                                .put("jsonrpc", "2.0")
                                .put("id", 1)
                                .put("method", method)
                                .put("params", params)
                                .toString().toByteArray()
                        )
                    }
                    val code = c.responseCode
                    val responseText = (if (code in 200..299) c.inputStream else c.errorStream)
                        ?.bufferedReader()?.use { it.readText() } ?: "{}"
                    if (code !in 200..299) throw IllegalStateException("RPC HTTP $code")
                    val response = JSONObject(responseText)
                    if (response.has("error")) {
                        throw IllegalStateException(
                            response.optJSONObject("error")?.optString("message") ?: "RPC error"
                        )
                    }
                    return response.opt("result") ?: JSONObject()
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                last = e
            }
        }
        throw IllegalStateException("Public RPC unavailable: ${last?.message ?: "network error"}")
    }

    fun scan(wallet: String, afterTime: Long = 0, limit: Int = 100): WalletRpcScan {
        require(wallet.length in 32..44) { "Invalid Solana wallet address" }
        val sigs = (rpc(
            "getSignaturesForAddress",
            JSONArray()
                .put(wallet)
                .put(JSONObject().put("limit", limit.coerceIn(1, 100)))
                .put(JSONObject().put("commitment", "confirmed"))
        ) as? JSONArray) ?: JSONArray()

        val rawSignals = mutableListOf<WalletSwapSignal>()
        val days = mutableSetOf<String>()
        var first = Long.MAX_VALUE
        var last = 0L

        for (i in 0 until sigs.length()) {
            val s = sigs.optJSONObject(i) ?: continue
            val ts = s.optLong("blockTime", 0)
            if (ts <= 0 || ts < afterTime) continue
            val sig = s.optString("signature")
            if (sig.isBlank() || (s.has("err") && !s.isNull("err"))) continue

            first = minOf(first, ts)
            last = maxOf(last, ts)
            days.add(
                java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                    .format(java.util.Date(ts * 1000))
            )

            val tx = runCatching {
                rpc(
                    "getTransaction",
                    JSONArray().put(sig).put(
                        JSONObject()
                            .put("encoding", "jsonParsed")
                            .put("commitment", "confirmed")
                            .put("maxSupportedTransactionVersion", 0)
                    )
                ) as? JSONObject
            }.getOrNull() ?: continue

            val meta = tx.optJSONObject("meta") ?: continue
            val pre = meta.optJSONArray("preTokenBalances") ?: JSONArray()
            val post = meta.optJSONArray("postTokenBalances") ?: JSONArray()
            val changes = mutableMapOf<String, Double>()

            fun read(arr: JSONArray, sign: Double) {
                for (j in 0 until arr.length()) {
                    val b = arr.optJSONObject(j) ?: continue
                    if (b.optString("owner") != wallet) continue
                    val mint = b.optString("mint")
                    if (mint.isBlank()) continue
                    val amount = b.optJSONObject("uiTokenAmount")?.optDouble("uiAmount", 0.0) ?: 0.0
                    changes[mint] = (changes[mint] ?: 0.0) + sign * amount
                }
            }

            read(pre, -1.0)
            read(post, 1.0)
            for ((mint, delta) in changes) {
                if (mint.length !in 32..44 || kotlin.math.abs(delta) < 1e-12) continue
                rawSignals.add(
                    WalletSwapSignal(
                        wallet, sig, mint, "TOKEN",
                        if (delta > 0) "BUY" else "SELL",
                        0.0, 0.0, ts
                    )
                )
            }
        }

        val prices = runCatching {
            runBlocking {
                MarketApi.refreshPricesAwait(rawSignals.map { it.tokenAddress }.distinct().take(30))
                    .getOrNull() ?: emptyMap()
            }
        }.getOrDefault(emptyMap())

        val signals = rawSignals.map { signal ->
            val price = prices[signal.tokenAddress] ?: 0.0
            signal.copy(priceUsd = price, usdValue = 0.0)
        }

        return WalletRpcScan(
            wallet, sigs.length(), signals.size, days.size,
            if (first == Long.MAX_VALUE) 0 else first, last, signals
        )
    }

    fun recentSwaps(wallet: String, afterTime: Long): List<WalletSwapSignal> =
        scan(wallet, afterTime, 40).signals
}
