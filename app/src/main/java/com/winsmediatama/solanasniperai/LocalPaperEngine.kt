package com.winsmediatama.solanasniperai

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Calendar
import java.util.UUID

data class PaperPosition(
    val id:String,val tokenAddress:String,val symbol:String,val name:String,val amountSol:Double,val tokenAmount:Double,val solUsdAtEntry:Double,val entryPrice:Double,val currentPrice:Double,
    val stopLossPercent:Double,val takeProfit1Percent:Double,val takeProfit2Percent:Double,val status:String,val createdAt:Long,
    val closedAt:Long?,val exitPrice:Double?,val realizedPnlSol:Double,val tp1Hit:Boolean,val partialPnlSol:Double,val trailingHighPrice:Double
) {
    val unrealizedPnlSol:Double get()=if(status=="OPEN"&&entryPrice>0)amountSol*(if(tp1Hit)0.5 else 1.0)*((currentPrice/entryPrice)*0.99*0.99*0.995*0.995-1.0) else 0.0
    val changePercent:Double get()=if(entryPrice>0)((currentPrice-entryPrice)/entryPrice)*100 else 0.0
}
data class JournalEvent(val id:String,val positionId:String?,val symbol:String,val event:String,val details:String,val timestamp:Long)

class LocalPaperEngine(context:Context) {
    private val db=PaperDb(context.applicationContext)
    fun positions(status:String?=null):List<PaperPosition>{
        val sql=if(status==null)"SELECT * FROM positions ORDER BY created_at DESC" else "SELECT * FROM positions WHERE status=? ORDER BY created_at DESC"
        val cursor=if(status==null)db.readableDatabase.rawQuery(sql,null) else db.readableDatabase.rawQuery(sql,arrayOf(status))
        return cursor.use{c->buildList{while(c.moveToNext())add(c.toPosition())}}
    }
    @Synchronized
    fun openPosition(tokenAddress:String,symbol:String,name:String,amountSol:Double,price:Double,maxPositions:Int=3,slPercent:Double=-20.0,tp1Percent:Double=75.0,tp2Percent:Double=100.0,solUsdPrice:Double=0.0):Result<PaperPosition>{
        if(tokenAddress.isBlank())return Result.failure(IllegalArgumentException("Token address missing"))
        if(amountSol<=0||!amountSol.isFinite())return Result.failure(IllegalArgumentException("Position size must be greater than zero"))
        if(price<=0||!price.isFinite())return Result.failure(IllegalArgumentException("Invalid entry price"))
        if(slPercent>=0||tp1Percent<=0||tp2Percent<=tp1Percent)return Result.failure(IllegalArgumentException("Invalid SL/TP strategy values"))
        if(dailyLossLimitReached())return Result.failure(IllegalStateException("Daily paper loss limit reached (-25% of configured initial balance)"))
        val open=positions("OPEN")
        if(maxPositions<1)return Result.failure(IllegalArgumentException("Maximum positions must be at least 1"))
        if(open.size>=maxPositions)return Result.failure(IllegalStateException("Maximum $maxPositions open paper positions reached"))
        val allocated=open.sumOf{it.amountSol*(if(it.tp1Hit)0.5 else 1.0)}
        if(allocated+amountSol>availableBalanceSol()+allocated+1e-9)return Result.failure(IllegalStateException("Insufficient virtual balance"))
        if(availableBalanceSol()+1e-9<amountSol)return Result.failure(IllegalStateException("Insufficient virtual balance"))
        if(open.any{it.tokenAddress.equals(tokenAddress,true)})return Result.failure(IllegalStateException("Token already has an open position"))
        val id=UUID.randomUUID().toString();val now=System.currentTimeMillis()
        val values=ContentValues().apply{
            put("id",id);put("token_address",tokenAddress);put("symbol",symbol);put("name",name);put("amount_sol",amountSol);put("token_amount",if(solUsdPrice>0)amountSol*solUsdPrice/price else 0.0);put("sol_usd_entry",solUsdPrice);put("entry_price",price);put("current_price",price)
            put("sl_percent",slPercent);put("tp1_percent",tp1Percent);put("tp2_percent",tp2Percent);put("status","OPEN");put("created_at",now);putNull("closed_at");putNull("exit_price")
            put("realized_pnl_sol",0.0);put("tp1_hit",0);put("partial_pnl_sol",0.0);put("trailing_high_price",price)
        }
        val writable=db.writableDatabase
        writable.beginTransaction()
        try {
            writable.insertOrThrow("positions",null,values)
            writable.execSQL("UPDATE wallet SET cash_balance=cash_balance-? WHERE id=1",arrayOf(amountSol))
            writable.setTransactionSuccessful()
        } finally { writable.endTransaction() }
        journal(id,symbol,"ENTRY","Paper entry "+amountSol+" SOL at "+price)
        return Result.success(positions("OPEN").first{it.id==id})
    }
    @Synchronized
    fun updatePrice(id:String,price:Double){
        if(price<=0||!price.isFinite())return
        val position=positions().firstOrNull{it.id==id}?:return
        if(position.status!="OPEN")return
        db.writableDatabase.update("positions",ContentValues().apply{put("current_price",price)},"id=?",arrayOf(id))
        val percent=((price-position.entryPrice)/position.entryPrice)*100
        var tp1Now=position.tp1Hit
        if(!position.tp1Hit&&percent>=position.takeProfit1Percent){
            val partial=netPnl(position.amountSol*0.5,position.entryPrice,price)
            val writable=db.writableDatabase
            writable.beginTransaction()
            try {
                val changed=writable.update("positions",ContentValues().apply{put("tp1_hit",1);put("partial_pnl_sol",partial);put("trailing_high_price",price)},"id=? AND tp1_hit=0 AND status='OPEN'",arrayOf(id))
                if(changed==1)writable.execSQL("UPDATE wallet SET cash_balance=cash_balance+? WHERE id=1",arrayOf(position.amountSol*0.5+partial))
                writable.setTransactionSuccessful()
                tp1Now=changed==1
            } finally { writable.endTransaction() }
            if(tp1Now)journal(id,position.symbol,"TAKE_PROFIT_1","Simulated 50% partial exit at +"+String.format(java.util.Locale.US,"%.2f",percent)+"%; partial PnL "+partial+" SOL; proceeds credited to main balance; trailing stop activated")
        }
        val trailingHigh=if(tp1Now)maxOf(position.trailingHighPrice,price) else position.trailingHighPrice
        if(tp1Now&&trailingHigh>position.trailingHighPrice)db.writableDatabase.update("positions",ContentValues().apply{put("trailing_high_price",trailingHigh)},"id=?",arrayOf(id))
        val exitReason=when{percent<=position.stopLossPercent->"STOP_LOSS";percent>=position.takeProfit2Percent->"TAKE_PROFIT_2";tp1Now&&price<=trailingHigh*0.85->"TRAILING_STOP_15";else->null}
        if(exitReason!=null)closePosition(id,price,exitReason)
    }
    @Synchronized
    fun closePosition(id:String,price:Double,reason:String="MANUAL"):Result<PaperPosition>{
        val position=positions().firstOrNull{it.id==id}?:return Result.failure(IllegalArgumentException("Position not found"))
        if(position.status!="OPEN")return Result.failure(IllegalStateException("Position already closed"))
        if(price<=0||!price.isFinite())return Result.failure(IllegalArgumentException("Invalid exit price"))
        val remaining=if(position.tp1Hit)0.5 else 1.0
        val pnl=position.partialPnlSol+netPnl(position.amountSol*remaining,position.entryPrice,price)
        val now=System.currentTimeMillis()
        val values=ContentValues().apply{put("status","CLOSED");put("current_price",price);put("closed_at",now);put("exit_price",price);put("realized_pnl_sol",pnl)}
        val writable=db.writableDatabase
        writable.beginTransaction()
        try {
            val changed=writable.update("positions",values,"id=? AND status='OPEN'",arrayOf(id))
            if(changed!=1)return Result.failure(IllegalStateException("Position already closed"))
            writable.execSQL("UPDATE wallet SET cash_balance=cash_balance+? WHERE id=1",arrayOf(position.amountSol*remaining+pnl-position.partialPnlSol))
            writable.setTransactionSuccessful()
        } finally { writable.endTransaction() }
        journal(id,position.symbol,reason,"Exit at "+price+"; total simulated PnL "+pnl+" SOL; final proceeds credited to main balance")
        return Result.success(positions().first{it.id==id})
    }
    fun journalEvents():List<JournalEvent>{
        val c=db.readableDatabase.rawQuery("SELECT * FROM journal ORDER BY timestamp DESC LIMIT 200",null)
        return c.use{cursor->buildList{while(cursor.moveToNext())add(JournalEvent(cursor.getString(0),cursor.getStringOrNull(1),cursor.getString(2),cursor.getString(3),cursor.getString(4),cursor.getLong(5)))}}
    }
    private fun dailyLossLimitReached():Boolean{
        val start=Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0)}.timeInMillis
        val sql="SELECT COALESCE(SUM(CASE WHEN status='CLOSED' THEN realized_pnl_sol ELSE partial_pnl_sol + amount_sol*(CASE WHEN tp1_hit=1 THEN 0.5 ELSE 1.0 END)*(current_price/entry_price*0.99*0.99*0.995*0.995-1.0) END),0) FROM positions WHERE (closed_at>=? OR (status='OPEN' AND created_at>=?))"
        val cursor=db.readableDatabase.rawQuery(sql,arrayOf(start.toString(),start.toString()))
        val dailyPnl=cursor.use{if(it.moveToFirst())it.getDouble(0)else 0.0}
        return dailyPnl<=-(initialBalanceSol()*0.25)
    }
    private fun netPnl(amount:Double,entry:Double,exit:Double):Double {
        // Paper assumptions: 1% entry slippage, 1% exit slippage, 0.5% fee on each side.
        val adjustedRatio=(exit/entry)*0.99*0.99*0.995*0.995
        return amount*(adjustedRatio-1.0)
    }

    fun initialBalanceSol():Double {
        val c=db.readableDatabase.rawQuery("SELECT initial_balance FROM wallet WHERE id=1",null)
        return c.use{if(it.moveToFirst())it.getDouble(0)else 0.01}
    }
    @Synchronized
    fun resetPaperTrading(initialBalance:Double):Result<Unit>{
        if(initialBalance<=0||!initialBalance.isFinite())return Result.failure(IllegalArgumentException("Initial balance must be greater than zero"))
        val writable=db.writableDatabase
        writable.beginTransaction()
        try {
            writable.delete("positions",null,null)
            writable.delete("journal",null,null)
            writable.execSQL("UPDATE wallet SET initial_balance=?,cash_balance=? WHERE id=1",arrayOf(initialBalance,initialBalance))
            writable.setTransactionSuccessful()
        } finally { writable.endTransaction() }
        return Result.success(Unit)
    }
    fun availableBalanceSol():Double {
        val c=db.readableDatabase.rawQuery("SELECT cash_balance FROM wallet WHERE id=1",null)
        return c.use{if(it.moveToFirst())it.getDouble(0)else 0.01}
    }
    fun equitySol():Double {
        val open=positions("OPEN")
        return availableBalanceSol()+open.sumOf { it.amountSol*(if(it.tp1Hit)0.5 else 1.0)+it.unrealizedPnlSol }
    }
    fun stats():Triple<Int,Double,Double>{
        val all=positions();val closed=all.filter{it.status=="CLOSED"};val wins=closed.count{it.realizedPnlSol>0}
        return Triple(all.count{it.status=="OPEN"},closed.sumOf{it.realizedPnlSol}+all.filter{it.status=="OPEN"}.sumOf{it.partialPnlSol},if(closed.isEmpty())0.0 else wins.toDouble()/closed.size*100)
    }
    private fun journal(positionId:String?,symbol:String,event:String,details:String){
        val values=ContentValues().apply{put("id",UUID.randomUUID().toString());put("position_id",positionId);put("symbol",symbol);put("event",event);put("details",details);put("timestamp",System.currentTimeMillis())}
        db.writableDatabase.insert("journal",null,values)
    }
    private fun android.database.Cursor.toPosition()=PaperPosition(getString(0),getString(1),getString(2),getString(3),getDouble(4),getDouble(5),getDouble(6),getDouble(7),getDouble(8),getDouble(9),getDouble(10),getDouble(11),getString(12),getLong(13),getLongOrNull(14),getDoubleOrNull(15),getDouble(16),getInt(17)==1,getDouble(18),getDouble(19))
    private fun android.database.Cursor.getStringOrNull(i:Int):String?=if(isNull(i))null else getString(i)
    private fun android.database.Cursor.getLongOrNull(i:Int):Long?=if(isNull(i))null else getLong(i)
    private fun android.database.Cursor.getDoubleOrNull(i:Int):Double?=if(isNull(i))null else getDouble(i)
}
private class PaperDb(context:Context):SQLiteOpenHelper(context,"solsniper_local.db",null,5){
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE positions(id TEXT PRIMARY KEY,token_address TEXT NOT NULL,symbol TEXT NOT NULL,name TEXT NOT NULL,amount_sol REAL NOT NULL,token_amount REAL NOT NULL DEFAULT 0,sol_usd_entry REAL NOT NULL DEFAULT 0,entry_price REAL NOT NULL,current_price REAL NOT NULL,sl_percent REAL NOT NULL,tp1_percent REAL NOT NULL,tp2_percent REAL NOT NULL,status TEXT NOT NULL,created_at INTEGER NOT NULL,closed_at INTEGER,exit_price REAL,realized_pnl_sol REAL NOT NULL,tp1_hit INTEGER NOT NULL DEFAULT 0,partial_pnl_sol REAL NOT NULL DEFAULT 0,trailing_high_price REAL NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE journal(id TEXT PRIMARY KEY,position_id TEXT,symbol TEXT NOT NULL,event TEXT NOT NULL,details TEXT NOT NULL,timestamp INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE wallet(id INTEGER PRIMARY KEY CHECK(id=1),initial_balance REAL NOT NULL,cash_balance REAL NOT NULL)")
        db.execSQL("INSERT INTO wallet(id,initial_balance,cash_balance) VALUES(1,0.01,0.01)")
        db.execSQL("CREATE INDEX idx_positions_status ON positions(status)");db.execSQL("CREATE INDEX idx_journal_time ON journal(timestamp)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){if(oldVersion<2){db.execSQL("ALTER TABLE positions ADD COLUMN tp1_hit INTEGER NOT NULL DEFAULT 0");db.execSQL("ALTER TABLE positions ADD COLUMN partial_pnl_sol REAL NOT NULL DEFAULT 0")}
        if(oldVersion<3){db.execSQL("ALTER TABLE positions ADD COLUMN trailing_high_price REAL NOT NULL DEFAULT 0");db.execSQL("UPDATE positions SET trailing_high_price=current_price")}
        if(oldVersion<5){db.execSQL("ALTER TABLE positions ADD COLUMN token_amount REAL NOT NULL DEFAULT 0");db.execSQL("ALTER TABLE positions ADD COLUMN sol_usd_entry REAL NOT NULL DEFAULT 0")}
        if(oldVersion<4){
            db.execSQL("CREATE TABLE wallet(id INTEGER PRIMARY KEY CHECK(id=1),initial_balance REAL NOT NULL,cash_balance REAL NOT NULL)")
            db.execSQL("INSERT INTO wallet(id,initial_balance,cash_balance) VALUES(1,0.01,0.01)")
            db.execSQL("UPDATE wallet SET cash_balance=0.01-COALESCE((SELECT SUM(amount_sol) FROM positions),0)+COALESCE((SELECT SUM(amount_sol+realized_pnl_sol) FROM positions WHERE status='CLOSED'),0)+COALESCE((SELECT SUM(amount_sol*0.5+partial_pnl_sol) FROM positions WHERE status='OPEN' AND tp1_hit=1),0)")
        }
    }
}
