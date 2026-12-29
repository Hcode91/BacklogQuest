package com.backlogquest.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.AppState
import com.backlogquest.app.data.Device
import com.backlogquest.app.data.DeviceTurns
import com.backlogquest.app.data.Game
import com.backlogquest.app.data.Turn
import com.backlogquest.app.data.deviceName
import com.backlogquest.app.data.pinned
import com.backlogquest.app.data.sinceText
import com.backlogquest.app.data.today

private fun Turn.of(s: AppState): DeviceTurns = if (this == Turn.SOURCE) s.sourceTurns else s.emuTurns
private fun Turn.set(s: AppState, t: DeviceTurns): AppState = if (this == Turn.SOURCE) s.copy(sourceTurns = t) else s.copy(emuTurns = t)

/**
 * This week's source or emulator, what you're playing from it, and a button for when you've had your session.
 * [taking] is all of them, [game] what you're playing from one, and [about] a line for one with no game yet.
 */
@Composable
fun TurnsCard(
    vm: BacklogViewModel, turn: Turn, taking: List<Device>,
    setUp: (AppState) -> DeviceTurns, game: DeviceTurns.(AppState, String) -> Game?, about: (String) -> String,
    tick: (String) -> Unit, onPick: (Device) -> Unit, onEdit: (String) -> Unit,
) {
    if (!vm.loaded || taking.isEmpty()) return
    val s = vm.state
    val turns = turn.of(s)
    fun change(with: (DeviceTurns) -> DeviceTurns) = vm.update { turn.set(it, with(turn.of(it))) }
    val pinned = turns.pinned(taking)
    LaunchedEffect(turns.out == null, turns.chosen, pinned.chosen) {
        val t = turn.of(vm.state)
        if (t.out == null) vm.update { turn.set(it, setUp(it).pinned(taking)) }
        else if (pinned.chosen != t.chosen) change { it.pinned(taking) }
    }
    if (turns.out == null) return
    val now = today()
    val next = turns.order(taking).firstOrNull()
    var all by remember { mutableStateOf(false) }

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("THIS WEEK'S ${turn.label.uppercase()}", Modifier.weight(1f))
            LinkText("ALL ${turn.label.uppercase()}S ›") { all = true }
        }
        if (next == null) {
            Hint("No ${turn.label}s are taking turns. Choose some under All ${turn.label}s.")
        } else if (turns.isDone(taking, now)) {
            Text("✓ ${taking.first { it.id == turns.doneDevice }.name} is done", color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Hint("${next.name} is next, from Monday.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelButton("DO ANOTHER NOW", Modifier.weight(1f)) { change { it.another() } }
                PixelButton("UNDO") { change { it.undo() } }
            }
        } else {
            val on = turns.game(s, next.id)
            Text(next.name, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 24.sp)
            if (on != null) Text(
                "▶ ${on.title} · ${deviceName(s, on.device)}", Modifier.clickable { onEdit(on.id) },
                color = BQ.B, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Hint(
                (if (on == null) about(next.id) else "") +
                    "Last played: ${sinceText(turns.used[next.id].orEmpty(), now)}.",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelButton("DONE", Modifier.weight(1f), kind = BtnKind.A) {
                    tick(next.id)
                }
                PixelButton(if (on == null) "PICK A GAME" else "CHANGE GAME", Modifier.weight(1f), kind = if (on == null) BtnKind.B else BtnKind.PLAIN) { onPick(next) }
            }
        }
    }
    if (all) AllTurns(vm, turn, taking, game, onPick) { all = false }
}

/** Every source or emulator: when you last played from it, and whether it takes turns. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllTurns(
    vm: BacklogViewModel, turn: Turn, taking: List<Device>, game: DeviceTurns.(AppState, String) -> Game?,
    onPick: (Device) -> Unit, onDismiss: () -> Unit,
) {
    val s = vm.state
    val turns = turn.of(s)
    fun change(with: (DeviceTurns) -> DeviceTurns) = vm.update { turn.set(it, with(turn.of(it))) }
    val now = today()
    val order = turns.order(taking)
    val resting = taking.filter { it.id in turns.out.orEmpty() }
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
                    Hint("Last played: ${sinceText(turns.used[d.id].orEmpty(), now)} · " + (turns.game(s, d.id)?.title ?: "no game yet"))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinkText("GAME") { onDismiss(); onPick(d) }
                        LinkText("PLAYED TODAY") { change { it.copy(used = it.used + (d.id to today()), chosen = if (it.chosen == d.id) "" else it.chosen) } }
                        if (d.id != order.first().id) LinkText("MAKE NEXT") { change { it.copy(chosen = d.id) } }
                        LinkText("REST") { change { it.copy(out = it.out.orEmpty() + d.id, chosen = if (it.chosen == d.id) "" else it.chosen) } }
                    }
                }
            }
            if (resting.isNotEmpty()) item { SectionTitle("NOT TAKING TURNS", Modifier.padding(top = 8.dp)) }
            items(resting, key = { "rest:" + it.id }) { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.name, Modifier.weight(1f), color = BQ.Muted, fontSize = 15.sp)
                    LinkText("ADD") { change { it.copy(out = it.out.orEmpty() - d.id) } }
                }
            }
            item { PixelButton("CLOSE", onClick = onDismiss) }
        }
    }
}
