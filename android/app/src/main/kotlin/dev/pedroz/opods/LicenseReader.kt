package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun licenseTitle(file: String) = when (file) {
    "LICENSE" -> "OPods · GPL-3.0"
    "android.txt" -> "Android · Compose · Miuix"
    "prismui.txt" -> "PrismUI"
    "filament.txt" -> "Filament"
    "rust.txt" -> "Rust"
    else -> file.ifBlank { Page.LicenseText.title }
}

@Composable internal fun LicenseReader(file: String, top: Dp, bottom: Dp, scroll: Modifier) = key(file) {
    val assets = LocalContext.current.assets
    val blocks by produceState<List<String>?>(null, file) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open("licenses/$file").bufferedReader().useLines { lines ->
                    lines.chunked(32) { it.joinToString("\n") }.toList()
                }
            } catch (_: IOException) {
                emptyList()
            }
        }
    }
    // Measure only visible blocks of the longer notices. Each document has its own scroll state.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val document = blocks
        when {
            document == null -> kit.Progress(modifier = Modifier.padding(top = top + 24.dp))
            document.isEmpty() -> Box(Modifier.padding(top = top)) {
                Hint(tr("无法读取许可正文", "Unable to open the license"))
            }
            else -> SelectionContainer {
                LazyColumn(
                    Modifier.widthIn(max = 600.dp).fillMaxSize().then(scroll),
                    contentPadding = PaddingValues(start = 22.dp, top = top + 8.dp, end = 22.dp, bottom = bottom),
                ) {
                    items(document) { kit.Label(it, Modifier.fillMaxWidth(), size = 14) }
                }
            }
        }
    }
}
