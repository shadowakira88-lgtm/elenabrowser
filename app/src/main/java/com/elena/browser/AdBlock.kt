package com.elena.browser

/** Small built-in list of ad and pop-up networks. A request to one of these hosts (or their sub-domains) is answered with nothing. */
object AdBlock {
    private val hosts = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "adnxs.com",
        "adtng.com", "exoclick.com", "exosrv.com", "exdynsrv.com", "trafficjunky.net", "trafficjunky.com", "juicyads.com",
        "tsyndicate.com", "popads.net", "popcash.net", "adsterra.com", "propellerads.com", "propu.sh", "clickadu.com",
        "ero-advertising.com", "realsrv.com", "syndication.realsrv.com", "a-ads.com", "hilltopads.net", "hilltopads.com",
        "onclickads.net", "onclkds.com", "popunderjs.com", "adcash.com", "mgid.com", "taboola.com", "outbrain.com",
        "revcontent.com", "bidvertiser.com", "adk2x.com", "yllix.com", "cpmstar.com", "adspyglass.com", "trafficstars.com",
        "tsyndicate.com", "magsrv.com", "ads.exoclick.com", "pushance.com", "richpush.co", "pushnami.com", "notix.io",
        "direct-ad.net", "adxpansion.com", "plugrush.com", "ad-maven.com", "admaven.com", "pubfuture.com", "rtbsystem.com",
    )

    fun isAd(host: String?): Boolean {
        var h = host?.lowercase() ?: return false
        while (true) {
            if (h in hosts) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
        }
    }
}
