package de.rapsland.huaweiwatch.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.rapsland.huaweiwatch.BeyondGlanceApp
import de.rapsland.huaweiwatch.data.MarketOverviewParser
import de.rapsland.huaweiwatch.protocol.WatchBinParser

/**
 * Dedicated, signature-permission-protected receiver for MarketWatch Pro's
 * 3-slot market overview broadcasts (`de.rapsland.huaweiwatch.ACTION_MARKET_UPDATE`).
 *
 * Completely isolated from [ExternalDataReceiver] (Libre / Marstek / xDrip) and
 * makes zero network calls inside BeyondGlance.
 */
class MarketDataReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_MARKET_UPDATE) return
        val app = context.applicationContext as? BeyondGlanceApp ?: return
        val rawJson = intent.getStringExtra(EXTRA_SNAPSHOT_JSON) ?: return
        val existing = app.hubStore.state.value.marketOverview
        val merged = MarketOverviewParser.parseAndMerge(
            rawJson = rawJson,
            existing = existing,
            nowMs = System.currentTimeMillis()
        ) ?: return
        app.hubStore.updateMarketOverview(merged)

        // GT 2 Pro (LiteOS 2.0) fails Watch->Phone sendMsg with error 2060, so Phone->Watch
        // P2P push on the 3 daily slots (09:00 / 15:45 / 22:00) or explicit manual sync is
        // required to populate the watch's offline cache (`internal://app/last_market.json`).
        val st = app.hubStore.state.value
        if (st.marketOverviewEnabled && app.bleManager.uiState.value.isPaired) {
            app.bleManager.pushSnapshotToWatch(
                destinationPkg = WatchBinParser.MARKET_WATCH_PACKAGE,
                forceIfInactive = true,
                allowWake = true
            )
        }
    }

    companion object {
        const val ACTION_MARKET_UPDATE = "de.rapsland.huaweiwatch.ACTION_MARKET_UPDATE"
        const val ACTION_REQUEST_MARKET_REFRESH = "com.marketwatch.app.ACTION_WATCH_HUB_REQUEST"
        const val PERMISSION_PUSH_MARKET_DATA = "de.rapsland.huaweiwatch.permission.PUSH_MARKET_DATA"
        const val MARKETWATCH_PACKAGE = "com.marketwatch.app"
        const val EXTRA_SNAPSHOT_JSON = "snapshotJson"
    }
}
