package com.larpgps.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.larpgps.app.BuildConfig

/** Where the project lives, and the licence texts that are part of the app, so they can be read offline. */
object OpenSource {
    const val SOURCE = "https://github.com/${BuildConfig.GITHUB_REPO}"
    const val BUG = "$SOURCE/issues/new?template=bug_report.yml"
    const val IDEA = "$SOURCE/issues/new?template=feature_request.yml"
    const val CONTRIBUTE = "$SOURCE/blob/main/CONTRIBUTING.md"

    /** Page title to file in assets/licenses. */
    val TEXTS = linkedMapOf(
        "Larp GPS: MIT License" to "larp-gps",
        "MapLibre Native and its components" to "maplibre-native",
        "MapLibre Gestures: BSD 2-Clause" to "maplibre-gestures",
        "Protocol Buffers: BSD 3-Clause" to "protobuf",
        "Apache License 2.0" to "apache-2.0",
    )
}

@Composable
fun OpenSourceSection(open: (String) -> Unit) {
    val context = LocalContext.current
    Section("Open source") {
        LinkRow("View source code", "On GitHub") { Device.openPage(context, OpenSource.SOURCE) }
        LinkRow("Software licences") { open("Software licences") }
        LinkRow("Third-party acknowledgements") { open("Third-party acknowledgements") }
        LinkRow("Report an issue", "On GitHub, needs an account there") { Device.openPage(context, OpenSource.BUG) }
        LinkRow("Suggest a feature", "On GitHub, needs an account there") { Device.openPage(context, OpenSource.IDEA) }
        LinkRow("Contribute on GitHub") { Device.openPage(context, OpenSource.CONTRIBUTE) }
        LinkRow("Privacy policy") { open("Privacy policy") }
    }
}

@Composable
fun LicencesPage(open: (String) -> Unit) {
    Text("You may use, change and share Larp GPS under the MIT License. The libraries inside it keep their own licences.",
        Modifier.padding(6.dp, 8.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
    Section("") { OpenSource.TEXTS.keys.forEach { title -> LinkRow(title) { open(title) } } }
}

@Composable
fun LicenceText(file: String) {
    val assets = LocalContext.current.assets
    val parts = remember(file) {
        // One text per component: a single one of this length is slow to lay out.
        assets.open("licenses/$file.txt").bufferedReader().use { it.readText() }.split(Regex("\n(?=### )"))
    }
    Column { parts.forEach { Text(it, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall) } }
}
