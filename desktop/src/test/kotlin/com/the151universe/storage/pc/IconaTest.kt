package com.the151universe.storage.pc

import javax.imageio.ImageIO
import kotlin.test.*

/**
 * L'icona del PC con lo stesso peso delle sorelle (piccola accanto a quella di Entertainment): il
 * disegno chiaro occupa più di metà del lato, come la sorgente della famiglia (151-art/design/icone/storage.svg).
 */
class IconaTest {
    @Test fun disegnoGrandeComeLeSorelle() {
        val img = ImageIO.read(javaClass.classLoader.getResourceAsStream("icona.png")!!)
        var x0 = img.width; var x1 = -1
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val p = img.getRGB(x, y); val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255; val a = (p ushr 24)
            if (a > 200 && r > 180 && g > 170 && b > 220) { x0 = minOf(x0, x); x1 = maxOf(x1, x) }
        }
        val parte = (x1 - x0 + 1).toDouble() / img.width
        assertTrue(parte >= 0.5, "il disegno occupa ${"%.0f".format(parte * 100)}% del lato (Entertainment ~60%)")
    }
}
