package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Cuaca dan kualitas udara di sekitar mobil dari Open-Meteo (tanpa akun dan tanpa kunci, untuk pemakaian nonkomersial).
 * Yang dikirim hanya lokasi yang dibulatkan ke 0,1 derajat (±11 km). Bisa dimatikan di Setelan.
 */
object Cuaca {
    class Data(val suhu: Int, val kode: Int, val angin: Int, val hujan: Int?, val pm25: Int?, val pada: Long)

    private const val SEGAR_MS = 30 * 60_000L
    private const val BERLAKU_MS = 3 * 3600_000L
    private const val ULANG_MS = 2 * 60_000L

    private val main = Handler(Looper.getMainLooper())
    val pendengar = CopyOnWriteArrayList<() -> Unit>()
    @Volatile private var sibuk = false
    private var dicobaPada = 0L
    var alasan = ""; private set

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("cuaca", Context.MODE_PRIVATE)
    fun aktif(c: Context) = prefs(c).getBoolean("aktif", true)
    fun setAktif(c: Context, ya: Boolean) = prefs(c).edit().putBoolean("aktif", ya).apply()

    fun data(c: Context): Data? = try {
        val p = prefs(c)
        val pada = p.getLong("pada", 0)
        if (System.currentTimeMillis() - pada !in 0..BERLAKU_MS) null
        else urai(p.getString("cuaca", null)!!, p.getString("udara", null), pada)
    } catch (_: Throwable) { null }

    /** Membaca jawaban Open-Meteo. Kualitas udara boleh tidak ada. */
    fun urai(cuaca: String, udara: String?, pada: Long): Data {
        val j = JSONObject(cuaca); val k = j.getJSONObject("current")
        val hujan = j.optJSONObject("hourly")?.optJSONArray("precipitation_probability")?.takeIf { it.length() > 0 && !it.isNull(0) }?.getInt(0)
        val pm = try { udara?.let { JSONObject(it).getJSONObject("current") }?.takeIf { !it.isNull("pm2_5") }?.getDouble("pm2_5") } catch (_: Throwable) { null }
        return Data(Math.round(k.getDouble("temperature_2m")).toInt(), k.getInt("weather_code"),
            Math.round(k.getDouble("wind_speed_10m")).toInt(), hujan, pm?.let { Math.round(it).toInt() }, pada)
    }

    /** Dipanggil berkala selama layar utama tampil; paling sering tiap 30 menit, atau 2 menit setelah gagal. */
    fun perbarui(c: Context) {
        if (!aktif(c) || sibuk) return
        val app = c.applicationContext
        val kini = System.currentTimeMillis()
        if (kini - prefs(app).getLong("pada", 0) in 0..SEGAR_MS || kini - dicobaPada in 0..ULANG_MS) return
        dicobaPada = kini
        val lok = lokasi(app)
        if (lok == null) { alasan = "Menunggu lokasi HP"; kabari(); return }
        sibuk = true
        Thread {
            try {
                val t = String.format(Locale.US, "latitude=%.1f&longitude=%.1f", lok.first, lok.second)
                val cuaca = ambil("https://api.open-meteo.com/v1/forecast?$t&current=temperature_2m,weather_code,wind_speed_10m&hourly=precipitation_probability&forecast_hours=1&timezone=auto")
                val udara = try { ambil("https://air-quality-api.open-meteo.com/v1/air-quality?$t&current=pm2_5&timezone=auto") } catch (e: Throwable) { Log.w("AutoHub", "CUACA kualitas udara gagal: $e"); null }
                val d = urai(cuaca, udara, kini) // jawaban yang tidak terbaca tidak disimpan
                prefs(app).edit().putString("cuaca", cuaca).putString("udara", udara).putLong("pada", kini).apply()
                alasan = ""
                Log.i("AutoHub", "CUACA ${d.suhu}° kode ${d.kode} hujan ${d.hujan}% pm2.5 ${d.pm25}")
            } catch (e: Throwable) {
                Log.w("AutoHub", "CUACA gagal: $e"); alasan = "Cuaca menunggu internet"
            } finally { sibuk = false; kabari() }
        }.start()
    }

    private fun kabari() { main.post { pendengar.forEach { it() } } }

    @SuppressLint("MissingPermission")
    private fun lokasi(c: Context): Pair<Double, Double>? = try {
        val lm = c.getSystemService(LocationManager::class.java)
        lm.getProviders(true).mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: SecurityException) { null } }
            .maxByOrNull { it.time }?.let { it.latitude to it.longitude }
    } catch (_: Throwable) { null }

    private fun ambil(url: String): String {
        val k = URL(url).openConnection() as HttpURLConnection
        k.connectTimeout = 8000; k.readTimeout = 8000
        try {
            if (k.responseCode != 200) throw java.io.IOException("HTTP ${k.responseCode}")
            return k.inputStream.bufferedReader().use { it.readText() }
        } finally { k.disconnect() }
    }

    /** Kode cuaca WMO: lambang dan sebutannya. */
    fun sebutan(kode: Int): Pair<String, String> = when (kode) {
        0 -> "☀️" to "Cerah"
        1, 2 -> "⛅" to "Cerah berawan"
        3 -> "☁️" to "Berawan"
        45, 48 -> "🌫" to "Berkabut"
        in 51..57 -> "🌦" to "Gerimis"
        in 61..67, in 80..82 -> "🌧" to "Hujan"
        in 71..77, 85, 86 -> "❄️" to "Salju"
        in 95..99 -> "⛈" to "Hujan petir"
        else -> "🌡" to ""
    }

    /** Kategori PM2.5 menurut batas ISPU (Permen LHK 14/2020), dengan warnanya. */
    fun udara(pm25: Int): Pair<String, Int> = when {
        pm25 <= 15 -> "Baik" to 0xFF3DDC84.toInt()
        pm25 <= 55 -> "Sedang" to 0xFF5AA9FF.toInt()
        pm25 <= 150 -> "Tidak sehat" to 0xFFFFC857.toInt()
        pm25 <= 250 -> "Sangat tidak sehat" to 0xFFFF6B5E.toInt()
        else -> "Berbahaya" to 0xFFD58BFF.toInt()
    }
}
