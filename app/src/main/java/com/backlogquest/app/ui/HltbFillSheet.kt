package com.backlogquest.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backlogquest.app.data.BacklogViewModel

/**
 * Fill from HLTB: adds games from HowLongToBeat that you don't have yet, for your platforms,
 * most popular first, to a wishlist list called HLTB, with their times.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HltbFillSheet(vm: BacklogViewModel, onDismiss: () -> Unit) {
    val s = vm.state
    // Your platforms HLTB has, with the HLTB names each covers.
    val covered = remember(s.platforms) { s.platforms.associateWith { vm.hltbNames(it) }.filterValues { it.isNotEmpty() } }
    val missing = remember(s.platforms, covered) { s.platforms.filter { it !in covered } }
    var picked by remember { mutableStateOf(covered.keys.toSet()) }
    var count by rememberSaveable { mutableStateOf(100) }
    var under by rememberSaveable { mutableStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BQ.Shell2,
        contentColor = BQ.Ink,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle("FILL FROM HLTB")
            Hint(
                "Goes through HowLongToBeat's games for your platforms, most popular first, and adds the ones you " +
                    "don't have yet to your wishlist, in a list called HLTB, with their times and pictures. " +
                    "Games in your games or wishlist (or removed from it) are skipped. Run it again to carry on.",
            )
            if (vm.bulkBusy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Hint(vm.bulkMessage.ifBlank { "Working…" }, Modifier.weight(1f))
                    PixelButton("STOP", kind = BtnKind.A) { vm.stopBulk() }
                }
                Hint("You can close this; it carries on.")
            } else {
                Text("How many per platform", color = BQ.Muted, fontSize = 12.sp)
                ChipRow(listOf("25" to "25", "100" to "100", "500" to "500", "0" to "All"), count.toString()) { count = it.toInt() }
                if (count == 0) Hint("All of them can mean thousands of games per platform and hours of asking HLTB. If HLTB stops answering, it stops; run it again later.")
                Text("Only games shorter than", color = BQ.Muted, fontSize = 12.sp)
                ChipRow(listOf("0" to "Any length", "5" to "5h", "10" to "10h", "20" to "20h", "40" to "40h"), under.toString()) { under = it.toInt() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Platforms · ${picked.size} of ${covered.size}", color = BQ.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TabChip("All", picked.size == covered.size) { picked = covered.keys.toSet() }
                    TabChip("None", picked.isEmpty()) { picked = emptySet() }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    covered.keys.forEach { p -> TabChip(p, p in picked) { picked = if (p in picked) picked - p else picked + p } }
                }
                if (missing.isNotEmpty()) Hint("Not on HLTB: " + missing.take(15).joinToString(", ") + if (missing.size > 15) " and ${missing.size - 15} more." else ".")
                PixelButton("START", Modifier.fillMaxWidth(), kind = BtnKind.B, enabled = picked.isNotEmpty()) {
                    vm.fillFromHltb(s.platforms.filter { it in picked }, count, under)
                }
                if (vm.bulkMessage.isNotBlank()) Hint(vm.bulkMessage)
            }
            PixelButton("CLOSE", onClick = onDismiss)
        }
    }
}
