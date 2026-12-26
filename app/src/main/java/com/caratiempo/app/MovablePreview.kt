package com.caratiempo.app

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Your own picture, floating over the other person's video. It can be put anywhere, and it only moves: the camera,
 * the picture and the view that draws it are never touched. [blocks] are controls it must not stay on top of.
 */
@Composable internal fun MovablePreview(width:Dp,height:Dp,blocks:List<Frame>,content:@Composable BoxScope.()->Unit){
    val context=LocalContext.current;val density=LocalDensity.current;val direction=LocalLayoutDirection.current
    // Free of the camera cut-out, the system bars and the strip where Android reads its own gestures.
    val edges=WindowInsets.safeDrawing.union(WindowInsets.mandatorySystemGestures)
    BoxWithConstraints(Modifier.fillMaxSize()){
        val w=with(density){width.roundToPx()};val h=with(density){height.roundToPx()};val margin=with(density){12.dp.roundToPx()}
        val area=Frame(edges.getLeft(density,direction)+margin,edges.getTop(density)+margin,
            constraints.maxWidth-edges.getRight(density,direction)-margin,constraints.maxHeight-edges.getBottom(density)-margin)
        var spot by remember{mutableStateOf(Preferences.previewSpot(context))}
        var drag by remember{mutableStateOf<IntOffset?>(null)}
        val rest=PreviewSpot.avoid(PreviewSpot.toPixels(spot,area,w,h),w,h,area,blocks,margin)
        val place=animateIntOffsetAsState(drag?:IntOffset(rest.first,rest.second),
            if(drag!=null)snap() else spring(stiffness=Spring.StiffnessMediumLow,visibilityThreshold=IntOffset.VisibilityThreshold),label="own picture")
        val room by rememberUpdatedState(area)
        Box(Modifier.offset{place.value}.size(width,height).systemGestureExclusion()
            .pointerInput(w,h){
                var at=Offset.Zero
                fun drop(){drag?.let{spot=PreviewSpot.toSpot(it.x,it.y,room,w,h);Preferences.setPreviewSpot(context,spot)};drag=null}
                detectDragGestures(onDragStart={at=Offset(place.value.x.toFloat(),place.value.y.toFloat());drag=place.value},onDragEnd=::drop,onDragCancel=::drop){change,by->
                    change.consume();at+=by
                    val (x,y)=PreviewSpot.inside(at.x.roundToInt(),at.y.roundToInt(),room,w,h);drag=IntOffset(x,y)
                }
            }
            .semantics{contentDescription="Your camera. Drag to move it."}
            .shadow(14.dp,RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(Color(0xFF141D2E)),content=content)
    }
}