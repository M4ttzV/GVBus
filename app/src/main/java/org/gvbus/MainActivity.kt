package org.gvbus

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var themedContext: Context
    private lateinit var menuConfig: JSONObject

    private fun Int.dp(): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        this.toFloat(),
        resources.displayMetrics
    ).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivitiesIfAvailable(application)
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()

        val rawMenu = assets.open("menu.json").bufferedReader().use { it.readText() }
        menuConfig = JSONObject(rawMenu)

        themedContext = ContextThemeWrapper(
            this,
            com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight
        )

        val bgColor = MaterialColors.getColor(themedContext, android.R.attr.colorBackground, Color.WHITE)
        val onBgColor = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorOnBackground, Color.BLACK)
        val primaryColor = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorPrimary, Color.DKGRAY)
        val onSurfaceVariantColor = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)

        val root = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(bgColor)
            setPadding(22.dp(), 24.dp(), 22.dp(), 24.dp())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val titleView = TextView(themedContext).apply {
            text = "ÔnibusGV"
            textSize = 32f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onBgColor)
            gravity = Gravity.CENTER
        }
        root.addView(titleView)

        val subView = TextView(themedContext).apply {
            text = "Sistema Transcol • Grande Vitória"
            textSize = 14f
            setTextColor(primaryColor)
            gravity = Gravity.CENTER
            setPadding(0, 4.dp(), 0, 28.dp())
        }
        root.addView(subView)

        fun createTile(title: String, subtitle: String, onClick: () -> Unit): MaterialCardView {
            return MaterialCardView(themedContext).apply {
                radius = 20.dp().toFloat()
                cardElevation = 2.dp().toFloat()
                layoutParams = LinearLayout.LayoutParams(0, 132.dp(), 1f).apply {
                    setMargins(6.dp(), 6.dp(), 6.dp(), 6.dp())
                }
                val box = LinearLayout(themedContext).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp())
                }
                val tView = TextView(themedContext).apply {
                    text = title
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(onBgColor)
                    gravity = Gravity.CENTER
                }
                val sView = TextView(themedContext).apply {
                    text = subtitle
                    textSize = 12f
                    setTextColor(onSurfaceVariantColor)
                    gravity = Gravity.CENTER
                    setPadding(0, 4.dp(), 0, 0)
                }
                box.addView(tView)
                box.addView(sView)
                addView(box)
                setOnClickListener { onClick() }
            }
        }

        val row1 = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        row1.addView(createTile("HORÁRIOS", "Previsão e Partidas") {
            val hasFavs = !getSharedPreferences("onibusgv_prefs", Context.MODE_PRIVATE)
                .getString("favoritos_ids", "")
                .isNullOrEmpty()
            val target = if (hasFavs) FavoritosActivity::class.java else TranscolActivity::class.java
            startActivity(Intent(this, target))
        })
        row1.addView(createTile("WI-FI A BORDO", "Como conectar") {
            MaterialAlertDialogBuilder(themedContext)
                .setTitle(menuConfig.getString("wifi_title"))
                .setMessage(menuConfig.getString("wifi_body"))
                .setPositiveButton("OK", null)
                .show()
        })
        root.addView(row1)

        val row2 = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        row2.addView(createTile("RECARGA", "CartãoGV e Apps") {
            showRecargaDialog()
        })
        row2.addView(createTile("PONTOS RECARGA", "Postos de atendimento") {
            openExternalUrl(menuConfig.getString("pontos_recarga_url").replace(" ", ""))
        })
        root.addView(row2)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(22.dp(), sysBars.top + 16.dp(), 22.dp(), sysBars.bottom + 16.dp())
            insets
        }

        setContentView(root)
    }

    private fun showRecargaDialog() {
        val arr = menuConfig.getJSONArray("recargas")
        val nomes = Array(arr.length()) { i -> arr.getJSONObject(i).getString("nome") }
        val urls = Array(arr.length()) { i -> arr.getJSONObject(i).getString("url").replace(" ", "") }

        MaterialAlertDialogBuilder(themedContext)
            .setTitle("Recarga CartãoGV")
            .setItems(nomes) { _, which -> openExternalUrl(urls[which]) }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun openExternalUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (ex: Exception) {
            Toast.makeText(this, "Não foi possível abrir o link.", Toast.LENGTH_SHORT).show()
        }
    }
}
