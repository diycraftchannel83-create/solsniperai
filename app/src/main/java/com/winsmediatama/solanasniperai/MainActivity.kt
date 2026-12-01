package com.winsmediatama.solanasniperai

import android.os.Bundle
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
        setContent { SniperRoot() }
    }
}

private enum class Screen { Dashboard, Scanner, Signals, Positions, Journal, Settings }
private data class Token(val symbol:String,val name:String,val score:Int,val price:String,val move:String,val liquidity:String,val volume:String,val signal:String)
private data class Position(val symbol:String,val entry:String,val current:String,val pnl:String,val amount:String)

private val demoTokens = listOf(
    Token("MOON","Moon Cat",87,"$0.00004321","+18.2%","$42.5K","$13.8K","PAPER WATCH"),
    Token("NOVA","Nova Token",82,"$0.001827","+12.6%","$27.2K","$8.4K","WATCH"),
    Token("FROG","Frog Meme",76,"$0.00000882","+7.4%","$15.1K","$3.2K","WATCH"),
    Token("ORBIT","Orbit",68,"$0.00321","+3.1%","$11.3K","$2.9K","WATCH")
)
private val demoPositions = listOf(
    Position("MOON","$0.00003800","$0.00004321","+13.7%","0.002 SOL"),
    Position("NOVA","$0.00171000","$0.00182700","+6.8%","0.002 SOL")
)

@Composable
private fun SniperRoot() {
    var screen by remember { mutableStateOf(Screen.Dashboard) }
    var botRunning by remember { mutableStateOf(false) }
    var paperMode by remember { mutableStateOf(true) }
    var scanCount by remember { mutableIntStateOf(0) }
    var backendUrl by remember { mutableStateOf(BackendApi.baseUrl) }
    MaterialTheme(colorScheme = darkColorScheme(background=Night,surface=Panel,primary=Violet,secondary=Cyan)) {
        Scaffold(
            containerColor=Night,
            topBar={ Header(botRunning,paperMode,onSettings={screen=Screen.Settings}) },
            bottomBar={
                NavigationBar(containerColor=Panel) {
                    val entries=listOf(Screen.Dashboard,Screen.Scanner,Screen.Signals,Screen.Positions,Screen.Journal,Screen.Settings)
                    val labels=listOf("Home","Scan","Signals","Positions","Journal","Settings")
                    val icons=listOf(Icons.Default.Dashboard,Icons.Default.Search,Icons.Default.Bolt,Icons.Default.ShowChart,Icons.Default.History,Icons.Default.Settings)
                    entries.forEachIndexed { index, entry ->
                        NavigationBarItem(
                            selected=screen==entry,
                            onClick={screen=entry},
                            icon={Icon(icons[index],contentDescription=labels[index])},
                            label={Text(labels[index],fontSize=9.sp)},
                            colors=NavigationBarItemDefaults.colors(selectedIconColor=Cyan,selectedTextColor=Cyan,indicatorColor=PanelBorder,unselectedIconColor=Muted,unselectedTextColor=Muted)
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when(screen) {
                    Screen.Dashboard -> Dashboard(botRunning,paperMode,scanCount,onToggle={botRunning=it},onScan={scanCount++},onNavigate={screen=it})
                    Screen.Scanner -> Scanner(onScan={scanCount++},scanCount=scanCount,backendUrl=backendUrl)
                    Screen.Signals -> Signals()
                    Screen.Positions -> Positions()
                    Screen.Journal -> Journal()
                    Screen.Settings -> Settings(botRunning,paperMode,backendUrl,onRunning={botRunning=it},onPaper={paperMode=it},onBackendUrl={backendUrl=it;BackendApi.baseUrl=it})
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
        IconButton(onClick=onSettings) { Icon(Icons.Default.Settings,color=Muted,contentDescription="Settings") }
    }
}

@Composable
private fun Dashboard(running:Boolean,paper:Boolean,scanCount:Int,onToggle:(Boolean)->Unit,onScan:()->Unit,onNavigate:(Screen)->Unit) {
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { Hero() }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Metric("PAPER BALANCE","0.01000","SOL",Modifier.weight(1f),Cyan)
                Metric("SIMULATED PNL","+0.00000","SOL",Modifier.weight(1f),Green)
            }
        }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Metric("OPEN POSITIONS","2","sample / max 3",Modifier.weight(1f),Violet)
                Metric("WIN RATE","—","not yet measured",Modifier.weight(1f),Green)
            }
        }
        item { BotControls(running,onToggle,onScan,scanCount) }
        item { Section("Top candidates","DEMO") }
        items(demoTokens.take(3)) { TokenCard(it) }
        item { Section("Paper positions","SAMPLE") }
        items(demoPositions) { PositionCard(it) }
        item { SafetyCard() }
    }
}

@Composable
private fun Hero() {
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(20.dp)).border(1.dp,Violet.copy(alpha=.4f),RoundedCornerShape(20.dp)).padding(18.dp)) {
        Text("TRADING ENGINE",color=Muted,fontSize=10.sp,letterSpacing=1.sp)
        Text("AI MOMENTUM",color=TextMain,fontSize=24.sp,fontWeight=FontWeight.ExtraBold)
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
private fun Scanner(onScan:()->Unit,scanCount:Int,backendUrl:String) {
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var liveTokens by remember { mutableStateOf<List<ApiToken>>(emptyList()) }
    var scannedAt by remember { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Section("Market Scanner",if(liveTokens.isNotEmpty())"LIVE API" else "API SCANNER") }
        item { Text("Backend: $backendUrl",color=Muted,fontSize=10.sp) }
        item {
            Button(onClick={
                loading=true;error=null;onScan()
                BackendApi.scan("SOL") { result ->
                    loading=false
                    result.onSuccess { liveTokens=it;scannedAt=java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.getDefault()).format(java.util.Date()) }
                    result.onFailure { error=it.message ?: "Scanner request failed" }
                }
            },enabled=!loading) {
                Icon(Icons.Default.Refresh,contentDescription=null);Spacer(Modifier.width(5.dp))
                Text(if(loading)"Scanning..." else "Scan live Solana pairs")
            }
        }
        item { Text(if(scannedAt!=null)"Last scan: $scannedAt · request #$scanCount" else "No scan yet. Configure backend URL in Settings.",color=Muted,fontSize=10.sp) }
        if(error!=null) item { Text("API error: $error",color=Red,fontSize=11.sp) }
        if(liveTokens.isEmpty() && !loading) item { Text("No live results loaded. Scanner is not using demo tokens here.",color=Muted,fontSize=11.sp) }
        items(liveTokens) { token ->
            TokenCard(Token(token.symbol,token.name,token.score,token.price,token.move,token.liquidity,token.volume,token.signal))
        }
        item { SafetyCard() }
    }
}

@Composable
private fun Signals() {
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Section("Signal Center","DEMO") }
        item { Text("Signals are mock examples and not real-time trading advice.",color=Muted,fontSize=11.sp) }
        items(demoTokens.filter{it.score>=78}) { TokenCard(it) }
    }
}

@Composable
private fun Positions() {
    var monitoring by remember { mutableStateOf(false) }
    var monitorMessage by remember { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Section("Open Positions","PAPER MODE") }
        item { Text("Sample positions remain placeholders. The monitor button calls the configured backend paper engine.",color=Muted,fontSize=11.sp) }
        item {
            Button(onClick={
                monitoring=true;monitorMessage=null
                BackendApi.monitorPaper { result ->
                    monitoring=false
                    result.onSuccess { monitorMessage=it }
                    result.onFailure { monitorMessage="Monitor error: ${it.message ?: "request failed"}" }
                }
            },enabled=!monitoring) { Icon(Icons.Default.Refresh,contentDescription=null);Spacer(Modifier.width(5.dp));Text(if(monitoring)"Monitoring..." else "Monitor backend paper positions") }
        }
        if(monitorMessage!=null) item { Text(monitorMessage!!,color=Cyan,fontSize=11.sp) }
        items(demoPositions) { PositionCard(it) }
        item { StaticSetting("Stop loss","-20%") }
        item { StaticSetting("Take profit 1","+75% · simulated partial") }
        item { StaticSetting("Take profit 2","+100%") }
    }
}

@Composable
private fun Journal() {
    val records=listOf("Scanner demo initialized","MOON paper-entry sample","NOVA paper-entry sample","Risk policy sample loaded")
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Section("Trade Journal","DEMO LOG") }
        items(records) { JournalRow(it,"SAMPLE · DEMO") }
    }
}

@Composable
private fun Settings(running:Boolean,paper:Boolean,backendUrl:String,onRunning:(Boolean)->Unit,onPaper:(Boolean)->Unit,onBackendUrl:(String)->Unit) {
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Section("Strategy & Risk","CONFIGURATION") }
        item {
            Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(14.dp)).padding(14.dp)) {
                Text("Backend API URL",color=TextMain,fontWeight=FontWeight.SemiBold,fontSize=12.sp)
                OutlinedTextField(value=backendUrl,onValueChange=onBackendUrl,modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("http://192.168.1.x:8000")})
                Text("Emulator default: http://10.0.2.2:8000 · Physical phone: use PC/server LAN IP. Production should use HTTPS.",color=Muted,fontSize=10.sp)
            }
        }
        item { ToggleSetting("Paper trading","Live trading is not implemented",paper,onPaper) }
        item { ToggleSetting("Bot UI state","Start / stop demo state",running,onRunning) }
        item { StaticSetting("Initial balance","0.01 SOL") }
        item { StaticSetting("Maximum positions","3") }
        item { StaticSetting("Entry score threshold","78 / 100") }
        item { StaticSetting("Stop loss","-20%") }
        item { StaticSetting("Take profit 1","+75%") }
        item { StaticSetting("Take profit 2","+100%") }
        item { StaticSetting("Daily loss cap","25% · demo value") }
        item { StaticSetting("Live trading","LOCKED / NOT BUILT") }
        item { SafetyCard() }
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
            Mini("VOL 5M",token.volume)
        }
        Spacer(Modifier.height(8.dp))
        ChipText(token.signal,if(token.score>=85)Green else Cyan)
    }
}

@Composable
private fun PositionCard(position:Position) {
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(15.dp)).padding(14.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) { Text(position.symbol,color=TextMain,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));Text(position.pnl,color=Green,fontWeight=FontWeight.Bold) }
        Spacer(Modifier.height(7.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { Mini("ENTRY",position.entry);Mini("CURRENT",position.current);Mini("SIZE",position.amount) }
    }
}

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
        Text("Live market scanning may use the configured backend. Trading remains paper-only: no wallet, private key, signing, or real blockchain orders.",color=Muted,fontSize=10.sp,modifier=Modifier.padding(top=6.dp))
    }
}
