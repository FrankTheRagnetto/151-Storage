package com.the151universe.storage

import android.animation.ArgbEvaluator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.chip.Chip
import com.google.android.material.shape.ShapeAppearanceModel
import java.util.Locale
import com.the151universe.storage.MainActivity.Companion.TAB_H
import com.the151universe.storage.MainActivity.Companion.TAB_DROP
import com.the151universe.storage.MainActivity.Companion.HINGE_MS
import com.the151universe.storage.MainActivity.Companion.HINGE

// MainActivity, il manuale dei Documenti: le linguette delle sezioni e la lastra che prende la loro tinta.

// ---------------------------------------------------------------- il manuale: linguette e lastra

/** Una linguetta di sezione: tinta piena, angoli alti tagliati, il foro quando è scelta. */
internal fun MainActivity.sectionTab(c: Cat): Chip = Chip(this).apply {
    id = View.generateViewId()
    tag = c.name
    val hue = Sections.hue(context, c)
    val ink = Sections.onHue(context, hue)
    isCheckable = true
    isChecked = c == cat
    setEnsureMinTouchTargetSize(false)
    chipMinHeight = dp(TAB_H).toFloat()
    shapeAppearanceModel = ShapeAppearanceModel.builder(context, R.style.Shape_Viewer_Tab, 0).build()
    chipBackgroundColor = Sections.tint(hue)
    chipStrokeWidth = 0f
    rippleColor = Sections.tint(ContextCompat.getColor(context, if (ink == ContextCompat.getColor(context, R.color.on_hue_dark)) R.color.ripple_on_light_hue else R.color.ripple_on_dark_hue))
    setTextAppearance(R.style.TextAppearance_Viewer_Tab)
    isAllCaps = false // le maiuscole le mettiamo noi: textAllCaps butterebbe via il conteggio in mono
    setTextColor(ink)
    checkedIcon = ContextCompat.getDrawable(context, R.drawable.punch_hole)
    checkedIconTint = null
    isCheckedIconVisible = true
    // un posto vuoto della misura del foro anche da non scelta: scegliendola non si allarga e le altre stanno ferme
    chipIcon = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
    isChipIconVisible = true
    chipIconSize = dp(10).toFloat()
    iconStartPadding = dp(2).toFloat()
    chipStartPadding = dp(8).toFloat()
    chipEndPadding = dp(10).toFloat()
    textStartPadding = dp(6).toFloat()
    textEndPadding = dp(2).toFloat()
    elevation = 0f
    stateListAnimator = null
    text = tabLabel(c, null)
    contentDescription = c.label
    translationY = if (c == cat) 0f else dp(TAB_DROP).toFloat()
}

/** «PDF 5»: nome della sezione in Archivo condensato, quanti file in mono. */
internal fun MainActivity.tabLabel(c: Cat, n: Int?): CharSequence {
    val name = c.label.uppercase(Locale.UK)
    if (n == null) return name
    val num = String.format(Locale.UK, "%,d", n)
    val s = SpannableString("$name  $num")
    monoFace?.let { s.setSpan(FaceSpan(it, 0.92f), name.length + 2, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    return s
}

/**
 * La sezione scelta diventa la lastra: la linguetta sale, le altre restano dietro, e la lastra
 * prende la tinta. Niente curve: due scatti in 90 ms, come un foglio che gira sui fori
 * (con «Rimuovi animazioni» di Android il cambio è istantaneo).
 */
internal fun MainActivity.paintBoard(animate: Boolean) {
    val hue = Sections.hue(this, cat)
    val ink = Sections.onHue(this, hue)
    boardAnim?.cancel()
    val from = (libBoard.background as? android.graphics.drawable.ColorDrawable)?.color ?: hue
    for ((k, chip) in chipOf) {
        val target = if (k == cat) 0f else dp(TAB_DROP).toFloat()
        if (animate) chip.animate().translationY(target).setDuration(HINGE_MS).setInterpolator(HINGE).start()
        else chip.translationY = target
        // solo la sezione scelta tiene la tinta piena; le altre si spengono verso il nero
        // («the only place in the app that shouts»): stessa legge delle linguette dei posti
        val h = Sections.hue(this, k)
        val on = k == cat
        val spento = androidx.core.graphics.ColorUtils.blendARGB(h, android.graphics.Color.BLACK, 0.45f)
        chip.chipBackgroundColor = Sections.tint(if (on) h else spento)
        // anche qui l'inchiostro del fondo vero (prima R.color.ink, scuro di giorno su un fondo scurito)
        chip.setTextColor(if (on) Sections.onHue(this, h)
            else androidx.core.graphics.ColorUtils.setAlphaComponent(Sections.onHue(this, spento), 215))
    }
    if (!animate || from == hue) { libBoard.setBackgroundColor(hue); return }
    boardAnim = ValueAnimator.ofObject(ArgbEvaluator(), from, hue).apply {
        duration = HINGE_MS
        interpolator = TimeInterpolator { t -> if (t < 0.5f) 0f else 1f }
        addUpdateListener { libBoard.setBackgroundColor(it.animatedValue as Int) }
        start()
    }
    // toccare una linguetta non fa più scorrere la fila verso di lei («it moves the tabs towards audio»);
    // la fila si sposta solo strisciando sul foglio (TabSwipe) e all'apertura
    if (placeTabs.isNotEmpty()) paintPlaces()
}

/**
 * La linguetta scelta resta in vista e nessuna resta tagliata a metà parola: a sinistra si mostra
 * intera anche quella prima, a destra quella dopo (se ci stanno).
 */
internal fun MainActivity.revealTab() {
    val p = chips.parent as? View ?: return
    val c = chipOf[cat] ?: return
    val i = chips.indexOfChild(c)
    val prev = if (i > 0) chips.getChildAt(i - 1) else null
    val next = if (i < chips.childCount - 1) chips.getChildAt(i + 1) else null
    val pad = dp(8)
    val left = maxOf(0, (prev ?: c).left - pad)
    val right = (next ?: c).right + pad - p.width
    val x = p.scrollX
    when {
        left < x -> (p as? android.widget.HorizontalScrollView)?.smoothScrollTo(maxOf(0, left), 0) ?: p.scrollTo(maxOf(0, left), 0)
        right > x -> (p as? android.widget.HorizontalScrollView)?.smoothScrollTo(minOf(right, maxOf(0, left)), 0) ?: p.scrollTo(minOf(right, maxOf(0, left)), 0)
    }
}

private class FaceSpan(private val face: Typeface, private val scale: Float) : MetricAffectingSpan() {
    override fun updateDrawState(tp: TextPaint) = apply(tp)
    override fun updateMeasureState(tp: TextPaint) = apply(tp)
    private fun apply(tp: TextPaint) { tp.typeface = face; tp.textSize *= scale }
}
