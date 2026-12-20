package ru.meshup.bandkey

/** Parses auth keys and Device IDs from Mi Fitness text windows. */
object MiFitnessParser {
    data class Candidate(
        val name: String?,
        val model: String?,
        val did: String?,
        val phoneId: String?,
        val mac: String?,
        val key: String,
        val source: String,
    )

    private val keyRegex = Regex(
        """"(?:encryptKey|encrypt_key|authKey|auth_key)"\s*:\s*"((?:0x)?[0-9a-fA-F]{32})""""
    )
    private val didRegex = Regex(""""(?:did|deviceId|identifier)"\s*:\s*"?([0-9]{1,20})"?""")
    private val stringFields = mapOf(
        "model" to Regex(""""model"\s*:\s*"([^"]{1,160})""""),
        "name" to Regex(""""(?:name|deviceName)"\s*:\s*"([^"]{1,160})""""),
        "mac" to Regex(""""(?:mac|randomMac|macAddress)"\s*:\s*"([^"]{1,160})""""),
        "phoneId" to Regex(""""(?:phoneId|phone_id|virtualAppID)"\s*:\s*"([^"]{1,160})""""),
    )

    fun parse(windows: List<Pair<String, String>>): List<Candidate> {
        val out = ArrayList<Candidate>()
        val seen = HashSet<String>()
        for ((source, text) in windows) {
            for (match in keyRegex.findAll(text)) {
                val key = match.groupValues[1].trim().lowercase().removePrefix("0x")
                if (key.length != 32) continue
                val at = match.range.first
                val window = text.substring(maxOf(0, at - 1500), minOf(text.length, at + 1500))
                val did = didRegex.find(window)?.groupValues?.get(1)
                val model = field(window, "model")
                val name = field(window, "name")
                val mac = field(window, "mac")
                val phoneId = field(window, "phoneId")
                val id = "${did ?: mac ?: name.orEmpty()}:$key"
                if (!seen.add(id)) continue
                out.add(Candidate(name, model, did, phoneId, mac, key, source))
            }
        }
        return out.sortedWith(
            compareByDescending<Candidate> { it.model == "miwear.watch.o66gl" }
                .thenByDescending { it.model?.contains("band", ignoreCase = true) == true }
                .thenBy { it.name.orEmpty() }
        )
    }

    private fun field(window: String, name: String): String? {
        val value = stringFields.getValue(name).find(window)?.groupValues?.get(1)?.trim()
        return if (value.isNullOrEmpty() || value == "null") null else value
    }
}