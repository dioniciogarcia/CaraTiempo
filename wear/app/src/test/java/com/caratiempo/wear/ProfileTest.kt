package com.caratiempo.wear

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileTest{
    @Test fun lookingAtAProfileOnlyTalksAboutWifi(){
        assertEquals("Connecting to Wi-Fi…",wifiText(WifiPhase.Connecting,false,false))
        assertEquals("Wi-Fi ready",wifiText(WifiPhase.Ready,false,false))
        assertEquals("Connects when you call",wifiText(WifiPhase.Idle,false,false))
    }
    @Test fun callingSaysWhatItWaitsFor(){
        assertEquals("Waiting for Wi-Fi to call…",wifiText(WifiPhase.Connecting,true,false))
        assertEquals("Waiting for Wi-Fi to join…",wifiText(WifiPhase.Connecting,true,true))
        assertEquals("Calling…",wifiText(WifiPhase.Ready,true,false))
        assertEquals("Joining…",wifiText(WifiPhase.Ready,true,true))
    }
    @Test fun noWifiIsSaidEitherWay()=listOf(true,false).forEach{assertEquals("No Wi-Fi",wifiText(WifiPhase.Unavailable,it,false))}
    /** The same numbers as on the phone and the website, so a person has one color everywhere. */
    @Test fun colorsMatchThePhone(){assertEquals(listOf(1,2,3,2,0),listOf("lucy","randy","marisol","tomas","abuela").map{tone(it)})}
}
