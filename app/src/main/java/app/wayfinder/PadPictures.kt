package app.wayfinder

import androidx.compose.runtime.Immutable
import app.wayfinder.PadArtPalette as C

/*
 * 1.5-beta3 step C (study V1-V7, V12; the owner: "controllers must look like their real-life
 * counterparts", "generic = Xbox-like"): the Controller pages' pictures as DATA — shapes in a viewBox (paths, circles,
 * rounded rects, lines, centred words, gradients in a shape's own box as SVG's objectBoundingBox) that PadPictureCanvas.kt
 * draws and PadArtExportTest writes to SVG. Ported shape by shape from the approved drawings
 * (a drawing script: xbox, dualsense, switch_pro, joycons, thor_photo) and the approved
 * mockup's mini Thor. Real body colours come from PadArtPalette.kt; what the theme decides (the
 * outline that keeps a body on its card, the mini Thor's frame and lit screen, the battery) from a [PicTheme].
 * PlayStation's marks and the small arrows are drawn as shapes, never typed (the app's rule, ui.FaceMark). Pure Kotlin.
 * (PadArt.kt stays Game controls' drawing system: parts, walk, tags; these are pictures, nothing in them is selected.)
 *
 * 1.5-beta3 photo redraw (2026-11-25, after a photo review): every family redrawn from photos of the real
 * controllers and ported shape for shape from the approved drawings (its _new.svg files): the
 * Thor as its GREY edition (thor_grey_option.svg; its small icon and the mini Thors the same), PlayStation's marks in
 * their colours on the DualSense and the DualShock 4, the Joy-Cons neon blue left and neon red right. The theme still
 * draws every body's outline ([PadArtPalette.rim]); the drawings' own outline colours are only their dark / light cards'.
 */

data class PicPt(val x: Float, val y: Float)
data class PicBox(val x: Float, val y: Float, val w: Float, val h: Float) {
    val r get() = x + w
    val b get() = y + h
    fun overlaps(o: PicBox) = x < o.r && o.x < r && y < o.b && o.y < b
    fun contains(o: PicBox) = o.x >= x && o.y >= y && o.r <= r && o.b <= b
    fun union(o: PicBox): PicBox { val nx = minOf(x, o.x); val ny = minOf(y, o.y); return PicBox(nx, ny, maxOf(r, o.r) - nx, maxOf(b, o.b) - ny) }
    fun grow(m: Float) = PicBox(x - m, y - m, w + 2 * m, h + 2 * m)
}
data class PicStop(val at: Float, val argb: Long)

/** A fill: a colour, or a gradient in the shape's own box (0..1 each way, as SVG's default objectBoundingBox units).
 *  (@Immutable, step C review: a picture's view can skip when nothing changed; every value here is a val.) */
@Immutable
sealed class PicPaint {
    data class Solid(val argb: Long) : PicPaint()
    data class Linear(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val stops: List<PicStop>) : PicPaint()
    data class Radial(val cx: Float, val cy: Float, val r: Float, val stops: List<PicStop>) : PicPaint()
}

/** One shape. [rim] = the body's edge: drawn at least 1.5 dp wide at any size, so a small mark keeps its outline; [dash] =
 *  that edge dashed (a controller away, study B2). */
@Immutable
sealed class PicShape {
    data class PathS(val d: String, val fill: PicPaint? = null, val stroke: Long? = null, val width: Float = 0f,
                     val round: Boolean = false, val rim: Boolean = false, val dash: Boolean = false) : PicShape()
    data class CircleS(val cx: Float, val cy: Float, val r: Float, val fill: PicPaint? = null, val stroke: Long? = null,
                       val width: Float = 0f) : PicShape()
    data class RectS(val x: Float, val y: Float, val w: Float, val h: Float, val rx: Float, val fill: PicPaint? = null,
                     val stroke: Long? = null, val width: Float = 0f, val rim: Boolean = false, val dash: Boolean = false) : PicShape()
    data class LineS(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val stroke: Long, val width: Float,
                     val round: Boolean = true) : PicShape()
    /** Words centred on ([x], [y]), [size] units high (letters on buttons, a tag's job); [weight] the font's (CSS) weight:
     *  700 bold, 400 plain, 500 the photo redraws' thin print on the Pro and the right Joy-Con. */
    data class TextS(val x: Float, val y: Float, val text: String, val size: Float, val color: Long, val bold: Boolean = true,
                     val weight: Int = if (bold) 700 else 400) : PicShape()
    /** [shapes] moved by ([dx], [dy]) (the Joy-Cons, each half slid toward the other). */
    data class GroupS(val dx: Float, val dy: Float, val shapes: List<PicShape>) : PicShape()
}

/** Which controller a picture shows. [talk] = how TalkBack names it. */
enum class PicFamily(val talk: String) {
    THOR("the Thor"), DUALSENSE("a DualSense"), XBOX("an Xbox controller"), PRO("a Switch Pro Controller"),
    JOYCONS("two Joy-Cons"), JOYCON_L("a left Joy-Con"), JOYCON_R("a right Joy-Con"), GENERIC("a controller like an Xbox one"),
    /** Step C review: a DualShock 4 has its own drawing (no Mute, the light bar on the touchpad); a PlayStation pad whose model
     *  isn't known yet is drawn as a DualSense and named only "a PlayStation controller" (TalkBack never names the wrong one). */
    DUALSHOCK4("a DualShock 4"), PLAYSTATION("a PlayStation controller");
    companion object {
        /** DualSense and DualSense Edge (as ControllerKind / PadArt tell them). */
        val DUALSENSE_PIDS = setOf(0x0ce6, 0x0df2)
        /** DualShock 4 (first and second model, the wireless adapter). */
        val DUALSHOCK4_PIDS = setOf(0x05c4, 0x09cc, 0x0ba0)
        /** A controller's picture: by its kind and product id only (never its name); every unknown pad is drawn Xbox-like
         *  (by design). [pid] -1 = not known. */
        fun of(kind: ControllerKind, pid: Int = -1): PicFamily = when (kind) {
            ControllerKind.THOR -> THOR
            ControllerKind.PLAYSTATION -> when (pid) { in DUALSENSE_PIDS -> DUALSENSE; in DUALSHOCK4_PIDS -> DUALSHOCK4; else -> PLAYSTATION }
            ControllerKind.XBOX -> XBOX
            ControllerKind.NINTENDO_PRO -> PRO
            ControllerKind.JOYCON_PAIR -> JOYCONS
            ControllerKind.JOYCON_L -> JOYCON_L
            ControllerKind.JOYCON_R -> JOYCON_R
            ControllerKind.GENERIC -> GENERIC
        }
    }
}

/** A button that can hold a job (Home, Back, AYN) and has a place on the picture: [PadPictures.partOf] reads its name. */
enum class PicPart { HOME, TOUCHPAD, MUTE, SHARE, CAPTURE }

/** Where a job's tag goes for a part: from the part ([from]) through [via] (bends that keep the leader clear of the other
 *  buttons) to ([x], [y]); [align] 1 = the tag starts at x (centred on y), -1 = it ends at x, 0 = it hangs under (x, y),
 *  centred on x moved by [dx] (step C review: the Xbox and Pro tags sit in the gap between the grips, not above the
 *  controller, so the picture keeps its size). */
data class PicTagSpot(val from: PicPt, val x: Float, val y: Float, val align: Int, val via: List<PicPt> = emptyList(), val dx: Float = 0f)

/**
 * A picture: [box] its viewBox, [shapes] in drawing order, [talk] what TalkBack says of it (never empty), [spots] where
 * each job part's tag goes, [named] boxes the tests read (the Thor's "lid" and "base": the same width).
 */
@Immutable
class PadPicture(val family: PicFamily?, val box: PicBox, val shapes: List<PicShape>, val talk: String,
                 val spots: Map<PicPart, PicTagSpot> = emptyMap(), val named: Map<String, PicBox> = emptyMap())

/** A job written on a part of the picture: "Home" on PS (V5, GitHub #137). */
data class PicTag(val text: String, val part: PicPart)

object PadPictures {
    // ── the outlines and parts (the photo redraws; the units of each viewBox) ──
    // the Xbox Series (and the generic pad, the white one): xbox_new.svg
    const val XBOX_BODY = "M500 76 C530 76 560 75.7 590 76 C620 76.3 653 76.4 680 77.9 C707 79.3 732.4 80.7 752 84.7 " +
        "C771.6 88.7 785 94.2 797.9 102.1 C810.8 109.9 820.2 121.7 829.4 131.9 C838.5 142 845.5 152.6 852.8 162.9 " +
        "C860.1 173.2 867 183.6 872.9 193.9 C878.9 204.3 883 211.5 888.4 225 C893.9 238.4 900.3 258.1 905.5 274.6 " +
        "C910.7 291.2 915.4 307.7 919.8 324.3 C924.2 340.8 928.4 357.4 932 373.9 C935.5 390.5 938.4 407 941.1 423.6 " +
        "C943.8 440.1 946.5 456.7 948.1 473.2 C949.7 489.8 950.3 506.3 950.6 522.9 C951 539.4 950.6 557.2 950 572.6 " +
        "C949.4 587.9 949.1 601.8 947.3 614.8 C945.5 627.7 943.2 639.8 939.2 650.1 C935.2 660.5 929.3 669.7 923 676.8 " +
        "C916.7 684 908.9 689.7 901.4 693 C893.9 696.3 885 697.1 878 696.7 C871 696.3 865 694.4 859.1 690.5 " +
        "C853.2 686.6 848.5 680.1 842.9 673.1 C837.3 666.1 832.2 656.8 825.8 648.3 C819.3 639.8 812.3 630.7 804.2 622.2 " +
        "C796.1 613.7 787.4 605.4 777.2 597.4 C767 589.3 754.7 580.4 743 573.8 C731.3 567.2 720.5 562.1 707 557.7 " +
        "C693.5 553.2 681.5 549.8 662 547.1 C642.5 544.4 617 542.7 590 541.5 C563 540.4 530 540.3 500 540.3 " +
        "C470 540.3 437 540.4 410 541.5 C383 542.7 357.5 544.4 338 547.1 C318.5 549.8 306.5 553.2 293 557.7 " +
        "C279.5 562.1 268.7 567.2 257 573.8 C245.3 580.4 233 589.3 222.8 597.4 C212.6 605.4 203.9 613.7 195.8 622.2 " +
        "C187.7 630.7 180.7 639.8 174.2 648.3 C167.8 656.8 162.7 666.1 157.1 673.1 C151.6 680.1 146.7 686.6 140.9 690.5 " +
        "C135 694.4 129.1 696.3 122 696.7 C114.9 697.1 106.1 696.3 98.6 693 C91.1 689.7 83.3 684 77 676.8 " +
        "C70.7 669.7 64.8 660.5 60.8 650.1 C56.7 639.8 54.5 627.7 52.7 614.8 C50.9 601.8 50.6 587.9 50 572.6 " +
        "C49.4 557.2 49 539.4 49.4 522.9 C49.7 506.3 50.3 489.8 51.9 473.2 C53.5 456.7 56.2 440.1 58.9 423.6 " +
        "C61.6 407 64.5 390.5 68 373.9 C71.6 357.4 75.8 340.8 80.2 324.3 C84.6 307.7 89.3 291.2 94.5 274.6 " +
        "C99.7 258.1 106.1 238.4 111.6 225 C117 211.5 121.1 204.3 127.1 193.9 C133 183.6 139.9 173.2 147.2 162.9 " +
        "C154.5 152.6 161.5 142 170.6 131.9 C179.8 121.7 189.2 109.9 202.1 102.1 C215 94.2 228.3 88.7 248 84.7 " +
        "C267.7 80.7 293 79.3 320 77.9 C347 76.4 380 76.3 410 76 C440 75.7 470 76 500 76 Z"
    const val XBOX_LB = "M365 76 C351.5 75.1 341.3 72.3 329 70.4 C316.7 68.6 302 65.7 291.2 64.8 C280.4 64 272.9 64.3 264.2 65.4 " +
        "C255.5 66.6 249.7 67.6 239 71.7 C228.3 75.7 212.5 81.2 200.3 89.7 C188.2 98.1 175.9 111.6 166.1 122.6 " +
        "C156.4 133.5 147.3 146.3 141.8 155.4 C136.3 164.6 135.7 170.8 133.2 177.2 C130.8 183.6 130.7 186 127.1 193.9 " +
        "C128.5 194.4 142.9 175.1 151 165.5 C159 155.9 166.4 145.8 175.6 136.3 C184.8 126.9 193.8 116.1 206.2 108.8 " +
        "C218.5 101.4 230.5 96.6 249.6 92.3 C268.6 88 301.1 85.7 320.3 83 C339.6 80.2 350.1 77.2 365 76 Z"
    const val XBOX_RB = "M635 76 C648.5 75.1 658.7 72.3 671 70.4 C683.3 68.6 698 65.7 708.8 64.8 C719.6 64 727.1 64.3 735.8 65.4 " +
        "C744.5 66.6 750.4 67.6 761 71.7 C771.6 75.7 787.6 81.2 799.7 89.7 C811.9 98.1 824.1 111.6 833.9 122.6 " +
        "C843.6 133.5 852.7 146.3 858.2 155.4 C863.7 164.6 864.3 170.8 866.8 177.2 C869.2 183.6 869.3 186 872.9 193.9 " +
        "C871.5 194.4 857.1 175.1 849 165.5 C841 155.9 833.6 145.8 824.4 136.3 C815.2 126.9 806.2 116.1 793.8 108.8 " +
        "C781.5 101.4 769.5 96.6 750.4 92.3 C731.4 88 698.9 85.7 679.7 83 C660.4 80.2 649.9 77.2 635 76 Z"
    const val XBOX_CROSS = "M343.9 330.7 Q343.9 323.7 350.9 323.7 L388.1 323.7 Q395.1 323.7 395.1 330.7 L395.1 371.9 L436.3 371.9 " +
        "Q443.3 371.9 443.3 378.9 L443.3 416.2 Q443.3 423.2 436.3 423.2 L395.1 423.2 L395.1 464.3 Q395.1 471.3 388.1 471.3 " +
        "L350.9 471.3 Q343.9 471.3 343.9 464.3 L343.9 423.2 L302.7 423.2 Q295.7 423.2 295.7 416.2 L295.7 378.9 " +
        "Q295.7 371.9 302.7 371.9 L343.9 371.9 Z"
    const val XBOX_SHARE_PRINT = "M489 281.1 L489 289.1 L511 289.1 L511 281.1 M500 285.1 L500 273.1 M495 278.1 L500 273.1 L505 278.1"
    // the DualSense: dualsense_new_coloursyms.svg
    const val DS_L1 = "M135.4 146.5 C138.2 143.5 143.9 133.9 152.2 128.8 C160.4 123.6 172.3 119.3 184.7 115.7 " +
        "C197.2 112.2 211.9 109.2 226.7 107.3 C241.4 105.5 262.7 104.9 273.2 104.5 C283.8 104.2 287.2 105.3 290 105.5 " +
        "L290 137.1 L226.7 141.8 L170.8 160.4 L142.8 179.1 Z"
    const val DS_R1 = "M864.6 146.5 C861.8 143.5 856.1 133.9 847.8 128.8 C839.6 123.6 827.7 119.3 815.3 115.7 " +
        "C802.8 112.2 788.1 109.2 773.3 107.3 C758.6 105.5 737.3 104.9 726.8 104.5 C716.2 104.2 712.8 105.3 710 105.5 " +
        "L710 137.1 L773.3 141.8 L829.2 160.4 L857.2 179.1 Z"
    const val DS_BODY = "M478.1 112 C447.1 112.2 330.5 112.5 291.8 112.9 C253.2 113.4 261.9 113.4 246.2 114.8 " +
        "C230.5 116.2 211.6 118.8 197.8 121.3 C184 123.8 172.5 126.7 163.3 129.7 C154.2 132.6 149.4 135 142.8 139 " +
        "C136.3 143 130 147.7 124.2 153.9 C118.5 160.1 113.7 167.9 108.4 176.3 C103.1 184.6 97.2 194.9 92.5 204.2 " +
        "C87.9 213.5 84.3 220.8 80.4 232.1 C76.6 243.5 72.7 257 69.3 272.2 C65.8 287.4 62.4 305.6 60 323.4 " +
        "C57.5 341.3 55.6 360.7 54.4 379.3 C53.1 397.9 52.5 415 52.5 435.2 C52.5 455.3 53.1 481.7 54.4 500.4 " +
        "C55.6 519 57.8 530.6 60 546.9 C62.1 563.2 64.5 582.6 67.4 598.1 C70.4 613.7 73.6 627.2 77.6 640.1 " +
        "C81.7 652.9 86.6 666 91.6 675.4 C96.6 684.9 101.7 691.3 107.4 696.9 C113.2 702.5 118.6 706 126.1 709 " +
        "C133.5 711.9 143.6 714.1 152.2 714.6 C160.7 715 170.2 713.5 177.3 711.8 C184.4 710.1 190.3 707.4 195 704.3 " +
        "C199.6 701.2 202 698.4 205.2 693.1 C208.5 687.9 211.6 680 214.5 672.7 C217.5 665.4 220 657.9 222.9 649.4 " +
        "C225.9 640.8 229.1 630.7 232.2 621.4 C235.3 612.1 238.6 602.8 241.6 593.5 C244.5 584.2 247.4 573.9 249.9 565.6 " +
        "C252.4 557.2 254.6 549 256.6 543.5 C258.5 538 259.5 535.9 261.8 532.6 C264 529.3 266.9 526.2 270.1 523.7 " +
        "C273.2 521.3 276.9 519.1 280.6 517.7 C284.3 516.3 286.6 515.8 292.4 515.2 C298.2 514.6 306.7 514.5 315.1 514.1 " +
        "C323.6 513.8 333 513.2 343.1 512.8 C353.2 512.4 364.8 512.1 375.7 511.7 C386.5 511.4 397.4 511.1 408.3 510.8 " +
        "C419.1 510.5 430 510.3 440.9 510.1 C451.7 510 463.6 509.8 473.5 509.8 C483.3 509.7 495.6 509.7 500 509.7 " +
        "L500 509.7 C504.4 509.7 516.7 509.7 526.5 509.8 C536.4 509.8 548.3 510 559.1 510.1 " +
        "C570 510.3 580.9 510.5 591.7 510.8 C602.6 511.1 613.5 511.4 624.3 511.7 C635.2 512.1 646.8 512.4 656.9 512.8 " +
        "C667 513.2 676.4 513.8 684.9 514.1 C693.3 514.5 701.8 514.6 707.6 515.2 C713.4 515.8 715.7 516.3 719.4 517.7 " +
        "C723.1 519.1 726.8 521.3 729.9 523.7 C733.1 526.2 736 529.3 738.2 532.6 C740.5 535.9 741.5 538 743.4 543.5 " +
        "C745.4 549 747.6 557.2 750.1 565.6 C752.6 573.9 755.5 584.2 758.4 593.5 C761.4 602.8 764.7 612.1 767.8 621.4 " +
        "C770.9 630.7 774.1 640.8 777.1 649.4 C780 657.9 782.5 665.4 785.5 672.7 C788.4 680 791.5 687.9 794.8 693.1 " +
        "C798 698.4 800.4 701.2 805 704.3 C809.7 707.4 815.6 710.1 822.7 711.8 C829.8 713.5 839.3 715 847.8 714.6 " +
        "C856.4 714.1 866.5 711.9 873.9 709 C881.4 706 886.8 702.5 892.6 696.9 C898.3 691.3 903.4 684.9 908.4 675.4 " +
        "C913.4 666 918.3 652.9 922.4 640.1 C926.4 627.2 929.6 613.7 932.6 598.1 C935.5 582.6 937.9 563.2 940 546.9 " +
        "C942.2 530.6 944.4 519 945.6 500.4 C946.9 481.7 947.5 455.3 947.5 435.2 C947.5 415 946.9 397.9 945.6 379.3 " +
        "C944.4 360.7 942.5 341.3 940 323.4 C937.6 305.6 934.2 287.4 930.7 272.2 C927.3 257 923.4 243.5 919.6 232.1 " +
        "C915.7 220.8 912.1 213.5 907.5 204.2 C902.8 194.9 896.9 184.6 891.6 176.3 C886.3 167.9 881.5 160.1 875.8 153.9 " +
        "C870 147.7 863.7 143 857.2 139 C850.6 135 845.8 132.6 836.7 129.7 C827.5 126.7 816 123.8 802.2 121.3 " +
        "C788.4 118.8 769.5 116.2 753.8 114.8 C738.1 113.4 746.8 113.4 708.2 112.9 C669.5 112.5 552.9 112.2 521.9 112 Z"
    const val DS_LIP_L = "M177.3 711.8 C184.4 710.1 190.3 707.4 195 704.3 C199.6 701.2 202 698.4 205.2 693.1 " +
        "C208.5 687.9 211.6 680 214.5 672.7 C217.5 665.4 220 657.9 222.9 649.4 C225.9 640.8 229.1 630.7 232.2 621.4 " +
        "C235.3 612.1 238.6 602.8 241.6 593.5 C244.5 584.2 247.4 573.9 249.9 565.6 C252.4 557.2 254.6 549 256.6 543.5 " +
        "C258.5 538 259.5 535.9 261.8 532.6 C259.8 534 253.8 538.2 249.9 541.3 C246.1 544.5 242.3 547.9 238.8 551.6 " +
        "C235.2 555.3 231.8 558.7 228.5 563.7 C225.3 568.7 222.3 574.9 219.2 581.4 C216.1 587.9 212.8 595 209.9 602.8 " +
        "C206.9 610.6 204 619.4 201.5 628 C199 636.5 196.9 646.1 195 654 C193.1 661.9 191.6 668.8 190.3 675.4 " +
        "C189.1 682.1 188.6 688.8 187.5 694.1 L183.8 707.1 Z"
    const val DS_LIP_R = "M822.7 711.8 C815.6 710.1 809.7 707.4 805 704.3 C800.4 701.2 798 698.4 794.8 693.1 " +
        "C791.5 687.9 788.4 680 785.5 672.7 C782.5 665.4 780 657.9 777.1 649.4 C774.1 640.8 770.9 630.7 767.8 621.4 " +
        "C764.7 612.1 761.4 602.8 758.4 593.5 C755.5 584.2 752.6 573.9 750.1 565.6 C747.6 557.2 745.4 549 743.4 543.5 " +
        "C741.5 538 740.5 535.9 738.2 532.6 C740.2 534 746.2 538.2 750.1 541.3 C753.9 544.5 757.7 547.9 761.2 551.6 " +
        "C764.8 555.3 768.2 558.7 771.5 563.7 C774.7 568.7 777.7 574.9 780.8 581.4 C783.9 587.9 787.2 595 790.1 602.8 " +
        "C793.1 610.6 796 619.4 798.5 628 C801 636.5 803.1 646.1 805 654 C806.9 661.9 808.4 668.8 809.7 675.4 " +
        "C810.9 682.1 811.4 688.8 812.5 694.1 L816.2 707.1 Z"
    const val DS_PLATE = "M478.1 115.7 C451.7 115.7 348.8 115.7 319.8 115.7 C290.8 115.7 307.8 115.1 304 115.7 " +
        "C300.1 116.3 297.7 116.7 296.5 119.5 C295.3 122.2 296 124.9 296.5 132.5 C297 140.1 298.1 148.8 299.3 165.1 " +
        "C300.5 181.4 303 212.4 304 230.3 C304.9 248.1 305.5 260.1 304.9 272.2 C304.3 284.3 302.7 293.8 300.2 302.9 " +
        "C297.7 312.1 294.5 320 290 327.1 C285.5 334.3 279.7 339.6 273.2 345.8 C266.7 352 258 357.9 250.9 364.4 " +
        "C243.7 370.9 236.6 376.5 230.4 384.9 C224.2 393.3 218.6 404.4 213.6 414.7 C208.7 424.9 204.8 435.6 200.6 446.3 " +
        "C196.4 457.1 192.4 468.1 188.5 478.9 C184.6 489.8 181 501 177.3 511.5 C173.6 522.1 169.5 532 166.1 542.3 " +
        "C162.7 552.5 159.6 562.6 156.8 573 C154 583.4 151.5 593.5 149.4 604.7 C147.2 615.8 145.3 628.3 143.8 640.1 " +
        "C142.2 651.9 140.8 666.1 140 675.4 C139.3 684.8 138.5 690.7 139.1 695.9 C139.7 701.2 141.3 704.3 143.8 707.1 " +
        "C146.3 709.9 149.5 711.9 154 712.7 C158.5 713.5 165.8 712.7 170.8 711.8 C175.7 710.8 181 710.1 183.8 707.1 " +
        "C186.6 704.2 186.5 699.4 187.5 694.1 C188.6 688.8 189.1 682.1 190.3 675.4 C191.6 668.8 193.1 661.9 195 654 " +
        "C196.9 646.1 199 636.5 201.5 628 C204 619.4 206.9 610.6 209.9 602.8 C212.8 595 216.1 587.9 219.2 581.4 " +
        "C222.3 574.9 225.3 568.7 228.5 563.7 C231.8 558.7 235.2 555.3 238.8 551.6 C242.3 547.9 246.1 544.5 249.9 541.3 " +
        "C253.8 538.2 259.8 534 261.8 532.6 C264 529.3 266.9 526.2 270.1 523.7 C273.2 521.3 276.9 519.1 280.6 517.7 " +
        "C284.3 516.3 286.6 515.8 292.4 515.2 C298.2 514.6 306.7 514.5 315.1 514.1 C323.6 513.8 333 513.2 343.1 512.8 " +
        "C353.2 512.4 364.8 512.1 375.7 511.7 C386.5 511.4 397.4 511.1 408.3 510.8 C419.1 510.5 430 510.3 440.9 510.1 " +
        "C451.7 510 463.6 509.8 473.5 509.8 C483.3 509.7 495.6 509.7 500 509.7 L500 509.7 " +
        "C504.4 509.7 516.7 509.7 526.5 509.8 C536.4 509.8 548.3 510 559.1 510.1 C570 510.3 580.9 510.5 591.7 510.8 " +
        "C602.6 511.1 613.5 511.4 624.3 511.7 C635.2 512.1 646.8 512.4 656.9 512.8 C667 513.2 676.4 513.8 684.9 514.1 " +
        "C693.3 514.5 701.8 514.6 707.6 515.2 C713.4 515.8 715.7 516.3 719.4 517.7 C723.1 519.1 726.8 521.3 729.9 523.7 " +
        "C733.1 526.2 736 529.3 738.2 532.6 C740.2 534 746.2 538.2 750.1 541.3 C753.9 544.5 757.7 547.9 761.2 551.6 " +
        "C764.8 555.3 768.2 558.7 771.5 563.7 C774.7 568.7 777.7 574.9 780.8 581.4 C783.9 587.9 787.2 595 790.1 602.8 " +
        "C793.1 610.6 796 619.4 798.5 628 C801 636.5 803.1 646.1 805 654 C806.9 661.9 808.4 668.8 809.7 675.4 " +
        "C810.9 682.1 811.4 688.8 812.5 694.1 C813.5 699.4 813.4 704.2 816.2 707.1 C819 710.1 824.3 710.8 829.2 711.8 " +
        "C834.2 712.7 841.5 713.5 846 712.7 C850.5 711.9 853.7 709.9 856.2 707.1 C858.7 704.3 860.3 701.2 860.9 695.9 " +
        "C861.5 690.7 860.7 684.8 860 675.4 C859.2 666.1 857.8 651.9 856.2 640.1 C854.7 628.3 852.8 615.8 850.6 604.7 " +
        "C848.5 593.5 846 583.4 843.2 573 C840.4 562.6 837.3 552.5 833.9 542.3 C830.5 532 826.4 522.1 822.7 511.5 " +
        "C819 501 815.4 489.8 811.5 478.9 C807.6 468.1 803.6 457.1 799.4 446.3 C795.2 435.6 791.3 424.9 786.4 414.7 " +
        "C781.4 404.4 775.8 393.3 769.6 384.9 C763.4 376.5 756.3 370.9 749.1 364.4 C742 357.9 733.3 352 726.8 345.8 " +
        "C720.3 339.6 714.5 334.3 710 327.1 C705.5 320 702.3 312.1 699.8 302.9 C697.3 293.8 695.7 284.3 695.1 272.2 " +
        "C694.5 260.1 695.1 248.1 696 230.3 C697 212.4 699.5 181.4 700.7 165.1 C701.9 148.8 703 140.1 703.5 132.5 " +
        "C704 124.9 704.7 122.2 703.5 119.5 C702.3 116.7 699.9 116.3 696 115.7 C692.2 115.1 709.2 115.7 680.2 115.7 " +
        "C651.2 115.7 548.3 115.7 521.9 115.7 Z"
    const val DS_LIGHTBAR_L = "M307.7 141.8 C308.5 151.9 310.8 182.9 312.3 202.3 C313.9 221.7 315.4 243.3 317 258.2 " +
        "C318.5 273.1 318.4 282.7 321.7 291.7 C324.9 300.7 329.4 307.9 336.6 312.2 C343.7 316.6 356.4 316.9 364.5 317.8 " +
        "C372.6 318.8 381.6 317.8 385 317.8 "
    const val DS_LIGHTBAR_R = "M692.3 141.8 C691.5 151.9 689.2 182.9 687.7 202.3 C686.1 221.7 684.6 243.3 683 258.2 " +
        "C681.5 273.1 681.6 282.7 678.3 291.7 C675.1 300.7 670.6 307.9 663.4 312.2 C656.3 316.6 643.6 316.9 635.5 317.8 " +
        "C627.4 318.8 618.4 317.8 615 317.8 "
    const val DS_PAD = "M500 112.9 L309.5 112.9 Q302.1 112.9 303 120.4 L317 258.2 C319.8 293.6 334.7 310.4 364.5 310.4 L500 310.4 " +
        "L635.5 310.4 C665.3 310.4 680.2 293.6 683 258.2 L697 120.4 Q697.9 112.9 690.5 112.9 Z"
    const val DS_UP = "M182.8 257.5 L152.8 228.5 L152.8 193.5 Q152.8 184.5 161.8 184.5 L203.8 184.5 Q212.8 184.5 212.8 193.5 " +
        "L212.8 228.5 Z"
    const val DS_RIGHT = "M193.8 268.5 L222.8 238.5 L257.8 238.5 Q266.8 238.5 266.8 247.5 L266.8 289.5 Q266.8 298.5 257.8 298.5 " +
        "L222.8 298.5 Z"
    const val DS_DOWN = "M182.8 279.5 L212.8 308.5 L212.8 343.5 Q212.8 352.5 203.8 352.5 L161.8 352.5 Q152.8 352.5 152.8 343.5 " +
        "L152.8 308.5 Z"
    const val DS_LEFT = "M171.8 268.5 L142.8 298.5 L107.8 298.5 Q98.8 298.5 98.8 289.5 L98.8 247.5 Q98.8 238.5 107.8 238.5 L142.8 238.5 Z"
    // the DualShock 4: dualshock4_new.svg (its L1 / R1 named so the tag test can keep leaders out of them)
    const val DS4_L1 = "M158 150 C160 118 190 98 230 98 C264 98 286 106 294 124 L294 140 Z"
    const val DS4_R1 = "M842 150 C840 118 810 98 770 98 C736 98 714 106 706 124 L706 140 Z"
    const val DS4_BODY = "M500 120 L291 120 C276.7 120.3 228.2 118.8 205 122 C181.8 125.2 166 131 152 139 C138 147 129 159 121 170 " +
        "C113 181 107.7 192.8 104 205 C100.3 217.2 100.5 231.2 99 243 C97.5 254.8 97.5 265.5 95 276 " +
        "C92.5 286.5 88.3 292.7 84 306 C79.7 319.3 73.8 338.7 69 356 C64.2 373.3 58.7 391.8 55 410 " +
        "C51.3 428.2 48.5 445.8 47 465 C45.5 484.2 45.5 505.2 46 525 C46.5 544.8 47.5 566.3 50 584 " +
        "C52.5 601.7 55.7 617.3 61 631 C66.3 644.7 72.2 657 82 666 C91.8 675 106.3 682.5 120 685 " +
        "C133.7 687.5 150.3 685.3 164 681 C177.7 676.7 191.2 669.7 202 659 C212.8 648.3 221 634.2 229 617 " +
        "C237 599.8 243.7 575.2 250 556 C256.3 536.8 261.7 516 267 502 C272.3 488 279.5 477 282 472 " +
        "C288 460 296 454 318 454 L682 454 C704 454 712 460 718 472 C720.5 477 727.7 488 733 502 " +
        "C738.3 516 743.7 536.8 750 556 C756.3 575.2 763 599.8 771 617 C779 634.2 787.2 648.3 798 659 " +
        "C808.8 669.7 822.3 676.7 836 681 C849.7 685.3 866.3 687.5 880 685 C893.7 682.5 908.2 675 918 666 " +
        "C927.8 657 933.7 644.7 939 631 C944.3 617.3 947.5 601.7 950 584 C952.5 566.3 953.5 544.8 954 525 " +
        "C954.5 505.2 954.5 484.2 953 465 C951.5 445.8 948.7 428.2 945 410 C941.3 391.8 935.8 373.3 931 356 " +
        "C926.2 338.7 920.3 319.3 916 306 C911.7 292.7 907.5 286.5 905 276 C902.5 265.5 902.5 254.8 901 243 " +
        "C899.5 231.2 899.7 217.2 896 205 C892.3 192.8 887 181 879 170 C871 159 862 147 848 139 " +
        "C834 131 818.2 125.2 795 122 C771.8 118.8 723.3 120.3 709 120 Z"
    const val DS4_UP = "M185.3 196.5 L185.3 161.5 Q185.3 152.5 194.3 152.5 L228.3 152.5 Q237.3 152.5 237.3 161.5 L237.3 196.5 " +
        "L211.3 222.5 Z"
    const val DS4_RIGHT = "M248.3 207.5 L283.3 207.5 Q292.3 207.5 292.3 216.5 L292.3 250.5 Q292.3 259.5 283.3 259.5 L248.3 259.5 " +
        "L222.3 233.5 Z"
    const val DS4_DOWN = "M237.3 270.5 L237.3 305.5 Q237.3 314.5 228.3 314.5 L194.3 314.5 Q185.3 314.5 185.3 305.5 L185.3 270.5 " +
        "L211.3 244.5 Z"
    const val DS4_LEFT = "M174.3 259.5 L139.3 259.5 Q130.3 259.5 130.3 250.5 L130.3 216.5 Q130.3 207.5 139.3 207.5 L174.3 207.5 " +
        "L200.3 233.5 Z"
    const val DS4_PAD = "M348 120 L652 120 L647 252 C646 259 641 263 634 263 L366 263 C359 263 354 259 353 252 Z"
    // the Switch Pro Controller: pro_new.svg
    const val PRO_L = "M365 61 L351 61 L338 61 L326 61 L314 61 L303 61 L293 61 L283 61 L274 62 L266 63 L259 63 L252 64 L247 66 L241 67 " +
        "L236 68 L232 70 L227 71 L221 73 L216 75 L211 77 L207 80 L202 82 L198 84 L193 87 L189 89 L184 92 L179 95 L174 98 " +
        "L169 101 L165 104 L160 107 L155 110 L151 114 L147 117 L143 121 L140 124 L136 128 L133 132 L130 135 L127 139 " +
        "L124 143 L121 147 L118 151 L115 155 L113 159 L110 164 Q109 189 130 175 L133 171 L135 167 L137 164 L140 160 " +
        "L142 157 L145 153 L148 150 L150 147 L153 143 L156 140 L159 137 L162 135 L166 132 L169 129 L173 126 L177 123 " +
        "L182 120 L186 117 L191 115 L195 112 L200 109 L204 107 L209 105 L213 102 L217 100 L221 98 L225 97 L229 95 L234 93 " +
        "L239 92 L243 90 L247 89 L252 88 L257 87 L262 86 L268 86 L276 85 L284 84 L294 84 L304 84 L314 84 L326 84 L338 84 " +
        "L351 84 L365 84 Q388 72 365 61 Z"
    const val PRO_R = "M635 61 L649 61 L662 61 L674 61 L686 61 L697 61 L707 61 L717 61 L726 62 L734 63 L741 63 L748 64 L753 66 L759 67 " +
        "L764 68 L768 70 L773 71 L779 73 L784 75 L789 77 L793 80 L798 82 L802 84 L807 87 L811 89 L816 92 L821 95 L826 98 " +
        "L831 101 L835 104 L840 107 L845 110 L849 114 L853 117 L857 121 L860 124 L864 128 L867 132 L870 135 L873 139 " +
        "L876 143 L879 147 L882 151 L885 155 L887 159 L890 164 Q891 189 870 175 L867 171 L865 167 L863 164 L860 160 " +
        "L858 157 L855 153 L852 150 L850 147 L847 143 L844 140 L841 137 L838 135 L834 132 L831 129 L827 126 L823 123 " +
        "L818 120 L814 117 L809 115 L805 112 L800 109 L796 107 L791 105 L787 102 L783 100 L779 98 L775 97 L771 95 L766 93 " +
        "L761 92 L757 90 L753 89 L748 88 L743 87 L738 86 L732 86 L724 85 L716 84 L706 84 L696 84 L686 84 L674 84 L662 84 " +
        "L649 84 L635 84 Q612 72 635 61 Z"
    const val PRO_BODY = "M500 72 C455 72 402 72 365 72 C328 72 298 71 275 73 C252 75 244 78 230 82 C216 86 206 92 194 99 " +
        "C182 106 168 114 158 122 C148 131 140 139 133 149 C125 159 119 171 113 182 C107 193 102 205 98 216 " +
        "C93 227 89 239 85 250 C81 261 79 272 76 284 C73 295 70 305 68 317 C66 329 63 341 62 356 C60 370 59 388 57 405 " +
        "C56 422 54 441 54 459 C53 477 52 496 53 513 C53 530 54 544 55 558 C57 572 60 587 63 598 C66 610 69 619 73 628 " +
        "C78 637 82 645 88 652 C94 660 100 667 108 673 C115 679 123 684 131 688 C139 691 146 693 154 693 " +
        "C161 693 168 692 174 689 C180 687 185 683 190 677 C196 671 200 664 205 655 C210 647 215 636 219 626 " +
        "C224 616 226 610 231 596 C236 582 246 556 251 544 C256 532 257 531 262 526 C267 520 273 516 279 512 " +
        "C285 509 289 508 300 506 C311 504 327 503 347 501 C367 500 394 498 419 497 C444 496 473 495 500 495 " +
        "C527 495 556 496 581 497 C606 498 633 500 653 501 C673 503 689 504 700 506 C711 508 715 509 721 512 " +
        "C727 516 733 520 738 526 C743 531 744 532 749 544 C754 556 764 582 769 596 C774 610 776 616 781 626 " +
        "C785 636 790 647 795 655 C800 664 804 671 810 677 C815 683 820 687 826 689 C832 692 839 693 846 693 " +
        "C854 693 861 691 869 688 C877 684 885 679 892 673 C900 667 906 660 912 652 C918 645 922 637 927 628 " +
        "C931 619 934 610 937 598 C940 587 943 572 945 558 C946 544 947 530 947 513 C948 496 947 477 946 459 " +
        "C946 441 944 422 943 405 C941 388 940 370 938 356 C936 341 934 329 932 317 C930 305 927 295 924 284 " +
        "C921 272 919 261 915 250 C911 239 907 227 902 216 C898 205 893 193 887 182 C881 171 875 159 867 149 " +
        "C860 139 852 131 842 122 C832 114 818 106 806 99 C794 92 784 86 770 82 C756 78 748 75 725 73 " +
        "C702 71 672 72 635 72 C598 72 545 72 500 72 Z"
    const val PRO_PLATE = "M262 526 C267 520 273 516 279 512 C285 509 289 508 300 506 C311 504 327 503 347 501 C367 500 394 498 419 497 " +
        "C444 496 473 495 500 495 C527 495 556 496 581 497 C606 498 633 500 653 501 C673 503 689 504 700 506 " +
        "C711 508 715 509 721 512 C727 516 733 520 738 526 C744 521 762 509 774 500 C787 490 799 480 810 468 " +
        "C822 456 832 444 842 430 C852 417 860 402 869 387 C878 372 887 359 896 342 C905 325 919 293 924 284 " +
        "C921 272 919 261 915 250 C911 239 907 227 902 216 C898 205 893 193 887 182 C881 171 875 159 867 149 " +
        "C860 139 852 131 842 122 C832 114 818 106 806 99 C794 92 784 86 770 82 C756 78 748 75 725 73 " +
        "C702 71 672 72 635 72 C598 72 545 72 500 72 C455 72 402 72 365 72 C328 72 298 71 275 73 C252 75 244 78 230 82 " +
        "C216 86 206 92 194 99 C182 106 168 114 158 122 C148 131 140 139 133 149 C125 159 119 171 113 182 " +
        "C107 193 102 205 98 216 C93 227 89 239 85 250 C81 261 79 272 76 284 C81 293 95 325 104 342 " +
        "C113 359 122 372 131 387 C140 402 148 417 158 430 C168 444 178 456 190 468 C201 480 213 490 226 500 " +
        "C238 509 256 521 262 526 Z"
    const val PRO_SEAMS = "M76 284 C81 293 95 325 104 342 C113 359 122 372 131 387 C140 402 148 417 158 430 C168 444 178 456 190 468 " +
        "C201 480 213 490 226 500 C238 509 256 521 262 526 M738 526 C744 521 762 509 774 500 C787 490 799 480 810 468 " +
        "C822 456 832 444 842 430 C852 417 860 402 869 387 C878 372 887 359 896 342 C905 325 919 293 924 284"
    const val PRO_DPAD = "M307 287 Q307 280 314 280 L358 280 Q365 280 365 287 L365 329 L407 329 Q414 329 414 336 L414 380 Q414 387 407 387 " +
        "L365 387 L365 429 Q365 436 358 436 L314 436 Q307 436 307 429 L307 387 L265 387 Q258 387 258 380 L258 336 " +
        "Q258 329 265 329 L307 329 Z"
    const val PRO_ARROWS = "M336 296 L344 308 L329 308 Z M336 420 L329 408 L344 408 Z M274 358 L286 351 L286 366 Z M398 358 L386 366 L386 351 " +
        "Z"
    // the Joy-Cons: joycons_new.svg, joycon_l_new.svg, joycon_r_new.svg
    const val JC_L_SHOULDER = "M268.6 75.1 L258.8 75.1 L249.0 75.9 L239.4 77.3 L229.8 79.5 L220.5 82.4 L211.4 86.0 L202.6 90.3 L194.2 95.2 " +
        "L186.1 100.7 L178.4 106.8 L171.3 113.5 L164.6 120.6 L158.5 128.3 L153.0 136.4 L148.2 144.8 L143.9 153.6 " +
        "L140.3 162.8 L137.5 172.1 L144.2 173.9 L147.0 165.1 L150.3 156.4 L154.3 148.1 L159.0 140.1 L164.2 132.4 " +
        "L169.9 125.2 L176.2 118.4 L183.0 112.1 L190.2 106.3 L197.9 101.1 L205.9 96.5 L214.2 92.4 L222.8 89.0 L231.7 86.3 " +
        "L240.7 84.2 L249.8 82.8 L259.1 82.1 L268.3 82.1 Z"
    const val JC_LEFT = "M324 80 L264 80 C194.4 80 138 136.4 138 206 L138 544 C138 613.6 194.4 670 264 670 L324 670 " +
        "C328.4 670 332 665.6 332 662 L332 88 C332 84.4 328.4 80 324 80 Z"
    const val JC_R_SHOULDER = "M731.4 75.1 L741.2 75.1 L751.0 75.9 L760.6 77.3 L770.2 79.5 L779.5 82.4 L788.6 86.0 L797.4 90.3 L805.8 95.2 " +
        "L813.9 100.7 L821.6 106.8 L828.7 113.5 L835.4 120.6 L841.5 128.3 L847.0 136.4 L851.8 144.8 L856.1 153.6 " +
        "L859.7 162.8 L862.5 172.1 L855.8 173.9 L853.0 165.1 L849.7 156.4 L845.7 148.1 L841.0 140.1 L835.8 132.4 " +
        "L830.1 125.2 L823.8 118.4 L817.0 112.1 L809.8 106.3 L802.1 101.1 L794.1 96.5 L785.8 92.4 L777.2 89.0 L768.3 86.3 " +
        "L759.3 84.2 L750.2 82.8 L740.9 82.1 L731.7 82.1 Z"
    const val JC_RIGHT = "M676 80 L736 80 C805.6 80 862 136.4 862 206 L862 544 C862 613.6 805.6 670 736 670 L676 670 " +
        "C671.6 670 668 665.6 668 662 L668 88 C668 84.4 671.6 80 676 80 Z"
    // the Thor (grey edition): thor_grey_option.svg; its icon: thor_icon_new.svg
    const val THOR_LID = "M140 10 L860 10 C882.1 10 900 27.9 900 50 L900 468 C900 474.6 894.6 480 888 480 L112 480 " +
        "C105.4 480 100 474.6 100 468 L100 50 C100 27.9 117.9 10 140 10 Z"
    const val THOR_TOP_GLASS = "M140 19 L860 19 C877.1 19 891 32.9 891 50 L891 450 C891 455.5 886.5 460 881 460 L119 460 " +
        "C113.5 460 109 455.5 109 450 L109 50 C109 32.9 122.9 19 140 19 Z"
    const val THOR_TOP_SCREEN = "M140 23 L860 23 C873.8 23 885 34.2 885 48 L885 450 C885 453.3 882.3 456 879 456 L121 456 " +
        "C117.7 456 115 453.3 115 450 L115 48 C115 34.2 126.2 23 140 23 Z"
    const val THOR_BASE = "M124 480 L876 480 C889.3 480 900 490.7 900 504 L900 969 C900 988.9 883.9 1005 864 1005 L136 1005 " +
        "C116.1 1005 100 988.9 100 969 L100 504 C100 490.7 110.7 480 124 480 Z"
    const val THOR_FACE = "M122 552 L878 552 Q888 552 888 562 L888 967 Q888 993 862 993 L138 993 Q112 993 112 967 L112 562 Q112 552 122 552 " +
        "Z"
    const val THOR_DPAD = "M181 778 Q181 771 188 771 L218 771 Q225 771 225 778 L225 807 L254 807 Q261 807 261 814 L261 844 Q261 851 254 851 " +
        "L225 851 L225 880 Q225 887 218 887 L188 887 Q181 887 181 880 L181 851 L152 851 Q145 851 145 844 L145 814 " +
        "Q145 807 152 807 L181 807 Z"
    const val THOR_ICON_DPAD = "M177 771 Q177 763 185 763 L221 763 Q229 763 229 771 L229 803 L261 803 Q269 803 269 811 L269 847 Q269 855 261 855 " +
        "L229 855 L229 887 Q229 895 221 895 L185 895 Q177 895 177 887 L177 855 L145 855 Q137 855 137 847 L137 811 " +
        "Q137 803 145 803 L177 803 Z"
    /** How far each Joy-Con slides toward the other (realpads: translate(±110 0)). */
    private const val JC_SLIDE = 110f

    // ── shared pieces (step C's recipe; the photo redraws carry their own parts, these stay for any new picture) ──
    private fun solid(c: Long) = PicPaint.Solid(c)
    private fun vertical(top: Long, bottom: Long) = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, top), PicStop(1f, bottom)))
    private val STICK = PicPaint.Radial(.4f, .35f, .7f, listOf(PicStop(0f, C.STICK_HI), PicStop(.7f, C.STICK_MID), PicStop(1f, C.STICK_LO)))
    private val SHEEN = PicPaint.Radial(.5f, .1f, .8f, listOf(PicStop(0f, C.SHEEN), PicStop(1f, C.SHEEN_END)))

    private fun stick(x: Float, y: Float, r: Float): List<PicShape> = listOf(
        PicShape.CircleS(x, y, r + 10f, solid(C.STICK_RING)),
        PicShape.CircleS(x, y, r, STICK),
        PicShape.CircleS(x, y, r * .62f, null, C.STICK_LINE, 4f))

    /** A round button; [label] its letter (centred), [size] the letter's height (realpads: r × 1.15). */
    private fun btn(x: Float, y: Float, r: Float, fill: Long, label: String = "", col: Long = C.PRINT_WHITE, size: Float? = null): List<PicShape> =
        listOfNotNull(PicShape.CircleS(x, y, r, solid(fill), C.KEY_EDGE, 3f),
            if (label.isNotEmpty()) PicShape.TextS(x, y, label, size ?: r * 1.15f, col) else null)

    /** realpads' D-pad: a cross with rounded arm ends. */
    internal fun dpadPath(x: Float, y: Float, arm: Float, w: Float): String {
        val h = w / 2
        fun n(v: Float) = fmt(v)
        return "M${n(x - h)} ${n(y - arm)} Q${n(x - h)} ${n(y - arm - 6)} ${n(x)} ${n(y - arm - 6)} Q${n(x + h)} ${n(y - arm - 6)} ${n(x + h)} ${n(y - arm)} " +
            "L${n(x + h)} ${n(y - h)} L${n(x + arm)} ${n(y - h)} Q${n(x + arm + 6)} ${n(y - h)} ${n(x + arm + 6)} ${n(y)} " +
            "Q${n(x + arm + 6)} ${n(y + h)} ${n(x + arm)} ${n(y + h)} L${n(x + h)} ${n(y + h)} L${n(x + h)} ${n(y + arm)} " +
            "Q${n(x + h)} ${n(y + arm + 6)} ${n(x)} ${n(y + arm + 6)} Q${n(x - h)} ${n(y + arm + 6)} ${n(x - h)} ${n(y + arm)} " +
            "L${n(x - h)} ${n(y + h)} L${n(x - arm)} ${n(y + h)} Q${n(x - arm - 6)} ${n(y + h)} ${n(x - arm - 6)} ${n(y)} " +
            "Q${n(x - arm - 6)} ${n(y - h)} ${n(x - arm)} ${n(y - h)} L${n(x - h)} ${n(y - h)} Z"
    }
    private fun dpad(x: Float, y: Float, arm: Float, w: Float, fill: Long) = PicShape.PathS(dpadPath(x, y, arm, w), solid(fill), C.DPAD_EDGE, 3f)

    /** A number in SVG path data: no trailing ".0". */
    internal fun fmt(v: Float): String = if (v == v.toInt().toFloat()) v.toInt().toString() else ((Math.round(v * 100f) / 100f).toString())
    /** PlayStation's marks and the small symbols, as shapes ([kind]: △ □ ○ ✕ ▲ ▼ ◀ ▶ ⌂ − +), [s] = half their size. */
    private enum class Sym { TRIANGLE, SQUARE, CIRCLE, CROSS, UP, DOWN, LEFT, RIGHT, HOUSE, MINUS, PLUS }
    private fun sym(k: Sym, x: Float, y: Float, s: Float, c: Long, w: Float = 4f): List<PicShape> = when (k) {
        Sym.TRIANGLE -> listOf(PicShape.PathS("M${fmt(x)} ${fmt(y - s)} L${fmt(x + s * .92f)} ${fmt(y + s * .62f)} L${fmt(x - s * .92f)} ${fmt(y + s * .62f)} Z",
            null, c, w, round = true))
        Sym.SQUARE -> listOf(PicShape.RectS(x - s * .78f, y - s * .78f, s * 1.56f, s * 1.56f, 1.5f, null, c, w))
        Sym.CIRCLE -> listOf(PicShape.CircleS(x, y, s * .86f, null, c, w))
        Sym.CROSS -> listOf(PicShape.LineS(x - s * .78f, y - s * .78f, x + s * .78f, y + s * .78f, c, w),
            PicShape.LineS(x + s * .78f, y - s * .78f, x - s * .78f, y + s * .78f, c, w))
        Sym.UP -> listOf(PicShape.PathS("M${fmt(x)} ${fmt(y - s * .7f)} L${fmt(x + s * .8f)} ${fmt(y + s * .55f)} L${fmt(x - s * .8f)} ${fmt(y + s * .55f)} Z", solid(c)))
        Sym.DOWN -> listOf(PicShape.PathS("M${fmt(x)} ${fmt(y + s * .7f)} L${fmt(x + s * .8f)} ${fmt(y - s * .55f)} L${fmt(x - s * .8f)} ${fmt(y - s * .55f)} Z", solid(c)))
        Sym.LEFT -> listOf(PicShape.PathS("M${fmt(x - s * .7f)} ${fmt(y)} L${fmt(x + s * .55f)} ${fmt(y - s * .8f)} L${fmt(x + s * .55f)} ${fmt(y + s * .8f)} Z", solid(c)))
        Sym.RIGHT -> listOf(PicShape.PathS("M${fmt(x + s * .7f)} ${fmt(y)} L${fmt(x - s * .55f)} ${fmt(y - s * .8f)} L${fmt(x - s * .55f)} ${fmt(y + s * .8f)} Z", solid(c)))
        Sym.HOUSE -> listOf(PicShape.PathS("M${fmt(x - s * .8f)} ${fmt(y + s * .75f)} L${fmt(x - s * .8f)} ${fmt(y - s * .1f)} L${fmt(x)} ${fmt(y - s * .8f)} " +
            "L${fmt(x + s * .8f)} ${fmt(y - s * .1f)} L${fmt(x + s * .8f)} ${fmt(y + s * .75f)} Z", null, c, w, round = true))
        Sym.MINUS -> listOf(PicShape.LineS(x - s * .7f, y, x + s * .7f, y, c, w))
        Sym.PLUS -> listOf(PicShape.LineS(x - s * .7f, y, x + s * .7f, y, c, w), PicShape.LineS(x, y - s * .7f, x, y + s * .7f, c, w))
    }
    /** A round button carrying a symbol. */
    private fun symBtn(x: Float, y: Float, r: Float, fill: Long, k: Sym, c: Long, s: Float, w: Float = 4f) =
        listOf(PicShape.CircleS(x, y, r, solid(fill), C.KEY_EDGE, 3f)) + sym(k, x, y, s, c, w)

    /** Four face buttons around ([cx], [cy]), [d] apart: top, left, right, bottom (positions), each a letter. */
    private fun face(cx: Float, cy: Float, d: Float, r: Float, items: List<Triple<String, Long, Long>>): List<PicShape> =
        listOf(0f to -d, -d to 0f, d to 0f, 0f to d).zip(items).flatMap { (o, b) -> btn(cx + o.first, cy + o.second, r, b.second, b.first, b.third) }

    // ── the drawings ──

    /** The Xbox Series controller (carbon black), photo redraw ([generic]: any other pad, Xbox-like: the same outline and
     *  parts, a neutral grey, plain letters, a dark guide button with a plain ring and no prints; [white]: Robot White,
     *  exported only). */
    fun xbox(t: PicTheme, generic: Boolean = false, white: Boolean = false): PadPicture {
        val (top, bot) = when { generic -> C.GENERIC_TOP to C.GENERIC_BOTTOM; white -> C.XBOX_WHITE_TOP to C.XBOX_WHITE_BOTTOM; else -> C.XBOX_TOP to C.XBOX_BOTTOM }
        val (bTop, bBot) = when { generic -> C.GENERIC_BUMPER_TOP to C.GENERIC_BUMPER_BOTTOM; white -> C.XBOX_WHITE_BUMPER_TOP to C.XBOX_WHITE_BUMPER_BOTTOM
            else -> C.XBOX_BUMPER_TOP to C.XBOX_BUMPER_BOTTOM }
        /** The letters: the Xbox colours, or the generic pad's plain print. */
        fun ink(c: Long) = if (generic) C.GENERIC_PRINT else c
        val rim = C.rim(t)
        val s = ArrayList<PicShape>()
        val body = vertical(top, bot)
        val bump = vertical(bTop, bBot)
        val ringL = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.XBOX_RING_HI), PicStop(1f, C.XBOX_RING_LO)))
        val cup = PicPaint.Radial(0.45f, 0.4f, 0.65f, listOf(PicStop(0f, C.XBOX_CUP_HI), PicStop(1f, C.XBOX_CUP_LO)))
        val ringR = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.XBOX_RING_HI), PicStop(1f, C.XBOX_RING_LO)))
        val dish = PicPaint.Radial(0.5f, 0.45f, 0.55f, listOf(PicStop(0f, C.XBOX_DISH_IN), PicStop(1f, C.XBOX_DISH_OUT)))
        val cross = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.XBOX_CROSS_TOP), PicStop(1f, C.XBOX_CROSS_BOTTOM)))
        val key = PicPaint.Radial(0.4f, 0.3f, 0.8f, listOf(PicStop(0f, C.XBOX_KEY_HI), PicStop(1f, C.XBOX_KEY_LO)))
        val glow = PicPaint.Radial(0.46f, 0.42f, 0.58f, listOf(PicStop(0f, C.XBOX_GUIDE_HI), PicStop(0.72f, C.XBOX_GUIDE_MID), PicStop(1f, C.XBOX_GUIDE_LO)))
        s += PicShape.PathS(XBOX_BODY, body, rim, 5f, rim = true)
        s += PicShape.PathS(XBOX_LB, bump, rim, 4f, rim = true)
        s += PicShape.PathS(XBOX_RB, bump, rim, 4f, rim = true)
        s += PicShape.CircleS(240.8f, 236.1f, 77.4f, solid(C.XBOX_WELL))
        s += PicShape.CircleS(240.8f, 236.1f, 69.3f, ringL)
        s += PicShape.CircleS(240.8f, 236.1f, 64.3f, null, C.STICK_RIDGE, 3f)
        s += PicShape.CircleS(240.8f, 236.1f, 45.3f, solid(C.XBOX_CUP_GAP))
        s += PicShape.CircleS(240.8f, 236.1f, 42.3f, cup)
        s += PicShape.CircleS(648.5f, 391.3f, 77.4f, solid(C.XBOX_WELL))
        s += PicShape.CircleS(648.5f, 391.3f, 69.3f, ringR)
        s += PicShape.CircleS(648.5f, 391.3f, 64.3f, null, C.STICK_RIDGE, 3f)
        s += PicShape.CircleS(648.5f, 391.3f, 45.3f, solid(C.XBOX_CUP_GAP))
        s += PicShape.CircleS(648.5f, 391.3f, 42.3f, cup)
        s += PicShape.CircleS(369.5f, 397.5f, 86f, solid(C.XBOX_WELL))
        s += PicShape.CircleS(369.5f, 397.5f, 81f, dish)
        s += PicShape.PathS(XBOX_CROSS, cross, C.XBOX_WELL, 3f)
        s += PicShape.CircleS(753.8f, 173.5f, 34.2f, solid(C.XBOX_GAP))
        s += PicShape.CircleS(753.8f, 173.5f, 30.2f, key, C.STICK_RIDGE, 2.5f)
        s += PicShape.TextS(753.8f, 173.5f, "Y", 38f, ink(C.XBOX_Y))
        s += PicShape.CircleS(689.9f, 237.4f, 34.2f, solid(C.XBOX_GAP))
        s += PicShape.CircleS(689.9f, 237.4f, 30.2f, key, C.STICK_RIDGE, 2.5f)
        s += PicShape.TextS(689.9f, 237.4f, "X", 38f, ink(C.XBOX_X))
        s += PicShape.CircleS(817.7f, 237.4f, 34.2f, solid(C.XBOX_GAP))
        s += PicShape.CircleS(817.7f, 237.4f, 30.2f, key, C.STICK_RIDGE, 2.5f)
        s += PicShape.TextS(817.7f, 237.4f, "B", 38f, ink(C.XBOX_B))
        s += PicShape.CircleS(753.8f, 301.3f, 34.2f, solid(C.XBOX_GAP))
        s += PicShape.CircleS(753.8f, 301.3f, 30.2f, key, C.STICK_RIDGE, 2.5f)
        s += PicShape.TextS(753.8f, 301.3f, "A", 38f, ink(C.XBOX_A))
        s += PicShape.CircleS(500f, 138.7f, 43.7f, solid(C.XBOX_GAP))
        if (generic) {
            s += PicShape.CircleS(500f, 138.7f, 38.7f, key, C.GENERIC_GUIDE_EDGE, 3f)
            s += PicShape.CircleS(500f, 138.7f, 17f, null, C.GENERIC_PRINT, 5f)
        } else {
            s += PicShape.CircleS(500f, 138.7f, 38.7f, glow, C.XBOX_GUIDE_RIM, 3f)
            s += PicShape.CircleS(500f, 138.7f, 34.2f, null, C.XBOX_GUIDE_SHADE, 4f)
        }
        s += PicShape.CircleS(428.9f, 229.3f, 27.3f, solid(C.XBOX_GAP))
        s += PicShape.CircleS(428.9f, 229.3f, 24.3f, key)
        s += PicShape.CircleS(571.1f, 229.3f, 27.3f, solid(C.XBOX_GAP))
        s += PicShape.CircleS(571.1f, 229.3f, 24.3f, key)
        s += PicShape.RectS(468.6f, 262.4f, 62.7f, 39.3f, 19.6f, solid(C.XBOX_GAP))
        s += PicShape.RectS(471.6f, 265.4f, 56.7f, 33.3f, 16.6f, key)
        // View's two windows, Menu's three lines, Share's arrow out of a tray (the generic pad's are plain)
        if (!generic) {
            s += PicShape.RectS(418.9f, 220.3f, 12f, 10f, 1.5f, null, C.XBOX_PRINT, 2.4f)
            s += PicShape.RectS(424.9f, 226.3f, 13f, 11f, 1.5f, key, C.XBOX_PRINT, 2.4f)
            s += PicShape.LineS(562.1f, 223.3f, 580.1f, 223.3f, C.XBOX_PRINT, 2.4f)
            s += PicShape.LineS(562.1f, 229.3f, 580.1f, 229.3f, C.XBOX_PRINT, 2.4f)
            s += PicShape.LineS(562.1f, 235.3f, 580.1f, 235.3f, C.XBOX_PRINT, 2.4f)
            s += PicShape.PathS(XBOX_SHARE_PRINT, null, C.XBOX_PRINT, 2.4f, round = true)
        }
        return PadPicture(if (generic) PicFamily.GENERIC else PicFamily.XBOX, PicBox(0f, 40f, 1000f, 680f), s,
            if (generic) PicFamily.GENERIC.talk else PicFamily.XBOX.talk,
            // step C review (visual 1): the tags hang in the gap between the grips (the picture keeps its size); photo redraw:
            // Home's spot on the guide (y 138.7), Share's on its pill (y 282); Home's leader bends between View and the Share
            // pill (it would cross the pill) and comes down clear of the D-pad's dish
            spots = mapOf(
                PicPart.HOME to PicTagSpot(PicPt(500f, 138.7f), 470f, 580f, 0, listOf(PicPt(466f, 229f), PicPt(458f, 262f), PicPt(458f, 305f), PicPt(470f, 340f)), dx = -100f),
                PicPart.SHARE to PicTagSpot(PicPt(500f, 282f), 530f, 580f, 0, listOf(PicPt(530f, 330f)), dx = 100f),
            ))
    }

    /** A DualSense (white), photo redraw: the black plate running down both grips, the touchpad and its light bars, the PS
     *  button (a plain disc with a ring, no logo) and Mute; PlayStation's marks in their colours. [named]: a
     *  PlayStation pad whose model isn't known, drawn the same, named [PicFamily.PLAYSTATION]. */
    fun dualSense(t: PicTheme, named: PicFamily = PicFamily.DUALSENSE): PadPicture {
        val rim = C.rim(t)
        val s = ArrayList<PicShape>()
        val dsBody = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.DS_TOP), PicStop(1f, C.DS_BOTTOM)))
        val dsPlate = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.DS_PLATE_TOP), PicStop(1f, C.DS_PLATE_BOTTOM)))
        val dsStick = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.DS_STICK_HI), PicStop(0.7f, C.DS_STICK_MID), PicStop(1f, C.DS_STICK_LO)))
        s += PicShape.PathS(DS_L1, solid(C.DS_L1), rim, 4f, rim = true)
        s += PicShape.PathS(DS_R1, solid(C.DS_L1), rim, 4f, rim = true)
        s += PicShape.PathS(DS_BODY, dsBody)
        s += PicShape.PathS(DS_LIP_L, solid(C.DS_LIP))
        s += PicShape.PathS(DS_LIP_R, solid(C.DS_LIP))
        s += PicShape.PathS(DS_PLATE, dsPlate)
        s += PicShape.PathS(DS_BODY, null, rim, 5f, rim = true)
        s += PicShape.PathS(DS_LIGHTBAR_L, null, C.DS_LIGHTBAR, 7f, round = true)
        s += PicShape.PathS(DS_LIGHTBAR_R, null, C.DS_LIGHTBAR, 7f, round = true)
        // the touchpad's edge in the theme's outline colour but NOT a body edge (rim = false, as step C): no 1.5 dp floor at a
        // mark's size, no away dashes (review, photo port: it became a heavy grey box at 40 dp)
        s += PicShape.PathS(DS_PAD, solid(C.DS_PAD), rim, 4f)
        s += PicShape.RectS(256.7f, 140.9f, 20f, 40f, 10f, solid(C.DS_CREATE), C.DS_EDGE, 3f)
        s += PicShape.LineS(262.5f, 130.9f, 259.7f, 124.9f, C.DS_EDGE, 2.5f)
        s += PicShape.LineS(266.7f, 129.9f, 266.7f, 122.9f, C.DS_EDGE, 2.5f)
        s += PicShape.LineS(270.9f, 130.9f, 273.7f, 124.9f, C.DS_EDGE, 2.5f)
        s += PicShape.RectS(723.3f, 140.9f, 20f, 40f, 10f, solid(C.DS_CREATE), C.DS_EDGE, 3f)
        s += PicShape.LineS(726.3f, 123.9f, 740.3f, 123.9f, C.DS_EDGE, 2.5f)
        s += PicShape.LineS(726.3f, 128.9f, 740.3f, 128.9f, C.DS_EDGE, 2.5f)
        s += PicShape.LineS(726.3f, 133.9f, 740.3f, 133.9f, C.DS_EDGE, 2.5f)
        s += PicShape.CircleS(339.8f, 403.5f, 74.5f, solid(C.DS_STICK_DISH))
        s += PicShape.CircleS(339.8f, 403.5f, 60.5f, solid(C.DS_STICK_CAP))
        s += PicShape.CircleS(339.8f, 403.5f, 51.5f, null, C.DS_STICK_KNURL, 15f)
        s += PicShape.CircleS(339.8f, 403.5f, 43.5f, dsStick)
        s += PicShape.CircleS(660.2f, 403.5f, 74.5f, solid(C.DS_STICK_DISH))
        s += PicShape.CircleS(660.2f, 403.5f, 60.5f, solid(C.DS_STICK_CAP))
        s += PicShape.CircleS(660.2f, 403.5f, 51.5f, null, C.DS_STICK_KNURL, 15f)
        s += PicShape.CircleS(660.2f, 403.5f, 43.5f, dsStick)
        s += PicShape.CircleS(462.7f, 332.7f, 5.5f, solid(C.DS_GRILLE))
        s += PicShape.CircleS(481.4f, 332.7f, 5.5f, solid(C.DS_GRILLE))
        s += PicShape.CircleS(500f, 332.7f, 5.5f, solid(C.DS_GRILLE))
        s += PicShape.CircleS(518.6f, 332.7f, 5.5f, solid(C.DS_GRILLE))
        s += PicShape.CircleS(537.3f, 332.7f, 5.5f, solid(C.DS_GRILLE))
        s += PicShape.CircleS(472.1f, 349.5f, 5.5f, solid(C.DS_GRILLE))
        s += PicShape.CircleS(490.7f, 349.5f, 5.5f, solid(C.DS_GRILLE))
        s += PicShape.CircleS(509.3f, 349.5f, 5.5f, solid(C.DS_GRILLE))
        s += PicShape.CircleS(527.9f, 349.5f, 5.5f, solid(C.DS_GRILLE))
        s += PicShape.PathS(DS_UP, solid(C.DS_KEYS), C.DS_EDGE, 3f)
        s += PicShape.PathS("M182.8 200.5 L190.8 213.5 L174.8 213.5 Z", solid(C.DS_ARROWS))
        s += PicShape.PathS(DS_RIGHT, solid(C.DS_KEYS), C.DS_EDGE, 3f)
        s += PicShape.PathS("M250.8 268.5 L237.8 276.5 L237.8 260.5 Z", solid(C.DS_ARROWS))
        s += PicShape.PathS(DS_DOWN, solid(C.DS_KEYS), C.DS_EDGE, 3f)
        s += PicShape.PathS("M182.8 336.5 L174.8 323.5 L190.8 323.5 Z", solid(C.DS_ARROWS))
        s += PicShape.PathS(DS_LEFT, solid(C.DS_KEYS), C.DS_EDGE, 3f)
        s += PicShape.PathS("M114.8 268.5 L127.8 260.5 L127.8 276.5 Z", solid(C.DS_ARROWS))
        s += PicShape.CircleS(817.2f, 194.3f, 35.7f, solid(C.DS_KEYS), C.DS_EDGE, 3f)
        s += PicShape.PathS("M817.2 176.8 L833.3 205.2 L801.1 205.2 Z", null, C.PS_TRIANGLE, 3.5f)
        s += PicShape.CircleS(743.1f, 268.5f, 35.7f, solid(C.DS_KEYS), C.DS_EDGE, 3f)
        s += PicShape.RectS(729.4f, 254.8f, 27.3f, 27.3f, 1.5f, null, C.PS_SQUARE, 3.5f)
        s += PicShape.CircleS(891.3f, 268.5f, 35.7f, solid(C.DS_KEYS), C.DS_EDGE, 3f)
        s += PicShape.CircleS(891.3f, 268.5f, 15f, null, C.PS_CIRCLE, 3.5f)
        s += PicShape.CircleS(817.2f, 342.6f, 35.7f, solid(C.DS_KEYS), C.DS_EDGE, 3f)
        s += PicShape.LineS(803.6f, 328.9f, 830.9f, 356.2f, C.PS_CROSS, 3.5f)
        s += PicShape.LineS(830.9f, 328.9f, 803.6f, 356.2f, C.PS_CROSS, 3.5f)
        s += PicShape.CircleS(500f, 403.5f, 22f, solid(C.DS_GRILLE), C.DS_PS_EDGE, 2f)
        s += PicShape.CircleS(500f, 403.5f, 9f, null, C.DS_PS_MARK, 3.5f)
        s += PicShape.RectS(475f, 457.5f, 50f, 13f, 6.5f, solid(C.DS_MUTE), C.DS_GRILLE, 2f)
        return PadPicture(named, PicBox(0f, 70f, 1000f, 650f), s, named.talk,
            spots = mapOf(   // the approved mockup's three tags (section 8, "A connected controller")
                // step C review (visual 2): the touchpad's leader runs above the triangle; photo redraw: it bends at the
                // touchpad's top corner (Options moved under its old line), Home's dot on the PS button's edge (y 412),
                // Mute's on its pill (y 466); Home's tag a little lower (y 640) so its leader clears the left stick's dish.
                // Port review: the touchpad's leader bends ABOVE R1 (692,90; R1's top is y 104.5), not along it (via 690,118 it ran
                // inside R1 from x 711 to 784 and read as "R1 = Back")
                PicPart.TOUCHPAD to PicTagSpot(PicPt(600f, 220f), 880f, 100f, 1, listOf(PicPt(692f, 90f))),
                PicPart.HOME to PicTagSpot(PicPt(482f, 412f), 140f, 640f, 1),
                PicPart.MUTE to PicTagSpot(PicPt(505f, 466f), 860f, 640f, 1),
            ))
    }

    /** A DualShock 4 (second model, jet black), photo redraw: the pods round the D-pad and the face buttons, the stick
     *  housings, the touchpad with the light bar along its top, Share, Options, the grille and PS; no Mute. */
    fun dualShock4(t: PicTheme): PadPicture {
        val rim = C.rim(t)
        val s = ArrayList<PicShape>()
        val bump = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.DS4_BUMPER_TOP), PicStop(1f, C.DS4_BUMPER_BOTTOM)))
        val body = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.DS4_TOP), PicStop(1f, C.DS4_BOTTOM)))
        val pod = PicPaint.Radial(0.5f, 0.4f, 0.6f, listOf(PicStop(0f, C.DS4_POD_IN), PicStop(1f, C.DS4_POD_OUT)))
        val key = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.DS4_KEY_HI), PicStop(1f, C.DS4_KEY_LO)))
        val housing = PicPaint.Radial(0.5f, 0.35f, 0.65f, listOf(PicStop(0f, C.DS4_HOUSING_HI), PicStop(1f, C.DS4_HOUSING_LO)))
        val capL = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.DS4_CAP_HI), PicStop(0.7f, C.DS4_CAP_MID), PicStop(1f, C.DS4_CAP_LO)))
        val cup = PicPaint.Radial(0.55f, 0.6f, 0.6f, listOf(PicStop(0f, C.STICK_CUP_HI), PicStop(1f, C.STICK_CUP_LO)))
        val capR = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.DS4_CAP_HI), PicStop(0.7f, C.DS4_CAP_MID), PicStop(1f, C.DS4_CAP_LO)))
        s += PicShape.PathS(DS4_L1, bump, rim, 4f, rim = true)
        s += PicShape.PathS(DS4_R1, bump, rim, 4f, rim = true)
        s += PicShape.PathS(DS4_BODY, body, rim, 5f, rim = true)
        s += PicShape.CircleS(211.3f, 233.5f, 111f, pod, C.DS4_POD_EDGE, 3f)
        s += PicShape.CircleS(788.7f, 233.5f, 111f, pod, C.DS4_POD_EDGE, 3f)
        s += PicShape.PathS(DS4_PAD, solid(C.DS4_PAD), C.DS4_PAD_EDGE, 3f)
        s += PicShape.LineS(362f, 128f, 638f, 128f, C.DS_LIGHTBAR, 7f)
        s += PicShape.RectS(298f, 132f, 26f, 44f, 13f, solid(C.DS4_SHARE), C.DS4_SHARE_EDGE, 2f)
        s += PicShape.RectS(676f, 132f, 26f, 44f, 13f, solid(C.DS4_SHARE), C.DS4_SHARE_EDGE, 2f)
        s += PicShape.CircleS(466f, 289f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(483f, 289f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(500f, 289f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(517f, 289f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(534f, 289f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(474.5f, 302f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(491.5f, 302f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(508.5f, 302f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(525.5f, 302f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(483f, 315f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(500f, 315f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(517f, 315f, 5f, solid(C.DS4_GRILLE))
        s += PicShape.PathS(DS4_UP, key, C.DS4_KEY_EDGE, 3f)
        s += PicShape.PathS("M211.3 132.5 L220.3 144.5 L202.3 144.5 Z", solid(C.DS4_ARROWS))
        s += PicShape.PathS(DS4_RIGHT, key, C.DS4_KEY_EDGE, 3f)
        s += PicShape.PathS("M312.3 233.5 L300.3 242.5 L300.3 224.5 Z", solid(C.DS4_ARROWS))
        s += PicShape.PathS(DS4_DOWN, key, C.DS4_KEY_EDGE, 3f)
        s += PicShape.PathS("M211.3 334.5 L202.3 322.5 L220.3 322.5 Z", solid(C.DS4_ARROWS))
        s += PicShape.PathS(DS4_LEFT, key, C.DS4_KEY_EDGE, 3f)
        s += PicShape.PathS("M110.3 233.5 L122.3 224.5 L122.3 242.5 Z", solid(C.DS4_ARROWS))
        s += PicShape.CircleS(788.7f, 163.5f, 32f, key, C.DS4_KEY_EDGE, 3f)
        s += PicShape.PathS("M788.7 146.5 L805.2 174.5 L772.2 174.5 Z", null, C.PS_TRIANGLE, 4f)
        s += PicShape.CircleS(718.7f, 233.5f, 32f, key, C.DS4_KEY_EDGE, 3f)
        s += PicShape.RectS(705.7f, 220.5f, 26f, 26f, 1.5f, null, C.PS_SQUARE, 4f)
        s += PicShape.CircleS(858.7f, 233.5f, 32f, key, C.DS4_KEY_EDGE, 3f)
        s += PicShape.CircleS(858.7f, 233.5f, 15f, null, C.PS_CIRCLE, 4f)
        s += PicShape.CircleS(788.7f, 303.5f, 32f, key, C.DS4_KEY_EDGE, 3f)
        s += PicShape.LineS(775.7f, 290.5f, 801.7f, 316.5f, C.PS_CROSS, 4f)
        s += PicShape.LineS(801.7f, 290.5f, 775.7f, 316.5f, C.PS_CROSS, 4f)
        s += PicShape.CircleS(362.5f, 362.4f, 80f, housing, C.DS4_POD_EDGE, 3f)
        s += PicShape.CircleS(362.5f, 362.4f, 64f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(362.5f, 362.4f, 57f, capL)
        s += PicShape.CircleS(362.5f, 362.4f, 48f, null, C.STICK_RIDGE, 3f)
        s += PicShape.CircleS(362.5f, 362.4f, 35f, cup)
        s += PicShape.CircleS(637.5f, 362.4f, 80f, housing, C.DS4_POD_EDGE, 3f)
        s += PicShape.CircleS(637.5f, 362.4f, 64f, solid(C.DS4_GRILLE))
        s += PicShape.CircleS(637.5f, 362.4f, 57f, capR)
        s += PicShape.CircleS(637.5f, 362.4f, 48f, null, C.STICK_RIDGE, 3f)
        s += PicShape.CircleS(637.5f, 362.4f, 35f, cup)
        s += PicShape.CircleS(500f, 363.3f, 23f, key, C.STICK_RIDGE, 2f)
        s += PicShape.TextS(500f, 363.3f, "PS", 16f, C.PRINT_WHITE)
        return PadPicture(PicFamily.DUALSHOCK4, PicBox(0f, 70f, 1000f, 650f), s, PicFamily.DUALSHOCK4.talk,
            // photo redraw: Home's spot moved up with the PS button (y 377), its tag lower (y 660) so the leader clears the
            // left stick's housing; the touchpad's leader bends over Options and ABOVE R1 (port review: via 700,76, R1's top is
            // y 98; via 660,125 it ran inside R1 from x 710 to 813)
            spots = mapOf(
                PicPart.TOUCHPAD to PicTagSpot(PicPt(600f, 220f), 880f, 100f, 1, listOf(PicPt(700f, 76f))),
                PicPart.HOME to PicTagSpot(PicPt(486f, 377f), 140f, 660f, 1),
            ))
    }

    /** A Switch Pro Controller (black), photo redraw: the smoke face shell on matte grips, L and R along the top edge,
     *  − + Capture and Home. */
    fun switchPro(t: PicTheme): PadPicture {
        val rim = C.rim(t)
        val s = ArrayList<PicShape>()
        val grip = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.PRO_GRIP_TOP), PicStop(1f, C.PRO_GRIP_BOTTOM)))
        val smoke = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.PRO_SMOKE_TOP), PicStop(1f, C.PRO_SMOKE_BOTTOM)))
        val sheen = PicPaint.Radial(0.5f, 0.05f, 0.8f, listOf(PicStop(0f, C.PRO_SHEEN), PicStop(1f, C.SHEEN_END)))
        val cap = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.STICK_HI), PicStop(0.7f, C.STICK_MID), PicStop(1f, C.STICK_LO)))
        val cup = PicPaint.Radial(0.55f, 0.6f, 0.6f, listOf(PicStop(0f, C.STICK_CUP_HI), PicStop(1f, C.STICK_CUP_LO)))
        s += PicShape.PathS(PRO_L, solid(C.PRO_BAND), rim, 4f, rim = true)
        s += PicShape.PathS(PRO_R, solid(C.PRO_BAND), rim, 4f, rim = true)
        s += PicShape.PathS(PRO_BODY, grip)
        s += PicShape.PathS(PRO_PLATE, smoke)
        s += PicShape.PathS(PRO_PLATE, sheen)
        s += PicShape.PathS(PRO_SEAMS, null, C.PRO_SEAM, 3f, round = true)
        s += PicShape.PathS(PRO_BODY, null, rim, 5f, rim = true)
        s += PicShape.CircleS(336f, 358f, 97f, solid(C.PRO_DISH), C.PRO_DISH_EDGE, 3f)
        s += PicShape.PathS(PRO_DPAD, solid(C.PRO_KEY), C.PRO_KEY_EDGE, 3f)
        s += PicShape.PathS(PRO_ARROWS, solid(C.PRO_ARROWS))
        s += PicShape.CircleS(216f, 212f, 86f, solid(C.PRO_WELL), C.STICK_RIDGE, 3f)
        s += PicShape.CircleS(216f, 212f, 74f, null, C.PRO_BEZEL, 3f)
        s += PicShape.CircleS(216f, 212f, 58f, cap)
        s += PicShape.CircleS(216f, 212f, 50f, null, C.STICK_RIDGE, 3f)
        s += PicShape.CircleS(216f, 212f, 33f, cup)
        s += PicShape.CircleS(620f, 360f, 86f, solid(C.PRO_WELL), C.STICK_RIDGE, 3f)
        s += PicShape.CircleS(620f, 360f, 74f, null, C.PRO_BEZEL, 3f)
        s += PicShape.CircleS(620f, 360f, 58f, cap)
        s += PicShape.CircleS(620f, 360f, 50f, null, C.STICK_RIDGE, 3f)
        s += PicShape.CircleS(620f, 360f, 33f, cup)
        s += PicShape.CircleS(753f, 141f, 35f, solid(C.PRO_KEY), C.PRO_KEY_EDGE, 3f)
        s += PicShape.TextS(753f, 141f, "X", 38f, C.PRO_PRINT, bold = false, weight = 500)
        s += PicShape.CircleS(679f, 215f, 35f, solid(C.PRO_KEY), C.PRO_KEY_EDGE, 3f)
        s += PicShape.TextS(679f, 215f, "Y", 38f, C.PRO_PRINT, bold = false, weight = 500)
        s += PicShape.CircleS(827f, 215f, 35f, solid(C.PRO_KEY), C.PRO_KEY_EDGE, 3f)
        s += PicShape.TextS(827f, 215f, "A", 38f, C.PRO_PRINT, bold = false, weight = 500)
        s += PicShape.CircleS(753f, 289f, 35f, solid(C.PRO_KEY), C.PRO_KEY_EDGE, 3f)
        s += PicShape.TextS(753f, 289f, "B", 38f, C.PRO_PRINT, bold = false, weight = 500)
        s += PicShape.CircleS(381f, 148f, 20f, solid(C.PRO_SMALL_RING), C.PRO_SMALL_RING_EDGE, 2f)
        s += PicShape.CircleS(381f, 148f, 15f, solid(C.PRO_KEY), C.PRO_KEY_EDGE, 3f)
        s += PicShape.LineS(373f, 148f, 389f, 148f, C.PRO_SYM, 4f)
        s += PicShape.CircleS(619f, 148f, 20f, solid(C.PRO_SMALL_RING), C.PRO_SMALL_RING_EDGE, 2f)
        s += PicShape.CircleS(619f, 148f, 15f, solid(C.PRO_KEY), C.PRO_KEY_EDGE, 3f)
        s += PicShape.LineS(611f, 148f, 627f, 148f, C.PRO_SYM, 4f)
        s += PicShape.LineS(619f, 140f, 619f, 156f, C.PRO_SYM, 4f)
        s += PicShape.RectS(411f, 202f, 38f, 38f, 8f, solid(C.PRO_KEY), C.PRO_KEY_EDGE, 3f)
        s += PicShape.CircleS(430f, 221f, 9f, null, C.PRO_CAPTURE_DIMPLE, 3f)
        s += PicShape.CircleS(570f, 220f, 28f, solid(C.PRO_HOME_RING), C.PRO_HOME_RING_EDGE, 3f)
        s += PicShape.CircleS(570f, 220f, 21f, solid(C.PRO_KEY), C.PRO_KEY_EDGE, 3f)
        s += PicShape.PathS("M561 228 L561 220 L570 212 L579 220 L579 228 Z", null, C.PRO_PRINT, 3.5f)
        return PadPicture(PicFamily.PRO, PicBox(0f, 40f, 1000f, 680f), s, PicFamily.PRO.talk,
            // step C review (visual 1): in the gap between the grips, as the Xbox's; photo redraw: the spots on Home (570, 220)
            // and Capture (430, 220), their leaders still clear of the D-pad's dish and the right stick's well
            spots = mapOf(
                PicPart.HOME to PicTagSpot(PicPt(570f, 220f), 516f, 580f, 0, listOf(PicPt(516f, 330f)), dx = 100f),
                PicPart.CAPTURE to PicTagSpot(PicPt(430f, 220f), 484f, 580f, 0, listOf(PicPt(484f, 330f)), dx = -100f),
            ))
    }

    /** A neon blue left and a neon red right Joy-Con side by side, photo redraw (the real neon pair; [half] 'L' / 'R': that
     *  one alone, with its SL / SR, its four player lights and its sync button on the rail). */
    fun joyCons(t: PicTheme, half: Char? = null): PadPicture {
        val rim = C.rim(t)
        val bB = PicPaint.Linear(0f, 0f, 1f, 1f, listOf(PicStop(0f, C.JC_BLUE_TOP), PicStop(1f, C.JC_BLUE_BOTTOM)))
        val stL = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.STICK_HI), PicStop(0.7f, C.STICK_MID), PicStop(1f, C.STICK_LO)))
        val cup = PicPaint.Radial(0.55f, 0.6f, 0.6f, listOf(PicStop(0f, C.STICK_CUP_HI), PicStop(1f, C.STICK_CUP_LO)))
        val bR2 = PicPaint.Linear(1f, 0f, 0f, 1f, listOf(PicStop(0f, C.JC_RED_TOP), PicStop(1f, C.JC_RED_BOTTOM)))
        val stR = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.STICK_HI), PicStop(0.7f, C.STICK_MID), PicStop(1f, C.STICK_LO)))
        val left = ArrayList<PicShape>()
        left += PicShape.PathS(JC_L_SHOULDER, solid(C.JC_SHOULDER))
        left += PicShape.PathS(JC_LEFT, bB, rim, 4f, rim = true)
        left += PicShape.RectS(332f, 109.5f, 14f, 513.3f, 5f, solid(C.JC_RAIL))
        // step C review (visual 4): a lone Joy-Con is held sideways, its SL and SR its shoulders: on its rail (the pair's
        // rails meet in the middle), with the player lights (the one nearest SL lit) and the sync button
        if (half == 'L') {
            left += PicShape.RectS(335f, 211f, 8f, 48.4f, 4f, solid(C.JC_BLUE_BOTTOM))
            left += PicShape.RectS(335f, 451.7f, 8f, 48.4f, 4f, solid(C.JC_BLUE_BOTTOM))
            left += PicShape.RectS(337.5f, 300.2f, 3f, 8f, 1.5f, solid(C.JC_LIGHT_ON))
            left += PicShape.RectS(337.5f, 323.8f, 3f, 8f, 1.5f, solid(C.JC_LIGHT_OFF))
            left += PicShape.RectS(337.5f, 347.4f, 3f, 8f, 1.5f, solid(C.JC_LIGHT_OFF))
            left += PicShape.RectS(337.5f, 371f, 3f, 8f, 1.5f, solid(C.JC_LIGHT_OFF))
            left += PicShape.CircleS(339f, 408f, 4f, solid(C.JC_SYNC))
        }
        left += PicShape.CircleS(246f, 236f, 52f, solid(C.STICK_RING))
        left += PicShape.CircleS(246f, 236f, 44f, stL)
        left += PicShape.CircleS(246f, 236f, 38f, null, C.STICK_RIDGE, 3f)
        left += PicShape.CircleS(246f, 236f, 27f, cup)
        left += PicShape.CircleS(242f, 350f, 23f, solid(C.JC_KEY), C.KEY_EDGE, 3f)
        left += PicShape.PathS("M242 342.5 L249.5 355 L234.5 355 Z", solid(C.JC_PRINT))
        left += PicShape.CircleS(195f, 397f, 23f, solid(C.JC_KEY), C.KEY_EDGE, 3f)
        left += PicShape.PathS("M187.5 397 L200 389.5 L200 404.5 Z", solid(C.JC_PRINT))
        left += PicShape.CircleS(289f, 397f, 23f, solid(C.JC_KEY), C.KEY_EDGE, 3f)
        left += PicShape.PathS("M296.5 397 L284 389.5 L284 404.5 Z", solid(C.JC_PRINT))
        left += PicShape.CircleS(242f, 444f, 23f, solid(C.JC_KEY), C.KEY_EDGE, 3f)
        left += PicShape.PathS("M242 451.5 L249.5 439 L234.5 439 Z", solid(C.JC_PRINT))
        left += PicShape.RectS(287f, 136.5f, 34f, 9f, 4.5f, solid(C.JC_KEY))
        left += PicShape.RectS(256.5f, 493.5f, 35f, 35f, 6f, solid(C.JC_KEY))
        left += PicShape.CircleS(274f, 511f, 10.5f, null, C.JC_CAPTURE_RING, 3f)
        val right = ArrayList<PicShape>()
        right += PicShape.PathS(JC_R_SHOULDER, solid(C.JC_SHOULDER))
        right += PicShape.PathS(JC_RIGHT, bR2, rim, 4f, rim = true)
        right += PicShape.RectS(654f, 109.5f, 14f, 513.3f, 5f, solid(C.JC_RAIL))
        if (half == 'R') {
            right += PicShape.RectS(657f, 211f, 8f, 48.4f, 4f, solid(C.JC_RED_BOTTOM))
            right += PicShape.RectS(657f, 451.7f, 8f, 48.4f, 4f, solid(C.JC_RED_BOTTOM))
            right += PicShape.RectS(659.5f, 300.2f, 3f, 8f, 1.5f, solid(C.JC_LIGHT_OFF))
            right += PicShape.RectS(659.5f, 323.8f, 3f, 8f, 1.5f, solid(C.JC_LIGHT_OFF))
            right += PicShape.RectS(659.5f, 347.4f, 3f, 8f, 1.5f, solid(C.JC_LIGHT_OFF))
            right += PicShape.RectS(659.5f, 371f, 3f, 8f, 1.5f, solid(C.JC_LIGHT_ON))
            right += PicShape.CircleS(661f, 408f, 4f, solid(C.JC_SYNC))
        }
        right += PicShape.CircleS(760f, 182f, 23f, solid(C.JC_KEY), C.KEY_EDGE, 3f)
        right += PicShape.TextS(760f, 182f, "X", 25f, C.PRINT_WHITE, bold = false, weight = 500)
        right += PicShape.CircleS(714f, 228f, 23f, solid(C.JC_KEY), C.KEY_EDGE, 3f)
        right += PicShape.TextS(714f, 228f, "Y", 25f, C.PRINT_WHITE, bold = false, weight = 500)
        right += PicShape.CircleS(806f, 228f, 23f, solid(C.JC_KEY), C.KEY_EDGE, 3f)
        right += PicShape.TextS(806f, 228f, "A", 25f, C.PRINT_WHITE, bold = false, weight = 500)
        right += PicShape.CircleS(760f, 274f, 23f, solid(C.JC_KEY), C.KEY_EDGE, 3f)
        right += PicShape.TextS(760f, 274f, "B", 25f, C.PRINT_WHITE, bold = false, weight = 500)
        right += PicShape.CircleS(763f, 397f, 52f, solid(C.STICK_RING))
        right += PicShape.CircleS(763f, 397f, 44f, stR)
        right += PicShape.CircleS(763f, 397f, 38f, null, C.STICK_RIDGE, 3f)
        right += PicShape.CircleS(763f, 397f, 27f, cup)
        right += PicShape.RectS(684f, 136.5f, 34f, 9f, 4.5f, solid(C.JC_KEY))
        right += PicShape.RectS(696.5f, 124f, 9f, 34f, 4.5f, solid(C.JC_KEY))
        right += PicShape.CircleS(726f, 508f, 19f, solid(C.JC_HOME_RING))
        right += PicShape.CircleS(726f, 508f, 15f, solid(C.JC_KEY))
        right += PicShape.PathS("M719 514.5 L719 507 L726 500.5 L733 507 L733 514.5 Z", null, C.JC_PRINT, 2.6f)
        val shapes = buildList {
            if (half != 'R') add(PicShape.GroupS(JC_SLIDE, 0f, left))
            if (half != 'L') add(PicShape.GroupS(-JC_SLIDE, 0f, right))
        }
        // step C review: the tags hang straight under their buttons, below the halves; photo redraw: Capture (274, 511) and
        // Home (726, 508) moved up to the photo's places
        val cap = PicTagSpot(PicPt(274f + JC_SLIDE, 511f), 274f + JC_SLIDE, 694f, 0)
        val home = PicTagSpot(PicPt(726f - JC_SLIDE, 508f), 726f - JC_SLIDE, 694f, 0)
        return when (half) {
            'L' -> PadPicture(PicFamily.JOYCON_L, PicBox(215f, 50f, 260f, 650f), shapes, PicFamily.JOYCON_L.talk, mapOf(PicPart.CAPTURE to cap))
            'R' -> PadPicture(PicFamily.JOYCON_R, PicBox(525f, 50f, 260f, 650f), shapes, PicFamily.JOYCON_R.talk, mapOf(PicPart.HOME to home))
            else -> PadPicture(PicFamily.JOYCONS, PicBox(180f, 50f, 640f, 650f), shapes, PicFamily.JOYCONS.talk,
                mapOf(PicPart.CAPTURE to cap, PicPart.HOME to home))
        }
    }

    /** A Joy-Con's rail at [x] (12 units wide, along its inner edge) with SL and SR on it (step C's; the photo redraw draws
     *  its own rail, kept for any new picture). */
    private fun rail(x: Float): List<PicShape> = listOf(
        PicShape.RectS(x, 100f, 12f, 550f, 5f, solid(C.JC_RAIL)),
        PicShape.RectS(x + 2f, 160f, 8f, 96f, 4f, solid(C.JC_RAIL_KEY)),                                 // SL (top, held sideways)
        PicShape.RectS(x + 2f, 494f, 8f, 96f, 4f, solid(C.JC_RAIL_KEY)))                                 // SR

    /** The Thor's named boxes (the tests read them): the lid and the base the SAME width, the big 16:9 top screen,
     *  the bottom screen 1240 : 1080 (photo redraw: lid 470 high with its thicker bottom bezel, base 525 with the hinge band). */
    private val THOR_NAMED = mapOf("lid" to PicBox(100f, 10f, 800f, 470f), "base" to PicBox(100f, 480f, 800f, 525f),
        "topScreen" to PicBox(115f, 23f, 770f, 433f), "bottomScreen" to PicBox(300f, 581f, 400f, 350f))

    /** The AYN Thor open, photo redraw, in its GREY edition: the light grey body, the coloured face buttons (blue X,
     *  green Y, red A, yellow B), the lit top screen and the dark bottom one; the hinge's knuckles, Select / Start, Home /
     *  Back, the speaker slits and the AYN strip. */
    fun thor(t: PicTheme): PadPicture {
        val rim = C.rim(t)
        val s = ArrayList<PicShape>()
        val body = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.THOR_TOP), PicStop(1f, C.THOR_BOTTOM)))
        val lit = PicPaint.Linear(0f, 0f, 1f, 1f, listOf(PicStop(0f, C.THOR_SCREEN_FROM), PicStop(1f, C.THOR_SCREEN_TO)))
        val glare = PicPaint.Linear(0f, 0f, 1f, 1f, listOf(PicStop(0f, C.THOR_GLARE), PicStop(0.45f, C.SHEEN_END)))
        val barrel = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.THOR_BARREL_HI), PicStop(0.55f, C.THOR_BARREL_MID), PicStop(1f, C.THOR_BARREL_LO)))
        val off = PicPaint.Linear(0f, 0f, 1f, 1f, listOf(PicStop(0f, C.THOR_OFF_FROM), PicStop(1f, C.THOR_OFF_TO)))
        val cap = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.THOR_CAP_HI), PicStop(0.7f, C.THOR_CAP_MID), PicStop(1f, C.THOR_CAP_LO)))
        val dish = PicPaint.Radial(0.6f, 0.7f, 0.75f, listOf(PicStop(0f, C.THOR_CUP_IN), PicStop(1f, C.THOR_CUP_OUT)))
        val strip = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.THOR_STRIP_TOP), PicStop(1f, C.THOR_STRIP_BOTTOM)))
        s += PicShape.PathS(THOR_LID, body, rim, 5f, round = true, rim = true)
        s += PicShape.PathS(THOR_TOP_GLASS, solid(C.THOR_GLASS))
        s += PicShape.PathS(THOR_TOP_SCREEN, lit)
        s += PicShape.PathS(THOR_TOP_SCREEN, glare)
        s += PicShape.PathS(THOR_BASE, body)
        s += PicShape.PathS("M214 483 L124 483 C112.4 483 103 492.4 103 504 L103 546 L214 546 Z", barrel)
        s += PicShape.PathS("M112 512 L210 512", null, C.THOR_SEAM, 2f, round = true)
        s += PicShape.PathS("M786 483 L876 483 C887.6 483 897 492.4 897 504 L897 546 L786 546 Z", barrel)
        s += PicShape.PathS("M790 512 L888 512", null, C.THOR_SEAM, 2f, round = true)
        s += PicShape.RectS(214f, 483f, 572f, 58f, 16f, barrel, C.THOR_SEAM, 2.5f)
        s += PicShape.PathS("M103 546 L214 546 M786 546 L897 546", null, C.THOR_SEAM, 2.5f, round = true)
        s += PicShape.PathS(THOR_BASE, null, rim, 5f, round = true, rim = true)
        s += PicShape.PathS("M222 512 L778 512", null, C.THOR_SEAM, 2f, round = true)
        s += PicShape.PathS(THOR_FACE, null, C.THOR_FACE_EDGE, 2f, round = true)
        s += PicShape.RectS(295f, 576f, 410f, 360f, 8f, solid(C.THOR_GLASS))
        s += PicShape.RectS(300f, 581f, 400f, 350f, 5f, off)
        s += PicShape.RectS(300f, 581f, 400f, 350f, 5f, glare)
        s += PicShape.CircleS(199f, 671f, 68f, solid(C.THOR_DISH), C.THOR_DISH_EDGE, 3f)
        s += PicShape.CircleS(199f, 671f, 55f, null, C.THOR_STICK_LIGHT, 4f)
        s += PicShape.CircleS(199f, 671f, 50f, cap)
        s += PicShape.CircleS(199f, 671f, 50f, null, C.THOR_CAP_EDGE, 3f)
        s += PicShape.CircleS(199f, 671f, 36f, dish)
        s += PicShape.CircleS(199f, 671f, 36f, null, C.THOR_CUP_EDGE, 3f)
        s += PicShape.CircleS(203f, 829f, 61f, solid(C.THOR_DISH), C.THOR_DISH_EDGE, 3f)
        s += PicShape.PathS(THOR_DPAD, solid(C.THOR_DPAD), C.THOR_KEY_EDGE, 3f, round = true)
        s += PicShape.PathS("M184.3 810.3 L221.7 847.7 M221.7 810.3 L184.3 847.7", null, C.DPAD_EDGE, 2.5f, round = true)
        s += PicShape.PathS("M203 783 L209 792.6 L197 792.6 Z", solid(C.THOR_MARK))
        s += PicShape.PathS("M203 875 L209 865.4 L197 865.4 Z", solid(C.THOR_MARK))
        s += PicShape.PathS("M157 829 L166.6 835 L166.6 823 Z", solid(C.THOR_MARK))
        s += PicShape.PathS("M249 829 L239.4 835 L239.4 823 Z", solid(C.THOR_MARK))
        s += PicShape.CircleS(801f, 671f, 71f, solid(C.THOR_DISH), C.THOR_DISH_EDGE, 3f)
        s += PicShape.CircleS(801f, 626f, 23f, solid(C.THOR_X), C.THOR_KEY_EDGE, 3f)
        s += PicShape.TextS(801f, 626.5f, "X", 25f, C.PRINT_WHITE)
        s += PicShape.CircleS(756f, 671f, 23f, solid(C.THOR_Y), C.THOR_KEY_EDGE, 3f)
        s += PicShape.TextS(756f, 671.5f, "Y", 25f, C.PRINT_WHITE)
        s += PicShape.CircleS(846f, 671f, 23f, solid(C.THOR_A), C.THOR_KEY_EDGE, 3f)
        s += PicShape.TextS(846f, 671.5f, "A", 25f, C.PRINT_WHITE)
        s += PicShape.CircleS(801f, 716f, 23f, solid(C.THOR_B), C.THOR_KEY_EDGE, 3f)
        s += PicShape.TextS(801f, 716.5f, "B", 25f, C.PRINT_WHITE)
        s += PicShape.CircleS(797f, 829f, 68f, solid(C.THOR_DISH), C.THOR_DISH_EDGE, 3f)
        s += PicShape.CircleS(797f, 829f, 55f, null, C.THOR_STICK_LIGHT, 4f)
        s += PicShape.CircleS(797f, 829f, 50f, cap)
        s += PicShape.CircleS(797f, 829f, 50f, null, C.THOR_CAP_EDGE, 3f)
        s += PicShape.CircleS(797f, 829f, 36f, dish)
        s += PicShape.CircleS(797f, 829f, 36f, null, C.THOR_CUP_EDGE, 3f)
        s += PicShape.CircleS(252f, 586f, 13f, solid(C.THOR_SMALL_KEY), C.THOR_KEY_EDGE, 2.5f)
        s += PicShape.RectS(247.8f, 581.8f, 8.4f, 8.4f, 1f, null, C.THOR_MARK, 2f)
        s += PicShape.CircleS(748f, 586f, 13f, solid(C.THOR_SMALL_KEY), C.THOR_KEY_EDGE, 2.5f)
        s += PicShape.PathS("M744.5 581 L753 586 L744.5 591 Z", null, C.THOR_MARK, 2f, round = true)
        s += PicShape.CircleS(253f, 950f, 13f, solid(C.THOR_SMALL_KEY), C.THOR_KEY_EDGE, 2.5f)
        s += PicShape.PathS("M248 955 L248 949.5 L253 944.5 L258 949.5 L258 955 Z", null, C.THOR_MARK, 2f, round = true)
        s += PicShape.CircleS(747f, 950f, 13f, solid(C.THOR_SMALL_KEY), C.THOR_KEY_EDGE, 2.5f)
        s += PicShape.PathS("M752.5 950 C752.5 956 741 956.9 741.5 951 C741.2 945 748.1 942.9 750 946.7", null, C.THOR_MARK, 2f, round = true)
        s += PicShape.PathS("M752.2 944.2 L750.9 947.8 L747.3 947", null, C.THOR_MARK, 2f, round = true)
        s += PicShape.RectS(152f, 946f, 60f, 8f, 4f, solid(C.THOR_SLIT))
        s += PicShape.RectS(788f, 946f, 60f, 8f, 4f, solid(C.THOR_SLIT))
        s += PicShape.CircleS(251f, 746f, 3.5f, solid(C.THOR_SLIT))
        s += PicShape.PathS("M357 1003 L357 967 Q357 958 366 958 L634 958 Q643 958 643 967 L643 1003 Z", strip)
        s += PicShape.PathS("M357 1003 L357 967 Q357 958 366 958 L634 958 Q643 958 643 967 L643 1003", null, C.THOR_SEAM, 2.5f, round = true)
        s += PicShape.RectS(472f, 973f, 56f, 20f, 6f, solid(C.THOR_SMALL_KEY), C.THOR_KEY_EDGE, 2.5f)
        s += PicShape.RectS(489f, 981.5f, 22f, 3f, 1.5f, solid(C.THOR_MARK))
        s += PicShape.CircleS(390f, 983f, 9f, solid(C.THOR_SMALL_KEY), C.THOR_KEY_EDGE, 2.5f)
        s += PicShape.CircleS(610f, 983f, 9f, solid(C.THOR_SMALL_KEY), C.THOR_KEY_EDGE, 2.5f)
        return PadPicture(PicFamily.THOR, PicBox(80f, 0f, 840f, 1025f), s, PicFamily.THOR.talk, named = THOR_NAMED)
    }

    /** The Thor at a mark's size (a row's 40 dp, Test it's 32 dp, What games see's 28 dp): [thor]'s outline and places, no
     *  small buttons, slits or AYN strip, bigger sticks and blank keys, a heavier outline; the grey edition too. */
    fun thorIcon(t: PicTheme): PadPicture {
        val rim = C.rim(t)
        val s = ArrayList<PicShape>()
        val body = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.THOR_TOP), PicStop(1f, C.THOR_BOTTOM)))
        val lit = PicPaint.Linear(0f, 0f, 1f, 1f, listOf(PicStop(0f, C.THOR_SCREEN_FROM), PicStop(1f, C.THOR_SCREEN_TO)))
        val glare = PicPaint.Linear(0f, 0f, 1f, 1f, listOf(PicStop(0f, C.THOR_GLARE), PicStop(0.45f, C.SHEEN_END)))
        val barrel = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.THOR_BARREL_HI), PicStop(0.55f, C.THOR_BARREL_MID), PicStop(1f, C.THOR_BARREL_LO)))
        val off = PicPaint.Linear(0f, 0f, 1f, 1f, listOf(PicStop(0f, C.THOR_OFF_FROM), PicStop(1f, C.THOR_OFF_TO)))
        val cap = PicPaint.Radial(0.4f, 0.35f, 0.7f, listOf(PicStop(0f, C.THOR_CAP_HI), PicStop(0.7f, C.THOR_CAP_MID), PicStop(1f, C.THOR_CAP_LO)))
        val dish = PicPaint.Radial(0.6f, 0.7f, 0.75f, listOf(PicStop(0f, C.THOR_CUP_IN), PicStop(1f, C.THOR_CUP_OUT)))
        val strip = PicPaint.Linear(0f, 0f, 0f, 1f, listOf(PicStop(0f, C.THOR_STRIP_TOP), PicStop(1f, C.THOR_STRIP_BOTTOM)))
        s += PicShape.PathS(THOR_LID, body, rim, 7f, round = true, rim = true)
        s += PicShape.PathS(THOR_TOP_GLASS, solid(C.THOR_GLASS))
        s += PicShape.PathS(THOR_TOP_SCREEN, lit)
        s += PicShape.PathS(THOR_TOP_SCREEN, glare)
        s += PicShape.PathS(THOR_BASE, body)
        s += PicShape.PathS("M214 483 L124 483 C112.4 483 103 492.4 103 504 L103 546 L214 546 Z", barrel)
        s += PicShape.PathS("M786 483 L876 483 C887.6 483 897 492.4 897 504 L897 546 L786 546 Z", barrel)
        s += PicShape.RectS(214f, 483f, 572f, 58f, 16f, barrel, C.THOR_SEAM, 2.5f)
        s += PicShape.PathS("M103 546 L214 546 M786 546 L897 546", null, C.THOR_SEAM, 2.5f, round = true)
        s += PicShape.PathS(THOR_BASE, null, rim, 7f, round = true, rim = true)
        s += PicShape.RectS(295f, 576f, 410f, 360f, 8f, solid(C.THOR_GLASS))
        s += PicShape.RectS(300f, 581f, 400f, 350f, 5f, off)
        s += PicShape.RectS(300f, 581f, 400f, 350f, 5f, glare)
        s += PicShape.CircleS(199f, 671f, 76f, solid(C.THOR_DISH), C.THOR_SEAM, 3f)
        s += PicShape.CircleS(199f, 671f, 65f, null, C.THOR_STICK_LIGHT, 4f)
        s += PicShape.CircleS(199f, 671f, 60f, cap)
        s += PicShape.CircleS(199f, 671f, 60f, null, C.THOR_CAP_EDGE, 3f)
        s += PicShape.CircleS(199f, 671f, 40f, dish)
        s += PicShape.CircleS(199f, 671f, 40f, null, C.THOR_CUP_EDGE, 3f)
        s += PicShape.CircleS(203f, 829f, 72f, solid(C.THOR_DISH), C.THOR_SEAM, 3f)
        s += PicShape.PathS(THOR_ICON_DPAD, solid(C.THOR_DPAD), C.THOR_KEY_EDGE, 3f, round = true)
        s += PicShape.CircleS(801f, 671f, 80f, solid(C.THOR_DISH), C.THOR_SEAM, 3f)
        s += PicShape.CircleS(801f, 621f, 27f, solid(C.THOR_X), C.THOR_KEY_EDGE, 3f)
        s += PicShape.CircleS(751f, 671f, 27f, solid(C.THOR_Y), C.THOR_KEY_EDGE, 3f)
        s += PicShape.CircleS(851f, 671f, 27f, solid(C.THOR_A), C.THOR_KEY_EDGE, 3f)
        s += PicShape.CircleS(801f, 721f, 27f, solid(C.THOR_B), C.THOR_KEY_EDGE, 3f)
        s += PicShape.CircleS(797f, 829f, 76f, solid(C.THOR_DISH), C.THOR_SEAM, 3f)
        s += PicShape.CircleS(797f, 829f, 65f, null, C.THOR_STICK_LIGHT, 4f)
        s += PicShape.CircleS(797f, 829f, 60f, cap)
        s += PicShape.CircleS(797f, 829f, 60f, null, C.THOR_CAP_EDGE, 3f)
        s += PicShape.CircleS(797f, 829f, 40f, dish)
        s += PicShape.CircleS(797f, 829f, 40f, null, C.THOR_CUP_EDGE, 3f)
        s += PicShape.PathS("M357 1003 L357 967 Q357 958 366 958 L634 958 Q643 958 643 967 L643 1003 Z", strip)
        s += PicShape.PathS("M357 1003 L357 967 Q357 958 366 958 L634 958 Q643 958 643 967 L643 1003", null, C.THOR_SEAM, 2.5f, round = true)
        return PadPicture(PicFamily.THOR, PicBox(80f, 0f, 840f, 1025f), s, PicFamily.THOR.talk, named = THOR_NAMED)
    }

    /** [family]'s picture on [t]. */
    fun of(family: PicFamily, t: PicTheme): PadPicture = when (family) {
        PicFamily.THOR -> thor(t)
        PicFamily.DUALSENSE -> dualSense(t)
        PicFamily.PLAYSTATION -> dualSense(t, PicFamily.PLAYSTATION)
        PicFamily.DUALSHOCK4 -> dualShock4(t)
        PicFamily.XBOX -> xbox(t)
        PicFamily.PRO -> switchPro(t)
        PicFamily.JOYCONS -> joyCons(t)
        PicFamily.JOYCON_L -> joyCons(t, 'L')
        PicFamily.JOYCON_R -> joyCons(t, 'R')
        PicFamily.GENERIC -> xbox(t, generic = true)
    }
    /** [family]'s picture at a mark's size: the Thor's [thorIcon], every controller its own drawing. */
    fun small(family: PicFamily, t: PicTheme): PadPicture = if (family == PicFamily.THOR) thorIcon(t) else of(family, t)

    // ── V5: the jobs written on the controller (GitHub #137) ──

    /** The part of [family]'s picture a button named [name] is (Vocab.spareName's names, a moved Home's): null = the picture
     *  has no such part (a stand-in like Home + Select, "button 12"). */
    fun partOf(name: String?, family: PicFamily): PicPart? {
        val p = when (name) {
            "PS", "Xbox button", "Home button", "Home" -> PicPart.HOME
            "touchpad click" -> PicPart.TOUCHPAD
            "Mute" -> PicPart.MUTE
            "Capture" -> PicPart.CAPTURE
            "Share" -> PicPart.SHARE
            else -> null
        } ?: return null
        return p.takeIf { it in jobParts(family) }
    }
    /** The parts [family]'s picture can carry a tag on. */
    fun jobParts(family: PicFamily): Set<PicPart> = when (family) {
        PicFamily.DUALSENSE, PicFamily.PLAYSTATION -> setOf(PicPart.HOME, PicPart.TOUCHPAD, PicPart.MUTE)
        PicFamily.DUALSHOCK4 -> setOf(PicPart.HOME, PicPart.TOUCHPAD)
        PicFamily.XBOX, PicFamily.GENERIC -> setOf(PicPart.HOME, PicPart.SHARE)
        PicFamily.PRO -> setOf(PicPart.HOME, PicPart.CAPTURE)
        PicFamily.JOYCONS -> setOf(PicPart.HOME, PicPart.CAPTURE)
        PicFamily.JOYCON_L -> setOf(PicPart.CAPTURE)
        PicFamily.JOYCON_R -> setOf(PicPart.HOME)
        PicFamily.THOR -> emptySet()
    }

    /**
     * The three jobs' tags on [family]'s picture: [home] the button that is its Home now (its own Home's name, or the one its
     * mapping moved Home to; null = none of its own: Select + Start), [back] / [ayn] its own Back / AYN button's name (null =
     * none, or a stand-in). A job whose button has no part on the picture gets no tag: the row's words say it.
     * Two jobs on one part (never by wfhid) keep the first.
     */
    fun jobTags(family: PicFamily, home: String?, back: String?, ayn: String?): List<PicTag> {
        val out = ArrayList<PicTag>()
        for ((job, name) in listOf("Home" to home, "Back" to back, "AYN" to ayn)) {
            val p = partOf(name, family) ?: continue
            if (out.none { it.part == p }) out += PicTag(job, p)
        }
        return out
    }

    /** A tag's word height in units (step C review, visual 1: realpads' 36 drew 5.6 to 6.6 dp in the 120 dp row; 54 in the
     *  180 dp row is 12 dp and more on every family, with the Xbox and Pro tags in the gap). */
    const val TAG_TEXT = 54f
    const val TAG_H = 96f
    /** A tag's pill for [text] (realpads' _tags at 1.5 times: 37.5 units a letter + 66, [TAG_H] high). */
    fun tagBox(spot: PicTagSpot, text: String): PicBox {
        val w = 37.5f * text.length + 66f
        return when {
            spot.align > 0 -> PicBox(spot.x, spot.y - TAG_H / 2, w, TAG_H)
            spot.align < 0 -> PicBox(spot.x - w, spot.y - TAG_H / 2, w, TAG_H)
            else -> PicBox(spot.x - w / 2 + spot.dx, spot.y, w, TAG_H)
        }
    }
    /** A tag's leader: from its part through its bends to its pill. */
    fun leader(spot: PicTagSpot): List<PicPt> = listOf(spot.from) + spot.via + PicPt(spot.x, spot.y)

    /** [pic] with [tags] drawn on it (leader, dot, pill, word) and its box grown to hold them (40 units round them). */
    fun withTags(pic: PadPicture, tags: List<PicTag>, t: PicTheme): PadPicture {
        if (tags.isEmpty()) return pic
        val line = C.markLine(t)
        val s = ArrayList(pic.shapes)
        var box = pic.box
        for (tag in tags) {
            val spot = pic.spots[tag.part] ?: continue
            val b = tagBox(spot, tag.text)
            s += PicShape.PathS(leader(spot).mapIndexed { i, p -> (if (i == 0) "M" else "L") + "${fmt(p.x)} ${fmt(p.y)}" }.joinToString(" "),
                null, line, 7f)
            s += PicShape.CircleS(spot.from.x, spot.from.y, 9f, solid(line))
            s += PicShape.RectS(b.x, b.y, b.w, b.h, 33f, solid(C.MARK), if (t.dark) null else line, if (t.dark) 0f else 4f)
            s += PicShape.TextS(b.x + b.w / 2, b.y + b.h / 2, tag.text, TAG_TEXT, C.MARK_INK)
            box = box.union(b.grow(40f))
        }
        val talk = pic.talk + ": " + tags.joinToString(", ") { "${it.text} on its ${partWords(it.part)}" }
        return PadPicture(pic.family, box, s, talk, pic.spots, pic.named)
    }
    /** [pic] with its body's edge dashed (a controller away: study B2's state mark). */
    fun dashed(pic: PadPicture): PadPicture {
        fun map(l: List<PicShape>): List<PicShape> = l.map { when {
            it is PicShape.PathS && it.rim -> it.copy(dash = true)
            it is PicShape.RectS && it.rim -> it.copy(dash = true)
            it is PicShape.GroupS -> it.copy(shapes = map(it.shapes))
            else -> it
        } }
        return PadPicture(pic.family, pic.box, map(pic.shapes), pic.talk, pic.spots, pic.named)
    }

    /** How TalkBack names a part. */
    fun partWords(p: PicPart): String = when (p) {
        PicPart.HOME -> "home button"; PicPart.TOUCHPAD -> "touchpad"; PicPart.MUTE -> "mute button"
        PicPart.SHARE -> "share button"; PicPart.CAPTURE -> "capture button"
    }
}
