package com.winsmediatama.solanasniperai

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

class PaperMonitorWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        try {
            val engine=LocalPaperEngine(applicationContext)
            val open=engine.positions("OPEN")
            if(open.isEmpty())return@withContext Result.success()
            val addresses=open.map{it.tokenAddress}.filter{it.isNotBlank()}.distinct().take(30)
            if(addresses.isEmpty())return@withContext Result.success()
            val url=URL("https://api.dexscreener.com/latest/dex/tokens/"+addresses.joinToString(","))
            val connection=url.openConnection() as HttpURLConnection
            connection.connectTimeout=10000;connection.readTimeout=15000;connection.requestMethod="GET"
            val code=connection.responseCode
            if(code !in 200..299){connection.disconnect();return@withContext Result.retry()}
            val json=JSONObject(connection.inputStream.bufferedReader().use{it.readText()})
            connection.disconnect()
            val pairs=json.optJSONArray("pairs")
            val prices=mutableMapOf<String,Pair<Double,Double>>()
            if(pairs!=null)for(i in 0 until pairs.length()){
                val pair=pairs.optJSONObject(i)?:continue
                if(!pair.optString("chainId").equals("solana",true))continue
                val base=pair.optJSONObject("baseToken")?:continue
                val addr=base.optString("address")
                val price=pair.optString("priceUsd").toDoubleOrNull()?:continue
                val liquidity=pair.optJSONObject("liquidity")?.optDouble("usd",0.0)?:0.0
                val prior=prices[addr]
                if(prior==null||liquidity>prior.second)prices[addr]=price to liquidity
            }
            open.forEach{position->prices[position.tokenAddress]?.let{engine.updatePrice(position.id,it.first)}}
            Result.success()
        }catch(e:Exception){Result.retry()}
    }
}

object PaperMonitorScheduler {
    private const val WORK_NAME="solsniper-paper-monitor"
    fun schedule(context:Context) {
        val request=PeriodicWorkRequestBuilder<PaperMonitorWorker>(15,TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME,ExistingPeriodicWorkPolicy.KEEP,request)
    }
}
