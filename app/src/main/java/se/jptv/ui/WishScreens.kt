@file:OptIn(ExperimentalTvMaterial3Api::class)

package se.jptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import se.jptv.AppViewModel
import se.jptv.Screen
import se.jptv.plex.PlexItem
import se.jptv.web.ArrStatus
import se.jptv.web.DiscoverCard
import se.jptv.web.DiscoverHome
import se.jptv.web.DiscoverTitle
import se.jptv.web.Opinions
import se.jptv.web.REPORT_REASONS
import se.jptv.web.RequestsPage
import se.jptv.web.Review
import se.jptv.web.WishItem
import se.jptv.web.WishRequest
import se.jptv.web.agoText
import se.jptv.web.wishStatusLabel
import java.util.Locale

/*
 * Önska på TV:n: sök och Upptäck (TMDB via JPTV Web), titelsidor med betyg och recensioner,
 * Önskemål med status från Radarr och Sonarr, och Anmäl problem på film- och avsnittssidan.
 */

private val Swedish = Locale("sv", "SE")

private fun one(v: Double): String = String.format(Swedish, "%.1f", v)

/** Affisch för ett önskemål: Plex-bild för anmälningar, TMDB-bild via JPTV Web för resten. */
private fun wishImage(vm: AppViewModel, thumb: String?): String? = when {
    thumb.isNullOrBlank() -> null
    thumb.startsWith("/library/") -> vm.plex.imageUrl(thumb, 120, 180)
    else -> vm.web.image(thumb)
}

private fun requestLabel(w: WishRequest): String = when {
    w.isReport && w.status == "approved" -> "Anmäld · laddas ner igen"
    w.isReport && w.status == "available" -> "Nedladdad igen"
    else -> wishStatusLabel(w.status) ?: w.status
}

/** Öppnar titeln i Plex (filmsidan, eller seriens avsnitt). */
private fun openInPlex(vm: AppViewModel, scope: CoroutineScope, key: String, onError: (String) -> Unit) {
    scope.launch {
        val item = runCatching { vm.plex.metadata(key) }.getOrNull()
        if (item != null) vm.select(item) else onError("Hittades inte i Plex")
    }
}

/** Försöker ge fokus några bildrutor i rad; false om elementet aldrig dök upp. */
private suspend fun FocusRequester.tryFocus(attempts: Int = 8): Boolean {
    repeat(attempts) {
        androidx.compose.runtime.withFrameNanos { }
        if (runCatching { requestFocus() }.isSuccess) return true
    }
    return false
}

// ---------------------------------------------------------------- Önska (sök och Upptäck)

@Composable
fun WishScreen(vm: AppViewModel) {
    var query by rememberSaveable { mutableStateOf(vm.focusKeys["wish_query"] ?: "") }
    var home by remember { mutableStateOf<DiscoverHome?>(vm.wishHome) }
    var homeError by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<DiscoverCard>>(emptyList()) }
    var plexResults by remember { mutableStateOf<List<WishItem>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var wishing by remember { mutableStateOf<WishItem?>(null) }
    var fieldFocused by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val restoreFocus = remember { FocusRequester() }
    val savedFocus = remember { vm.focusKeys["wish_focus"] }

    LaunchedEffect(vm.returnCount) {
        vm.withWeb { it.discoverHome() }
            .onSuccess {
                home = it
                vm.wishHome = it
                homeError = null
            }
            .onFailure { homeError = it.message ?: "Upptäck gick inte att hämta" }
    }

    // Vänta en halv sekund efter sista tecknet innan vi söker.
    LaunchedEffect(query) {
        vm.focusKeys["wish_query"] = query
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList()
            plexResults = emptyList()
            searchError = null
            return@LaunchedEffect
        }
        delay(500)
        searching = true
        vm.withWeb { it.discoverSearch(q) }
            .onSuccess {
                results = it
                plexResults = emptyList()
                searchError = null
            }
            .onFailure { e ->
                // Utan TMDB-nyckel i JPTV Web: sök i Plex katalog i stället (som vanliga Sök).
                results = emptyList()
                plexResults = vm.searchWishes(q)
                searchError = if (plexResults.isEmpty()) e.message else null
            }
        searching = false
    }

    val showingSearch = query.trim().length >= 2

    fun openTitle(rowKey: String, c: DiscoverCard) {
        vm.focusKeys["wish_focus"] = "$rowKey/${c.type}_${c.tmdb}"
        vm.open(Screen.WishTitle(c.type, c.tmdb, c.title))
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 48.dp, top = 28.dp, end = 48.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScreenTitle("Önska", "sök och upptäck filmer och serier")
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = { vm.open(Screen.Requests) }) {
                    Text(if (vm.wishPending > 0) "Önskemål · ${vm.wishPending} väntar" else "Önskemål")
                }
            }
            Spacer(Modifier.height(14.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(color = JptvColors.Text, fontSize = 24.sp),
                cursorBrush = SolidColor(JptvColors.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { }),
                modifier = Modifier
                    .width(800.dp)
                    .focusRequester(fieldFocus)
                    .onFocusChanged { fieldFocused = it.isFocused }
                    .border(2.dp, if (fieldFocused) JptvColors.Accent else JptvColors.SurfaceHigh, MaterialTheme.shapes.small)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                decorationBox = { inner ->
                    Box {
                        if (query.isEmpty()) Text("Sök film eller serie att önska…", color = JptvColors.TextDim, fontSize = 24.sp)
                        inner()
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            val info = when {
                showingSearch && searching -> "Söker…"
                showingSearch && searchError != null -> searchError
                showingSearch && results.isEmpty() && plexResults.isEmpty() -> "Inga träffar."
                !showingSearch && home == null && homeError == null -> "Hämtar Upptäck…"
                !showingSearch && homeError != null -> "Upptäck: $homeError"
                else -> null
            }
            Text(info ?: "", color = JptvColors.TextDim)
            Spacer(Modifier.height(8.dp))

            LazyColumn(
                state = vm.rememberListState("wish_list"),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                contentPadding = PaddingValues(bottom = 48.dp),
            ) {
                if (showingSearch) {
                    if (results.isNotEmpty()) {
                        item(key = "results") { DiscoverCardRow(vm, "Träffar", "wish_results", results, savedFocus, restoreFocus) { k, c -> openTitle(k, c) } }
                    }
                    if (plexResults.isNotEmpty()) {
                        item(key = "plex") {
                            Column {
                                Text("Träffar i Plex katalog", style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                                    itemsIndexed(plexResults, key = { i, w -> "${i}_${w.guid}" }) { _, w ->
                                        PosterCard(
                                            title = w.title,
                                            subtitle = w.statusText ?: listOfNotNull(w.year?.toString(), if (w.isShow) "Serie" else "Film").joinToString(" · "),
                                            imageUrl = w.thumb,
                                            progress = 0f,
                                            watched = w.libraryKey != null,
                                            onClick = { wishing = w },
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val h = home
                    if (h != null && h.requests.isNotEmpty()) {
                        item(key = "mine") {
                            Column {
                                Text("Dina önskemål", style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                                    itemsIndexed(h.requests, key = { _, w -> w.id }) { _, w ->
                                        PosterCard(
                                            title = w.title,
                                            subtitle = requestLabel(w),
                                            imageUrl = wishImage(vm, w.thumb),
                                            progress = 0f,
                                            watched = w.status == "available",
                                            onClick = { vm.open(Screen.Requests) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    h?.rows?.forEach { row ->
                        item(key = "row_${row.id}") { DiscoverCardRow(vm, row.title, "wish_row_${row.id}", row.items, savedFocus, restoreFocus) { k, c -> openTitle(k, c) } }
                    }
                }
            }
        }
        wishing?.let { w ->
            WishPopup(
                vm = vm,
                item = w,
                onClose = { wishing = null },
                onUpdated = { updated -> plexResults = plexResults.map { if (it.guid == updated.guid) updated else it } },
            )
        }
    }

    // Tillbaka från en titel: fokus på kortet man kom från. Annars sökfältet.
    LaunchedEffect(Unit) {
        val restored = savedFocus != null && home != null && restoreFocus.tryFocus()
        if (!restored) fieldFocus.requestWhenReady()
    }
}

/** En rad med titlar på Önska. Kortet man senast öppnade (savedFocus) får fokus när man kommer tillbaka. */
@Composable
private fun DiscoverCardRow(
    vm: AppViewModel,
    title: String,
    rowKey: String,
    items: List<DiscoverCard>,
    savedFocus: String?,
    restoreFocus: FocusRequester,
    onOpen: (String, DiscoverCard) -> Unit,
) {
    Column {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        LazyRow(
            state = vm.rememberListState(rowKey),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            contentPadding = PaddingValues(vertical = 6.dp),
        ) {
            itemsIndexed(items, key = { i, c -> "${i}_${c.type}_${c.tmdb}" }) { _, c ->
                val key = "$rowKey/${c.type}_${c.tmdb}"
                PosterCard(
                    title = c.title,
                    subtitle = c.subtitle,
                    imageUrl = vm.web.image(c.poster),
                    progress = 0f,
                    watched = c.hdKey != null,
                    onClick = { onOpen(rowKey, c) },
                    modifier = if (key == savedFocus) Modifier.focusRequester(restoreFocus) else Modifier,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Titelsidan

@Composable
fun WishTitleScreen(vm: AppViewModel, type: String, tmdb: Int, initialTitle: String) {
    var title by remember(type, tmdb) { mutableStateOf<DiscoverTitle?>(null) }
    var error by remember(type, tmdb) { mutableStateOf<String?>(null) }
    var opinions by remember(type, tmdb) { mutableStateOf<Opinions?>(null) }
    var opinionsError by remember(type, tmdb) { mutableStateOf<String?>(null) }
    var message by remember(type, tmdb) { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf<Review?>(null) }
    var readingIndex by remember { mutableIntStateOf(-1) }
    val primaryFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val reviewFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(type, tmdb, reload, vm.returnCount) {
        vm.withWeb { it.discoverTitle(type, tmdb) }
            .onSuccess {
                title = it
                error = null
            }
            .onFailure { error = it.message ?: "Titeln gick inte att hämta" }
    }
    LaunchedEffect(type, tmdb) {
        vm.withWeb { it.opinions(type, tmdb) }
            .onSuccess { opinions = it }
            .onFailure { opinionsError = it.message ?: "Betyg och recensioner gick inte att hämta" }
    }

    fun send(uhd: Boolean) {
        val t = title ?: return
        if (sending) return
        sending = true
        scope.launch {
            vm.wish(t.toWish(), uhd = uhd)
                .onSuccess { w ->
                    title = t.copy(
                        card = t.card.copy(
                            status = w.status, uhdStatus = w.uhdStatus,
                            libraryKey = w.libraryKey, hdKey = w.hdKey, uhdKey = w.uhdKey,
                        ),
                    )
                    message = (if (uhd) "Önskad i 4K!" else "Önskad!") + " Följ den under Önska → Önskemål."
                    vm.refreshWishPending()
                }
                .onFailure { message = it.message ?: "Det gick inte att önska" }
            sending = false
            // Knappen byttes mot statusen: fokus tillbaka till raden.
            primaryFocus.requestWhenReady()
        }
    }

    val t = title
    Box(Modifier.fillMaxSize()) {
        Backdrop(url = vm.web.image(t?.card?.backdrop, "w1280"), fadeFrom = 0.35f)
        when {
            t == null && error != null -> MessageBox(
                message = error ?: "",
                buttonText = "Försök igen",
                onButton = { reload++ },
                buttonModifier = Modifier.focusRequester(retryFocus),
            )
            t == null -> MessageBox("Hämtar ${initialTitle.ifBlank { "titeln" }}…")
            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(28.dp),
                contentPadding = PaddingValues(start = 64.dp, end = 64.dp, bottom = 48.dp),
            ) {
                item(key = "hero") {
                    Box(Modifier.fillParentMaxHeight(0.9f).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
                        TitleHero(
                            vm = vm,
                            t = t,
                            opinions = opinions,
                            message = message,
                            sending = sending,
                            primaryFocus = primaryFocus,
                            onWish = { uhd -> send(uhd) },
                            onOpen = { key -> openInPlex(vm, scope, key) { message = it } },
                        )
                    }
                }
                item(key = "reviews") {
                    ReviewsRow(
                        opinions = opinions,
                        error = opinionsError,
                        focusIndex = readingIndex,
                        focus = reviewFocus,
                        onOpen = { i, r ->
                            readingIndex = i
                            reading = r
                        },
                    )
                }
                if (t.recommendations.isNotEmpty()) {
                    item(key = "recs") { TitleCardRow(vm, "Rekommendationer", t.recommendations) }
                }
                if (t.similar.isNotEmpty()) {
                    item(key = "similar") { TitleCardRow(vm, if (t.card.isShow) "Liknande serier" else "Liknande filmer", t.similar) }
                }
            }
        }
        reading?.let { r ->
            ReviewPopup(r, onClose = {
                reading = null
                scope.launch { reviewFocus.requestWhenReady() }
            })
        }
    }
    LaunchedEffect(t != null, error != null) {
        when {
            t != null -> primaryFocus.requestWhenReady()
            error != null -> retryFocus.requestWhenReady()
        }
    }
}

@Composable
private fun TitleHero(
    vm: AppViewModel,
    t: DiscoverTitle,
    opinions: Opinions?,
    message: String?,
    sending: Boolean,
    primaryFocus: FocusRequester,
    onWish: (uhd: Boolean) -> Unit,
    onOpen: (key: String) -> Unit,
) {
    val c = t.card
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        Badges(listOf(if (c.isShow) "SERIE" else "FILM"))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                c.title,
                style = MaterialTheme.typography.displaySmall.copy(shadow = TextShadow),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            c.year?.let {
                Spacer(Modifier.width(14.dp))
                Text("($it)", style = MaterialTheme.typography.headlineMedium, color = JptvColors.TextDim)
            }
        }
        t.originalTitle?.let { Text(it, color = JptvColors.TextDim, style = MaterialTheme.typography.bodyMedium) }
        if (t.facts.isNotBlank()) {
            Text(t.facts, color = JptvColors.Text.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyLarge.copy(shadow = TextShadow))
        }
        ScoreChips(opinions, c.rating)
        t.tagline?.let {
            Text(it, fontStyle = FontStyle.Italic, color = JptvColors.TextDim, style = MaterialTheme.typography.bodyLarge)
        }
        c.overview?.let {
            Text(
                it,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge.copy(shadow = TextShadow),
                modifier = Modifier.width(780.dp),
            )
        }
        val people = when {
            c.isShow && t.makers.isNotEmpty() -> "Skapad av " + t.makers.joinToString(", ")
            t.makers.isNotEmpty() -> "Regi: " + t.makers.joinToString(", ")
            else -> null
        }
        val extra = listOfNotNull(people, t.networks.takeIf { it.isNotEmpty() }?.joinToString(", ")).joinToString(" · ")
        if (extra.isNotBlank()) Text(extra, color = JptvColors.TextDim, style = MaterialTheme.typography.bodyMedium)
        message?.let { Text(it, color = JptvColors.Accent, style = MaterialTheme.typography.titleMedium) }

        Spacer(Modifier.height(4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val first = Modifier.focusRequester(primaryFocus)
            // Vanliga versionen: finns, önskad (till Önskemål) eller Önska.
            when {
                c.hdKey != null -> Button(onClick = { onOpen(c.hdKey) }, modifier = first) { Text("▶ Finns i Plex – öppna") }
                c.status != null && c.status != "declined" -> OutlinedButton(onClick = { vm.open(Screen.Requests) }, modifier = first) {
                    Text(wishStatusLabel(c.status) ?: c.status)
                }
                else -> Button(onClick = { onWish(false) }, modifier = first) {
                    Text(if (sending) "Skickar…" else if (c.isShow) "Önska serien" else "Önska filmen")
                }
            }
            // Med Radarr 4K i JPTV Web: 4K-versionen hamnar i 4K-biblioteket.
            if (c.uhdEnabled && !c.isShow) {
                when {
                    c.uhdKey != null -> OutlinedButton(onClick = { onOpen(c.uhdKey) }) { Text("▶ Finns i 4K") }
                    c.uhdStatus != null && c.uhdStatus != "declined" -> OutlinedButton(onClick = { vm.open(Screen.Requests) }) {
                        Text("4K: " + (wishStatusLabel(c.uhdStatus) ?: c.uhdStatus))
                    }
                    else -> OutlinedButton(onClick = { onWish(true) }) { Text(if (sending) "Skickar…" else "Önska i 4K") }
                }
            }
            t.trailer?.let { id -> OutlinedButton(onClick = { vm.playYouTube(id, fromStart = true) }) { Text("▶ Trailer") } }
        }
    }
}

/** IMDb, Rotten Tomatoes, Metacritic och TMDB som små märken (TMDB direkt, resten när de kommer). */
@Composable
private fun ScoreChips(o: Opinions?, tmdbRating: Double?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (o != null) {
                o.imdb?.let { ScoreChip("IMDb", one(it), o.imdbVotes?.let { v -> Opinions.compact(v) + " röster" }, Color(0xFFF5C518), Color.Black) }
                o.rt?.let {
                    if (it >= 60) ScoreChip("RT", "$it %", "kritiker", Color(0xFFFA320A), Color.White)
                    else ScoreChip("RT", "$it %", "kritiker", Color(0xFF0AC855), Color(0xFF08210F))
                }
                o.metacritic?.let {
                    val (bg, fg) = when {
                        it >= 61 -> Color(0xFF00A243) to Color.White
                        it >= 40 -> Color(0xFFFFBD3F) to Color(0xFF222222)
                        else -> Color(0xFFFF0F1F) to Color.White
                    }
                    ScoreChip("Metacritic", it.toString(), null, bg, fg)
                }
            }
            (o?.tmdb ?: tmdbRating)?.let {
                ScoreChip("TMDB", one(it), o?.tmdbVotes?.let { v -> Opinions.compact(v) + " röster" }, Color(0xFF01B4E4), Color(0xFF0D253F))
            }
        }
        o?.scoresError?.let { Text(it, color = JptvColors.TextDim, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun ScoreChip(tag: String, value: String, sub: String?, bg: Color, fg: Color) {
    Row(
        Modifier
            .background(Color.Black.copy(alpha = 0.55f), MaterialTheme.shapes.small)
            .padding(start = 5.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            tag,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier
                .background(bg, MaterialTheme.shapes.extraSmall)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        )
        Text(value, style = MaterialTheme.typography.titleMedium)
        sub?.let { Text(it, color = JptvColors.TextDim, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Rekommendationer och liknande: OK öppnar den titeln. */
@Composable
private fun TitleCardRow(vm: AppViewModel, title: String, items: List<DiscoverCard>) {
    Column {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
            itemsIndexed(items, key = { i, c -> "${i}_${c.type}_${c.tmdb}" }) { _, c ->
                PosterCard(
                    title = c.title,
                    subtitle = c.subtitle,
                    imageUrl = vm.web.image(c.poster),
                    progress = 0f,
                    watched = c.hdKey != null,
                    onClick = { vm.open(Screen.WishTitle(c.type, c.tmdb, c.title)) },
                )
            }
        }
    }
}

/** "Vad tycker folk?": recensioner från TMDB:s användare. OK läser hela. */
@Composable
private fun ReviewsRow(
    opinions: Opinions?,
    error: String?,
    focusIndex: Int,
    focus: FocusRequester,
    onOpen: (Int, Review) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Vad tycker folk?", style = MaterialTheme.typography.titleLarge)
        when {
            opinions == null && error != null -> Text(error, color = JptvColors.TextDim)
            opinions == null -> Text("Hämtar recensioner…", color = JptvColors.TextDim)
            opinions.reviewsError != null -> Text("Recensionerna gick inte att hämta: ${opinions.reviewsError}", color = JptvColors.TextDim)
            opinions.reviews.isEmpty() -> Text("Ingen har skrivit någon recension på TMDB än.", color = JptvColors.TextDim)
            else -> {
                Text(
                    "${opinions.reviewCount} recensioner på TMDB, nyaste först · de flesta på engelska",
                    color = JptvColors.TextDim,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    itemsIndexed(opinions.reviews, key = { i, r -> "${i}_${r.author}" }) { i, r ->
                        ReviewCard(
                            review = r,
                            onClick = { onOpen(i, r) },
                            modifier = if (i == focusIndex) Modifier.focusRequester(focus) else Modifier,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewHeader(r: Review) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .size(38.dp)
                .background(JptvColors.SurfaceHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(r.author.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = JptvColors.Accent)
        }
        Column(Modifier.weight(1f)) {
            Text(r.author, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            r.date?.let { Text(it, color = JptvColors.TextDim, style = MaterialTheme.typography.bodySmall) }
        }
        r.rating?.let {
            val color = when {
                it >= 7 -> Color(0xFF5FD38D)
                it >= 5 -> JptvColors.Accent
                else -> JptvColors.Error
            }
            Text(
                "★ ${String.format(Swedish, "%.0f", it)}/10",
                color = color,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .background(color.copy(alpha = 0.16f), MaterialTheme.shapes.small)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun ReviewCard(review: Review, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        scale = CardDefaults.scale(scale = 0.97f, focusedScale = 1.03f),
        modifier = modifier
            .width(460.dp)
            .height(240.dp),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(JptvColors.Surface)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ReviewHeader(review)
            Text(review.text, maxLines = 5, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Hela recensionen. Upp/ned bläddrar, OK eller Tillbaka stänger. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BoxScope.ReviewPopup(review: Review, onClose: () -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    BackHandler { onClose() }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)))
    Column(
        Modifier
            .align(Alignment.Center)
            .width(960.dp)
            .heightIn(max = 620.dp)
            .background(JptvColors.Surface, MaterialTheme.shapes.medium)
            .border(2.dp, JptvColors.Accent, MaterialTheme.shapes.medium)
            .padding(28.dp)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ReviewHeader(review)
        Box(
            Modifier
                .weight(1f, fill = false)
                .focusRequester(focus)
                .onPreviewKeyEvent { ev ->
                    when (ev.key) {
                        Key.DirectionDown -> {
                            if (ev.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(260f) }
                            true
                        }
                        Key.DirectionUp -> {
                            if (ev.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(-260f) }
                            true
                        }
                        // Stäng när OK släpps, så att kortet bakom inte får klicket.
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            if (ev.type == KeyEventType.KeyUp) onClose()
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                .verticalScroll(scroll),
        ) {
            Text(review.text, style = MaterialTheme.typography.bodyLarge)
        }
        Text("▲ ▼ bläddra · OK eller Tillbaka stänger", color = JptvColors.TextDim, style = MaterialTheme.typography.bodySmall)
    }
    LaunchedEffect(Unit) { focus.requestWhenReady() }
}

// ---------------------------------------------------------------- Önskemål

@Composable
fun RequestsScreen(vm: AppViewModel) {
    var page by remember { mutableStateOf<RequestsPage?>(null) }
    var arr by remember { mutableStateOf<Map<String, ArrStatus>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<Set<String>>(emptySet()) }
    val rowFocus = remember { HashMap<String, FocusRequester>() }
    val retryFocus = remember { FocusRequester() }
    var focusedOnce by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Listan var 20:e sekund medan sidan är öppen, och Radarrs/Sonarrs status för de godkända.
    LaunchedEffect(reload, vm.returnCount) {
        while (true) {
            vm.withWeb { it.requests() }
                .onSuccess {
                    page = it
                    error = null
                    vm.wishPending = it.pending
                }
                .onFailure { error = it.message ?: "Önskemålen gick inte att hämta" }
            val p = page
            if (p != null && p.items.any { p.tracked(it) }) {
                vm.withWeb { it.arrStatuses() }.onSuccess { arr = it }
            }
            delay(20_000)
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(5000)
            toast = null
        }
    }

    fun act(w: WishRequest, searching: Boolean = false, block: suspend (se.jptv.web.JptvWeb) -> String) {
        if (w.id in busy) return
        busy = busy + w.id
        scope.launch {
            vm.withWeb(block)
                .onSuccess {
                    toast = "${w.title}: $it"
                    if (searching) {
                        arr = arr + (w.id to ArrStatus("searching", "Söker…", null, null, emptyList(), null, emptyList()))
                    }
                }
                .onFailure { toast = it.message ?: "Det gick inte" }
            // Ny lista direkt, så att knapparna stämmer innan fokus sätts tillbaka.
            vm.withWeb { it.requests() }.onSuccess {
                page = it
                vm.wishPending = it.pending
            }
            busy = busy - w.id
            // Knappen kan ha bytts ut: fokus tillbaka till raden (eller första raden om den togs bort).
            if (rowFocus[w.id]?.tryFocus(4) != true) {
                page?.items?.firstOrNull()?.let { rowFocus[it.id]?.tryFocus() }
            }
            reload++
            delay(6000)
            reload++
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 48.dp, top = 28.dp, end = 48.dp),
        ) {
            val p = page
            val sub = listOfNotNull(
                p?.pending?.takeIf { it > 0 }?.let { "$it väntar på OK" },
                if (p != null && !p.radarr && !p.sonarr) "Radarr och Sonarr är inte inlagda i JPTV Web" else null,
            ).joinToString(" · ").ifBlank { null }
            ScreenTitle("Önskemål", sub)
            Spacer(Modifier.height(16.dp))
            when {
                p == null && error != null -> MessageBox(
                    message = error ?: "",
                    buttonText = "Försök igen",
                    onButton = { reload++ },
                    buttonModifier = Modifier.focusRequester(retryFocus),
                )
                p == null -> MessageBox("Hämtar önskemål…")
                p.items.isEmpty() -> MessageBox("Inga önskemål än. Sök upp en film eller serie under Önska.")
                else -> {
                    val ordered = WishRequest.GROUPS.flatMap { (g, _) -> p.items.filter { it.group == g } }
                    LazyColumn(
                        state = vm.rememberListState("requests"),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 48.dp),
                    ) {
                        WishRequest.GROUPS.forEach { (group, label) ->
                            val rows = p.items.filter { it.group == group }
                            if (rows.isEmpty()) return@forEach
                            item(key = "h_$group") {
                                Text(
                                    "$label (${rows.size})",
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                                )
                            }
                            items(rows, key = { it.id }) { w ->
                                val focus = rowFocus.getOrPut(w.id) { FocusRequester() }
                                RequestRow(
                                    vm = vm,
                                    w = w,
                                    status = arr[w.id],
                                    tracked = p.tracked(w),
                                    busy = w.id in busy,
                                    firstFocus = focus,
                                    onApprove = { act(w) { web -> web.approve(w.id) } },
                                    onDecline = { act(w) { web -> web.decline(w.id); "Nej" } },
                                    onAction = { action ->
                                        when (action) {
                                            "search", "retry" -> act(w, searching = true) { web -> web.arrAction(w.id, action) }
                                            "resend" -> act(w) { web -> web.approve(w.id) }
                                            "scan" -> act(w) { web ->
                                                val secs = web.scanLibrary()
                                                if (secs.isEmpty()) "Plex skannar" else "Plex skannar " + secs.joinToString(", ")
                                            }
                                        }
                                    },
                                    onOpen = { key -> openInPlex(vm, scope, key) { toast = it } },
                                    onRemove = { act(w) { web -> web.removeRequest(w.id); "Borttagen" } },
                                )
                            }
                        }
                    }
                    // Första gången: fokus på första raden.
                    LaunchedEffect(ordered.firstOrNull()?.id) {
                        if (!focusedOnce) {
                            ordered.firstOrNull()?.let { rowFocus[it.id]?.tryFocus() }
                            focusedOnce = true
                        }
                    }
                }
            }
        }
        toast?.let {
            Text(
                it,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 36.dp)
                    .background(JptvColors.SurfaceHigh, MaterialTheme.shapes.medium)
                    .border(1.dp, JptvColors.Accent, MaterialTheme.shapes.medium)
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            )
        }
    }
    LaunchedEffect(error != null && page == null) {
        if (error != null && page == null) retryFocus.requestWhenReady()
    }
}

@Composable
private fun RequestRow(
    vm: AppViewModel,
    w: WishRequest,
    status: ArrStatus?,
    tracked: Boolean,
    busy: Boolean,
    firstFocus: FocusRequester,
    onApprove: () -> Unit,
    onDecline: () -> Unit,
    onAction: (String) -> Unit,
    onOpen: (String) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(JptvColors.Surface, MaterialTheme.shapes.medium)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(
            Modifier
                .width(64.dp)
                .aspectRatio(2f / 3f)
                .background(JptvColors.SurfaceHigh, MaterialTheme.shapes.small),
        ) {
            wishImage(vm, w.thumb)?.let {
                AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    w.title + (w.year?.let { " ($it)" } ?: ""),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Badges(listOfNotNull(if (w.isShow) "Serie" else "Film", "4K".takeIf { w.uhd }, "Anmäld".takeIf { w.isReport }))
            }
            w.episodeTitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            val who = w.by.joinToString(", ").ifBlank { "Någon" }
            Text(
                if (w.isReport) "${w.reason ?: "Anmäld"} · anmäld av $who · ${agoText(w.at)}" else "Önskad av $who · ${agoText(w.at)}",
                color = JptvColors.TextDim,
                style = MaterialTheme.typography.bodySmall,
            )
            val line = when {
                status != null -> listOfNotNull(status.text, status.etaText).joinToString(" · ")
                w.status == "pending" -> "Väntar på OK"
                tracked -> listOfNotNull(w.note, "hämtar status…").joinToString(" · ")
                else -> w.note ?: requestLabel(w)
            }
            Text(line, color = JptvColors.Accent, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            status?.progress?.let { ProgressBar(it.toFloat().coerceIn(0f, 1f), Modifier.width(380.dp)) }
            val notes = (status?.messages.orEmpty() + listOfNotNull(status?.hint)).joinToString(" ")
            if (notes.isNotBlank()) {
                Text(notes, color = JptvColors.TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            w.error?.let { Text(it, color = JptvColors.Error, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            // Första knappen på raden får fokus-ankaret (så att fokus hittar tillbaka efter en ändring).
            var anchored = false
            fun anchor(): Modifier = if (anchored) Modifier else Modifier.focusRequester(firstFocus).also { anchored = true }
            if (w.status == "pending") {
                Button(onClick = onApprove, modifier = anchor()) { Text("OK") }
                OutlinedButton(onClick = onDecline) { Text("Nej") }
            }
            if (w.status == "available" && w.libraryKey != null) {
                Button(onClick = { onOpen(w.libraryKey) }, modifier = anchor()) { Text("▶ Öppna") }
            }
            if (w.status == "approved") {
                status?.actions.orEmpty().forEach { a ->
                    when (a) {
                        "search" -> OutlinedButton(onClick = { onAction(a) }, modifier = anchor()) {
                            Text(if (status?.state == "waiting") "Sök ändå" else "Sök igen")
                        }
                        "retry" -> ConfirmButton("Släng och sök annan", modifier = anchor()) { onAction(a) }
                        "scan" -> OutlinedButton(onClick = { onAction(a) }, modifier = anchor()) { Text("Skanna Plex") }
                        "resend" -> OutlinedButton(onClick = { onAction(a) }, modifier = anchor()) { Text("Skicka igen") }
                    }
                }
            }
            ConfirmButton("Ta bort", modifier = anchor()) { onRemove() }
        }
    }
}

/** Knapp som måste tryckas två gånger inom fyra sekunder (tar bort något). */
@Composable
private fun ConfirmButton(label: String, modifier: Modifier = Modifier, onConfirm: () -> Unit) {
    var armedAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(armedAt) {
        if (armedAt > 0L) {
            delay(4000)
            armedAt = 0L
        }
    }
    OutlinedButton(
        onClick = {
            if (armedAt > 0L) {
                armedAt = 0L
                onConfirm()
            } else {
                armedAt = System.currentTimeMillis()
            }
        },
        modifier = modifier,
    ) {
        Text(if (armedAt > 0L) "Säker? Tryck igen" else label, color = if (armedAt > 0L) JptvColors.Error else Color.Unspecified)
    }
}

// ---------------------------------------------------------------- Anmäl problem

/** Anmäl en film eller ett avsnitt (fel språk, dålig bild …): JPTV Web laddar ner en annan version. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BoxScope.ReportPopup(vm: AppViewModel, item: PlexItem, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    BackHandler { onClose() }
    LaunchedEffect(done) { focus.requestWhenReady() }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)))
    Column(
        Modifier
            .align(Alignment.Center)
            .width(640.dp)
            .background(JptvColors.Surface, MaterialTheme.shapes.medium)
            .border(2.dp, JptvColors.Accent, MaterialTheme.shapes.medium)
            .padding(24.dp)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .ignoreUnpairedOk(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Anmäl problem", style = MaterialTheme.typography.headlineSmall)
        val what = if (item.type == "episode") {
            listOfNotNull(
                item.showTitle,
                if (item.season != null && item.episode != null) "S${item.season} · A${item.episode}" else null,
                item.title,
            ).joinToString(" · ")
        } else {
            item.title + (item.year?.let { " ($it)" } ?: "")
        }
        Text(what, color = JptvColors.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            "Filen tas bort, släppet svartlistas och ${if (item.type == "episode") "Sonarr" else "Radarr"} letar efter en annan version. " +
                "Hur det går syns under Önska → Önskemål.",
            color = JptvColors.TextDim,
            style = MaterialTheme.typography.bodySmall,
        )
        message?.let { Text(it, color = if (done) JptvColors.Accent else JptvColors.Error) }
        Spacer(Modifier.height(6.dp))
        if (!done) {
            REPORT_REASONS.forEachIndexed { i, (id, label) ->
                Button(
                    onClick = {
                        if (sending != null) return@Button
                        sending = id
                        scope.launch {
                            vm.reportProblem(item.ratingKey, id)
                                .onSuccess {
                                    message = "Anmäld: $it"
                                    done = true
                                }
                                .onFailure { message = it.message ?: "Det gick inte att anmäla" }
                            sending = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(focus) else Modifier),
                ) {
                    Text(if (sending == id) "Skickar…" else label)
                }
            }
            OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Avbryt") }
        } else {
            Button(onClick = onClose, modifier = Modifier.focusRequester(focus)) { Text("Stäng") }
        }
    }
}
