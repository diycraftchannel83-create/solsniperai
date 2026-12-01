package com.winsmediatama.solanasniperai

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.DecimalFormat
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Standalone market data and transparent momentum scoring.
 * No backend server, wallet, signing, or transaction execution.
 */
object MarketApi {
    private val mainHandler = Handler(Looper.getMainLooper())

    private const val TRENDING_WINDOW_MS = 6L * 60L * 60L * 1000L

    fun scanSolana(callback: (Result<List<Token>>) -> Unit) {
        Thread {
            try {
                val solUsd=fetchSolUsdPrice()
                val discovery=fetchLatestSolanaPairs()
                val pairs=discovery.first
                val cutoff=System.currentTimeMillis()-TRENDING_WINDOW_MS
                val candidates=mutableListOf<Token>()
                for(index in 0 until pairs.length()) {
                    val pair=pairs.optJSONObject(index)?:continue
                    if(!pair.optString("chainId").equals("solana",ignoreCase=true))continue
                    val createdAt=pair.optLong("pairCreatedAt",0L)
                    // Strictly keep only pairs created in the last six hours.
                    if(createdAt<=0L || createdAt<cutoff)continue
                    val base=pair.optJSONObject("baseToken")?:continue
                    val tokenAddress=base.optString("address","")
                    if(tokenAddress.isBlank())continue
                    val liquidity=pair.optJSONObject("liquidity")?.optDouble("usd",0.0)?:0.0
                    val volume=pair.optJSONObject("volume")?.optDouble("h24",0.0)?:0.0
                    val change=pair.optJSONObject("priceChange")?.optDouble("h1",0.0)?:0.0
                    val change5m=pair.optJSONObject("priceChange")?.optDouble("m5",0.0)?:0.0
                    val txns=pair.optJSONObject("txns")?.optJSONObject("h1")
                    val buys=txns?.optInt("buys",0)?:0
                    val sells=txns?.optInt("sells",0)?:0
                    val score=scorePair(liquidity,volume,change,change5m,buys,sells)
                    val pairAgeMinutes=((System.currentTimeMillis()-createdAt)/60000).coerceAtLeast(0).toInt()
                    val risk=riskLabel(liquidity,change,change5m,buys,sells,pairAgeMinutes)
                    val status=when {
                        liquidity<5000 -> "REJECT · LOW LIQUIDITY"
                        risk=="HIGH" -> "RISK HIGH · WATCH"
                        score>=78 -> "HIGH SCORE · PAPER WATCH"
                        else -> "WATCH"
                    }
                    candidates.add(Token(
                        symbol=base.optString("symbol","TOKEN").ifBlank{"TOKEN"},
                        name=base.optString("name","Unknown token").ifBlank{"Unknown token"},
                        score=score,
                        price=formatPrice(pair.optString("priceUsd","0")),
                        move=signedPercent(change),
                        liquidity=formatUsd(liquidity),
                        volume=formatUsd(volume),
                        signal="$status · RISK $risk · NEW "+pairAgeMinutes.toString()+"m",
                        tokenAddress=tokenAddress,
                        priceUsd=pair.optString("priceUsd","0").toDoubleOrNull()?:0.0,
                        pairAddress=pair.optString("pairAddress",""),
                        solUsdPrice=solUsd
                    ))
                }
                val sorted=candidates.sortedByDescending{it.score}.distinctBy{it.tokenAddress}.take(30)
                mainHandler.post{callback(Result.success(sorted))}
            }catch(error:Exception){mainHandler.post{callback(Result.failure(error))}}
        }.start()
    }

    private fun fetchSolUsdPrice():Double {
        return try {
            val pairs=org.json.JSONArray(fetchText("https://api.dexscreener.com/tokens/v1/solana/So11111111111111111111111111111111111111112"))
            var bestPrice=0.0;var bestLiquidity=0.0
            for(i in 0 until pairs.length()) { val pair=pairs.optJSONObject(i)?:continue; val price=pair.optString("priceUsd").toDoubleOrNull()?:0.0; val liquidity=pair.optJSONObject("liquidity")?.optDouble("usd",0.0)?:0.0; if(price>0&&liquidity>bestLiquidity){bestPrice=price;bestLiquidity=liquidity} }
            bestPrice
        } catch(_:Exception){0.0}
    }

    /**
     * Discover Dexscreener's latest Solana profiles and boost lists, then fetch their pairs.
     * Scanner subsequently applies a strict six-hour pair-created filter.
     */
    private fun fetchLatestSolanaPairs():Pair<org.json.JSONArray,Set<String>?> {
        val addresses=linkedSetOf<String>()
        val discoveryUrls=listOf(
            "https://api.dexscreener.com/token-profiles/latest/v1",
            "https://api.dexscreener.com/token-boosts/latest/v1",
            "https://api.dexscreener.com/token-boosts/top/v1"
        )
        for(endpoint in discoveryUrls) {
            try {
                val payload=org.json.JSONArray(fetchText(endpoint))
                for(i in 0 until payload.length()) {
                    val item=payload.optJSONObject(i)?:continue
                    if(!item.optString("chainId").equals("solana",true))continue
                    val address=item.optString("tokenAddress","")
                    if(address.isNotBlank())addresses.add(address)
                }
            }catch(_:Exception) {
                // A discovery endpoint may be unavailable; try the remaining Dexscreener feeds.
            }
        }
        val limited=addresses.take(100)
        if(limited.isEmpty())return org.json.JSONArray() to emptySet()
        val pairResults=org.json.JSONArray()
        // Dexscreener token endpoint accepts token-address batches. Use batches to avoid URL limits.
        for(batch in limited.chunked(30)) {
            try {
                val pairs=org.json.JSONArray(fetchText("https://api.dexscreener.com/tokens/v1/solana/"+batch.joinToString(",")))
                for(i in 0 until pairs.length()) {
                    val pair=pairs.optJSONObject(i)?:continue
                    if(pair.optString("chainId").equals("solana",true))pairResults.put(pair)
                }
            }catch(_:Exception) {
                // Continue with other batches when one batch fails.
            }
        }
        return pairResults to limited.toSet()
    }

    private fun fetchText(url:String):String {
        val connection=(URL(url).openConnection() as HttpURLConnection)
        try {
            connection.connectTimeout=10000
            connection.readTimeout=15000
            connection.requestMethod="GET"
            connection.setRequestProperty("Accept","application/json")
            connection.setRequestProperty("User-Agent","SolanaSniperAI-Android")
            val code=connection.responseCode
            if(code !in 200..299)throw IllegalStateException("Market API HTTP "+code)
            return connection.inputStream.bufferedReader().use{it.readText()}
        }finally{connection.disconnect()}
    }

    suspend fun scanSolanaAwait():Result<List<Token>> = suspendCancellableCoroutine { continuation ->
        scanSolana { result -> if(continuation.isActive) continuation.resume(result) }
    }

    fun refreshPrices(tokenAddresses:List<String>,callback:(Result<Map<String,Double>>)->Unit) {
        val addresses=tokenAddresses.filter{it.isNotBlank()}.distinct().take(30)
        if(addresses.isEmpty()){mainHandler.post{callback(Result.success(emptyMap()))};return}
        Thread {
            var connection:HttpURLConnection?=null
            try {
                val joined=addresses.joinToString(",")
                val url=URL("https://api.dexscreener.com/tokens/v1/solana/"+joined)
                connection=(url.openConnection() as HttpURLConnection).apply { connectTimeout=10000;readTimeout=15000;requestMethod="GET";setRequestProperty("Accept","application/json") }
                val code=connection.responseCode
                if(code !in 200..299)throw IllegalStateException("Price API HTTP "+code)
                val pairs=org.json.JSONArray(connection.inputStream.bufferedReader().use{it.readText()})
                val best=mutableMapOf<String,Pair<Double,Double>>()
                if(pairs!=null)for(i in 0 until pairs.length()){
                    val pair=pairs.optJSONObject(i)?:continue
                    if(!pair.optString("chainId").equals("solana",true))continue
                    val base=pair.optJSONObject("baseToken")?:continue
                    val address=base.optString("address")
                    val price=pair.optString("priceUsd").toDoubleOrNull()?:continue
                    val liquidity=pair.optJSONObject("liquidity")?.optDouble("usd",0.0)?:0.0
                    val old=best[address]
                    if(old==null||liquidity>old.second)best[address]=price to liquidity
                }
                val result=best.mapValues{it.value.first}
                mainHandler.post{callback(Result.success(result))}
            }catch(e:Exception){mainHandler.post{callback(Result.failure(e))}
            }finally{connection?.disconnect()}
        }.start()
    }

    suspend fun refreshPricesAwait(tokenAddresses:List<String>):Result<Map<String,Double>> = suspendCancellableCoroutine { continuation ->
        refreshPrices(tokenAddresses) { result -> if(continuation.isActive) continuation.resume(result) }
    }

    private fun scorePair(liquidity: Double, volume24h: Double, change1h: Double, change5m: Double, buys: Int, sells: Int): Int {
        var score = 0
        score += when {
            liquidity >= 50000 -> 25
            liquidity >= 20000 -> 18
            liquidity >= 10000 -> 10
            else -> 0
        }
        score += when {
            volume24h >= 100000 -> 20
            volume24h >= 25000 -> 14
            volume24h >= 5000 -> 7
            else -> 0
        }
        score += when {
            change1h in 2.0..35.0 -> 20
            change1h > 35.0 -> 8
            else -> 0
        }
        score += when {
            change5m in 0.0..12.0 -> 10
            change5m > 12.0 -> 4
            else -> 0
        }
        val total = buys + sells
        score += when {
            total >= 10 && buys.toDouble() / total >= 0.55 -> 15
            total >= 10 -> 5
            else -> 0
        }
        if (liquidity > 0 && volume24h / liquidity >= 0.25) score += 10
        return score.coerceIn(0, 100)
    }

    private fun riskLabel(liquidity: Double, change1h: Double, change5m: Double, buys: Int, sells: Int, pairAgeMinutes:Int): String {
        var points = 0
        if (liquidity < 5000) points += 35 else if (liquidity < 15000) points += 20 else if (liquidity < 50000) points += 8
        if (pairAgeMinutes < 0) points += 20
        else if (pairAgeMinutes < 5) points += 35
        else if (pairAgeMinutes < 30) points += 20
        else if (pairAgeMinutes < 60) points += 8
        if (buys+sells < 10) points += 20
        else if (sells > buys) points += 10
        if (change1h > 50) points += 15
        if (change5m > 20) points += 15
        if (buys + sells >= 10 && sells == 0) points += 10
        else if (buys + sells >= 10 && buys > sells * 5) points += 8
        return when {
            points >= 50 -> "HIGH"
            points >= 25 -> "ELEVATED"
            else -> "OBSERVATION"
        }
    }

    private fun formatUsd(value: Double): String = when {
        value >= 1_000_000 -> "$" + DecimalFormat("0.0").format(value / 1_000_000) + "M"
        value >= 1_000 -> "$" + DecimalFormat("0.0").format(value / 1_000) + "K"
        else -> "$" + DecimalFormat("0").format(value)
    }

    private fun formatPrice(value: String): String {
        val price = value.toDoubleOrNull() ?: return "—"
        return when {
            price >= 1 -> DecimalFormat("0.0000").format(price)
            price >= 0.0001 -> DecimalFormat("0.000000").format(price)
            else -> String.format(java.util.Locale.US, "%.8f", price)
        }
    }

    private fun signedPercent(value: Double): String = (if (value >= 0) "+" else "") + DecimalFormat("0.0").format(value) + "%"
}
