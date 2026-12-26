package com.caratiempo.app
import org.junit.Assert.*
import org.junit.Test
class SdpTest {
    private val sdp="v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=rtpmap:111 opus/48000/2\r\na=fmtp:111 minptime=10;useinbandfec=1\r\nm=video 9 UDP/TLS/RTP/SAVPF 96 97 102\r\na=rtpmap:96 VP8/90000\r\na=rtpmap:97 rtx/90000\r\na=rtpmap:102 H264/90000\r\n"
    @Test fun hardwareVideoFirstAndNothingLost(){
        val out=preferH264(sdp);assertTrue(out.contains("m=video 9 UDP/TLS/RTP/SAVPF 102 96 97\r\n"));assertEquals(sdp.length,out.length)
        val none=sdp.replace("H264","VP9");assertEquals(none,preferH264(none));assertEquals("v=0",preferH264("v=0"))
    }
    @Test fun opusKeepsLossProtection(){
        val out=opusQuality(sdp,256_000);assertTrue(out.contains("maxaveragebitrate=256000"));assertTrue(out.contains("useinbandfec=1"));assertTrue(out.contains("usedtx=0"));assertEquals(out,opusQuality(out,256_000))
    }
    @Test fun aNarrowNetworkIsNotAnOverloadedEncoder(){
        val load=EncoderLoad();val source=mapOf<String,Any>("framesPerSecond" to 30.0)
        fun out(frames:Int,time:Double,fps:Double,reason:String)=mapOf<String,Any>("framesEncoded" to frames,"totalEncodeTime" to time,"framesPerSecond" to fps,"qualityLimitationReason" to reason)
        assertFalse(load.busy(out(100,1.0,30.0,"none"),source));assertFalse(load.busy(out(200,2.0,30.0,"none"),source))
        assertFalse("bandwidth",load.busy(out(250,2.5,12.0,"bandwidth"),source));assertTrue("frames dropped",load.busy(out(300,3.0,12.0,"none"),source))
        assertTrue("too slow",load.busy(out(330,6.5,30.0,"none"),source));assertTrue("WebRTC says so",load.busy(out(400,7.0,30.0,"cpu"),source));assertFalse(load.busy(null,null))
    }
}