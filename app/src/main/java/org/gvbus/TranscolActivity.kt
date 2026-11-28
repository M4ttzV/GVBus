package org.gvbus

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class TranscolActivity : BaseNavActivity() {

    override val activeTabIndex = 1
    override val initialTitle = "Transcol"

    private lateinit var mapWebView: WebView
    private lateinit var searchInput: EditText
    private lateinit var suggestionsCard: MaterialCardView
    private lateinit var suggestionsRecycler: RecyclerView
    private lateinit var stopCard: MaterialCardView
    private lateinit var stopCodeView: TextView
    private lateinit var stopAddressView: TextView
    private lateinit var favBtn: MaterialButton
    private lateinit var arrivalsEmptyView: TextView
    private lateinit var arrivalsRecycler: RecyclerView

    private var suggestionItems = emptyArray<PontoParada>()
    private var selectedPonto: PontoParada? = null
    private var currentPrevisoes = emptyArray<LinhaAgrupada>()
    private var diffServidorMs = 0L
    private val favoritosIds = LinkedHashSet(listOf(0)).apply { clear() }

    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hourFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private val refreshRunnable = object : Runnable {
        override fun run() {
            val p = selectedPonto
            if (p != null && stopCard.visibility == View.VISIBLE) {
                carregarEstimativas(p, silent = true)
                mainHandler.postDelayed(this, 15000L)
            }
        }
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            centralizarNoGps(silencioso = false)
        } else {
            Toast.makeText(this, "Permissão de localização negada.", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadFavoritos()

        val rawOsm = assets.open("OpenStreetMap.json").bufferedReader().use { it.readText() }
        val tileUrl = JSONObject(rawOsm).getString("tile_url").replace(" ", "")

        val surface = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorSurface, Color.WHITE)
        val onBg = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorOnBackground, Color.BLACK)
        val primary = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorPrimary, Color.DKGRAY)
        val onPrimary = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorOnPrimary, Color.WHITE)
        val onSurfaceVar = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)

        val mapFrame = FrameLayout(themedContext)

        val focusId = intent.getIntExtra("focus_ponto_id", -1)
        val initialPonto = if (focusId != -1) GvBusApi.pontosCache[focusId] else null
        val startLat = initialPonto?.latitude?.takeIf { it != 0.0 } ?: -20.3297
        val startLon = initialPonto?.longitude?.takeIf { it != 0.0 } ?: -40.2925
        val startZoom = if (initialPonto != null) 17 else 15

        mapWebView = WebView(themedContext).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(0xFFE5E3DF.toInt())
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.allowFileAccess = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.userAgentString = UserAgent.get(this@TranscolActivity)
            webChromeClient = WebChromeClient()
            addJavascriptInterface(MapBridge(), "AndroidMap")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    val safeTile = JSONObject.quote(tileUrl)
                    evaluateJavascript("initMap($safeTile, $startLat, $startLon, $startZoom, $focusId)", null)
                }
            }
            loadUrl("file:///android_asset/map.html")
        }
        mapFrame.addView(mapWebView)

        val topOverlay = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12.dp(), 12.dp(), 12.dp(), 0)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }

        val searchBar = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(6.dp(), 4.dp(), 6.dp(), 4.dp())
            background = GradientDrawable().apply { setColor(surface); cornerRadius = 26.dp().toFloat() }
            elevation = 6.dp().toFloat()
        }

        var searchRunnable: Runnable? = null
        searchInput = EditText(themedContext).apply {
            hint = "Endereço ou número do ponto"
            textSize = 15f
            setTextColor(onBg)
            setHintTextColor(onSurfaceVar)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = null
            setPadding(14.dp(), 8.dp(), 8.dp(), 8.dp())
            layoutParams = LinearLayout.LayoutParams(0, 42.dp(), 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    val q = text?.toString()?.trim() ?: ""
                    if (q.isNotEmpty()) pesquisarSugestoes(q)
                    true
                } else {
                    false
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchRunnable?.let { mainHandler.removeCallbacks(it) }
                    val q = s?.toString()?.trim() ?: ""
                    if (q.length >= 2) {
                        val r = Runnable { pesquisarSugestoes(q) }
                        searchRunnable = r
                        mainHandler.postDelayed(r, 400L)
                    } else {
                        suggestionsCard.visibility = View.GONE
                    }
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        searchBar.addView(searchInput)

        searchBar.addView(MaterialButton(themedContext).apply {
            text = "GPS"
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 38.dp()).apply { marginEnd = 4.dp() }
            setOnClickListener {
                suggestionsCard.visibility = View.GONE
                verificarPermissaoGps(silencioso = false)
            }
        })
        topOverlay.addView(searchBar)

        suggestionsCard = MaterialCardView(themedContext).apply {
            radius = 16.dp().toFloat()
            cardElevation = 8.dp().toFloat()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 220.dp()).apply { topMargin = 6.dp() }
        }
        suggestionsRecycler = RecyclerView(themedContext).apply {
            layoutManager = LinearLayoutManager(themedContext)
            adapter = SuggestionsAdapter(primary)
            setPadding(8.dp(), 6.dp(), 8.dp(), 6.dp())
            clipToPadding = false
        }
        suggestionsCard.addView(suggestionsRecycler)
        topOverlay.addView(suggestionsCard)
        mapFrame.addView(topOverlay)

        stopCard = MaterialCardView(themedContext).apply {
            radius = 22.dp().toFloat()
            cardElevation = 10.dp().toFloat()
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 310.dp(), Gravity.BOTTOM).apply {
                setMargins(10.dp(), 10.dp(), 10.dp(), 10.dp())
            }
        }
        val sheetBox = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(), 12.dp(), 14.dp(), 8.dp())
        }
        val sheetHeader = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        stopCodeView = TextView(themedContext).apply { textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(primary) }
        stopAddressView = TextView(themedContext).apply { textSize = 14f; setTypeface(null, Typeface.BOLD); maxLines = 2 }
        titleCol.addView(stopCodeView)
        titleCol.addView(stopAddressView)
        sheetHeader.addView(titleCol)
        favBtn = MaterialButton(themedContext, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "☆ Salvar"
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 36.dp()).apply { marginStart = 6.dp() }
            setOnClickListener { toggleFavorito() }
        }
        sheetHeader.addView(favBtn)
        sheetHeader.addView(MaterialButton(themedContext, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Mapa"
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 36.dp()).apply { marginStart = 4.dp() }
            setOnClickListener {
                val p = selectedPonto ?: return@setOnClickListener
                val uri = Uri.parse("geo:${p.latitude},${p.longitude}?q=${p.latitude},${p.longitude}(Ponto+${p.identificador})")
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (e: Exception) {
                }
            }
        })
        sheetBox.addView(sheetHeader)
        val arrivalsFrame = FrameLayout(themedContext).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = 8.dp() }
        }
        arrivalsRecycler = RecyclerView(themedContext).apply {
            layoutManager = LinearLayoutManager(themedContext)
            adapter = ArrivalsAdapter(primary, onPrimary)
            clipToPadding = false
            setPadding(0, 2.dp(), 0, 12.dp())
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        arrivalsFrame.addView(arrivalsRecycler)
        arrivalsEmptyView = TextView(themedContext).apply {
            textSize = 13f
            setTextColor(onSurfaceVar)
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        arrivalsFrame.addView(arrivalsEmptyView)
        sheetBox.addView(arrivalsFrame)
        stopCard.addView(sheetBox)
        mapFrame.addView(stopCard)
        setContentArea(mapFrame)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (suggestionsCard.visibility == View.VISIBLE) {
                    suggestionsCard.visibility = View.GONE
                } else if (stopCard.visibility == View.VISIBLE) {
                    stopCard.visibility = View.GONE
                    selectedPonto = null
                    mainHandler.removeCallbacks(refreshRunnable)
                } else {
                    finish()
                }
            }
        })
        if (initialPonto != null) {
            selecionarPonto(initialPonto)
        } else {
            verificarPermissaoGps(silencioso = true)
        }
    }
    override fun onInsetsUpdated(bottomInset: Int) {
        (stopCard.layoutParams as FrameLayout.LayoutParams).bottomMargin = bottomInset + 10.dp()
    }
    private fun selecionarPonto(p: PontoParada) {
        selectedPonto = p
        stopCodeView.text = "Ponto ${p.identificador}"
        stopAddressView.text = listOf(p.logradouro, p.descricao).filter { it.isNotEmpty() }.joinToString(" • ")
        favBtn.text = if (favoritosIds.contains(p.id)) "★ Salvo" else "☆ Salvar"
        currentPrevisoes = emptyArray()
        arrivalsRecycler.adapter?.notifyDataSetChanged()
        arrivalsEmptyView.visibility = View.GONE
        stopCard.visibility = View.VISIBLE
        mainHandler.removeCallbacks(refreshRunnable)
        mainHandler.post(refreshRunnable)
    }
    private fun carregarEstimativas(p: PontoParada, silent: Boolean) {
        if (!silent) progressBar.visibility = View.VISIBLE
        executor.execute {
            val res = GvBusApi.obterEstimativas(p.id)
            mainHandler.post {
                progressBar.visibility = View.GONE
                if (selectedPonto?.id == p.id) {
                    diffServidorMs = res.diffServidorMs
                    currentPrevisoes = res.grupos
                    arrivalsRecycler.adapter?.notifyDataSetChanged()
                    if (res.erro != null && currentPrevisoes.isEmpty()) {
                        arrivalsEmptyView.visibility = View.VISIBLE
                        arrivalsEmptyView.text = res.erro
                    } else if (currentPrevisoes.isEmpty()) {
                        arrivalsEmptyView.visibility = View.VISIBLE
                        arrivalsEmptyView.text = "Nenhuma previsão de ônibus para este ponto agora."
                    } else {
                        arrivalsEmptyView.visibility = View.GONE
                    }
                }
            }
        }
    }
    private fun pesquisarSugestoes(texto: String) {
        progressBar.visibility = View.VISIBLE
        executor.execute {
            val list = mutableListOf(PontoParada(0, "", "", "", "", 0.0, 0.0)).apply { clear() }
            val erro = GvBusApi.pesquisarPontos(texto = texto, envelope = null) { list.add(it) }
            mainHandler.post {
                progressBar.visibility = View.GONE
                if (searchInput.text?.toString()?.trim() == texto) {
                    if (erro != null) {
                        Toast.makeText(this, erro, Toast.LENGTH_SHORT).show()
                        suggestionsCard.visibility = View.GONE
                    } else if (list.isNotEmpty()) {
                        suggestionItems = list.toTypedArray()
                        suggestionsRecycler.adapter?.notifyDataSetChanged()
                        suggestionsCard.visibility = View.VISIBLE
                    } else {
                        suggestionsCard.visibility = View.GONE
                        Toast.makeText(this, "Nenhum ponto encontrado.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
    private fun verificarPermissaoGps(silencioso: Boolean) {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fine || coarse) {
            centralizarNoGps(silencioso)
        } else if (!silencioso) {
            locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
    @SuppressLint("MissingPermission")
    private fun centralizarNoGps(silencioso: Boolean) {
        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        var best: Location? = null
        for (prov in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                val l = lm.getLastKnownLocation(prov)
                if (l != null && (best == null || l.time > best.time)) best = l
            } catch (e: Exception) {
            }
        }
        if (best != null) {
            mapWebView.evaluateJavascript("setCenterAndUser(${best.latitude}, ${best.longitude}, 16)", null)
            return
        }
        if (!silencioso) {
            progressBar.visibility = View.VISIBLE
            Toast.makeText(this, "Obtendo localização GPS...", Toast.LENGTH_SHORT).show()
        }
        val activeProvider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> {
                progressBar.visibility = View.GONE
                if (!silencioso) Toast.makeText(this, "Ative o GPS nas configurações do celular.", Toast.LENGTH_LONG).show()
                return
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lm.getCurrentLocation(activeProvider, CancellationSignal(), mainExecutor) { loc ->
                progressBar.visibility = View.GONE
                if (loc != null) {
                    mapWebView.evaluateJavascript("setCenterAndUser(${loc.latitude}, ${loc.longitude}, 16)", null)
                } else if (!silencioso) {
                    Toast.makeText(this, "Não foi possível fixar o sinal GPS agora.", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            @Suppress("DEPRECATION")
            lm.requestSingleUpdate(activeProvider, object : LocationListener {
                override fun onLocationChanged(loc: Location) {
                    progressBar.visibility = View.GONE
                    mapWebView.evaluateJavascript("setCenterAndUser(${loc.latitude}, ${loc.longitude}, 16)", null)
                }
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }, Looper.getMainLooper())
        }
    }
    private fun loadFavoritos() {
        favoritosIds.clear()
        val saved = getSharedPreferences("onibusgv_prefs", Context.MODE_PRIVATE).getString("favoritos_ids", "") ?: ""
        saved.split(",").mapNotNull { it.trim().toIntOrNull() }.forEach { favoritosIds.add(it) }
    }
    private fun toggleFavorito() {
        val p = selectedPonto ?: return
        if (favoritosIds.contains(p.id)) {
            favoritosIds.remove(p.id)
            Toast.makeText(this, "Removido dos favoritos", Toast.LENGTH_SHORT).show()
        } else {
            favoritosIds.add(p.id)
            Toast.makeText(this, "Ponto favoritado!", Toast.LENGTH_SHORT).show()
        }
        getSharedPreferences("onibusgv_prefs", Context.MODE_PRIVATE)
            .edit().putString("favoritos_ids", favoritosIds.joinToString(",")).apply()
        favBtn.text = if (favoritosIds.contains(p.id)) "★ Salvo" else "☆ Salvar"
    }
    private fun formatarMinutos(horarioNaOrigem: Long): String {
        val agora = System.currentTimeMillis() - diffServidorMs
        val mins = ((horarioNaOrigem - agora) / 60000L).toInt()
        return when {
            mins <= 0 -> "Agora"
            mins == 1 -> "1 min"
            mins < 60 -> "$mins min"
            else -> "${mins / 60}h ${mins % 60}m"
        }
    }
    private inner class MapBridge {
        @JavascriptInterface
        fun onViewportChanged(minLon: Double, minLat: Double, maxLon: Double, maxLat: Double) {
            mainHandler.post { progressBar.visibility = View.VISIBLE }
            executor.execute {
                val env = doubleArrayOf(minLon, minLat, maxLon, maxLat)
                val list = mutableListOf(PontoParada(0, "", "", "", "", 0.0, 0.0)).apply { clear() }
                GvBusApi.pesquisarPontos(null, env) { list.add(it) }
                val stopsArr = JSONArray()
                list.forEach { p ->
                    stopsArr.put(JSONObject().put("id", p.id).put("lat", p.latitude).put("lon", p.longitude))
                }
                val busesArr = GvBusApi.obterVeiculosNoMapa(env)
                mainHandler.post {
                    progressBar.visibility = View.GONE
                    mapWebView.evaluateJavascript("updateStops($stopsArr); updateBuses($busesArr);", null)
                }
            }
        }
        @JavascriptInterface
        fun onStopClicked(pontoId: Int) {
            val p = GvBusApi.pontosCache[pontoId] ?: return
            mainHandler.post {
                suggestionsCard.visibility = View.GONE
                selecionarPonto(p)
            }
        }
    }
    private inner class SuggestionsAdapter(val primaryColor: Int) : RecyclerView.Adapter<SuggestionsAdapter.VH>() {
        inner class VH(val card: MaterialCardView, val code: TextView, val street: TextView) : RecyclerView.ViewHolder(card)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val card = MaterialCardView(themedContext).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(2.dp(), 3.dp(), 2.dp(), 3.dp())
                }
                radius = 12.dp().toFloat()
            }
            val box = LinearLayout(themedContext).apply { orientation = LinearLayout.VERTICAL; setPadding(12.dp(), 8.dp(), 12.dp(), 8.dp()) }
            val code = TextView(themedContext).apply { textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(primaryColor) }
            val street = TextView(themedContext).apply { textSize = 14f; setTypeface(null, Typeface.BOLD) }
            box.addView(code); box.addView(street)
            card.addView(box)
            return VH(card, code, street)
        }
        override fun onBindViewHolder(holder: VH, position: Int) {
            val p = suggestionItems[position]
            holder.code.text = "Ponto ${p.identificador}"
            holder.street.text = listOf(p.logradouro, p.municipio).filter { it.isNotEmpty() }.joinToString(", ")
            holder.card.setOnClickListener {
                suggestionsCard.visibility = View.GONE
                mapWebView.evaluateJavascript("focusStop(${p.id}, ${p.latitude}, ${p.longitude})", null)
                selecionarPonto(p)
            }
        }
        override fun getItemCount(): Int = suggestionItems.size
    }
    private inner class ArrivalsAdapter(val primaryColor: Int, val onPrimaryColor: Int) : RecyclerView.Adapter<ArrivalsAdapter.VH>() {
        inner class VH(val card: MaterialCardView, val badge: TextView, val dest: TextView, val sub: TextView, val time: TextView, val hour: TextView) : RecyclerView.ViewHolder(card)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val card = MaterialCardView(themedContext).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(2.dp(), 3.dp(), 2.dp(), 3.dp())
                }
                radius = 12.dp().toFloat()
            }
            val row = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(10.dp(), 10.dp(), 12.dp(), 10.dp())
            }
            val badge = TextView(themedContext).apply {
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(onPrimaryColor)
                gravity = Gravity.CENTER
                setPadding(8.dp(), 6.dp(), 8.dp(), 6.dp())
                background = GradientDrawable().apply { setColor(primaryColor); cornerRadius = 10.dp().toFloat() }
                minWidth = 52.dp()
            }
            val mid = LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 10.dp(); marginEnd = 6.dp() }
            }
            val dest = TextView(themedContext).apply { textSize = 14f; setTypeface(null, Typeface.BOLD); maxLines = 1 }
            val sub = TextView(themedContext).apply { textSize = 11f }
            mid.addView(dest); mid.addView(sub)
            val right = LinearLayout(themedContext).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
            val time = TextView(themedContext).apply { textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(primaryColor) }
            val hour = TextView(themedContext).apply { textSize = 11f }
            right.addView(time); right.addView(hour)
            row.addView(badge); row.addView(mid); row.addView(right)
            card.addView(row)
            return VH(card, badge, dest, sub, time, hour)
        }
        override fun onBindViewHolder(holder: VH, position: Int) {
            val g = currentPrevisoes[position]
            val prox = g.proximasViagens.firstOrNull() ?: return
            holder.badge.text = g.identificadorLinha
            holder.dest.text = g.bandeira
            val extras = mutableListOf("").apply { clear() }
            if (prox.veiculo.isNotEmpty()) extras.add("Carro ${prox.veiculo}")
            if (prox.arCondicionado) extras.add("Ar")
            if (prox.wifi) extras.add("Wi-Fi")
            if (g.proximasViagens.size > 1) extras.add("Próx: ${formatarMinutos(g.proximasViagens.get(1).horarioNaOrigem)}")
            holder.sub.text = extras.joinToString(" • ")
            holder.time.text = formatarMinutos(prox.horarioNaOrigem)
            holder.hour.text = hourFormat.format(Date(prox.horarioNaOrigem))
        }
        override fun getItemCount(): Int = currentPrevisoes.size
    }
    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        mapWebView.destroy()
    }
}