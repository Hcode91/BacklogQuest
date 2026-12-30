package com.backlogquest.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.GameLists
import kotlinx.coroutines.launch

/** Adds new games to [platform]'s list from JSON files, and shows or removes the ones you added. */
@Composable
fun GameListButtons(vm: BacklogViewModel, platform: String) {
    val mine = vm.gameLists[platform]
    var removing by remember(platform) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AddJsonLists(vm, platform, Modifier.weight(1f))
            if (mine != null) PixelButton("REMOVE", enabled = !vm.gameListBusy) { removing = true }
        }
        if (mine != null) Hint("You added ${"%,d".format(mine.count)} games from ${mine.file}.")
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        containerColor = BQ.Shell2,
        title = { Text("Remove the games you added to $platform?", color = BQ.Ink, fontSize = 17.sp) },
        text = { Hint("This takes out everything added from JSON files; the built-in list stays. Games you've already added to your backlog or wishlist stay too.") },
        confirmButton = { TextButton(onClick = { removing = false; vm.removeGameList(platform) }) { Text("REMOVE", color = BQ.A) } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("CANCEL", color = BQ.Muted) } },
    )
}

/**
 * Adds games from JSON files, to the platform in each file's name ("All_Nuon_Games_December_2026.json" is for
 * Nuon), or [platform] when there isn't one. You see where each one is going first, and can change it.
 */
@Composable
fun AddJsonLists(vm: BacklogViewModel, platform: String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<BacklogViewModel.ListFile>>(emptyList()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { files = vm.listFiles(uris, platform) }
    }
    PixelButton(
        if (vm.gameListBusy) "ADDING…" else if (platform.isEmpty()) "ADD JSON LISTS" else "ADD JSON LIST",
        modifier, enabled = !vm.gameListBusy,
    ) { picker.launch(arrayOf("*/*")) }
    if (files.isEmpty()) return

    val names = remember(files) { mutableStateListOf<String>().apply { files.forEach { add(it.platform) } } }
    var split by remember(files) { mutableStateOf(true) }
    fun add(wishlist: Boolean) {
        vm.addGameLists(files.mapIndexed { i, f -> BacklogViewModel.ListFile(f.uri, f.name, names[i], split) }, wishlist)
        files = emptyList()
    }
    val ready = names.all { it.isNotBlank() }
    AlertDialog(
        onDismissRequest = { files = emptyList() },
        containerColor = BQ.Shell2,
        title = { Text(if (files.size == 1) "Add this list?" else "Add these ${files.size} lists?", color = BQ.Ink, fontSize = 17.sp) },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(files) { i, f ->
                    val to = remember(names[i], vm.state.platforms) { names[i].takeIf { it.isNotBlank() }?.let(vm::resolvePlatform) }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Hint(f.name)
                        OutlinedTextField(
                            value = names[i], onValueChange = { names[i] = it }, label = { Text("Platform") }, singleLine = true,
                            colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                        )
                        Hint(
                            when {
                                to == null -> "Type the platform these games are for."
                                to.isNew -> "New: ${to.name} will be added to your platforms."
                                else -> "Goes in your ${to.name} list."
                            },
                        )
                        if (to?.name == GameLists.WINDOWS) {
                            ToggleRow("Split by year", split) { split = it }
                            Hint(
                                if (split) "Games up to ${GameLists.LAST_9X_YEAR} go to ${GameLists.WINDOWS_9X}, for PocketFloppy. Newer ones, and ones with no year, go to ${GameLists.WINDOWS}."
                                else "Every game goes to ${GameLists.WINDOWS}.",
                            )
                        }
                    }
                }
                item { Hint("Only new games are added. The wishlist skips ones you have, ones already on it and ones you've removed from it.") }
            }
        },
        confirmButton = { TextButton(onClick = { add(true) }, enabled = ready) { Text("LIST + WISHLIST", color = if (ready) BQ.B else BQ.Muted) } },
        dismissButton = { TextButton(onClick = { add(false) }, enabled = ready) { Text("LIST ONLY", color = BQ.Muted) } },
    )
}
