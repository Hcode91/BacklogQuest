package com.backlogquest.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backlogquest.app.data.BacklogViewModel

/** Adds new games to [platform]'s list from JSON files, and shows or removes the ones you added. */
@Composable
fun GameListButtons(vm: BacklogViewModel, platform: String) {
    val mine = vm.gameLists[platform]
    var removing by remember(platform) { mutableStateOf(false) }
    var chosen by remember(platform) { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        chosen = uri
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelButton(
                if (vm.gameListBusy) "ADDING…" else "ADD JSON LIST",
                Modifier.weight(1f), enabled = !vm.gameListBusy,
            ) { picker.launch(arrayOf("*/*")) }
            if (mine != null) PixelButton("REMOVE", enabled = !vm.gameListBusy) { removing = true }
        }
        if (mine != null) Hint("You added ${"%,d".format(mine.count)} games from ${mine.file}.")
    }
    chosen?.let { uri ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            containerColor = BQ.Shell2,
            title = { Text("Add them to your wishlist too?", color = BQ.Ink, fontSize = 17.sp) },
            text = {
                Hint(
                    "New games go in the $platform list either way. The wishlist gets every game in the file, " +
                        "except ones already on it for $platform, ones you've removed from it, and ones in your games or history.",
                )
            },
            confirmButton = {
                TextButton(onClick = { chosen = null; vm.addGameList(platform, uri, wishlist = true) }) { Text("LIST + WISHLIST", color = BQ.B) }
            },
            dismissButton = {
                TextButton(onClick = { chosen = null; vm.addGameList(platform, uri, wishlist = false) }) { Text("LIST ONLY", color = BQ.Muted) }
            },
        )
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
