package dev.zzubiromer.can

/**
 * Subaru CAN messages others have worked out, for cars close to the 2008-2014 Impreza / WRX STI. Those with
 * [CanCode.checked] were seen to follow the real thing on a 2014 EDM STI (by listening, not by sending); for
 * the rest the IDs and bits may differ, and the CAN page says so.
 *
 * - [OPENDBC]: comma.ai opendbc (MIT licence), generator/subaru/_subaru_preglobal_2015.dbc, the messages shared
 *   by its pre-2017 Subarus (2015 Outback/Legacy, 2017 Forester). Bit numbering as in the DBC file.
 * - [WRX16]: a 2016 WRX captured by afreiday (github.com/afreiday/2016-wrx-can-ids) and amilanir, given there
 *   as bytes B1-B8; here as bit positions from 0. Where its notes contradict themselves, it's left out.
 * - [STI14]: found with the CAN page on the 2014 EDM STI itself.
 */
object KnownCan {
    const val OPENDBC = "opendbc, 2015 Outback / 2017 Forester"
    const val WRX16 = "2016 WRX capture (afreiday)"
    const val STI14 = "2014 EDM STI (found with this app)"

    private fun c(id: Int, message: String, name: String, start: Int, length: Int, source: String = OPENDBC, intel: Boolean = true,
                  signed: Boolean = false, factor: Double = 1.0, offset: Double = 0.0, unit: String = "",
                  values: Map<Long, String> = emptyMap(), notes: String = "", checked: Boolean = false) =
        CanCode(name, id, start, length, intel, signed, factor, offset, unit, values, message, notes, source, checked)

    private val ON = mapOf(0L to "off", 1L to "on")
    private val OPEN = mapOf(0L to "shut", 1L to "open")

    val codes: List<CanCode> = listOf(
        c(0x002, "Steering", "Steering angle", 7, 16, intel = false, signed = true, factor = 0.1, unit = "°"),

        c(0x0D0, "G sensor", "Steering angle", 0, 16, signed = true, factor = -0.1, unit = "°"),
        c(0x0D0, "G sensor", "Lateral g", 16, 16, signed = true, factor = -0.0035, offset = 1.0),
        c(0x0D0, "G sensor", "Longitudinal g", 48, 16, signed = true, factor = -0.00035),

        c(0x0D1, "Speed and brake", "Vehicle speed", 0, 16, factor = 0.05625, unit = "km/h",
            notes = "The 2016 WRX capture agrees: (B2 × 256 + B1) × 0.05625."),
        c(0x0D1, "Speed and brake", "Brake pressure", 16, 8),

        c(0x0D2, "Brake 2", "Brake light", 35, 1, values = ON),
        c(0x0D3, "Brake type", "Brake light", 21, 1, values = ON, checked = true),
        c(0x0D3, "Brake type", "Brake pedal on", 46, 1, values = ON),

        c(0x0D4, "Wheel speeds", "Front left", 0, 16, factor = 0.0592, unit = "km/h"),
        c(0x0D4, "Wheel speeds", "Front right", 16, 16, factor = 0.0592, unit = "km/h"),
        c(0x0D4, "Wheel speeds", "Rear left", 32, 16, factor = 0.0592, unit = "km/h"),
        c(0x0D4, "Wheel speeds", "Rear right", 48, 16, factor = 0.0592, unit = "km/h"),

        c(0x140, "Throttle", "Accelerator pedal", 0, 8, factor = 0.392157, unit = "%"),
        c(0x140, "Throttle", "Engine speed", 16, 14, unit = "rpm"),
        c(0x140, "Throttle", "Off throttle", 30, 1, values = ON),
        c(0x140, "Throttle", "Throttle body", 48, 8),

        c(0x141, "Engine", "Engine torque", 0, 15),
        c(0x141, "Engine", "Engine stop", 15, 1, values = ON),
        c(0x141, "Engine", "Engine speed", 32, 12, unit = "rpm"),

        c(0x144, "Cruise control", "Cruise main button", 2, 1, values = ON),
        c(0x144, "Cruise control", "Cruise set button", 3, 1, values = ON),
        c(0x144, "Cruise control", "Cruise resume button", 4, 1, values = ON),
        c(0x144, "Cruise control", "Cruise on", 48, 1, values = ON),
        c(0x144, "Cruise control", "Cruise active", 49, 1, values = ON),
        c(0x144, "Cruise control", "Brake pedal on", 51, 1, values = ON, checked = true),
        c(0x144, "Cruise control", "Brake pedal (second bit)", 8, 1, source = STI14, values = ON, checked = true),

        c(0x148, "Transmission", "Manual gear", 4, 4),
        c(0x148, "Transmission", "Gear", 48, 4, values = mapOf(0L to "N", 1L to "1", 2L to "2", 3L to "3", 4L to "4", 5L to "5", 6L to "6", 14L to "R", 15L to "P")),

        c(0x152, "Stalk and lights", "Handbrake", 51, 1, source = WRX16, values = ON),
        c(0x152, "Stalk and lights", "Brake light", 52, 1, values = ON, checked = true),
        c(0x152, "Stalk and lights", "Parking lights", 58, 1, values = ON),
        c(0x152, "Stalk and lights", "Headlights", 59, 1, values = ON),
        c(0x152, "Stalk and lights", "High beam", 60, 1, values = ON),
        c(0x152, "Stalk and lights", "Wiper", 62, 1, values = ON),

        c(0x281, "Climate control", "Fan speed", 5, 3, source = WRX16, notes = "0 off to 7 full."),
        c(0x281, "Climate control", "Air to", 2, 2, source = WRX16,
            values = mapOf(0L to "feet + windscreen", 1L to "face", 2L to "face + feet", 3L to "feet")),
        c(0x281, "Climate control", "Windscreen defrost", 10, 1, source = WRX16, values = ON),
        c(0x281, "Climate control", "Auto", 11, 1, source = WRX16, values = ON, checked = true),
        c(0x281, "Climate control", "A/C", 12, 1, source = WRX16, values = ON, checked = true),
        c(0x281, "Climate control", "Rear demister", 13, 1, source = WRX16, values = ON, checked = true),
        c(0x281, "Climate control", "Recirculate", 14, 1, source = WRX16, values = ON),
        c(0x281, "Climate control", "Temperature setting", 16, 8, source = WRX16,
            notes = "Steps of 4 per 0.5 °C; the capture's LOW and HIGH values disagree, so it's left raw."),

        c(0x282, "Dash lights", "Driver's seatbelt", 40, 1, checked = true),
        c(0x282, "Dash lights", "Left indicator", 44, 1, values = ON),
        c(0x282, "Dash lights", "Right indicator", 45, 1, values = ON),

        c(0x360, "Engine temperatures", "Oil temperature", 16, 8, offset = -40.0, unit = "°C"),
        c(0x360, "Engine temperatures", "Coolant temperature", 24, 8, offset = -40.0, unit = "°C"),

        c(0x374, "Doors and rear demister", "Rear demister", 13, 1, source = STI14, values = ON, checked = true,
            notes = "Follows the frame being sent: hold to keep it. The car's own frame takes over when you let go."),
        c(0x374, "Doors", "Changes with the rear demister", 39, 1, source = STI14,
            notes = "1 in both frames that switched the demister. What it means isn't known."),
        c(0x374, "Doors", "Front right door", 24, 1, values = OPEN, checked = true),
        c(0x374, "Doors", "Front left door", 25, 1, values = OPEN, checked = true),
        // opendbc has the rear doors the other way round; the STI (and 0x375's order) say this.
        c(0x374, "Doors", "Rear right door", 26, 1, values = OPEN, checked = true),
        c(0x374, "Doors", "Rear left door", 27, 1, values = OPEN, checked = true),
        c(0x374, "Doors", "Boot", 28, 1, values = OPEN),


        c(0x375, "Doors and locks", "Door locks", 0, 2, source = WRX16,
            values = mapOf(0L to "both locked", 1L to "passenger locked", 2L to "driver locked", 3L to "unlocked"),
            notes = "Status the body unit reports; sending it isn't known to lock anything.", checked = true),
        c(0x375, "Doors and locks", "Front left door", 8, 1, source = WRX16, values = OPEN),
        c(0x375, "Doors and locks", "Front right door", 9, 1, source = WRX16, values = OPEN),
        c(0x375, "Doors and locks", "Rear right door", 10, 1, source = WRX16, values = OPEN),
        c(0x375, "Doors and locks", "Rear left door", 11, 1, source = WRX16, values = OPEN),

        c(0x3D1, "Dash", "Units", 15, 1, values = mapOf(0L to "metric", 1L to "imperial")),
    )

    /** Whole frames that did something when sent to a 2014 EDM STI, for as long as they were being sent (user, 2026-12-20). */
    val frames = listOf(
        SavedFrame("Rear demister on", 0x374, "00 28 00 00 80 00 00 00"),
        SavedFrame("Rear demister off", 0x374, "00 00 00 00 80 00 00 00"),
    )

    /** The engine speed the bus reports (0x140), to stop sending while the engine runs. */
    val engineSpeed: CanCode = codes.first { it.id == 0x140 && it.name == "Engine speed" }
}
