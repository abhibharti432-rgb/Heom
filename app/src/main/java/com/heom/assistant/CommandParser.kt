package com.heom.assistant

sealed class Cmd {
    object TorchOn : Cmd(); object TorchOff : Cmd()
    object Camera : Cmd(); object Gallery : Cmd(); object YouTube : Cmd()
    object WhatsApp : Cmd(); object Settings : Cmd(); object Contacts : Cmd()
    object VolUp : Cmd(); object VolDown : Cmd()
    object Time : Cmd(); object Date : Cmd(); object Where : Cmd(); data class CallContact(val name: String) : Cmd()
    data class Alarm(val h: Int, val m: Int) : Cmd()
    data class YouTubeMusic(val query: String) : Cmd()
    data class OpenApp(val name: String) : Cmd()
    data class Unknown(val text: String) : Cmd()
}

object CommandParser {
    private val offW = listOf("off", "band", "bandh", "bund", "bujha", "close", "stop", "disable", "of", "ऑफ", "आफ", "ऑफ़", "बंद", "बन्द", "बंध", "बुझा", "बुझाओ")
    private fun has(t: String, w: List<String>) = w.any { t.contains(it) }

    private fun hn(s: String): String {
        var r = s
        listOf("ग्यारह" to "11", "बारह" to "12", "पांच" to "5", "पाँच" to "5", "तीन" to "3", "चार" to "4", "छह" to "6", "छः" to "6", "सात" to "7", "आठ" to "8", "दस" to "10", "नौ" to "9", "एक" to "1", "दो" to "2").forEach { r = r.replace(it.first, it.second) }
        return r
    }

    fun parse(raw: String): Cmd {
        val t = raw.lowercase().replace(Regex("(hey|hi|ok)?\\s*(om|ome|ओम)[,]?\\s*"), " ").trim()
        if (Regex("kahan ho|kaha ho|where are you|कहाँ हो|कहां हो|कहा हो|कहाँ हैं|कहां हैं").containsMatchIn(t)) return Cmd.Where

        val callIntent = Regex("(\\bcall\\b|\\bphone\\b|\\blagao\\b|\\blaga do\\b|कॉल|फोन|फ़ोन|लगाओ|लगा दो|बात करो)").containsMatchIn(t)
        if (callIntent) {
            var contact = t
            contact = contact.replace(Regex("\\b(call|phone|lagao|laga do|please|ko|to|zara|baat|karo|se)\\b"), " ")
            listOf("कॉल", "फोन", "फ़ोन", "लगाओ", "लगा दो", "को", "जरा", "प्लीज", "बात", "करो", "से").forEach { contact = contact.replace(it, " ") }
            contact = contact.replace(Regex("\\s+"), " ").trim(' ', ',', '.', '?')
            if (contact.isNotBlank()) return Cmd.CallContact(contact)
        }
        val torchWord = has(t, listOf("torch", "flashlight", "flash light", "light", "batti", "टॉर्च", "टोर्च", "टार्च", "तोर्च", "लाइट", "लाईट", "बत्ती", "ताज", "तोज"))
        if (torchWord && !has(t, listOf("camera", "gallery", "कैमरा", "गैलरी"))) {
            return if (has(t, offW)) Cmd.TorchOff else Cmd.TorchOn
        }
        if (has(t, listOf("alarm", "अलार्म", "अलारम"))) {
            val tt = hn(t)
            val m = Regex("(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm|baje|बजे)?").find(tt)
            if (m != null) {
                var h = m.groupValues[1].toInt(); val mi = m.groupValues[2].ifEmpty { "0" }.toInt()
                val ap = m.groupValues[3]
                val pmHi = has(t, listOf("शाम", "रात", "दोपहर"))
                if ((ap == "pm" || pmHi) && h < 12) h += 12
                if ((ap == "am" || has(t, listOf("सुबह", "प्रातः"))) && h == 12) h = 0
                if (h in 0..23 && mi in 0..59) return Cmd.Alarm(h, mi)
            }
        }
        if (has(t, listOf("volume", "awaaz", "awaz", "आवाज़", "आवाज", "अवाज", "वॉल्यूम", "वोल्यूम"))) {
            return if (has(t, listOf("kam", "decrease", "down", "lower", "dheere", "कम", "घटा", "धीरे", "नीचे"))) Cmd.VolDown else Cmd.VolUp
        }
        if (has(t, listOf("time", "samay", "waqt", "baje hain", "टाइम", "समय", "वक्त", "बजे हैं", "कितने बजे"))) return Cmd.Time
        if (has(t, listOf("date", "tarikh", "taarikh", "aaj kya din", "तारीख", "तारिख", "डेट", "कौन सा दिन"))) return Cmd.Date
        if (has(t, listOf("camera", "कैमरा", "कैमेरा", "केमरा"))) return Cmd.Camera
        if (has(t, listOf("gallery", "photos", "गैलरी", "गेलरी", "फोटो", "फ़ोटो"))) return Cmd.Gallery
        val musicWords = listOf("song", "gaana", "gana", "music", "सॉन्ग", "गाना", "गाने")
        val youtubeWords = listOf("youtube", "यूट्यूब", "यू ट्यूब", "यु ट्यूब", "यूटूब")
        val playWords = listOf("chalao", "bajao", "play", "चलाओ", "बजाओ")
        val musicIntent = has(t, musicWords) || (has(t, youtubeWords) && has(t, playWords))

        if (musicIntent) {
            var query = t
            query = query.replace(Regex("^(youtube|यूट्यूब|यू ट्यूब|यु ट्यूब|यूटूब)\\s+(par|पर)\\s+"), "")
            query = query.replace(Regex("\\b(song|gaana|gana|music|chalao|bajao|play|ka|ke|ki|par)\\b"), " ")
            listOf("सॉन्ग", "गाने", "गाना", "बजाओ", "चलाओ", "पर", "का", "के", "की").forEach {
                query = query.replace(it, " ")
            }
            query = query.replace(Regex("\\s+"), " ").trim()
            if (query.isNotBlank()) return Cmd.YouTubeMusic(query)
        }
        if (has(t, listOf("youtube", "यूट्यूब", "यू ट्यूब", "यु ट्यूब", "यूटूब"))) return Cmd.YouTube
        if (has(t, listOf("whatsapp", "व्हाट्सएप", "व्हाट्सऐप", "वॉट्सऐप", "वाट्सएप", "वाट्सऐप", "व्हाट्स ऐप", "व्हाट्स एप"))) return Cmd.WhatsApp
        if (has(t, listOf("setting", "सेटिंग", "सेटींग", "सैटिंग"))) return Cmd.Settings
        if (has(t, listOf("contact", "कॉन्टैक्ट", "कांटेक्ट", "कॉन्टेक्ट", "कांटैक्ट", "संपर्क"))) return Cmd.Contacts
        val app = Regex("(?:open|kholo|khol|chalao|start|ओपन)\\s+(.+)|(.+?)\\s+(?:kholo|khol do|open karo|chalao|खोलो|खोल दो|खोलें|चलाओ|ओपन करो)").find(t)
        val name = app?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.trim()
        if (!name.isNullOrBlank()) return Cmd.OpenApp(name)
        return Cmd.Unknown(raw)
    }
}
