package com.roberrini.sillon.net

import com.roberrini.sillon.data.SavedStation

/** A live stream. The list and its addresses come from the Audio Pro Player app. */
data class Station(
    val id: String,
    val name: String,
    val url: String,
    val subtitle: String? = null,
    val art: String? = null,
) {
    val isNtsLive get() = id == "nts1" || id == "nts2"
    val isCustom get() = id.startsWith(CUSTOM)
    val isHls get() = url.substringBefore('?').endsWith(".m3u8")

    companion object {
        const val CUSTOM = "custom-"
        fun from(s: SavedStation) = Station(s.id, s.name, s.url, "Your station", s.art)
    }
}

object Stations {
    private const val NTS = "https://stream-mixtape-geo.ntslive.net"
    private const val BBC = "https://as-hls-ww-live.akamaized.net"

    private fun tunein(id: String, file: String = "logoq.png") = "https://cdn-profiles.tunein.com/$id/images/$file"

    private fun bbc(id: String, name: String, pool: String, slug: String, tuneinId: String) = Station(
        id, "BBC $name", "$BBC/pool_$pool/live/ww/$slug/$slug.isml/$slug-audio%3d320000.norewind.m3u8", "London", tunein(tuneinId),
    )

    val ntsLive = listOf(
        Station("nts1", "NTS 1", "https://stream-relay-geo.ntslive.net/stream", "Live"),
        Station("nts2", "NTS 2", "https://stream-relay-geo.ntslive.net/stream2", "Live"),
    )

    /** Used until the NTS API answers, or if it can't be reached. */
    val ntsMixtapes = listOf(
        "Poolside" to "mixtape4", "Slow Focus" to "mixtape", "Low Key" to "mixtape2",
        "Memory Lane" to "mixtape6", "4 To The Floor" to "mixtape5", "Island Time" to "mixtape21",
        "The Tube" to "mixtape26", "Sheet Music" to "mixtape35", "Feelings" to "mixtape27",
        "Expansions" to "mixtape3", "Rap House" to "mixtape22", "Labyrinth" to "mixtape31",
        "Sweat" to "mixtape24", "Otaku" to "mixtape36", "The Pit" to "mixtape34",
        "Field Recordings" to "mixtape23",
    ).map { (name, path) -> Station("nts-$path", name, "$NTS/$path", "NTS mixtape") }

    val world = listOf(
        Station("fip", "FIP", "https://icecast.radiofrance.fr/fip-hifi.aac", "Paris", tunein("s15200")),
        Station("kexp", "KEXP", "https://kexp.streamguys1.com/kexp160.aac", "Seattle", tunein("s32537")),
        Station("dublab", "dublab", "https://dublab.out.airtime.pro/dublab_a", "Los Angeles", tunein("s17176")),
        Station("paradise", "Radio Paradise", "https://stream.radioparadise.com/mp3-192", "California", tunein("s13606")),
        Station("wfmu", "WFMU", "https://stream0.wfmu.org/freeform-128k", "New Jersey", tunein("s28808", "logoq.jpg")),
        bbc("bbc6", "6 Music", "81827798", "bbc_6music", "s44491"),
        bbc("bbc1", "Radio 1", "01505109", "bbc_radio_one", "s24939"),
        bbc("bbc2", "Radio 2", "74208725", "bbc_radio_two", "s24940"),
        bbc("bbc3", "Radio 3", "23461179", "bbc_radio_three", "s24941"),
        bbc("bbc4", "Radio 4", "55057080", "bbc_radio_fourfm", "s25419"),
        bbc("bbc5", "Radio 5 Live", "89021708", "bbc_radio_five_live", "s24943"),
        Station("npr", "NPR", "https://npr-ice.streamguys1.com/live.mp3", "News", tunein("p3020988")),
    )
}
