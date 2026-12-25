package com.caratiempo.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal sealed interface UpdateStep{
    data object Idle:UpdateStep
    data object Checking:UpdateStep
    data object Current:UpdateStep
    data class Available(val release:UpdateRelease):UpdateStep
    data class Downloading(val release:UpdateRelease,val done:Long,val perSecond:Long):UpdateStep
    data class Verifying(val release:UpdateRelease):UpdateStep
    data class Ready(val release:UpdateRelease,val file:File,val needsPermission:Boolean=false):UpdateStep
    data class Installing(val release:UpdateRelease,val file:File):UpdateStep
    data class Failed(val message:String,val release:UpdateRelease?):UpdateStep
}

/** One update at a time for the whole app, so a download keeps going while you use other screens. */
@SuppressLint("StaticFieldLeak") // Only the application context is kept.
internal object Updates{
    val step=MutableStateFlow<UpdateStep>(UpdateStep.Idle)
    /** Android's own "install this update?" screen, waiting to be opened by the activity. */
    val question=MutableStateFlow<Intent?>(null)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var job:Job?=null
    private var checkedAt=0L

    private fun working()=when(step.value){is UpdateStep.Checking,is UpdateStep.Downloading,is UpdateStep.Verifying,is UpdateStep.Installing->true;else->false}
    private fun explain(e:Exception)=when(e){
        is UpdateProblem->e.message.orEmpty()
        is java.io.IOException->"Could not reach GitHub. Check your internet connection and try again."
        else->"Something went wrong. Try again."
    }

    /** Quiet check when the app opens: at most every six hours, and it never shows an error. */
    fun checkQuietly(context:Context){
        val due=checkedAt==0L||SystemClock.elapsedRealtime()-checkedAt>6*3600_000L
        if(due&&!working()&&step.value !is UpdateStep.Ready&&step.value !is UpdateStep.Available)check(context,true)
    }
    fun check(context:Context,quiet:Boolean=false){
        if(working())return
        val app=context.applicationContext
        val before=step.value
        if(!quiet)step.value=UpdateStep.Checking
        job=scope.launch{
            val started=SystemClock.elapsedRealtime()
            val result=try{
                val release=AppUpdater.check()
                checkedAt=SystemClock.elapsedRealtime()
                val file=withContext(Dispatchers.IO){
                    AppUpdater.clean(app,release)
                    release?.let{r->AppUpdater.finished(app,r)?.takeIf{f->runCatching{AppUpdater.verify(app,f,r)}.isSuccess}}
                }
                when{release==null->UpdateStep.Current;file!=null->UpdateStep.Ready(release,file);else->UpdateStep.Available(release)}
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(quiet)before else UpdateStep.Failed(explain(e),null)}
            // Long enough to be seen, so the button never looks as if it did nothing.
            if(!quiet)delay((800-(SystemClock.elapsedRealtime()-started)).coerceAtLeast(0))
            step.value=result
        }
    }
    /** Downloads, checks and then installs in one go. */
    fun update(context:Context,release:UpdateRelease){
        if(working())return
        val app=context.applicationContext
        val previous=job
        step.value=UpdateStep.Downloading(release,0,0)
        job=scope.launch{
            previous?.cancelAndJoin()
            try{
                var shown=0L;var markTime=0L;var markBytes=0L;var speed=0L
                val file=AppUpdater.download(app,release){done->
                    val now=SystemClock.elapsedRealtime()
                    if(markTime==0L){markTime=now;markBytes=done}
                    if(now-markTime>=1000){
                        val latest=(done-markBytes)*1000/(now-markTime)
                        speed=if(speed==0L)latest else (speed*2+latest)/3
                        markTime=now;markBytes=done
                    }
                    if(now-shown>=100||done==release.size){
                        shown=now;val rate=speed
                        scope.launch{(step.value as? UpdateStep.Downloading)?.let{step.value=it.copy(done=maxOf(done,it.done),perSecond=rate)}}
                    }
                }
                step.value=UpdateStep.Verifying(release)
                withContext(Dispatchers.IO){AppUpdater.verify(app,file,release)}
                step.value=UpdateStep.Ready(release,file)
                // Installing closes the app, so never do it by surprise during a call or after leaving.
                if(!Calls.state.value.active&&visible)install(app)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){step.value=UpdateStep.Failed(explain(e),release)}
        }
    }
    var visible=false
    fun cancel(){
        val now=step.value as? UpdateStep.Downloading?:return
        AppUpdater.stopTransfer();job?.cancel()
        step.value=UpdateStep.Available(now.release)
    }
    fun install(context:Context){
        val app=context.applicationContext
        val (release,file)=when(val s=step.value){is UpdateStep.Ready->s.release to s.file;is UpdateStep.Installing->s.release to s.file;else->return}
        if(Calls.state.value.active)return
        if(!app.packageManager.canRequestPackageInstalls()){step.value=UpdateStep.Ready(release,file,needsPermission=true);return}
        step.value=UpdateStep.Installing(release,file)
        scope.launch{
            try{withContext(Dispatchers.IO){AppUpdater.verify(app,file,release);AppUpdater.install(app,file)}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){step.value=UpdateStep.Failed(explain(e),release)}
        }
    }
    /** Back from Android's settings: carry on if the permission is now on. */
    fun resumed(context:Context){
        val s=step.value
        if(s is UpdateStep.Ready&&s.needsPermission&&context.packageManager.canRequestPackageInstalls())install(context)
    }
    fun installAnswer(status:Int,intent:Intent?){
        val s=step.value as? UpdateStep.Installing
        when(status){
            PackageInstaller.STATUS_PENDING_USER_ACTION->question.value=intent
            PackageInstaller.STATUS_SUCCESS->Unit
            PackageInstaller.STATUS_FAILURE_ABORTED->if(s!=null)step.value=UpdateStep.Ready(s.release,s.file)
            else->if(s!=null)step.value=UpdateStep.Failed(when(status){
                PackageInstaller.STATUS_FAILURE_STORAGE->"Your phone is almost full. Free up some space and try again."
                PackageInstaller.STATUS_FAILURE_BLOCKED->"Android blocked the update. Check Play Protect or your phone's security settings."
                PackageInstaller.STATUS_FAILURE_CONFLICT,PackageInstaller.STATUS_FAILURE_INCOMPATIBLE->"This update doesn't fit the app on this phone."
                else->"Android could not install the update. Try again."
            },s.release)
        }
    }
    /** True once, the first time a newer version opens. */
    fun justUpdated(context:Context):Boolean{
        val prefs=context.getSharedPreferences("updates",Context.MODE_PRIVATE)
        val last=prefs.getInt("version",0)
        if(last!=BuildConfig.VERSION_CODE)prefs.edit().putInt("version",BuildConfig.VERSION_CODE).apply()
        // Versions before 0.3.1 did not write this down; Android still knows the app was updated.
        if(last==0)return runCatching{context.packageManager.getPackageInfo(context.packageName,0).run{lastUpdateTime>firstInstallTime}}.getOrDefault(false)
        return last<BuildConfig.VERSION_CODE
    }
}

class UpdateReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        when(intent.action){
            INSTALL->Updates.installAnswer(intent.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE),
                @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT))
            Intent.ACTION_MY_PACKAGE_REPLACED->{
                // Android closes the app to update it; this is the way back in.
                val manager=context.getSystemService(NotificationManager::class.java)
                manager.createNotificationChannel(NotificationChannel("app_updates","App updates",NotificationManager.IMPORTANCE_DEFAULT))
                val open=PendingIntent.getActivity(context,3,Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),PendingIntent.FLAG_IMMUTABLE)
                runCatching{manager.notify(2,Notification.Builder(context,"app_updates").setSmallIcon(R.drawable.voice_icon)
                    .setContentTitle("CaraTiempo is updated").setContentText("Version ${BuildConfig.VERSION_NAME} is ready. Tap to open.").setContentIntent(open).setAutoCancel(true).build())}
            }
        }
    }
    companion object{const val INSTALL="com.caratiempo.app.INSTALL_ANSWER"}
}
