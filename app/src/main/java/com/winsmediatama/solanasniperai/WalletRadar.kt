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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private val WalletPanel=Color(0xFF131A28)
private val WalletBorder=Color(0xFF263349)
private val WalletCyan=Color(0xFF40D9F5)
private val WalletGreen=Color(0xFF40E38A)
private val WalletRed=Color(0xFFFF5C72)
private val WalletMuted=Color(0xFF8B9BB5)
private val WalletText=Color(0xFFEAF0FF)

private data class TrackedWallet(val address:String,val winRate:Double,val netPnlPercent:Double,val trades:Int,val maxDrawdown:Double,val profitFactor:Double,val avgLossPercent:Double,val ageDays:Int,val activeDays30:Int,val analyticsVerified:Boolean=false)
private data class WalletCriteria(val minWinRate:Double=90.0,val minNetPnl:Double=0.0,val minTrades:Int=50,val maxDrawdown:Double=20.0,val minProfitFactor:Double=2.0,val maxAvgLoss:Double=5.0,val minAgeDays:Int=30,val minActiveDays:Int=5)
private fun walletScore(w:TrackedWallet):Int {
 val win=(w.winRate/100*25).coerceIn(0.0,25.0)
 val pnl=(if(w.netPnlPercent>=100)25.0 else if(w.netPnlPercent>0)w.netPnlPercent/100*25 else 0.0).coerceIn(0.0,25.0)
 val pf=(w.profitFactor/4*15).coerceIn(0.0,15.0)
 val dd=((1-w.maxDrawdown/40)*15).coerceIn(0.0,15.0)
 val sample=w.trades.coerceAtMost(250)/250.0*5
 val activity=w.activeDays30.coerceAtMost(30)/30.0*5
 val loss=((1-w.avgLossPercent/10)*10).coerceIn(0.0,10.0)
 return (win+pnl+pf+dd+sample+activity+loss).toInt().coerceIn(0,100)
}
private fun qualified(w:TrackedWallet,c:WalletCriteria)=w.analyticsVerified&&w.winRate>=c.minWinRate&&w.netPnlPercent>c.minNetPnl&&w.trades>=c.minTrades&&w.maxDrawdown<=c.maxDrawdown&&w.profitFactor>=c.minProfitFactor&&w.avgLossPercent<=c.maxAvgLoss&&w.ageDays>=c.minAgeDays&&w.activeDays30>=c.minActiveDays

@Composable
internal fun WalletRadar(context:Context) {
 val prefs=context.getSharedPreferences("wallet_radar",Context.MODE_PRIVATE)
 var wallets by remember{mutableStateOf(loadWallets(prefs))}
 var address by remember{mutableStateOf("")}
 var wr by remember{mutableStateOf("90")};var pnl by remember{mutableStateOf("0")};var trades by remember{mutableStateOf("50")}
 var dd by remember{mutableStateOf("20")};var pf by remember{mutableStateOf("2.0")};var avgLoss by remember{mutableStateOf("5")}
 var age by remember{mutableStateOf("30")};var active by remember{mutableStateOf("5")}
 var onlyQualified by remember{mutableStateOf(true)};var showCriteria by remember{mutableStateOf(false)}
 var paperFollow by remember{mutableStateOf(prefs.getBoolean("paper_follow",false))}
 var criteria by remember{mutableStateOf(loadCriteria(prefs))};var message by remember{mutableStateOf<String?>(null)}
 var balance by remember{mutableStateOf(prefs.getString("paper_balance","5")?: "5")}
 var copyAmount by remember{mutableStateOf(prefs.getString("copy_amount","0.05")?: "0.05")}
 var maxWallet by remember{mutableStateOf(prefs.getString("max_wallet_position","0.25")?: "0.25")}
 var dailyStop by remember{mutableStateOf(prefs.getString("daily_loss_limit","0.5")?: "0.5")}
 var birdeyeKey by remember{mutableStateOf(prefs.getString("birdeye_key","")?: "")}
 var analyticsSummary by remember{mutableStateOf<String?>(null)}\n var analyticsVerified by remember{mutableStateOf(false)}
 var analyticsBusy by remember{mutableStateOf(false)}
 val scope= rememberCoroutineScope()
 val ranked=wallets.sortedByDescending{walletScore(it)}
 val shown=ranked.filter{!onlyQualified||qualified(it,criteria)}
 fun saveWallets(list:List<TrackedWallet>){val a=JSONArray();list.forEach{w->a.put(JSONObject().put("address",w.address).put("wr",w.winRate).put("pnl",w.netPnlPercent).put("trades",w.trades).put("dd",w.maxDrawdown).put("pf",w.profitFactor).put("avgLoss",w.avgLossPercent).put("age",w.ageDays).put("active",w.activeDays30).put("verified",w.analyticsVerified))};prefs.edit().putString("wallets",a.toString()).apply();wallets=list}
 fun saveCriteria(c:WalletCriteria){prefs.edit().putString("criteria",JSONObject().put("wr",c.minWinRate).put("pnl",c.minNetPnl).put("trades",c.minTrades).put("dd",c.maxDrawdown).put("pf",c.minProfitFactor).put("loss",c.maxAvgLoss).put("age",c.minAgeDays).put("active",c.minActiveDays).toString()).apply();criteria=c}
 LazyColumn(contentPadding=PaddingValues(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
  item{Column(Modifier.fillMaxWidth().background(WalletPanel,RoundedCornerShape(18.dp)).border(1.dp,WalletCyan.copy(alpha=.35f),RoundedCornerShape(18.dp)).padding(15.dp)){Text("SMART WALLET RADAR",color=WalletCyan,fontSize=10.sp,fontWeight=FontWeight.Bold);Text("Performance Ranking · Paper Follow",color=WalletText,fontSize=17.sp,fontWeight=FontWeight.Bold);Text("Birdeye API can verify PnL, win rate and trades. Drawdown, profit factor, loss, wallet age and activity remain user-entered until fully derived from complete history.",color=WalletMuted,fontSize=10.sp,modifier=Modifier.padding(top=6.dp))}}
  item{Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){WalletMetric("TRACKED",wallets.size.toString(),Modifier.weight(1f));WalletMetric("QUALIFIED",wallets.count{qualified(it,criteria)}.toString(),Modifier.weight(1f));WalletMetric("PAPER FOLLOW",if(paperFollow)"ON" else "OFF",Modifier.weight(1f))}}
  item{Column(Modifier.fillMaxWidth().background(WalletPanel,RoundedCornerShape(14.dp)).border(1.dp,WalletCyan.copy(alpha=.3f),RoundedCornerShape(14.dp)).padding(12.dp)){
   Text("REAL ON-CHAIN ANALYTICS · BIRDEYE",color=WalletCyan,fontWeight=FontWeight.Bold,fontSize=11.sp)
   Text("Connect a Birdeye API key. Wallet PnL, win rate and trade-count data will be pulled from API. API key is stored locally in app preferences.",color=WalletMuted,fontSize=9.sp)
   OutlinedTextField(birdeyeKey,{birdeyeKey=it;prefs.edit().putString("birdeye_key",it).apply()},label={Text("Birdeye API key")},singleLine=true,modifier=Modifier.fillMaxWidth())
   Button(enabled=!analyticsBusy&&birdeyeKey.isNotBlank()&&address.isNotBlank(),onClick={
    analyticsBusy=true;analyticsSummary=null
    scope.launch{
     val result=withContext(Dispatchers.IO){runCatching{BirdeyeWalletApi.analyze(birdeyeKey,address.trim(),"all")}}
     result.onSuccess{a->
      wr=String.format(Locale.US,"%.2f",a.winRate);pnl=String.format(Locale.US,"%.2f",a.netPnlPercent)
      trades=a.tradeCount.toString()
      analyticsVerified=true\n      analyticsSummary="REAL API · Win rate %.2f%% · Trades %d · Realized PnL $%.2f · Unrealized $%.2f · Tokens %d".format(Locale.US,a.winRate,a.tradeCount,a.realizedPnlUsd,a.unrealizedPnlUsd,a.tokenRows.length())
      message="Birdeye analytics loaded. Other quality metrics still need verified calculation."
     }.onFailure{analyticsSummary="API error: "+(it.message?: "unknown error")}
     analyticsBusy=false
    }
   },modifier=Modifier.fillMaxWidth()){Text(if(analyticsBusy)"FETCHING WALLET ANALYTICS…" else "ANALYZE WALLET ON-CHAIN")}
   analyticsSummary?.let{Text(it,color=if(it.startsWith("API error"))WalletRed else WalletGreen,fontSize=10.sp,modifier=Modifier.padding(top=6.dp))}
  }}
  item{Column(Modifier.fillMaxWidth().background(WalletPanel,RoundedCornerShape(14.dp)).padding(12.dp)){
   Text("ADD WALLET PERFORMANCE",color=WalletText,fontSize=12.sp,fontWeight=FontWeight.Bold)
   OutlinedTextField(address,{address=it;analyticsVerified=false;analyticsSummary=null},label={Text("Wallet address")},singleLine=true,modifier=Modifier.fillMaxWidth())
   Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(wr,{wr=it},label={Text("Win rate %")},singleLine=true,modifier=Modifier.weight(1f));OutlinedTextField(pnl,{pnl=it},label={Text("Net PnL %")},singleLine=true,modifier=Modifier.weight(1f))}
   Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(trades,{trades=it},label={Text("Closed trades")},singleLine=true,modifier=Modifier.weight(1f));OutlinedTextField(dd,{dd=it},label={Text("Max DD %")},singleLine=true,modifier=Modifier.weight(1f))}
   Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(pf,{pf=it},label={Text("Profit factor")},singleLine=true,modifier=Modifier.weight(1f));OutlinedTextField(avgLoss,{avgLoss=it},label={Text("Avg loss %")},singleLine=true,modifier=Modifier.weight(1f))}
   Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(age,{age=it},label={Text("Wallet age days")},singleLine=true,modifier=Modifier.weight(1f));OutlinedTextField(active,{active=it},label={Text("Active days / 30")},singleLine=true,modifier=Modifier.weight(1f))}
   Button(onClick={val vals=listOf(wr.toDoubleOrNull(),pnl.toDoubleOrNull(),dd.toDoubleOrNull(),pf.toDoubleOrNull(),avgLoss.toDoubleOrNull());val n=trades.toIntOrNull();val a=age.toIntOrNull();val act=active.toIntOrNull()
    val v0=vals[0]?:-1.0;val v1=vals[1]?:0.0;val v2=vals[2]?:-1.0;val v3=vals[3]?:-1.0;val v4=vals[4]?:-1.0
    if(address.trim().length<32||vals.any{it==null}||n==null||a==null||act==null||v0 !in 0.0..100.0||n<0||a<0||act !in 0..30||v2<0||v3<0||v4<0)message="Check address and numeric values."
    else if(wallets.any{it.address.equals(address.trim(),true)})message="Wallet already tracked."
    else{saveWallets(wallets+TrackedWallet(address.trim(),v0,v1,n,v2,v3,v4,a,act,analyticsVerified));address="";message="Added. Verify against actual on-chain history."}},modifier=Modifier.fillMaxWidth()){Text("ADD / SCORE WALLET")}
   message?.let{Text(it,color=WalletCyan,fontSize=10.sp,modifier=Modifier.padding(top=5.dp))}
  }}
  item{Column{Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("SHOW QUALIFIED ONLY",color=WalletText,fontSize=11.sp,modifier=Modifier.weight(1f));Switch(onlyQualified,{onlyQualified=it})};Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("PAPER FOLLOW MODE",color=WalletText,fontSize=11.sp,modifier=Modifier.weight(1f));Switch(paperFollow,{paperFollow=it;prefs.edit().putBoolean("paper_follow",it).apply()})};Text("Toggle only saves intent; automated trade mirroring is not connected.",color=WalletMuted,fontSize=9.sp);TextButton(onClick={showCriteria=!showCriteria}){Text(if(showCriteria)"HIDE QUALITY GATE" else "EDIT QUALITY GATE")}}}
  if(showCriteria)item{Column(Modifier.fillMaxWidth().background(WalletPanel,RoundedCornerShape(14.dp)).padding(12.dp)){
   Text("QUALITY GATE THRESHOLDS",color=WalletCyan,fontWeight=FontWeight.Bold,fontSize=11.sp)
   var cWr by remember(criteria){mutableStateOf(criteria.minWinRate.toString())};var cPnl by remember(criteria){mutableStateOf(criteria.minNetPnl.toString())};var cTrades by remember(criteria){mutableStateOf(criteria.minTrades.toString())};var cDd by remember(criteria){mutableStateOf(criteria.maxDrawdown.toString())};var cPf by remember(criteria){mutableStateOf(criteria.minProfitFactor.toString())};var cLoss by remember(criteria){mutableStateOf(criteria.maxAvgLoss.toString())};var cAge by remember(criteria){mutableStateOf(criteria.minAgeDays.toString())};var cActive by remember(criteria){mutableStateOf(criteria.minActiveDays.toString())}
   OutlinedTextField(cWr,{cWr=it},label={Text("Minimum win rate %")},singleLine=true,modifier=Modifier.fillMaxWidth());OutlinedTextField(cPnl,{cPnl=it},label={Text("Minimum net PnL %")},singleLine=true,modifier=Modifier.fillMaxWidth());OutlinedTextField(cTrades,{cTrades=it},label={Text("Minimum closed trades")},singleLine=true,modifier=Modifier.fillMaxWidth());OutlinedTextField(cDd,{cDd=it},label={Text("Maximum drawdown %")},singleLine=true,modifier=Modifier.fillMaxWidth());OutlinedTextField(cPf,{cPf=it},label={Text("Minimum profit factor")},singleLine=true,modifier=Modifier.fillMaxWidth());OutlinedTextField(cLoss,{cLoss=it},label={Text("Maximum avg loss %")},singleLine=true,modifier=Modifier.fillMaxWidth());OutlinedTextField(cAge,{cAge=it},label={Text("Minimum wallet age days")},singleLine=true,modifier=Modifier.fillMaxWidth());OutlinedTextField(cActive,{cActive=it},label={Text("Minimum active days / 30")},singleLine=true,modifier=Modifier.fillMaxWidth())
   Button(onClick={saveCriteria(WalletCriteria(cWr.toDoubleOrNull()?:criteria.minWinRate,cPnl.toDoubleOrNull()?:criteria.minNetPnl,cTrades.toIntOrNull()?:criteria.minTrades,cDd.toDoubleOrNull()?:criteria.maxDrawdown,cPf.toDoubleOrNull()?:criteria.minProfitFactor,cLoss.toDoubleOrNull()?:criteria.maxAvgLoss,cAge.toIntOrNull()?:criteria.minAgeDays,cActive.toIntOrNull()?:criteria.minActiveDays))},modifier=Modifier.fillMaxWidth()){Text("SAVE QUALITY GATE")}
  }}
  item{Column(Modifier.fillMaxWidth().background(WalletPanel,RoundedCornerShape(14.dp)).padding(12.dp)){Text("PAPER COPY RISK SETTINGS",color=WalletCyan,fontWeight=FontWeight.Bold,fontSize=11.sp);Text("Saved configuration only. Copy execution engine is not implemented.",color=WalletMuted,fontSize=9.sp)
   OutlinedTextField(balance,{balance=it;prefs.edit().putString("paper_balance",it).apply()},label={Text("Initial balance (SOL)")},singleLine=true,modifier=Modifier.fillMaxWidth());OutlinedTextField(copyAmount,{copyAmount=it;prefs.edit().putString("copy_amount",it).apply()},label={Text("Copy amount / trade (SOL)")},singleLine=true,modifier=Modifier.fillMaxWidth());OutlinedTextField(maxWallet,{maxWallet=it;prefs.edit().putString("max_wallet_position",it).apply()},label={Text("Max position per wallet (SOL)")},singleLine=true,modifier=Modifier.fillMaxWidth());OutlinedTextField(dailyStop,{dailyStop=it;prefs.edit().putString("daily_loss_limit",it).apply()},label={Text("Daily loss stop (SOL)")},singleLine=true,modifier=Modifier.fillMaxWidth())
  }}
  item{Text("LEADERBOARD · SCORE 0–100",color=WalletCyan,fontSize=11.sp,fontWeight=FontWeight.Bold)}
  if(shown.isEmpty())item{Text(if(onlyQualified)"No candidates pass all quality criteria." else "Add wallet candidates to begin.",color=WalletMuted,fontSize=11.sp)}
  items(shown,key={it.address}){w->val q=qualified(w,criteria);Column(Modifier.fillMaxWidth().background(WalletPanel,RoundedCornerShape(14.dp)).border(1.dp,if(q)WalletGreen.copy(alpha=.35f)else WalletBorder,RoundedCornerShape(14.dp)).padding(12.dp)){
   Row{Column(Modifier.weight(1f)){Text(w.address.take(6)+"…"+w.address.takeLast(6),color=WalletText,fontWeight=FontWeight.Bold,fontSize=12.sp);Text(if(q)"QUALIFIED · API VERIFIED" else if(w.analyticsVerified)"VERIFIED DATA · GATE FAIL" else "UNVERIFIED · WATCHLIST",color=if(q)WalletGreen else WalletMuted,fontSize=9.sp)};Text("${walletScore(w)}/100",color=WalletCyan,fontWeight=FontWeight.ExtraBold,fontSize=20.sp)}
   Spacer(Modifier.height(7.dp));Row(horizontalArrangement=Arrangement.spacedBy(5.dp),modifier=Modifier.fillMaxWidth()){WalletMetric("WIN RATE",String.format(Locale.US,"%.1f%%",w.winRate),Modifier.weight(1f));WalletMetric("NET PNL",String.format(Locale.US,"%+.1f%%",w.netPnlPercent),Modifier.weight(1f));WalletMetric("TRADES",w.trades.toString(),Modifier.weight(1f))}
   Spacer(Modifier.height(5.dp));Row(horizontalArrangement=Arrangement.spacedBy(5.dp),modifier=Modifier.fillMaxWidth()){WalletMetric("MAX DD",String.format(Locale.US,"%.1f%%",w.maxDrawdown),Modifier.weight(1f));WalletMetric("PF",String.format(Locale.US,"%.2f",w.profitFactor),Modifier.weight(1f));WalletMetric("AVG LOSS",String.format(Locale.US,"%.1f%%",w.avgLossPercent),Modifier.weight(1f))}
   Text("Age ${w.ageDays}d · active ${w.activeDays30}/30d",color=WalletMuted,fontSize=9.sp,modifier=Modifier.padding(top=5.dp));Text("Score weights: Win rate 25 · PnL 25 · PF 15 · drawdown 15 · sample/activity 10 · loss control 10",color=WalletMuted,fontSize=8.sp,modifier=Modifier.padding(top=3.dp));TextButton(onClick={saveWallets(wallets.filterNot{it.address==w.address})}){Text("REMOVE",color=WalletRed)}
  }} 
  item{Column(Modifier.fillMaxWidth().background(Color(0xFF2A1B26),RoundedCornerShape(14.dp)).padding(12.dp)){Text("DATA / EXECUTION SAFETY",color=WalletRed,fontWeight=FontWeight.Bold,fontSize=11.sp);Text("Wallet is QUALIFIED only if every gate passes: win rate, net PnL, trade count, drawdown, PF, average loss, wallet age and activity. Metrics are manual/unverified; net-of-fees data is not assured. On-chain analytics and paper-copy execution are not integrated. No private keys or real trades.",color=WalletMuted,fontSize=10.sp)}}
 }
}
@Composable
private fun WalletMetric(label:String,value:String,modifier:Modifier=Modifier){Column(modifier.background(WalletPanel,RoundedCornerShape(9.dp)).border(1.dp,WalletBorder,RoundedCornerShape(9.dp)).padding(7.dp)){Text(label,color=WalletMuted,fontSize=7.sp,fontWeight=FontWeight.Bold);Text(value,color=WalletCyan,fontSize=11.sp,fontWeight=FontWeight.Bold)}}
private fun loadWallets(prefs:android.content.SharedPreferences):List<TrackedWallet> = try{val a=JSONArray(prefs.getString("wallets","[]"));(0 until a.length()).mapNotNull{i->val o=a.optJSONObject(i)?:return@mapNotNull null;TrackedWallet(o.optString("address"),o.optDouble("wr"),o.optDouble("pnl"),o.optInt("trades"),o.optDouble("dd"),o.optDouble("pf"),o.optDouble("avgLoss"),o.optInt("age"),o.optInt("active"),o.optBoolean("verified",false))}}catch(_:Exception){emptyList()}
private fun loadCriteria(prefs:android.content.SharedPreferences):WalletCriteria=try{val o=JSONObject(prefs.getString("criteria","{}"));WalletCriteria(o.optDouble("wr",90.0),o.optDouble("pnl",0.0),o.optInt("trades",50),o.optDouble("dd",20.0),o.optDouble("pf",2.0),o.optDouble("loss",5.0),o.optInt("age",30),o.optInt("active",5))}catch(_:Exception){WalletCriteria()}
