package com.recoveredfitness.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.recoveredfitness.app.data.AthleteProfile
import com.recoveredfitness.app.ui.YouUi
import com.recoveredfitness.app.ui.Tool
import com.recoveredfitness.app.ui.components.AppCard
import com.recoveredfitness.app.ui.components.SectionTitle
import com.recoveredfitness.app.ui.components.UnavailableNote

/** Things only the hosting activity can do, because they need a document picker or another activity. */
interface YouHost {
    fun exportJson()
    fun backup(passphrase: CharArray)
    fun restore(passphrase: CharArray)
}

@Composable
fun YouScreen(ui: YouUi, host: YouHost, onSaveProfile: (AthleteProfile) -> Unit, onOnlineTiles: (Boolean) -> Unit,
              onSignIn: (url: String, email: String, password: String, register: Boolean) -> Unit, onSyncNow: () -> Unit, onSignOut: () -> Unit,
              onOpenTool: (Tool) -> Unit = {}, onDeleteAll: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("you"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("You", style = MaterialTheme.typography.headlineMedium)
        ProfileSection(ui, onSaveProfile)
        SyncSection(ui, onSignIn, onSyncNow, onSignOut)
        DataSection(ui, host, onDeleteAll)
        SectionTitle("Devices and files")
        AppCard(Modifier.testTag("tools")) {
            Text("Heart-rate, cadence, cycling power and running speed sensors connect here. Their values appear on Record once connected. Not verified with real sensors.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { onOpenTool(Tool.SENSORS) }, modifier = Modifier.testTag("tool-sensors")) { Text("Sensors") }
            OutlinedButton(onClick = { onOpenTool(Tool.ROUTES) }, modifier = Modifier.testTag("tool-routes")) { Text("Saved routes") }
            OutlinedButton(onClick = { onOpenTool(Tool.IMPORT) }, modifier = Modifier.testTag("tool-import")) { Text("Import a GPX, TCX or FIT file") }
            Text("Export to Health Connect is on each activity.", style = MaterialTheme.typography.bodySmall)
        }
        SectionTitle("Privacy")
        AppCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Online map tiles", Modifier.weight(1f))
                Switch(ui.onlineTiles, onOnlineTiles, modifier = Modifier.semantics { contentDescription = "Online map tiles" })
            }
            Text("Off by default. When on, map tile requests reveal the area you are viewing to the tile provider. Your track is drawn on the device and is never sent with them.", style = MaterialTheme.typography.bodySmall)
            Text("Location and health data stay on this device unless you export, share or turn on sync.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ProfileSection(ui: YouUi, onSave: (AthleteProfile) -> Unit) {
    SectionTitle("Athlete profile and zones")
    val p = ui.profile
    var maxHr by rememberSaveable(p) { mutableStateOf(p.maxHeartRate?.toString() ?: "") }
    var restHr by rememberSaveable(p) { mutableStateOf(p.restingHeartRate?.toString() ?: "") }
    var ftp by rememberSaveable(p) { mutableStateOf(p.ftpWatts?.toString() ?: "") }
    var pace by rememberSaveable(p) { mutableStateOf(p.thresholdPaceSecondsPerKm?.toString() ?: "") }
    var sex by rememberSaveable(p) { mutableStateOf(p.sex) }
    var birth by rememberSaveable(p) { mutableStateOf(p.birthYear?.toString() ?: "") }
    val num = KeyboardOptions(keyboardType = KeyboardType.Number)
    AppCard {
        Text("All fields are optional. Zones and load figures use only what you enter. Nothing is guessed from your age.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(maxHr, { maxHr = it }, label = { Text("Maximum heart rate (bpm)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(restHr, { restHr = it }, label = { Text("Resting heart rate (bpm)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(ftp, { ftp = it }, label = { Text("Cycling FTP (W)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pace, { pace = it }, label = { Text("Running threshold pace (seconds per km)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(birth, { birth = it }, label = { Text("Birth year") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "Not set", "MALE" to "Male", "FEMALE" to "Female").forEach { (v, label) ->
                androidx.compose.material3.FilterChip(sex == v, { sex = v }, label = { Text(label) })
            }
        }
        Button(onClick = { onSave(AthleteProfile(maxHr.toIntOrNull(), restHr.toIntOrNull(), ftp.toIntOrNull(), pace.toIntOrNull(), sex, birth.toIntOrNull())) }) { Text("Save profile") }
        ui.profileMessage?.let { Text(it, color = if (it == "Profile saved") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
    }
    if (ui.hrZones.isNotEmpty()) AppCard { Text("Heart-rate zones", style = MaterialTheme.typography.titleSmall); ui.hrZones.forEach { Text(it) } }
    if (ui.powerZones.isNotEmpty()) AppCard { Text("Power zones (percent of FTP)", style = MaterialTheme.typography.titleSmall); ui.powerZones.forEach { Text(it) } }
    if (ui.paceZones.isNotEmpty()) AppCard { Text("Pace zones", style = MaterialTheme.typography.titleSmall); ui.paceZones.forEach { Text(it) }; Text("Fractions of threshold are an engineering default, not a published standard.", style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun SyncSection(ui: YouUi, onSignIn: (String, String, String, Boolean) -> Unit, onSyncNow: () -> Unit, onSignOut: () -> Unit) {
    SectionTitle("Sync")
    val s = ui.sync
    var url by rememberSaveable(s.serverUrl) { mutableStateOf(s.serverUrl) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    AppCard(Modifier.testTag("sync")) {
        Text(if (s.enabled && s.signedIn) "Sync is on" else "Sync is off", style = MaterialTheme.typography.titleSmall)
        Text("Sync sends your activities to a server you choose. There is no default server. Your password is sent once to sign in and is not stored; only the session tokens are kept, encrypted with a key held by the device.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(url, { url = it }, label = { Text("Server address (https)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        if (!s.signedIn) {
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !s.busy, onClick = { onSignIn(url, email, password, false); password = "" }) { Text("Sign in") }
                OutlinedButton(enabled = !s.busy, onClick = { onSignIn(url, email, password, true); password = "" }) { Text("Create account") }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !s.busy, onClick = onSyncNow) { Text("Sync now") }
                OutlinedButton(onClick = onSignOut) { Text("Sign out and turn sync off") }
            }
        }
        if (s.busy) Text("Working")
        s.message?.let { Text(it) }
        s.lastReport?.let { Text("Last sync: $it", style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun DataSection(ui: YouUi, host: YouHost, onDeleteAll: () -> Unit) {
    var confirmDeleteAll by rememberSaveable { mutableStateOf(false) }
    SectionTitle("Your data")
    var passphrase by rememberSaveable { mutableStateOf("") }
    AppCard(Modifier.testTag("data")) {
        Text("Export everything as a portable file, or keep an encrypted backup. Importing files is under Devices and files.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = host::exportJson) { Text("Export all data as JSON") }
        Text("Writes unencrypted data to the place you choose.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(passphrase, { passphrase = it }, label = { Text("Backup passphrase (8 or more characters)") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { host.backup(passphrase.toCharArray()) }) { Text("Create encrypted backup") }
            OutlinedButton(onClick = { host.restore(passphrase.toCharArray()) }) { Text("Restore backup") }
        }
        Text("Restoring never overwrites an activity that already exists here.", style = MaterialTheme.typography.bodySmall)
        ui.dataMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        OutlinedButton(onClick = { confirmDeleteAll = true }, modifier = Modifier.testTag("delete-all")) { Text("Delete all activities on this device") }
    }
    if (confirmDeleteAll) androidx.compose.material3.AlertDialog(onDismissRequest = { confirmDeleteAll = false }, title = { Text("Delete all activities?") },
        text = { Text("This permanently deletes every saved activity and its sensor data from this device. Routes, workouts and plans are kept. Deletions are sent to the server if sync is on.") },
        confirmButton = { TextButton(onClick = { confirmDeleteAll = false; onDeleteAll() }, modifier = Modifier.testTag("delete-all-confirm")) { Text("Delete all") } },
        dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text("Cancel") } })
}
