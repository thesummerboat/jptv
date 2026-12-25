package se.jptv.web

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Samma JSON som JPTV Web skickar för Upptäck och Önskemål. */
class WishesTest {
    private val card = """{"tmdb":601,"type":"movie","title":"Ny film","year":2026,"date":"2026-03-01",
        "poster":"/tmdb/img/w342/p601.jpg","backdrop":"/tmdb/img/w780/b601.jpg","overview":"Om Ny film.",
        "rating":7.8,"votes":1200,"popularity":90.0,"hdKey":null,"libraryKey":null,"request":null}"""

    @Test
    fun kortUtan4K() {
        val c = DiscoverCard.parse(JSONObject(card))!!
        assertEquals(601, c.tmdb)
        assertFalse(c.isShow)
        assertFalse(c.uhdEnabled)
        assertNull(c.hdKey)
        assertEquals("2026 · Film", c.subtitle)
        assertEquals(7.8, c.rating!!, 0.001)
    }

    @Test
    fun kortSomFinnsOchÄrÖnskadI4K() {
        val o = JSONObject(card).put("libraryKey", "500").put("hdKey", "500").put("uhdKey", JSONObject.NULL)
            .put("requestUhd", JSONObject("""{"id":"x","status":"pending"}"""))
        val c = DiscoverCard.parse(o)!!
        assertTrue(c.uhdEnabled)
        assertEquals("500", c.hdKey)
        assertEquals("Finns i Plex", c.subtitle)
        assertEquals("pending", c.uhdStatus)
        val serie = DiscoverCard.parse(JSONObject(card).put("type", "show").put("request", JSONObject("""{"id":"y","status":"approved"}""")))!!
        assertTrue(serie.isShow)
        assertEquals("Godkänd · på väg", serie.subtitle)
    }

    @Test
    fun hemmetVisarBaraTitelrader() {
        val home = DiscoverHome.parse(JSONObject("""{"rows":[
            {"id":"trending","title":"Trendar just nu","kind":"titles","items":[$card]},
            {"id":"movie-genres","title":"Filmgenrer","kind":"genres","items":[{"id":28,"name":"Action"}]},
            {"id":"upcoming-movies","title":"Kommande filmer","kind":"titles","items":[]}],
            "recent":[],"requests":[{"id":"a1","title":"Önskad","type":"show","status":"pending","by":"TV · SHIELD","at":1}]}"""))
        assertEquals(listOf("Trendar just nu"), home.rows.map { it.title })
        assertEquals("Önskad", home.requests.single().title)
    }

    @Test
    fun titelsidaOchÖnskemål() {
        val t = DiscoverTitle.parse(JSONObject("""{"tmdb":601,"type":"movie","title":"Ny film","originalTitle":"Ny film","year":2026,
            "overview":"Hela beskrivningen.","tagline":"Allt förändras.","genres":["Action","Drama","Komedi","Skräck"],"runtime":128,
            "certification":"15","rating":7.8,"votes":1200,"poster":"/tmdb/img/w500/p601.jpg","posterFull":"https://image.tmdb.org/t/p/w500/p601.jpg",
            "backdropFull":"https://image.tmdb.org/t/p/w1280/b601.jpg","trailer":{"youtube":"trailerSVxx","name":"Trailer"},
            "makers":["Anna Lund"],"networks":[],"ids":{"tmdb":601,"imdb":"tt601"},"hdKey":null,"libraryKey":null,"request":null,
            "uhdKey":null,"requestUhd":null,"recommendations":[$card],"similar":[]}"""))!!
        assertNull(t.originalTitle)
        assertEquals("trailerSVxx", t.trailer)
        assertEquals("2026 · Från 15 år · 2 h 8 min · Action, Drama, Komedi", t.facts)
        assertEquals("Hela beskrivningen.", t.card.overview)
        assertEquals(1, t.recommendations.size)
        val w = t.toWish()
        assertEquals(601, w.tmdb)
        assertTrue(w.canWish)
        assertTrue(w.canWishUhd)
        val json = w.toJson("TV", uhd = true)
        assertEquals(601, json.getInt("tmdb"))
        assertEquals("https://image.tmdb.org/t/p/w500/p601.jpg", json.getString("thumb"))
        assertTrue(json.getBoolean("uhd"))
        val serie = DiscoverTitle.parse(JSONObject("""{"tmdb":950,"type":"show","title":"Fjällstationen","seasons":2,"genres":[]}"""))!!
        assertEquals("2 säsonger", serie.facts)
    }

    @Test
    fun betygOchRecensioner() {
        val o = Opinions.parse(JSONObject("""{"reviews":[{"author":"Kritikern","rating":9.0,"date":"2026-03-05","text":"Mästerverk."},
            {"author":"tom","rating":null,"date":null,"text":null}],"reviewCount":23,"reviewsError":null,
            "scores":{"tmdb":7.8,"tmdbVotes":1200,"imdb":8.2,"imdbVotes":1234567,"rt":88,"metacritic":71,"imdbUrl":"x"},"scoresError":null,"omdb":true}"""))
        assertEquals(8.2, o.imdb!!, 0.001)
        assertEquals(88, o.rt)
        assertEquals(71, o.metacritic)
        assertEquals(1, o.reviews.size)
        assertEquals(23, o.reviewCount)
        val utan = Opinions.parse(JSONObject("""{"reviews":[],"reviewCount":0,"scores":{"tmdb":7.8,"tmdbVotes":1200},"scoresError":"OMDb: dagens gräns"}"""))
        assertNull(utan.rt)
        assertNull(utan.imdb)
        assertEquals("OMDb: dagens gräns", utan.scoresError)
        assertEquals("1,2 mn", Opinions.compact(1_234_567))
        assertEquals("1 mn", Opinions.compact(1_000_000))
        assertEquals("45 tn", Opinions.compact(45_100))
        assertEquals("4,1 tn", Opinions.compact(4_100))
        assertEquals("950", Opinions.compact(950))
    }

    @Test
    fun önskemålOchAnmälningar() {
        val page = RequestsPage.parse(JSONObject("""{"items":[
            {"id":"a","guid":"tmdb://movie/601","type":"movie","title":"Ny film","year":2026,"status":"pending","by":"TV","also":["Mobil"],"at":1000,"uhd":false},
            {"id":"b","kind":"report","type":"show","title":"Serien · S01E02","status":"approved","by":"Jonas","at":2000,"reason":"Fel språk",
             "episode":{"season":1,"number":2,"title":"Avsnitt två"},"thumb":"/library/metadata/2/thumb"},
            {"id":"c","type":"movie","title":"4K-filmen","status":"approved","uhd":true,"by":"TV","at":3000},
            {"id":"d","type":"movie","title":"Klar","status":"available","libraryKey":"555","by":"TV","at":4000}],
            "pending":1,"radarr":true,"sonarr":true,"radarr4k":false}"""))
        val (a, b, c, d) = page.items
        assertEquals(listOf("TV", "Mobil"), a.by)
        assertEquals("pending", a.group)
        assertTrue(b.isReport)
        assertEquals("report", b.group)
        assertEquals("Avsnitt två", b.episodeTitle)
        assertTrue(page.tracked(b))
        assertFalse(page.tracked(c)) // ingen Radarr 4K
        assertEquals("555", d.libraryKey)
        assertEquals(1, page.pending)
    }

    @Test
    fun radarrStatus() {
        val m = ArrStatus.map(JSONObject("""{"items":{"b":{"state":"downloading","text":"Laddar ner 45 %","progress":0.45,"eta":75,
            "messages":[],"hint":null,"searchedAt":null,"release":null,"actions":[],"link":null},
            "c":{"state":"missing","text":"Inget nytt släpp hittat än","progress":null,"eta":null,"messages":["Inga träffar"],"actions":["search"]}}}"""))
        assertEquals(0.45, m["b"]!!.progress!!, 0.001)
        assertEquals("ca 2 min kvar", m["b"]!!.etaText)
        assertEquals(listOf("search"), m["c"]!!.actions)
        assertNull(m["c"]!!.etaText)
        assertEquals("ca 1 h 30 min kvar", ArrStatus.etaText(5400))
    }

    @Test
    fun bilderOchTid() {
        assertEquals("/tmdb/img/w342/p1.jpg", tmdbImagePath("https://image.tmdb.org/t/p/w500/p1.jpg"))
        assertEquals("/tmdb/img/w342/p1.jpg", tmdbImagePath("/tmdb/img/w342/p1.jpg"))
        assertNull(tmdbImagePath("/library/metadata/2/thumb"))
        assertNull(tmdbImagePath("https://metadata-static.plex.tv/x.jpg"))
        val now = 10L * 86_400_000
        assertEquals("nyss", agoText(now - 5_000, now))
        assertEquals("för 5 min sedan", agoText(now - 5 * 60_000, now))
        assertEquals("igår", agoText(now - 30 * 3_600_000L, now))
        assertEquals("för 3 dagar sedan", agoText(now - 3 * 86_400_000L, now))
    }
}
