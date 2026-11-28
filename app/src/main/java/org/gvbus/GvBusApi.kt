package org.gvbus

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

object GvBusApi {

    private var previsaoBaseUrl = ""
    private var ceturbLinhasUrl = ""
    private var ceturbHorariosUrl = ""
    private var userAgent = ""
    var mapTilesUrl = ""

    val pontosCache = ConcurrentHashMap(mapOf(0 to PontoParada(0, "", "", "", "", 0.0, 0.0))).apply { clear() }
    val itinerariosCache = ConcurrentHashMap(mapOf(0 to ItinerarioInfo(0, 0, "", "", "", emptyArray()))).apply { clear() }

    fun init(context: Context) {
        userAgent = UserAgent.get(context)
        try {
            val jsonText = context.assets.open("endpoints.json").bufferedReader().use { it.readText() }
            val obj = JSONObject(jsonText)
            previsaoBaseUrl = obj.optString("transcol_base", "").replace(" ", "").trimEnd('/')
            ceturbLinhasUrl = obj.optString("ceturb_linhas", "").replace(" ", "")
            ceturbHorariosUrl = obj.optString("ceturb_horarios", "").replace(" ", "")
            mapTilesUrl = obj.optString("map_tiles", "").replace(" ", "")
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
    }

    fun pesquisarPontos(texto: String?, envelope: DoubleArray?, onPonto: (PontoParada) -> Unit): String? {
        if (previsaoBaseUrl.isEmpty()) return "Configure transcol_base em assets/endpoints.json"

        val bodyObj = JSONObject()
        if (!texto.isNullOrEmpty()) {
            bodyObj.put("texto", texto)
        }
        val env = if (envelope != null && envelope.size == 4) {
            envelope
        } else {
            // Envelope padrão da Grande Vitória quando busca por texto
            doubleArrayOf(-40.60, -20.55, -40.15, -20.05)
        }
        val arr = JSONArray()
        env.forEach { arr.put(it) }
        bodyObj.put("envelope", arr)

        val url = previsaoBaseUrl + "/Previsao/pesquisarPontosDeParada"
        val (resp, err) = httpRequest(url, "POST", bodyObj.toString())
        if (resp == null) return err

        val ids = mutableListOf(0).apply { clear() }
        try {
            val ptsArr = JSONObject(resp).optJSONArray("pontosDeParada") ?: return null
            for (i in 0 until ptsArr.length()) {
                ids.add(ptsArr.getInt(i))
            }
        } catch (ex: Exception) {
            return ex.message
        }

        val limited = ids.take(40).toIntArray()
        if (limited.isNotEmpty()) {
            garantirDetalhesPontos(limited)
        }

        limited.forEach { id ->
            pontosCache[id]?.let { onPonto(it) }
        }
        return null
    }

    fun garantirDetalhesPontos(ids: IntArray) {
        if (previsaoBaseUrl.isEmpty()) return
        val missing = ids.filter { !pontosCache.containsKey(it) }
        if (missing.isEmpty()) return

        val arr = JSONArray()
        missing.forEach { arr.put(it) }
        val reqBody = JSONObject().put("listaIds", arr).toString()

        val url = previsaoBaseUrl + "/Previsao/listarPontosDeParada"
        val (resp, _) = httpRequest(url, "POST", reqBody)
        if (resp == null) return

        try {
            val pontosJson = JSONObject(resp).optJSONArray("pontosDeParada") ?: return
            for (i in 0 until pontosJson.length()) {
                val obj = pontosJson.getJSONObject(i)
                val p = PontoParada(
                    id = obj.getInt("id"),
                    identificador = obj.optString("identificador", ""),
                    logradouro = obj.optString("logradouro", ""),
                    municipio = obj.optString("municipio", ""),
                    descricao = obj.optString("descricao", ""),
                    latitude = obj.optDouble("latitude", 0.0),
                    longitude = obj.optDouble("longitude", 0.0)
                )
                pontosCache[p.id] = p
            }
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
    }

    fun obterVeiculosNoMapa(envelope: DoubleArray): JSONArray {
        val result = JSONArray()
        if (previsaoBaseUrl.isEmpty() || envelope.size != 4) return result

        val envArr = JSONArray()
        envelope.forEach { envArr.put(it) }
        val body = JSONObject().put("envelope", envArr).toString()

        val url = previsaoBaseUrl + "/Previsao/pesquisarVeiculos"
        val (resp, _) = httpRequest(url, "POST", body)
        if (resp == null) return result

        try {
            val veiculos = JSONObject(resp).optJSONArray("veiculos") ?: return result
            for (i in 0 until veiculos.length()) {
                val v = veiculos.getJSONObject(i)
                val lat = v.optDouble("latitude", 0.0)
                val lon = v.optDouble("longitude", 0.0)
                if (lat != 0.0 && lon != 0.0) {
                    val item = JSONObject()
                    item.put("id", v.optString("identificador", v.optString("veiculo", "")))
                    item.put("linha", v.optString("identificadorLinha", ""))
                    item.put("lat", lat)
                    item.put("lon", lon)
                    result.put(item)
                }
            }
        } catch (ex: Exception) {
        }
        return result
    }

    fun obterEstimativas(pontoId: Int): PrevisaoResultado {
        if (previsaoBaseUrl.isEmpty()) {
            return PrevisaoResultado(emptyArray(), 0L, "Configure transcol_base em assets/endpoints.json")
        }

        val reqBody = JSONObject().put("pontoDeOrigemId", pontoId).toString()
        val url = previsaoBaseUrl + "/Previsao/obterEstimativasPorOrigem"
        val (resp, err) = httpRequest(url, "POST", reqBody)
        if (resp == null) {
            return PrevisaoResultado(emptyArray(), 0L, err)
        }

        return try {
            val root = JSONObject(resp)
            val horarioServidor = root.optLong("horarioDoServidor", System.currentTimeMillis())
            val diff = max(-120000L, min(120000L, System.currentTimeMillis() - horarioServidor))

            val estArr = root.optJSONArray("estimativas") ?: JSONArray()
            val rawEstimativas = mutableListOf(EstimativaItem(0, "", 0L, 0.0, false, false, false)).apply { clear() }
            val missingItinerarios = LinkedHashSet(listOf(0)).apply { clear() }

            for (i in 0 until estArr.length()) {
                val obj = estArr.getJSONObject(i)
                val itId = obj.optInt("itinerarioId", -1)
                if (itId == -1) continue
                if (!itinerariosCache.containsKey(itId)) missingItinerarios.add(itId)

                rawEstimativas.add(
                    EstimativaItem(
                        itinerarioId = itId,
                        veiculo = obj.optString("veiculo", ""),
                        horarioNaOrigem = obj.optLong("horarioNaOrigem", 0L),
                        busStopPosition = obj.optDouble("busStopPosition", 0.0),
                        arCondicionado = obj.optBoolean("arCondicionado", false),
                        wifi = obj.optBoolean("wifi", false),
                        acessibilidade = obj.optBoolean("accessibility", false)
                    )
                )
            }

            if (missingItinerarios.isNotEmpty()) {
                garantirItinerarios(missingItinerarios.toIntArray())
            }

            val sampleList = mutableListOf(EstimativaItem(0, "", 0L, 0.0, false, false, false)).apply { clear() }
            val groupedMap = LinkedHashMap(mapOf("" to sampleList)).apply { clear() }
            val sampleGroup = LinhaAgrupada(0, "", "", "", emptyArray())
            val infoMap = LinkedHashMap(mapOf("" to sampleGroup)).apply { clear() }

            rawEstimativas.sortBy { it.horarioNaOrigem }

            for (est in rawEstimativas) {
                val itInfo = itinerariosCache[est.itinerarioId] ?: continue
                var descBandeira = itInfo.bandeira
                for (trecho in itInfo.bandeiras) {
                    if (est.busStopPosition >= trecho.localizacao) {
                        descBandeira = trecho.bandeira
                    } else {
                        break
                    }
                }

                val key = itInfo.linhaId.toString() + "_" + descBandeira
                val list = groupedMap.getOrPut(key) {
                    mutableListOf(EstimativaItem(0, "", 0L, 0.0, false, false, false)).apply { clear() }
                }
                list.add(est)

                infoMap[key] = LinhaAgrupada(
                    linhaId = itInfo.linhaId,
                    identificadorLinha = itInfo.identificadorLinha,
                    bandeira = descBandeira,
                    observacaoLinha = itInfo.observacaoLinha,
                    proximasViagens = list.toTypedArray()
                )
            }

            val finalGroups = infoMap.values.toTypedArray()
            finalGroups.sortBy { it.proximasViagens.firstOrNull()?.horarioNaOrigem ?: Long.MAX_VALUE }
            PrevisaoResultado(finalGroups, diff, null)
        } catch (ex: Exception) {
            PrevisaoResultado(emptyArray(), 0L, ex.message)
        }
    }

    private fun garantirItinerarios(ids: IntArray) {
        val arr = JSONArray()
        ids.forEach { arr.put(it) }
        val reqBody = JSONObject().put("listaIds", arr).toString()

        val url = previsaoBaseUrl + "/Previsao/listarItinerarios"
        val (resp, _) = httpRequest(url, "POST", reqBody)
        if (resp == null) return

        try {
            val itsArr = JSONObject(resp).optJSONArray("itinerarios") ?: return
            for (i in 0 until itsArr.length()) {
                val obj = itsArr.getJSONObject(i)
                val trechos = mutableListOf(TrechoBandeira(0.0, "")).apply { clear() }
                val bArr = obj.optJSONArray("bandeiras")
                if (bArr != null) {
                    for (j in 0 until bArr.length()) {
                        val bObj = bArr.getJSONObject(j)
                        trechos.add(
                            TrechoBandeira(
                                localizacao = bObj.optDouble("localizacao", 0.0),
                                bandeira = bObj.optString("bandeira", "")
                            )
                        )
                    }
                }
                val info = ItinerarioInfo(
                    id = obj.getInt("id"),
                    linhaId = obj.optInt("linhaId", obj.getInt("id")),
                    identificadorLinha = obj.optString("identificadorLinha", ""),
                    bandeira = obj.optString("bandeira", ""),
                    observacaoLinha = obj.optString("observacaoLinha", ""),
                    bandeiras = trechos.toTypedArray()
                )
                itinerariosCache[info.id] = info
            }
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
    }
    fun obterLinhasCeturb(onLinha: (LinhaCeturb) -> Unit): String? {
        if (ceturbLinhasUrl.isEmpty()) return "Configure ceturb_linhas em assets/endpoints.json"
        val (respT, errT) = httpRequest(ceturbLinhasUrl + "T", "GET", null)
        val (respS, _) = httpRequest(ceturbLinhasUrl + "S", "GET", null)
        var count = 0
        fun parse(raw: String?) {
            if (raw.isNullOrEmpty()) return
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val rawCodigo = obj.optString("Linha", "").trim()
                    val displayCodigo = if (rawCodigo.startsWith("0") && rawCodigo.length > 1) {
                        rawCodigo.substring(1)
                    } else {
                        rawCodigo
                    }
                    val desc = obj.optString("Descricao", "")
                    if (rawCodigo.isNotEmpty()) {
                        onLinha(LinhaCeturb(rawCodigo, displayCodigo, desc))
                        count++
                    }
                }
            } catch (ex: Exception) {
                ex.printStackTrace()
            }
        }
        parse(respT)
        parse(respS)
        return if (count == 0 && errT != null) errT else null
    }
    fun obterHorariosLinhaCeturb(codigoOriginal: String, onItem: (PartidaCeturb) -> Unit): String? {
        if (ceturbHorariosUrl.isEmpty()) return "Configure ceturb_horarios em assets/endpoints.json"
        val (resp, err) = httpRequest(ceturbHorariosUrl + codigoOriginal, "GET", null)
        if (resp == null) return err
        try {
            val arr = JSONArray(resp)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                onItem(
                    PartidaCeturb(
                        tpHorario = obj.optInt("TP_Horario", 1),
                        terminalSeq = obj.optInt("Terminal_Seq", 1),
                        descTerminal = obj.optString("Desc_Terminal", ""),
                        horaSaida = obj.optString("Hora_Saida", ""),
                        tipoOrientacao = obj.optString("Tipo_Orientacao", "").trim()
                    )
                )
            }
        } catch (ex: Exception) {
            return ex.message
        }
        return null
    }
    private fun httpRequest(urlString: String, method: String, jsonBody: String?): Pair<String?, String?> {
        var currentUrl = if (urlString.startsWith("http")) urlString else "https://" + urlString
        var redirects = 0
        while (redirects < 5) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    instanceFollowRedirects = false
                    connectTimeout = 8000
                    readTimeout = 12000
                    setRequestProperty("Accept", "application/json, text/plain, /")
                    if (userAgent.isNotEmpty()) {
                        setRequestProperty("User-Agent", userAgent)
                    }
                    if (currentUrl.contains("geocontrol.com.br")) {
                        setRequestProperty("Origin", "geocontrol.com.br")
                        setRequestProperty("Referer", "geocontrol.com.br")
                    }
                    if (jsonBody != null && method == "POST") {
                        doOutput = true
                        val bytes = jsonBody.toByteArray(StandardCharsets.UTF_8)
                        setFixedLengthStreamingMode(bytes.size)
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                        outputStream.use { it.write(bytes) }
                    }
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: return Pair(null, "Redirect " + code + " sem Location")
                    currentUrl = when {
                        loc.startsWith("http://") || loc.startsWith("https://") -> loc
                        loc.startsWith("//") -> "https:" + loc
                        loc.startsWith("/") -> {
                            val u = URL(currentUrl)
                            u.protocol + "://" + u.host + loc
                        }
                        else -> "https://" + loc
                    }
                    redirects++
                    continue
                }
                return if (code in 200..299) {
                    val text = BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { it.readText() }
                    Pair(text, null)
                } else {
                    val errBody = try {
                        BufferedReader(InputStreamReader(conn.errorStream, StandardCharsets.UTF_8)).use { it.readText() }
                    } catch (e: Exception) {
                        ""
                    }
                    Pair(null, "Servidor (" + currentUrl + ") retornou HTTP " + code + "\n" + errBody)
                }
            } catch (ex: Exception) {
                return Pair(null, "Erro de rede: " + ex.javaClass.simpleName + " - " + ex.message)
            } finally {
                conn?.disconnect()
            }
        }
        return Pair(null, "Muitos redirecionamentos.")
    }
}