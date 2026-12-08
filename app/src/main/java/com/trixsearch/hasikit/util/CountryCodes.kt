package com.trixsearch.hasikit.util

import android.content.Context
import android.telephony.TelephonyManager
import java.util.Locale

/**
 * v1.1.2: phone-number country detection for the login screen.
 *
 * Request: "when logging in the phone number input starts from +, it should show the
 * first country code by itself — this is a major flaw". The SIM / network / locale
 * country is detected and the +<dial code> prefix is pre-filled, plus a searchable
 * country picker for manual override.
 */
data class Country(
    val iso: String,      // ISO 3166-1 alpha-2, upper-case
    val dial: String,      // dial prefix without "+", e.g. "91"
    val name: String       // English display name
) {
    /**
     * Flag emoji derived from the ISO code (regional indicator symbols).
     * v1.1.3 fix: the previous `iso.map { Character.toChars(...) }.joinToString("")`
     * produced a List<CharArray> whose join printed "[C@hash[C@hash" garbage
     * next to country names. buildString appends the actual chars instead.
     * (The UI no longer shows flags — kept for correctness.)
     */
    val flag: String
        get() = buildString {
            iso.forEach { ch ->
                Character.toChars(0x1F1E6 + (ch - 'A')).forEach { c -> append(c) }
            }
        }
}

object Countries {

    // Curated common set (sorted by likely relevance; the picker offers search).
    val all: List<Country> = listOf(
        Country("IN", "91", "India"),
        Country("ID", "62", "Indonesia"),
        Country("US", "1", "United States"),
        Country("GB", "44", "United Kingdom"),
        Country("CA", "1", "Canada"),
        Country("AE", "971", "United Arab Emirates"),
        Country("SA", "966", "Saudi Arabia"),
        Country("PK", "92", "Pakistan"),
        Country("BD", "880", "Bangladesh"),
        Country("NP", "977", "Nepal"),
        Country("LK", "94", "Sri Lanka"),
        Country("MY", "60", "Malaysia"),
        Country("SG", "65", "Singapore"),
        Country("PH", "63", "Philippines"),
        Country("VN", "84", "Vietnam"),
        Country("TH", "66", "Thailand"),
        Country("CN", "86", "China"),
        Country("JP", "81", "Japan"),
        Country("KR", "82", "South Korea"),
        Country("HK", "852", "Hong Kong"),
        Country("AU", "61", "Australia"),
        Country("NZ", "64", "New Zealand"),
        Country("RU", "7", "Russia"),
        Country("UA", "380", "Ukraine"),
        Country("DE", "49", "Germany"),
        Country("FR", "33", "France"),
        Country("ES", "34", "Spain"),
        Country("IT", "39", "Italy"),
        Country("PT", "351", "Portugal"),
        Country("NL", "31", "Netherlands"),
        Country("BE", "32", "Belgium"),
        Country("CH", "41", "Switzerland"),
        Country("AT", "43", "Austria"),
        Country("SE", "46", "Sweden"),
        Country("NO", "47", "Norway"),
        Country("DK", "45", "Denmark"),
        Country("FI", "358", "Finland"),
        Country("PL", "48", "Poland"),
        Country("CZ", "420", "Czech Republic"),
        Country("RO", "40", "Romania"),
        Country("GR", "30", "Greece"),
        Country("TR", "90", "Turkey"),
        Country("IR", "98", "Iran"),
        Country("IQ", "964", "Iraq"),
        Country("IL", "972", "Israel"),
        Country("EG", "20", "Egypt"),
        Country("NG", "234", "Nigeria"),
        Country("KE", "254", "Kenya"),
        Country("ZA", "27", "South Africa"),
        Country("GH", "233", "Ghana"),
        Country("TZ", "255", "Tanzania"),
        Country("UG", "256", "Uganda"),
        Country("ET", "251", "Ethiopia"),
        Country("MA", "212", "Morocco"),
        Country("DZ", "213", "Algeria"),
        Country("TN", "216", "Tunisia"),
        Country("BR", "55", "Brazil"),
        Country("MX", "52", "Mexico"),
        Country("AR", "54", "Argentina"),
        Country("CL", "56", "Chile"),
        Country("CO", "57", "Colombia"),
        Country("PE", "51", "Peru"),
        Country("VE", "58", "Venezuela"),
        Country("EC", "593", "Ecuador"),
        Country("BO", "591", "Bolivia"),
        Country("PY", "595", "Paraguay"),
        Country("UY", "598", "Uruguay"),
        Country("AF", "93", "Afghanistan"),
        Country("AM", "374", "Armenia"),
        Country("AZ", "994", "Azerbaijan"),
        Country("KZ", "7", "Kazakhstan"),
        Country("KG", "996", "Kyrgyzstan"),
        Country("UZ", "998", "Uzbekistan"),
        Country("TJ", "992", "Tajikistan"),
        Country("TM", "993", "Turkmenistan"),
        Country("MN", "976", "Mongolia"),
        Country("MM", "95", "Myanmar"),
        Country("KH", "855", "Cambodia"),
        Country("LA", "856", "Laos"),
        Country("BN", "673", "Brunei"),
        Country("QA", "974", "Qatar"),
        Country("KW", "965", "Kuwait"),
        Country("BH", "973", "Bahrain"),
        Country("OM", "968", "Oman"),
        Country("JO", "962", "Jordan"),
        Country("LB", "961", "Lebanon"),
        Country("SY", "963", "Syria"),
        Country("YE", "967", "Yemen"),
        Country("BY", "375", "Belarus"),
        Country("MD", "373", "Moldova"),
        Country("BG", "359", "Bulgaria"),
        Country("HU", "36", "Hungary"),
        Country("SK", "421", "Slovakia"),
        Country("SI", "386", "Slovenia"),
        Country("HR", "385", "Croatia"),
        Country("RS", "381", "Serbia"),
        Country("BA", "387", "Bosnia and Herzegovina"),
        Country("MK", "389", "North Macedonia"),
        Country("AL", "355", "Albania"),
        Country("LT", "370", "Lithuania"),
        Country("LV", "371", "Latvia"),
        Country("EE", "372", "Estonia"),
        Country("IE", "353", "Ireland"),
        Country("IS", "354", "Iceland"),
        Country("GE", "995", "Georgia"),
        Country("CY", "357", "Cyprus"),
        Country("MT", "356", "Malta"),
        Country("LU", "352", "Luxembourg")
    )

    fun byIso(iso: String?): Country? =
        iso?.trim()?.uppercase()?.let { code -> all.firstOrNull { it.iso == code } }

    fun byDial(dial: String): Country? = all.firstOrNull { it.dial == dial.trim().removePrefix("+") }

    /**
     * Best-effort device country: SIM country → network country → system locale → India
     * (the app's primary audience) as the final fallback.
     */
    fun detect(context: Context): Country {
        val tm = runCatching {
            context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        }.getOrNull()
        val sim = runCatching { tm?.simCountryIso }.getOrNull()?.trim()?.uppercase()
        val network = runCatching { tm?.networkCountryIso }.getOrNull()?.trim()?.uppercase()
        val locale = Locale.getDefault().country?.trim()?.uppercase()
        return byIso(sim) ?: byIso(network) ?: byIso(locale) ?: byIso("IN")!!
    }
}
