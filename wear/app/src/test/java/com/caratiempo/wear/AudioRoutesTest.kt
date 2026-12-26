package com.caratiempo.wear
import com.caratiempo.wear.RouteKind.*
import org.junit.Assert.*
import org.junit.Test
class AudioRoutesTest {
    private val ear=RouteDevice(1,EARPIECE);private val loud=RouteDevice(2,SPEAKER);private val buds=RouteDevice(3,BLUETOOTH,"Soundcore P42i")
    private val wired=RouteDevice(4,WIRED);private val usb=RouteDevice(5,USB,"USB-C");private val phone=listOf(ear,loud)
    @Test fun startsOnHeadphonesOrTheLoudspeaker(){
        assertEquals(loud,AudioRoutes.initial(phone));assertEquals(wired,AudioRoutes.initial(phone+wired));assertEquals(buds,AudioRoutes.initial(phone+wired+buds))
        assertEquals(ear,AudioRoutes.initial(listOf(ear)));assertNull(AudioRoutes.initial(emptyList()))
    }
    @Test fun headphonesConnectedDuringTheCallTakeOver(){
        assertEquals(buds,AudioRoutes.arrived(phone,phone+buds));assertEquals(usb,AudioRoutes.arrived(phone+buds,phone+buds+usb))
        assertNull("nothing new",AudioRoutes.arrived(phone+buds,phone+buds.copy(id=9)));assertNull(AudioRoutes.arrived(listOf(loud),phone))
    }
    @Test fun goesBackToWhatWasUsedBefore(){
        assertEquals(ear,AudioRoutes.fallback(phone,ear));assertEquals(loud,AudioRoutes.fallback(phone,loud))
        assertEquals("the older route is gone too",loud,AudioRoutes.fallback(phone,wired));assertEquals(wired,AudioRoutes.fallback(phone+wired,null))
    }
    @Test fun oneHeadsetIsListedOnce(){
        val low=buds.copy(id=8,lowEnergy=true)
        assertEquals(listOf(ear,loud,low),AudioRoutes.tidy(listOf(ear,loud,buds,low)));assertEquals("Bluetooth",buds.label(phone+buds))
        val other=RouteDevice(6,BLUETOOTH,"Car");assertEquals("Soundcore P42i",buds.label(phone+buds+other));assertEquals(2,AudioRoutes.tidy(listOf(buds,other)).size)
    }
    @Test fun findsTheSameDeviceUnderAnotherNumber(){
        assertEquals(20,AudioRoutes.find(phone+buds.copy(id=20),buds)?.id);assertNull(AudioRoutes.find(phone,buds));assertEquals(7,AudioRoutes.find(listOf(loud.copy(id=7)),loud)?.id)
    }
}
