package com.example.fenriropsmobile

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Patterns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.launch
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit



data class SearchResult(

    @SerializedName("title", alternate = ["name", "username", "site_name", "subject", "id", "domain", "app", "service"])
    val title: String? = null,


    @SerializedName("link", alternate = ["url", "uri", "page_link", "href", "profile_url", "link_url"])
    val link: String? = null,


    @SerializedName("snippet", alternate = ["description", "summary", "text", "desc", "bio", "info", "match_context", "context", "metadata"])
    val snippet: String? = null,

    @SerializedName("source", alternate = ["module", "engine", "site", "platform", "provider", "tracker"])
    val source: String? = null,


    @SerializedName("category", alternate = ["type", "tag", "classification", "group"])
    val category: String? = null,


    @SerializedName("status", alternate = ["state"])
    val status: String? = null
)

data class AnalyzeRequest(
    val query: String,
    val analyze_top: Int,
    val include_censys: Boolean
)

data class AnalyzeResponse(
    val query: String? = "",

    @SerializedName("results", alternate = ["data", "matches", "items"])
    val results: List<SearchResult>? = emptyList(),

    @SerializedName("total_results", alternate = ["count", "total"])
    val total_results: Int? = 0,

    @SerializedName("execution_time", alternate = ["time", "duration"])
    val execution_time: Double? = 0.0
)

data class SearchHistoryItem(
    val query: String,
    val timestamp: Long,
    val results: List<SearchResult>
)

interface ApiService {
    @GET("health")
    suspend fun healthCheck(): Any

    @POST("search/analyze")
    suspend fun analyzeSearch(@Body request: AnalyzeRequest): AnalyzeResponse
}

object RetrofitClient {

    private const val BASE_URL = "http://192.168.137.191:5000/api/"


    private val logging = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    }

    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor(logging)
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val api: ApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ApiService::class.java)
    }
}



enum class SearchType(val label: String, val icon: ImageVector, val placeholder: String) {
    PHONE("Phone", Icons.Default.Phone, "Enter phone number - +1 (555) 123-4567"),
    EMAIL("Email", Icons.Default.Email, "Enter email address - example@domain.com"),
    USERNAME("Username", Icons.Default.Person, "Enter username - @username"),
    DOMAIN("Domain", Icons.Default.Language, "Enter domain - example.com"),
    IP("IP Address", Icons.Default.GridView, "Enter IP address - 192.168.1.1")
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    var searchQuery by mutableStateOf("")
    var selectedSearchType by mutableStateOf(SearchType.DOMAIN)
    var includeCensys by mutableStateOf(true)
    var analyzeTop by mutableStateOf(5)
    var termsAccepted by mutableStateOf(false)

    var isLoading by mutableStateOf(false)
    var errorMessage by mutableStateOf<String?>(null)
    var searchResults by mutableStateOf<AnalyzeResponse?>(null)
    var backendConnected by mutableStateOf(false)
    var searchHistory by mutableStateOf<List<SearchHistoryItem>>(emptyList())

    private val gson = Gson()
    private val sharedPrefs = application.getSharedPreferences("calupoh_prefs", Context.MODE_PRIVATE)

    init {
        try { loadHistory() } catch (e: Exception) { e.printStackTrace() }
        checkBackendHealth()
    }

    fun checkBackendHealth() {
        viewModelScope.launch {
            try { RetrofitClient.api.healthCheck(); backendConnected = true }
            catch (e: Exception) { backendConnected = false; println("Health Check Failed: ${e.message}") }
        }
    }

    fun performSearch() {
        if (searchQuery.isBlank()) { errorMessage = "Please enter a search query"; return }
        if (!termsAccepted) { errorMessage = "Please accept the terms of use"; return }
        if (!validateQuery()) return

        isLoading = true; errorMessage = null; searchResults = null

        viewModelScope.launch {
            try {
                val request = AnalyzeRequest(searchQuery.trim(), analyzeTop, includeCensys)
                val response = RetrofitClient.api.analyzeSearch(request)


                val safeResults = response.copy(results = response.results ?: emptyList())
                searchResults = safeResults

                addToHistory(searchQuery, safeResults.results ?: emptyList())

            } catch (e: Exception) {
                e.printStackTrace()
                errorMessage = "Error: ${e.message ?: "Check your connection to $RetrofitClient.BASE_URL"}"
            } finally {
                isLoading = false
            }
        }
    }

    fun clearResults() {
        searchQuery = ""
        searchResults = null
        errorMessage = null
    }

    private fun validateQuery(): Boolean {
        val query = searchQuery.trim()
        return when (selectedSearchType) {
            SearchType.EMAIL -> {
                if (!Patterns.EMAIL_ADDRESS.matcher(query).matches()) { errorMessage = "Invalid email format"; false } else true
            }
            SearchType.DOMAIN -> {
                if (!query.contains(".")) { errorMessage = "Invalid domain format"; false } else true
            }
            SearchType.IP -> {
                if (!Patterns.IP_ADDRESS.matcher(query).matches()) { errorMessage = "Invalid IP format"; false } else true
            }
            else -> true
        }
    }

    private fun addToHistory(query: String, results: List<SearchResult>) {
        try {
            val newItem = SearchHistoryItem(query, System.currentTimeMillis(), results)
            val list = searchHistory.toMutableList()
            list.add(0, newItem)
            if (list.size > 10) searchHistory = list.take(10) else searchHistory = list
            saveHistory()
        } catch (e: Exception) {
            println("Error saving history: ${e.message}")
        }
    }

    private fun saveHistory() { sharedPrefs.edit().putString("history", gson.toJson(searchHistory)).apply() }

    private fun loadHistory() {
        val json = sharedPrefs.getString("history", null)
        if (json != null) {
            val type = object : TypeToken<List<SearchHistoryItem>>() {}.type
            searchHistory = gson.fromJson(json, type)
        }
    }

    fun loadHistoryItem(item: SearchHistoryItem) {
        searchQuery = item.query
        searchResults = AnalyzeResponse(item.query, item.results, item.results.size, 0.0)
    }
}



val OsintBlack = Color(0xFF050505); val OsintDarkGray = Color(0xFF121212)
val OsintCardBg = Color(0xFF0D0D15); val OsintPurple = Color(0xFF6200EE)
val OsintPurpleNeon = Color(0xFF7F56D9); val OsintTextGray = Color(0xFFAAAAAA)
val OsintBorder = Color(0xFF2A2A2A); val OsintGreen = Color(0xFF00C853); val OsintRed = Color(0xFFCF6679)

enum class Screen { Home, Search, Features, About }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val viewModel: MainViewModel = viewModel()
                MainAppStructure(viewModel)
            }
        }
    }
}

@Composable
fun MainAppStructure(viewModel: MainViewModel) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var currentScreen by remember { mutableStateOf(Screen.Home) }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = OsintBlack,
                drawerContentColor = Color.White,
                modifier = Modifier.width(300.dp)
            ) {
                Spacer(modifier = Modifier.height(24.dp))
                Text("CALUPOH MENU", modifier = Modifier.padding(16.dp), fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White)
                HorizontalDivider(color = OsintBorder)

                NavigationDrawerItem(label = { Text("Home") }, selected = currentScreen == Screen.Home, onClick = { currentScreen = Screen.Home; scope.launch { drawerState.close() } }, icon = { Icon(Icons.Default.Home, null) }, colors = menuItemColors(), modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding))
                NavigationDrawerItem(label = { Text("Search") }, selected = currentScreen == Screen.Search, onClick = { currentScreen = Screen.Search; scope.launch { drawerState.close() } }, icon = { Icon(Icons.Default.Search, null) }, colors = menuItemColors(), modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding))
                NavigationDrawerItem(label = { Text("Features") }, selected = currentScreen == Screen.Features, onClick = { currentScreen = Screen.Features; scope.launch { drawerState.close() } }, icon = { Icon(Icons.Default.Star, null) }, colors = menuItemColors(), modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding))
                NavigationDrawerItem(label = { Text("About") }, selected = currentScreen == Screen.About, onClick = { currentScreen = Screen.About; scope.launch { drawerState.close() } }, icon = { Icon(Icons.Default.Info, null) }, colors = menuItemColors(), modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding))

                Spacer(modifier = Modifier.weight(1f))
                Column(modifier = Modifier.padding(16.dp)) {
                    OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, OsintBorder), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) { Text("Login") }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = {}, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = OsintPurpleNeon)) { Text("Sign Up") }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    ) {
        Scaffold(
            containerColor = OsintBlack,
            topBar = { TopNavBarUnified(onMenuClick = { scope.launch { drawerState.open() } }) }
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                when (currentScreen) {
                    Screen.Home -> HomeScreen(onNavigateToSearch = { currentScreen = Screen.Search }, backendConnected = viewModel.backendConnected)
                    Screen.Search -> SearchScreen(viewModel)
                    else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Page Under Construction", color = Color.White) }
                }
            }
        }
    }
}

@Composable
fun menuItemColors() = NavigationDrawerItemDefaults.colors(
    unselectedContainerColor = Color.Transparent, unselectedTextColor = OsintTextGray, unselectedIconColor = OsintTextGray,
    selectedContainerColor = Color(0xFF1A1A24), selectedTextColor = OsintPurpleNeon, selectedIconColor = OsintPurpleNeon
)

@Composable
fun TopNavBarUnified(onMenuClick: () -> Unit) {
    Column(modifier = Modifier.background(OsintBlack)) {
        Spacer(modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars))
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AddCircleOutline, "Logo", tint = OsintPurpleNeon, modifier = Modifier.size(28.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("CALUPOH OSINT", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Row {
                Box(modifier = Modifier.size(40.dp).background(Color(0xFF1A1A24), RoundedCornerShape(8.dp)).clickable { }, contentAlignment = Alignment.Center) { Icon(Icons.Default.CenterFocusWeak, "Target", tint = OsintPurpleNeon, modifier = Modifier.size(20.dp)) }
                Spacer(modifier = Modifier.width(12.dp))
                IconButton(onClick = onMenuClick) { Icon(Icons.Default.Menu, "Menu", tint = Color.White, modifier = Modifier.size(28.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(onNavigateToSearch: () -> Unit, backendConnected: Boolean) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val toolsSectionRequester = remember { BringIntoViewRequester() }

    Column(modifier = Modifier.fillMaxSize().background(OsintBlack).verticalScroll(scrollState).padding(16.dp)) {
        // Status
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(if (backendConnected) OsintGreen else OsintRed))
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (backendConnected) "System Online" else "System Offline - Check API", color = OsintTextGray, fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.height(16.dp))

        Text(buildAnnotatedString {
            append("Investigate any\n")
            withStyle(style = SpanStyle(color = OsintPurpleNeon)) { append("Phone Number") }
        }, color = Color.White, fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold)

        Spacer(modifier = Modifier.height(16.dp))
        Text("Providing unmatched accuracy and real-time data, Calupoh OSINT supports over 5000 law enforcement departments worldwide.", color = OsintTextGray, fontSize = 16.sp)

        Spacer(modifier = Modifier.height(24.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onNavigateToSearch, colors = ButtonDefaults.buttonColors(containerColor = OsintPurpleNeon), shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f).height(48.dp)) {
                Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)); Spacer(modifier = Modifier.width(8.dp)); Text("Search Now", fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.width(12.dp))
            OutlinedButton(
                onClick = { scope.launch { toolsSectionRequester.bringIntoView() } },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White), border = BorderStroke(1.dp, OsintBorder), shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("Our Solutions >", fontWeight = FontWeight.Bold) }
        }

        Spacer(modifier = Modifier.height(40.dp))
        DashboardPreviewCard()

        Spacer(modifier = Modifier.height(48.dp))
        Text("Powerful Investigation Tools", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Complete workflow from search to intelligence gathering", color = OsintTextGray, fontSize = 14.sp, modifier = Modifier.padding(top=8.dp, bottom=24.dp))

        FeatureToolCard(Icons.Default.Search, "Advanced Search", "Multi-provider search engine with SerpStack, Cloudflare, IP-API integration")
        FeatureToolCard(Icons.Default.Layers, "Censys Security Scan", "3.4B services, 231M hosts scanned daily.")
        FeatureToolCard(Icons.Default.Language, "Network Intelligence", "PeeringDB integration with 50K+ networks.", modifier = Modifier.bringIntoViewRequester(toolsSectionRequester))
        FeatureToolCard(Icons.Default.Dashboard, "Real-time Data", "Geolocation, ISP information, and network infrastructure details.")

        Spacer(modifier = Modifier.height(48.dp))
        Row { BigStatItem("5+", "Integrated Providers", Modifier.weight(1f)); BigStatItem("250", "Free Queries/Month", Modifier.weight(1f)) }
        Spacer(modifier = Modifier.height(24.dp))
        Row { BigStatItem("3.4B+", "Services Scanned", Modifier.weight(1f)); BigStatItem("50K+", "Network ASNs", Modifier.weight(1f)) }

        Spacer(modifier = Modifier.height(48.dp))
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF0F0F16)), shape = RoundedCornerShape(24.dp), border = BorderStroke(1.dp, Color(0xFF252535))) {
            Column(modifier = Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Ready to Start Investigating?", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(modifier = Modifier.height(24.dp))
                Button(onClick = onNavigateToSearch, colors = ButtonDefaults.buttonColors(containerColor = OsintPurpleNeon), modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(8.dp)) { Text("Start Searching Now", fontWeight = FontWeight.Bold) }
            }
        }
        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
fun SearchScreen(viewModel: MainViewModel) {
    val scrollState = rememberScrollState()
    val results = viewModel.searchResults

    Column(modifier = Modifier.fillMaxSize().background(OsintBlack).verticalScroll(scrollState).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(modifier = Modifier.height(20.dp))
        Text(buildAnnotatedString { withStyle(SpanStyle(color = Color.White)) { append("Reveal what's\nbehind\n") }; withStyle(SpanStyle(color = OsintPurpleNeon)) { append("any data instantly") } }, fontSize = 32.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, lineHeight = 40.sp)

        Spacer(modifier = Modifier.height(32.dp))
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = OsintCardBg), shape = RoundedCornerShape(24.dp), border = BorderStroke(1.dp, Color(0xFF252535))) {
            Column(modifier = Modifier.padding(20.dp)) {
                // TABS
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    FilterChipSelectable(SearchType.PHONE, viewModel.selectedSearchType) { viewModel.selectedSearchType = it }
                    FilterChipSelectable(SearchType.EMAIL, viewModel.selectedSearchType) { viewModel.selectedSearchType = it }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    FilterChipSelectable(SearchType.USERNAME, viewModel.selectedSearchType) { viewModel.selectedSearchType = it }
                    FilterChipSelectable(SearchType.DOMAIN, viewModel.selectedSearchType) { viewModel.selectedSearchType = it }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Box(modifier = Modifier.align(Alignment.CenterHorizontally)) { FilterChipSelectable(SearchType.IP, viewModel.selectedSearchType, isNew = true) { viewModel.selectedSearchType = it } }

                Spacer(modifier = Modifier.height(24.dp))

                OutlinedTextField(
                    value = viewModel.searchQuery, onValueChange = { viewModel.searchQuery = it },
                    placeholder = { Text(viewModel.selectedSearchType.placeholder, color = Color.Gray, fontSize = 14.sp) },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), enabled = !viewModel.isLoading,
                    colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color(0xFF08080C), unfocusedContainerColor = Color(0xFF08080C), focusedBorderColor = OsintPurpleNeon, unfocusedBorderColor = OsintBorder, focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )

                Spacer(modifier = Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Box(modifier = Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF08080C)).border(1.dp, OsintBorder, RoundedCornerShape(12.dp)).clickable { viewModel.includeCensys = !viewModel.includeCensys }, contentAlignment = Alignment.Center) { Icon(Icons.Default.Add, "Advanced", tint = if(viewModel.includeCensys) OsintPurpleNeon else Color.Gray) }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(onClick = { viewModel.performSearch() }, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(12.dp), enabled = !viewModel.isLoading, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5046E5))) {
                        if (viewModel.isLoading) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp) else Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (viewModel.isLoading) "Searching..." else "Search", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = viewModel.termsAccepted, onCheckedChange = { viewModel.termsAccepted = it }, colors = CheckboxDefaults.colors(uncheckedColor = Color.Gray, checkedColor = OsintPurpleNeon))
                    Text(buildAnnotatedString { withStyle(SpanStyle(color = Color.Gray)) { append("By searching you agree to our ") }; withStyle(SpanStyle(color = OsintPurpleNeon)) { append("Terms") } }, fontSize = 12.sp)
                }
            }
        }

        if (viewModel.errorMessage != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1111)), shape = RoundedCornerShape(8.dp)) { Text(viewModel.errorMessage!!, color = OsintRed, modifier = Modifier.padding(16.dp)) }
        }

        Spacer(modifier = Modifier.height(24.dp))


        if (results != null) {
            Row(modifier = Modifier.fillMaxWidth().background(Color(0xFF1A1A24), RoundedCornerShape(8.dp)).border(1.dp, OsintBorder, RoundedCornerShape(8.dp)).padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column { Text("STATUS: COMPLETED", color = OsintGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold); Text("${results.total_results ?: results.results?.size ?: 0} results found", color = Color.White, fontWeight = FontWeight.Bold) }
                Text("${results.execution_time ?: 0}s", color = OsintTextGray, fontSize = 12.sp)
            }
            Spacer(modifier = Modifier.height(16.dp))

            val safeList = results.results ?: emptyList()
            if (safeList.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { Text("No intelligence found for this target.", color = OsintTextGray) }
            } else {
                safeList.forEach { result -> SearchResultItem(result) }
            }
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(onClick = { viewModel.clearResults() }, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, OsintBorder), colors = ButtonDefaults.outlinedButtonColors(contentColor = OsintTextGray)) { Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp)); Spacer(modifier = Modifier.width(8.dp)); Text("Clear Results & New Search") }
        } else {
            InfoCard()
            if (viewModel.searchHistory.isNotEmpty()) {
                Spacer(modifier = Modifier.height(24.dp))
                Text("Recent Searches", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                viewModel.searchHistory.forEach { historyItem ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable { viewModel.loadHistoryItem(historyItem) }, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(historyItem.query, color = OsintTextGray); Text("${historyItem.results.size} results", color = Color.Gray, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}



@Composable
fun SearchResultItem(result: SearchResult) {
    val context = LocalContext.current


    val domainFromLink = try {
        if (!result.link.isNullOrEmpty()) Uri.parse(result.link).host?.replace("www.", "")?.uppercase() else null
    } catch(e: Exception) { null }


    val displaySource = result.source?.uppercase()
        ?: result.category?.uppercase()
        ?: domainFromLink
        ?: "RESULT"


    val safeLink = result.link ?: ""


    val displayTitle = result.title
        ?: domainFromLink
        ?: safeLink.takeIf { it.isNotEmpty() }
        ?: "Unknown Title"


    val displaySnippet = result.snippet
        ?: result.link
        ?: "No details provided."

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clickable {
                if (safeLink.startsWith("http")) {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeLink))
                        context.startActivity(intent)
                    } catch (e: Exception) { e.printStackTrace() }
                }
            },
        colors = CardDefaults.cardColors(containerColor = OsintDarkGray),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFF22222E))
    ) {
        Column(modifier = Modifier.padding(16.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = Color(0xFF1A1A24), shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, OsintBorder)) {
                    Text(displaySource, color = OsintGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
                
                if (safeLink.isNotEmpty()) {
                    Icon(Icons.Default.OpenInNew, null, tint = OsintTextGray, modifier = Modifier.size(12.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(safeLink, color = OsintTextGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(modifier = Modifier.height(8.dp))

            Text(displayTitle, color = OsintPurpleNeon, fontSize = 16.sp, fontWeight = FontWeight.Bold)

            Spacer(modifier = Modifier.height(4.dp))

            Text(displaySnippet, color = Color(0xFFE0E0E0), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun FilterChipSelectable(type: SearchType, currentSelection: SearchType, isNew: Boolean = false, onClick: (SearchType) -> Unit) {
    val selected = type == currentSelection
    val bgColor = if (selected) OsintPurpleNeon else Color(0xFF08080C)
    val contentColor = if (selected) Color.White else Color.Gray
    val borderColor = if (selected) OsintPurpleNeon else OsintBorder
    Box(modifier = Modifier.width(140.dp).height(40.dp)) {
        Surface(color = bgColor, shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, borderColor), modifier = Modifier.fillMaxSize().clickable { onClick(type) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(type.icon, null, tint = contentColor, modifier = Modifier.size(16.dp)); Spacer(modifier = Modifier.width(8.dp)); Text(type.label, color = contentColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (isNew) Box(modifier = Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-8).dp).background(OsintPurpleNeon, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 2.dp)) { Text("NEW", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
fun DashboardPreviewCard() {
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF0A0A10)), shape = RoundedCornerShape(24.dp), border = BorderStroke(1.dp, OsintBorder)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Showing results for", color = OsintTextGray, fontSize = 12.sp); Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Email, null, tint = OsintPurpleNeon, modifier = Modifier.size(14.dp)); Spacer(modifier = Modifier.width(6.dp)); Text("johndoe@osint.industries", color = OsintPurpleNeon, fontSize = 14.sp) }
            Spacer(modifier = Modifier.height(20.dp))
            ContainerBox { Column(modifier = Modifier.padding(12.dp)) { Icon(Icons.Default.Search, null, tint = OsintTextGray, modifier = Modifier.size(20.dp)); Spacer(modifier = Modifier.height(8.dp)); Text("Sources Scanned", color = OsintTextGray, fontSize = 12.sp); Text("367", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold) } }
            Spacer(modifier = Modifier.height(12.dp))
            ContainerBox { Column(modifier = Modifier.padding(16.dp)) { Text("@", color = Color.White, fontSize = 24.sp); Spacer(modifier = Modifier.height(4.dp)); Text("Usernames", color = OsintTextGray, fontSize = 12.sp); Text("12", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold) } }
            Spacer(modifier = Modifier.height(12.dp))
            ContainerBox { Column(modifier = Modifier.padding(16.dp)) { Icon(Icons.Default.BarChart, null, tint = Color.White, modifier = Modifier.size(24.dp)); Spacer(modifier = Modifier.height(4.dp)); Text("Total Accounts", color = OsintTextGray, fontSize = 12.sp); Text("39", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold) } }
            Spacer(modifier = Modifier.height(12.dp))
            ContainerBox(height = 120.dp) { Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Icon(Icons.Default.LocationOn, null, tint = OsintPurpleNeon, modifier = Modifier.size(40.dp)); Spacer(modifier = Modifier.height(8.dp)); Text("Activity detected in 3 regions", color = OsintTextGray, fontSize = 12.sp) } }
            Spacer(modifier = Modifier.height(12.dp))
            ActivityItem(Icons.Default.AttachMoney, "CashApp", "06/01/2024 at 04:03 PM"); Spacer(modifier = Modifier.height(8.dp))
            ActivityItem(Icons.Default.MusicNote, "Spotify", "09/23/2024 04:03 PM")
        }
    }
}

@Composable
fun FeatureToolCard(icon: ImageVector, title: String, desc: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF0A0A10)), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, Color(0xFF22222E))) {
        Column(modifier = Modifier.padding(24.dp)) {
            Box(modifier = Modifier.size(48.dp).background(OsintPurpleNeon, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
            Spacer(modifier = Modifier.height(16.dp))
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold); Spacer(modifier = Modifier.height(8.dp))
            Text(desc, color = OsintTextGray, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
fun InfoCard() { Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = OsintCardBg), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, OsintBorder)) { Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.Info, "Info", tint = OsintPurpleNeon, modifier = Modifier.size(24.dp)); Spacer(modifier = Modifier.width(12.dp)); Text("Enhance investigations with advanced provider integration.", color = Color.Gray, fontSize = 12.sp, lineHeight = 16.sp) } } }

@Composable
fun ContainerBox(height: androidx.compose.ui.unit.Dp? = null, content: @Composable () -> Unit) { var modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF22222E), RoundedCornerShape(12.dp)).background(Color(0xFF05050A), RoundedCornerShape(12.dp)); if (height != null) modifier = modifier.height(height); Box(modifier = modifier) { content() } }

@Composable
fun ActivityItem(icon: ImageVector, appName: String, date: String) { ContainerBox { Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Box(modifier = Modifier.size(40.dp).background(OsintGreen, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp)) }; Spacer(modifier = Modifier.width(16.dp)); Column { Text(appName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp); Text("Recently Active", color = OsintGreen, fontSize = 12.sp); Text(date, color = Color.Gray, fontSize = 10.sp) } } } }

@Composable
fun BigStatItem(number: String, label: String, modifier: Modifier) { Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) { Text(number, color = OsintPurpleNeon, fontSize = 32.sp, fontWeight = FontWeight.Black); Spacer(modifier = Modifier.height(4.dp)); Text(label, color = OsintTextGray, fontSize = 14.sp) } }