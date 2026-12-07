package no.carlheftye.tilbud

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

internal data class ShoppingProduct(val id: String, val name: String, val group: String, val unit: String)
internal data class ShoppingEntry(
    val id: String, val productId: String, val name: String, val group: String,
    val amount: String, val unit: String, val purchased: Boolean = false
)

internal class ShoppingStore(context: Context) {
    private val prefs = context.getSharedPreferences("chcc_shopping", Context.MODE_PRIVATE)
    var products by mutableStateOf(readSaved("products", ::decodeProducts))
        private set
    var entries by mutableStateOf(readSaved("entries", ::decodeEntries))
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)
        private set

    private fun <T> readSaved(key: String, decode: (JSONArray) -> List<T>): List<T> =
        runCatching { decode(JSONArray(prefs.getString(key, "[]") ?: "[]")) }.getOrDefault(emptyList())

    suspend fun refresh(endpoint: String) {
        loading = true
        error = false
        try {
            val (json, decoded) = withContext(Dispatchers.IO) { downloadProducts(endpoint) }
            prefs.edit().putString("products", json).apply()
            products = decoded
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = true
        } finally {
            loading = false
        }
    }

    private fun save(updated: List<ShoppingEntry>) {
        val json = JSONArray()
        updated.forEach { entry ->
            json.put(JSONObject().put("id", entry.id).put("productId", entry.productId)
                .put("name", entry.name).put("group", entry.group).put("amount", entry.amount)
                .put("unit", entry.unit).put("purchased", entry.purchased))
        }
        prefs.edit().putString("entries", json.toString()).apply()
        entries = updated
    }

    fun upsert(entry: ShoppingEntry) {
        val existing = entries.any { it.id == entry.id }
        save(if (existing) entries.map { if (it.id == entry.id) entry else it } else entries + entry)
    }

    fun remove(id: String) = save(entries.filterNot { it.id == id })

    fun offerDraft(offer: Offer): ShoppingEntry {
        val matches = products.filter { it.name.equals(offer.name.trim(), ignoreCase = true) }
        val product = matches.singleOrNull { it.group.equals(offer.group.trim(), ignoreCase = true) }
            ?: matches.singleOrNull()
        return product?.let(::productDraft) ?: newEntry(offer.name.trim(), offer.group.trim())
    }
}

private fun downloadProducts(endpoint: String): Pair<String, List<ShoppingProduct>> {
    val connection = URL("$endpoint?type=products").openConnection() as HttpURLConnection
    connection.connectTimeout = 12000
    connection.readTimeout = 12000
    try {
        check(connection.responseCode in 200..299)
        val response = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val rows = JSONObject(response).getJSONArray("products")
        return rows.toString() to decodeProducts(rows)
    } finally {
        connection.disconnect()
    }
}

private fun decodeProducts(rows: JSONArray): List<ShoppingProduct> =
    (0 until rows.length()).map { rows.getJSONObject(it) }
        .filter { it.optBoolean("Aktiv") }
        .map { ShoppingProduct(it.getString("ID"), it.getString("Produkt"), it.optString("Gruppe"), it.optString("Enhet")) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

private fun decodeEntries(rows: JSONArray): List<ShoppingEntry> =
    (0 until rows.length()).map {
        val item = rows.getJSONObject(it)
        ShoppingEntry(item.getString("id"), item.optString("productId"), item.getString("name"),
            item.optString("group"), item.getString("amount"), item.optString("unit"), item.optBoolean("purchased"))
    }

private fun newEntry(name: String, group: String = "", unit: String = "", productId: String = "") =
    ShoppingEntry(UUID.randomUUID().toString(), productId, name, group, "1", unit)

private fun productDraft(product: ShoppingProduct) =
    newEntry(product.name, product.group, product.unit, product.id)

@Composable
internal fun ShoppingPage(store: ShoppingStore, modifier: Modifier, refresh: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf<ShoppingEntry?>(null) }
    val term = query.trim()
    val suggestions = remember(store.products, term) {
        if (term.isEmpty()) emptyList() else store.products.filter {
            it.name.contains(term, ignoreCase = true) || it.group.contains(term, ignoreCase = true)
        }.take(15)
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("Handleliste", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                TextButton(onClick = refresh, enabled = !store.loading) { Text("Oppdater") }
            }
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Søk etter vare") })
            TextButton(onClick = { draft = newEntry(term) }) { Text("Legg til egen vare") }
            if (store.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (store.error) Text(
                if (store.products.isEmpty()) "Kunne ikke hente varekatalogen. Du kan legge til egne varer."
                else "Kunne ikke oppdatere. Viser lagret varekatalog."
            )
        }
        items(suggestions, key = { "product:" + it.id }) { product ->
            OutlinedButton(onClick = { draft = productDraft(product) }, modifier = Modifier.fillMaxWidth()) {
                val details = listOf(product.group, product.unit).filter(String::isNotBlank)
                Text((listOf(product.name) + details).joinToString(" · "))
            }
        }
        if (term.isNotEmpty() && suggestions.isEmpty() && !store.loading && !store.error) {
            item { Text("Ingen varer funnet i katalogen.") }
        }
        if (store.entries.isEmpty()) item { Text("Handlelisten er tom.") }
        items(store.entries.sortedBy { it.purchased }, key = { "entry:" + it.id }) { entry ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(entry.purchased, { store.upsert(entry.copy(purchased = it)) })
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(entry.name, fontWeight = FontWeight.Bold)
                        Text(listOf(entry.amount, entry.unit).filter(String::isNotBlank).joinToString(" "))
                    }
                    TextButton(onClick = { draft = entry }) { Text("Endre") }
                }
            }
        }
    }
    draft?.let { entry ->
        ShoppingEntryDialog(entry, { draft = null }, {
            store.upsert(it)
            query = ""
            draft = null
        }, if (store.entries.any { it.id == entry.id }) ({ store.remove(entry.id); draft = null }) else null)
    }
}

@Composable
internal fun ShoppingEntryDialog(
    entry: ShoppingEntry, onDismiss: () -> Unit, onSave: (ShoppingEntry) -> Unit, onRemove: (() -> Unit)? = null
) {
    var name by remember(entry.id) { mutableStateOf(entry.name) }
    var amount by remember(entry.id) { mutableStateOf(entry.amount) }
    var unit by remember(entry.id) { mutableStateOf(entry.unit) }
    val number = amount.trim().replace(',', '.').toDoubleOrNull()
    val validAmount = number != null && number.isFinite() && number > 0
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (onRemove == null) "Legg til i handlelisten" else "Endre vare") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (entry.productId.isEmpty()) {
                    OutlinedTextField(name, { name = it }, label = { Text("Vare") }, singleLine = true)
                } else Text(entry.name)
                OutlinedTextField(amount, { amount = it }, label = { Text("Mengde") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(unit, { unit = it }, label = { Text("Enhet") }, singleLine = true)
                if (onRemove != null) TextButton(onClick = onRemove) { Text("Fjern fra handlelisten") }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && validAmount, onClick = {
                onSave(entry.copy(name = name.trim(), amount = amount.trim(), unit = unit.trim()))
            }) { Text("Lagre") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Avbryt") } }
    )
}
