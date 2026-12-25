package id.autohub.app.linux

/**
 * Situs game web. Chrome komputer hanya punya grafis perangkat lunak (SwiftShader): halaman WebGL sederhana jalan,
 * tetapi game Poki membuat proses grafisnya crash (terbukti di emulator, run 139). Browser AutoHub (WebView)
 * memakai grafis HP, dan game Poki terbukti jalan di sana (foto pengguna 25 Des 23.38 WIB).
 */
object GameWeb {
    private val situs = listOf(
        "poki.com", "poki-gdn.com", "crazygames.com", "y8.com", "gamedistribution.com", "miniclip.com",
        "kizi.com", "friv.com", "lagged.com", "coolmathgames.com", "armorgames.com", "gameflare.com", "itch.zone",
        "games.co.id", "agame.com", "silvergames.com", "kongregate.com",
    )

    fun cocok(url: String): Boolean {
        val host = try { android.net.Uri.parse(url).host?.lowercase() } catch (_: Throwable) { null } ?: return false
        return situs.any { host == it || host.endsWith(".$it") }
    }
}
