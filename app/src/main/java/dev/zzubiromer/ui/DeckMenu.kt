package dev.zzubiromer.ui

import android.content.Context
import android.net.Uri
import android.os.Bundle
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.logger.DeckPage
import dev.zzubiromer.logger.LogFile
import dev.zzubiromer.logger.LogSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * The deck app's More menu, for when the car stands still. The deck app only shows these pages and sends back what was
 * pressed, so the menu can change without a new version of it. Each page has a path, such as "gauges/0/all".
 */
class DeckMenu(private val context: Context, private val engine: LoggerEngine, private val scope: CoroutineScope) {
    /** What pressing a row or the button at the top does. The numbers are also in the deck app. */
    enum class Kind { TEXT, OPEN, PRESS, PRESS_THEN_BACK, PRESS_THEN_RELOAD, BACK }

    /** [key]: the page to open, or what to do. [icon]: a name the deck app knows, or "". */
    data class Row(val title: String, val text: String = "", val kind: Kind = Kind.TEXT, val key: String = "", val icon: String = "")

    data class Page(val path: String, val title: String, val rows: List<Row>, val button: Row? = null, val loading: Boolean = false) {
        fun bundle() = Bundle().apply {
            putString("path", path)
            putString("title", title)
            putBoolean("loading", loading)
            val all = rows + listOfNotNull(button)
            putStringArray("titles", all.map { it.title }.toTypedArray())
            putStringArray("texts", all.map { it.text }.toTypedArray())
            putIntArray("kinds", all.map { it.kind.ordinal }.toIntArray())
            putStringArray("keys", all.map { it.key }.toTypedArray())
            putStringArray("icons", all.map { it.icon }.toTypedArray())
            putBoolean("button", button != null) // the last one is the button at the top
        }
    }

    private var logs: List<Pair<String, Uri>>? = null
    private var summary: Pair<String, List<Row>>? = null

    /** A page has just been opened: starts what it has to read. */
    fun opened(path: String) {
        val parts = path.split('/')
        when {
            path == "codes" -> if (engine.codes.value is Job2.Idle) engine.readTroubleCodes()
            path == "logs" -> scope.launch { logs = null; logs = withContext(Dispatchers.IO) { runCatching { recordings(context) }.getOrDefault(emptyList()) } }
            parts[0] == "logs" && summary?.first != path -> scope.launch { summary = path to withContext(Dispatchers.IO) { summarise(parts[1]) } }
        }
    }

    private fun summarise(name: String): List<Row> = try {
        val uri = recordings(context).first { it.first == name }.second
        val text = context.contentResolver.openInputStream(uri)!!.use { it.bufferedReader().readText() }
        LogSummary.of(LogFile.parse(name, text)).map { Row(it.first, it.second) }
    } catch (e: Exception) {
        listOf(Row("Couldn't open it", e.message.orEmpty()))
    }

    fun page(path: String): Page {
        val p = path.split('/')
        return when (p[0]) {
            "gauges" -> if (p.size == 1) gauges(path) else parameters(path, p[1].toInt(), all = p.size > 2)
            "codes" -> if (p.size == 1) codes(path) else clear(path)
            "dyno" -> if (p.size == 1) dyno(path) else dynoChoice(path, p[1])
            "logs" -> if (p.size == 1) logList(path) else Page(
                path, label(p[1]), summary?.takeIf { it.first == path }?.second.orEmpty(), loading = summary?.first != path,
            )
            else -> main(path)
        }
    }

    /** Does what was pressed; returns something to tell the user, or null. */
    fun press(path: String, key: String): String? {
        val p = path.split('/')
        val perf = engine.perf
        when {
            key == "disconnect" -> engine.disconnect()
            path == "gauges" && key == "phone" -> engine.setDeckGauges(null)
            p[0] == "gauges" && p.size > 1 -> {
                if (key !in engine.selected.value) {
                    if (engine.recording.value != null) return "Stop the recording to add a parameter"
                    engine.toggle(key)
                }
                engine.setDeckGauges(DeckPage.put(places(), p[1].toInt(), key))
            }
            path == "codes" && key == "read" -> engine.readTroubleCodes()
            path == "codes/clear" && key == "clear" -> {
                if (engine.deckRpm != 0.0) return "Switch the engine off first, with the ignition left on"
                engine.clearTroubleCodes()
            }
            path == "dyno" && key == "units" -> perf.setMetric(!perf.metric.value)
            path == "dyno" && key == "sae" -> perf.setSae(!perf.sae.value)
            path == "dyno/car" -> if (perf.cars.value.any { it.name == key }) perf.selectCar(key)
            path == "dyno/gear" -> perf.setGear(key.toInt())
            path == "dyno/afr" -> perf.setAfrSource(key)
        }
        return null
    }

    private fun main(path: String): Page {
        val perf = engine.perf
        return Page(
            path, "More",
            listOf(
                Row("Gauges on the deck", if (engine.deckGauges.value == null) "Same as the phone" else "Chosen here", Kind.OPEN, "gauges", "gauge"),
                Row("Trouble codes", "Read or clear them", Kind.OPEN, "codes", "codes"),
                Row("Dyno setup", "${perf.car.name}, ${gearText()}", Kind.OPEN, "dyno", "dyno"),
                Row("Logs", "Recordings on the phone", Kind.OPEN, "logs", "logs"),
                Row("Disconnect", if (engine.recording.value != null) "Saves the recording first" else "From the car", Kind.PRESS, "disconnect", "off"),
            ),
        )
    }

    private fun params() = engine.protocol.value?.params.orEmpty()

    private fun LoggerParam.label() = name.trimEnd('*', ' ')

    /** The six places as they are now. */
    fun places(): List<String> = engine.deckGauges.value ?: shownOnPhone(engine).let { (dials, tiles) ->
        List(DeckPage.DIALS) { dials.getOrElse(it) { "" } } + List(DeckPage.TILES) { tiles.getOrElse(it) { "" } }
    }

    private fun gauges(path: String): Page {
        val byId = params().associateBy { it.id }
        val rows = places().mapIndexed { i, id ->
            val place = if (i < DeckPage.DIALS) "Dial ${i + 1}" else "Tile ${i - DeckPage.DIALS + 1}"
            Row(place, byId[id]?.label() ?: "Empty", Kind.OPEN, "gauges/$i")
        }
        val button = if (engine.deckGauges.value != null) Row("Same as phone", kind = Kind.PRESS_THEN_RELOAD, key = "phone") else null
        return Page(path, "Gauges on the deck", rows, button)
    }

    private fun parameters(path: String, place: Int, all: Boolean): Page {
        val supported = engine.supported.value.orEmpty()
        val plugins = engine.external.enabled.value
        val can = params().filter {
            it.id in supported && !(it is LoggerParam.External && it.plugin !in plugins) &&
                !(it is LoggerParam.Switch && place < DeckPage.DIALS) // on/off: no dial
        }
        val ticked = engine.selected.value
        val now = places().getOrElse(place) { "" }
        val shown = if (all) can.sortedBy { it.label().lowercase() } else ticked.mapNotNull { id -> can.firstOrNull { it.id == id } }
        val rows = shown.map {
            Row(it.label(), if (it.id == now) "Here now" else if (all && it.id in ticked) "Ticked on the phone" else "", Kind.PRESS_THEN_BACK, it.id)
        }
        val title = (if (place < DeckPage.DIALS) "Dial ${place + 1}" else "Tile ${place - DeckPage.DIALS + 1}") + if (all) ": all parameters" else ""
        return Page(
            path, title, rows.ifEmpty { listOf(Row("No parameters ticked on the phone", "Press All")) },
            // While recording, the log's columns can't change, so only ticked ones are offered.
            if (!all && engine.recording.value == null) Row("All", kind = Kind.OPEN, key = "$path/all") else null,
        )
    }

    private fun codes(path: String): Page {
        val c = engine.codes.value
        val rows = when (c) {
            is Job2.Done -> c.value.map {
                Row(it.dtc.name, if (it.current && it.stored) "Now, and stored" else if (it.current) "Now" else "Stored")
            }.ifEmpty { listOf(Row("No trouble codes", "The ECU has none set")) }
            is Job2.Failed -> listOf(Row("Couldn't read them", c.message))
            else -> emptyList()
        }
        val clear = Row("Clear codes", "Also resets what the ECU has learned", Kind.OPEN, "codes/clear")
        return Page(path, "Trouble codes", if (rows.isEmpty()) rows else listOf(clear) + rows, Row("Read again", kind = Kind.PRESS_THEN_RELOAD, key = "read"), loading = rows.isEmpty())
    }

    private fun clear(path: String) = Page(
        path, "Clear codes and reset the ECU?",
        listOf(
            Row("Ignition on, engine off", "This also clears IAM, knock, A/F and idle learning. The car may run differently until it relearns."),
            Row("Clear and reset", "Then switch the ignition off for 10 seconds", Kind.PRESS_THEN_BACK, "clear"),
            Row("Cancel", kind = Kind.BACK),
        ),
    )

    private fun gearText() = engine.perf.gear.value.let { if (it == 0) "gear Auto" else "gear $it" }

    private fun dyno(path: String): Page {
        val perf = engine.perf
        val wideband = PerfController.widebands().firstOrNull { it.id == perf.afrSource.value }
        return Page(
            path, "Dyno setup",
            listOf(
                Row("Car", perf.car.name, Kind.OPEN, "dyno/car"),
                Row("Gear", gearText().removePrefix("gear "), Kind.OPEN, "dyno/gear"),
                Row("A/F ratio from", wideband?.name ?: FRONT, Kind.OPEN, "dyno/afr"),
                Row("Units", if (perf.metric.value) "kW and Nm" else "hp and lb-ft", Kind.PRESS, "units"),
                Row("SAE correction", if (perf.sae.value) "On" else "Off", Kind.PRESS, "sae"),
            ),
        )
    }

    private fun dynoChoice(path: String, what: String): Page {
        val perf = engine.perf
        fun row(title: String, key: String, now: Boolean) = Row(title, if (now) "Now" else "", Kind.PRESS_THEN_BACK, key)
        return when (what) {
            "car" -> Page(path, "Car", perf.cars.value.map { row(it.name, it.name, it.name == perf.car.name) })
            "gear" -> Page(path, "Gear", (0..perf.car.gears.size).map { row(if (it == 0) "Auto" else "Gear $it", "$it", it == perf.gear.value) })
            else -> {
                val on = engine.external.enabled.value
                val from = perf.afrSource.value
                val widebands = PerfController.widebands().filter { it.plugin in on || it.id == from }
                Page(
                    path, "A/F ratio from",
                    listOf(row(FRONT, "", widebands.none { it.id == from })) + widebands.map { row(it.name, it.id, it.id == from) },
                )
            }
        }
    }

    private fun logList(path: String): Page {
        val recording = engine.recording.value?.fileName
        val rows = logs?.filter { it.first != recording }?.take(LOGS)?.map { Row(label(it.first), "", Kind.OPEN, "logs/${it.first}") }
        return Page(path, "Logs", rows?.ifEmpty { listOf(Row("No recordings yet")) }.orEmpty(), loading = rows == null)
    }

    /** "1 Jan, 16:34:49", from the date in the file's name. */
    private fun label(file: String): String = runCatching {
        val at = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse(file.removePrefix("zzubiromerLog_").take(15))!!
        SimpleDateFormat("d MMM, HH:mm:ss", Locale.US).format(at)
    }.getOrDefault(file)

    companion object {
        private const val FRONT = "ECU front sensor"
        private const val LOGS = 24

        /** The Dashboard's gauges as the deck shows them: dials and tiles. */
        fun shownOnPhone(e: LoggerEngine): Pair<List<String>, List<String>> {
            val byId = e.protocol.value?.params.orEmpty().associateBy { it.id }
            val supported = e.supported.value
            val shown = e.selected.value.filter { supported?.contains(it) ?: true }.mapNotNull { byId[it] }
            return DeckPage.pick(shown.map { it.id }, e.bigGauges.value, shown.filterIsInstance<LoggerParam.Switch>().map { it.id }.toSet())
        }
    }
}
