package org.gvbus

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.tabs.TabLayout
import java.util.concurrent.Executors

class PartidasActivity : BaseNavActivity() {

    override val activeTabIndex = 2
    override val initialTitle = "Partidas CETURB"
    override val initialSubtitle = "Tabela oficial de horários por linha"

    private lateinit var searchInput: EditText
    private lateinit var dayTabs: TabLayout
    private lateinit var emptyView: TextView
    private lateinit var recyclerView: RecyclerView

    private var allLinhas = emptyArray<LinhaCeturb>()
    private var filteredLinhas = emptyArray<LinhaCeturb>()
    private var selectedLinha: LinhaCeturb? = null
    private var allPartidas = emptyArray<PartidaCeturb>()
    private var filteredPartidas = emptyArray<PartidaCeturb>()
    private var selectedDia = 1

    private lateinit var linhasAdapter: LinhasAdapter
    private lateinit var horariosAdapter: HorariosAdapter

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val onBg = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorOnBackground, Color.BLACK)
        val primary = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorPrimary, Color.DKGRAY)
        val surfaceVar = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorSurfaceVariant, 0xFFE7E0EC.toInt())
        val onSurfaceVar = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)

        val container = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
        }

        searchInput = EditText(themedContext).apply {
            hint = "Pesquisar por linha (ex: 501, 508)..."
            textSize = 15f
            setTextColor(onBg)
            setHintTextColor(onSurfaceVar)
            isSingleLine = true
            setPadding(16.dp(), 10.dp(), 16.dp(), 10.dp())
            background = GradientDrawable().apply { setColor(surfaceVar); cornerRadius = 24.dp().toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 44.dp()).apply {
                setMargins(16.dp(), 8.dp(), 16.dp(), 6.dp())
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val q = s?.toString()?.trim()?.lowercase() ?: ""
                    filteredLinhas = if (q.isEmpty()) allLinhas else allLinhas.filter {
                        it.linha.lowercase().contains(q) || it.descricao.lowercase().contains(q)
                    }.toTypedArray()
                    linhasAdapter.notifyDataSetChanged()
                    emptyView.visibility = if (filteredLinhas.isEmpty()) View.VISIBLE else View.GONE
                    emptyView.text = "Nenhuma linha encontrada."
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        container.addView(searchInput)

        dayTabs = TabLayout(themedContext).apply {
            visibility = View.GONE
            addTab(newTab().setText("Dias Úteis").setTag(1))
            addTab(newTab().setText("Sábado").setTag(2))
            addTab(newTab().setText("Domingo").setTag(3))
            addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) {
                    selectedDia = (tab.tag as? Int) ?: 1
                    filtrarHorariosPorDia()
                }
                override fun onTabUnselected(tab: TabLayout.Tab) {}
                override fun onTabReselected(tab: TabLayout.Tab) {}
            })
        }
        container.addView(dayTabs)

        val frame = FrameLayout(themedContext).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        linhasAdapter = LinhasAdapter(primary)
        horariosAdapter = HorariosAdapter(primary)
        recyclerView = RecyclerView(themedContext).apply {
            layoutManager = LinearLayoutManager(themedContext)
            adapter = linhasAdapter
            setPadding(14.dp(), 6.dp(), 14.dp(), 24.dp())
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        frame.addView(recyclerView)

        emptyView = TextView(themedContext).apply {
            textSize = 14f
            setTextColor(onSurfaceVar)
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(24.dp(), 24.dp(), 24.dp(), 24.dp())
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        frame.addView(emptyView)
        container.addView(frame)

        setContentArea(container)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (selectedLinha != null) {
                    selectedLinha = null
                    headerTitleView.text = initialTitle
                    setHeaderSubtitle(initialSubtitle)
                    dayTabs.visibility = View.GONE
                    searchInput.visibility = View.VISIBLE
                    recyclerView.adapter = linhasAdapter
                    emptyView.visibility = if (filteredLinhas.isEmpty()) View.VISIBLE else View.GONE
                } else {
                    finish()
                }
            }
        })

        carregarLinhas()
    }

    override fun onInsetsUpdated(bottomInset: Int) {
        recyclerView.setPadding(14.dp(), 6.dp(), 14.dp(), bottomInset + 24.dp())
    }

    private fun carregarLinhas() {
        progressBar.visibility = View.VISIBLE
        executor.execute {
            val list = mutableListOf(LinhaCeturb("", "", "")).apply { clear() }
            val erro = GvBusApi.obterLinhasCeturb { list.add(it) }
            mainHandler.post {
                progressBar.visibility = View.GONE
                allLinhas = list.toTypedArray()
                filteredLinhas = allLinhas
                linhasAdapter.notifyDataSetChanged()
                if (erro != null && filteredLinhas.isEmpty()) {
                    emptyView.visibility = View.VISIBLE
                    emptyView.text = erro
                } else if (filteredLinhas.isEmpty()) {
                    emptyView.visibility = View.VISIBLE
                    emptyView.text = "Nenhuma linha retornada pela CETURB."
                }
            }
        }
    }

    private fun abrirHorariosLinha(linha: LinhaCeturb) {
        selectedLinha = linha
        headerTitleView.text = "Linha ${linha.linha}"
        setHeaderSubtitle(linha.descricao)
        searchInput.visibility = View.GONE
        dayTabs.visibility = View.VISIBLE
        recyclerView.adapter = horariosAdapter
        progressBar.visibility = View.VISIBLE
        emptyView.visibility = View.GONE

        executor.execute {
            val list = mutableListOf(PartidaCeturb(0, 0, "", "", "")).apply { clear() }
            val erro = GvBusApi.obterHorariosLinhaCeturb(linha.codigoOriginal) { list.add(it) }
            mainHandler.post {
                progressBar.visibility = View.GONE
                allPartidas = list.toTypedArray()
                if (erro != null && allPartidas.isEmpty()) {
                    emptyView.visibility = View.VISIBLE
                    emptyView.text = erro
                } else {
                    filtrarHorariosPorDia()
                }
            }
        }
    }

    private fun filtrarHorariosPorDia() {
        filteredPartidas = allPartidas.filter { it.tpHorario == selectedDia }.toTypedArray()
        horariosAdapter.notifyDataSetChanged()
        emptyView.visibility = if (filteredPartidas.isEmpty()) View.VISIBLE else View.GONE
        emptyView.text = "Nenhum horário cadastrado para este dia."
    }

    private inner class LinhasAdapter(val primaryColor: Int) : RecyclerView.Adapter<LinhasAdapter.VH>() {
        inner class VH(val card: MaterialCardView, val num: TextView, val desc: TextView) : RecyclerView.ViewHolder(card)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val card = MaterialCardView(themedContext).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(2.dp(), 4.dp(), 2.dp(), 4.dp())
                }
                radius = 14.dp().toFloat()
            }
            val row = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(14.dp(), 14.dp(), 14.dp(), 14.dp())
            }
            val num = TextView(themedContext).apply { textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(primaryColor); minWidth = 60.dp() }
            val desc = TextView(themedContext).apply { textSize = 15f; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            row.addView(num); row.addView(desc)
            card.addView(row)
            return VH(card, num, desc)
        }
        override fun onBindViewHolder(holder: VH, position: Int) {
            val l = filteredLinhas[position]
            holder.num.text = l.linha
            holder.desc.text = l.descricao
            holder.card.setOnClickListener { abrirHorariosLinha(l) }
        }
        override fun getItemCount(): Int = filteredLinhas.size
    }
    private inner class HorariosAdapter(val primaryColor: Int) : RecyclerView.Adapter<HorariosAdapter.VH>() {
        inner class VH(val card: MaterialCardView, val hora: TextView, val terminal: TextView) : RecyclerView.ViewHolder(card)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val card = MaterialCardView(themedContext).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(2.dp(), 4.dp(), 2.dp(), 4.dp())
                }
                radius = 12.dp().toFloat()
            }
            val row = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16.dp(), 12.dp(), 16.dp(), 12.dp())
            }
            val hora = TextView(themedContext).apply { textSize = 17f; setTypeface(null, Typeface.BOLD); setTextColor(primaryColor); minWidth = 76.dp() }
            val terminal = TextView(themedContext).apply { textSize = 14f; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            row.addView(hora); row.addView(terminal)
            card.addView(row)
            return VH(card, hora, terminal)
        }
        override fun onBindViewHolder(holder: VH, position: Int) {
            val p = filteredPartidas[position]
            holder.hora.text = p.horaSaida
            val obs = if (p.tipoOrientacao.isNotEmpty()) " (${p.tipoOrientacao})" else ""
            holder.terminal.text = "${p.descTerminal}$obs"
        }
        override fun getItemCount(): Int = filteredPartidas.size
    }
    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
    }
}