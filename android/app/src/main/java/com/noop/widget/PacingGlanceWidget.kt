package com.noop.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.noop.R
import com.noop.analytics.PacingZone
import com.noop.data.PemSymptomStore
import com.noop.ui.MainActivity
import com.noop.ui.PacingLiveBus
import com.noop.ui.PacingPrefs
import com.noop.ui.logicalDayKeyNow

/** Manifest entry point for the Noop-Pacing home-screen Glance widget. */
class PacingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PacingGlanceWidget()
}

/**
 * Restful Home Screen Glance Widget for ME/CFS Pacing.
 *
 * Displays Remaining PacePoints, current HR pacing zone, and Morning Stability at a glance
 * using the Twilight Teal / Soft Morning Mist palette.
 */
class PacingGlanceWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val dark = WidgetTheme.isDark(context)
        val live = PacingLiveBus.status.value
        val todayKey = logicalDayKeyNow()
        val entries = PemSymptomStore.ensureLoaded(context)
        val todayRow = entries.firstOrNull { it.dayKey == todayKey }

        val budget = live.dailyBudget ?: todayRow?.dailyBudget ?: PacingPrefs.baseDailyBudget(context)
        val used = live.pointsUsed ?: todayRow?.pacePointsSpent ?: 0.0
        val remaining = (budget - used).coerceAtLeast(0.0)
        val stability = todayRow?.stabilityScore
        val zoneLabel = when (live.zone) {
            PacingZone.REST -> context.getString(R.string.pacing_zone_rest)
            PacingZone.ACTIVITY -> context.getString(R.string.pacing_zone_activity)
            PacingZone.EXERTION -> context.getString(R.string.pacing_zone_exertion)
            null -> context.getString(R.string.widget_pacing_standby)
        }
        val titleText = context.getString(R.string.app_name)
        val heroText = context.getString(R.string.widget_pacing_remaining, remaining, budget)
        val subText = when {
            live.episodeActive -> context.getString(R.string.pacing_fgs_title_over_limit)
            stability != null && live.liveBpm != null ->
                context.getString(R.string.widget_pacing_meta_full, stability, live.liveBpm)
            stability != null ->
                context.getString(R.string.widget_pacing_meta_stability, stability)
            live.liveBpm != null ->
                context.getString(R.string.widget_pacing_meta_bpm, live.liveBpm)
            else -> context.getString(R.string.widget_pacing_tap_to_open)
        }

        provideContent {
            PacingWidgetBody(
                dark = dark,
                title = titleText,
                zone = zoneLabel,
                hero = heroText,
                subtitle = subText,
                overBudget = used >= budget,
                alertActive = live.episodeActive,
            )
        }
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable,
    ) {
        runCatching {
            val rv = android.widget.RemoteViews(context.packageName, R.layout.noop_widget_error)
            android.appwidget.AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, rv)
        }
    }

    companion object {
        suspend fun refreshAll(context: Context) {
            runCatching { PacingGlanceWidget().updateAll(context.applicationContext) }
        }
    }
}

@Composable
private fun PacingWidgetBody(
    dark: Boolean,
    title: String,
    zone: String,
    hero: String,
    subtitle: String,
    overBudget: Boolean,
    alertActive: Boolean,
) {
    val bg = ColorProvider(if (dark) Color(0xFF193138) else Color(0xFFF7FAF8))
    val primary = ColorProvider(if (dark) Color(0xFFF7F5EE) else Color(0xFF193138))
    val secondary = ColorProvider(if (dark) Color(0xFFA7DACB) else Color(0xFF355E5A))
    val accent = ColorProvider(
        when {
            alertActive || overBudget -> if (dark) Color(0xFFFF7B72) else Color(0xFFC93B32)
            else -> if (dark) Color(0xFFA7DACB) else Color(0xFF355E5A)
        },
    )

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(20.dp)
            .background(bg)
            .clickable(actionStartActivity<MainActivity>())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = TextStyle(color = secondary, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                modifier = GlanceModifier.defaultWeight(),
            )
            Text(
                text = zone,
                style = TextStyle(color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold),
            )
        }
        Spacer(GlanceModifier.height(4.dp))
        Text(
            text = hero,
            style = TextStyle(color = primary, fontSize = 18.sp, fontWeight = FontWeight.Bold),
        )
        Spacer(GlanceModifier.height(3.dp))
        Text(
            text = subtitle,
            style = TextStyle(color = secondary, fontSize = 11.sp),
        )
    }
}
