package com.barryflood.migranetracker

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Hide diary content from the app switcher and screenshots.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            // Calm, dim theme with high-contrast text.
            MaterialTheme(colorScheme = darkColorScheme(background = Color(0xFF101214), surface = Color(0xFF16191C), primary = Color(0xFF9CC9FF))) {
                App()
            }
        }
    }
}

private enum class Tab(val label: String) { Today("Today"), Diary("Diary"), Patterns("Patterns"), Reports("Reports"), Settings("Settings") }

@Composable
fun App(vm: DiaryViewModel = viewModel()) {
    var tab by remember { mutableStateOf(Tab.Today) }
    Scaffold(bottomBar = {
        NavigationBar { Tab.entries.forEach { t -> NavigationBarItem(selected = tab == t, onClick = { tab = t }, icon = {}, label = { Text(t.label) }) } }
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            vm.revision // recompose on save
            when (tab) {
                Tab.Today -> Today(vm)
                Tab.Diary -> vm.timeline().ifEmpty { listOf("Nothing logged yet.") }.forEach { Text(it) }
                Tab.Patterns, Tab.Reports -> vm.monthSummary().forEach { Text(it) }
                Tab.Settings -> Text("Account, subscription, free days remaining, privacy, delete account and (for staff) Administration live here.")
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Today(vm: DiaryViewModel) {
    var picking by remember { mutableStateOf(false) }
    val open = vm.openEpisode
    vm.lastSaved?.let { Row { Text("$it · saved on this phone", Modifier.weight(1f)); TextButton(onClick = vm::undo) { Text("Undo") } } }

    if (open != null) {
        Text("${open.kind.name.lowercase().replaceFirstChar(Char::uppercase)} in progress", style = MaterialTheme.typography.headlineSmall)
        if (vm.linkOffer.isNotEmpty()) {
            Text("Link your ${vm.linkOffer.size} earlier symptom(s)?")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = vm::linkAll) { Text("Link") }
                OutlinedButton(onClick = vm::leaveSeparate) { Text("Leave separate") }
            }
        }
        Big("End", onClick = vm::end)
        if (open.kind != com.barryflood.migrane.core.EpisodeKind.MIGRAINE) Big("Migraine now", onClick = vm::migraineNow)
    } else {
        Big("Log symptoms") { picking = !picking }
        if (picking) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            vm.favourites.forEach { (code, label) -> OutlinedButton(onClick = { vm.logSymptom(code, label) }, Modifier.heightIn(min = 48.dp)) { Text(label) } }
        }
        Big("I have a headache", onClick = vm::headache)
        Big("Migraine now", onClick = vm::migraineNow)
    }
    Text("More: Log medicine · Possible trigger · Daily check-in · Log earlier · Help", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
}

@Composable
private fun Big(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) { Text(label, style = MaterialTheme.typography.titleMedium) }
}
