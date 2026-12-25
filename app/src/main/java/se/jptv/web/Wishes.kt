package se.jptv.web

import org.json.JSONArray
import org.json.JSONObject

/*
 * Önskemål och Upptäck på TV:n: samma data som sidorna Önskemål och Upptäck i JPTV Web.
 * Bilderna kommer via JPTV Web (/tmdb/img/…), så att TV:n aldrig pratar med TMDB själv.
 */

private fun JSONObject.str(name: String): String? =
    if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotBlank() && it != "null" }

private fun JSONObject.intOrNull(name: String): Int? =
    if (!has(name) || isNull(name)) null else optInt(name, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }

private fun JSONObject.doubleOrNull(name: String): Double? =
    if (!has(name) || isNull(name)) null else optDouble(name).takeIf { !it.isNaN() }

private fun JSONObject.longOrNull(name: String): Long? =
    if (!has(name) || isNull(name)) null else optLong(name, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() && s != "null" } }

/** "pending" → "Väntar på OK" osv. (samma ord som webben). */
fun wishStatusLabel(status: String?): String? = when (status) {
    "pending" -> "Önskad · väntar på OK"
    "approved" -> "Godkänd · på väg"
    "available" -> "Finns nu i Plex"
    "declined" -> "Fick nej"
    else -> null
}

// ---------------------------------------------------------------- Upptäck (TMDB)

/** En film eller serie ur TMDB (Upptäck, sök, rekommendationer), med om den finns i Plex eller är önskad. */
data class DiscoverCard(
    val tmdb: Int,
    val type: String,
    val title: String,
    val year: Int?,
    val poster: String?,
    val backdrop: String?,
    val overview: String?,
    val rating: Double?,
    val libraryKey: String?,
    /** Finns utanför 4K-biblioteket (utan Radarr 4K: samma som libraryKey). */
    val hdKey: String?,
    /** Önskemålets status, om titeln är önskad. */
    val status: String?,
    /** JPTV Web har Radarr 4K och titeln är en film. */
    val uhdEnabled: Boolean,
    val uhdKey: String?,
    val uhdStatus: String?,
) {
    val isShow: Boolean get() = type == "show"

    /** Undertext på kortet: finns, önskad, annars år och typ. */
    val subtitle: String
        get() = when {
            hdKey != null -> "Finns i Plex"
            status != null && status != "declined" -> wishStatusLabel(status) ?: status
            uhdStatus != null && uhdStatus != "declined" -> "4K: " + (wishStatusLabel(uhdStatus) ?: uhdStatus)
            else -> listOfNotNull(year?.toString(), if (isShow) "Serie" else "Film").joinToString(" · ")
        }

    companion object {
        fun parse(o: JSONObject): DiscoverCard? {
            val tmdb = o.intOrNull("tmdb") ?: return null
            val library = o.str("libraryKey")
            val uhd = o.has("uhdKey")
            return DiscoverCard(
                tmdb = tmdb,
                type = if (o.optString("type") == "show") "show" else "movie",
                title = o.optString("title"),
                year = o.intOrNull("year"),
                poster = o.str("poster"),
                backdrop = o.str("backdrop"),
                overview = o.str("overview"),
                rating = o.doubleOrNull("rating")?.takeIf { it > 0 },
                libraryKey = library,
                hdKey = if (o.has("hdKey")) o.str("hdKey") else library,
                status = o.optJSONObject("request")?.str("status"),
                uhdEnabled = uhd,
                uhdKey = o.str("uhdKey"),
                uhdStatus = o.optJSONObject("requestUhd")?.str("status"),
            )
        }

        fun list(arr: JSONArray?): List<DiscoverCard> = arr.objects().mapNotNull { parse(it) }
    }
}

/** En rad på Upptäck: "Trendar just nu", "Populära filmer" … */
data class DiscoverRow(val id: String, val title: String, val items: List<DiscoverCard>)

/** Upptäck: raderna med titlar och de senaste önskemålen. */
data class DiscoverHome(val rows: List<DiscoverRow>, val requests: List<WishRequest>) {
    companion object {
        fun parse(o: JSONObject): DiscoverHome = DiscoverHome(
            rows = o.optJSONArray("rows").objects()
                .filter { it.optString("kind") == "titles" }
                .map { DiscoverRow(it.optString("id"), it.optString("title"), DiscoverCard.list(it.optJSONArray("items"))) }
                .filter { it.items.isNotEmpty() },
            requests = o.optJSONArray("requests").objects().mapNotNull { WishRequest.parse(it) },
        )
    }
}

/** Titelsidan i Upptäck. */
data class DiscoverTitle(
    val card: DiscoverCard,
    val originalTitle: String?,
    val tagline: String?,
    val genres: List<String>,
    val runtime: Int?,
    val seasons: Int?,
    val certification: String?,
    val makers: List<String>,
    val networks: List<String>,
    val status: String?,
    /** YouTube-id för trailern (spelas via JPTV Web). */
    val trailer: String?,
    /** Fulla bildadresser som sparas i önskemålet (som webben gör). */
    val posterFull: String?,
    val backdropFull: String?,
    val recommendations: List<DiscoverCard>,
    val similar: List<DiscoverCard>,
) {
    /** "15 år · 2 h 8 min · Action, Sci-Fi" */
    val facts: String
        get() = listOfNotNull(
            card.year?.toString(),
            certification?.let { if (it.all(Char::isDigit)) "Från $it år" else it },
            if (card.isShow) seasons?.let { if (it == 1) "1 säsong" else "$it säsonger" } else runtime?.takeIf { it > 0 }?.let { runtimeText(it) },
            genres.take(3).joinToString(", ").ifBlank { null },
        ).joinToString(" · ")

    /** Önskemålet som skickas till JPTV Web (samma fält som webbens Önska-knapp). */
    fun toWish(): WishItem = WishItem(
        guid = "tmdb://${if (card.isShow) "show" else "movie"}/${card.tmdb}",
        key = card.tmdb.toString(),
        type = card.type,
        title = card.title,
        year = card.year,
        summary = card.overview,
        thumb = posterFull,
        art = backdropFull,
        libraryKey = card.libraryKey,
        status = card.status,
        uhdEnabled = card.uhdEnabled,
        hdKey = card.hdKey,
        uhdKey = card.uhdKey,
        uhdStatus = card.uhdStatus,
        tmdb = card.tmdb,
    )

    companion object {
        fun runtimeText(minutes: Int): String = if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"

        fun parse(o: JSONObject): DiscoverTitle? {
            val card = DiscoverCard.parse(o)?.let { c ->
                // Titelsidan har större bilder och hela beskrivningen.
                c.copy(overview = o.str("overview") ?: c.overview)
            } ?: return null
            return DiscoverTitle(
                card = card,
                originalTitle = o.str("originalTitle")?.takeIf { it != card.title },
                tagline = o.str("tagline"),
                genres = o.optJSONArray("genres").strings(),
                runtime = o.intOrNull("runtime"),
                seasons = o.intOrNull("seasons"),
                certification = o.str("certification"),
                makers = o.optJSONArray("makers").strings(),
                networks = o.optJSONArray("networks").strings(),
                status = o.str("status"),
                trailer = o.optJSONObject("trailer")?.str("youtube"),
                posterFull = o.str("posterFull"),
                backdropFull = o.str("backdropFull"),
                recommendations = DiscoverCard.list(o.optJSONArray("recommendations")),
                similar = DiscoverCard.list(o.optJSONArray("similar")),
            )
        }
    }
}

data class Review(val author: String, val rating: Double?, val date: String?, val text: String)

/** Betyg och recensioner för en titel (IMDb, Rotten Tomatoes, Metacritic, TMDB). */
data class Opinions(
    val imdb: Double?,
    val imdbVotes: Int?,
    val rt: Int?,
    val metacritic: Int?,
    val tmdb: Double?,
    val tmdbVotes: Int?,
    val scoresError: String?,
    val reviews: List<Review>,
    val reviewCount: Int,
    val reviewsError: String?,
) {
    companion object {
        fun parse(o: JSONObject): Opinions {
            val s = o.optJSONObject("scores") ?: JSONObject()
            return Opinions(
                imdb = s.doubleOrNull("imdb")?.takeIf { it > 0 },
                imdbVotes = s.intOrNull("imdbVotes"),
                rt = s.intOrNull("rt"),
                metacritic = s.intOrNull("metacritic"),
                tmdb = s.doubleOrNull("tmdb")?.takeIf { it > 0 },
                tmdbVotes = s.intOrNull("tmdbVotes"),
                scoresError = o.str("scoresError"),
                reviews = o.optJSONArray("reviews").objects().mapNotNull { r ->
                    val text = r.str("text") ?: return@mapNotNull null
                    Review(r.str("author") ?: "Någon", r.doubleOrNull("rating"), r.str("date"), text)
                },
                reviewCount = o.optInt("reviewCount", 0),
                reviewsError = o.str("reviewsError"),
            )
        }

        /** 1 234 567 → "1,2 mn", 45 100 → "45 tn" (som webben). */
        fun compact(n: Int): String = when {
            n >= 1_000_000 -> String.format(java.util.Locale("sv", "SE"), "%.1f mn", n / 1_000_000.0).replace(",0 ", " ")
            n >= 10_000 -> "${n / 1000} tn"
            n >= 1_000 -> String.format(java.util.Locale("sv", "SE"), "%.1f tn", n / 1000.0).replace(",0 ", " ")
            else -> n.toString()
        }
    }
}

// ---------------------------------------------------------------- Önskemål

/** Ett önskemål eller en anmälan, som i listan Önskemål i JPTV Web. */
data class WishRequest(
    val id: String,
    /** "report" för anmälda filer som laddas ner igen. */
    val isReport: Boolean,
    val type: String,
    val title: String,
    val year: Int?,
    val thumb: String?,
    val uhd: Boolean,
    val status: String,
    val by: List<String>,
    val at: Long,
    val note: String?,
    val error: String?,
    val reason: String?,
    val episodeTitle: String?,
    val libraryKey: String?,
) {
    val isShow: Boolean get() = type == "show"

    /** Vilken grupp på sidan: väntar, anmälda, godkända, finns nu, nej (webbens ordning). */
    val group: String
        get() = if (isReport && status == "approved") "report" else status

    companion object {
        fun parse(o: JSONObject): WishRequest? {
            val id = o.str("id") ?: return null
            val by = listOfNotNull(o.str("by")) + o.optJSONArray("also").strings()
            return WishRequest(
                id = id,
                isReport = o.optString("kind") == "report",
                type = if (o.optString("type") == "show") "show" else "movie",
                title = o.optString("title"),
                year = o.intOrNull("year"),
                thumb = o.str("thumb"),
                uhd = o.optBoolean("uhd", false),
                status = o.str("status") ?: "pending",
                by = by.distinct(),
                at = o.longOrNull("at") ?: 0L,
                note = o.str("note"),
                error = o.str("error"),
                reason = o.str("reason"),
                episodeTitle = o.optJSONObject("episode")?.str("title"),
                libraryKey = o.str("libraryKey"),
            )
        }

        val GROUPS = listOf(
            "pending" to "Väntar på OK",
            "report" to "Anmälda – laddas ner igen",
            "approved" to "Godkända",
            "available" to "Finns nu",
            "declined" to "Nej",
        )
    }
}

/** Sidan Önskemål: alla önskemål och om Radarr/Sonarr är inlagda. */
data class RequestsPage(
    val items: List<WishRequest>,
    val pending: Int,
    val radarr: Boolean,
    val sonarr: Boolean,
    val radarr4k: Boolean,
) {
    /** Har önskemålet en Radarr/Sonarr som kan säga hur det går? */
    fun tracked(w: WishRequest): Boolean = w.status == "approved" && when {
        w.isShow -> sonarr
        w.uhd -> radarr4k
        else -> radarr
    }

    companion object {
        fun parse(o: JSONObject): RequestsPage = RequestsPage(
            items = o.optJSONArray("items").objects().mapNotNull { WishRequest.parse(it) },
            pending = o.optInt("pending", 0),
            radarr = o.optBoolean("radarr", false),
            sonarr = o.optBoolean("sonarr", false),
            radarr4k = o.optBoolean("radarr4k", false),
        )
    }
}

/** Radarrs/Sonarrs status för ett godkänt önskemål: söker, laddar ner 45 %, fastnat … */
data class ArrStatus(
    val state: String,
    val text: String,
    /** 0–1 under nedladdning. */
    val progress: Double?,
    /** Sekunder kvar av nedladdningen. */
    val eta: Long?,
    val messages: List<String>,
    val hint: String?,
    /** "search", "retry", "scan", "resend". */
    val actions: List<String>,
) {
    val etaText: String? get() = eta?.let { ArrStatus.etaText(it) }

    companion object {
        fun parse(o: JSONObject): ArrStatus = ArrStatus(
            state = o.optString("state"),
            text = o.optString("text"),
            progress = o.doubleOrNull("progress"),
            eta = o.longOrNull("eta"),
            messages = o.optJSONArray("messages").strings(),
            hint = o.str("hint"),
            actions = o.optJSONArray("actions").strings(),
        )

        fun map(o: JSONObject): Map<String, ArrStatus> {
            val items = o.optJSONObject("items") ?: return emptyMap()
            return items.keys().asSequence().mapNotNull { k -> items.optJSONObject(k)?.let { k to parse(it) } }.toMap()
        }

        /** 75 → "ca 1 min kvar", 5400 → "ca 1 h 30 min kvar". */
        fun etaText(seconds: Long): String {
            val min = ((seconds + 59) / 60).coerceAtLeast(1)
            return if (min >= 60) "ca ${min / 60} h ${min % 60} min kvar" else "ca $min min kvar"
        }
    }
}

/** "nyss", "för 5 min sedan", "för 3 dagar sedan". */
fun agoText(atMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val s = ((nowMs - atMs) / 1000).coerceAtLeast(0)
    return when {
        atMs <= 0 -> ""
        s < 60 -> "nyss"
        s < 3600 -> "för ${s / 60} min sedan"
        s < 86_400 -> "för ${s / 3600} h sedan"
        s < 2 * 86_400 -> "igår"
        else -> "för ${s / 86_400} dagar sedan"
    }
}

/** TMDB:s bildadress (full eller via JPTV Web) som sökväg på JPTV Web, eller null om det inte är TMDB. */
fun tmdbImagePath(url: String?, size: String = "w342"): String? {
    val u = url?.takeIf { it.isNotBlank() } ?: return null
    if (u.startsWith("/tmdb/img/")) return u
    val m = Regex("""image\.tmdb\.org/t/p/[^/]+(/[A-Za-z0-9_-]+\.(?:jpg|jpeg|png|svg))$""").find(u) ?: return null
    return "/tmdb/img/$size${m.groupValues[1]}"
}
