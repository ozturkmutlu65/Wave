package com.android.wave.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.android.wave.R
import com.android.wave.Wave
import com.android.wave.data.formatFrequency
import com.android.wave.fm.FmTuner
import com.android.wave.fm.LogoBitmaps
import com.android.wave.fm.RadioController
import com.android.wave.ui.MainActivity

/**
 * Home screen widget: station, frequency and controls.
 */
class WaveWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val state = Wave.radio.state.value
        val favorite = Wave.stations.get(state.frequency)?.favorite == true
        manager.updateAppWidget(ids, views(context, state, favorite))
    }

    override fun onReceive(context: Context, intent: Intent) {
        // A widget tap counts as the user's, so the radio may start its foreground service
        when (intent.action) {
            ACTION_TOGGLE -> Wave.radio.toggle()
            ACTION_NEXT -> Wave.radio.skip(up = true)
            ACTION_PREVIOUS -> Wave.radio.skip(up = false)
            ACTION_FAVORITE -> Wave.radio.toggleFavorite()
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val ACTION_TOGGLE = "com.android.wave.widget.TOGGLE"
        private const val ACTION_NEXT = "com.android.wave.widget.NEXT"
        private const val ACTION_PREVIOUS = "com.android.wave.widget.PREVIOUS"
        private const val ACTION_FAVORITE = "com.android.wave.widget.FAVORITE"

        suspend fun update(context: Context, state: RadioController.State, favorite: Boolean) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, WaveWidget::class.java))
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, views(context, state, favorite))
            if (state.logo != null && LogoBitmaps.cached(state.logo) == null) {
                LogoBitmaps.load(context, state.logo) ?: return
                manager.updateAppWidget(ids, views(context, state, favorite))
            }
        }

        private fun views(
            context: Context,
            state: RadioController.State,
            favorite: Boolean,
        ) = RemoteViews(context.packageName, R.layout.widget_wave).apply {
            val on = state.power != FmTuner.Power.OFF
            setTextViewText(R.id.widget_frequency, formatFrequency(state.frequency))
            setTextViewText(
                R.id.widget_name,
                state.name.ifEmpty { context.getString(R.string.app_name) },
            )
            setTextViewText(
                R.id.widget_status,
                when (state.power) {
                    FmTuner.Power.OFF -> context.getString(R.string.tile_off)
                    FmTuner.Power.STARTING -> context.getString(R.string.state_starting)
                    FmTuner.Power.ON -> state.radioText.ifEmpty {
                        context.getString(R.string.state_on_air)
                    }
                },
            )

            val logo = LogoBitmaps.cached(state.logo)
            if (logo != null) {
                setImageViewBitmap(R.id.widget_logo, logo)
                setViewVisibility(R.id.widget_logo, View.VISIBLE)
                setViewVisibility(R.id.widget_logo_placeholder, View.GONE)
            } else {
                setViewVisibility(R.id.widget_logo, View.GONE)
                setViewVisibility(R.id.widget_logo_placeholder, View.VISIBLE)
            }

            setImageViewResource(R.id.widget_power, if (on) R.drawable.ic_pause else R.drawable.ic_play)
            setImageViewResource(
                R.id.widget_favorite,
                if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline,
            )

            setOnClickPendingIntent(R.id.widget_power, broadcast(context, ACTION_TOGGLE))
            setOnClickPendingIntent(R.id.widget_next, broadcast(context, ACTION_NEXT))
            setOnClickPendingIntent(R.id.widget_previous, broadcast(context, ACTION_PREVIOUS))
            setOnClickPendingIntent(R.id.widget_favorite, broadcast(context, ACTION_FAVORITE))
            setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }

        private fun broadcast(context: Context, action: String): PendingIntent =
            PendingIntent.getBroadcast(
                context, action.hashCode(),
                Intent(context, WaveWidget::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}
