package com.caratiempo.wear

enum class RouteKind(val label:String,val headset:Boolean){
    EARPIECE("Earpiece",false),SPEAKER("Speaker",false),
    BLUETOOTH("Bluetooth",true),HEARING("Hearing aid",true),USB("USB headset",true),WIRED("Headphones",true),OTHER("Other",false)
}
internal data class RouteDevice(val id:Int,val kind:RouteKind,val name:String="",val lowEnergy:Boolean=false){
    /** Two Bluetooth headsets need their own names; one is just "Bluetooth". */
    fun label(all:List<RouteDevice>)=if((kind.headset&&all.count{it.kind==kind}>1||kind==RouteKind.OTHER)&&name.isNotBlank())name else kind.label
}

/** Which device should carry a call. Android details are in CallAudio; these are only the decisions. */
internal object AudioRoutes{
    /** One pair of headphones can appear twice, once for classic Bluetooth and once for LE Audio. LE sounds better. */
    fun tidy(devices:List<RouteDevice>):List<RouteDevice>{
        val low=devices.filter{it.lowEnergy}.map{it.name}.toSet()
        return devices.filterNot{it.kind==RouteKind.BLUETOOTH&&!it.lowEnergy&&it.name.isNotBlank()&&it.name in low}.distinctBy{it.kind to if(it.kind.headset)it.name.ifBlank{it.id.toString()} else ""}
    }
    private fun best(devices:List<RouteDevice>)=devices.filter{it.kind.headset}.minByOrNull{it.kind.ordinal}
    /** At the start of a call: headphones if there are any, otherwise the loudspeaker. */
    fun initial(devices:List<RouteDevice>)=best(devices)?:devices.firstOrNull{it.kind==RouteKind.SPEAKER}?:devices.firstOrNull()
    /** Headphones that were connected during the call take over, as people expect. */
    fun arrived(before:List<RouteDevice>,after:List<RouteDevice>)=best(after.filter{new->before.none{it.kind==new.kind&&it.name==new.name}})
    /** The device in use went away: back to what was used before it, or else other headphones, or the loudspeaker. */
    fun fallback(after:List<RouteDevice>,previous:RouteDevice?)=
        previous?.let{old->find(after,old)}?:initial(after)
    /** The same device can come back under another number. */
    fun find(devices:List<RouteDevice>,wanted:RouteDevice)=devices.firstOrNull{it.id==wanted.id&&it.kind==wanted.kind}
        ?:devices.firstOrNull{it.kind==wanted.kind&&(it.name==wanted.name||!wanted.kind.headset)}
}
