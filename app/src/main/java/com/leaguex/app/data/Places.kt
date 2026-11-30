package com.leaguex.app.data

/**
 * Pakistan's provinces and territories with their main cities, for the province and city pickers on profiles and
 * competitions, and for Search's place filter.
 */
object Places {

    private val CITIES: Map<String, List<String>> = linkedMapOf(
        "Islamabad Capital Territory" to listOf("Islamabad"),
        "Punjab" to listOf(
            "Lahore", "Rawalpindi", "Faisalabad", "Multan", "Gujranwala", "Sialkot", "Bahawalpur", "Sargodha",
            "Sheikhupura", "Gujrat", "Sahiwal", "Jhelum",
        ),
        "Sindh" to listOf("Karachi", "Hyderabad", "Sukkur", "Larkana", "Nawabshah", "Mirpur Khas"),
        "Khyber Pakhtunkhwa" to listOf(
            "Peshawar", "Mardan", "Abbottabad", "Mingora", "Kohat", "Bannu", "Dera Ismail Khan", "Mansehra",
        ),
        "Balochistan" to listOf("Quetta", "Gwadar", "Turbat", "Khuzdar", "Sibi"),
        "Gilgit-Baltistan" to listOf("Gilgit", "Skardu"),
        "Azad Jammu and Kashmir" to listOf("Muzaffarabad", "Mirpur", "Kotli", "Rawalakot"),
    )

    val provinces: List<String> = CITIES.keys.toList()

    fun citiesIn(province: String?): List<String> = CITIES[province].orEmpty()

    /** Every city, province by province. */
    val allCities: List<String> = CITIES.values.flatten()

    /** The province [city] is in, or null for a city that isn't listed. */
    fun provinceOf(city: String): String? = CITIES.entries.firstOrNull { city in it.value }?.key
}
