package com.recoveredfitness.app.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.recoveredfitness.app.ui.ManualEntryForm
import com.recoveredfitness.app.ui.ManualEntryUi
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.RpeScale

@Composable
fun ManualEntryScreen(initial: ManualEntryForm, ui: ManualEntryUi, onSave: (ManualEntryForm) -> Unit, onClose: () -> Unit) {
    var type by rememberSaveable { mutableStateOf(initial.type) }
    var date by rememberSaveable { mutableStateOf(initial.date) }
    var time by rememberSaveable { mutableStateOf(initial.time) }
    var hours by rememberSaveable { mutableStateOf(initial.hours) }
    var minutes by rememberSaveable { mutableStateOf(initial.minutes) }
    var km by rememberSaveable { mutableStateOf(initial.distanceKm) }
    var climb by rememberSaveable { mutableStateOf(initial.climbMeters) }
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var notes by rememberSaveable { mutableStateOf(initial.notes) }
    var rpe by rememberSaveable { mutableStateOf(initial.rpe) }
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("manual-entry"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onClose) { Text("Back to activities") }
        Text("Add an activity", style = MaterialTheme.typography.headlineMedium)
        Text("For something you did without recording it. It has no track, map or charts.", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActivityType.entries.forEach { t -> FilterChip(type == t, { type = t }, label = { Text(t.label) }, modifier = Modifier.testTag("manual-sport-${t.name}")) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(date, { date = it }, label = { Text("Date (yyyy-mm-dd)") }, singleLine = true, modifier = Modifier.weight(1f).testTag("manual-date"))
            OutlinedTextField(time, { time = it }, label = { Text("Start (hh:mm)") }, singleLine = true, modifier = Modifier.weight(1f).testTag("manual-time"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(hours, { hours = it }, label = { Text("Hours") }, singleLine = true, keyboardOptions = number, modifier = Modifier.weight(1f).testTag("manual-hours"))
            OutlinedTextField(minutes, { minutes = it }, label = { Text("Minutes") }, singleLine = true, keyboardOptions = number, modifier = Modifier.weight(1f).testTag("manual-minutes"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(km, { km = it }, label = { Text("Distance (km), optional") }, singleLine = true, modifier = Modifier.weight(1f).testTag("manual-distance"))
            OutlinedTextField(climb, { climb = it }, label = { Text("Climb (m), optional") }, singleLine = true, modifier = Modifier.weight(1f).testTag("manual-climb"))
        }
        OutlinedTextField(name, { name = it }, label = { Text("Name, optional") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("manual-name"))
        OutlinedTextField(notes, { notes = it }, label = { Text("Notes, optional") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        Text("How hard was it? (optional)", style = MaterialTheme.typography.labelMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..10).forEach { n -> FilterChip(rpe == n, { rpe = if (rpe == n) null else n }, label = { Text("$n") }, modifier = Modifier.testTag("manual-rpe-$n")) }
        }
        rpe?.let { Text(RpeScale.describe(it)) }
        Button(onClick = { onSave(ManualEntryForm(type, date, time, hours, minutes, km, climb, name, notes, rpe)) }, modifier = Modifier.testTag("manual-save")) { Text("Save activity") }
        ui.message?.let { Text(it, color = if (ui.savedId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, modifier = Modifier.testTag("manual-message")) }
    }
}
