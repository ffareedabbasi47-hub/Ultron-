package com.ultron.ai.ui.features

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ultron.ai.domain.home.HomeSwitch
import com.ultron.ai.ui.LocalContainer
import com.ultron.ai.ui.components.GlassCard
import com.ultron.ai.ui.components.LabeledField
import com.ultron.ai.ui.components.ScreenHeader
import com.ultron.ai.ui.components.SectionLabel
import com.ultron.ai.ui.theme.UltronColors
import kotlinx.coroutines.launch

/** ULTRON Home: name the 4 relays of the ESP32 Maya Home box, switch them by hand, and ULTRON can switch them by voice/chat. */
@Composable
fun HomeControlScreen(onBack: () -> Unit) {
    val home = LocalContainer.current.home
    val scope = rememberCoroutineScope()
    val saved by home.switches.collectAsState()
    val states by home.states.collectAsState()
    val names = remember { mutableStateOf(List(4) { i -> saved.firstOrNull { it.relay == i + 1 }?.name.orEmpty() }) }
    var host by remember { mutableStateOf(home.host) }
    var pw by remember { mutableStateOf(home.password) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun run(block: suspend () -> com.ultron.ai.platform.home.HomeResult) {
        if (busy) return
        busy = true
        scope.launch { val r = block(); status = if (r.ok) "Box se jawab mila." else r.message; busy = false }
    }
    LaunchedEffect(Unit) { if (home.password.isNotEmpty() && saved.isNotEmpty()) run { home.refresh() } }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        ScreenHeader("ULTRON Home", onBack)
        Text(
            "Phone ko ESP32 ke Wi-Fi (Maya-Home) se jodo. Mobile data on rakho taaki ULTRON/Gemini bhi chale.",
            style = MaterialTheme.typography.bodySmall, color = UltronColors.TextLo,
        )

        SectionLabel("Box connection")
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LabeledField(host, { host = it }, "Box address (default 192.168.4.1)")
                LabeledField(pw, { pw = it }, "Box password", visualTransformation = PasswordVisualTransformation())
                Button(onClick = { home.host = host; home.password = pw; host = home.host; run { home.refresh() } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) "Ruko…" else "Save + connect check")
                }
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = UltronColors.Gold) }
            }
        }

        SectionLabel("Switch ke naam")
        for (i in 0 until 4) {
            val relay = i + 1
            val isSaved = saved.any { it.relay == relay }
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledField(names.value[i], { v -> names.value = names.value.toMutableList().also { it[i] = v.take(24) } }, "Switch $relay ka naam (jaise Fan, Light)", Modifier.weight(1f))
                    val on = states[relay] == true
                    Switch(checked = on, enabled = isSaved && !busy, onCheckedChange = { v -> run { home.set(relay, v) } })
                }
            }
        }
        Button(
            onClick = { home.saveSwitches(names.value.mapIndexedNotNull { i, n -> n.trim().takeIf { it.isNotEmpty() }?.let { HomeSwitch(it, i + 1) } }); status = "Naam save ho gaye. Ab ULTRON se bolo: \"fan on kar do\"." },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Naam save karo") }
        Text("Switch tab chalega jab naam save ho aur box connect ho. State box ke asli jawab se dikhti hai.", style = MaterialTheme.typography.labelSmall, color = UltronColors.TextLo, modifier = Modifier.padding(top = 4.dp))

        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { run { home.setAll(true) } }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Sab ON") }
            OutlinedButton(onClick = { run { home.setAll(false) } }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Sab OFF") }
            OutlinedButton(onClick = { run { home.refresh() } }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Refresh") }
        }
        Spacer(Modifier.height(24.dp))
    }
}
