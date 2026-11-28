package org.gvbus

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.google.android.material.tabs.TabLayout

abstract class BaseNavActivity : AppCompatActivity() {

    protected lateinit var themedContext: Context
    protected lateinit var headerTitleView: TextView
    protected lateinit var headerSubtitleView: TextView
    protected lateinit var progressBar: ProgressBar
    private lateinit var contentContainer: FrameLayout

    protected abstract val activeTabIndex: Int
    protected abstract val initialTitle: String
    protected open val initialSubtitle: String = ""

    protected fun Int.dp(): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, this.toFloat(), resources.displayMetrics
    ).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivitiesIfAvailable(application)
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        GvBusApi.init(this)

        themedContext = ContextThemeWrapper(
            this,
            com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight
        )

        val bg = MaterialColors.getColor(themedContext, android.R.attr.colorBackground, Color.WHITE)
        val onBg = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorOnBackground, Color.BLACK)
        val primary = MaterialColors.getColor(themedContext, com.google.android.material.R.attr.colorPrimary, Color.DKGRAY)

        val root = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val toolbar = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8.dp(), 10.dp(), 14.dp(), 4.dp())
        }

        val menuBtn = MaterialButton(
            themedContext,
            null,
            com.google.android.material.R.attr.borderlessButtonStyle
        ).apply {
            text = "☰"
            textSize = 22f
            setTextColor(onBg)
            minWidth = 48.dp()
            minimumWidth = 48.dp()
            setPadding(8.dp(), 0, 8.dp(), 0)
            layoutParams = LinearLayout.LayoutParams(48.dp(), 44.dp()).apply { marginEnd = 4.dp() }
            setOnClickListener { finish() }
        }
        toolbar.addView(menuBtn)

        val titleCol = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerTitleView = TextView(themedContext).apply {
            text = initialTitle
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onBg)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        headerSubtitleView = TextView(themedContext).apply {
            text = initialSubtitle
            textSize = 12f
            setTextColor(primary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = if (initialSubtitle.isEmpty()) View.GONE else View.VISIBLE
        }
        titleCol.addView(headerTitleView)
        titleCol.addView(headerSubtitleView)
        toolbar.addView(titleCol)
        root.addView(toolbar)

        val tabs = TabLayout(themedContext).apply {
            addTab(newTab().setText("Favoritos"), activeTabIndex == 0)
            addTab(newTab().setText("Transcol"), activeTabIndex == 1)
            addTab(newTab().setText("Partidas"), activeTabIndex == 2)
            addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) {
                    if (tab.position == activeTabIndex) return
                    val next = when (tab.position) {
                        0 -> FavoritosActivity::class.java
                        1 -> TranscolActivity::class.java
                        else -> PartidasActivity::class.java
                    }
                    startActivity(Intent(this@BaseNavActivity, next))
                    overridePendingTransition(0, 0)
                    finish()
                }
                override fun onTabUnselected(tab: TabLayout.Tab) {}
                override fun onTabReselected(tab: TabLayout.Tab) {}
            })
        }
        root.addView(tabs)

        progressBar = ProgressBar(
            themedContext,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        root.addView(progressBar)

        contentContainer = FrameLayout(themedContext).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        root.addView(contentContainer)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            toolbar.setPadding(8.dp(), bars.top + 8.dp(), 14.dp(), 4.dp())
            onInsetsUpdated(bars.bottom)
            insets
        }

        setContentView(root)
    }

    protected fun setContentArea(view: View) {
        contentContainer.removeAllViews()
        contentContainer.addView(view)
    }

    protected fun setHeaderSubtitle(text: String) {
        headerSubtitleView.text = text
        headerSubtitleView.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    protected open fun onInsetsUpdated(bottomInset: Int) {}
}
