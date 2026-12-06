package dev.odinportal.lumen.core.news

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.text.Html
import android.util.Xml
import dev.odinportal.lumen.core.metadata.MetadataHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader
import java.net.URI
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** One news article (Selene's NewsArticle): from a site's feed, or a Steam game's own news ([game] true). */
data class NewsArticle(
    val title: String,
    val url: String,
    val source: String,
    val image: String?,
    val summary: String,
    val publishedAt: Long,
    val game: Boolean = false,
)

/** The feeds Lumen offers (Selene's Starters): Steam's news of your games, and three PC gaming sites. */
enum class NewsFeed(val label: String, val url: String?) {
    STEAM_GAMES("Steam: your games", null),
    PC_GAMER("PC Gamer", "https://www.pcgamer.com/rss/"),
    ROCK_PAPER_SHOTGUN("Rock Paper Shotgun", "https://www.rockpapershotgun.com/feed"),
    PCGAMESN("PCGamesN", "https://www.pcgamesn.com/mainrss.xml"),
    ;

    companion object {
        /** Selene's first setup: your games and PC Gamer. */
        val DEFAULT = setOf(STEAM_GAMES, PC_GAMER)

        /** The sites' feeds and the hosts their pictures come from. */
        val HOSTS = setOf(
            "www.pcgamer.com", "cdn.mos.cms.futurecdn.net",
            "www.rockpapershotgun.com", "assetsio.gnwcdn.com",
            "www.pcgamesn.com",
            "clan.akamai.steamstatic.com", "clan.fastly.steamstatic.com", "clan.cloudflare.steamstatic.com",
        )
    }
}

/** A Steam game whose news to read: its app id, name and a picture for articles without one. */
data class NewsGame(val appId: Int, val name: String, val art: String?)

object NewsParser {
    private const val MAX_ITEMS = 100
    private const val MAX_SUMMARY = 560
    private val IMG = Regex("<img[^>]+src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val TAGS = Regex("<[^>]*>")
    private val SPACES = Regex("\\s+")
    private val PICTURE_FILE = Regex("\\.(jpe?g|png|gif|webp)(\\?|$)", RegexOption.IGNORE_CASE)

    /**
     * RSS 2.0 and Atom items: title, link, date, the picture (media:thumbnail / media:content / an image enclosure, else the
     * first `<img>` in the text) and the text as a short plain summary. [source] names the articles' origin.
     */
    fun parse(xml: String, feedUrl: String, source: String, game: Boolean = false, fallbackImage: String? = null): List<NewsArticle> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))
        val result = ArrayList<NewsArticle>()
        var inItem = false
        var depth = 0
        var title = ""
        var link = ""
        var date = ""
        var image: String? = null
        val texts = HashMap<String, String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && result.size < MAX_ITEMS) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.substringAfter(':')
                    if (!inItem && (name == "item" || name == "entry")) {
                        inItem = true
                        depth = parser.depth
                        title = ""
                        link = ""
                        date = ""
                        image = null
                        texts.clear()
                    } else if (inItem && parser.depth == depth + 1) {
                        when (name) {
                            "link" -> {
                                val href = parser.getAttributeValue(null, "href")
                                val rel = parser.getAttributeValue(null, "rel")
                                if (href != null && (rel == null || rel == "alternate")) link = href else if (href == null) link = parser.nextText().trim()
                            }
                            "title" -> title = parser.nextText().trim()
                            "pubDate", "published", "updated" -> if (date.isEmpty()) date = parser.nextText().trim()
                            "description", "summary", "encoded", "content" -> {
                                val url = parser.getAttributeValue(null, "url")
                                if (url != null) {
                                    if (image == null && isPicture(parser)) image = url
                                } else {
                                    texts.putIfAbsent(name, parser.nextText())
                                }
                            }
                            "thumbnail", "enclosure" -> {
                                val url = parser.getAttributeValue(null, "url")
                                if (url != null && image == null && (name == "thumbnail" || isPicture(parser))) image = url
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> if (inItem && parser.depth == depth && parser.name.substringAfter(':').let { it == "item" || it == "entry" }) {
                    inItem = false
                    val absolute = resolve(feedUrl, link)
                    val decodedTitle = decode(title)
                    if (absolute != null && decodedTitle.isNotBlank()) {
                        val html = listOf("description", "encoded", "summary", "content").firstNotNullOfOrNull { texts[it]?.takeIf { t -> t.isNotBlank() } }.orEmpty()
                        val picture = image ?: IMG.find(html)?.groupValues?.get(1)
                        result += NewsArticle(
                            title = decodedTitle,
                            url = absolute,
                            source = source,
                            image = picture?.let { resolve(feedUrl, decode(it)) } ?: fallbackImage,
                            summary = summary(html),
                            publishedAt = parseDate(date),
                            game = game,
                        )
                    }
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun isPicture(parser: XmlPullParser): Boolean {
        val type = parser.getAttributeValue(null, "type")
        val medium = parser.getAttributeValue(null, "medium")
        val url = parser.getAttributeValue(null, "url").orEmpty()
        return type?.startsWith("image", ignoreCase = true) == true || medium == "image" || (type == null && medium == null && PICTURE_FILE.containsMatchIn(url))
    }

    private fun summary(html: String): String {
        if (html.isBlank()) return ""
        val text = SPACES.replace(decode(TAGS.replace(html, " ")), " ").trim()
        return if (text.length > MAX_SUMMARY) text.substring(0, MAX_SUMMARY - 1).trimEnd() + "…" else text
    }

    @Suppress("DEPRECATION")
    private fun decode(text: String): String = Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString().trim()

    /** An https address for [link] against the feed's; null for anything else. */
    fun resolve(feedUrl: String, link: String): String? {
        if (link.isBlank()) return null
        return runCatching { URI(feedUrl).resolve(link.trim()) }.getOrNull()
            ?.takeIf { it.scheme == "https" && it.userInfo == null && !it.host.isNullOrEmpty() }?.toString()
    }

    fun parseDate(text: String): Long {
        if (text.isBlank()) return 0L
        return runCatching { ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
            ?: 0L
    }
}

/** The headlines as they stand: newest first, each article once; when they were read and whether a read is under way. */
data class NewsState(val articles: List<NewsArticle> = emptyList(), val fetchedAt: Long = 0L, val busy: Boolean = false, val feeds: Set<NewsFeed> = NewsFeed.DEFAULT)

/**
 * Selene's NewsCard and NewsFeeds: every followed feed read at once (a few at a time), newest first, kept 15 minutes; the
 * Steam feed is the news of your ten most recently played Steam games. Which feeds are followed is kept in [folder].
 */
class NewsCatalog(
    private val scope: CoroutineScope,
    private val http: MetadataHttp,
    private val folder: File,
    private val games: () -> List<NewsGame>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val feedsFile = File(folder, "news-feeds.json")
    private val mutableState = MutableStateFlow(NewsState(feeds = readFeeds()))
    val state: StateFlow<NewsState> = mutableState
    private var job: Job? = null

    private fun readFeeds(): Set<NewsFeed> = runCatching {
        val root = JSONObject(feedsFile.readText())
        NewsFeed.entries.filter { root.optBoolean(it.name, it in NewsFeed.DEFAULT) }.toSet()
    }.getOrDefault(NewsFeed.DEFAULT)

    /** Reads the feeds unless the headlines are under 15 minutes old ([force]: the feeds changed, or X in News). */
    fun refresh(force: Boolean = false) {
        if (job?.isActive == true) return
        val current = state.value
        if (!force && current.fetchedAt > 0 && clock() - current.fetchedAt < FRESH_MILLIS) return
        job = scope.launch {
            mutableState.update { it.copy(busy = true) }
            val feeds = current.feeds
            val sources = buildList {
                feeds.forEach { feed ->
                    val url = feed.url
                    if (url != null) add(Triple(url, feed.label, null as NewsGame?))
                }
                if (NewsFeed.STEAM_GAMES in feeds) {
                    withContext(io) { games() }.take(STEAM_GAMES).forEach { add(Triple("https://store.steampowered.com/feeds/news/app/${it.appId}/", it.name, it)) }
                }
            }
            val permits = Semaphore(PARALLEL)
            val all = sources.map { (url, label, game) ->
                async(io) {
                    permits.withPermit {
                        try {
                            val xml = String(http.get(url, emptyMap(), MetadataHttp.MAX_PAGE_BYTES), Charsets.UTF_8)
                            NewsParser.parse(xml, url, label, game = game != null, fallbackImage = game?.art)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            LumenLog.w(TAG, "News feed failed", "$label: ${e.message}")
                            emptyList()
                        }
                    }
                }
            }.awaitAll().flatten()
            val seen = HashSet<String>()
            val articles = all.filter { seen.add(it.url.lowercase()) }.sortedByDescending { it.publishedAt }.take(MAX_ARTICLES)
            mutableState.update { it.copy(articles = if (articles.isNotEmpty() || sources.isEmpty()) articles else it.articles, fetchedAt = clock(), busy = false) }
        }
    }

    /** Follows or stops following [feed]; the headlines are read again. */
    fun setFollowed(feed: NewsFeed, followed: Boolean) {
        val next = if (followed) state.value.feeds + feed else state.value.feeds - feed
        mutableState.update { it.copy(feeds = next) }
        scope.launch(io) {
            runCatching {
                folder.mkdirs()
                feedsFile.writeText(JSONObject().apply { NewsFeed.entries.forEach { put(it.name, it in next) } }.toString())
            }.onFailure { LumenLog.w(TAG, "News feeds not saved", it.message) }
        }
        job?.cancel()
        refresh(force = true)
    }

    companion object {
        private const val TAG = "LumenNews"
        private const val FRESH_MILLIS = 15 * 60_000L
        private const val STEAM_GAMES = 10
        private const val PARALLEL = 5
        private const val MAX_ARTICLES = 60
    }
}
