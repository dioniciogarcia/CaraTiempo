package com.caratiempo.wear

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.DimensionBuilders.wrap
import androidx.wear.protolayout.LayoutElementBuilders as L
import androidx.wear.protolayout.ModifiersBuilders as M
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture

/** Swipe from the watch face and tap a person to open their profile, ready to call. */
class CallTile:TileService(){
    private fun <T> now(value:T):ListenableFuture<T> = CallbackToFutureAdapter.getFuture{it.set(value);"tile"}
    override fun onTileRequest(request:RequestBuilders.TileRequest):ListenableFuture<TileBuilders.Tile> =
        now(TileBuilders.Tile.Builder().setResourcesVersion("1").setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout())).build())
    override fun onTileResourcesRequest(request:RequestBuilders.ResourcesRequest):ListenableFuture<ResourceBuilders.Resources> =
        now(ResourceBuilders.Resources.Builder().setVersion("1").build())

    private fun open(contact:Contact?):M.Clickable{
        val activity=ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(MainActivity::class.java.name)
        if(contact!=null)activity.addKeyToExtraMapping("call",ActionBuilders.stringExtra(contact.id)).addKeyToExtraMapping("key",ActionBuilders.stringExtra(QuickContacts.key(this)))
        return M.Clickable.Builder().setId(contact?.id?:"open").setOnClick(ActionBuilders.LaunchAction.Builder().setAndroidActivity(activity.build()).build()).build()
    }
    @androidx.annotation.OptIn(androidx.wear.protolayout.expression.ProtoLayoutExperimental::class)
    private fun text(value:String,size:Float,color:Int,bold:Boolean=true)=L.Text.Builder().setText(value).setMaxLines(1)
        .setFontStyle(L.FontStyle.Builder().setSize(sp(size)).setColor(argb(color)).setWeight(if(bold)L.FONT_WEIGHT_BOLD else L.FONT_WEIGHT_MEDIUM).build()).build()
    private fun round(color:Int,radius:Float)=M.Background.Builder().setColor(argb(color)).setCorner(M.Corner.Builder().setRadius(dp(radius)).build()).build()
    private fun space(height:Float)=L.Spacer.Builder().setHeight(dp(height)).setWidth(dp(1f)).build()
    private fun person(c:Contact):L.LayoutElement{
        val name=displayName(c.name).substringBefore(' ')
        return L.Column.Builder().setWidth(dp(62f)).setHorizontalAlignment(L.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(M.Modifiers.Builder().setClickable(open(c)).setSemantics(M.Semantics.Builder().setContentDescription("Open $name").build()).build())
            .addContent(L.Box.Builder().setWidth(dp(54f)).setHeight(dp(54f)).setModifiers(M.Modifiers.Builder().setBackground(round(0xFF2A4372.toInt(),27f)).build()).addContent(text(name.take(1),23f,0xFFE3EEFF.toInt())).build())
            .addContent(space(4f)).addContent(text(name,13f,0xFFFFFFFF.toInt())).build()
    }
    internal fun layout(signedIn:Boolean=SecretStore.read(this,"account_session").isNotEmpty()):L.LayoutElement{
        val people=if(signedIn)QuickContacts.read(this).take(3) else emptyList()
        val column=L.Column.Builder().setHorizontalAlignment(L.HORIZONTAL_ALIGN_CENTER).addContent(text("CaraTiempo",14f,0xFFC6D2E4.toInt(),false)).addContent(space(12f))
        if(people.isEmpty())column.addContent(text(if(signedIn)"Open to load contacts" else "Sign in to call",15f,0xFFFFFFFF.toInt(),false))
        else column.addContent(L.Row.Builder().setVerticalAlignment(L.VERTICAL_ALIGN_TOP).apply{people.forEach{addContent(person(it))}}.build())
        column.addContent(space(14f)).addContent(L.Box.Builder().setHeight(dp(44f)).setWidth(dp(112f))
            .setModifiers(M.Modifiers.Builder().setBackground(round(0xFF16213A.toInt(),22f)).setClickable(open(null)).build())
            .addContent(text(if(people.isEmpty())"Open" else "Contacts",14f,0xFFFFFFFF.toInt())).build())
        return L.Box.Builder().setWidth(expand()).setHeight(expand()).addContent(column.setWidth(wrap()).build()).build()
    }
}
