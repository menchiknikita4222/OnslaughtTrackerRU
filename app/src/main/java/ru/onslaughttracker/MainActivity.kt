package ru.onslaughttracker

import android.os.Bundle
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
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

private val Bg = Color(0xFF171416)
private val Panel = Color(0xFF241E21)
private val Panel2 = Color(0xFF30262A)
private val Ruby = Color(0xFFA51F32)
private val RubyBright = Color(0xFFC52B40)
private val Gold = Color(0xFFD1AD61)
private val Silver = Color(0xFFC0C5CC)
private val Muted = Color(0xFF9B9296)
private val White = Color(0xFFF2ECE8)
private val Green = Color(0xFF72C58B)

data class Player(val name: String, val clan: String, val battles: Int, val points: Int, val delta: Int, val position: Int = 0, val rank: String = "")
data class SeasonStat(val season: String, val place: Int, val points: Int, val battles: Int, val peakPlace: Int)

private data class RankingPage(val players: List<Player>, val lastPage: Int)
private suspend fun fetchRanking(season: String, query: String, page: Int): RankingPage = withContext(Dispatchers.IO) {
    val url = Uri.parse("https://thisboost.com/dashboard/stats/onslaught").buildUpon()
        .appendQueryParameter("season_id", season).appendQueryParameter("q", query)
        .appendQueryParameter("search_in", "all").appendQueryParameter("page", page.toString()).build()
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
        Player(name, links.getOrNull(1)?.text()?.trim('[', ']') ?: "", battles, points, 0, position, cells[0].selectFirst("img")?.attr("alt").orEmpty())
    }
    check(rows.isEmpty() || players.isNotEmpty()) { "Формат таблицы изменился" }
    RankingPage(players, doc.selectFirst("input[data-leaderboard-pagination-jump-input]")?.attr("max")?.toIntOrNull() ?: 1)
}

private val demoHistory = listOf(
    SeasonStat("Сезон 2026/3", 846, 4210, 312, 711),
    SeasonStat("Сезон 2026/2", 1240, 3985, 287, 1032),
    SeasonStat("Сезон 2026/1", 1682, 3720, 344, 1420),
    SeasonStat("Сезон 2025/3", 2134, 3510, 301, 1901)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TrackerApp() }
    }
}

@Composable
fun TrackerApp() {
    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableStateOf("Рейтинг") }
    var selectedRank by remember { mutableStateOf("Все ранги") }
    var selectedPlayer by remember { mutableStateOf("meIlstroy") }
    var compareFrom by remember { mutableStateOf("Сезон 2026/2") }
    var compareTo by remember { mutableStateOf("Сезон 2026/3") }

    var season by remember { mutableStateOf("4") }
    var page by remember { mutableIntStateOf(1) }
    var lastPage by remember { mutableIntStateOf(1) }
    var players by remember { mutableStateOf(emptyList<Player>()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(season, query, page, retry) {
        loading = true
        error = ""
        players = emptyList()
        delay(700)
        try {
            val result = fetchRanking(season, query, page)
            players = result.players
            lastPage = result.lastPage
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Ошибка загрузки" }
        finally { loading = false }
    }
    val filtered = players.filter { selectedRank == "Все ранги" || it.rank.startsWith(selectedRank) }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = RubyBright, secondary = Gold, background = Bg, surface = Panel,
        onBackground = White, onSurface = White
    )) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF201A1D), contentColor = Silver) {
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
                "Сезоны" -> SeasonScreen(
                    modifier = Modifier.padding(padding),
                    player = selectedPlayer,
                    onPlayerChange = { selectedPlayer = it },
                    from = compareFrom, onFromChange = { compareFrom = it },
                    to = compareTo, onToChange = { compareTo = it }
                )
                "Игроки" -> PlayerSearchScreen(
                    modifier = Modifier.padding(padding),
                    query = query, onQuery = { query = it; page = 1 },
                    onChoose = { selectedPlayer = it; selectedTab = "Сезоны" }, players = players, loading = loading, error = error
                )
                else -> RankingScreen(
                    modifier = Modifier.padding(padding),
                    query = query, onQuery = { query = it; page = 1 },
                    selectedRank = selectedRank, onRank = { selectedRank = it },
                    players = filtered, season = season, onSeason = { season = it; page = 1 },
                    page = page, lastPage = lastPage, onPage = { page = it }, loading = loading, error = error, onRetry = { retry++ }
                )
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
            ) { Icon(Icons.Default.MilitaryTech, null, tint = Gold, modifier = Modifier.size(23.dp)) }
            Spacer(Modifier.width(11.dp))
            Column {
                Text("ONSLAUGHT", color = White, fontSize = 19.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                Text(subtitle, color = Silver, fontSize = 9.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Default.Tune, "Настройки", tint = Silver)
        }
    }
}

@Composable
private fun RankingScreen(
    modifier: Modifier, query: String, onQuery: (String) -> Unit,
    selectedRank: String, onRank: (String) -> Unit, players: List<Player>,
    season: String, onSeason: (String) -> Unit, page: Int, lastPage: Int, onPage: (Int) -> Unit,
    loading: Boolean, error: String, onRetry: () -> Unit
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
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("4" to "Ледяной", "2" to "Огненный", "1" to "Спец.").forEach { (id, label) ->
                        FilterChip(selected = season == id, onClick = { onSeason(id) }, label = { Text(label) })
                    }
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
        itemsIndexed(players) { index, player -> PlayerRow(player.position, player) }
        item {
            Column(Modifier.padding(16.dp)) {
                if (loading) CircularProgressIndicator()
                else if (error.isNotEmpty()) { Text(error, color = RubyBright); Button(onClick = onRetry) { Text("Повторить") } }
                else if (players.isEmpty()) Text("Нет игроков на этой странице")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onPage(page - 1) }, enabled = page > 1 && !loading) { Text("Назад") }
                    Text("$page / $lastPage", modifier = Modifier.weight(1f))
                    TextButton(onClick = { onPage(page + 1) }, enabled = page < lastPage && !loading) { Text("Далее") }
                }
            }
        }
    }
}

@Composable
private fun PlayerSearchScreen(modifier: Modifier, query: String, onQuery: (String) -> Unit, onChoose: (String) -> Unit, players: List<Player>, loading: Boolean, error: String) {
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
                        .clickable { onChoose(it.name) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(it.name, color = White, fontWeight = FontWeight.Bold)
                        Text("[${it.clan}] · ${it.battles} боёв", color = Muted, fontSize = 11.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = Gold)
                }
            } }
        }
    }
}

@Composable
private fun SeasonScreen(
    modifier: Modifier, player: String, onPlayerChange: (String) -> Unit,
    from: String, onFromChange: (String) -> Unit, to: String, onToChange: (String) -> Unit
) {
    val old = demoHistory.firstOrNull { it.season == from } ?: demoHistory[1]
    val current = demoHistory.firstOrNull { it.season == to } ?: demoHistory[0]
    val placeDiff = old.place - current.place
    val pointsDiff = current.points - old.points
    LazyColumn(Modifier.fillMaxSize().then(modifier), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Header("SEASON ARCHIVE  •  RU") }
        item {
            Column(Modifier.padding(16.dp)) {
                Text("ДЕМО • ИСТОРИЯ СЕЗОНОВ", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                Text("Сравнение результатов", color = White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(6.dp))
                Text("Выбери игрока и два сезона, чтобы увидеть прогресс.", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(18.dp))
                Text("ИГРОК", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = player, onValueChange = onPlayerChange, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text("Игровой ник") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = RubyBright, unfocusedBorderColor = Panel2,
                        focusedContainerColor = Panel, unfocusedContainerColor = Panel
                    )
                )
                Spacer(Modifier.height(14.dp))
                Text("СЕЗОНЫ ДЛЯ СРАВНЕНИЯ", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                SeasonPicker("Предыдущий сезон", from, onFromChange)
                Spacer(Modifier.height(8.dp))
                SeasonPicker("Сравнить с сезоном", to, onToChange)
                Spacer(Modifier.height(16.dp))
                Text("РЕЗУЛЬТАТЫ СРАВНЕНИЯ", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ComparisonCard("МЕСТО", old.place.toString(), current.place.toString(), Modifier.weight(1f))
                    ComparisonCard("ОЧКИ", old.points.toString(), current.points.toString(), Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ComparisonCard("БОИ", old.battles.toString(), current.battles.toString(), Modifier.weight(1f))
                    ComparisonCard("ЛУЧШЕЕ МЕСТО", old.peakPlace.toString(), current.peakPlace.toString(), Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF49353B))) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("ИЗМЕНЕНИЕ ПОЗИЦИИ", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            when {
                                placeDiff > 0 -> "↑ $placeDiff мест"
                                placeDiff < 0 -> "↓ ${-placeDiff} мест"
                                else -> "Без изменения"
                            },
                            color = if (placeDiff >= 0) Green else RubyBright,
                            fontSize = 25.sp, fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            "Изменение очков: ${if (pointsDiff >= 0) "+" else ""}$pointsDiff",
                            color = Silver, fontSize = 12.sp
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text("ДОСТУПНЫЕ СЕЗОНЫ", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                demoHistory.forEach { season ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .background(Panel, RoundedCornerShape(10.dp)).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.History, null, tint = Gold)
                        Spacer(Modifier.width(10.dp))
                        Text(season.season, color = White, modifier = Modifier.weight(1f), fontSize = 12.sp)
                        Text("#${season.place}", color = Silver, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Все цифры на этом экране демонстрационные. Реальный архив будет наполняться из доступных архивных данных ThisBoost и ежедневных снимков, которые приложение начнёт сохранять после подключения.",
                    color = Muted, fontSize = 11.sp, lineHeight = 16.sp
                )
            }
        }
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
                Text(selected, modifier = Modifier.weight(1f))
                Icon(Icons.Default.ArrowDropDown, null, tint = Gold)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
                modifier = Modifier.background(Panel)) {
                demoHistory.forEach { season ->
                    DropdownMenuItem(text = { Text(season.season, color = White) }, onClick = {
                        onSelect(season.season); expanded = false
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
private fun PlayerRow(position: Int, player: Player) {
    val medal = when (position) { 1 -> Gold; 2 -> Silver; 3 -> Color(0xFFB77A55); else -> Muted }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .background(Panel, RoundedCornerShape(12.dp))
            .border(1.dp, Color(0xFF392D32), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(position.toString().padStart(2, '0'), color = medal, fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(30.dp))
        Column(Modifier.weight(1f)) {
            Text(player.name, color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("[${player.clan}]", color = Muted, fontSize = 10.sp)
        }
        Text(player.battles.toString(), color = Silver, fontSize = 11.sp, modifier = Modifier.width(42.dp))
        Column(Modifier.width(62.dp), horizontalAlignment = Alignment.End) {
            Text("%,d".format(player.points).replace(',', ' '), color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (player.delta != 0) Text("+${player.delta}", color = Green, fontSize = 9.sp)
            else Text("—", color = Muted, fontSize = 9.sp)
        }
    }
}

@Composable
private fun IconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick, content = content)
}
