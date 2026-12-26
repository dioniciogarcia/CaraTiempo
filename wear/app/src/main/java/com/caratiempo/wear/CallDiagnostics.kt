package com.caratiempo.wear

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.util.Log

/** Only local, non-secret lifecycle markers; never stores call IDs, tokens or audio. */
internal object CallDiagnostics {
    private fun prefs(c:Context)=c.getSharedPreferences("call_diagnostics",Context.MODE_PRIVATE)
    fun begin(c:Context,stage:String="Opening microphone service"){
        prefs(c).edit().putBoolean("active",true).putLong("started",System.currentTimeMillis())
            .putString("stage",stage).remove("report").commit()
    }
    fun stage(c:Context,name:String){Log.i("CaraTiempoWear",name);if(prefs(c).getBoolean("active",false))prefs(c).edit().putString("stage",name).commit()}
    fun finish(c:Context,error:String?=null){
        val p=prefs(c)
        if(!p.getBoolean("active",false))return
        val e=p.edit().putBoolean("active",false)
        if(error!=null)e.putString("report",error+" · "+p.getString("stage","Unknown stage"))else e.remove("report")
        e.commit()
    }
    fun report(c:Context)=prefs(c).getString("report","").orEmpty()
    fun recover(c:Context):String{
        val p=prefs(c)
        if(p.getBoolean("active",false)&&!Calls.state.value.active){
            val start=p.getLong("started",0)
            val reason=runCatching{
                c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(c.packageName,0,8)
                    .firstOrNull{it.timestamp>=start}?.reason
            }.getOrNull()
            val type=when(reason){
                ApplicationExitInfo.REASON_CRASH_NATIVE->"Native crash"
                ApplicationExitInfo.REASON_CRASH->"App crash"
                ApplicationExitInfo.REASON_ANR->"App unresponsive"
                ApplicationExitInfo.REASON_LOW_MEMORY->"System memory limit"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE->"System resource limit"
                else->"Call process interrupted"
            }
            finish(c,type)
        }
        return p.getString("report","").orEmpty()
    }
}
