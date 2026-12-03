package no.carlheftye.tilbud

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun PushSettings(modifier: Modifier = Modifier) {
    val c = LocalContext.current
    val p = remember { PushNotifications.prefs(c) }
    var enabled by remember { mutableStateOf(p.getBoolean("enabled", false)) }
    var permitted by remember { mutableStateOf(PushNotifications.allowed(c)) }
    var choices by remember { mutableStateOf(PushNotifications.topics.keys.associateWith { p.getBoolean(it, false) }) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permitted = granted && PushNotifications.allowed(c)
        PushNotifications.sync(c)
    }
    val systemSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        permitted = PushNotifications.allowed(c); PushNotifications.sync(c)
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Innstillinger", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Tilpass din CHCC-app.")
        Text("Varslinger", fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF252525))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PushSwitch("Tillat varslinger", "Motta pushvarsler fra CHCC.", enabled, true) { value ->
                    enabled = value; p.edit().putBoolean("enabled", value).apply()
                    if (value && Build.VERSION.SDK_INT >= 33 && !PushNotifications.allowed(c)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else PushNotifications.sync(c)
                }
                HorizontalDivider()
                listOf(Triple("Tilbud", "Nye tilbud", "Nye tilbud og kampanjer."), Triple("Nyheter", "Nyheter", "Produktnyheter og nytt fra CHCC."), Triple("Info", "Butikkinformasjon", "Åpningstider og viktig informasjon.")).forEach { (key, title, desc) ->
                    PushSwitch(title, desc, choices[key] == true, enabled) { value ->
                        choices = choices + (key to value); p.edit().putBoolean(key, value).apply(); PushNotifications.sync(c)
                    }
                }
            }
        }
        if (enabled && !permitted) Text("Varslinger er blokkert i Android. Åpne systeminnstillinger for å tillate dem.", color = Color(0xFFFFA500))
        OutlinedButton(onClick = { systemSettings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)) }, modifier = Modifier.fillMaxWidth()) { Text("Android-varslingsinnstillinger") }
        Button(onClick = { val category = choices.entries.first { it.value }.key; PushNotifications.show(c, category, "Test fra CHCC", "Dette er en lokal testvarsling.", "local-test") }, enabled = enabled && permitted && choices.values.any { it }, modifier = Modifier.fillMaxWidth()) { Text("Test varsling") }
        Text("Testknappen tester telefonens varslinger, ikke Firebase-forbindelsen.", fontSize = 12.sp, color = Color.LightGray)
        Text("Om appen", fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text("Appversjon ${BuildConfig.VERSION_NAME}")
        Text("Kundenavn og kundenummer sendes ikke med varslinger.", fontSize = 12.sp)
    }
}
@Composable private fun PushSwitch(title: String, description: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Bold); Text(description, fontSize = 12.sp, color = Color.LightGray) }
        Switch(checked = checked, onCheckedChange = change, enabled = enabled)
    }
}
