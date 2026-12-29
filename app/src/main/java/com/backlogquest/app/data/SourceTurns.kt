package com.backlogquest.app.data

/**
 * The same weekly turns as your devices, for the places your games come from. A source stands in for a
 * [Device] here: its id is [sourceKey].
 */
fun sourceKey(name: String): String = name.trim().lowercase()

fun List<GameSource>.asTurns(): List<Device> = map { Device(sourceKey(it.name), it.name, false) }

fun setUpSourceTurns(s: AppState): DeviceTurns = DeviceTurns(
    out = emptySet(),
    // Start from the games you've beaten from each.
    used = s.games.filter { it.status == "beaten" && it.beatenAt.isNotBlank() && it.source.isNotBlank() }
        .groupBy { sourceKey(it.source) }.mapValues { (_, g) -> g.maxOf { it.beatenAt } },
)

/**
 * Holds this week's source in place. Lists grow and new sources turn up by themselves (Discover's do), and
 * that shouldn't swap the source you're on halfway through the week.
 */
fun DeviceTurns.pinned(all: List<Device>): DeviceTurns {
    val order = order(all)
    val next = order.firstOrNull() ?: return this
    return if (next.id == chosen) this else copy(chosen = next.id)
}

/** The game you're playing from a source: the one you last picked, else any. */
fun DeviceTurns.gameFrom(s: AppState, source: String): Game? {
    val playing = s.games.filter { it.status == "playing" && sourceKey(it.source) == source }
    return playing.firstOrNull { it.id == games[source] } ?: playing.firstOrNull()
}

/** The three things that take weekly turns. */
enum class Turn(val label: String) { DEVICE("device"), SOURCE("source"), EMULATOR("emulator") }

/** The state after a session, and what else it ticked off. */
class Ticked(val state: AppState, val also: List<Turn>) {
    /** "And this week's source and emulator too" */
    fun text(turn: Turn): String =
        if (also.isEmpty()) "That's this week's ${turn.label}" else "And this week's ${also.joinToString(" and ") { it.label }} too"
}

/**
 * Ticks off this week's [turn], which is [id]. The same session counts for the other two when the game you're
 * playing is also this week's game from that source or in that emulator, or is on this week's device.
 */
fun tick(s: AppState, turn: Turn, id: String, sources: List<Device>, emulators: List<Device>, today: String): Ticked {
    fun turns(t: Turn, of: AppState) = when (t) { Turn.DEVICE -> of.turns; Turn.SOURCE -> of.sourceTurns; Turn.EMULATOR -> of.emuTurns }
    fun game(t: Turn, key: String) = when (t) {
        Turn.DEVICE -> s.turns.gameOn(s, key); Turn.SOURCE -> s.sourceTurns.gameFrom(s, key); Turn.EMULATOR -> s.emuTurns.gameIn(s, key)
    }
    fun done(of: AppState, t: Turn, key: String) = turns(t, of).done(key, today).let {
        when (t) { Turn.DEVICE -> of.copy(turns = it); Turn.SOURCE -> of.copy(sourceTurns = it); Turn.EMULATOR -> of.copy(emuTurns = it) }
    }
    val played = game(turn, id)
    var after = done(s, turn, id)
    val also = ArrayList<Turn>()
    if (played != null) for (t in Turn.entries) {
        if (t == turn) continue
        val all = when (t) { Turn.DEVICE -> s.devices; Turn.SOURCE -> sources; Turn.EMULATOR -> emulators }
        val now = turns(t, s)
        if (now.out == null || now.isDone(all, today)) continue
        val next = now.order(all).firstOrNull()?.id ?: continue
        if (if (t == Turn.DEVICE) played.device == next else game(t, next)?.id == played.id) {
            after = done(after, t, next)
            also += t
        }
    }
    return Ticked(after, also)
}
