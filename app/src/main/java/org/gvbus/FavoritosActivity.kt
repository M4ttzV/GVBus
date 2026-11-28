package org.gvbus

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import java.util.concurrent.Executors

class FavoritosActivity : BaseNavActivity() {

    override val activeTabIndex = 0
    override val initialTitle = "Favoritos"

    private lateinit var emptyView: TextView
    private lateinit var recyclerView: RecyclerView
    private var pontos = emptyArray<PontoParada>()

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val primary = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorPrimary, Color.DKGRAY)
        val onSurfaceVar = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)

        val frame = FrameLayout(themedContext)
        recyclerView = RecyclerView(themedContext).apply {
            layoutManager = LinearLayoutManager(themedContext)
            adapter = FavoritosAdapter(primary)
            setPadding(14.dp(), 8.dp(), 14.dp(), 24.dp())
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        frame.addView(recyclerView)

        emptyView = TextView(themedContext).apply {
            text = "Você ainda não favoritou nenhum ponto.\nToque em um ponto no mapa Transcol e depois em ☆ Salvar."
            textSize = 14f
            setTextColor(onSurfaceVar)
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(24.dp(), 24.dp(), 24.dp(), 24.dp())
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        frame.addView(emptyView)

        setContentArea(frame)
    }

    override fun onInsetsUpdated(bottomInset: Int) {
        recyclerView.setPadding(14.dp(), 8.dp(), 14.dp(), bottomInset + 24.dp())
    }

    override fun onResume() {
        super.onResume()
        carregarFavoritos()
    }

    private fun carregarFavoritos() {
        val saved = getSharedPreferences("onibusgv_prefs", Context.MODE_PRIVATE).getString("favoritos_ids", "") ?: ""
        val ids = saved.split(",").mapNotNull { it.trim().toIntOrNull() }
        if (ids.isEmpty()) {
            pontos = emptyArray()
            recyclerView.adapter?.notifyDataSetChanged()
            emptyView.visibility = View.VISIBLE
            return
        }

        val missing = ids.filter { !GvBusApi.pontosCache.containsKey(it) }
        if (missing.isEmpty()) {
            pontos = ids.mapNotNull { GvBusApi.pontosCache[it] }.toTypedArray()
            recyclerView.adapter?.notifyDataSetChanged()
            emptyView.visibility = if (pontos.isEmpty()) View.VISIBLE else View.GONE
        } else {
            progressBar.visibility = View.VISIBLE
            emptyView.visibility = View.GONE
            executor.execute {
                GvBusApi.garantirDetalhesPontos(missing.toIntArray())
                mainHandler.post {
                    progressBar.visibility = View.GONE
                    pontos = ids.mapNotNull { GvBusApi.pontosCache[it] }.toTypedArray()
                    recyclerView.adapter?.notifyDataSetChanged()
                    emptyView.visibility = if (pontos.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private inner class FavoritosAdapter(val primaryColor: Int) : RecyclerView.Adapter<FavoritosAdapter.VH>() {
        inner class VH(val card: MaterialCardView, val code: TextView, val street: TextView, val desc: TextView) : RecyclerView.ViewHolder(card)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val card = MaterialCardView(themedContext).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(2.dp(), 5.dp(), 2.dp(), 5.dp())
                }
                radius = 16.dp().toFloat()
            }
            val box = LinearLayout(themedContext).apply { orientation = LinearLayout.VERTICAL; setPadding(16.dp(), 14.dp(), 16.dp(), 14.dp()) }
            val code = TextView(themedContext).apply { textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(primaryColor) }
            val street = TextView(themedContext).apply { textSize = 16f; setTypeface(null, Typeface.BOLD); setPadding(0, 2.dp(), 0, 0) }
            val desc = TextView(themedContext).apply { textSize = 13f; setPadding(0, 2.dp(), 0, 0) }
            box.addView(code); box.addView(street); box.addView(desc)
            card.addView(box)
            return VH(card, code, street, desc)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val p = pontos[position]
            holder.code.text = "★ Ponto ${p.identificador}"
            holder.street.text = listOf(p.logradouro, p.municipio).filter { it.isNotEmpty() }.joinToString(", ")
            holder.desc.text = p.descricao
            holder.desc.visibility = if (p.descricao.isEmpty()) View.GONE else View.VISIBLE
            holder.card.setOnClickListener {
                startActivity(Intent(this@FavoritosActivity, TranscolActivity::class.java).putExtra("focus_ponto_id", p.id))
            }
        }

        override fun getItemCount(): Int = pontos.size
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
    }
}