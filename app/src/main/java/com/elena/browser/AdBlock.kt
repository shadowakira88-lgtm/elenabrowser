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

    /** Hides ad boxes and removes see-through layers laid over the page to catch a tap and open a pop-up. */
    val CLEAN_JS = """
(function(){try{
if(!document.getElementById('elena-adcss')){var st=document.createElement('style');st.id='elena-adcss';
st.textContent='[id^="google_ads"],[id*="ad-container"],[id*="adbox"],[class*="ad-banner"],[class*="adbanner"],[class*="ads-banner"],[class*="advert"],[class*="sponsor"],ins.adsbygoogle,iframe[src*="ads"],iframe[src*="exoclick"],iframe[src*="juicyads"],iframe[src*="adtng"],iframe[src*="trafficjunky"],a[href*="exoclick"],a[href*="juicyads"],a[href*="trafficjunky"]{display:none!important}';
(document.head||document.documentElement).appendChild(st);}
var W=innerWidth,H=innerHeight;
document.querySelectorAll('div,a,iframe,span').forEach(function(e){
var c=getComputedStyle(e);
if(c.position!=='fixed'&&c.position!=='absolute')return;
var r=e.getBoundingClientRect();
if(r.width<W*0.7||r.height<H*0.7)return;
var z=parseInt(c.zIndex)||0;
if(z<100)return;
if(e.querySelector('video,audio,input,textarea,button,form'))return;
if(e.tagName==='VIDEO'||e.tagName==='IFRAME'&&/youtube|player|embed/.test(e.src||''))return;
var txt=(e.innerText||'').trim();
if(txt.length>40)return;
e.remove();});
}catch(x){}})();
"""
}
