package com.the151universe.storage

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ImageSpan
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton

/*
 * #sg06 onda 2 (scelta C, «schermi muti»): i vuoti, le attese e il rosso, in un posto solo. Gli stessi pezzi del PC
 * (desktop/…/Pezzi.kt: Foglietto, Segnaposti, BottoneDialogo Peso.Irreversibile), nel vestito del telefono.
 */

/**
 * Il foglietto dei vuoti: centrato, largo al massimo 420 dp; l'icona della vista 40 dp `ink_muted`, il titolo in Archivo
 * Condensed maiuscolo, la frase in Garamond 16/22, un bottone se c'è una via d'uscita. Prima: una riga grigia sola
 * («This folder is empty.» anche cercando un nome che non c'è).
 */
class Foglietto @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : LinearLayout(ctx, attrs) {
    private val icona = ImageView(ctx)
    private val titolo = TextView(ctx)
    private val frase = TextView(ctx)
    private val bottone = MaterialButton(ctx)
    private val largaMax = resources.getDimensionPixelSize(R.dimen.slip_max_width)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val pad = ctx.dp(32)
        setPadding(pad, pad, pad, pad)
        val lato = resources.getDimensionPixelSize(R.dimen.slip_icon)
        icona.imageTintList = Sections.tint(ContextCompat.getColor(ctx, R.color.ink_muted))
        icona.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(icona, LayoutParams(lato, lato).apply { bottomMargin = ctx.dp(8) })
        titolo.setTextAppearance(R.style.TextAppearance_Viewer_Headline)
        titolo.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.text_dialog_title))
        titolo.isAllCaps = true
        titolo.setTextColor(ContextCompat.getColor(ctx, R.color.ink))
        titolo.gravity = Gravity.CENTER
        addView(titolo, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        frase.setTextAppearance(R.style.TextAppearance_Viewer_Prose_Small)
        frase.setTextColor(ContextCompat.getColor(ctx, R.color.ink_muted))
        frase.gravity = Gravity.CENTER
        addView(frase, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
        bottone.setTextAppearance(R.style.TextAppearance_Viewer_Button)
        bottone.isAllCaps = true
        bottone.setTextColor(ContextCompat.getColor(ctx, R.color.acetate)) // il textAppearance riporta il colore del tema: il bottone è inchiostro pieno
        bottone.minHeight = resources.getDimensionPixelSize(R.dimen.button_dialog_height)
        bottone.minimumHeight = bottone.minHeight
        bottone.insetTop = 0; bottone.insetBottom = 0
        addView(bottone, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(16) })
        if (isInEditMode) mostra("Nothing here", "A sentence that explains.")
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val spec = if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && w > largaMax)
            MeasureSpec.makeMeasureSpec(largaMax, MeasureSpec.getMode(widthMeasureSpec)) else widthMeasureSpec
        super.onMeasure(spec, heightMeasureSpec)
    }

    /** Il vuoto da dire: [titolo] (anche null), [testo], l'[icona] della vista (0 = nessuna), e la via d'uscita se c'è. */
    fun mostra(titolo: CharSequence?, testo: CharSequence?, icona: Int = 0, bottone: CharSequence? = null, tocca: (() -> Unit)? = null) {
        this.icona.isVisible = icona != 0
        if (icona != 0) this.icona.setImageResource(icona)
        this.titolo.text = titolo
        this.titolo.isVisible = !titolo.isNullOrEmpty()
        frase.text = testo
        frase.isVisible = !testo.isNullOrEmpty()
        this.bottone.isVisible = bottone != null && tocca != null
        this.bottone.text = bottone
        this.bottone.setOnClickListener(if (tocca != null) View.OnClickListener { tocca() } else null)
    }

    /** Solo una frase (un errore già detto in parole, un caricamento): niente titolo, niente bottone. */
    fun mostra(testo: CharSequence?) = mostra(null, testo)

    /** Il testo per chi legge lo schermo e per le prove: titolo e frase. */
    val testo: String get() = listOf(titolo.text, frase.text).filter { !it.isNullOrEmpty() }.joinToString(" ")
}

/**
 * L'attesa calma: al posto della rotellina infinita, righe segnaposto ferme (il colore `placeholder`) e, solo dopo
 * [RITARDO] ms, una frase semplice («Reading the cloud…», come il PC). Se sotto c'è già un elenco (una ricerca che si
 * rifà mentre si scrive) niente segnaposto: solo la frase, in un cartellino in basso.
 * Si accende e si spegne con la visibilità, come la ProgressBar che sostituisce (`spin.isVisible = …`).
 */
class Attesa @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : FrameLayout(ctx, attrs) {
    /** Vero se l'elenco sotto è vuoto: allora si disegnano i segnaposto. Lo dice chi la usa. */
    var vuoto: () -> Boolean = { true }
    /** La frase che arriva dopo [RITARDO] ms. */
    var frase: CharSequence = ctx.getString(R.string.cloud_reading)

    private val righe = Righe(ctx)
    private val scritta = TextView(ctx).apply {
        setTextAppearance(R.style.TextAppearance_Viewer_Prose_Small)
        setTextColor(ContextCompat.getColor(ctx, R.color.ink_muted))
        gravity = Gravity.CENTER
        val p = ctx.dp(16); setPadding(p, ctx.dp(8), p, ctx.dp(8))
    }
    private val dopo = Runnable { scritta.text = frase; Motion.fade(scritta, true) }

    init {
        addView(righe, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scritta, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        scritta.visibility = View.GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun setVisibility(visibility: Int) {
        val era = getVisibility()
        super.setVisibility(visibility)
        @Suppress("SENSELESS_COMPARISON") if (scritta == null) return // chiamata dal costruttore di View, prima dei campi
        if (visibility == era && visibility == View.VISIBLE) return
        removeCallbacks(dopo)
        Motion.setShown(scritta, false)
        if (visibility == View.VISIBLE) {
            val sotto = !vuoto()
            righe.isVisible = !sotto
            scritta.background = if (sotto) ContextCompat.getDrawable(context, R.drawable.slip) else null
            (scritta.layoutParams as LayoutParams).gravity = if (sotto) Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else Gravity.CENTER
            (scritta.layoutParams as LayoutParams).bottomMargin = if (sotto) context.dp(24) else 0
            postDelayed(dopo, RITARDO)
        }
    }

    override fun onDetachedFromWindow() { removeCallbacks(dopo); super.onDetachedFromWindow() }

    /** Le righe ferme: bollino 44 dp e due tratti, come una riga della lista; nessuna animazione infinita. */
    private class Righe(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.placeholder) }
        private val r = ctx.resources.getDimension(R.dimen.radius_cut)
        private val d = ctx.resources.displayMetrics.density
        private val box = RectF()
        override fun onDraw(c: Canvas) {
            val alta = 66 * d
            var y = 12 * d
            var i = 0
            while (y + alta <= height && i < 8) {
                val cy = y + alta / 2
                box.set(16 * d, cy - 22 * d, 60 * d, cy + 22 * d); c.drawRoundRect(box, r, r, p)
                val x = 76 * d
                val lungo = (width - x - 16 * d) * (if (i % 2 == 0) 0.62f else 0.48f)
                box.set(x, cy - 13 * d, x + lungo, cy - 3 * d); c.drawRoundRect(box, r, r, p)
                box.set(x, cy + 5 * d, x + lungo * 0.6f, cy + 12 * d); c.drawRoundRect(box, r, r, p)
                y += alta; i++
            }
        }
    }

    companion object { const val RITARDO = 400L }
}

/** I dialoghi: il vestito viene dal tema (ThemeOverlay.Viewer.Dialog); qui solo ciò che il tema non sa. */
object Dialoghi {
    /**
     * Il gesto che non torna indietro (Delete forever, Empty trash, Delete permanently): il bottone di conferma perde
     * l'inchiostro pieno e si scrive in vermiglio, come «Peso.Irreversibile» del PC. L'unico rosso dei dialoghi.
     */
    fun pericolo(d: AlertDialog) {
        try {
            d.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.let { b ->
                val ctx = b.context
                (b as? MaterialButton)?.let {
                    it.backgroundTintList = Sections.tint(android.graphics.Color.TRANSPARENT)
                    it.strokeColor = Sections.tint(ContextCompat.getColor(ctx, R.color.vermilion))
                    it.strokeWidth = ctx.dp(1)
                }
                b.setTextColor(ContextCompat.getColor(ctx, R.color.vermilion))
            }
        } catch (_: Exception) {}
    }
}

/** Le icone vere dentro una riga di testo (al posto dei glifi ✓ ★ ⚠ scritti come lettere). */
object Icone {
    /** [testo] con l'icona [res] al posto del primo [segno], alta come il carattere, nel colore [colore]. */
    fun dentro(ctx: Context, testo: CharSequence, segno: String, res: Int, colore: Int, latoPx: Int): CharSequence {
        val i = testo.indexOf(segno)
        if (i < 0) return testo
        val d = ContextCompat.getDrawable(ctx, res)?.mutate() ?: return testo
        d.setTint(colore); d.setBounds(0, 0, latoPx, latoPx)
        return SpannableStringBuilder(testo).apply {
            setSpan(ImageSpan(d, if (android.os.Build.VERSION.SDK_INT >= 29) ImageSpan.ALIGN_CENTER else ImageSpan.ALIGN_BASELINE),
                i, i + segno.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Per una TextView: l'icona alta come il suo testo e del suo colore. */
    fun dentro(v: TextView, testo: CharSequence, segno: String, res: Int): CharSequence =
        dentro(v.context, testo, segno, res, v.currentTextColor, (v.textSize * 1.05f).toInt())
}
