package io.github.jeroenzzx.salustua

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** The only places this app ever contacts, and only after the switch in the settings is on. Call off the main thread. */
object Online {
    private fun fetch(address: String): ByteArray {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.setRequestProperty("User-Agent", "Salustua/${BuildConfig.VERSION_NAME} (Android)")
        try {
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    /** Open-Meteo gets the place to a tenth of a degree, some ten kilometres. */
    fun weather(point: Point): Weather {
        val place = "latitude=%.1f&longitude=%.1f".format(Locale.ROOT, point.lat, point.lon)
        val current = JSONObject(
            fetch(
                "https://api.open-meteo.com/v1/forecast?$place" +
                    "&current=temperature_2m,relative_humidity_2m,wind_speed_10m",
            ).decodeToString(),
        ).getJSONObject("current")
        return Weather(
            current.getDouble("temperature_2m"),
            current.getInt("relative_humidity_2m"),
            current.getDouble("wind_speed_10m"),
        )
    }

    /** A piece of map from OpenStreetMap, kept for a month. */
    fun tile(folder: File, zoom: Int, x: Int, y: Int): Bitmap? {
        val file = File(folder, "$zoom-$x-$y.png")
        val month = 30L * 24 * 60 * 60 * 1000
        if (!file.exists() || System.currentTimeMillis() - file.lastModified() > month) {
            folder.mkdirs()
            val bytes = fetch("https://tile.openstreetmap.org/$zoom/$x/$y.png")
            val part = File.createTempFile("tile", null, folder)
            part.writeBytes(bytes)
            part.renameTo(file)
        }
        return BitmapFactory.decodeFile(file.path)
    }
}
