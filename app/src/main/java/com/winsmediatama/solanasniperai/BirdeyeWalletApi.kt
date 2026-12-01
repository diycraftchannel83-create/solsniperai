package com.winsmediatama.solanasniperai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class BirdeyeWalletAnalytics(
    val wallet:String,
    val winRate:Double,
    val netPnlPercent:Double,
    val realizedPnlUsd:Double,
    val unrealizedPnlUsd:Double,
    val totalPnlUsd:Double,
    val tradeCount:Int,
    val wins:Int,
    val losses:Int,
    val tokenRows:JSONArray,
    val netWorthHistory:JSONArray,
    val raw:JSONObject
)
data class WalletSwapSignal(val wallet:String,val txHash:String,val tokenAddress:String,val symbol:String,val side:String,val usdValue:Double,val priceUsd:Double,val timestamp:Long)

object BirdeyeWalletApi {
    private const val BASE="https://public-api.birdeye.so"
    private fun request(apiKey:String,path:String,method:String="GET",body:String?=null):JSONObject {
        require(apiKey.trim().isNotEmpty()){"Birdeye API key is required"}
        val conn=(URL(BASE+path).openConnection() as HttpURLConnection)
        try {
            conn.connectTimeout=12000;conn.readTimeout=18000;conn.requestMethod=method
            conn.setRequestProperty("X-API-KEY",apiKey.trim());conn.setRequestProperty("x-chain","solana")
            conn.setRequestProperty("Accept","application/json")
            if(body!=null){conn.doOutput=true;conn.setRequestProperty("Content-Type","application/json");conn.outputStream.use{it.write(body.toByteArray())}}
            val code=conn.responseCode
            val stream=if(code in 200..299)conn.inputStream else conn.errorStream
            val text=stream?.bufferedReader()?.use{it.readText()}?: "{}"
            if(code !in 200..299)throw IllegalStateException("Birdeye HTTP $code: "+text.take(250))
            return JSONObject(text)
        }finally{conn.disconnect()}
    }
    fun analyze(apiKey:String,wallet:String,duration:String="all"):BirdeyeWalletAnalytics {
        val encoded=URLEncoder.encode(wallet,"UTF-8")
        val pnl=request(apiKey,"/wallet/v2/pnl/details","POST",JSONObject().put("wallet",wallet).put("duration",duration).put("position_scope","cumulative").put("sort_by","last_trade").put("sort_type","desc").put("limit",100).toString())
        val data=pnl.optJSONObject("data")?:pnl
        val summary=data.optJSONObject("summary")?:JSONObject()
        val counts=summary.optJSONObject("counts")?:JSONObject()
        val pnlObj=summary.optJSONObject("pnl")?:JSONObject()
        val winRate=counts.optDouble("win_rate",0.0)*100.0
        val realized=firstNumber(pnlObj,"realized_profit_usd","realized_profit","realized_pnl_usd","realized")
        val unrealized=firstNumber(pnlObj,"unrealized_profit_usd","unrealized_profit","unrealized_pnl_usd","unrealized")
        val total=firstNumber(pnlObj,"total_profit_usd","total_profit","total_pnl_usd","total")
        val realizedPct=firstNumber(pnlObj,"total_profit_percent","total_pnl_percent","realized_profit_percent","realized_pnl_percent","realized_percent")
        val tokenRows=data.optJSONArray("tokens")?:JSONArray()
        val tokenTradeSum=(0 until tokenRows.length()).sumOf{idx->val row=tokenRows.optJSONObject(idx)?:JSONObject();val cc=row.optJSONObject("counts")?:JSONObject();firstInt(cc,"total_trade","total_trades","trade_count","total")}
        val tradeCount=firstInt(counts,"total_trade","total_trades","trade_count","total").let{if(it>0)it else tokenTradeSum}
        val wins=firstInt(counts,"total_win","wins","win")
        val losses=firstInt(counts,"total_loss","losses","loss")
        val history=request(apiKey,"/wallet/v2/net-worth?wallet=$encoded&count=90&type=1d&direction=back&sort_type=asc")
        val historyData=history.optJSONObject("data")?.optJSONArray("history")?:history.optJSONArray("history")?:JSONArray()
        return BirdeyeWalletAnalytics(wallet,winRate,realizedPct,realized,unrealized,total,tradeCount,wins,losses,tokenRows,historyData,pnl)
    }
    fun recentSwaps(apiKey:String,wallet:String,afterTime:Long):List<WalletSwapSignal> {
        val enc=URLEncoder.encode(wallet,"UTF-8")
        val response=request(apiKey,"/trader/txs/seek_by_time?address=$enc&tx_type=swap&after_time=$afterTime&limit=100&ui_amount_mode=scaled")
        val data=response.optJSONObject("data")
        val items=data?.optJSONArray("items")?:data?.optJSONArray("transactions")?:response.optJSONArray("items")?:response.optJSONArray("transactions")?:JSONArray()
        val result=mutableListOf<WalletSwapSignal>()
        for(i in 0 until items.length()) {
            val tx=items.optJSONObject(i)?:continue
            val hash=tx.optString("tx_hash",tx.optString("txHash",tx.optString("signature","")))
            val ts=tx.optLong("block_unix_time",tx.optLong("blockTime",tx.optLong("timestamp",0L)))
            if(hash.isBlank())continue
            val base=tx.optJSONObject("base")
            val quote=tx.optJSONObject("quote")
            val legs=listOfNotNull(base,quote)
            val quoteSymbols=setOf("SOL","WSOL","USDC","USDT")
            val candidate=legs.firstOrNull{!quoteSymbols.contains(it.optString("symbol").uppercase())&&it.optString("address").isNotBlank()}?:base?:quote?:base?:quote
            val token=candidate?.optString("address",tx.optString("token_address",tx.optString("tokenAddress","")))?:tx.optString("token_address",tx.optString("tokenAddress",""))
            if(token.isBlank())continue
            val swapType=candidate?.optString("type_swap","")?.lowercase().orEmpty()
            val side=tx.optString("side",tx.optString("tx_type",tx.optString("type",""))).uppercase()
            val normalizedSide=when {
                swapType=="to"||side.contains("BUY")||side.contains("IN") -> "BUY"
                swapType=="from"||side.contains("SELL")||side.contains("OUT") -> "SELL"
                else -> ""
            }
            val symbol=candidate?.optString("symbol",tx.optString("symbol",tx.optString("token_symbol","TOKEN")))?:tx.optString("symbol","TOKEN")
            val price=firstNumber(candidate?:tx,"price","price_usd","priceUsd","token_price")
            val usd=firstNumber(tx,"volume_usd","amount_usd","value_usd","usd_value","volumeUsd")
            result.add(WalletSwapSignal(wallet,hash,token,symbol,normalizedSide,usd,price,ts))
        }
        return result
    }
    private fun firstNumber(o:JSONObject,vararg keys:String):Double {
        for(k in keys){val v=o.opt(k);if(v is Number)return v.toDouble();if(v is String)v.toDoubleOrNull()?.let{return it}}
        return 0.0
    }
    private fun firstInt(o:JSONObject,vararg keys:String):Int {
        for(k in keys){val v=o.opt(k);if(v is Number)return v.toInt();if(v is String)v.toIntOrNull()?.let{return it}}
        return 0
    }
}
