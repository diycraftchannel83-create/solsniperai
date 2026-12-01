package com.winsmediatama.solanasniperai

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.content.ContentValues
import java.util.UUID

data class PaperPosition(
    val id:String,
    val tokenAddress:String,
    val symbol:String,
    val name:String,
    val amountSol:Double,
    val entryPrice:Double,
    val currentPrice:Double,
    val stopLossPercent:Double,
    val takeProfit1Percent:Double,
    val takeProfit2Percent:Double,
    val status:String,
    val createdAt:Long,
    val closedAt:Long?,
    val exitPrice:Double?,
    val realizedPnlSol:Double
) {
    val unrealizedPnlSol:Double get()=if(status=="OPEN" && entryPrice>0) amountSol*((currentPrice-entryPrice)/entryPrice) else 0.0
    val changePercent:Double get()=if(entryPrice>0) ((currentPrice-entryPrice)/entryPrice)*100 else 0.0
}

data class JournalEvent(val id:String,val positionId:String?,val symbol:String,val event:String,val details:String,val timestamp:Long)

class LocalPaperEngine(context:Context) {
    private val db=PaperDb(context.applicationContext)

    fun positions(status:String?=null):List<PaperPosition> {
        val sql=if(status==null) "SELECT * FROM positions ORDER BY created_at DESC" else "SELECT * FROM positions WHERE status=? ORDER BY created_at DESC"
        val cursor=if(status==null) db.readableDatabase.rawQuery(sql,null) else db.readableDatabase.rawQuery(sql,arrayOf(status))
        return cursor.use { c -> buildList { while(c.moveToNext()) add(c.toPosition()) } }
    }

    fun openPosition(tokenAddress:String,symbol:String,name:String,amountSol:Double,price:Double,slPercent:Double=-20.0,tp1Percent:Double=75.0,tp2Percent:Double=100.0):Result<PaperPosition> {
        if(tokenAddress.isBlank()) return Result.failure(IllegalArgumentException("Token address missing"))
        if(amountSol<=0 || amountSol>0.01) return Result.failure(IllegalArgumentException("Position size must be >0 and <=0.01 SOL"))
        if(price<=0 || !price.isFinite()) return Result.failure(IllegalArgumentException("Invalid entry price"))
        if(dailyLossLimitReached()) return Result.failure(IllegalStateException("Daily paper loss limit reached (-25% of starting balance)"))\n        val current=positions("OPEN")
        if(current.size>=3) return Result.failure(IllegalStateException("Maximum 3 open paper positions"))
        if(current.any{it.tokenAddress==tokenAddress}) return Result.failure(IllegalStateException("Token already has an open position"))
        val id=UUID.randomUUID().toString();val now=System.currentTimeMillis()
        val values=ContentValues().apply {
            put("id",id);put("token_address",tokenAddress);put("symbol",symbol);put("name",name);put("amount_sol",amountSol)
            put("entry_price",price);put("current_price",price);put("sl_percent",slPercent);put("tp1_percent",tp1Percent);put("tp2_percent",tp2Percent)
            put("status","OPEN");put("created_at",now);putNull("closed_at");putNull("exit_price");put("realized_pnl_sol",0.0);put("tp1_hit",0);put("partial_pnl_sol",0.0)
        }
        db.writableDatabase.insertOrThrow("positions",null,values)
        journal(id,symbol,"ENTRY","Paper entry $amountSol SOL at $price")
        return Result.success(positions("OPEN").first{it.id==id})
    }

    fun updatePrice(id:String,price:Double) {
        if(price<=0 || !price.isFinite()) return
        val pos=positions().firstOrNull{it.id==id}?:return
        if(pos.status!="OPEN") return
        val values=ContentValues().apply { put("current_price",price) }
        db.writableDatabase.update("positions",values,"id=?",arrayOf(id))
        val percent=((price-pos.entryPrice)/pos.entryPrice)*100
        if(!pos.tp1Hit && percent>=pos.takeProfit1Percent) {
            val partial=pos.amountSol*0.5*((price-pos.entryPrice)/pos.entryPrice)
            val values=ContentValues().apply { put("tp1_hit",1);put("partial_pnl_sol",partial) }
            db.writableDatabase.update("positions",values,"id=?",arrayOf(id))
            journal(id,pos.symbol,"TAKE_PROFIT_1","Simulated 50% partial exit at +"+percent+"%; realized partial PnL "+partial+" SOL")
        }
        val exitReason=when {
            percent<=pos.stopLossPercent -> "STOP_LOSS"
            percent>=pos.takeProfit2Percent -> "TAKE_PROFIT_2"
            else -> null
        }
        if(exitReason!=null) closePosition(id,price,exitReason)
    }

    fun closePosition(id:String,price:Double,reason:String="MANUAL"):Result<PaperPosition> {
        val pos=positions().firstOrNull{it.id==id}?:return Result.failure(IllegalArgumentException("Position not found"))
        if(pos.status!="OPEN") return Result.failure(IllegalStateException("Position is already closed"))
        if(price<=0 || !price.isFinite()) return Result.failure(IllegalArgumentException("Invalid exit price"))
        val remainingFraction=if(pos.tp1Hit)0.5 else 1.0\n        val pnl=pos.partialPnlSol+(pos.amountSol*remainingFraction*((price-pos.entryPrice)/pos.entryPrice))
        val now=System.currentTimeMillis()
        val values=ContentValues().apply { put("status","CLOSED");put("current_price",price);put("closed_at",now);put("exit_price",price);put("realized_pnl_sol",pnl) }
        db.writableDatabase.update("positions",values,"id=?",arrayOf(id))
        journal(id,pos.symbol,reason,"Closed at $price; simulated PnL $pnl SOL")
        return Result.success(positions().first{it.id==id})
    }

    fun journalEvents():List<JournalEvent> {
        val c=db.readableDatabase.rawQuery("SELECT * FROM journal ORDER BY timestamp DESC LIMIT 200",null)
        return c.use { cursor -> buildList { while(cursor.moveToNext()) add(JournalEvent(cursor.getString(0),cursor.getStringOrNull(1),cursor.getString(2),cursor.getString(3),cursor.getString(4),cursor.getLong(5))) } }
    }

    private fun dailyLossLimitReached():Boolean {
        val startOfDay=java.util.Calendar.getInstance().apply{set(java.util.Calendar.HOUR_OF_DAY,0);set(java.util.Calendar.MINUTE,0);set(java.util.Calendar.SECOND,0);set(java.util.Calendar.MILLISECOND,0)}.timeInMillis
        val c=db.readableDatabase.rawQuery("SELECT COALESCE(SUM(realized_pnl_sol),0) FROM positions WHERE status='CLOSED' AND closed_at>=?",arrayOf(startOfDay.toString()))
        val loss=c.use{if(it.moveToFirst())it.getDouble(0) else 0.0}
        return loss<=-0.0025
    }

    fun stats():Triple<Int,Double,Double> {
        val all=positions();val closed=all.filter{it.status=="CLOSED"};val wins=closed.count{it.realizedPnlSol>0}
        return Triple(all.count{it.status=="OPEN"},closed.sumOf{it.realizedPnlSol},if(closed.isEmpty())0.0 else wins.toDouble()/closed.size*100)
    }

    private fun journal(positionId:String?,symbol:String,event:String,details:String) {
        val values=ContentValues().apply { put("id",UUID.randomUUID().toString());put("position_id",positionId);put("symbol",symbol);put("event",event);put("details",details);put("timestamp",System.currentTimeMillis()) }
        db.writableDatabase.insert("journal",null,values)
    }

    private fun android.database.Cursor.toPosition():PaperPosition=PaperPosition(
        getString(0),getString(1),getString(2),getString(3),getDouble(4),getDouble(5),getDouble(6),getDouble(7),getDouble(8),getDouble(9),getString(10),getLong(11),getLongOrNull(12),getDoubleOrNull(13),getDouble(14),getInt(15)==1,getDouble(16)
    )
    private fun android.database.Cursor.getStringOrNull(index:Int):String?=if(isNull(index))null else getString(index)
    private fun android.database.Cursor.getLongOrNull(index:Int):Long?=if(isNull(index))null else getLong(index)
    private fun android.database.Cursor.getDoubleOrNull(index:Int):Double?=if(isNull(index))null else getDouble(index)
}

private class PaperDb(context:Context):SQLiteOpenHelper(context,"solsniper_local.db",null,2) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("""CREATE TABLE positions(id TEXT PRIMARY KEY,token_address TEXT NOT NULL,symbol TEXT NOT NULL,name TEXT NOT NULL,amount_sol REAL NOT NULL,entry_price REAL NOT NULL,current_price REAL NOT NULL,sl_percent REAL NOT NULL,tp1_percent REAL NOT NULL,tp2_percent REAL NOT NULL,status TEXT NOT NULL,created_at INTEGER NOT NULL,closed_at INTEGER,exit_price REAL,realized_pnl_sol REAL NOT NULL,tp1_hit INTEGER NOT NULL DEFAULT 0,partial_pnl_sol REAL NOT NULL DEFAULT 0)""")
        db.execSQL("""CREATE TABLE journal(id TEXT PRIMARY KEY,position_id TEXT,symbol TEXT NOT NULL,event TEXT NOT NULL,details TEXT NOT NULL,timestamp INTEGER NOT NULL)""")
        db.execSQL("CREATE INDEX idx_positions_status ON positions(status)")
        db.execSQL("CREATE INDEX idx_journal_time ON journal(timestamp)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) {\n        if(oldVersion<2) { db.execSQL("ALTER TABLE positions ADD COLUMN tp1_hit INTEGER NOT NULL DEFAULT 0");db.execSQL("ALTER TABLE positions ADD COLUMN partial_pnl_sol REAL NOT NULL DEFAULT 0") }\n    }
}
