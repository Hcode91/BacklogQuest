package com.backlogquest.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.EmuInput
import com.backlogquest.app.data.Emulators
import com.backlogquest.app.data.Launch
import com.backlogquest.app.data.Launcher
import com.backlogquest.app.data.RetroArchFiles
import com.backlogquest.app.data.EmuSystems
import com.backlogquest.app.data.fmtNum
import com.backlogquest.app.data.GeForceNow
import kotlinx.coroutines.launch

/** Emulators that look games up by the name you type, kept as typed (title IDs are upper case). */
private val NAMED_GAMES = setOf("pocketplug", "pocketpenguin", "pocketreel", "pocketcarioca", "pocketouya", "rpgpocket", "pocketpear")

/** Your own apps that answer BacklogQuest's launch request in their latest builds. */
private val YOUR_APPS = setOf(
    "pocketplug", "pocketchroma", "pocketpenguin", "pocketsprout", "pocketreel", "pocketcarioca",
    "pocketouya", "pocketcentury", "swfpocket", "rpgpocket", "pocketkiln", "duskfern",
)

/** "NetherSX2 · Kingdom Hearts.iso" */
fun launchSummary(ctx: android.content.Context, l: Launch): String = when (l.mode) {
    "app" -> Launcher.appLabel(ctx, l.pkg)
    else -> {
        val emu = Emulators.byKey(l.emu)?.label ?: "Emulator"
        val what = when {
            l.emu == "geforcenow" -> "" // the ID means nothing to read
            l.gameId.isNotBlank() -> l.gameId
            l.uri.isNotBlank() -> fileName(ctx, Uri.parse(l.uri))
            else -> ""
        }
        if (what.isBlank()) emu else "$emu · $what"
    }
}

fun fileName(ctx: android.content.Context, uri: Uri): String = try {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment.orEmpty().substringAfterLast("/")
} catch (e: Exception) {
    uri.lastPathSegment.orEmpty().substringAfterLast("/")
}

/** Choose how a game starts: an emulator (with the game file or ID) or an Android app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LaunchSetupDialog(
    current: Launch?,
    platform: String,
    title: String = "",
    onSave: (Launch?) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val emulators = remember { Emulators.installedList(ctx) }
    val suggested = remember { Emulators.suggest(ctx, platform) }
    var mode by remember { mutableStateOf(current?.mode ?: if (suggested != null || emulators.isNotEmpty()) "emulator" else "app") }
    var emu by remember { mutableStateOf(current?.emu?.takeIf { it.isNotBlank() } ?: suggested?.key ?: emulators.firstOrNull()?.key.orEmpty()) }
    var uri by remember { mutableStateOf(current?.uri.orEmpty()) }
    var gameId by remember { mutableStateOf(current?.gameId.orEmpty()) }
    val scope = rememberCoroutineScope()
    /** GeForce NOW: what the ID lookup found ("" while idle). */
    var gfnNote by remember { mutableStateOf("") }
    var gfnBusy by remember { mutableStateOf(false) }
    fun findGfnId() {
        if (gfnBusy) return
        gfnBusy = true
        gfnNote = "Looking up \"$title\" on GeForce NOW…"
        scope.launch {
            gfnNote = try {
                val id = GeForceNow.lookup(ctx, title)
                if (id != null) {
                    gameId = id
                    "Found it. Tap SAVE, then ▶ Play starts the stream."
                } else {
                    "\"$title\" isn't on NVIDIA's list of GeForce NOW games under that name. " +
                        "Open it on the GeForce NOW site and paste its address (or the game-id in it) here."
                }
            } catch (e: Exception) {
                "Couldn't reach NVIDIA's game list. Check your connection and try again."
            }
            gfnBusy = false
        }
    }
    // PocketPlug: fill in the machine's set name from the game's platform.
    LaunchedEffect(emu) {
        if (emu == "pocketplug" && gameId.isBlank()) gameId = com.backlogquest.app.data.Platforms.pocketPlugSets[platform].orEmpty()
            // a DS or DSi game goes by its file's name, usually the title; a telnet game by its name in PocketPlug's list
            .let { if ((it == "nds" || it == "dsi" || it == "telnet" || it == "c64" || it == "c128" || it == "cpm" || it == "electron" || it == "arcadia" || it == "a2600" || it == "a5200" || it == "a7800" || it == "pv1000" || it == "cdi" || it == "channelf" || it.startsWith("intv") || it == "scv" || it == "gamepock" || it == "gamecom" || it.startsWith("dragon") || it == "sorcerer" || it == "fm7" || it == "fm77av" || it == "galaxy" || it == "jupace" || it == "aquarius" || it == "exl100" || it == "glulx" || it == "neogeo" || it == "neogeocd" || it == "ngp" || it == "ngpc" || it == "n64" || it == "nuon" || it == "odyssey2" || it == "videopac" || it == "videopacp" || it == "jopac" || it == "newbrain" || it == "newbraina" || it == "sb2m600b" || it == "c1p" || it == "uk101" || it == "atarilynx" || it == "microvision" || it == "jr100" || it == "jr100u" || it == "jr200" || it == "jr200u" || it == "mtx512" || it == "meritum1" || it == "meritum2" || it == "microtan65" || it == "multi8" || it == "nascom1" || it == "nascom2" || it == "tk80bs" || it.startsWith("mbee") || it == "hugo" || it == "j2me" || it == "jaguar" || it == "hp85" || it == "hp86b" || it == "ibm5100" || it == "ibm5110" || it == "interact" || it == "kim1" || it == "laser200" || it == "vz200" || it == "h8" || it == "h88" || it == "h89" || it == "h11" || it.startsWith("hp4") || it == "gp32" || it == "gameboy" || it == "gbcolor" || it == "gba" || it == "cdtv" || it == "cgenie" || it == "c16" || it == "plus4" || it.startsWith("pet20") || it.startsWith("pet40") || it == "cbm8032" || it == "compclr2" || it == "vip" || it == "crvision" || it == "dai" || it == "digiblast" || it == "ep64" || it == "ep128" || it == "atarist" || it == "atom" || it == "rx78" || it.startsWith("lynx") || it == "alice32" || it == "alice90" || it == "apple1" || it.startsWith("apple2gs") || it == "abc80" || it.startsWith("pcw") || it.startsWith("cpc") || it == "cd32" || it == "gamegear" || it == "genesis" || it == "sms" || it.startsWith("arduboy") || it == "nes" || it == "coleco" || it.startsWith("hbf") || it.startsWith("palm")) && title.isNotBlank()) "$it/$title" else it }
        // PocketPager: a pager model's tile opens that model
        if (emu == "pocketpager" && gameId.isBlank()) gameId = com.backlogquest.app.data.Platforms.pocketPagerModels[platform].orEmpty()
        // PocketKiln: supported games get their ID from the tile's title
        if (emu == "pocketkiln" && gameId.isBlank()) gameId = Emulators.pocketKilnId(title)
        // PocketPear finds the game by name, so the tile's own title is the right start
        if (emu == "pocketpear" && gameId.isBlank()) gameId = title
        // GeForce NOW: look the game's ID up by its title.
        if (emu == "geforcenow" && gameId.isBlank() && title.isNotBlank()) findGfnId()
    }
    var core by remember { mutableStateOf(current?.core?.takeIf { it.isNotBlank() } ?: Emulators.coreFor(platform)) }
    var pkg by remember { mutableStateOf(if (current?.mode == "app") current?.pkg.orEmpty() else "") }
    var appSearch by remember { mutableStateOf("") }
    val apps = remember { Launcher.launchableApps(ctx) }
    // Emulators on this phone that BacklogQuest can't hand a game to: they open on their own game list.
    val otherEmulators = remember(emulators) {
        val known = emulators.mapNotNull { Emulators.installed(ctx, it)?.packageName }.toSet()
        apps.filter { (p, label) -> p !in known && EmuSystems.find(label, p) != null }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) {
            // Keep access to the file after a restart.
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    picked, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (e: Exception) {
                try {
                    ctx.contentResolver.takePersistableUriPermission(picked, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (e2: Exception) {
                }
            }
            uri = picked.toString()
        }
    }

    val chosen = Emulators.byKey(emu)
    val ready = when (mode) {
        "app" -> pkg.isNotBlank()
        else -> chosen != null && when (chosen.input) {
            EmuInput.FILE -> uri.isNotBlank()
            EmuInput.ID -> if (chosen.key == "geforcenow") GeForceNow.isValidId(gameId) else gameId.isNotBlank()
            EmuInput.NONE -> true
        }
    }

    // The Play Store RetroArch can only open games from folders it has been allowed into.
    var folderPicks by remember { mutableStateOf(0) }
    val needsFolder = remember(emu, uri, folderPicks) {
        emu == "retroarch" && uri.isNotBlank() && RetroArchFiles.needsFolder(ctx, Uri.parse(uri))
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { picked ->
        if (picked != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(picked, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
            }
            folderPicks++
        }
    }

    fun doSave() {
        onSave(
            if (mode == "app") Launch(mode = "app", pkg = pkg)
            else Launch(
                mode = "emulator", emu = emu,
                uri = if (chosen?.input == EmuInput.FILE) uri else "",
                gameId = if (chosen?.input == EmuInput.ID) gameId else "",
                core = if (emu == "retroarch") core else "",
            ),
        )
    }

    FullScreenSheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("HOW TO START IT", Modifier.weight(1f))
            PixelButton("SAVE", kind = BtnKind.A, enabled = ready) { doSave() }
            Spacer(Modifier.width(6.dp))
            PixelButton("CLOSE", onClick = onDismiss)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TabChip("Emulator", mode == "emulator") { mode = "emulator" }
            TabChip("Android app", mode == "app") { mode = "app" }
        }

        if (mode == "emulator") {
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (emulators.isEmpty()) {
                    Hint("None of the supported emulators are installed. Use Android app to just open an emulator instead.")
                } else {
                    Text("Emulator", color = BQ.Muted, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        emulators.forEach { e -> TabChip(e.label, emu == e.key) { emu = e.key } }
                    }
                    if (suggested != null && platform.isNotBlank()) Hint("Suggested for $platform: ${suggested.label}")
                }
                if (otherEmulators.isNotEmpty()) {
                    Text("Other emulators on this phone", color = BQ.Muted, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        otherEmulators.forEach { (p, label) ->
                            TabChip(label, false) { mode = "app"; pkg = p }
                        }
                    }
                    Hint("These can't be told which game to start, so the tile opens the emulator and you pick the game there. Play time is still tracked.")
                }
                when (chosen?.input) {
                    EmuInput.FILE -> {
                        Text("Game file", color = BQ.Muted, fontSize = 12.sp)
                        Text(
                            if (uri.isBlank()) "None picked yet" else fileName(ctx, Uri.parse(uri)),
                            color = if (uri.isBlank()) BQ.Muted else BQ.Ink, fontWeight = FontWeight.Bold,
                        )
                        PixelButton(if (uri.isBlank()) "PICK GAME FILE" else "CHOOSE ANOTHER FILE", kind = BtnKind.B) {
                            filePicker.launch(arrayOf("*/*"))
                        }
                        Hint("Pick the game's ROM, ISO or other file from your phone's storage or SD card.")
                        if (needsFolder) {
                            PixelButton("ALLOW GAME FOLDER", kind = BtnKind.B) { folderPicker.launch(null) }
                            Hint(
                                if (folderPicks == 0) "Your RetroArch can't open files directly. Pick the folder this game is in, " +
                                    "the same one you added in RetroArch. You only do this once per folder."
                                else "This game isn't in that folder. Pick the folder the game is in.",
                            )
                        }
                        if (chosen.key == "retroarch") {
                            OutlinedTextField(
                                value = core, onValueChange = { core = it.trim() },
                                label = { Text("RetroArch core") }, singleLine = true, colors = bqFieldColors(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Hint(
                                "The core's name without \"_libretro_android.so\", e.g. snes9x, mgba, gambatte, " +
                                    "genesis_plus_gx, swanstation. It must be installed in RetroArch.",
                            )
                        }
                    }
                    EmuInput.ID -> {
                        OutlinedTextField(
                            // PocketPlug's set names are lower case; title IDs are upper case.
                            // Your Pocket emulators look games up by name, as typed; title IDs are upper case.
                            // GeForce NOW IDs are lower case, and a pasted address is cut down to the ID.
                            value = gameId,
                            onValueChange = {
                                gameId = when (chosen.key) {
                                    in NAMED_GAMES -> it
                                    "geforcenow" -> GeForceNow.cleanId(it)
                                    else -> it.trim().uppercase()
                                }
                            },
                            label = {
                                Text(
                                    when (chosen.key) {
                                        "pocketplug" -> "Machine set"
                                        "gamenative" -> "Game ID"
                                        "geforcenow" -> "GeForce NOW ID"
                                        "pocketreel" -> "Disc title"
                                        "pocketpenguin", "pocketcarioca", "pocketouya", "rpgpocket" -> "Game name"
                                        else -> "Title ID"
                                    },
                                )
                            },
                            placeholder = { Text(chosen.idHint) },
                            singleLine = true, colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                        )
                        if (chosen.key == "geforcenow") {
                            if (gfnNote.isNotBlank()) Hint(gfnNote)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PixelButton(if (gfnBusy) "LOOKING…" else "FIND ID", kind = BtnKind.B, enabled = !gfnBusy && title.isNotBlank()) {
                                    gameId = ""
                                    findGfnId()
                                }
                                PixelButton("OPEN GEFORCE NOW SITE") {
                                    try {
                                        ctx.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(GeForceNow.WEBSITE))
                                                .addCategory(Intent.CATEGORY_BROWSABLE)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    } catch (e: Exception) {
                                    }
                                }
                            }
                            Hint(
                                "▶ Play opens GeForce NOW and starts the game straight away. Free-tier queues " +
                                    "and GeForce NOW's own messages still show first.",
                            )
                        } else {
                            Hint("${chosen.label} starts games by their ID. The game must already be installed in ${chosen.label}.")
                        }
                    }
                    EmuInput.NONE -> {
                        Hint("${chosen.label} can't be told which game to start, so the tile opens it and you pick the game there. Play time is still tracked.")
                    }
                    else -> Unit
                }
                if (chosen != null && chosen.key in YOUR_APPS) {
                    Hint("Needs a ${chosen.label} build with \"start from another app\". An older one opens on its game list instead.")
                }
            }
        } else {
            OutlinedTextField(
                value = appSearch, onValueChange = { appSearch = it },
                placeholder = { Text("Search your apps") }, singleLine = true, colors = bqFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Hint("For Android games, or apps like GameHub, DroidDeck or Shadow PC (these open on their home screen).")
            LazyColumn(Modifier.weight(1f)) {
                items(apps.filter { appSearch.isBlank() || it.second.contains(appSearch.trim(), ignoreCase = true) }, key = { it.first }) { (p, label) ->
                    Text(
                        label,
                        color = if (p == pkg) BQ.B else BQ.Ink,
                        fontWeight = if (p == pkg) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 16.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { pkg = p }
                            .padding(vertical = 10.dp),
                    )
                }
            }
        }

        if (current != null) PixelButton("REMOVE") { onSave(null) }
    }
}

/** After a game started from here: confirm the play time. */
@Composable
fun SessionDialog(vm: BacklogViewModel) {
    val r = vm.sessionResult ?: return
    var minutesText by remember(r) { mutableStateOf(r.minutes.toString()) }
    val h = r.minutes / 60
    val m = r.minutes % 60
    AlertDialog(
        onDismissRequest = { vm.sessionResult = null },
        containerColor = BQ.Shell2,
        title = { Text("Add play time?", color = BQ.Ink, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "You played ${r.title} for " + (if (h > 0) "${h}h ${m}m" else "${m}m") + ".",
                    color = BQ.Ink,
                )
                if (!r.measured) {
                    Hint("This is the time you were away. Allow Usage access in Setup → Play time to count only time in the game.")
                }
                OutlinedTextField(
                    value = minutesText, onValueChange = { minutesText = it.filter { c -> c.isDigit() } },
                    label = { Text("Minutes") }, singleLine = true, colors = bqFieldColors(),
                )
            }
        },
        confirmButton = {
            PixelButton("ADD", kind = BtnKind.A) {
                val mins = minutesText.toIntOrNull() ?: 0
                if (mins > 0) vm.addPlayTime(r.gameId, mins) else vm.sessionResult = null
            }
        },
        dismissButton = { PixelButton("SKIP") { vm.sessionResult = null } },
    )
}

/** "3.5h played" for a game that has play time. */
fun playedText(hours: Double): String = if (hours > 0) "${fmtNum(hours)}h played" else ""

@Suppress("unused")
private val keepHeightIn = Modifier.heightIn(min = 0.dp)
