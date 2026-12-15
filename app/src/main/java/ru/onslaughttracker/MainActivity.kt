package ru.onslaughttracker

import android.os.Bundle
import androidx.compose.ui.platform.LocalContext
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.json.JSONObject
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import kotlin.math.roundToInt
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bg: Color @Composable get() = if (LocalLight.current) Color(0xFFF0F7FF) else Color(0xFF171416)
private val Panel: Color @Composable get() = if (LocalLight.current) Color(0xFFFFFFFF) else Color(0xFF241E21)
private val Panel2: Color @Composable get() = if (LocalLight.current) Color(0xFFD8E8F7) else Color(0xFF30262A)
private val Ruby: Color @Composable get() = if (LocalLight.current) Color(0xFFB8DDF8) else Color(0xFFA51F32)
private val RubyBright: Color @Composable get() = if (LocalLight.current) Color(0xFF2169B0) else Color(0xFFC52B40)
private val Gold: Color @Composable get() = if (LocalLight.current) Color(0xFF175A91) else Color(0xFFD1AD61)
private val Silver: Color @Composable get() = if (LocalLight.current) Color(0xFF355B78) else Color(0xFFC0C5CC)
private val Muted: Color @Composable get() = if (LocalLight.current) Color(0xFF526A80) else Color(0xFF9B9296)
private val White: Color @Composable get() = if (LocalLight.current) Color(0xFF142E45) else Color(0xFFF2ECE8)
private val Green: Color @Composable get() = if (LocalLight.current) Color(0xFF237A48) else Color(0xFF72C58B)

private val LocalLight = compositionLocalOf { false }
private val LocalClan = compositionLocalOf<(String) -> Unit> { {} }
private val LocalSort = compositionLocalOf { "position" }
private val LocalSortChange = compositionLocalOf<(String) -> Unit> { {} }
private val LocalSettings = compositionLocalOf<() -> Unit> { {} }

data class Player(val name: String, val clan: String, val battles: Int, val points: Int, val delta: Int?, val position: Int = 0, val rank: String = "", val accountId: String = "")
data class SeasonStat(val season: String, val place: Int, val points: Int, val battles: Int, val peakPlace: Int)

private data class RankingPage(val players: List<Player>, val lastPage: Int)
private suspend fun fetchRanking(season: String, query: String, page: Int, sort: String = "position", searchIn: String = "all"): RankingPage = withContext(Dispatchers.IO) {
    val url = Uri.parse("https://thisboost.com/dashboard/stats/onslaught").buildUpon()
        .appendQueryParameter("season_id", season).appendQueryParameter("q", query)
        .appendQueryParameter("search_in", searchIn).appendQueryParameter("sort", sort).appendQueryParameter("direction", if (sort == "position") "asc" else "desc").appendQueryParameter("page", page.toString()).build()
    val doc = Jsoup.connect(url.toString()).userAgent("OnslaughtTrackerRU/0.3").timeout(15000).get()
    fun number(value: String) = value.filter { it.isDigit() }.toIntOrNull()
    val rows = doc.select("tr[data-leaderboard-player-row]")
    check(doc.selectFirst("form[data-leaderboard-search-form]") != null) { "Не удалось распознать страницу рейтинга" }
    val players = rows.mapNotNull { row ->
        val cells = row.select("td")
        if (cells.size < 5) return@mapNotNull null
        val links = cells[2].select("a")
        val name = links.firstOrNull()?.text() ?: return@mapNotNull null
        val position = number(cells[1].text()) ?: return@mapNotNull null
        val battles = number(cells[3].text()) ?: return@mapNotNull null
        val points = number(cells[4].selectFirst("div")?.text().orEmpty()) ?: return@mapNotNull null
        val change = cells[4].select("div").getOrNull(1)?.text().orEmpty()
        val delta = when { change.contains("без изменений", true) -> 0; change.contains("▼") -> number(change)?.unaryMinus(); change.contains("▲") -> number(change); else -> null }
        Player(name, links.getOrNull(1)?.text()?.trim('[', ']') ?: "", battles, points, delta, position, cells[0].selectFirst("img")?.attr("alt").orEmpty(), row.attr("data-account-id"))
    }
    check(rows.isEmpty() || players.isNotEmpty()) { "Формат таблицы изменился" }
    RankingPage(players, doc.selectFirst("input[data-leaderboard-pagination-jump-input]")?.attr("max")?.toIntOrNull() ?: 1)
}

private val seasonNames = linkedMapOf("4" to "Ледяной сокол", "2" to "Огненный сокол", "1" to "Специальный сезон")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TrackerApp() }
    }
}

@Composable
fun TrackerApp() {
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("position") }
    var searchIn by remember { mutableStateOf("all") }
    var selectedTab by remember { mutableStateOf("Главная") }
    val prefs = LocalContext.current.getSharedPreferences("settings", 0)
    var light by remember { mutableStateOf(prefs.getBoolean("light", false)) }
    var settings by remember { mutableStateOf(false) }
    var selectedRank by remember { mutableStateOf("Все ранги") }
    var selectedPlayer by remember { mutableStateOf("") }
    var compareFrom by remember { mutableStateOf("2") }
    var compareTo by remember { mutableStateOf("4") }

    var season by remember { mutableStateOf("4") }
    var page by remember { mutableIntStateOf(1) }
    var lastPage by remember { mutableIntStateOf(1) }
    var players by remember { mutableStateOf(emptyList<Player>()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var profile by remember { mutableStateOf<Player?>(null) }
    LaunchedEffect(season, query, page, retry, sort, searchIn) {
        val requestedPage = page
        loading = true
        error = ""
        if (page == 1) players = emptyList()
        delay(700)
        try {
            val result = fetchRanking(season, query, requestedPage, sort, searchIn)
            if (requestedPage > 1 && sort == "position" && query.isBlank() && players.isNotEmpty() && result.players.isNotEmpty()) {
                check(result.players.first().position == players.last().position + 1) { "Нарушена последовательность рейтинга. Обновите список." }
            }
            players = if (page == 1) result.players else (players + result.players).distinctBy { it.accountId.ifEmpty { it.name } }
            lastPage = result.lastPage
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Ошибка загрузки" }
        loading = false
    }
    val filtered = players.filter { selectedRank == "Все ранги" || it.rank.startsWith(selectedRank) }

    CompositionLocalProvider(LocalLight provides light, LocalSettings provides { settings = true }, LocalSort provides sort, LocalSortChange provides { value -> sort = value; page = 1; loading = true }, LocalClan provides { clan -> searchIn = "clan"; query = clan.trim('[', ']'); page = 1; selectedRank = "Все ранги"; selectedTab = "Игроки"; retry++; loading = true }) {
    MaterialTheme(colorScheme = if (light) lightColorScheme(primary = RubyBright, secondary = Gold, background = Bg, surface = Panel, onBackground = White, onSurface = White) else darkColorScheme(
        primary = RubyBright, secondary = Gold, background = Bg, surface = Panel,
        onBackground = White, onSurface = White
    )) {
        if (settings) AlertDialog(onDismissRequest = { settings = false }, title = { Text("Настройки") }, text = { Column {
            listOf(false, true).forEach { value -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { light = value; prefs.edit().putBoolean("light", value).apply() }) {
                RadioButton(selected = light == value, onClick = { light = value; prefs.edit().putBoolean("light", value).apply() })
                Text(if (value) "Светлая • бело-голубая" else "Тёмная • графит и рубин")
            } }
        } }, confirmButton = { TextButton(onClick = { settings = false }) { Text("Готово") } })
        profile?.let { p -> AlertDialog(onDismissRequest = { profile = null }, title = { Text(p.name) }, text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) { Text(seasonNames[season].orEmpty()); Text("Клан: ${p.clan.ifEmpty { "—" }}"); Text("Ранг: ${p.rank}"); Text("Место: ${p.position}"); Text("Очки: ${p.points}"); Text("Бои: ${p.battles}"); Text("За день: ${p.delta ?: "Нет данных"}"); PlayerHistory(p.accountId, season) } }, confirmButton = { TextButton(onClick = { selectedPlayer = p.name; profile = null; selectedTab = "Сезоны" }) { Text("Сравнить сезоны") } }, dismissButton = { TextButton(onClick = { profile = null }) { Text("Закрыть") } }) }
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                NavigationBar(containerColor = Panel, contentColor = Silver) {
                    listOf("Главная", "Рейтинг", "Сезоны", "Игроки").forEach { tab ->
                        NavigationBarItem(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            icon = {
                                Icon(when (tab) {
                                    "Главная" -> Icons.Default.Home
                                    "Рейтинг" -> Icons.Default.Leaderboard
                                    "Сезоны" -> Icons.Default.History
                                    else -> Icons.Default.Groups
                                }, contentDescription = tab)
                            },
                            label = { Text(tab, fontSize = 10.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Gold, selectedTextColor = Gold,
                                indicatorColor = Ruby.copy(alpha = 0.30f),
                                unselectedIconColor = Muted, unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
        ) { padding ->
            when (selectedTab) {
                "Главная" -> LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                    item { Header() }
                    item { SeasonOverview("4") }
                }
                "Сезоны" -> SeasonScreen(
                    modifier = Modifier.padding(padding),
                    player = selectedPlayer,
                    onPlayerChange = { selectedPlayer = it },
                    from = compareFrom, onFromChange = { compareFrom = it },
                    to = compareTo, onToChange = { compareTo = it }
                )
                "Игроки" -> PlayerSearchScreen(
                    modifier = Modifier.padding(padding),
                    query = query, onQuery = { query = it; searchIn = "all"; page = 1; loading = true },
                    onChoose = { profile = it }, players = players, loading = loading, error = error, onMore = { if (!loading && error.isEmpty() && page < lastPage) { loading = true; page++ } }
                )
                else -> RankingScreen(
                    modifier = Modifier.padding(padding),
                    query = query, onQuery = { query = it; searchIn = "all"; page = 1; loading = true },
                    selectedRank = selectedRank, onRank = { selectedRank = it },
                    players = filtered, season = season, onSeason = { season = it; page = 1; loading = true },
                    page = page, lastPage = lastPage, onPage = { if (!loading && error.isEmpty() && it == page + 1 && it <= lastPage) { loading = true; page = it } }, loading = loading, error = error, onRetry = { if (!loading) { loading = true; page = 1; retry++ } }, onChoose = { profile = it }
                )
            }
        }
    }
}

}

@Composable
private fun Header(subtitle: String = "TRACKER  •  RU") {
    Column(Modifier.fillMaxWidth().background(Ruby).padding(horizontal = 18.dp, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(38.dp).background(Color(0xFF711827), RoundedCornerShape(10.dp))
                    .border(1.dp, Gold.copy(alpha = .65f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) { PantheonMark() }
            Spacer(Modifier.width(11.dp))
            Column {
                Text("ONSLAUGHT", color = White, fontSize = 19.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                Text(subtitle, color = Silver, fontSize = 9.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = LocalSettings.current) { Icon(Icons.Default.Tune, "Настройки", tint = Silver) }
        }
    }
}

@Composable
private fun RankingScreen(
    modifier: Modifier, query: String, onQuery: (String) -> Unit,
    selectedRank: String, onRank: (String) -> Unit, players: List<Player>,
    season: String, onSeason: (String) -> Unit, page: Int, lastPage: Int, onPage: (Int) -> Unit,
    loading: Boolean, error: String, onRetry: () -> Unit, onChoose: (Player) -> Unit
) {
    LazyColumn(Modifier.fillMaxSize().then(modifier), contentPadding = PaddingValues(bottom = 20.dp)) {
        item { Header() }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("РЕЙТИНГ НАТИСКА", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                        Text("Лидеры RU", color = White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Surface(color = Ruby.copy(alpha = .22f), shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Ruby)) {
                        Text("RU SERVER", color = Silver, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("Источник: ThisBoost", color = Muted)
            Text("Сделано: AmadeusMozart", color = Muted, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SeasonPicker("Сезон", season, onSeason)
                }
                Spacer(Modifier.height(18.dp))
                SearchField(query, onQuery)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Все ранги", "Легенда", "Чемпион").forEach { rank ->
                        FilterChip(
                            selected = selectedRank == rank, onClick = { onRank(rank) },
                            label = { Text(rank, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Ruby.copy(alpha = .32f),
                                selectedLabelColor = White, labelColor = Silver
                            )
                        )
                    }
                }
                val changeSort = LocalSortChange.current
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = LocalSort.current == "position", onClick = { changeSort("position") }, label = { Text("По очкам") })
                    FilterChip(selected = LocalSort.current == "battles", onClick = { changeSort("battles") }, label = { Text("По боям") })
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("ТАБЛИЦА ЛИДЕРОВ", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.weight(1f))
                    Text("THISBOOST", color = RubyBright, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    Text("#", color = Muted, fontSize = 10.sp, modifier = Modifier.width(30.dp))
                    Text("ИГРОК", color = Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    Text("БОИ", color = Muted, fontSize = 10.sp, modifier = Modifier.width(42.dp))
                    Text("ОЧКИ", color = Muted, fontSize = 10.sp, modifier = Modifier.width(62.dp))
                }
            }
        }
        itemsIndexed(players) { index, player -> PlayerRow(player.position, player) { onChoose(player) } }
        item {
            Column(Modifier.padding(16.dp)) {
                if (loading) CircularProgressIndicator()
                else if (error.isNotEmpty()) { Text(error, color = RubyBright); Button(onClick = onRetry) { Text("Повторить") } }
                else if (players.isEmpty()) Text("Нет игроков на этой странице")
                Text("Страница $page / $lastPage")
                TextButton(onClick = onRetry) { Text("Обновить") }
                if (!loading && error.isEmpty() && page < lastPage) LaunchedEffect(page) { onPage(page + 1) }
            }
        }
    }
}

@Composable
private fun PlayerSearchScreen(modifier: Modifier, query: String, onQuery: (String) -> Unit, onChoose: (Player) -> Unit, players: List<Player>, loading: Boolean, error: String, onMore: () -> Unit) {
    Column(Modifier.fillMaxSize().then(modifier)) {
        Header("PLAYER SEARCH  •  RU")
        Column(Modifier.padding(16.dp)) {
            Text("ПОИСК ИГРОКА", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text("Найди профиль", color = White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(14.dp))
            SearchField(query, onQuery)
            Spacer(Modifier.height(12.dp))
            if (loading) CircularProgressIndicator()
            if (error.isNotEmpty()) Text(error, color = RubyBright)
            LazyColumn { itemsIndexed(players) { _, player ->
                val it = player
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Panel, RoundedCornerShape(12.dp))
                        .clickable { onChoose(it) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(it.name, color = White, fontWeight = FontWeight.Bold)
                        Text("[${it.clan}] · ${it.battles} боёв", color = Muted, fontSize = 11.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = Gold)
                }
            }; item { if (!loading && error.isEmpty()) LaunchedEffect(players.size) { onMore() } } }
        }
    }
}

@Composable
private fun SeasonScreen(
    modifier: Modifier, player: String, onPlayerChange: (String) -> Unit,
    from: String, onFromChange: (String) -> Unit, to: String, onToChange: (String) -> Unit
) {
    var old by remember { mutableStateOf<Player?>(null) }
    var current by remember { mutableStateOf<Player?>(null) }
    var status by remember { mutableStateOf("") }
    LaunchedEffect(player, from, to) {
        old = null; current = null; status = ""
        if (player.isNotBlank()) {
            delay(700)
            status = "Загрузка..."
            try {
                old = fetchRanking(from, player, 1).players.firstOrNull { it.name.equals(player, true) }
                current = fetchRanking(to, player, 1).players.firstOrNull { it.name.equals(player, true) }
                status = if (old == null || current == null) "Нет результата в одном из сезонов" else ""
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { status = e.message ?: "Ошибка загрузки" }
        }
    }
    LazyColumn(Modifier.fillMaxSize().then(modifier), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Header("SEASON ARCHIVE  •  RU") }
        item { var overviewSeason by remember { mutableStateOf("2") }; Column(Modifier.padding(16.dp)) { SeasonPicker("Сводка сезона", overviewSeason) { overviewSeason = it } }; SeasonOverview(overviewSeason) }
        item { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Сравнение сезонов", color = Gold, fontSize = 24.sp)
            SearchField(player, onPlayerChange)
            SeasonPicker("Предыдущий сезон", from, onFromChange)
            SeasonPicker("Сравнить с сезоном", to, onToChange)
            if (status.isNotEmpty()) Text(status)
            ComparisonCard("МЕСТО", old?.position?.toString() ?: "—", current?.position?.toString() ?: "—")
            ComparisonCard("ОЧКИ", old?.points?.toString() ?: "—", current?.points?.toString() ?: "—")
            ComparisonCard("БОИ", old?.battles?.toString() ?: "—", current?.battles?.toString() ?: "—")
            Text("Источник: ThisBoost", color = Muted)
            Text("Сделано: AmadeusMozart", color = Muted, fontSize = 11.sp)
        } }
    }
}

@Composable
private fun SeasonPicker(label: String, selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, color = Muted, fontSize = 10.sp)
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = White),
                border = androidx.compose.foundation.BorderStroke(1.dp, Panel2)) {
                Text(seasonNames[selected] ?: selected, modifier = Modifier.weight(1f))
                Icon(Icons.Default.ArrowDropDown, null, tint = Gold)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
                modifier = Modifier.background(Panel)) {
                seasonNames.forEach { (id, name) ->
                    DropdownMenuItem(text = { Text(name, color = White) }, onClick = {
                        onSelect(id); expanded = false
                    })
                }
            }
        }
    }
}

@Composable
private fun ComparisonCard(title: String, previous: String, current: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF49353B))) {
        Column(Modifier.fillMaxWidth().padding(13.dp)) {
            Text(title, color = Gold, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(current, color = White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.width(5.dp))
                Text("vs $previous", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
    }
}

@Composable
private fun StatCard(title: String, value: String, foot: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF49353B))) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text(value, color = White, fontSize = 31.sp, fontWeight = FontWeight.ExtraBold)
            Text(foot, color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun SearchField(value: String, onValue: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onValue, modifier = Modifier.fillMaxWidth(),
        singleLine = true, placeholder = { Text("Никнейм или клан", color = Muted) },
        leadingIcon = { Icon(Icons.Default.Search, null, tint = Gold) },
        trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = { onValue("") }) {
            Icon(Icons.Default.Close, null, tint = Silver)
        } },
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = RubyBright, unfocusedBorderColor = Panel2,
            focusedContainerColor = Panel, unfocusedContainerColor = Panel
        )
    )
}

@Composable
private fun PlayerRow(position: Int, player: Player, onClick: () -> Unit) {
    val medal = when (position) { 1 -> Gold; 2 -> Silver; 3 -> Color(0xFFB77A55); else -> Muted }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .background(if (position in 1..10) Panel2 else Panel, RoundedCornerShape(12.dp))
            .border(1.dp, if (position in 1..10) Gold.copy(alpha = .55f) else Panel2, RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(position.toString().padStart(2, '0'), color = medal, fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(30.dp))
        Column(Modifier.weight(1f)) {
            Text(player.name, color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val clanClick = LocalClan.current
            if (player.clan.isNotBlank()) Text("[${player.clan.trim('[', ']')}]", color = Gold, fontSize = 10.sp, modifier = Modifier.clickable { clanClick(player.clan) })
        }
        Text(player.battles.toString(), color = Silver, fontSize = 11.sp, modifier = Modifier.width(42.dp))
        Column(Modifier.width(62.dp), horizontalAlignment = Alignment.End) {
            Text("%,d".format(player.points).replace(',', ' '), color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (player.delta != null && player.delta != 0) Text(if (player.delta > 0) "+${player.delta}" else "${player.delta}", color = if (player.delta > 0) Green else RubyBright, fontSize = 9.sp)
            else Text("—", color = Muted, fontSize = 9.sp)
        }
    }
}

@Composable
private fun IconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick, content = content)
}

private data class HistoryPoint(val date: String, val value: Int)
private data class PlayerHistoryData(val points: List<HistoryPoint>, val battles: List<HistoryPoint>)

private suspend fun fetchHistory(id: String, season: String): PlayerHistoryData = withContext(Dispatchers.IO) {
    require(id.isNotBlank()) { "Нет идентификатора игрока" }
    val url = Uri.parse("https://thisboost.com/dashboard/stats/players").buildUpon()
        .appendPath(id).appendPath("onslaught").appendQueryParameter("season_id", season).build()
    val doc = Jsoup.connect(url.toString()).userAgent("OnslaughtTrackerRU/0.4").timeout(15000).get()
    val series = doc.select("script[data-clan-mobile-series-data]").map { JSONObject(it.data()) }
    fun read(title: String): List<HistoryPoint> {
        val arr = series.firstOrNull { it.optString("title") == title }?.optJSONArray("points") ?: return emptyList()
        return (0 until arr.length()).map { i -> arr.getJSONObject(i).let { HistoryPoint(it.getString("time"), it.getInt("value")) } }
    }
    PlayerHistoryData(read("Очки по дням"), read("Бои по дням"))
}

@Composable
private fun PlayerHistory(id: String, season: String) {
    var data by remember(id, season) { mutableStateOf<PlayerHistoryData?>(null) }
    var error by remember(id, season) { mutableStateOf("") }
    var retry by remember(id, season) { mutableStateOf(0) }
    var period by remember { mutableStateOf(0) }
    var daily by remember { mutableStateOf(true) }
    LaunchedEffect(id, season, retry) {
        error = ""
        try { data = fetchHistory(id, season) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Не удалось загрузить историю" }
    }
    Spacer(Modifier.height(12.dp))
    Text("Динамика сезона", fontWeight = FontWeight.Bold, color = Gold)
    if (error.isNotEmpty()) {
        Text(error, color = RubyBright)
        TextButton(onClick = { retry++ }) { Text("Повторить") }
    } else if (data == null) {
        CircularProgressIndicator(Modifier.size(24.dp))
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(7, 14, 30, 0).forEach { n ->
                TextButton(onClick = { period = n }, contentPadding = PaddingValues(3.dp)) {
                    Text(if (n == 0) "Сезон" else n.toString(), color = if (period == n) Gold else Muted)
                }
            }
        }
        fun slice(values: List<HistoryPoint>) = if (period == 0) values else values.takeLast(period)
        val d = data!!
        HistoryChart("Очки рейтинга", slice(d.points), Gold)
        HistoryChart("Изменение очков за день", slice(d.points.zipWithNext { a,b -> HistoryPoint(b.date,b.value-a.value) }), RubyBright)
        TextButton(onClick = { daily = !daily }) { Text(if (daily) "Бои за день • переключить" else "Всего боёв • переключить") }
        val battles = if (daily) d.battles.zipWithNext { a, b -> HistoryPoint(b.date, b.value - a.value) } else d.battles
        HistoryChart(if (daily) "Бои за день" else "Всего боёв", slice(battles), Green)
        Text("Источник: ThisBoost", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun HistoryChart(title: String, values: List<HistoryPoint>, color: Color) {
    Text(title, fontWeight = FontWeight.SemiBold)
    if (values.isEmpty()) { Text("Нет исторических данных", color = Muted); return }
    var selected by remember(values) { mutableStateOf(values.lastIndex) }
    val point = values[selected]
    Text("${point.date}: ${point.value}", color = color)
    val low = values.minOf { it.value }
    val high = values.maxOf { it.value }
    Text(if (title.contains("бо", true)) "Ось Y: бои" else "Ось Y: очки", fontSize = 11.sp, color = Muted)
    val gridColor = Muted.copy(alpha = .35f)
    Row { Column(Modifier.height(140.dp).width(43.dp), verticalArrangement = Arrangement.SpaceBetween) { (0..4).forEach { i -> Text((high - (high-low)*i/4).toString(), fontSize = 10.sp, color = Muted) } }
    Column(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
    Canvas(Modifier.width((values.size.coerceAtLeast(2)*38).dp).height(140.dp).pointerInput(values) {
        detectTapGestures { p -> selected = (p.x / size.width.coerceAtLeast(1) * values.lastIndex).roundToInt().coerceIn(0, values.lastIndex) }
    }) {
        fun xy(i: Int): Offset = Offset(
            if (values.size == 1) size.width / 2 else size.width * i / values.lastIndex,
            size.height - 5f - (size.height - 10f) * (values[i].value - low) / (high - low).coerceAtLeast(1)
        )
        for (i in 0..4) { val y = 5f + (size.height-10f)*i/4; drawLine(gridColor, Offset(0f,y), Offset(size.width,y)) }
        for (i in values.indices) { val x = xy(i).x; drawLine(gridColor, Offset(x,0f), Offset(x,size.height)) }
        for (i in 1..values.lastIndex) drawLine(color, xy(i - 1), xy(i), strokeWidth = 3f)
        drawCircle(color, radius = 5f, center = xy(selected))
    }
    Row(Modifier.width((values.size.coerceAtLeast(2)*38).dp), horizontalArrangement = Arrangement.SpaceBetween) { values.forEach { Text(it.date, fontSize = 9.sp, color = Muted) } }
    }
    }
    Text("Ось X: даты • ${values.size} наблюдений • листайте график", fontSize = 10.sp, color = Muted)
    Spacer(Modifier.height(8.dp))
}

private data class OverviewRank(val name: String, val count: Int?, val threshold: String?)
private data class OverviewData(val ranks: List<OverviewRank>, val records: Map<String,List<String>>)
private suspend fun fetchOverview(season: String): OverviewData = withContext(Dispatchers.IO) {
    val doc = Jsoup.connect("https://thisboost.com/dashboard/stats/onslaught").data("season_id",season).timeout(15000).get()
    check(doc.selectFirst("form[data-leaderboard-search-form]") != null) { "Не удалось получить сводку" }
    val ranks = doc.select("[data-onslaught-category-link]").mapNotNull { el ->
        val range = el.selectFirst("span")?.text() ?: return@mapNotNull null
        val parts = range.split('–','-').map { it.filter(Char::isDigit).toIntOrNull() }
        val name = el.ownText().trim()
        val count = if (parts.size == 2 && parts[0] != null && parts[1] != null) parts[1]!! - parts[0]!! + 1 else null
        val threshold = if (name.startsWith("Легенда ")) doc.selectFirst("[data-overview-chart-division=${name.last()}] .clan-mobile-chart-readout strong")?.text() else null
        OverviewRank(name,count,threshold)
    }
    val records = doc.select("[data-overview-record-set]").associate { set ->
        set.attr("data-overview-record-set") to set.select("[data-overview-record-card]").map { card ->
            listOf(card.selectFirst(".stats-summary-label")?.text(),card.selectFirst(".stats-summary-value")?.text(),card.selectFirst(".onslaught-overview-record-player")?.text(),card.selectFirst("time")?.attr("datetime")).filterNotNull().joinToString(" • ")
        }
    }
    OverviewData(ranks,records)
}
@Composable
private fun SeasonOverview(season: String) {
    var data by remember(season) { mutableStateOf<OverviewData?>(null) }
    var error by remember(season) { mutableStateOf("") }
    var retry by remember(season) { mutableStateOf(0) }
    var period by remember(season) { mutableStateOf("season") }
    var day by remember(season) { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(season,retry) {
        error = ""
        try { data = fetchOverview(season); day = data!!.records.keys.filter { it != "season" }.maxOrNull().orEmpty() }
        catch(e: kotlinx.coroutines.CancellationException) { throw e }
        catch(e: Exception) { error = e.message ?: "Ошибка загрузки" }
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(seasonNames[season].orEmpty(), fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Gold)
        if (error.isNotEmpty()) { Text(error); Button(onClick = { retry++ }) { Text("Повторить") } }
        else if (data == null) CircularProgressIndicator()
        else {
            val d = data!!
            Text("Игроков в таблице: " + (if (d.ranks.isNotEmpty() && d.ranks.all { it.count != null }) d.ranks.sumOf { it.count!! }.toString() else "Нет данных"))
            Text("Ранги • игроки • планка очков", fontWeight = FontWeight.Bold)
            val shown = listOf("Легенда","Чемпион").flatMap { rank -> listOf("A","B","C").map { "$rank $it" } }
            shown.forEach { name ->
                val r = d.ranks.firstOrNull { it.name == name }
                Row(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(8.dp)).padding(8.dp)) {
                    Text(name, Modifier.weight(1f), color = White)
                    Text(r?.count?.toString() ?: "—", Modifier.weight(.6f), color = White)
                    Text(when(name) { "Чемпион A" -> "3 450"; "Чемпион B" -> "3 050"; "Чемпион C" -> "2 650"; else -> r?.threshold ?: "—" }, Modifier.weight(.6f), color = Gold)
                }
            }
            Text("— : нет данных в ThisBoost", color = Muted)
            Text("Рекорды отдельных дней", fontWeight = FontWeight.Bold, color = Gold)
            Row { TextButton(onClick = { period = "season" }) { Text("За сезон") }; TextButton(onClick = { period = "day" }) { Text("За день") } }
            if (period == "day") Box {
                TextButton(onClick = { expanded = true }) { Text(day.ifEmpty { "Нет дат" }) }
                DropdownMenu(expanded = expanded,onDismissRequest = { expanded = false }) {
                    d.records.keys.filter { it != "season" }.sortedDescending().forEach { date -> DropdownMenuItem(text = { Text(date) },onClick = { day = date; expanded = false }) }
                }
            }
            val records = d.records[if (period == "season") "season" else day].orEmpty()
            if (records.isEmpty()) Text("Нет данных") else records.chunked(2).forEach { pair -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { pair.forEach { record -> RecordTile(record, Modifier.weight(1f)) }; if (pair.size == 1) Spacer(Modifier.weight(1f)) } }
            Text("Источник: ThisBoost", color = Muted)
            Text("Сделано: AmadeusMozart", color = Muted, fontSize = 11.sp)
            TextButton(onClick = { retry++ }) { Text("Обновить сводку") }
        }
    }
}

@Composable
private fun PantheonMark() {
    val tint = Gold
    Canvas(Modifier.size(28.dp)) {
        listOf(.24f,.5f,.76f).forEachIndexed { i, x ->
            val h = if (i == 1) .48f else .30f
            val p = Path().apply { moveTo(size.width*x,size.height*(.5f-h)); lineTo(size.width*(x+.12f),size.height*.5f); lineTo(size.width*x,size.height*(.5f+h)); lineTo(size.width*(x-.12f),size.height*.5f); close() }
            drawPath(p,tint)
        }
    }
}
@Composable
private fun RecordTile(record: String, modifier: Modifier) {
    val parts = record.split(" • ")
    val label = parts.firstOrNull().orEmpty()
    val accent = when { label.contains("пад",true) -> Color(0xFFD94A60); label.contains("прир",true) || label.contains("взл",true) -> Green; label.contains("бо",true) -> Color(0xFF438DD0); else -> Gold }
    Column(modifier.background(Panel2,RoundedCornerShape(12.dp)).border(1.dp,accent.copy(alpha=.65f),RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = White, fontSize = 12.sp)
        Text(parts.getOrNull(1) ?: "Нет данных", color = accent, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        parts.drop(2).forEach { Text(it,color = Muted,fontSize = 11.sp) }
    }
}
