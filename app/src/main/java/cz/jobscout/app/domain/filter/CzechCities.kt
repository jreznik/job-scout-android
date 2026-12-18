package cz.jobscout.app.domain.filter

import cz.jobscout.app.data.model.TextNorm
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class CzechCity(val name: String, val lat: Double, val lng: Double, val aliases: List<String> = emptyList())

/**
 * Built-in table of Czech cities and district / smaller towns with coordinates,
 * used for residence search and for radius (distance) filtering of job locations.
 */
object CzechCities {

    val ALL: List<CzechCity> = listOf(
        CzechCity("Praha", 50.0755, 14.4378, listOf("prague")),
        CzechCity("Brno", 49.1951, 16.6068, listOf("brne", "brna")),
        CzechCity("Ostrava", 49.8209, 18.2625, listOf("ostrave")),
        CzechCity("Plzeň", 49.7384, 13.3736, listOf("plzni", "pilsen")),
        CzechCity("Liberec", 50.7663, 15.0543, listOf("liberci")),
        CzechCity("Olomouc", 49.5938, 17.2509, listOf("olomouci")),
        CzechCity("České Budějovice", 48.9745, 14.4743, listOf("ceskych budejovicich")),
        CzechCity("Hradec Králové", 50.2104, 15.8252, listOf("hradci kralove")),
        CzechCity("Ústí nad Labem", 50.6607, 14.0323),
        CzechCity("Pardubice", 50.0343, 15.7812, listOf("pardubicich")),
        CzechCity("Zlín", 49.2265, 17.6707, listOf("zline")),
        CzechCity("Havířov", 49.7798, 18.4369),
        CzechCity("Kladno", 50.1473, 14.1028, listOf("kladne")),
        CzechCity("Most", 50.5030, 13.6362, listOf("moste")),
        CzechCity("Opava", 49.9387, 17.9026, listOf("opave")),
        CzechCity("Frýdek-Místek", 49.6853, 18.3484),
        CzechCity("Karviná", 49.8540, 18.5417),
        CzechCity("Jihlava", 49.3961, 15.5912, listOf("jihlave")),
        CzechCity("Teplice", 50.6404, 13.8245, listOf("teplicich")),
        CzechCity("Děčín", 50.7822, 14.2148),
        CzechCity("Karlovy Vary", 50.2319, 12.8720, listOf("karlovych varech")),
        CzechCity("Chomutov", 50.4605, 13.4178),
        CzechCity("Jablonec nad Nisou", 50.7243, 15.1711),
        CzechCity("Mladá Boleslav", 50.4114, 14.9032),
        CzechCity("Prostějov", 49.4719, 17.1118),
        CzechCity("Přerov", 49.4551, 17.4509),
        CzechCity("Česká Lípa", 50.6855, 14.5376),
        CzechCity("Třebíč", 49.2149, 15.8817),
        CzechCity("Třinec", 49.6776, 18.6708),
        CzechCity("Tábor", 49.4144, 14.6578),
        CzechCity("Znojmo", 48.8555, 16.0488, listOf("znojme")),
        CzechCity("Příbram", 49.6899, 14.0104),
        CzechCity("Cheb", 50.0796, 12.3739),
        CzechCity("Orlová", 49.8453, 18.4301),
        CzechCity("Kolín", 50.0281, 15.2006),
        CzechCity("Trutnov", 50.5610, 15.9127),
        CzechCity("Písek", 49.3088, 14.1475, listOf("pisku")),
        CzechCity("Kroměříž", 49.2979, 17.3931),
        CzechCity("Šumperk", 49.9653, 16.9706),
        CzechCity("Vsetín", 49.3387, 17.9962),
        CzechCity("Uherské Hradiště", 49.0698, 17.4597),
        CzechCity("Břeclav", 48.7589, 16.8820, listOf("breclavi")),
        CzechCity("Hodonín", 48.8489, 17.1324),
        CzechCity("Český Těšín", 49.7461, 18.6261),
        CzechCity("Litvínov", 50.6008, 13.6112),
        CzechCity("Litoměřice", 50.5336, 14.1318),
        CzechCity("Nový Jičín", 49.5944, 18.0103),
        CzechCity("Sokolov", 50.1814, 12.6401),
        CzechCity("Krnov", 50.0899, 17.7038),
        CzechCity("Havlíčkův Brod", 49.6079, 15.5807),
        CzechCity("Chrudim", 49.9511, 15.7956),
        CzechCity("Strakonice", 49.2614, 13.9024),
        CzechCity("Kopřivnice", 49.5995, 18.1448),
        CzechCity("Klatovy", 49.3955, 13.2951),
        CzechCity("Bohumín", 49.9041, 18.3576),
        CzechCity("Jindřichův Hradec", 49.1441, 15.0030),
        CzechCity("Vyškov", 49.2775, 16.9989),
        CzechCity("Kutná Hora", 49.9484, 15.2682),
        CzechCity("Blansko", 49.3631, 16.6445, listOf("blansku")),
        CzechCity("Náchod", 50.4167, 16.1629),
        CzechCity("Žďár nad Sázavou", 49.5626, 15.9392),
        CzechCity("Jičín", 50.4372, 15.3516),
        CzechCity("Mělník", 50.3505, 14.4741),
        CzechCity("Beroun", 49.9638, 14.0720),
        CzechCity("Benešov", 49.7816, 14.6870),
        CzechCity("Svitavy", 49.7559, 16.4683),
        CzechCity("Uherský Brod", 49.0251, 17.6472),
        CzechCity("Pelhřimov", 49.4314, 15.2233),
        CzechCity("Rakovník", 50.1042, 13.7335),
        CzechCity("Louny", 50.3570, 13.7967),
        CzechCity("Nymburk", 50.1861, 15.0417),
        CzechCity("Bruntál", 49.9884, 17.4647),
        CzechCity("Jeseník", 50.2294, 17.2046),
        CzechCity("Rychnov nad Kněžnou", 50.1628, 16.2749),
        CzechCity("Rokycany", 49.7427, 13.5946),
        CzechCity("Domažlice", 49.4405, 12.9298),
        CzechCity("Tachov", 49.7953, 12.6335),
        CzechCity("Prachatice", 49.0129, 13.9975),
        CzechCity("Český Krumlov", 48.8127, 14.3175),
        CzechCity("Semily", 50.6019, 15.3355),
        CzechCity("Turnov", 50.5836, 15.1515),
        // Brno surroundings & South Moravia towns
        CzechCity("Kuřim", 49.2985, 16.5314),
        CzechCity("Tišnov", 49.3487, 16.4244),
        CzechCity("Modřice", 49.1279, 16.6144),
        CzechCity("Šlapanice", 49.1686, 16.7273),
        CzechCity("Ivančice", 49.1014, 16.3775),
        CzechCity("Rosice", 49.1822, 16.3878),
        CzechCity("Mikulov", 48.8056, 16.6378),
        CzechCity("Hustopeče", 48.9408, 16.7376),
        CzechCity("Boskovice", 49.4875, 16.6600),
        CzechCity("Kyjov", 49.0102, 17.1225),
        CzechCity("Veselí nad Moravou", 48.9536, 17.3765),
        CzechCity("Slavkov u Brna", 49.1533, 16.8765),
        CzechCity("Bučovice", 49.1489, 17.0019),
        CzechCity("Letovice", 49.5471, 16.5736),
        CzechCity("Moravský Krumlov", 49.0489, 16.3117),
        CzechCity("Pohořelice", 48.9812, 16.5244),
        CzechCity("Rajhrad", 49.0902, 16.6039),
        CzechCity("Židlochovice", 49.0395, 16.6188),
        CzechCity("Adamov", 49.3016, 16.6525),
        CzechCity("Bílovice nad Svitavou", 49.2474, 16.6725),
        CzechCity("Oslavany", 49.1233, 16.3364),
        CzechCity("Újezd u Brna", 49.1047, 16.7564),
        CzechCity("Velké Meziříčí", 49.3552, 16.0123),
        CzechCity("Velké Pavlovice", 48.9047, 16.8161),
        CzechCity("Hrušovany nad Jevišovkou", 48.8299, 16.4028),
        CzechCity("Brno-venkov", 49.1951, 16.6068),
        CzechCity("Říčany", 49.9917, 14.6543),
        CzechCity("Poděbrady", 50.1424, 15.1188)
    )

    private data class Key(val key: String, val city: CzechCity)

    // Longest keys first so "Ceske Budejovice" wins over shorter partial names.
    private val keys: List<Key> = ALL.flatMap { c ->
        (listOf(c.name) + c.aliases).map { Key(TextNorm.fold(it), c) }
    }.sortedByDescending { it.key.length }

    fun findByName(name: String): CzechCity? {
        val f = TextNorm.fold(name.trim())
        if (f.isEmpty()) return null
        return keys.firstOrNull { it.key == f }?.city
    }

    fun search(query: String, limit: Int = 8): List<CzechCity> {
        val f = TextNorm.fold(query.trim())
        if (f.isEmpty()) return ALL.take(limit)
        val starts = ALL.filter { TextNorm.fold(it.name).startsWith(f) }
        val contains = ALL.filter { !starts.contains(it) && TextNorm.fold(it.name).contains(f) }
        return (starts + contains).take(limit)
    }

    /**
     * Finds the most specific known city mentioned in a job location (preferred) or text.
     * Matching is done on whole words so "Most" does not match "mostecká" only partially by accident
     * and "Brno" is found in "Brno-střed".
     */
    fun locate(location: String, fallbackText: String = ""): CzechCity? {
        locateIn(location)?.let { return it }
        return locateIn(fallbackText)
    }

    private fun locateIn(text: String): CzechCity? {
        if (text.isBlank()) return null
        val words = TextNorm.words(text)
        for (k in keys) {
            val kw = TextNorm.words(k.key).trim()
            if (kw.isEmpty()) continue
            if (words.contains(" $kw ")) return k.city
            // allow Czech declension suffixes on single-word names ("Brne", "Zline") if alias missing
        }
        return null
    }

    fun haversineKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371.0088
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }
}
