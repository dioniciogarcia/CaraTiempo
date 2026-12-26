package com.caratiempo.app
import org.junit.Assert.*
import org.junit.Test
class HeatGovernorTest {
    private val cool=HeatSample(0)
    @Test fun staysAtTheChosenQualityWhileCool(){val g=HeatGovernor();for(s in 0..60)assertEquals(0,g.take(cool,s*3000L));assertFalse(g.cooling(0))}
    @Test fun oneWarmReadingIsNotATrend(){
        val g=HeatGovernor();assertEquals(0,g.take(HeatSample(1),0));assertEquals(0,g.take(cool,3000));assertEquals(0,g.take(HeatSample(1),6000));assertEquals(1,g.take(HeatSample(1),9000));assertTrue(g.cooling(0))
        assertFalse("already below that by choice",g.cooling(1))
    }
    @Test fun goesDownStepByStepWithPauses(){
        val g=HeatGovernor();val seen=(0..10).map{g.take(HeatSample(2),it*3000L)}
        assertEquals(listOf(0,1,1,1,1,2,2,2,2,2,2),seen)
    }
    @Test fun severeHeatActsAtOnce(){val g=HeatGovernor();assertEquals(3,g.take(HeatSample(3),0));assertEquals(4,g.take(HeatSample(4),1));assertEquals(5,g.take(HeatSample(6),2))}
    @Test fun comesBackSlowlyAndSlowerAfterARelapse(){
        val g=HeatGovernor();g.take(HeatSample(2),0);assertEquals(1,g.take(HeatSample(2),10_000))
        assertEquals(1,g.take(cool,13_000));assertEquals(1,g.take(cool,57_000));assertEquals(0,g.take(cool,58_000))
        // Warm again right away: the next return waits twice as long.
        g.take(HeatSample(1),70_000);assertEquals(1,g.take(HeatSample(1),73_000));g.take(cool,76_000);assertEquals(1,g.take(cool,76_000+45_000));assertEquals(0,g.take(cool,76_000+90_000))
    }
    @Test fun usesTheForecastAndTheBattery(){
        val g=HeatGovernor();assertEquals(0,g.wanted(HeatSample(0,.7f,38f)));assertEquals(1,g.wanted(HeatSample(0,.88f)));assertEquals(3,g.wanted(HeatSample(0,1.05f)));assertEquals(2,g.wanted(HeatSample(0,null,43.5f)));assertEquals(0,g.wanted(HeatSample(0,Float.NaN)))
    }
    @Test fun followsTheSetting(){
        assertEquals(2,HeatGovernor(sensitivity=HeatSensitivity.EARLY).wanted(HeatSample(1)));assertEquals(0,HeatGovernor(sensitivity=HeatSensitivity.LATE).wanted(HeatSample(1)))
        val off=HeatGovernor(enabled=false);assertEquals(0,off.wanted(HeatSample(3,1.2f,47f)));assertEquals("Android's critical warning always counts",4,off.wanted(HeatSample(4)))
        assertEquals("critical is never softened",4,HeatGovernor(sensitivity=HeatSensitivity.LATE).wanted(HeatSample(4)))
    }
    @Test fun anOverloadedEncoderIsNotCalledHeat(){
        val g=HeatGovernor();val busy=HeatSample(0,encoderBusy=true);g.take(busy,0);g.take(busy,3000);assertEquals(1,g.take(busy,6000));assertFalse(g.cooling(0))
        assertEquals(1,g.take(cool,9000));assertEquals(1,g.take(cool,60_000));assertEquals(0,g.take(cool,99_000))
    }
    @Test fun theLadderOnlyGoesDown(){
        VIDEO_LADDER.zipWithNext{a,b->assertTrue(b.height<=a.height&&b.fps*b.height<a.fps*a.height&&b.rate<a.rate)}
        for(q in Quality.entries){val s=VIDEO_LADDER[q.rung];assertEquals(q.height,s.height);assertEquals(q.fps,s.fps);assertEquals(q.videoRate,s.rate)}
    }
}