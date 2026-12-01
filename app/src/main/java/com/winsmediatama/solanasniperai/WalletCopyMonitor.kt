package com.winsmediatama.solanasniperai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class WalletCopyRun(val copied:Int,val closed:Int,val skipped:Int,val message:String)

object WalletCopyMonitor {
    suspend fun poll(context:Context,engine:LocalPaperEngine,maxPositions:Int):WalletCopyRun=withContext(Dispatchers.IO){
        val prefs=context.getSharedPreferences("wallet_radar",Context.MODE_PRIVATE)
        if(!prefs.getBoolean("paper_follow",false))return@withContext WalletCopyRun(0,0,0,"Paper follow disabled")
        val apiKey=prefs.getString("birdeye_key","")?.trim().orEmpty()
        if(apiKey.isBlank())return@withContext WalletCopyRun(0,0,0,"Birdeye API key missing")
        val wallets=try{JSONArray(prefs.getString("wallets","[]"))}catch(_:Exception){JSONArray()}
        if(wallets.length()==0)return@withContext WalletCopyRun(0,0,0,"No tracked wallets")
        val criteria=try{JSONObject(prefs.getString("criteria","{}"))}catch(_:Exception){JSONObject()}
        val minWr=criteria.optDouble("wr",90.0);val minPnl=criteria.optDouble("pnl",0.0);val minTrades=criteria.optInt("trades",50)
        val maxDd=criteria.optDouble("dd",20.0);val minPf=criteria.optDouble("pf",2.0);val maxLoss=criteria.optDouble("loss",5.0)
        val minAge=criteria.optInt("age",30);val minActive=criteria.optInt("active",5)
        val copyAmount=(prefs.getString("copy_amount","0.05")?.toDoubleOrNull()?:0.05).coerceAtLeast(0.001)
        val maxWallet=(prefs.getString("max_wallet_position","0.25")?.toDoubleOrNull()?:0.25).coerceAtLeast(0.001)
        val dailyLimit=(prefs.getString("daily_loss_limit","0.5")?.toDoubleOrNull()?:0.5).coerceAtLeast(0.001)
        val startBalance=engine.initialBalanceSol()
        val dayKey=java.text.SimpleDateFormat("yyyyMMdd",java.util.Locale.US).format(java.util.Date())
        val savedDay=prefs.getString("copy_day","")
        if(savedDay!=dayKey)prefs.edit().putString("copy_day",dayKey).putFloat("copy_day_start_equity",engine.equitySol().toFloat()).apply()
        val dayStart=prefs.getFloat("copy_day_start_equity",startBalance.toFloat()).toDouble()
        val dayLoss=engine.equitySol()-dayStart
        if(dayLoss<=-dailyLimit)return@withContext WalletCopyRun(0,0,0,"Daily wallet-copy loss limit reached")
        var copied=0;var closed=0;var skipped=0;val messages=mutableListOf<String>()
        for(i in 0 until wallets.length()){
            val w=wallets.optJSONObject(i)?:continue
            val addr=w.optString("address")
            if(addr.isBlank())continue
            val wr=w.optDouble("wr",0.0);val pnl=w.optDouble("pnl",0.0);val trades=w.optInt("trades",0)
            val dd=w.optDouble("dd",100.0);val pf=w.optDouble("pf",0.0);val avgLoss=w.optDouble("avgLoss",100.0);val age=w.optInt("age",0);val active=w.optInt("active",0)
            val pass=w.optBoolean("verified",false)&&wr>=minWr&&pnl>minPnl&&trades>=minTrades&&dd<=maxDd&&pf>=minPf&&avgLoss<=maxLoss&&age>=minAge&&active>=minActive
            if(!pass){skipped++;continue}
            val cursorKey="wallet_cursor_"+addr
            var cursor=prefs.getLong(cursorKey,0L)
            if(cursor==0L){cursor=System.currentTimeMillis()/1000-30;prefs.edit().putLong(cursorKey,cursor).apply()}
            val signals=try{BirdeyeWalletApi.recentSwaps(apiKey,addr,cursor)}catch(e:Exception){messages.add(addr.take(6)+": "+(e.message?: "API error"));continue}
            if(signals.isEmpty())continue
            val newCursor=signals.maxOfOrNull{it.timestamp}?:cursor
            for(sig in signals.sortedBy{it.timestamp}){
                val dedupe="copied_"+sig.txHash+"_"+sig.tokenAddress
                if(prefs.getBoolean(dedupe,false))continue
                val side=sig.side
                if(side=="BUY"){
                    if(sig.tokenAddress.isBlank()){skipped++;continue}
                    val price=if(sig.priceUsd>0)sig.priceUsd else {
                        val priceMap=MarketApi.refreshPricesAwait(listOf(sig.tokenAddress)).getOrNull()?:emptyMap()
                        priceMap[sig.tokenAddress]?:0.0
                    }
                    if(price<=0){skipped++;continue}
                    val allocationsKey="wallet_allocations_"+addr
                    val allocations=try{JSONObject(prefs.getString(allocationsKey,"{}"))}catch(_:Exception){JSONObject()}
                    val allocated=allocations.optDouble("total",0.0)
                    val amount=minOf(copyAmount,maxWallet-allocated)
                    if(amount<=0.000001){skipped++;continue}
                    val entry=engine.openPosition(sig.tokenAddress,sig.symbol,sig.symbol,amount,price,maxPositions)
                    if(entry.isSuccess){copied++;allocations.put("total",allocated+amount).put(sig.tokenAddress,amount);prefs.edit().putString(allocationsKey,allocations.toString()).putBoolean(dedupe,true).apply()}else skipped++
                }else if(side=="SELL"){
                    val matching=engine.positions("OPEN").filter{it.tokenAddress.equals(sig.tokenAddress,true)}
                    matching.forEach{p->engine.closePosition(p.id,p.currentPrice,"WALLET_COPY_EXIT");closed++}
                    val allocationsKey="wallet_allocations_"+addr
                    val allocations=try{JSONObject(prefs.getString(allocationsKey,"{}"))}catch(_:Exception){JSONObject()}
                    val released=allocations.optDouble(sig.tokenAddress,0.0)
                    allocations.remove(sig.tokenAddress);allocations.put("total",(allocations.optDouble("total",0.0)-released).coerceAtLeast(0.0))
                    prefs.edit().putString(allocationsKey,allocations.toString()).putBoolean(dedupe,true).apply()
                }else skipped++
            }
            prefs.edit().putLong(cursorKey,newCursor).apply()
        }
        if(messages.isNotEmpty())messages.take(2).forEach{ }
        WalletCopyRun(copied,closed,skipped,if(messages.isEmpty())"Wallet copy poll completed" else messages.take(2).joinToString("; "))
    }
}
