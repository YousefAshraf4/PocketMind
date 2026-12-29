package com.pocketmind.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.pocketmind.app.ModelState
import com.pocketmind.core.DeviceSpecs
import com.pocketmind.core.Fit
import com.pocketmind.core.ModelSpec
import com.pocketmind.core.Recommendation
import com.pocketmind.core.gb
import java.util.Locale

class ModelActions(
    val download: (ModelSpec, Boolean) -> Unit = { _, _ -> },
    val cancel: (ModelSpec) -> Unit = {},
    val delete: (ModelSpec) -> Unit = {},
    val use: (ModelSpec) -> Unit = {},
    val import: (ModelSpec) -> Unit = {},
)

/** Shows what this phone can handle and lets the user pick any model that fits. */
@Composable
fun ModelsList(device: DeviceSpecs, options: List<Recommendation>, states: Map<String, ModelState>, chosen: String?, actions: ModelActions) {
    var mobileData by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassCard {
            Say(device.tier.label, style = Look.cardTitle)
            val speed = device.maxCpuGhz?.let { String.format(Locale.US, ", %.1f GHz processor", it) }.orEmpty()
            Say("${device.name}. ${device.ramGb} GB memory$speed, ${gb(device.freeStorageBytes)} free.", Modifier.padding(top = 4.dp), Look.label, Look.inkSoft)
            if (options.none { it.fit == Fit.RECOMMENDED }) {
                Say(
                    if (options.any { "free storage" in it.reason }) "Free up some storage to install a model." else "This phone doesn't have enough memory to run an AI model by itself.",
                    Modifier.padding(top = 10.dp),
                )
            }
        }
        options.asReversed().sortedBy { it.fit }.forEach { ModelCard(it, states[it.model.id] ?: ModelState.Missing, it.model.id == chosen, mobileData, actions) }
        GlassCard {
            SwitchRow("Use mobile data", "Models are large. Leave this off to download on Wi-Fi only.", mobileData) { mobileData = it }
        }
    }
}

@Composable
private fun ModelCard(option: Recommendation, state: ModelState, chosen: Boolean, mobileData: Boolean, actions: ModelActions) = GlassCard {
    val model = option.model
    val supported = option.fit != Fit.UNSUPPORTED
    Row(verticalAlignment = Alignment.CenterVertically) {
        Say(model.name, Modifier.weight(1f), Look.cardTitle)
        Box(Modifier.size(9.dp).clip(Look.round).background(Look.mind))
        Say(gb(model.sizeBytes), Modifier.padding(start = 7.dp), Look.label, Look.inkSoft)
    }
    Say(option.reason, Modifier.padding(top = 4.dp), Look.label, if (option.fit == Fit.RECOMMENDED) Look.action else Look.inkSoft)
    Say(model.pitch, Modifier.padding(top = 10.dp))
    Say(if (model.worksInApps) "Can work inside other apps for you" else "Chat and phone actions only. Too small to work inside other apps", Modifier.padding(top = 6.dp), Look.label, Look.inkSoft)
    Say("${model.maker}, ${model.license}", Modifier.padding(top = 2.dp), Look.label, Look.inkSoft)

    val row = Modifier.padding(top = 14.dp).fillMaxWidth()
    when (state) {
        is ModelState.Downloading -> {
            val part = (state.done.toFloat() / state.total.coerceAtLeast(1)).coerceIn(0f, 1f)
            Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(6.dp).clip(Look.round).background(Look.ink.copy(alpha = 0.12f))) {
                Box(Modifier.fillMaxWidth(part).height(6.dp).background(Look.action))
            }
            Row(row, verticalAlignment = Alignment.CenterVertically) {
                Say(state.note ?: "${gb(state.done)} of ${gb(state.total)}", Modifier.weight(1f), Look.label, Look.inkSoft)
                QuietButton("Cancel") { actions.cancel(model) }
            }
        }
        ModelState.Checking -> Say("Checking the file", row, Look.label, Look.inkSoft)
        ModelState.Ready -> Row(row, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MainButton(if (chosen) "In use" else "Use this model", Modifier.weight(1f), enabled = !chosen && supported) { actions.use(model) }
            QuietButton("Delete") { actions.delete(model) }
        }
        is ModelState.Failed, ModelState.Missing -> {
            if (state is ModelState.Failed) Say(state.reason, Modifier.padding(top = 10.dp), Look.label)
            Row(row, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (option.fit == Fit.RECOMMENDED) MainButton("Download", Modifier.weight(1f)) { actions.download(model, mobileData) }
                else QuietButton("Download", Modifier.weight(1f), enabled = supported) { actions.download(model, mobileData) }
                QuietButton("Use a file", enabled = supported) { actions.import(model) }
            }
        }
    }
}
