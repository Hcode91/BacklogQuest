package com.backlogquest.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.Mega
import com.backlogquest.app.data.MegaFolder
import com.backlogquest.app.data.MegaSorter
import com.backlogquest.app.data.fmtDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Add the games in a MEGA folder as a source, from the folder's link. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MegaSheet(vm: BacklogViewModel, start: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf(start) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    var read by remember { mutableStateOf<BacklogViewModel.MegaRead?>(null) }
    // What you've changed: whether a file's a game, and its platform.
    val ticks = remember { mutableStateMapOf<String, Boolean>() }
    val platforms = remember { mutableStateMapOf<String, String>() }
    var show by remember { mutableStateOf("maybe") }
    var search by remember { mutableStateOf("") }
    var changing by remember { mutableStateOf<MegaSorter.Found?>(null) }
    var forgetting by remember { mutableStateOf<MegaFolder?>(null) }

    fun ticked(f: MegaSorter.Found) = ticks[f.id] ?: f.sure
    fun platformOf(f: MegaSorter.Found) = platforms[f.id] ?: f.platform

    fun go(from: String) {
        if (busy) return
        link = from
        busy = true
        problem = ""
        read = null
        ticks.clear()
        platforms.clear()
        scope.launch {
            try {
                read = vm.readMega(from).also { r ->
                    show = if (r.found.any { it.sure }) "sure" else "maybe"
                    // A folder read before keeps your choices.
                    r.before?.let { b ->
                        b.rejected.forEach { ticks[it] = false }
                        b.games.forEach { ticks[it.id] = true; platforms[it.id] = it.platform }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Mega.MegaError) {
                problem = e.message.orEmpty()
            } catch (e: Exception) {
                problem = "MEGA couldn't be reached. Check your connection and try again."
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) { if (Mega.link(start) != null) go(start) }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BQ.Shell2, contentColor = BQ.Ink,
    ) {
        val r = read
        val q = search.trim()
        val shown = r?.found.orEmpty().filter { (if (show == "sure") it.sure else !it.sure) && (q.isEmpty() || it.title.contains(q, true) || it.path.contains(q, true)) }
        val chosen = r?.found.orEmpty().filter { ticked(it) }
        val newOnes = remember(r, ticks.toMap(), platforms.toMap()) {
            chosen.map { platformOf(it) }.filter { it.isNotBlank() }.distinct().map(vm::resolvePlatform).filter { it.isNew }.map { it.name }.distinct()
        }
        val missing = chosen.count { platformOf(it).isBlank() }
        LazyColumn(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("MEGA FOLDER")
                    Hint(
                        "In MEGA, open a folder's menu, choose Share link (or Get link), copy it and paste it here. It needs the key, the part " +
                            "after the #. Only file names are read; nothing is downloaded.",
                    )
                    OutlinedTextField(
                        value = link, onValueChange = { link = it }, label = { Text("Folder link") }, singleLine = true,
                        colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                    )
                    PixelButton(if (busy) "READING…" else "READ FOLDER", kind = BtnKind.B, enabled = !busy && link.isNotBlank()) {
                        if (Mega.link(link) == null) problem = "That isn't a whole MEGA folder link. It looks like mega.nz/folder/… with a # and a key after it."
                        else go(link)
                    }
                    if (problem.isNotBlank()) Text(problem, color = BQ.CoolFg, fontSize = 13.sp)
                }
            }
            if (r == null) {
                if (vm.megaFolders.isNotEmpty() && !busy) {
                    item { SectionTitle("YOUR FOLDERS") }
                    items(vm.megaFolders, key = { it.link }) { f ->
                        Tile(Modifier.fillMaxWidth()) {
                            Text(f.name, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Hint("${"%,d".format(f.games.size)} game${if (f.games.size == 1) "" else "s"} · read ${fmtDate(f.at)}")
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                LinkText("READ AGAIN") { go(f.link) }
                                LinkText("REMOVE") { forgetting = f }
                            }
                        }
                    }
                }
            } else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Hint("${"%,d".format(r.files)} files in ${r.name}. ${"%,d".format(r.found.size)} could be games; the rest were left out.")
                        ChipRow(
                            listOf(
                                "sure" to "Games ${"%,d".format(r.found.count { it.sure })}",
                                "maybe" to "Not sure ${"%,d".format(r.found.count { !it.sure })}",
                            ),
                            show,
                        ) { show = it }
                        if (show == "maybe") Hint("Tick the ones that are games. Tap a platform to set it.")
                        OutlinedTextField(
                            value = search, onValueChange = { search = it }, label = { Text("Find a file") }, singleLine = true,
                            colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TabChip("Tick all shown", false) { shown.forEach { ticks[it.id] = true } }
                            TabChip("Untick all shown", false) { shown.forEach { ticks[it.id] = false } }
                        }
                        if (missing > 0) Text(
                            "${"%,d".format(missing)} ticked without a platform won't be added yet.", color = BQ.CoolFg, fontSize = 13.sp,
                        )
                        if (newOnes.isNotEmpty()) Hint("New platforms that will be added: ${newOnes.joinToString(", ")}.")
                        PixelButton("ADD ${"%,d".format(chosen.size - missing)} GAMES", Modifier.fillMaxWidth(), kind = BtnKind.A, enabled = chosen.size > missing) {
                            vm.addMega(r, chosen.map { Triple(it.id, it.title, platformOf(it)) })
                            onDismiss()
                        }
                    }
                }
                items(shown, key = { it.id }) { f ->
                    Row(Modifier.fillMaxWidth().clickable { ticks[f.id] = !ticked(f) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (ticked(f)) "☑" else "☐", Modifier.padding(end = 10.dp), color = if (ticked(f)) BQ.B else BQ.Muted, fontSize = 20.sp)
                        Column(Modifier.weight(1f)) {
                            Text(f.title, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(f.path, color = BQ.Muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            LinkText(platformOf(f).ifBlank { "SET PLATFORM" }) { changing = f }
                        }
                    }
                }
            }
            item { PixelButton("CLOSE", onClick = onDismiss) }
        }
    }

    changing?.let { f ->
        var text by remember(f) { mutableStateOf(platformOf(f)) }
        val to = text.takeIf { it.isNotBlank() }?.let(vm::resolvePlatform)
        // Often everything in the same folder is for the same system.
        val folder = f.path.substringBeforeLast(" / ", "")
        val alike = read?.found.orEmpty().filter { it.path.substringBeforeLast(" / ", "") == folder && platformOf(it).isBlank() }
        AlertDialog(
            onDismissRequest = { changing = null },
            containerColor = BQ.Shell2,
            title = { Text(f.title, color = BQ.Ink, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, label = { Text("Platform") }, singleLine = true,
                        colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                    )
                    Hint(if (to == null) "Such as PS2 or DOS." else if (to.isNew) "New: ${to.name} will be added to your platforms." else to.name)
                    if (alike.size > 1 && to != null) LinkText("USE FOR ALL ${alike.size} WITHOUT ONE IN THIS FOLDER") {
                        alike.forEach { platforms[it.id] = to.name }
                        platforms[f.id] = to.name
                        changing = null
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { to?.let { platforms[f.id] = it.name; ticks[f.id] = true }; changing = null }, enabled = to != null) { Text("SET", color = if (to != null) BQ.B else BQ.Muted) }
            },
            dismissButton = { TextButton(onClick = { changing = null }) { Text("CANCEL", color = BQ.Muted) } },
        )
    }
    forgetting?.let { f ->
        AlertDialog(
            onDismissRequest = { forgetting = null },
            containerColor = BQ.Shell2,
            title = { Text("Remove ${f.name}?", color = BQ.Ink, fontSize = 17.sp) },
            text = { Hint("Its games come off the MEGA source. Nothing changes in MEGA, and games you've started stay.") },
            confirmButton = { TextButton(onClick = { vm.removeMega(f); forgetting = null }) { Text("REMOVE", color = BQ.A) } },
            dismissButton = { TextButton(onClick = { forgetting = null }) { Text("CANCEL", color = BQ.Muted) } },
        )
    }
}
