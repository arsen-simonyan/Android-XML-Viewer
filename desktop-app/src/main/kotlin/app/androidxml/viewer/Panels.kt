package app.androidxml.viewer

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidxml.viewer.layout.ANDROID_API
import app.androidxml.viewer.layout.ComponentState
import app.androidxml.viewer.layout.LayoutOptions
import app.androidxml.viewer.layout.PreviewDevice
import app.androidxml.viewer.layout.deviceProfiles
import app.androidxml.viewer.layout.previewDensityRange
import app.androidxml.viewer.xml.ValueRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val xmlTokens = Regex("""<!--.*?-->|<[/?!]?[\w:.-]+|/?>|[\w:.-]+(?=\s*=)|"[^"]*"|'[^']*'""")
private val region = Regex("[a-zA-Z]{2,3}(?:[-+][a-zA-Z0-9]{2,8})*")

@Composable
fun SourcePanel(source: String, search: String, searchChanged: (String) -> Unit, modifier: Modifier) {
    var lines by remember { mutableStateOf(emptyList<String>()) }
    var matches by remember { mutableStateOf(emptyList<Int>()) }
    var selected by remember(source, search) { mutableStateOf(0) }
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(source, search) {
        val result = withContext(Dispatchers.Default) {
            val split = source.lineSequence().toList()
            split to if (search.isBlank()) emptyList() else split.indices.filter { split[it].contains(search, ignoreCase = true) }
        }
        lines = result.first
        matches = result.second
        matches.firstOrNull()?.let { scroll.scrollToItem(it) }
    }
    fun navigate(delta: Int) {
        if (matches.isEmpty()) return
        selected = Math.floorMod(selected + delta, matches.size)
        scope.launch { scroll.scrollToItem(matches[selected]) }
    }
    Surface(modifier) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(search, searchChanged, Modifier.weight(1f), label = { Text("Find in XML") }, singleLine = true)
                TextButton(onClick = { navigate(-1) }, enabled = matches.isNotEmpty(), modifier = Modifier.width(38.dp)) { Text("↑") }
                TextButton(onClick = { navigate(1) }, enabled = matches.isNotEmpty(), modifier = Modifier.width(38.dp)) { Text("↓") }
            }
            if (search.isNotBlank()) Text(
                if (matches.isEmpty()) "No matches" else "${selected + 1} / ${matches.size} matching lines",
                Modifier.padding(start = 12.dp, bottom = 4.dp), fontSize = 11.sp,
            )
            Divider()
            Box(Modifier.fillMaxSize()) {
                SelectionContainer(Modifier.fillMaxSize().padding(end = 12.dp)) {
                    LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(vertical = 6.dp)) {
                        itemsIndexed(lines) { index, line ->
                            val light = MaterialTheme.colors.isLight
                            val tag = MaterialTheme.colors.primary
                            val attribute = if (light) Color(0xff7a4389) else Color(0xffd2aaff)
                            val value = if (light) Color(0xff36653c) else Color(0xffa5d8a9)
                            val match = if (light) Color(0xffffe398) else Color(0xff654d10)
                            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                                Text("${index + 1}", Modifier.width(56.dp).padding(start = 8.dp), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colors.onSurface.copy(alpha = .55f))
                                val text = remember(line, search, light) {
                                    buildAnnotatedString {
                                        append(line)
                                        xmlTokens.findAll(line).forEach { token ->
                                            val color = when {
                                                token.value.startsWith("<") || token.value.endsWith(">") -> tag
                                                token.value.startsWith('"') || token.value.startsWith('\'') -> value
                                                else -> attribute
                                            }
                                            addStyle(SpanStyle(color = color), token.range.first, token.range.last + 1)
                                        }
                                        if (search.isNotBlank()) {
                                            var position = line.indexOf(search, ignoreCase = true)
                                            while (position >= 0) {
                                                addStyle(SpanStyle(background = match), position, position + search.length)
                                                position = line.indexOf(search, position + search.length, ignoreCase = true)
                                            }
                                        }
                                    }
                                }
                                Text(text, Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                            }
                        }
                    }
                }
                VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.fillMaxHeight().align(Alignment.CenterEnd))
            }
        }
    }
}

@Composable
fun ValuesPanel(rows: List<ValueRow>) {
    Surface(Modifier.fillMaxSize()) {
        Column {
            Row(Modifier.fillMaxWidth().padding(12.dp)) {
                Text("Type", Modifier.weight(.9f), fontWeight = FontWeight.Medium)
                Text("Name", Modifier.weight(1.2f), fontWeight = FontWeight.Medium)
                Text("Value", Modifier.weight(1.6f), fontWeight = FontWeight.Medium)
            }
            Divider()
            SelectionContainer {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(rows) { item ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(item.type, Modifier.weight(.9f), fontSize = 13.sp)
                            Text(item.name, Modifier.weight(1.2f), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                            Row(Modifier.weight(1.6f), verticalAlignment = Alignment.CenterVertically) {
                                color(item.value)?.let {
                                    Box(Modifier.padding(end = 8.dp).size(19.dp).background(it))
                                }
                                Text(item.value, fontSize = 13.sp)
                            }
                        }
                        Divider()
                    }
                }
            }
        }
    }
}

private fun color(text: String): Color? {
    if (!text.startsWith('#')) return null
    val raw = text.drop(1)
    val argb = when (raw.length) {
        3 -> "ff" + raw.map { "$it$it" }.joinToString("")
        4 -> raw.map { "$it$it" }.joinToString("")
        6 -> "ff$raw"
        8 -> raw
        else -> return null
    }
    return argb.toLongOrNull(16)?.let { Color(it.toInt()) }
}

@Composable
fun PreviewSettings(initial: LayoutOptions, components: List<String>, close: () -> Unit, apply: (LayoutOptions) -> Unit) {
    val custom = "Custom Device"
    var profile by remember { mutableStateOf(deviceProfiles.entries.firstOrNull { it.value == initial.device }?.key ?: custom) }
    var width by remember { mutableStateOf(initial.device.width.toString()) }
    var height by remember { mutableStateOf(initial.device.height.toString()) }
    var dpiInput by remember { mutableStateOf(initial.device.dpi.toString()) }
    var sizeInDp by remember { mutableStateOf(false) }
    var tv by remember { mutableStateOf(initial.device.tv) }
    var landscape by remember { mutableStateOf(initial.landscape) }
    var dark by remember { mutableStateOf(initial.dark) }
    var projectTheme by remember { mutableStateOf(initial.projectTheme) }
    var locale by remember { mutableStateOf(initial.locale) }
    var fontScale by remember { mutableStateOf(initial.fontScale.toString()) }
    var rtl by remember { mutableStateOf(initial.rtl) }
    var component by remember { mutableStateOf(initial.component) }
    var state by remember { mutableStateOf(initial.state) }
    val dpi = dpiInput.toIntOrNull()?.takeIf { it in previewDensityRange }
    fun pixels(value: String): Int? = value.toIntOrNull()?.let { size ->
        if (sizeInDp) dpi?.let { (size.toLong() * it / 160).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt() } else size
    }
    val w = pixels(width)
    val h = pixels(height)
    val scale = fontScale.toFloatOrNull()
    val valid = w in 1..4096 && h in 1..4096 && dpi != null && scale != null && scale in .5f..3f &&
        (locale.isBlank() || region.matches(locale))
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Android Preview") },
        text = {
            Column(Modifier.width(460.dp).heightIn(max = 510.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice(profile, deviceProfiles.keys.toList() + custom, { it }) { selected ->
                        profile = selected
                        deviceProfiles[selected]?.let {
                            sizeInDp = false
                            width = it.width.toString()
                            height = it.height.toString()
                            dpiInput = it.dpi.toString()
                            tv = it.tv
                            landscape = it.width > it.height
                        }
                    }
                    Text("Android API $ANDROID_API", fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(width, { width = it; profile = custom }, Modifier.weight(1f), label = { Text("Width") }, singleLine = true)
                    OutlinedTextField(height, { height = it; profile = custom }, Modifier.weight(1f), label = { Text("Height") }, singleLine = true)
                    Choice(sizeInDp, listOf(false, true), { if (it) "dp" else "px" }) {
                        if (sizeInDp != it && w != null && h != null && dpi != null) {
                            width = (if (it) w * 160L / dpi else w).toString()
                            height = (if (it) h * 160L / dpi else h).toString()
                        }
                        sizeInDp = it
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(dpiInput, { dpiInput = it; profile = custom }, Modifier.width(110.dp),
                        label = { Text("Density (DPI)") }, singleLine = true, isError = dpi == null)
                    if (valid) {
                        val device = PreviewDevice(w!!, h!!, dpi).orient(landscape)
                        Text("${device.width} × ${device.height} px · ${device.width * 160 / dpi} × ${device.height * 160 / dpi} dp", fontSize = 12.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Choice(landscape, listOf(false, true), { if (it) "Landscape" else "Portrait" }) { landscape = it }
                    Choice(dark, listOf(false, true), { if (it) "Dark" else "Light" }) { dark = it }
                    Choice(rtl, listOf(false, true), { if (it) "RTL" else "LTR" }) { rtl = it }
                    Checkbox(tv, { tv = it; profile = custom })
                    Text("TV")
                }
                OutlinedTextField(projectTheme, { projectTheme = it }, Modifier.fillMaxWidth(), label = { Text("Project theme (optional)") },
                    placeholder = { Text("@style/Theme.App") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(locale, { locale = it }, Modifier.weight(1f), label = { Text("Locale") }, placeholder = { Text("hy-AM") }, singleLine = true)
                    OutlinedTextField(fontScale, { fontScale = it }, Modifier.weight(1f), label = { Text("Font scale") }, singleLine = true)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Component state", Modifier.weight(1f), fontSize = 13.sp)
                    Choice(state, ComponentState.entries, { it.name }) { state = it }
                }
                if (components.isNotEmpty()) {
                    Choice(component.coerceIn(components.indices), components.indices.toList(), { components[it] }) { component = it }
                }
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = {
                apply(LayoutOptions(PreviewDevice(w!!, h!!, dpi!!, tv), dark, projectTheme.trim(), locale.trim(), scale!!, rtl, landscape, state, component))
            }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun <T> Choice(selected: T, items: List<T>, label: (T) -> String, choose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text(label(selected) + " ▾", maxLines = 1) }
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            for (item in items) DropdownMenuItem(onClick = { open = false; choose(item) }) { Text(label(item)) }
        }
    }
}

@Composable
fun ExportSettings(imageWidth: Int, imageHeight: Int, close: () -> Unit, export: (Int, Int, Boolean) -> Unit) {
    var width by remember { mutableStateOf(imageWidth.toString()) }
    var height by remember { mutableStateOf(imageHeight.toString()) }
    var transparent by remember { mutableStateOf(true) }
    val pixelWidth = width.toIntOrNull()
    val pixelHeight = height.toIntOrNull()
    val valid = pixelWidth in 1..8192 && pixelHeight in 1..8192 && pixelWidth!!.toLong() * pixelHeight!! <= 33_554_432
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Export PNG") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(width, { width = it }, Modifier.weight(1f), label = { Text("Width (px)") }, singleLine = true)
                    OutlinedTextField(height, { height = it }, Modifier.weight(1f), label = { Text("Height (px)") }, singleLine = true)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(transparent, { transparent = it })
                    Text("Transparent background")
                }
            }
        },
        confirmButton = { Button(enabled = valid, onClick = { export(pixelWidth!!, pixelHeight!!, transparent) }) { Text("Save…") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}
