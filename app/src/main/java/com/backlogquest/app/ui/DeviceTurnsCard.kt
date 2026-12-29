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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.Device
import com.backlogquest.app.data.DeviceTurns
import com.backlogquest.app.data.Turn
import com.backlogquest.app.data.deviceName
import com.backlogquest.app.data.parkGame
import com.backlogquest.app.data.sinceText
import com.backlogquest.app.data.tick
import com.backlogquest.app.data.today

private fun BacklogViewModel.turns(change: (DeviceTurns) -> DeviceTurns) = update { it.copy(turns = change(it.turns)) }

/** This week's device, the game parked on it, and a button for when you've had your session. */
@Composable
fun DeviceTurnsCard(vm: BacklogViewModel, sources: List<Device>, emulators: List<Device>, onEdit: (String) -> Unit) {
    val s = vm.state
    val turns = s.turns
    LaunchedEffect(vm.loaded, turns.out == null) {
        if (vm.loaded && vm.state.turns.out == null) vm.update { it.copy(turns = DeviceTurns.setUp(it)) }
    }
    if (!vm.loaded || turns.out == null) return
    val now = today()
    val order = turns.order(s.devices)
    var all by remember { mutableStateOf(false) }
    var parking by remember { mutableStateOf<Device?>(null) }

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("THIS WEEK'S DEVICE", Modifier.weight(1f))
            LinkText("ALL DEVICES ›") { all = true }
        }
        val next = order.firstOrNull()
        if (next == null) {
            Hint("No devices are taking turns. Choose some under All devices.")
        } else if (turns.isDone(s.devices, now)) {
            Text("✓ ${deviceName(s, turns.doneDevice)} is done", color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Hint(if (order.size > 1) "Play whatever you like. ${next.name} is next, from Monday." else "Play whatever you like until Monday.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelButton("DO ANOTHER NOW", Modifier.weight(1f)) { vm.turns { it.another() } }
                PixelButton("UNDO") { vm.turns { it.undo() } }
            }
        } else {
            val game = turns.gameOn(s, next.id)
            Text(next.name, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 24.sp)
            if (game != null) Text(
                "▶ ${game.title}", Modifier.clickable { onEdit(game.id) },
                color = BQ.B, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Hint((if (game == null) "No game on it yet. " else "") + "Last used: ${sinceText(turns.used[next.id].orEmpty(), now)}. One 30-minute session counts.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelButton("DONE", Modifier.weight(1f), kind = BtnKind.A) {
                    val t = tick(vm.state, Turn.DEVICE, next.id, sources, emulators, today())
                    vm.update { t.state }
                    vm.showToast("${next.name.uppercase()} DONE\n" + t.text(Turn.DEVICE))
                }
                PixelButton(if (game == null) "PICK A GAME" else "CHANGE GAME", Modifier.weight(1f), kind = if (game == null) BtnKind.B else BtnKind.PLAIN) { parking = next }
            }
        }
    }
    if (all) AllDevices(vm, onPark = { parking = it }) { all = false }
    parking?.let { d -> ParkSheet(vm, d) { parking = null } }
}

@Composable
internal fun LinkText(text: String, onClick: () -> Unit) {
    Text(
        text, Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp),
        color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 12.sp,
    )
}

/** Every device: when it was last used, its game, and whether it takes turns. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllDevices(vm: BacklogViewModel, onPark: (Device) -> Unit, onDismiss: () -> Unit) {
    val s = vm.state
    val turns = s.turns
    val now = today()
    val order = turns.order(s.devices)
    val resting = s.devices.filter { it.id in turns.out.orEmpty() }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BQ.Shell2, contentColor = BQ.Ink,
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                SectionTitle("TAKING TURNS")
                Hint("The one you've gone longest without comes next. Nothing piles up if you miss a week.")
            }
            items(order, key = { it.id }) { d ->
                Tile(Modifier.fillMaxWidth()) {
                    Text(d.name, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Hint("Last used: ${sinceText(turns.used[d.id].orEmpty(), now)} · " + (turns.gameOn(s, d.id)?.title ?: "no game yet"))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinkText("GAME") { onPark(d) }
                        LinkText("USED TODAY") { vm.turns { it.copy(used = it.used + (d.id to today()), chosen = if (it.chosen == d.id) "" else it.chosen) } }
                        if (d.id != order.first().id) LinkText("MAKE NEXT") { vm.turns { it.copy(chosen = d.id) } }
                        LinkText("REST") { vm.turns { it.copy(out = it.out.orEmpty() + d.id, chosen = if (it.chosen == d.id) "" else it.chosen) } }
                    }
                }
            }
            if (resting.isNotEmpty()) item { SectionTitle("NOT TAKING TURNS", Modifier.padding(top = 8.dp)) }
            items(resting, key = { it.id }) { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.name, Modifier.weight(1f), color = BQ.Muted, fontSize = 15.sp)
                    LinkText("ADD") { vm.turns { it.copy(out = it.out.orEmpty() - d.id) } }
                }
            }
            item { Hint("Add or rename devices in Setup → Devices.") }
            item { PixelButton("CLOSE", onClick = onDismiss) }
        }
    }
}

/** Choose the game to keep on a device, so there's nothing to decide when its turn comes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParkSheet(vm: BacklogViewModel, device: Device, onDismiss: () -> Unit) {
    val s = vm.state
    var everything by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    val q = search.trim()
    val games = remember(s.games, everything, q) {
        s.games.filter {
            (it.status == "backlog" || it.status == "playing" && it.device == device.id) &&
                (everything || it.device == device.id) && (q.isEmpty() || it.title.contains(q, ignoreCase = true))
        }.sortedWith(compareBy({ it.status != "playing" }, { it.title.lowercase() }))
    }
    var rolled by remember { mutableStateOf<String?>(null) }
    val pick = games.firstOrNull { it.id == rolled }
    fun park(id: String) {
        val g = s.games.firstOrNull { it.id == id } ?: return
        vm.update { parkGame(it, device.id, g) }
        vm.showToast("ON ${device.name.uppercase()}\n${g.title}")
        onDismiss()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BQ.Shell2, contentColor = BQ.Ink,
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("GAME FOR ${device.name.uppercase()}")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TabChip("On this device", !everything) { everything = false }
                        TabChip("Whole backlog", everything) { everything = true }
                    }
                    if (everything) Hint("Picking a game from another device moves it to ${device.name}.")
                    OutlinedTextField(
                        value = search, onValueChange = { search = it }, label = { Text("Search") }, singleLine = true,
                        colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                    )
                    if (games.size > 1) PixelButton(if (pick == null) "RANDOM GAME" else "ANOTHER", Modifier.fillMaxWidth(), kind = BtnKind.B) {
                        rolled = games.filter { it.id != rolled }.random().id
                    }
                    if (pick != null) Tile(Modifier.fillMaxWidth()) {
                        Text(pick.title, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        PixelButton("USE THIS ONE", Modifier.fillMaxWidth(), kind = BtnKind.A) { park(pick.id) }
                    }
                }
            }
            if (games.isEmpty()) item {
                Hint(if (q.isNotEmpty()) "Nothing matches." else if (everything) "Your backlog is empty." else "No backlog games on ${device.name}. Try Whole backlog.")
            }
            items(games.take(100), key = { it.id }) { g ->
                Tile(Modifier.fillMaxWidth(), onClick = { park(g.id) }, padding = 10.dp) {
                    Text(g.title, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Hint(if (g.status == "playing") "Playing now" else g.platform.ifBlank { deviceName(s, g.device) })
                }
            }
            if (games.size > 100) item { Hint("Showing 100 of ${games.size}. Search to narrow it down.") }
            item { PixelButton("CLOSE", onClick = onDismiss) }
        }
    }
}
