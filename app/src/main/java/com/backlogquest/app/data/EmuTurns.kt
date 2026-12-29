package com.backlogquest.app.data

/** One name for an emulator however it's written, on the phone or in the Emulators tab. */
fun emuKey(name: String, pkg: String = ""): String = EmuSystems.find(name, pkg)?.key ?: EmuSystems.norm(name)

/** The emulator a game is set up to start in, if any. */
fun emuKeyOf(l: Launch?): String? = when {
    l == null -> null
    l.mode == "emulator" -> Emulators.byKey(l.emu)?.let { emuKey(it.label, l.pkg) }
    else -> EmuSystems.find("", l.pkg)?.key
}

/** The emulators in your Emulators tab and the ones on this phone ([found], name to package), each once. */
fun emulatorsForTurns(mine: List<EmuEntry>, found: List<Pair<String, String>>): List<Device> =
    (mine.filter { it.name.isNotBlank() }.map { Device(emuKey(it.name, it.pkg), it.name, false) } +
        found.map { (name, pkg) -> Device(emuKey(name, pkg), name, false) })
        .filter { it.id.isNotBlank() }.distinctBy { it.id }.sortedBy { it.name.lowercase() }

fun setUpEmuTurns(s: AppState): DeviceTurns = DeviceTurns(
    // Ones on the PC in the cloud, like the PC itself, don't take turns.
    out = s.emulators.filter { it.pkg.isBlank() && it.where.contains("shadow", ignoreCase = true) }.map { emuKey(it.name) }.toSet(),
    used = s.games.filter { it.status == "beaten" && it.beatenAt.isNotBlank() }
        .mapNotNull { g -> emuKeyOf(g.launch)?.let { it to g.beatenAt } }
        .groupBy({ it.first }, { it.second }).mapValues { it.value.max() },
)

/** The game you're playing in an emulator: the one you last picked for it, else one set up to start in it. */
fun DeviceTurns.gameIn(s: AppState, emulator: String): Game? =
    s.games.firstOrNull { it.id == games[emulator] && it.status == "playing" }
        ?: s.games.firstOrNull { it.status == "playing" && emuKeyOf(it.launch) == emulator }

/** Which of your platforms an emulator plays: the built-in list's, and the systems you typed for it. */
fun platformsOf(s: AppState, emulator: String, matcher: Platforms.Matcher): List<String> {
    val known = Platforms.defaults.filter { p -> p.playedWith.any { emuKey(it) == emulator } }.map { it.name }
    val typed = s.emulators.filter { emuKey(it.name, it.pkg) == emulator }
        .flatMap { it.systems.split(',', ';', '/', '\n') }.map { it.trim() }
    val all = (known + typed).mapNotNull { matcher.of(it) }.toSet()
    return s.platforms.filter { it in all }
}

/** Notes that an emulator was used, so one you've just played in goes to the back. */
fun DeviceTurns.usedToday(l: Launch?, today: String): DeviceTurns {
    val key = emuKeyOf(l) ?: return this
    return if (out == null || used[key] == today) this else copy(used = used + (key to today))
}
