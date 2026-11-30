package com.pulso.probe

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * PULSO Probe P0 — mini app nativa de prueba (NO es PULSO).
 *
 * Resuelve los 7 presets de YouTube con POST directo a youtubei/v1/player
 * (OkHttp, sin WebView, sin CORS), probando clientes en orden
 * iOS → ANDROID → WEB → VISIONOS. Sesión anónima, sin cuenta ni cookies.
 * No reproduce audio, no descifra firmas, no mintea PO token.
 */
class MainActivity : AppCompatActivity() {

    data class Preset(val label: String, val videoId: String)
    data class ClientCfg(
        val name: String,
        val clientName: String,
        val clientVersion: String,
        val extra: Map<String, Any> = emptyMap()
    )

    data class ClientResult(
        val client: String,
        val ms: Long,
        val status: String,
        val reason: String,
        val audioCount: Int,
        val bestItag: Int,
        val bestMime: String,
        val bestBitrate: Int,
        val bestHasUrl: Boolean,
        val bestHasCipher: Boolean,
        val progUrl: Boolean,
        val error: String?
    )

    private val presets = listOf(
        Preset("Caminata", "Y1gV3k3g7cA"),
        Preset("Correr", "I33eXtFOWRE"),
        Preset("Ciclismo", "WKIcALqtWbc"),
        Preset("CrossFit", "ClmbRcCfXQY"),
        Preset("Pádel", "MnKnCBV8GDU"),
        Preset("Gym", "T45bv_9vTFg"),
        Preset("General", "a-EkjVGqXtY")
    )

    // Escalera fijada por la validación local del 2026-11-30 (IP no-Hetzner):
    // iOS devuelve OK con URL directa; ANDROID devuelve OK pero el audio solo
    // por SABR; WEB sin sesión da UNPLAYABLE; VISIONOS exige login.
    private val clients = listOf(
        ClientCfg(
            "iOS", "iOS", "20.11.6",
            mapOf("deviceModel" to "iPhone10,4", "osName" to "iOS", "osVersion" to "16.7.7.20H330")
        ),
        ClientCfg("ANDROID", "ANDROID", "21.03.36", mapOf("androidSdkVersion" to 36)),
        ClientCfg("WEB", "WEB", "2.20260623.01.00"),
        ClientCfg(
            "VISIONOS", "VISIONOS", "1.02",
            mapOf("deviceMake" to "Apple", "deviceModel" to "RealityDevice17,1", "osName" to "visionOS", "osVersion" to "26.5.23O471")
        )
    )

    // Clave pública de Innertube (WEB), la misma que usan youtubei.js y
    // yt-dlp. No es un secreto.
    private val apiKey = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    private var runCount = 0
    private var lastReport = ""

    private lateinit var networkText: TextView
    private lateinit var resultsText: TextView
    private lateinit var btnRun: Button
    private lateinit var btnCopy: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        networkText = findViewById(R.id.networkText)
        resultsText = findViewById(R.id.resultsText)
        btnRun = findViewById(R.id.btnRun)
        btnCopy = findViewById(R.id.btnCopy)
        networkText.text = "Red: ${networkType()}"
        btnRun.setOnClickListener { runProbe() }
        btnCopy.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("P0-nativo", lastReport))
            Toast.makeText(this, "Resultados copiados", Toast.LENGTH_SHORT).show()
        }
    }

    private fun networkType(): String {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return "sin red"
        val caps = cm.getNetworkCapabilities(net) ?: return "?"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Datos"
            else -> "otra"
        }
    }

    private fun fmtSecs(ms: Long): String = "%.1f s".format(ms / 1000.0)

    private fun runProbe() {
        runCount++
        val cold = runCount == 1
        val started = System.currentTimeMillis()
        val net = networkType()
        networkText.text = "Red: $net"
        btnRun.isEnabled = false
        btnCopy.isEnabled = false
        val time = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        val sb = StringBuilder()
        sb.append("P0-nativo · PULSO Probe 0.1.0\n")
        sb.append("Fecha: $time · Red: $net\n")
        sb.append("Vuelta $runCount (${if (cold) "arranque en frío" else "en caliente"})\n\n")
        resultsText.text = sb.toString()

        lifecycleScope.launch {
            var resolved = 0
            for (preset in presets) {
                val (ok, lines) = withContext(Dispatchers.IO) { evalPreset(preset) }
                if (ok) resolved++
                for (line in lines) sb.append(line).append("\n")
                sb.append("\n")
                resultsText.text = sb.toString()
                // Pequeña pausa entre presets para no parecer ráfaga.
                kotlinx.coroutines.delay(300)
            }
            val total = System.currentTimeMillis() - started
            sb.append("Total vuelta: ${fmtSecs(total)}\n")
            sb.append("Veredicto: $resolved/7 con URL directa de audio\n")
            if (resolved == 7) {
                sb.append("P0: LA IP DEL TELÉFONO RESUELVE ✅\n")
            } else if (resolved > 0) {
                sb.append("P0: parcial ($resolved/7) — ver detalle por preset\n")
            } else {
                sb.append("P0: NO RESUELVE — ver errores por preset\n")
            }
            lastReport = sb.toString()
            resultsText.text = lastReport
            btnRun.text = "Probar otra vez"
            btnRun.isEnabled = true
            btnCopy.isEnabled = true
        }
    }

    /** Evalúa un preset probando clientes en orden. Devuelve (resuelto, líneas). */
    private fun evalPreset(preset: Preset): Pair<Boolean, List<String>> {
        val lines = ArrayList<String>()
        var verdict: String? = null
        for (client in clients) {
            val t0 = System.currentTimeMillis()
            val r = probeClient(client, preset.videoId)
            val ms = System.currentTimeMillis() - t0
            val rr = r.copy(ms = ms)
            lines.add(
                "  ${rr.client}: ${rr.status}" +
                    (if (rr.reason.isNotEmpty()) " (${rr.reason})" else "") +
                    (if (rr.error != null) " ERROR: ${rr.error}" else "") +
                    " · ${fmtSecs(rr.ms)}" +
                    (if (rr.audioCount > 0) " · audio=${rr.audioCount} mejor=itag ${rr.bestItag} ${rr.bestMime} ${rr.bestBitrate} kbps url=${if (rr.bestHasUrl) "sí" else "NO"}${if (rr.bestHasCipher) " cipher=sí" else ""}" else "") +
                    (if (rr.progUrl) " · progresivo con URL: sí" else "")
            )
            if (rr.error == null && rr.status == "OK" && rr.bestHasUrl) {
                verdict = "RESUELTO con ${rr.client} en ${fmtSecs(rr.ms)} — audio itag ${rr.bestItag} ${rr.bestMime} ${rr.bestBitrate} kbps con URL"
                break
            }
            if (rr.error == null && rr.status == "OK" && rr.audioCount > 0 && !rr.bestHasUrl) {
                // OK pero sin URL directa (SABR): se sigue con el siguiente cliente.
                lines.add("  → OK sin URL directa (SABR), se prueba el siguiente cliente")
            }
        }
        val head = verdict
            ?: "NO RESUELTO — ningún cliente devolvió audio con URL directa"
        val out = ArrayList<String>()
        out.add("[${preset.label}] ${preset.videoId}: $head")
        out.addAll(lines)
        return Pair(verdict != null, out)
    }

    private fun probeClient(client: ClientCfg, videoId: String): ClientResult {
        return try {
            val ctx = JSONObject().apply {
                put("clientName", client.clientName)
                put("clientVersion", client.clientVersion)
                put("hl", "es")
                put("gl", "MX")
                for ((k, v) in client.extra) {
                    when (v) {
                        is Int -> put(k, v)
                        else -> put(k, v.toString())
                    }
                }
            }
            val body = JSONObject().apply {
                put("context", JSONObject().put("client", ctx))
                put("videoId", videoId)
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?key=$apiKey")
                .header("Content-Type", "application/json")
                .header("User-Agent", "Mozilla/5.0")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val text = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
                resp.body?.string() ?: ""
            }
            val json = JSONObject(text)
            val ps = json.optJSONObject("playabilityStatus")
            val status = ps?.optString("status", "?") ?: "?"
            val reason = ps?.optString("reason", "") ?: ""
            val sd = json.optJSONObject("streamingData")
            val ad = sd?.optJSONArray("adaptiveFormats")
            var audioCount = 0
            var bestItag = 0
            var bestMime = ""
            var bestBitrate = 0
            var bestHasUrl = false
            var bestHasCipher = false
            if (ad != null) {
                for (i in 0 until ad.length()) {
                    val f = ad.optJSONObject(i) ?: continue
                    val mime = f.optString("mimeType", "")
                    if (!mime.contains("audio")) continue
                    audioCount++
                    val br = f.optInt("bitrate", 0)
                    if (br > bestBitrate) {
                        bestBitrate = br
                        bestItag = f.optInt("itag", 0)
                        bestMime = mime.substringBefore(";")
                        bestHasUrl = f.has("url")
                        bestHasCipher = f.has("signatureCipher")
                    }
                }
            }
            var progUrl = false
            val fmts = sd?.optJSONArray("formats")
            if (fmts != null) {
                for (i in 0 until fmts.length()) {
                    if (fmts.optJSONObject(i)?.has("url") == true) {
                        progUrl = true
                        break
                    }
                }
            }
            ClientResult(
                client = client.name, ms = 0, status = status, reason = reason,
                audioCount = audioCount, bestItag = bestItag, bestMime = bestMime,
                bestBitrate = bestBitrate / 1000, bestHasUrl = bestHasUrl,
                bestHasCipher = bestHasCipher, progUrl = progUrl, error = null
            )
        } catch (e: Exception) {
            ClientResult(
                client = client.name, ms = 0, status = "?", reason = "",
                audioCount = 0, bestItag = 0, bestMime = "", bestBitrate = 0,
                bestHasUrl = false, bestHasCipher = false, progUrl = false,
                error = (e.javaClass.simpleName + ": " + (e.message ?: ""))
            )
        }
    }
}
