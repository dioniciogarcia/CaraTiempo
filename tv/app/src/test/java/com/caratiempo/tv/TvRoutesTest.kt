package com.caratiempo.tv

import android.media.AudioDeviceInfo.*
import org.junit.Assert.*
import org.junit.Test

class TvRoutesTest{
    private val speaker=TvDevice(1,TYPE_BUILTIN_SPEAKER,"TV");private val hdmi=TvDevice(2,TYPE_HDMI,"HDMI")
    private val classic=TvDevice(3,TYPE_BLUETOOTH_SCO,"Buds");private val low=TvDevice(4,TYPE_BLE_HEADSET,"Buds");private val usb=TvDevice(5,TYPE_USB_HEADSET,"USB")
    @Test fun onlyRealHeadsetsAreChosenByThemselves(){assertNull(TvRoutes.best(listOf(speaker,hdmi)));assertEquals(low,TvRoutes.best(listOf(speaker,usb,classic,low)))}
    @Test fun aHeadsetThatArrivesTakesOver(){
        assertEquals(classic,TvRoutes.arrived(listOf(speaker,usb),listOf(speaker,usb,classic)))
        assertNull("the same one under a new number is not news",TvRoutes.arrived(listOf(classic),listOf(classic.copy(id=9))))
        assertNull(TvRoutes.arrived(listOf(speaker),listOf(speaker,hdmi)))
    }
    @Test fun noticesWhenItIsGone(){assertTrue(TvRoutes.present(listOf(classic.copy(id=9)),classic));assertFalse(TvRoutes.present(listOf(speaker),classic))}
    @Test fun voiceKeepsRepairDataAndNoGaps(){
        val out=opusVoice("m=audio 9 x 111\r\na=rtpmap:111 opus/48000/2\r\na=fmtp:111 minptime=10;useinbandfec=1\r\n")
        for(x in listOf("minptime=10","useinbandfec=1","maxaveragebitrate=96000","usedtx=0"))assertTrue(x,out.contains(x))
        assertEquals("nothing to change","v=0",opusVoice("v=0"))
    }
}