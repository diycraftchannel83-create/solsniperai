package com.winsmediatama.solanasniperai

import android.os.Bundle
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType

private val Night = Color(0xFF090C15)
private val Panel = Color(0xFF131A28)
private val PanelBorder = Color(0xFF263349)
private val Violet = Color(0xFF9B70FF)
private val Cyan = Color(0xFF40D9F5)
private val Green = Color(0xFF40E38A)
private val Red = Color(0xFFFF5C72)
private val Muted = Color(0xFF8B9BB5)
private val TextMain = Color(0xFFEAF0FF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PaperMonitorScheduler.schedule(this)
        setContent { SniperRoot() }
    }
}

private enum class Screen { Dashboard, Scanner, Signals, Positions, Journal, WalletRadar, Settings }
data class Token(val symbol:String,val name:String,val score:Int,val price:String,val move:String,val liquidity:String,val volume:String,val signal:String,val tokenAddress:String="",val priceUsd:Double=0.0,val pairAddress:String="",val solUsdPrice:Double=0.0)

@Composable
private fun SniperRoot() {
    val context=LocalContext.current
    val paperEngine= remember { LocalPaperEngine(context) }
    var screen by remember { mutableStateOf(Screen.Dashboard) }
    var botRunning by remember { mutableStateOf(false) }
    val localPrefs=context.getSharedPreferences("solsniper_local_settings",android.content.Context.MODE_PRIVATE)
    var paperMode by remember { mutableStateOf(localPrefs.getBoolean("paper_enabled",true)) }
    var maxPositions by remember { mutableIntStateOf(localPrefs.getInt("max_positions",3).coerceIn(1,100)) }
    var scanCount by remember { mutableIntStateOf(0) }
    var scanTokens by remember { mutableStateOf<List<Token>>(emptyList()) }
    var refreshLocal by remember { mutableIntStateOf(0) }
    val localPositions=remember(refreshLocal) { paperEngine.positions() }
    val journal=remember(refreshLocal) { paperEngine.journalEvents() }
    val stats=remember(refreshLocal) { paperEngine.stats() }
    val lifecycleOwner=LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer=LifecycleEventObserver { _, event -> if(event==Lifecycle.Event.ON_RESUME) refreshLocal++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(botRunning,paperMode,lifecycleOwner) {
        if(botRunning && paperMode) lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(isActive) {
                val result=MarketApi.scanSolanaAwait()
                result.onSuccess { candidates ->
                    scanTokens=candidates
                    scanCount++
                    val eligible=candidates.filter { it.score>=78 && it.signal.contains("RISK OBSERVATION") && !it.signal.contains("REJECT") && it.tokenAddress.isNotBlank() && it.priceUsd>0 }
                    var open=paperEngine.positions("OPEN")
                    for(token in eligible) {
                        if(open.size>=maxPositions) break
                        if(open.any{it.tokenAddress.equals(token.tokenAddress,true)})continue
                        val entry=paperEngine.openPosition(token.tokenAddress,token.symbol,token.name,0.002,token.priceUsd,maxPositions,solUsdPrice=token.solUsdPrice)
                        if(entry.isSuccess)open=paperEngine.positions("OPEN")
                    }
                    // Auto paper-copy follows only wallets that pass the saved quality gate.
                    runCatching { WalletCopyMonitor.poll(context,paperEngine,maxPositions) }
                    refreshLocal++
                }
                delay(30_000)
            }
        }
    }
    LaunchedEffect(lifecycleOwner,paperMode) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(isActive) {
                val open=paperEngine.positions("OPEN")
                if(open.isNotEmpty()) {
                    MarketApi.refreshPricesAwait(open.map{it.tokenAddress}).onSuccess { prices ->
                        open.forEach { position -> prices[position.tokenAddress]?.let { paperEngine.updatePrice(position.id,it) } }
                        refreshLocal++
                    }
                }
                delay(3_000)
            }
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(background=Night,surface=Panel,primary=Violet,secondary=Cyan)) {
        Scaffold(
            containerColor=Night,
            topBar={ Header(botRunning,paperMode,onSettings={screen=Screen.Settings}) },
            bottomBar={
                NavigationBar(containerColor=Panel) {
                    val entries=listOf(Screen.Dashboard,Screen.Scanner,Screen.Signals,Screen.Positions,Screen.Journal,Screen.WalletRadar,Screen.Settings)
                    val labels=listOf("Home","Scan","Signals","Positions","Journal","Wallets","Settings")
                    val icons=listOf(Icons.Default.Dashboard,Icons.Default.Search,Icons.Default.Bolt,Icons.Default.ShowChart,Icons.Default.History,Icons.Default.AccountBalanceWallet,Icons.Default.Settings)
                    entries.forEachIndexed { index, entry ->
                        NavigationBarItem(selected=screen==entry,onClick={screen=entry},icon={Icon(icons[index],contentDescription=labels[index])},label={Text(labels[index],fontSize=9.sp)},colors=NavigationBarItemDefaults.colors(selectedIconColor=Cyan,selectedTextColor=Cyan,indicatorColor=PanelBorder,unselectedIconColor=Muted,unselectedTextColor=Muted))
                    }
                }
            }
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when(screen) {
                    Screen.Dashboard -> Dashboard(botRunning,paperMode,maxPositions,scanCount,scanTokens,localPositions,stats.first,stats.second,paperEngine.equitySol(),paperEngine.availableBalanceSol(),onToggle={botRunning=it},onScan={scanCount++;MarketApi.scanSolana { scanResult -> scanResult.onSuccess { scanTokens=it } }},onNavigate={screen=it})
                    Screen.Scanner -> Scanner(paperEnabled=paperMode,onScan={scanCount++},scanCount=scanCount,onResults={scanTokens=it},onPaperEntry={token,amount ->
                        val result=paperEngine.openPosition(token.tokenAddress,token.symbol,token.name,amount,token.priceUsd,maxPositions,solUsdPrice=token.solUsdPrice)
                        result.onSuccess { refreshLocal++ }
                        result
                    })
                    Screen.Signals -> Signals(scanTokens)
                    Screen.Positions -> Positions(localPositions,onRefresh={
                        val open=paperEngine.positions("OPEN")
                        MarketApi.refreshPrices(open.map{it.tokenAddress}) { result ->
                            result.onSuccess { prices -> open.forEach { position -> prices[position.tokenAddress]?.let { paperEngine.updatePrice(position.id,it) } };refreshLocal++ }
                            result.onFailure { refreshLocal++ }
                        }
                    },onClose={position,price,reason -> paperEngine.closePosition(position.id,price,reason).onSuccess{refreshLocal++}})
                    Screen.Journal -> Journal(journal)
                    Screen.WalletRadar -> WalletRadar(context)
                    Screen.Settings -> Settings(botRunning,paperMode,paperEngine.initialBalanceSol(),maxPositions,onRunning={botRunning=it},onPaper={paperMode=it;localPrefs.edit().putBoolean("paper_enabled",it).apply()},onResetBalance={amount -> paperEngine.resetPaperTrading(amount).onSuccess{refreshLocal++}},onMaxPositions={value -> maxPositions=value;localPrefs.edit().putInt("max_positions",value).apply()})
                }
            }
        }
    }
}

@Composable
private fun Header(running:Boolean,paper:Boolean,onSettings:()->Unit) {
    Row(Modifier.fillMaxWidth().background(Night).padding(horizontal=16.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("SOLANA  /  SNIPER AI",color=Cyan,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.2.sp)
            Text("Momentum Terminal",color=TextMain,fontSize=19.sp,fontWeight=FontWeight.Bold)
        }
        Column(horizontalAlignment=Alignment.End) {
            ChipText(if(running)"RUNNING" else "STOPPED",if(running)Green else Muted)
            Text(if(paper)"PAPER MODE" else "LIVE LOCKED",color=Violet,fontSize=9.sp,modifier=Modifier.padding(top=3.dp))
        }
        IconButton(onClick=onSettings) { Icon(imageVector=Icons.Filled.Settings,contentDescription="Settings",tint=Muted) }
    }
}

@Composable
private fun Dashboard(running:Boolean,paper:Boolean,maxPositions:Int,scanCount:Int,candidates:List<Token>,positions:List<PaperPosition>,openCount:Int,realizedPnl:Double,balanceSol:Double,availableSol:Double,onToggle:(Boolean)->Unit,onScan:()->Unit,onNavigate:(Screen)->Unit) {
    val open=positions.filter{it.status=="OPEN"}
    val totalUnrealized=open.sumOf{it.unrealizedPnlSol}
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { Hero() }
        item { Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Metric("MAIN BALANCE",String.format(java.util.Locale.US,"%.5f",balanceSol),"SOL · cash + open positions",Modifier.weight(1f),Cyan)
            Metric("TOTAL SIM PNL",String.format(java.util.Locale.US,"%+.5f",realizedPnl+totalUnrealized),"SOL · realized + unrealized",Modifier.weight(1f),if(realizedPnl+totalUnrealized>=0)Green else Red)
        } }
        item { Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Metric("OPEN POSITIONS",openCount.toString(),"max $maxPositions",Modifier.weight(1f),Violet)
            Metric("AVAILABLE",String.format(java.util.Locale.US,"%.5f SOL",availableSol),"virtual cash",Modifier.weight(1f),Green)
        } }
        item { BotControls(running,onToggle,onScan,scanCount) }
        item { Section("Top market candidates","LIVE DATA") }
        if(candidates.isEmpty()) item { Text("No market candidates yet. Run Scanner to fetch live market data.",color=Muted,fontSize=11.sp) }
        items(candidates.take(3)) { TokenCard(it) }
        item { Section("Open paper positions","LOCAL DATABASE") }
        if(open.isEmpty()) item { Text("No open positions. Entry is available from qualifying scanner candidates.",color=Muted,fontSize=11.sp) }
        items(open.take(3)) { PaperPositionCard(it) }
        item { SafetyCard() }
    }
}

@Composable
private fun Hero() {
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(20.dp)).border(1.dp,Violet.copy(alpha=.4f),RoundedCornerShape(20.dp)).padding(18.dp)) {
        Text("TRADING ENGINE",color=Muted,fontSize=10.sp,letterSpacing=1.sp)
        Text("MOMENTUM SCORER",color=TextMain,fontSize=24.sp,fontWeight=FontWeight.ExtraBold)
        Text("Scan • Score • Simulate • Protect",color=Cyan,fontSize=12.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(7.dp)) { ChipText("PAPER ONLY",Green); ChipText("LIVE DISABLED",Red) }
    }
}

@Composable
private fun Metric(label:String,value:String,suffix:String,modifier:Modifier=Modifier,accent:Color=Violet) {
    Column(modifier.background(Panel,RoundedCornerShape(16.dp)).border(1.dp,PanelBorder,RoundedCornerShape(16.dp)).padding(13.dp)) {
        Text(label,color=Muted,fontSize=9.sp,fontWeight=FontWeight.Bold)
        Text(value,color=accent,fontSize=22.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=7.dp))
        Text(suffix,color=Muted,fontSize=10.sp)
    }
}

@Composable
private fun BotControls(running:Boolean,onToggle:(Boolean)->Unit,onScan:()->Unit,scanCount:Int) {
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(16.dp)).padding(15.dp)) {
        Section("Bot Control","SAFE MODE")
        Text("Simulated control only. No wallet or live orders.",color=Muted,fontSize=11.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button(onClick={onToggle(!running)},modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=if(running)Red else Green,contentColor=Night)) {
                Icon(if(running)Icons.Default.Stop else Icons.Default.PlayArrow,contentDescription=null)
                Spacer(Modifier.width(5.dp));Text(if(running)"STOP BOT" else "START BOT")
            }
            OutlinedButton(onClick=onScan,modifier=Modifier.weight(1f)) { Icon(Icons.Default.Refresh,contentDescription=null);Spacer(Modifier.width(4.dp));Text("SCAN") }
        }
        Text("Refresh tap count: $scanCount",color=Muted,fontSize=10.sp,modifier=Modifier.padding(top=7.dp))
    }
}

@Composable
private fun Scanner(paperEnabled:Boolean,onScan:()->Unit,scanCount:Int,onResults:(List<Token>)->Unit,onPaperEntry:(Token,Double)->Result<PaperPosition>) {
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var liveTokens by remember { mutableStateOf<List<Token>>(emptyList()) }
    var scannedAt by remember { mutableStateOf<String?>(null) }
    var entryAmount by remember { mutableStateOf("0.002") }
    var entryMessage by remember { mutableStateOf<String?>(null) }
    
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Section("6H New Trending",if(liveTokens.isNotEmpty())"DEXSCREENER LIVE" else "TRENDING · 6H") }
        item { Text("Dexscreener discovery only · new pairs created within the last 6 hours · Solana",color=Muted,fontSize=10.sp) }
        item {
            Button(onClick={loading=true;error=null;onScan();MarketApi.scanSolana { result ->
                loading=false
                result.onSuccess { liveTokens=it;onResults(it);scannedAt=java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.getDefault()).format(java.util.Date()) }
                result.onFailure { error=it.message ?: "Market scan failed" }
            }},enabled=!loading) { Icon(Icons.Default.Refresh,contentDescription=null);Spacer(Modifier.width(5.dp));Text(if(loading)"Scanning..." else "Scan Solana market") }
        }
        item { Text(if(scannedAt!=null)"Last scan: $scannedAt · scan #$scanCount" else "Tap Scan to fetch new trending Solana pairs from the last 6 hours.",color=Muted,fontSize=10.sp) }
        if(error!=null)item{Text("Scan error: $error",color=Red,fontSize=11.sp)}
        item {
            Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(12.dp)).padding(12.dp)) {
                Text("PAPER ENTRY SIZE (SOL)",color=Muted,fontSize=10.sp)
                OutlinedTextField(value=entryAmount,onValueChange={entryAmount=it},singleLine=true,modifier=Modifier.fillMaxWidth(),label={Text("Amount · max available balance")})
            }
        }
        if(liveTokens.isEmpty()&&!loading&&error==null)item{Text("No candidates loaded yet.",color=Muted,fontSize=11.sp)}
        items(liveTokens) { token ->
            Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(15.dp)).border(1.dp,PanelBorder,RoundedCornerShape(15.dp)).padding(12.dp)) {
                TokenCard(token)
                val amount=entryAmount.toDoubleOrNull()?:0.0
                Button(onClick={onPaperEntry(token,amount).onSuccess{entryMessage="Paper position opened: "+token.symbol}.onFailure{entryMessage=it.message}},enabled=paperEnabled&&token.tokenAddress.isNotBlank()&&token.priceUsd>0&&token.score>=78&&token.signal.contains("RISK OBSERVATION")&&!token.signal.contains("REJECT")&&amount in 0.000001..100.0) {
                    Icon(Icons.Default.Add,contentDescription=null);Spacer(Modifier.width(4.dp));Text("Open Paper Position")
                }
                if(entryMessage!=null)Text(entryMessage!!,color=if(entryMessage!!.startsWith("Paper position opened"))Green else Red,fontSize=10.sp)
                if(token.score<78)Text("Entry disabled: score below threshold 78",color=Muted,fontSize=9.sp)
                if(!paperEnabled)Text("Paper mode is disabled in Settings",color=Muted,fontSize=9.sp)
            }
        }
        item { SafetyCard() }
    }
}

@Composable
private fun Signals(tokens:List<Token>) {
    val high=tokens.filter{it.score>=78&&it.signal.contains("RISK OBSERVATION")}
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Section("Signal Center","LIVE SCAN") }
        item { Text("Signals are generated from the latest scan only. Preliminary scoring is not a token-security audit or trading recommendation.",color=Muted,fontSize=11.sp) }
        if(tokens.isEmpty())item{Text("No scan data. Run Scanner first.",color=Muted,fontSize=11.sp)}
        else if(high.isEmpty())item{Text("No candidates currently meet score ≥78 and observation-risk filter.",color=Muted,fontSize=11.sp)}
        items(high){TokenCard(it)}
    }
}

@Composable
private fun Positions(positions:List<PaperPosition>,onRefresh:()->Unit,onClose:(PaperPosition,Double,String)->Unit) {
    var confirmClose by remember { mutableStateOf<PaperPosition?>(null) }
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Section("Paper Positions","LOCAL DATABASE") }
        item { Text("Open positions refresh live while the app is foregrounded (about every 3 seconds). Background checks are best-effort; SL, TP2 and trailing-stop exits are simulated.",color=Muted,fontSize=11.sp) }
        item { OutlinedButton(onClick=onRefresh){Icon(Icons.Default.Refresh,contentDescription=null);Spacer(Modifier.width(5.dp));Text("Refresh local positions")} }
        val open=positions.filter{it.status=="OPEN"}
        if(open.isEmpty())item{Text("No open paper positions.",color=Muted,fontSize=11.sp)}
        items(open){position ->
            PaperPositionCard(position)
            Button(onClick={confirmClose=position},colors=ButtonDefaults.buttonColors(containerColor=Red,contentColor=Night)){Text("Close position (manual)")}
        }
        item { Section("Closed positions","HISTORY") }
        items(positions.filter{it.status=="CLOSED"}){PaperPositionCard(it)}
        item { SafetyCard() }
    }
    val selected=confirmClose
    if(selected!=null) AlertDialog(onDismissRequest={confirmClose=null},title={Text("Close paper position?")},text={Text("Simulate exit at the latest stored price "+selected.currentPrice+".")},confirmButton={TextButton(onClick={onClose(selected,selected.currentPrice,"MANUAL");confirmClose=null}){Text("Confirm close")}},dismissButton={TextButton(onClick={confirmClose=null}){Text("Cancel")}})
}

@Composable
private fun Journal(events:List<JournalEvent>) {
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Section("Trade Journal","LOCAL HISTORY") }
        item { Text("Entries, exits, and risk events are stored in the on-device SQLite database.",color=Muted,fontSize=11.sp) }
        if(events.isEmpty())item{Text("Journal is empty. Paper entries and exits will appear here.",color=Muted,fontSize=11.sp)}
        items(events){event ->
            JournalRow(event.symbol+" · "+event.event,event.details+" · "+java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.getDefault()).format(java.util.Date(event.timestamp)))
        }
    }
}

@Composable
private fun Settings(running:Boolean,paper:Boolean,initialBalance:Double,maxPositions:Int,onRunning:(Boolean)->Unit,onPaper:(Boolean)->Unit,onResetBalance:(Double)->Result<Unit>,onMaxPositions:(Int)->Unit) {
    var balanceDialog by remember { mutableStateOf(false) }
    var balanceInput by remember(initialBalance) { mutableStateOf(String.format(java.util.Locale.US,"%.5f",initialBalance)) }
    var balanceError by remember { mutableStateOf<String?>(null) }
    var maxPositionsInput by remember(maxPositions) { mutableStateOf(maxPositions.toString()) }
    var maxPositionsError by remember { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Section("Strategy & Risk","LOCAL CONFIG") }
        item { Text("Standalone Android mode: market data fetched directly from public APIs. No backend URL or server required.",color=Muted,fontSize=11.sp) }
        item { ToggleSetting("Paper trading mode","Simulation only; no wallet, signing or live orders. Disable to block entries.",paper,onPaper) }
        item { ToggleSetting("Auto paper scanner","Scans every 30 seconds; open position prices refresh about every 3 seconds while foregrounded. Paper simulation only.",running,onRunning) }
        item {
            Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(14.dp)).padding(14.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Initial balance",color=Muted,fontSize=12.sp);Text(String.format(java.util.Locale.US,"%.5f SOL",initialBalance),color=Cyan,fontWeight=FontWeight.Bold,fontSize=16.sp) };Button(onClick={balanceInput=String.format(java.util.Locale.US,"%.5f",initialBalance);balanceError=null;balanceDialog=true}){Text("Set / Reset")} }
                Text("Changing the initial balance resets paper positions and journal history.",color=Muted,fontSize=10.sp,modifier=Modifier.padding(top=5.dp))
            }
        }
        item { Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(14.dp)).padding(14.dp)) { Text("Maximum open positions",color=Muted,fontSize=12.sp);Spacer(Modifier.height(7.dp));Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) { OutlinedTextField(value=maxPositionsInput,onValueChange={maxPositionsInput=it;maxPositionsError=null},modifier=Modifier.weight(1f),label={Text("Positions limit")},singleLine=true);Button(onClick={val value=maxPositionsInput.toIntOrNull();if(value==null||value !in 1..100)maxPositionsError="Enter a value from 1 to 100" else {onMaxPositions(value);maxPositionsError=null}}){Text("Apply")} };if(maxPositionsError!=null)Text(maxPositionsError!!,color=Red,fontSize=10.sp);Text("Current limit: $maxPositions · 1–100 positions",color=Muted,fontSize=10.sp) } }
        item { StaticSetting("Entry score threshold","78 / 100") }
        item { StaticSetting("Stop loss","-20%") }
        item { StaticSetting("Take profit 1","+75%") }
        item { StaticSetting("Take profit 2","+100%") }
        item { StaticSetting("Daily loss protection",String.format(java.util.Locale.US,"25%% of %.5f SOL initial balance",initialBalance)) }
        item { StaticSetting("Trailing stop","15% drawdown after TP1 partial exit") }
        item { StaticSetting("Paper simulation costs","1% slippage each side · 0.5% fees each side") }
        item { StaticSetting("Live trading","LOCKED / NOT BUILT") }
        item { SafetyCard() }
    }
    if(balanceDialog) {
        AlertDialog(
            onDismissRequest={ balanceDialog=false },
            title={ Text("Set initial paper balance") },
            text={
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text("Choose a virtual starting balance in SOL. This resets paper positions and journal history.", color=Muted, fontSize=12.sp)
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        (1..5).forEach { amount ->
                            OutlinedButton(onClick={balanceInput=amount.toString();balanceError=null}, modifier=Modifier.weight(1f)) { Text("$amount") }
                        }
                    }
                    OutlinedTextField(
                        value=balanceInput,
                        onValueChange={ value -> balanceInput=value.filter { it.isDigit() || it=='.' || it==',' }.replace(',', '.');balanceError=null },
                        label={Text("Balance (SOL)")},
                        placeholder={Text("1.0 – 5.0 SOL")},
                        singleLine=true,
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),
                        modifier=Modifier.fillMaxWidth()
                    )
                    if(balanceError!=null) Text(balanceError!!,color=Red,fontSize=12.sp)
                }
            },
            confirmButton={
                TextButton(onClick={
                    val value=balanceInput.toDoubleOrNull()
                    if(value==null || value<0.01 || value>1000.0) balanceError="Enter a balance from 0.01 to 1000 SOL"
                    else {
                        val result=onResetBalance(value)
                        if(result.isSuccess) balanceDialog=false else balanceError=result.exceptionOrNull()?.message ?: "Unable to reset paper balance"
                    }
                }) { Text("Set balance") }
            },
            dismissButton={ TextButton(onClick={balanceDialog=false}) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ToggleSetting(title:String,subtitle:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(14.dp)).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title,color=TextMain,fontWeight=FontWeight.SemiBold);Text(subtitle,color=Muted,fontSize=10.sp) }
        Switch(checked=checked,onCheckedChange=onChange)
    }
}

@Composable
private fun StaticSetting(title:String,value:String) {
    Row(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(14.dp)).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(title,color=Muted,modifier=Modifier.weight(1f),fontSize=12.sp)
        Text(value,color=Cyan,fontWeight=FontWeight.Bold,fontSize=12.sp)
    }
}

@Composable
private fun TokenCard(token:Token) {
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(15.dp)).border(1.dp,PanelBorder,RoundedCornerShape(15.dp)).padding(14.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(token.symbol,color=TextMain,fontSize=15.sp,fontWeight=FontWeight.Bold);Text(token.name,color=Muted,fontSize=10.sp) }
            Text(token.score.toString(),color=Violet,fontWeight=FontWeight.ExtraBold,fontSize=21.sp)
            Text("/100",color=Muted,fontSize=9.sp)
        }
        Spacer(Modifier.height(9.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Mini("PRICE",token.price)
            Mini("MOVE",token.move,Green)
            Mini("LIQUIDITY",token.liquidity)
            Mini("VOL 24H",token.volume)
        }
        Spacer(Modifier.height(8.dp))
        ChipText(token.signal,if(token.score>=85)Green else Cyan)
    }
}

@Composable
private fun PaperPositionCard(position:PaperPosition) {
    val pnl=if(position.status=="OPEN")position.unrealizedPnlSol+position.partialPnlSol else position.realizedPnlSol
    val accent=if(pnl>=0)Green else Red
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(15.dp)).border(1.dp,PanelBorder,RoundedCornerShape(15.dp)).padding(14.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(position.symbol,color=TextMain,fontSize=14.sp,fontWeight=FontWeight.Bold);Text(position.status+" · "+position.name,color=Muted,fontSize=9.sp) }
            Text(String.format(java.util.Locale.US,"%+.5f SOL",pnl),color=accent,fontWeight=FontWeight.Bold,fontSize=12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Mini("COINS BOUGHT",String.format(java.util.Locale.US,"%.4f",position.tokenAmount))
            Mini("ENTRY",priceText(position.entryPrice))
            Mini("CURRENT",priceText(position.currentPrice))
            Mini("CHANGE",String.format(java.util.Locale.US,"%+.1f%%",position.changePercent),accent)
            Mini("REMAINING",String.format(java.util.Locale.US,"%.4f SOL",position.amountSol*(if(position.tp1Hit)0.5 else 1.0)))
        }
        Spacer(Modifier.height(7.dp))
        Text(String.format(java.util.Locale.US,"Entry: %.5f SOL (≈ $%.4f) · Token qty: %.4f",position.amountSol,position.amountSol*position.solUsdAtEntry,position.tokenAmount),color=Cyan,fontSize=10.sp,modifier=Modifier.padding(bottom=6.dp))
        Text("SL "+position.stopLossPercent+"% · TP1 +"+position.takeProfit1Percent+"%"+(if(position.tp1Hit)" ✓ partial taken" else "")+" · TP2 +"+position.takeProfit2Percent+"%",color=Muted,fontSize=9.sp)
    }
}
private fun priceText(value:Double):String = if(value>=0.0001) String.format(java.util.Locale.US,"%.6f",value) else String.format(java.util.Locale.US,"%.8f",value)
@Composable
private fun Mini(label:String,value:String,color:Color=TextMain) {
    Column { Text(label,color=Muted,fontSize=8.sp);Text(value,color=color,fontSize=10.sp,fontWeight=FontWeight.SemiBold) }
}

@Composable
private fun Section(title:String,tag:String) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(title,color=TextMain,fontSize=16.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
        Text(tag,color=Violet,fontSize=9.sp,fontWeight=FontWeight.Bold)
    }
}

@Composable
private fun ChipText(text:String,color:Color) {
    Surface(color=color.copy(alpha=.12f),shape=RoundedCornerShape(50),border=BorderStroke(1.dp,color.copy(alpha=.35f))) {
        Text(text,color=color,fontSize=9.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(horizontal=9.dp,vertical=5.dp))
    }
}

@Composable
private fun JournalRow(title:String,subtitle:String) {
    Row(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(14.dp)).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(Icons.Default.History,contentDescription=null,tint=Cyan)
        Spacer(Modifier.width(10.dp))
        Column { Text(title,color=TextMain,fontSize=12.sp);Text(subtitle,color=Muted,fontSize=9.sp) }
    }
}

@Composable
private fun SafetyCard() {
    Column(Modifier.fillMaxWidth().background(Color(0xFF2A1B26),RoundedCornerShape(14.dp)).border(1.dp,Red.copy(alpha=.25f),RoundedCornerShape(14.dp)).padding(14.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) { Icon(Icons.Default.Security,contentDescription=null,tint=Red);Spacer(Modifier.width(7.dp));Text("SAFETY LOCK",color=Red,fontWeight=FontWeight.Bold,fontSize=11.sp) }
        Text("Live market data is fetched directly from public APIs. Trading remains paper-only: no wallet, private key, signing, or real blockchain orders.",color=Muted,fontSize=10.sp,modifier=Modifier.padding(top=6.dp))
    }
}
