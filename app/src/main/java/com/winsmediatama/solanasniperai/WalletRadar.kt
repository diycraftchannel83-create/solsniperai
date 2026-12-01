package com.winsmediatama.solanasniperai

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

private val WalletPanel = Color(0xFF131A28)
private val WalletBorder = Color(0xFF263349)
private val WalletCyan = Color(0xFF40D9F5)
private val WalletGreen = Color(0xFF40E38A)
private val WalletRed = Color(0xFFFF5C72)
private val WalletMuted = Color(0xFF8B9BB5)
private val WalletText = Color(0xFFEAF0FF)

private data class TrackedWallet(val address:String,val winRate:Double,val pnlPercent:Double,val trades:Int,val paperCopy:Boolean)

@Composable
internal fun WalletRadar(context:Context) {
    val prefs=context.getSharedPreferences("wallet_radar",Context.MODE_PRIVATE)
    var wallets by remember { mutableStateOf(loadWallets(prefs)) }
    var address by remember { mutableStateOf("") }
    var winRate by remember { mutableStateOf("90") }
    var pnl by remember { mutableStateOf("0") }
    var trades by remember { mutableStateOf("20") }
    var showOnly90 by remember { mutableStateOf(true) }
    var copyEnabled by remember { mutableStateOf(prefs.getBoolean("copy_enabled",false)) }
    var message by remember { mutableStateOf<String?>(null) }
    val displayed=wallets.filter { !showOnly90 || it.winRate>90.0 }.sortedByDescending { it.winRate }
    fun persist(list:List<TrackedWallet>) {
        val json=JSONArray()
        list.forEach { w -> json.put(JSONObject().put("address",w.address).put("winRate",w.winRate).put("pnl",w.pnlPercent).put("trades",w.trades).put("copy",w.paperCopy)) }
        prefs.edit().putString("wallets",json.toString()).apply()
        wallets=list
    }
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(11.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(WalletPanel,RoundedCornerShape(18.dp)).border(1.dp,WalletCyan.copy(alpha=.35f),RoundedCornerShape(18.dp)).padding(15.dp)) {
                Text("SMART WALLET RADAR",color=WalletCyan,fontSize=10.sp,fontWeight=FontWeight.Bold)
                Text("Copy Trading · Wallet Leaderboard",color=WalletText,fontSize=18.sp,fontWeight=FontWeight.Bold)
                Text("Filter wallets with win rate above 90%. Win-rate and PnL fields are manually entered until a wallet analytics data provider is integrated.",color=WalletMuted,fontSize=11.sp,modifier=Modifier.padding(top=5.dp))
            }
        }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                WalletMetric("TRACKED",wallets.size.toString(),Modifier.weight(1f))
                WalletMetric("WIN RATE >90%",wallets.count{it.winRate>90.0}.toString(),Modifier.weight(1f))
                WalletMetric("PAPER FOLLOW",if(copyEnabled)"ON" else "OFF",Modifier.weight(1f))
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(WalletPanel,RoundedCornerShape(15.dp)).padding(13.dp)) {
                Text("ADD WALLET TO WATCHLIST",color=WalletText,fontWeight=FontWeight.Bold,fontSize=12.sp)
                OutlinedTextField(value=address,onValueChange={address=it},label={Text("Wallet address")},singleLine=true,modifier=Modifier.fillMaxWidth())
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(winRate,{winRate=it},label={Text("Win rate %")},singleLine=true,modifier=Modifier.weight(1f))
                    OutlinedTextField(pnl,{pnl=it},label={Text("PnL %")},singleLine=true,modifier=Modifier.weight(1f))
                }
                OutlinedTextField(trades,{trades=it},label={Text("Sample trades")},singleLine=true,modifier=Modifier.fillMaxWidth())
                Button(onClick={
                    val wr=winRate.toDoubleOrNull();val p=pnl.toDoubleOrNull();val n=trades.toIntOrNull()
                    if(address.trim().length<32||wr==null||wr !in 0.0..100.0||p==null||n==null||n<1) message="Enter a valid wallet address, win rate, PnL and trade sample."
                    else if(wallets.any{it.address.equals(address.trim(),true)})message="Wallet already tracked."
                    else {persist(wallets+TrackedWallet(address.trim(),wr,p,n,false));message="Wallet added to watchlist.";address="";message=message}
                },modifier=Modifier.fillMaxWidth()) { Text("ADD TO WATCHLIST") }
                if(message!=null)Text(message!!,color=WalletCyan,fontSize=10.sp,modifier=Modifier.padding(top=5.dp))
            }
        }
        item {
            Row(verticalAlignment= androidx.compose.ui.Alignment.CenterVertically) {
                Text("SHOW ONLY WIN RATE >90%",color=WalletText,fontSize=11.sp,modifier=Modifier.weight(1f))
                Switch(showOnly90,{showOnly90=it})
            }
            Row(verticalAlignment= androidx.compose.ui.Alignment.CenterVertically) {
                Text("ENABLE PAPER COPY FOLLOW",color=WalletText,fontSize=11.sp,modifier=Modifier.weight(1f))
                Switch(copyEnabled,{copyEnabled=it;prefs.edit().putBoolean("copy_enabled",it).apply()})
            }
            Text("Paper-copy switch only records preference; it does not place or mirror transactions.",color=WalletMuted,fontSize=10.sp)
        }
        item { Text("WALLET CANDIDATES",color=WalletCyan,fontSize=11.sp,fontWeight=FontWeight.Bold) }
        if(displayed.isEmpty()) item { Text(if(showOnly90)"No wallets currently meet the >90% filter. Add tracked wallet data." else "No wallets added yet.",color=WalletMuted,fontSize=11.sp) }
        items(displayed) { wallet ->
            Column(Modifier.fillMaxWidth().background(WalletPanel,RoundedCornerShape(14.dp)).border(1.dp,WalletBorder,RoundedCornerShape(14.dp)).padding(13.dp)) {
                Row {
                    Text(wallet.address.take(6)+"…"+wallet.address.takeLast(6),color=WalletText,fontSize=12.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                    Text(String.format(java.util.Locale.US,"%.1f%% win",wallet.winRate),color=if(wallet.winRate>90)WalletGreen else WalletMuted,fontWeight=FontWeight.Bold,fontSize=12.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement=Arrangement.SpaceBetween,modifier=Modifier.fillMaxWidth()) {
                    WalletMetric("PNL",String.format(java.util.Locale.US,"%+.1f%%",wallet.pnlPercent),Modifier.weight(1f))
                    WalletMetric("SAMPLE",wallet.trades.toString()+" trades",Modifier.weight(1f))
                    WalletMetric("STATUS",if(wallet.winRate>90)"QUALIFIED" else "WATCH",Modifier.weight(1f))
                }
                Text("Performance data entered manually · verify on-chain history before following.",color=WalletMuted,fontSize=9.sp,modifier=Modifier.padding(top=6.dp))
                TextButton(onClick={persist(wallets.filterNot{it.address==wallet.address})}) { Text("REMOVE WALLET",color=WalletRed) }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(Color(0xFF2A1B26),RoundedCornerShape(14.dp)).padding(13.dp)) {
                Text("DATA / EXECUTION SAFETY",color=WalletRed,fontWeight=FontWeight.Bold,fontSize=11.sp)
                Text("Win rate alone is not proof of profitability. Require adequate trade count, net PnL after fees, max drawdown, average win/loss, holding time and rug exposure. Live copy trading is not implemented; no private keys or transactions are used.",color=WalletMuted,fontSize=10.sp)
            }
        }
    }
}

@Composable
private fun WalletMetric(label:String,value:String,modifier:Modifier=Modifier) {
    Column(modifier.background(WalletPanel,RoundedCornerShape(10.dp)).border(1.dp,WalletBorder,RoundedCornerShape(10.dp)).padding(9.dp)) {
        Text(label,color=WalletMuted,fontSize=8.sp,fontWeight=FontWeight.Bold)
        Text(value,color=WalletCyan,fontSize=12.sp,fontWeight=FontWeight.Bold)
    }
}

private fun loadWallets(prefs:android.content.SharedPreferences):List<TrackedWallet> {
    return try {
        val array=JSONArray(prefs.getString("wallets","[]"))
        (0 until array.length()).mapNotNull { i ->
            val o=array.optJSONObject(i)?:return@mapNotNull null
            TrackedWallet(o.optString("address"),o.optDouble("winRate"),o.optDouble("pnl"),o.optInt("trades"),o.optBoolean("copy"))
        }
    } catch(_:Exception){ emptyList() }
}
