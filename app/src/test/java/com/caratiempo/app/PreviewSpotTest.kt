package com.caratiempo.app
import org.junit.Assert.*
import org.junit.Test
class PreviewSpotTest {
    private val upright=Frame(16,40,374,600);private val sideways=Frame(60,16,780,360)
    @Test fun startsAtTheBottomRight(){assertEquals(258 to 436,PreviewSpot.toPixels(Spot(),upright,116,164))}
    @Test fun staysWhereItWasLeftAndKeepsItsPlaceWhenTurning(){
        val spot=PreviewSpot.toSpot(100,200,upright,116,164);assertEquals(100 to 200,PreviewSpot.toPixels(spot,upright,116,164))
        val (x,y)=PreviewSpot.toPixels(spot,sideways,116,164);assertTrue(x>=60&&x+116<=780&&y>=16&&y+164<=360)
        assertEquals(spot.x,PreviewSpot.toSpot(x,y,sideways,116,164).x,.01f)
    }
    @Test fun neverLeavesTheScreen(){
        assertEquals(16 to 436,PreviewSpot.inside(-500,9999,upright,116,164));assertEquals(0 to 0,PreviewSpot.inside(5,5,Frame(0,0,50,50),116,164))
    }
    @Test fun movesOffTheControlsByTheShortestWay(){
        val panel=Frame(14,560,376,800);val all=Frame(16,40,374,810)
        assertEquals(258 to 560-12-164,PreviewSpot.avoid(258 to 646,116,164,all,listOf(panel),12));assertEquals(20 to 60,PreviewSpot.avoid(20 to 60,116,164,all,listOf(panel),12))
        assertEquals(446 to 240,PreviewSpot.avoid(300 to 300,150,104,Frame(16,16,784,344),listOf(Frame(14,200,434,350)),12))
    }
    @Test fun remembersOnlySensiblePlaces(){
        val spot=Spot(.25f,.5f);assertEquals(spot,PreviewSpot.read(PreviewSpot.save(spot)));assertEquals(Spot(1f,0f),PreviewSpot.read("9,-4"))
        for(bad in listOf(null,"","x,1","NaN,0","1"))assertEquals(Spot(),PreviewSpot.read(bad))
    }
}