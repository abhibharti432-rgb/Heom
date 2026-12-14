package com.heom.assistant

sealed class Cmd {
    object TorchOn : Cmd(); object TorchOff : Cmd()
    object Camera : Cmd(); object Gallery : Cmd(); object YouTube : Cmd()
    object WhatsApp : Cmd(); object Settings : Cmd(); object Contacts : Cmd()
    object VolUp : Cmd(); object VolDown : Cmd()
    object Time : Cmd(); object Date : Cmd(); object Where : Cmd(); object CallMummy : Cmd()
    data class Alarm(val h: Int, val m: Int) : Cmd()
    data class OpenApp(val name: String) : Cmd()
    data class Unknown(val text: String) : Cmd()
}

object CommandParser {
    private val onW = listOf("on", "chalu", "jala", "jalao", "start", "open", "khol", "kholo", "enable")
    private val offW = listOf("off", "band", "bandh", "bund", "bujha", "close", "stop", "disable", "of", "ऑफ", "आफ", "बंद", "बुझा")
    private fun has(t: String, w: List<String>) = w.any { t.contains(it) }

    fun parse(raw: String): Cmd {
        val t = raw.lowercase().replace(Regex("(hey|hi|ok)?\\s*(om|ome|ओम)[,]?\\s*"), " ").trim()
        if (Regex("kahan ho|kaha ho|where are you|कहाँ हो").containsMatchIn(t)) return Cmd.Where
        if (has(t, listOf("mummy", "mammy", "mamy", "mummi", "mom", "मम्मी", "मॉम")) && has(t, listOf("call", "lagao", "phone", "कॉल", "लगाओ", "फोन"))) return Cmd.CallMummy
        val torchWord = has(t, listOf("torch", "flashlight", "flash light", "light", "batti", "टॉर्च", "लाइट"))
        if (torchWord && !has(t, listOf("camera", "gallery"))) {
            return if (has(t, offW)) Cmd.TorchOff else Cmd.TorchOn
        }
        if (has(t, listOf("alarm", "अलार्म"))) {
            val m = Regex("(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm|baje|बजे)?").find(t)
            if (m != null) {
                var h = m.groupValues[1].toInt(); val mi = m.groupValues[2].ifEmpty { "0" }.toInt()
                val ap = m.groupValues[3]
                if (ap == "pm" && h < 12) h += 12
                if (ap == "am" && h == 12) h = 0
                if (h in 0..23 && mi in 0..59) return Cmd.Alarm(h, mi)
            }
        }
        if (has(t, listOf("volume", "awaaz", "awaz", "आवाज़", "आवाज"))) {
            return if (has(t, listOf("kam", "decrease", "down", "lower", "dheere", "कम"))) Cmd.VolDown else Cmd.VolUp
        }
        if (has(t, listOf("time", "samay", "waqt", "baje hain", "टाइम", "समय"))) return Cmd.Time
        if (has(t, listOf("date", "tarikh", "taarikh", "aaj kya din", "तारीख"))) return Cmd.Date
        if (has(t, listOf("camera", "कैमरा"))) return Cmd.Camera
        if (has(t, listOf("gallery", "photos", "गैलरी"))) return Cmd.Gallery
        if (has(t, listOf("youtube", "यूट्यूब"))) return Cmd.YouTube
        if (has(t, listOf("whatsapp", "व्हाट्सएप", "व्हाट्सऐप"))) return Cmd.WhatsApp
        if (has(t, listOf("setting", "सेटिंग"))) return Cmd.Settings
        if (has(t, listOf("contact", "कॉन्टैक्ट"))) return Cmd.Contacts
        val app = Regex("(?:open|kholo|khol|chalao|start)\\s+(.+)|(.+?)\\s+(?:kholo|khol do|open karo|chalao)").find(t)
        val name = app?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.trim()
        if (!name.isNullOrBlank()) return Cmd.OpenApp(name)
        return Cmd.Unknown(raw)
    }
}
