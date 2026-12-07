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
