package com.cayadev.mikuwatch

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture

/** v0.7.0: Wear OS tile (swipe left from the watch face) with one big button that switches Miku. */
class MikuTileService : TileService() {

    private companion object {
        const val RES_VERSION = "1"
        const val IMG_ON = "miku_on"
        const val IMG_OFF = "miku_off"
        const val TEAL = 0xFF39C5BB.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val GREY = 0xFF9BA7B4.toInt()
        const val DARK = 0xFF06201E.toInt()
        const val BUTTON_OFF = 0xFF232C38.toInt()
    }

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        // a tap on the button arrives here as the id of the clicked element
        MikuSwitch.applyTap(Prefs.get(this), requestParams.currentState.lastClickableId)
        return immediate(
            TileBuilders.Tile.Builder()
                .setResourcesVersion(RES_VERSION)
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout()))
                .build()
        )
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> = immediate(
        ResourceBuilders.Resources.Builder()
            .setVersion(RES_VERSION)
            .addIdToImageMapping(IMG_ON, image(R.drawable.miku_shimeji_wave))
            .addIdToImageMapping(IMG_OFF, image(R.drawable.miku_shimeji_sleep))
            .build()
    )

    private fun layout(): LayoutElementBuilders.LayoutElement {
        val serviceOn = MikuSwitch.isServiceEnabled(this)
        val on = serviceOn && MikuSwitch.isOn(this)
        val title = getString(
            when {
                !serviceOn -> R.string.tile_service_off
                on -> R.string.toast_miku_on
                else -> R.string.toast_miku_off
            }
        )
        val button = getString(
            when {
                !serviceOn -> R.string.tile_open_settings
                on -> R.string.tile_turn_off
                else -> R.string.tile_turn_on
            }
        )
        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(
                LayoutElementBuilders.Image.Builder()
                    .setResourceId(if (on) IMG_ON else IMG_OFF)
                    .setWidth(dp(64f)).setHeight(dp(64f))
                    .build()
            )
            .addContent(text(title, 15f, if (on) WHITE else GREY))
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(8f)).build())
            .addContent(button(button, highlighted = !on, openSettings = !serviceOn))
            .build()
        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(column)
            .build()
    }

    private fun button(label: String, highlighted: Boolean, openSettings: Boolean): LayoutElementBuilders.LayoutElement {
        val action: ActionBuilders.Action = if (openSettings) {
            ActionBuilders.LaunchAction.Builder().setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName(MainActivity::class.java.name)
                    .build()
            ).build()
        } else {
            ActionBuilders.LoadAction.Builder().build()
        }
        val clickable = ModifiersBuilders.Clickable.Builder()
            .setId(if (openSettings) "settings" else MikuSwitch.tapId(Prefs.get(this)))
            .setOnClick(action)
            .build()
        return LayoutElementBuilders.Box.Builder()
            .setWidth(dp(112f)).setHeight(dp(48f))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(clickable)
                    .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription(label).build())
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(argb(if (highlighted) TEAL else BUTTON_OFF))
                            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(24f)).build())
                            .build()
                    )
                    .build()
            )
            .addContent(text(label, 16f, if (highlighted) DARK else WHITE))
            .build()
    }

    private fun text(value: String, size: Float, color: Int) = LayoutElementBuilders.Text.Builder()
        .setText(value)
        .setMaxLines(1)
        .setFontStyle(
            LayoutElementBuilders.FontStyle.Builder()
                .setSize(sp(size))
                .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                .setColor(argb(color))
                .build()
        )
        .build()

    private fun image(resId: Int) = ResourceBuilders.ImageResource.Builder()
        .setAndroidResourceByResId(
            ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(resId).build()
        )
        .build()

    private fun <T : Any> immediate(value: T): ListenableFuture<T> =
        CallbackToFutureAdapter.getFuture { it.set(value); "miku tile" }
}
