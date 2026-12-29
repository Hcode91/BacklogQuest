package com.backlogquest.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * One device a week, so none gets neglected: whichever you've gone longest without comes next.
 * One session counts, and there are no fixed dates, so a missed week never piles up.
 */
data class DeviceTurns(
    /** Devices that don't take turns. Null until it's first set up. */
    val out: Set<String>? = null,
    /** The day each device was last used, by device. */
    val used: Map<String, String> = emptyMap(),
    /** The game you've parked on each device. */
    val games: Map<String, String> = emptyMap(),
    /** A device you chose to go next, ahead of its turn. */
    val chosen: String = "",
    /** The device you last did, when, and when it was used before that (for undoing). */
    val doneDevice: String = "",
    val doneAt: String = "",
    val before: String = "",
) {
    companion object {
        fun setUp(s: AppState): DeviceTurns = DeviceTurns(
            // Phones are used anyway, and the PC in the cloud isn't a device to pick up.
            out = s.devices.filter { d ->
                d.exempt || listOf("phone", "galaxy s", "s23", "s26", "shadow").any { d.name.contains(it, ignoreCase = true) }
            }.map { it.id }.toSet(),
            // Start from the games you've beaten on each.
            used = s.games.filter { it.status == "beaten" && it.beatenAt.isNotBlank() }
                .groupBy { it.device }.mapValues { (_, g) -> g.maxOf { it.beatenAt } },
        )

        fun from(o: JSONObject?): DeviceTurns {
            if (o == null) return DeviceTurns()
            fun map(k: String) = o.optJSONObject(k)?.let { m -> m.keys().asSequence().associateWith { m.optString(it) } }.orEmpty()
            return DeviceTurns(
                o.optJSONArray("out")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() },
                map("used"), map("games"), o.optString("chosen"), o.optString("doneDevice"), o.optString("doneAt"), o.optString("before"),
            )
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        out?.let { put("out", JSONArray(it.toList())) }
        put("used", JSONObject(used)).put("games", JSONObject(games))
        put("chosen", chosen).put("doneDevice", doneDevice).put("doneAt", doneAt).put("before", before)
    }

    /** The devices taking turns, next one first. */
    fun order(devices: List<Device>): List<Device> =
        devices.filter { it.id !in out.orEmpty() }.sortedWith(compareBy({ if (it.id == chosen) 0 else 1 }, { used[it.id].orEmpty() }))

    /** Whether this week's session is done. */
    fun isDone(devices: List<Device>, today: String): Boolean =
        doneAt.isNotBlank() && devices.any { it.id == doneDevice } && weekOf(doneAt) == weekOf(today)

    fun done(device: String, today: String) = copy(
        used = used + (device to today), chosen = "", doneDevice = device, doneAt = today, before = used[device].orEmpty(),
    )

    fun undo() = copy(
        used = if (before.isBlank()) used - doneDevice else used + (doneDevice to before),
        chosen = doneDevice, doneDevice = "", doneAt = "", before = "",
    )

    /** Moves on without waiting for next week. */
    fun another() = copy(doneDevice = "", doneAt = "", before = "")

    /** The game parked on a device: the one you chose while you're still on it, else one you're playing there. */
    fun gameOn(s: AppState, device: String): Game? =
        s.games.firstOrNull { it.id == games[device] && it.device == device && it.status == "playing" }
            ?: s.games.firstOrNull { it.device == device && it.status == "playing" }
}

private fun day(d: String): LocalDate? = try { LocalDate.parse(d) } catch (e: Exception) { null }

/** The Monday of a day's week. */
private fun weekOf(d: String): LocalDate? = day(d)?.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** "today", "5 days ago", "3 weeks ago"; "not yet" when there's no day. */
fun sinceText(d: String, today: String): String {
    val a = day(d) ?: return "not yet"
    val n = ChronoUnit.DAYS.between(a, day(today) ?: return "not yet")
    return when {
        n <= 0 -> "today"
        n == 1L -> "yesterday"
        n < 14 -> "$n days ago"
        n < 60 -> "${n / 7} weeks ago"
        else -> "${n / 30} months ago"
    }
}

/** Parks [game] on [device] and starts it, moving it there if it was on another device. */
fun parkGame(s: AppState, device: String, game: Game): AppState = s.copy(
    turns = s.turns.copy(games = s.turns.games + (device to game.id)),
    games = s.games.map { g ->
        if (g.id != game.id) g
        else if (g.device == device) g.copy(status = "playing")
        else g.copy(status = "playing", device = device, platform = g.platform.ifBlank { deviceName(s, g.device) })
    },
)
