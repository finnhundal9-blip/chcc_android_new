package no.carlheftye.tilbud

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.util.Locale

private const val ENDPOINT = "https://script.google.com/macros/s/AKfycbzRRK32WEGTkArU3Un_CjxgLROPEETU_0Zc1uQubj3eI56qle6UOrCVAKwly2ES-_pj/exec"
private val forest = Color(0xFF285943)
private val cream = Color(0xFFF8F6EF)
private val sage = Color(0xFFD9E5D5)
private val terracotta = Color(0xFFD97842)
private val ink = Color(0xFF24352D)
private val orange = Color(0xFFFFA500)
private val rounded = RoundedCornerShape(18.dp)
private val darkBackground = Color(0xFF111111)
private val darkCard = Color(0xFF252525)
private val whiteText = Color(0xFFF5F5F5)

data class Offer(val name: String, val description: String, val price: Double, val image: String, val group: String)

private fun readOffers(): List<Offer> {
    val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
        connectTimeout = 12000
        readTimeout = 12000
        instanceFollowRedirects = true
    }
    try {
        if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
        val json = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        return (0 until json.length()).map { json.getJSONObject(it) }
            .filter { it.optBoolean("Aktiv", false) }
            .map { Offer(it.optString("Produkt"), it.optString("Beskrivelse"), it.optDouble("Pris", 0.0), it.optString("BildeUrl"), it.optString("Gruppe")) }
    } finally { connection.disconnect() }
}

class MainActivity : ComponentActivity() {
    private var destination by mutableStateOf<Int?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        destination = pushDestination(intent)
        PushNotifications.channels(this)
        setContent { FreshApp(destination) { destination = null } }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        destination = pushDestination(intent)
    }
    override fun onResume() {
        super.onResume()
        PushNotifications.sync(this)
    }
    private fun pushDestination(intent: Intent): Int? = when(intent.getStringExtra("category")) {
        "Tilbud" -> 1; "Nyheter" -> 5; "Info" -> 2; else -> null
    }
}

@Composable private fun Logo(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.chcc_logo), "Carl Heftye Cash & Carry logo", modifier, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(Color.White))
}

@Composable private fun FreshApp(destination: Int?, consumed: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val shopping = remember(context) { ShoppingStore(context.applicationContext) }
    var shoppingRefresh by remember { mutableIntStateOf(0) }
    var offerDraft by remember { mutableStateOf<ShoppingEntry?>(null) }
    LaunchedEffect(shopping, shoppingRefresh) { shopping.refresh(ENDPOINT) }
    val newsPrefs = remember(context) {
        context.getSharedPreferences("chcc_news", Context.MODE_PRIVATE)
    }
    var readIds by remember {
        mutableStateOf<Set<String>>(
            newsPrefs.getStringSet("read_ids", emptySet<String>())?.toSet()
                ?: emptySet<String>()
        )
    }
    var news by remember { mutableStateOf<List<NewsArticle>>(emptyList()) }
    var newsLoading by remember { mutableStateOf(true) }
    var newsError by remember { mutableStateOf("") }
    var newsRefresh by remember { mutableIntStateOf(0) }
    var article by remember { mutableStateOf<NewsArticle?>(null) }
    LaunchedEffect(destination) { if (destination != null) { page = destination; article = null; if (destination == 1) { /* page change loads offers */ }; consumed() } }
    val newsOpen = page == 5
    LaunchedEffect(newsOpen, newsRefresh) {
        newsLoading = true
        try {
            news = withContext(Dispatchers.IO) { readNews() }
            newsError = ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            android.util.Log.e("CHCC-News", "News request failed", e)
            newsError = "Kunne ikke hente nyheter. Sjekk internett og prøv igjen."
        }
        finally { newsLoading = false }
    }
    BackHandler(enabled = page == 5 && article != null) { article = null }

    var offers by remember { mutableStateOf<List<Offer>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf("Alle") }
    LaunchedEffect(page, refresh) {
        if (page == 1) {
            loading = true
            try {
                offers = withContext(Dispatchers.IO) {
                    readOffers()
                }
                error = ""
            } catch (e: Exception) {
                error = "Kunne ikke hente tilbud. Sjekk internett og prøv igjen."
            } finally {
                loading = false
            }
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = orange, onPrimary = Color.Black, background = darkBackground, onBackground = whiteText, surface = darkCard, onSurface = whiteText, secondary = orange)) {
        Scaffold(containerColor = darkBackground, bottomBar = {
            NavigationBar(containerColor = Color(0xFF1B1B1B)) {
                listOf(Triple("Hjem", Icons.Default.Home, 0), Triple("Tilbud", Icons.Default.LocalOffer, 1), Triple("Nyheter", Icons.Default.Article, 5), Triple("Handleliste", Icons.Default.ShoppingCart, 7), Triple("Om oss", Icons.Default.Info, 2), Triple("Innstillinger", Icons.Default.Settings, 6)).forEach { (label, icon, index) ->
                    NavigationBarItem(selected = page == index, onClick = { page = index; article = null }, icon = {
                        if (index == 5) {
                            Box {
                                Icon(icon, contentDescription = label)
                                if (news.any { it.id !in readIds }) Box(Modifier.align(Alignment.TopEnd).size(9.dp).background(orange, RoundedCornerShape(50)))
                            }
                        } else Icon(icon, contentDescription = label)
                    }, label = { Text(label, maxLines = 1, fontSize = 10.sp) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = orange, selectedTextColor = orange, unselectedIconColor = Color.White, unselectedTextColor = Color.White, indicatorColor = Color(0xFF393939)))
                }
            }
        }) { inset ->
            when (page) {
                0 -> HomePage(Modifier.padding(inset), { page = 3 }, { page = 4 })
                1 -> {
                    val groups = listOf("Alle") + offers.map { it.group }.filter { it.isNotBlank() }.distinct().sorted()
                    val filtered = offers.filter { (selectedGroup == "Alle" || it.group == selectedGroup) && (it.name.contains(search, true) || it.description.contains(search, true) || it.group.contains(search, true)) }
                    Column(Modifier.fillMaxSize().padding(inset).padding(horizontal = 14.dp)) {
                        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Aktuelle tilbud", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = whiteText)
                            TextButton(onClick = { refresh++ }) { Text("Oppdater") }
                        }
                        OutlinedTextField(search, { search = it }, label = { Text("Søk etter produkt") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(), colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = darkCard, unfocusedContainerColor = darkCard))
                        Spacer(Modifier.height(12.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                            items(groups.size) { i -> val group = groups[i]; FilterChip(selected = selectedGroup == group, onClick = { selectedGroup = group }, label = { Text(group) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = orange, selectedLabelColor = Color.Black)) }
                        }
                        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = orange)
                        if (error.isNotBlank()) { Text(error, color = orange); TextButton(onClick = { refresh++ }) { Text("Prøv igjen") } }
                        if (!loading && error.isBlank() && filtered.isEmpty()) Text("Ingen aktive tilbud funnet.", color = whiteText)
                        LazyVerticalGrid(columns = GridCells.Fixed(2), modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(filtered) { offer -> OfferCard(offer) { offerDraft = shopping.offerDraft(offer) } }
                        }
                    }
                }
                5 -> {
                    val current = article
                    if (current != null) NewsDetail(current, Modifier.padding(inset)) { article = null }
                    else NewsPage(news, readIds, newsLoading, newsError, Modifier.padding(inset), { newsRefresh++ }) { item ->
                        article = item
                        readIds = readIds + item.id
                        newsPrefs.edit().putStringSet("read_ids", readIds.toSet()).apply()
                    }
                }
                7 -> ShoppingPage(shopping, Modifier.padding(inset)) { shoppingRefresh++ }
                6 -> PushSettings(Modifier.padding(inset))
                2 -> AboutPage(Modifier.padding(inset))
                3 -> MemberPage(Modifier.padding(inset), { page = 0 })
                4 -> CustomerCardPage(Modifier.padding(inset), { page = 0 })
            }
        }
        offerDraft?.let { draft ->
            ShoppingEntryDialog(draft, { offerDraft = null }, { shopping.upsert(it); offerDraft = null })
        }
    }
}

@Composable
private fun HomePage(
    modifier: Modifier,
    onMember: () -> Unit,
    onCustomer: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF202020))
    ) {
       Box(
    modifier = Modifier
        .fillMaxWidth()
        .weight(1f),
    contentAlignment = Alignment.TopCenter
) {
    Image(
        painter = painterResource(
            id = R.drawable.chcc_home_hero
        ),
        contentDescription = "CHCC hjemskjerm med kampanjebilde",
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight(),
        contentScale = ContentScale.FillWidth
    )
}
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onMember,
                modifier = Modifier.weight(1f).height(58.dp),
                contentPadding = PaddingValues(horizontal = 4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = orange,
                    contentColor = Color.Black
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("+Medlem", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
            OutlinedButton(
                onClick = onCustomer,
                modifier = Modifier.weight(1f).height(58.dp),
                contentPadding = PaddingValues(horizontal = 4.dp),
                border = BorderStroke(2.dp, Color.White),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Kundekort", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
        }
    }
}

@Composable private fun OfferCard(item: Offer, onAdd: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = rounded, elevation = CardDefaults.cardElevation(defaultElevation = 2.dp), colors = CardDefaults.cardColors(containerColor = darkCard)) {
        Column {
            if (item.image.startsWith("https://")) AsyncImage(model = item.image, contentDescription = item.name, modifier = Modifier.fillMaxWidth().height(145.dp).background(Color.White), contentScale = ContentScale.Fit)
            else Box(Modifier.fillMaxWidth().height(145.dp).background(Color(0xFF333333)), contentAlignment = Alignment.Center) { Text("Bilde kommer", fontSize = 12.sp, color = whiteText) }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(item.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = whiteText)
                Text(item.description, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color(0xFFCCCCCC))
                if (item.group.isNotBlank()) Text(item.group, fontSize = 11.sp, color = orange)
                Text(NumberFormat.getCurrencyInstance(Locale.forLanguageTag("nb-NO")).format(item.price), fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = orange)
                TextButton(onClick = onAdd) { Text("Legg til i liste") }
            }
        }
    }
}

// NEW: Directions open in Google Maps (or the browser), without a Maps API key.
@Composable private fun StoreLocationCard() {
    val context = LocalContext.current
    val address = "Brobekkveien 80, 0582 Oslo"
    val mapsUrl = "https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(address)
    Card(modifier = Modifier.fillMaxWidth(), shape = rounded, colors = CardDefaults.cardColors(containerColor = darkCard)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Finn frem til oss", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = whiteText)
            Text("Carl Heftye Cash & Carry", fontWeight = FontWeight.Bold)
            Text(address)
            Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(mapsUrl))) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = orange, contentColor = Color.Black), shape = RoundedCornerShape(14.dp)) {
                Text("Få veibeskrivelse", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable private fun AboutPage(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Logo(Modifier.fillMaxWidth().height(120.dp))
        Text("Om oss i CHCC", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = whiteText)
        Text("Carl Heftye Cash & Carry AS (CHCC) er bygget på Carl Heftye Engros AS, kjent for sin historie som grossist til HORECA-markedet i Oslo.")
        Text("Carl Heftye Cash & Carry er et utsalg for proffmarkedet i Oslo og omegn.")
        Text("Vårt fokus er på frukt & grønt, sjømat og vilt og annen fine food mot proffmarkedet til grossistpriser.")
        Text("Hos CHCC er målet å skape en torgfølelse, der kundene har muligheten for en god handel innenfor rammene av trygg mat.")
        Text("Vår stolthet ligger i kvaliteten på varer og varesortimentet, service og det lille ekstra.")
        Text("Med økt varesortiment og høy kvalitet ønsker vi å fungere som inspirasjon til proffmarkedet.")
        StoreLocationCard()
        Card(colors = CardDefaults.cardColors(containerColor = darkCard), shape = rounded) {
            Text("VÅR BUTIKK ER MILJØTÅRNSERTIFISERT", modifier = Modifier.fillMaxWidth().padding(18.dp), fontWeight = FontWeight.Bold, color = whiteText)
        }
        Text("Våre åpningstider", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = whiteText)
        Card(colors = CardDefaults.cardColors(containerColor = darkCard), shape = rounded) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Mandag–fredag", fontWeight = FontWeight.Bold); Text("07:00–16:00")
                HorizontalDivider(color = sage)
                Text("Lørdag", fontWeight = FontWeight.Bold); Text("07:00–15:00")
            }
        }
        Text("Kontakt oss", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = whiteText)
        Card(colors = CardDefaults.cardColors(containerColor = darkCard), shape = rounded) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Telefon: 23 37 81 00", modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:23378100"))) }, color = whiteText, fontWeight = FontWeight.Bold)
                HorizontalDivider(color = sage)
                Text("Vakttelefon: 907 11 539", modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:90711539"))) }, color = whiteText, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable private fun MemberPage(modifier: Modifier = Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    fun openLink(url: String) { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Tilbake til Hjem") }
        Logo(Modifier.fillMaxWidth().height(105.dp))
        Text("CHCC +Medlem", fontSize = 29.sp, fontWeight = FontWeight.Bold, color = whiteText)
        Text("Få mer ut av hver handel", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = whiteText)
        Card(shape = rounded, colors = CardDefaults.cardColors(containerColor = darkCard)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Fordeler som +Medlem", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                Text("Som medlem sparer våre kunder mer ved hver handel i form av bonuspoeng og andre varer som har spesielt gode avtaler og rabatter.")
                Text("Hver måned ønsker vi å presentere et knippe med produkter som har spesielt gode avslag i tillegg til våre faste rabattprodukter.")
            }
        }
        Card(shape = rounded, colors = CardDefaults.cardColors(containerColor = darkCard)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Gratis medlemskap", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = whiteText)
                Text("Det er gratis å være +Medlem."); Text("Bonuspoeng har en varighet på 1 år.")
                HorizontalDivider(color = sage)
                Text("For å kunne bli +Medlem må du allerede ha opprettet en kundekonto hos oss.")
                Button(onClick = { openLink("https://www.chcc.no/bli-kunde/") }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = orange, contentColor = Color.Black)) { Text("Opprett kundekonto") }
                Button(onClick = { openLink("https://diller.app/CARLHEFTYEAS") }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = orange, contentColor = Color.Black)) { Text("Bli +Medlem") }
                Text("Innmelding skjer via den eksterne tjenesten Diller.", fontSize = 12.sp, color = Color.LightGray)
            }
        }
    }
}

private const val CUSTOMER_PREFS = "chcc_customer_card"
private const val CUSTOMER_KEY = "customer_id"
private const val CUSTOMER_NAME_KEY = "customer_name"
private fun barcodeBitmap(value: String): Bitmap {
    val hints = mapOf<EncodeHintType, Any>(EncodeHintType.MARGIN to 16)
    val matrix = MultiFormatWriter().encode(value, BarcodeFormat.CODE_128, 1100, 310, hints)
    val pixels = IntArray(matrix.width * matrix.height)
    for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
        pixels[y * matrix.width + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
}

@Composable private fun CustomerCardPage(modifier: Modifier = Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(CUSTOMER_PREFS, Context.MODE_PRIVATE) }
    var savedId by remember { mutableStateOf(prefs.getString(CUSTOMER_KEY, "") ?: "") }
    var input by remember { mutableStateOf(savedId) }
    var savedName by remember { mutableStateOf(prefs.getString(CUSTOMER_NAME_KEY, "") ?: "") }
    var nameInput by remember { mutableStateOf(savedName) }
    var editing by remember { mutableStateOf(savedId.isBlank()) }
    val valid = input.isNotBlank() && input.length <= 32 && input.all { it.code in 32..126 }
    val barcode = remember(savedId) { if (savedId.isBlank()) null else runCatching { barcodeBitmap(savedId).asImageBitmap() }.getOrNull() }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(onClick = onBack, modifier = Modifier.align(Alignment.Start)) { Icon(Icons.Default.ArrowBack, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Tilbake til Hjem") }
        Logo(Modifier.fillMaxWidth().height(112.dp))
        Text("Mitt kundekort", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = whiteText)
        Text("Vis strekkoden i kassen", color = whiteText)
        if (editing) {
            Card(colors = CardDefaults.cardColors(containerColor = darkCard), shape = rounded, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Kundenavn", fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = nameInput, onValueChange = { if (it.length <= 100) nameInput = it }, label = { Text("Skriv inn kundenavn") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Kundenummer", fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = input, onValueChange = { if (it.length <= 32) input = it }, label = { Text("Skriv inn ditt kundenummer") }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters), isError = input.isNotEmpty() && !valid)
                    Text("Tillatt: bokstaver, tall og vanlige tegn (maks 32).", fontSize = 12.sp)
                    Button(onClick = { val value = input.trim(); val name = nameInput.trim(); prefs.edit().putString(CUSTOMER_KEY, value).putString(CUSTOMER_NAME_KEY, name).apply(); savedId = value; savedName = name; input = value; nameInput = name; editing = false }, enabled = valid && input.trim().isNotEmpty() && nameInput.isNotBlank(), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = orange, contentColor = ink)) { Text("Lagre kundekort") }
                    if (savedId.isNotBlank()) TextButton(onClick = { input = savedId; nameInput = savedName; editing = false }) { Text("Avbryt") }
                }
            }
        } else {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = rounded, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("CHCC KUNDEKORT", fontWeight = FontWeight.Bold, color = ink)
                    if (savedName.isNotBlank()) Text(savedName, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = ink, textAlign = TextAlign.Center)
                    if (barcode != null) Image(bitmap = barcode, contentDescription = "Code 128 kundestrekkode", modifier = Modifier.fillMaxWidth().height(135.dp), contentScale = ContentScale.Fit)
                    else Text("Kunne ikke generere strekkoden.", color = terracotta)
                    Text(savedId, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = ink, textAlign = TextAlign.Center)
                    Text("CODE 128", fontSize = 11.sp, color = Color.Gray)
                }
            }
            OutlinedButton(onClick = { input = savedId; nameInput = savedName; editing = true }, modifier = Modifier.fillMaxWidth()) { Text("Endre kundekort") }
        }
        Text("Kundenavn og kundenummer lagres kun på denne telefonen og kan vises uten internett.", color = whiteText, fontSize = 13.sp, textAlign = TextAlign.Center)
        Text("Kundekortet er selvregistrert og bekrefter ikke at nummeret tilhører deg.", color = Color.LightGray, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}


private data class NewsArticle(val id: String, val date: String, val title: String, val summary: String, val body: String, val image: String, val category: String, val priority: Boolean)

private fun readNews(): List<NewsArticle> {
    var url = URL(ENDPOINT + "?type=news&_ts=" + System.currentTimeMillis())
    repeat(8) {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 30000
            readTimeout = 30000
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val status = connection.responseCode
            if (status in listOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location")
                    ?: error("HTTP $status: mangler videresending")
                val next = URL(url, location)
                if (next.protocol != "https") error("Ugyldig videresending")
                url = next
            } else {
                if (status !in 200..299) error("HTTP $status (${url.host})")
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }.trim().removePrefix("\uFEFF").trim()
                if (!body.startsWith("[")) {
                    error("Forventet JSON-liste, fikk " +
                        (connection.contentType ?: "ukjent innhold") + " fra " + url.host)
                }
                val json = JSONArray(body)
                if (json.length() > 0 && !json.getJSONObject(0).has("ID")) {
                    error("API returnerte ikke nyheter (ID mangler)")
                }
                return (0 until json.length()).map { json.getJSONObject(it) }
                    .filter { it.optBoolean("Aktiv", false) && it.optString("ID").isNotBlank() && it.optString("Tittel").isNotBlank() }
                    .map { NewsArticle(it.optString("ID"), it.optString("Dato"), it.optString("Tittel"), it.optString("Korttekst"), it.optString("Innhold"), it.optString("BildeUrl"), it.optString("Kategori"), it.optBoolean("Prioritert")) }
                    .distinctBy { it.id }.sortedWith(compareByDescending<NewsArticle> { it.priority }.thenByDescending { it.date })
            }
        } finally {
            connection.disconnect()
        }
    }
    error("For mange HTTP-videresendinger")
}

private fun displayNewsDate(date: String): String = if (date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) date.substring(8,10) + "." + date.substring(5,7) + "." + date.substring(0,4) else date

@Composable private fun NewsPage(news: List<NewsArticle>, readIds: Set<String>, loading: Boolean, error: String, modifier: Modifier, onRefresh: () -> Unit, onOpen: (NewsArticle) -> Unit) {
    Column(modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Nyheter", fontSize = 27.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = onRefresh) { Text("Oppdater") }
        }
        Text("Produktnytt, kampanjer og informasjon fra Carl Heftye Cash & Carry.", color = Color.LightGray, fontSize = 14.sp)
        Spacer(Modifier.height(14.dp))
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = orange)
        if (error.isNotBlank()) { Text(error, color = orange); TextButton(onClick = onRefresh) { Text("Prøv igjen") } }
        if (!loading && error.isBlank() && news.isEmpty()) Text("Ingen aktuelle nyheter.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
            items(news.size) { index ->
                val item = news[index]
                Card(modifier = Modifier.fillMaxWidth().clickable { onOpen(item) }, shape = rounded, colors = CardDefaults.cardColors(containerColor = darkCard)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (item.image.startsWith("https://")) AsyncImage(model = item.image, contentDescription = item.title, modifier = Modifier.size(104.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (item.category.isNotBlank()) Text(item.category, color = Color.Black, fontSize = 11.sp, modifier = Modifier.background(orange, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp))
                                if (item.id !in readIds) Text("Ny", color = orange, fontSize = 11.sp)
                            }
                            Text(item.title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(item.summary, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = Color.LightGray)
                            Text(displayNewsDate(item.date), fontSize = 11.sp, color = Color.LightGray)
                        }
                        Text("›", color = orange, fontSize = 25.sp)
                    }
                }
            }
        }
    }
}

@Composable private fun NewsDetail(item: NewsArticle, modifier: Modifier, onBack: () -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Tilbake til Nyheter") }
        if (item.image.startsWith("https://")) AsyncImage(model = item.image, contentDescription = item.title, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(rounded), contentScale = ContentScale.Fit)
        if (item.category.isNotBlank()) Text(item.category, color = orange, fontWeight = FontWeight.Bold)
        Text(item.title, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(displayNewsDate(item.date), color = Color.LightGray, fontSize = 13.sp)
        if (item.summary.isNotBlank()) Text(item.summary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Text(item.body, fontSize = 16.sp, lineHeight = 24.sp)
    }
}
