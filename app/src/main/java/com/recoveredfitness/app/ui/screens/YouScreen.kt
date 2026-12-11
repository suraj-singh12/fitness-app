package com.recoveredfitness.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.remember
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
import com.recoveredfitness.app.ui.Fmt
import com.recoveredfitness.app.ui.Tool
import com.recoveredfitness.app.ui.components.FocusPanel
import com.recoveredfitness.app.ui.components.ScreenTitle
import com.recoveredfitness.app.ui.components.AppCard
import com.recoveredfitness.app.ui.components.SectionTitle

/** Things only the hosting activity can do, because they need a document picker or another activity. */
interface YouHost {
    fun exportJson()
    fun backup(passphrase: CharArray)
    fun restore(passphrase: CharArray)
}

/** What the Sync section can ask for. The view model implements each of them; none of them uploads anything without the consent dialog. */
class SyncActions(
    val signIn: (url: String, email: String, password: String, register: Boolean) -> Unit = { _, _, _, _ -> }, val syncNow: () -> Unit = {},
    val signOut: (removeAccountData: Boolean) -> Unit = {}, val retryFailed: () -> Unit = {}, val discardFailed: () -> Unit = {},
    val confirmMigration: (includeDocuments: Boolean) -> Unit = {}, val declineMigration: () -> Unit = {}, val showMigrationOffer: () -> Unit = {},
    val deleteSyncedData: (password: String) -> Unit = {}, val deleteAccount: (password: String, removeAccountData: Boolean) -> Unit = { _, _ -> },
    val recoverLegacy: () -> Unit = {}
)

private enum class YouPage(val label: String, val summary: String) {
    PROFILE("Athlete profile", "Training inputs and zones"),
    RECORDING("Recording preferences", "Auto-pause, screen and workout cues"),
    CONNECTIONS("Devices and routes", "Sensors, saved routes and Health Connect"),
    DATA("Files and backups", "Import, export and encrypted backups"),
    SYNC("Account and sync", "Optional sign-in and synchronized data"),
    PRIVACY("Privacy and maps", "Online maps and route export controls")
}

@Composable
fun YouScreen(ui: YouUi, host: YouHost, onSaveProfile: (AthleteProfile) -> Unit, onOnlineTiles: (Boolean) -> Unit, sync: SyncActions,
              onOpenTool: (Tool) -> Unit = {}, onDeleteAll: () -> Unit = {},
              privacy: PrivacyActions = PrivacyActions(),
              recording: (@Composable () -> Unit)? = null,
              onHealthActivities: (() -> Unit)? = null) {
    var page by rememberSaveable { mutableStateOf<YouPage?>(null) }
    val overviewScroll = rememberScrollState()
    BackHandler(enabled = page != null) { page = null }
    val selected = page
    if (selected != null) {
        androidx.compose.runtime.key(selected) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("you-${selected.name.lowercase()}"),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = { page = null }) { Text("Back to You") }
                Text(selected.label, style = MaterialTheme.typography.headlineMedium)
                when (selected) {
                    YouPage.PROFILE -> androidx.compose.runtime.key(ui.sync.documentOwner) { ProfileSection(ui, onSaveProfile) }
                    YouPage.RECORDING -> recording?.invoke()
                    YouPage.CONNECTIONS -> {
                        YouRow("Sensors", "Connect a Bluetooth fitness sensor", "tool-sensors") { onOpenTool(Tool.SENSORS) }
                        HorizontalDivider()
                        YouRow("Saved routes", "View routes saved from your activities", "tool-routes") { onOpenTool(Tool.ROUTES) }
                        if (onHealthActivities != null) {
                            HorizontalDivider()
                            YouRow("Health Connect", "Open an activity to check access or export it", "health-activities", onHealthActivities)
                        }
                    }
                    YouPage.DATA -> {
                        YouRow("Import a GPX, TCX or FIT file", "Choose an activity file from your device", "tool-import") { onOpenTool(Tool.IMPORT) }
                        DataSection(ui, host, onDeleteAll)
                    }
                    YouPage.SYNC -> SyncSection(ui, sync)
                    YouPage.PRIVACY -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Online map tiles", Modifier.weight(1f))
                            Switch(ui.onlineTiles, onOnlineTiles, modifier = Modifier.semantics { contentDescription = "Online map tiles" })
                        }
                        Text("Online tiles let the provider see the area you view. Track geometry is drawn on this device.",
                            style = MaterialTheme.typography.bodyMedium)
                        PrivacyZonesSection(ui, privacy)
                    }
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(overviewScroll).padding(16.dp).testTag("you"), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        ScreenTitle("You")
        FocusPanel {
            Text("Athlete profile", style = MaterialTheme.typography.headlineMedium)
            Text(if (ui.sync.signedIn) "Sync is on" else "Saved on this device")
            val inputs = listOfNotNull(ui.profile.maxHeartRate?.let { "$it bpm max heart rate" }, ui.profile.ftpWatts?.let { "$it W cycling FTP" })
            if (inputs.isNotEmpty()) Text(inputs.joinToString(" · "))
            androidx.compose.material3.FilledTonalButton(onClick = { page = YouPage.PROFILE }, modifier = Modifier.fillMaxWidth()) { Text("View athlete profile") }
        }
        SectionTitle("Preferences")
        YouPage.entries.filter { it != YouPage.PROFILE && (it != YouPage.RECORDING || recording != null) }.forEach { entry ->
            YouRow(entry.label, entry.summary, "you-open-${entry.name.lowercase()}") { page = entry }
            HorizontalDivider()
        }
    }
}

@Composable
private fun YouRow(title: String, summary: String, tag: String, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag),
        color = MaterialTheme.colorScheme.background, shape = MaterialTheme.shapes.small) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ProfileSection(ui: YouUi, onSave: (AthleteProfile) -> Unit) {
    val p = ui.profile
    var maxHr by rememberSaveable(p) { mutableStateOf(p.maxHeartRate?.toString() ?: "") }
    var restHr by rememberSaveable(p) { mutableStateOf(p.restingHeartRate?.toString() ?: "") }
    var ftp by rememberSaveable(p) { mutableStateOf(p.ftpWatts?.toString() ?: "") }
    var pace by rememberSaveable(p) { mutableStateOf(p.thresholdPaceSecondsPerKm?.let { Fmt.pace(it.toDouble()) } ?: "") }
    var sex by rememberSaveable(p) { mutableStateOf(p.sex) }
    var birth by rememberSaveable(p) { mutableStateOf(p.birthYear?.toString() ?: "") }
    var inputError by rememberSaveable { mutableStateOf<String?>(null) }
    val num = KeyboardOptions(keyboardType = KeyboardType.Number)
    AppCard {
        Text("All fields are optional. Zones and load figures use only what you enter. Nothing is guessed from your age.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(maxHr, { maxHr = it }, label = { Text("Maximum heart rate (bpm)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(restHr, { restHr = it }, label = { Text("Resting heart rate (bpm)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(ftp, { ftp = it }, label = { Text("Cycling FTP (W)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pace, { pace = it }, label = { Text("Running threshold pace (m:ss per km)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(birth, { birth = it }, label = { Text("Birth year") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        Text("Banister TRIMP coefficient", style = MaterialTheme.typography.labelMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "Not set", "MALE" to "Male", "FEMALE" to "Female").forEach { (v, label) ->
                androidx.compose.material3.FilterChip(sex == v, { sex = v }, label = { Text(label) })
            }
        }
        inputError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            val parsedPace = paceSeconds(pace)?.takeIf { it <= Int.MAX_VALUE }?.toInt()
            val invalidNumber = listOf(maxHr, restHr, ftp, birth).any { it.isNotBlank() && it.trim().toIntOrNull() == null }
            inputError = when {
                invalidNumber -> "Use whole numbers for heart rate, FTP and birth year."
                pace.isNotBlank() && parsedPace == null -> "Enter pace as minutes and seconds, such as 5:30."
                else -> null
            }
            if (inputError == null) onSave(AthleteProfile(
                maxHr.trim().toIntOrNull(), restHr.trim().toIntOrNull(), ftp.trim().toIntOrNull(),
                parsedPace, sex, birth.trim().toIntOrNull()
            ))
        }, modifier = Modifier.fillMaxWidth()) { Text("Save profile") }
        ui.profileMessage?.let { Text(it, color = if (it == "Profile saved") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
    }
    if (ui.hrZones.isNotEmpty()) AppCard { Text("Heart-rate zones", style = MaterialTheme.typography.titleSmall); ui.hrZones.forEach { Text(it) } }
    if (ui.powerZones.isNotEmpty()) AppCard { Text("Power zones (percent of FTP)", style = MaterialTheme.typography.titleSmall); ui.powerZones.forEach { Text(it) } }
    if (ui.paceZones.isNotEmpty()) AppCard { Text("Pace zones", style = MaterialTheme.typography.titleSmall); ui.paceZones.forEach { Text(it) }; Text("Fractions of threshold are an engineering default, not a published standard.", style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun SyncSection(ui: YouUi, actions: SyncActions) {
    val s = ui.sync
    var url by rememberSaveable(s.serverUrl) { mutableStateOf(s.serverUrl) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var switching by rememberSaveable { mutableStateOf(false) }
    var confirmLegacy by rememberSaveable { mutableStateOf(false) }
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var deletePassword by remember { mutableStateOf("") }
    var removeData by rememberSaveable { mutableStateOf(false) }
    AppCard(Modifier.testTag("sync")) {
        Text(if (s.enabled && s.signedIn) "Sync is on" else "Sync is off", style = MaterialTheme.typography.titleSmall)
        Text("Sync sends activities that belong to the account you sign in to, and only those, to a server you choose. There is no default server. Activities already on this device are never uploaded unless you agree in a dialog that lists what would leave the device. Your password is sent once to sign in and is not stored; only the session tokens are kept, encrypted with a key held by the device.", style = MaterialTheme.typography.bodySmall)
        if (!s.signedIn || switching) {
            if (s.signedIn) Text("Switch account or server. Your current session stays active until the new sign in succeeds.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(url, { url = it }, label = { Text("Server address (https)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !s.busy, onClick = { actions.signIn(url, email, password, false); password = ""; switching = false }) { Text("Sign in") }
                OutlinedButton(enabled = !s.busy, onClick = { actions.signIn(url, email, password, true); password = ""; switching = false }) { Text("Create account") }
                if (s.signedIn) TextButton(onClick = { switching = false; password = "" }) { Text("Cancel") }
            }
        } else {
            Text("Signed in to ${s.serverUrl}", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !s.busy, onClick = actions.syncNow) { Text("Sync now") }
                OutlinedButton(onClick = { switching = true }) { Text("Switch account or server") }
            }
            OutlinedButton(onClick = { confirmSignOut = true }) { Text("Sign out and turn sync off") }
            if (s.localOnly + s.localDocuments > 0) OutlinedButton(onClick = actions.showMigrationOffer, modifier = Modifier.testTag("sync-offer")) { Text("Review local data for upload") }
            OutlinedButton(onClick = { confirmDelete = "data" }) { Text("Delete my synchronized data on the server") }
            OutlinedButton(onClick = { confirmDelete = "account" }) { Text("Delete my account") }
        }
        if (!s.enabled && s.legacyDocuments + s.legacyActivities > 0) {
            OutlinedButton(onClick = { confirmLegacy = true }) { Text("Review older device data") }
        }
        if (s.busy) Text("Working")
        if (s.signedIn || s.pending > 0 || s.failed > 0) Text("Waiting to upload: ${s.pending}. Failed: ${s.failed}.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("sync-queue"))
        if (s.failed > 0) {
            s.failures.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !s.busy, onClick = actions.retryFailed, modifier = Modifier.testTag("sync-retry")) { Text("Retry failed") }
                OutlinedButton(onClick = actions.discardFailed) { Text("Discard failed") }
            }
        }
        s.message?.let { Text(it) }
        s.lastReport?.let { Text("Last sync: $it", style = MaterialTheme.typography.bodySmall) }
    }
    if (confirmLegacy && !s.enabled) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmLegacy = false },
        title = { Text("Recover older data on this device?") },
        text = {
            Text("This installation holds ${s.legacyActivities} activities and ${s.legacyDocuments} training documents whose account could not be verified. Recover them only if you recognize this installation’s data as yours. Copies stay on this device. Existing documents take priority and older pending server changes are discarded.")
        },
        confirmButton = { TextButton(onClick = { confirmLegacy = false; actions.recoverLegacy() }) { Text("Recover on this device") } },
        dismissButton = { TextButton(onClick = { confirmLegacy = false }) { Text("Cancel") } }
    )
    s.offer?.let { o ->
        var withDocs by rememberSaveable { mutableStateOf(false) }
        androidx.compose.material3.AlertDialog(onDismissRequest = actions.declineMigration, title = { Text("Upload local data to this account?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("These items are only on this device. If you continue they are copied to ${s.serverUrl} and become part of the account you just signed in to.")
                    Text("${o.activities} activities, including ${o.withLocation} with GPS location, ${o.withHeartRate} with heart rate, ${o.withPowerOrCadence} with power or cadence, ${o.withNotes} with notes.")
                    if (o.documents > 0) Row { androidx.compose.material3.Checkbox(withDocs, { withDocs = it }); Text("Also upload ${o.workouts} workouts, ${o.plans} plans${if (o.hasGoal) ", the weekly goal" else ""}${if (o.hasProfile) " and the athlete profile (heart rate, FTP, birth year)" else ""}.") }
                    Text("If the account already has a conflicting workout, plan, goal or profile, its version stays in the account and the device copy stays on this device.")
                }
            },
            confirmButton = { TextButton(onClick = { actions.confirmMigration(withDocs) }, modifier = Modifier.testTag("migrate-confirm")) { Text("Upload") } },
            dismissButton = { TextButton(onClick = actions.declineMigration, modifier = Modifier.testTag("migrate-decline")) { Text("Not now") } })
    }
    if (confirmSignOut) androidx.compose.material3.AlertDialog(onDismissRequest = { confirmSignOut = false }, title = { Text("Sign out?") },
        text = { Column { Text("Sync turns off. Your activities stay on this device by default. You can access your account’s training documents when you sign back in."); Row { androidx.compose.material3.Checkbox(removeData, { removeData = it }); Text("Also remove this account's activities and training documents from this device. Unsent activities stay on this device.") } } },
        confirmButton = { TextButton(onClick = { confirmSignOut = false; actions.signOut(removeData); removeData = false }) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } })
    confirmDelete?.let { kind ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { confirmDelete = null; deletePassword = "" }, title = { Text(if (kind == "account") "Delete your account?" else "Delete synchronized data?") },
            text = {
                Column {
                    Text(if (kind == "account") "This permanently deletes the account, its sessions and everything it stores on the server. It cannot be undone." else "This permanently deletes the activities, workouts, plans, goal and profile the account stores on the server. The account stays. Copies on this device stay and become local-only.")
                    OutlinedTextField(deletePassword, { deletePassword = it }, label = { Text("Password to confirm") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    if (kind == "account") Row { androidx.compose.material3.Checkbox(removeData, { removeData = it }); Text("Also remove this account's activities and training documents from this device.") }
                }
            },
            confirmButton = { TextButton(enabled = deletePassword.isNotEmpty(), onClick = { if (kind == "account") actions.deleteAccount(deletePassword, removeData) else actions.deleteSyncedData(deletePassword); confirmDelete = null; deletePassword = ""; removeData = false }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null; deletePassword = "" }) { Text("Cancel") } })
    }
}

@Composable
private fun DataSection(ui: YouUi, host: YouHost, onDeleteAll: () -> Unit) {
    var confirmDeleteAll by rememberSaveable { mutableStateOf(false) }
    SectionTitle("Your data")
    var passphrase by remember { mutableStateOf("") }
    AppCard(Modifier.testTag("data")) {
        Text("Export everything as a portable file, or keep an encrypted backup. Importing files is under Devices and files.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = host::exportJson) { Text("Export all data as JSON") }
        Text("Writes unencrypted data to the place you choose.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(passphrase, { passphrase = it }, label = { Text("Backup passphrase (8 or more characters)") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Button(onClick = { host.backup(passphrase.toCharArray()); passphrase = "" }, enabled = passphrase.length >= 8,
            modifier = Modifier.fillMaxWidth()) { Text("Create encrypted backup") }
        OutlinedButton(onClick = { host.restore(passphrase.toCharArray()); passphrase = "" }, enabled = passphrase.length >= 8,
            modifier = Modifier.fillMaxWidth()) { Text("Restore backup") }
        Text("Restoring never overwrites an activity that already exists here.", style = MaterialTheme.typography.bodySmall)
        ui.dataMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        OutlinedButton(onClick = { confirmDeleteAll = true }, modifier = Modifier.testTag("delete-all")) { Text("Delete all activities on this device") }
    }
    if (confirmDeleteAll) androidx.compose.material3.AlertDialog(onDismissRequest = { confirmDeleteAll = false }, title = { Text("Delete all activities?") },
        text = { Text("This permanently deletes every saved activity and its sensor data from this device. Routes, workouts and plans are kept. Deletions are sent to the server if sync is on.") },
        confirmButton = { TextButton(onClick = { confirmDeleteAll = false; onDeleteAll() }, modifier = Modifier.testTag("delete-all-confirm")) { Text("Delete all") } },
        dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text("Cancel") } })
}

class PrivacyActions(val addZone: (label: String, lat: String, lon: String, radius: String) -> Unit = { _, _, _, _ -> },
                     val removeZone: (Int) -> Unit = {}, val setTrim: (Int) -> Unit = {})

@Composable
private fun PrivacyZonesSection(ui: YouUi, actions: PrivacyActions) {
    SectionTitle("Location privacy for exports")
    AppCard(Modifier.testTag("privacy-zones")) {
        Text("Positions inside a zone are left out of every exported or shared GPX, TCX and FIT file. Your stored activities are not changed. Server sync is not affected: it sends your full data to the server you chose.", style = MaterialTheme.typography.bodySmall)
        ui.privacyZones.forEachIndexed { i, z ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${z.label}: ${"%.4f".format(z.latitudeDegrees)}, ${"%.4f".format(z.longitudeDegrees)}, ${z.radiusMeters.toInt()} m", Modifier.weight(1f))
                OutlinedButton(onClick = { actions.removeZone(i) }, modifier = Modifier.testTag("zone-remove-$i")) { Text("Remove") }
            }
        }
        var label by rememberSaveable { mutableStateOf("") }
        var lat by rememberSaveable { mutableStateOf("") }
        var lon by rememberSaveable { mutableStateOf("") }
        var radius by rememberSaveable { mutableStateOf("200") }
        val dec = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        OutlinedTextField(label, { label = it }, label = { Text("Zone name (for you only)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(lat, { lat = it }, label = { Text("Latitude") }, singleLine = true, keyboardOptions = dec, modifier = Modifier.fillMaxWidth().testTag("zone-lat"))
        OutlinedTextField(lon, { lon = it }, label = { Text("Longitude") }, singleLine = true, keyboardOptions = dec, modifier = Modifier.fillMaxWidth().testTag("zone-lon"))
        OutlinedTextField(radius, { radius = it }, label = { Text("Radius in metres (50 to 5000)") }, singleLine = true, keyboardOptions = dec, modifier = Modifier.fillMaxWidth().testTag("zone-radius"))
        OutlinedButton(onClick = { actions.addZone(label, lat, lon, radius) }, modifier = Modifier.testTag("zone-add")) { Text("Add zone") }
        var trim by rememberSaveable(ui.trimMeters) { mutableStateOf(ui.trimMeters.toString()) }
        OutlinedTextField(trim, { trim = it }, label = { Text("Hide at each route end (m)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth().testTag("trim-meters"))
        TextButton(enabled = trim.toIntOrNull() != null, onClick = { trim.toIntOrNull()?.let(actions.setTrim) }) { Text("Save hidden distance") }
        ui.privacyMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("privacy-message")) }
    }
}
