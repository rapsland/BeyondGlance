package de.rapsland.huaweiwatch.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Serializable
data class MarketOverviewItem(
    val id: String = "",
    val page: Int = 1,
    val label: String = "",
    val kind: String = "INDEX", // INDEX | ETF | STOCK
    val symbol: String = "",
    val currency: String = "USD",
    val changeBp: Int? = null,
    val asOfMs: Long? = null,
    val tradingDay: String? = null,
    val status: String = "ERROR", // LIVE | DELAYED | CLOSED | PRELIMINARY | STALE | NO_SOURCE | ERROR
    val source: String = "",
    val staleFallback: Boolean = false
)

@Serializable
data class MarketOverviewSnapshot(
    val v: Int = 1,
    val slot: String = "",
    val scheduledAtMs: Long = 0L,
    val fetchedAtMs: Long = 0L,
    val receivedAtMs: Long = 0L,
    val items: List<MarketOverviewItem> = emptyList()
) {
    val hasValue: Boolean get() = items.isNotEmpty() && fetchedAtMs > 0L
}

object MarketOverviewParser {
    const val SCHEMA_VERSION = 1
    const val MAX_JSON_BYTES = 8_192
    private const val MAX_CHANGE_BP = 50_000 // +/- 500.00% sanity bound
    private val ALLOWED_KINDS = setOf("INDEX", "ETF", "STOCK")
    private val ALLOWED_STATUSES = setOf("LIVE", "DELAYED", "CLOSED", "PRELIMINARY", "STALE", "NO_SOURCE", "ERROR")
    private val ID_REGEX = Regex("^[a-z0-9_]{1,24}$")
    private val BERLIN_ZONE: ZoneId = ZoneId.of("Europe/Berlin")
    private val jsonParser = Json { ignoreUnknownKeys = true }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    /**
     * Validates an incoming `snapshotJson` broadcast from MarketWatch Pro and safely merges it
     * with any existing persisted snapshot:
     * - Rejects unknown schema versions, oversized payloads (> 8 KB), invalid IDs/values/timestamps.
     * - Replaces only successful entries on partial failures; keeps previous valid item marked stale.
     * - Never lets an older quote timestamp overwrite a newer one for the same instrument.
     * - Never mixes old values when the symbol/kind/currency changed (source switch).
     */
    fun parseAndMerge(
        rawJson: String?,
        existing: MarketOverviewSnapshot?,
        nowMs: Long = System.currentTimeMillis()
    ): MarketOverviewSnapshot? {
        if (rawJson.isNullOrBlank()) return null
        if (rawJson.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES) return null

        val obj = runCatching { jsonParser.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val version = obj.int("v") ?: return null
        if (version != SCHEMA_VERSION) return null

        val slot = obj.str("slot").orEmpty().trim().take(40)
        val scheduledAtMs = (obj.long("scheduledAtMs") ?: 0L).coerceAtLeast(0L)
        val fetchedAtMs = obj.long("fetchedAtMs") ?: return null
        if (fetchedAtMs <= 0L || fetchedAtMs > nowMs + 10L * 60_000L) return null

        // Reject completely stale duplicate/out-of-order packets older than already persisted snapshot
        if (existing != null && existing.fetchedAtMs > 0L && fetchedAtMs < existing.fetchedAtMs) {
            return existing
        }

        val arr = obj["items"] as? JsonArray ?: return null
        if (arr.isEmpty() || arr.size > 16) return null

        val parsedItems = ArrayList<MarketOverviewItem>(arr.size)
        val seenIds = HashSet<String>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val id = o.str("id").orEmpty().trim().lowercase(Locale.ROOT)
            if (!ID_REGEX.matches(id) || !seenIds.add(id)) continue

            val kind = (o.str("kind") ?: "INDEX").trim().uppercase(Locale.ROOT)
            if (kind !in ALLOWED_KINDS) continue

            val status = (o.str("status") ?: "ERROR").trim().uppercase(Locale.ROOT)
            if (status !in ALLOWED_STATUSES) continue

            val changeBp = o.int("changeBp")?.takeIf { it in -MAX_CHANGE_BP..MAX_CHANGE_BP }
            val asOfMs = o.long("asOfMs")?.takeIf { it > 0L && it <= nowMs + 10L * 60_000L }

            val page = (o.int("page") ?: defaultPageForId(id)).coerceIn(1, 3)
            val label = o.str("label").orEmpty().trim().take(28).ifBlank { defaultLabelForId(id) }
            val symbol = o.str("symbol").orEmpty().trim().take(32)
            val currency = o.str("currency").orEmpty().trim().uppercase(Locale.ROOT).take(6).ifBlank { "USD" }
            val tradingDay = o.str("tradingDay").orEmpty().trim().take(12).takeIf { it.isNotEmpty() }
            val source = o.str("source").orEmpty().trim().take(24)
            val staleFallback = o.bool("staleFallback") ?: false

            parsedItems.add(
                MarketOverviewItem(
                    id = id,
                    page = page,
                    label = label,
                    kind = kind,
                    symbol = symbol,
                    currency = currency,
                    changeBp = changeBp,
                    asOfMs = asOfMs,
                    tradingDay = tradingDay,
                    status = status,
                    source = source,
                    staleFallback = staleFallback
                )
            )
        }
        if (parsedItems.isEmpty()) return null

        val prevById = existing?.items?.associateBy { it.id }.orEmpty()
        val mergedItems = parsedItems.map { fresh ->
            val old = prevById[fresh.id]
            if (fresh.status == "NO_SOURCE") return@map fresh
            val sameInstrument = old != null &&
                old.symbol.equals(fresh.symbol, ignoreCase = true) &&
                old.kind == fresh.kind &&
                old.currency.equals(fresh.currency, ignoreCase = true)
            if (!sameInstrument || old.changeBp == null) {
                return@map fresh
            }
            if (fresh.changeBp == null || fresh.status == "ERROR") {
                return@map old.copy(status = "STALE", staleFallback = true)
            }
            val oldTs = old.asOfMs ?: 0L
            val newTs = fresh.asOfMs ?: 0L
            if (oldTs > 0L && newTs > 0L && newTs < oldTs) {
                return@map old
            }
            fresh
        }

        return MarketOverviewSnapshot(
            v = version,
            slot = slot,
            scheduledAtMs = scheduledAtMs,
            fetchedAtMs = fetchedAtMs,
            receivedAtMs = nowMs,
            items = mergedItems
        )
    }

    /**
     * Compact Wear Engine P2P payload (< 1 KB UTF-8) designed for Stage 2 (`de.rapsland.beyondglance.market`).
     * Short keys: t="mk", v=1, fa=fetchedAtSec, i=[{id,p,lb,k,c,bp,ts,st}]
     */
    fun buildWatchP2pPayloadJson(snapshot: MarketOverviewSnapshot): JsonObject = buildJsonObject {
        put("t", "mk")
        put("v", SCHEMA_VERSION)
        put("fa", snapshot.fetchedAtMs / 1000L)
        put(
            "i",
            buildJsonArray {
                snapshot.items.forEach { item ->
                    add(
                        buildJsonObject {
                            put("id", shortId(item.id))
                            put("p", item.page)
                            put("lb", item.label.take(16))
                            put("k", item.kind.take(1)) // I=INDEX, E=ETF, S=STOCK
                            put("c", item.currency)
                            if (item.changeBp != null) put("bp", item.changeBp)
                            if (item.asOfMs != null && item.asOfMs > 0L) put("ts", item.asOfMs / 1000L)
                            put("st", shortStatus(item.status))
                        }
                    )
                }
            }
        )
    }

    private fun shortId(id: String): String = when (id) {
        "nasdaq" -> "nq"
        "dow" -> "dj"
        "sp500" -> "sp"
        "dax" -> "dx"
        "msci_world" -> "mw"
        "msci_semi" -> "ms"
        else -> id.take(8)
    }

    private fun shortStatus(status: String): String = when (status) {
        "LIVE" -> "L"
        "DELAYED" -> "D"
        "CLOSED" -> "C"
        "PRELIMINARY" -> "P"
        "STALE" -> "S"
        "NO_SOURCE" -> "N"
        else -> "E"
    }

    private fun defaultPageForId(id: String): Int = when (id) {
        "msci_world" -> 2
        "msci_semi" -> 3
        else -> 1
    }

    private fun defaultLabelForId(id: String): String = when (id) {
        "nasdaq" -> "Nasdaq"
        "dow" -> "Dow"
        "sp500" -> "S&P 500"
        "dax" -> "DAX"
        "msci_world" -> "MSCI World"
        "msci_semi" -> "MSCI Semi"
        else -> id.uppercase(Locale.ROOT)
    }

    /** Formats basis points: "+0,8 %", "−0,3 %", neutral "0,0 %" (no minus for rounded zero), "–" if null. */
    fun formatChangeBp(changeBp: Int?): String {
        if (changeBp == null) return "–"
        val tenths = (changeBp / 10.0).roundToInt()
        if (tenths == 0) return "0,0 %"
        val sign = if (tenths > 0) "+" else "−"
        val absTenths = abs(tenths)
        return String.format(Locale.GERMANY, "%s%d,%d %%", sign, absTenths / 10, absTenths % 10)
    }

    fun roundedSign(changeBp: Int?): Int {
        if (changeBp == null) return 0
        val tenths = (changeBp / 10.0).roundToInt()
        return when {
            tenths > 0 -> 1
            tenths < 0 -> -1
            else -> 0
        }
    }

    fun formatRowFreshness(asOfMs: Long?, referenceDayBerlin: LocalDate = LocalDate.now(BERLIN_ZONE)): String {
        if (asOfMs == null || asOfMs <= 0L) return "–"
        val zdt = Instant.ofEpochMilli(asOfMs).atZone(BERLIN_ZONE)
        val day = zdt.toLocalDate()
        return when {
            day == referenceDayBerlin -> zdt.format(DateTimeFormatter.ofPattern("HH:mm"))
            day == referenceDayBerlin.minusDays(1) -> "Vortag"
            else -> zdt.format(DateTimeFormatter.ofPattern("dd.MM."))
        }
    }

    fun formatFullStand(asOfMs: Long?): String {
        if (asOfMs == null || asOfMs <= 0L) return "Stand –"
        val zdt = Instant.ofEpochMilli(asOfMs).atZone(BERLIN_ZONE)
        return "Stand ${zdt.format(DateTimeFormatter.ofPattern("dd.MM. HH:mm"))}"
    }
}
