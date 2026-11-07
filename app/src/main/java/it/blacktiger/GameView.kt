package it.blacktiger

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.random.Random

class GameView(ctx: Context) : SurfaceView(ctx), SurfaceHolder.Callback, Runnable {

    companion object {
        const val LW = 256f          // risoluzione logica arcade
        const val LH = 224f
        const val GROUND = 176f
        const val LEVEL_W = 1600f
        const val PER_PAGE = 84      // 12 x 7 nel visualizzatore
        const val ATK_LEN = 22
        const val CATK_LEN = 16
    }

    private fun bmp(path: String): Bitmap = appCtx.assets.open(path).use { BitmapFactory.decodeStream(it) }
    private val appCtx: Context = ctx

    private val sprites = Atlas(ctx, "sprites.png")
    private val tiles = Atlas(ctx, "tiles.png")
    private val plain = Atlas.tint(1f, 1f, 1f)
    private val groundPaint = Atlas.tint(0.75f, 0.6f, 0.45f)
    private val pix = Paint().apply { isFilterBitmap = false; isAntiAlias = false }

    private val heroIdle = bmp("hero/idle.png")
    private val heroWalk = Array(4) { bmp("hero/walk$it.png") }
    private val heroJump = Array(3) { bmp("hero/jump$it.png") }
    private val heroCrouch = bmp("hero/crouch.png")
    private val heroCatk = Array(2) { bmp("hero/catk$it.png") }
    private val heroAtk = Array(2) { bmp("hero/atk$it.png") }
    private val heroHurt = bmp("hero/hurt.png")
    private val orc = Array(4) { bmp("enemy/orc$it.png") }
    private val chainLink = bmp("hero/chain_link.png")
    private val chainBall = bmp("hero/chain_ball.png")
    private val chainWind = bmp("hero/chain_wind.png")

    private val text = Paint().apply { color = Color.WHITE; textSize = 10f; isAntiAlias = true }
    private val small = Paint().apply { color = Color.YELLOW; textSize = 5f; isAntiAlias = true }
    private val btnFill = Paint().apply { color = Color.argb(90, 255, 255, 255) }
    private val hitPaint = Paint().apply { color = Color.argb(70, 255, 255, 255) }
    private val btnText = Paint().apply {
        color = Color.WHITE; textSize = 40f; isAntiAlias = true; textAlign = Paint.Align.CENTER
    }

    private var thread: Thread? = null
    @Volatile private var running = false

    // ---- input ----
    private val btns = LinkedHashMap<String, RectF>()
    @Volatile private var downSet: Set<String> = emptySet()
    private var prev: Set<String> = emptySet()

    // ---- stato ----
    private var mode = 0   // 0 gioco, 1 sprite, 2 tile
    private var page = 0
    private var hx = 40f; private var hy = GROUND - 32f   // hx = lato sinistro dell'hitbox (16 px)
    private var vy = 0f
    private var onGround = true
    private var face = true
    private var atkT = 0
    private var atkCrouch = false
    private var inv = 0
    private var hp = 3
    private var score = 0
    private var tick = 0
    private var crouching = false
    private val plats = listOf(
        floatArrayOf(300f, 136f, 64f), floatArrayOf(520f, 112f, 80f),
        floatArrayOf(760f, 140f, 64f), floatArrayOf(980f, 120f, 96f),
        floatArrayOf(1220f, 136f, 80f)
    )
    private val ex = FloatArray(6)
    private val ehp = IntArray(6)

    init {
        holder.addCallback(this)
        resetGame()
    }

    private fun resetGame() {
        hx = 40f; hy = GROUND - 32f; vy = 0f; hp = 3; score = 0; inv = 0; atkT = 0
        for (i in ex.indices) { ex[i] = 260f + i * 230f; ehp[i] = 2 }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val s = h * 0.22f; val m = h * 0.04f
        btns["L"] = RectF(m, h - m - s, m + s, h - m)
        btns["R"] = RectF(m * 2 + s, h - m - s, m * 2 + s * 2, h - m)
        btns["D"] = RectF(m * 1.5f + s * 0.5f, h - m * 2f - s * 1.9f, m * 1.5f + s * 1.5f, h - m * 2f - s)
        btns["A"] = RectF(w - m - s, h - m - s, w - m, h - m)
        btns["B"] = RectF(w - m * 2 - s * 2, h - m - s, w - m * 2 - s, h - m)
        btns["V"] = RectF(m, m, m + s * 0.6f, m + s * 0.6f)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val s = HashSet<String>()
        val a = e.actionMasked
        if (a != MotionEvent.ACTION_UP && a != MotionEvent.ACTION_CANCEL) {
            for (i in 0 until e.pointerCount) {
                if (a == MotionEvent.ACTION_POINTER_UP && i == e.actionIndex) continue
                for ((k, r) in btns) if (r.contains(e.getX(i), e.getY(i))) s.add(k)
            }
        }
        downSet = s
        return true
    }

    // ---- ciclo ----
    override fun surfaceCreated(h: SurfaceHolder) {
        running = true
        thread = Thread(this).also { it.start() }
    }
    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
    override fun surfaceDestroyed(h: SurfaceHolder) {
        running = false
        thread?.join()
    }

    override fun run() {
        val step = 1_000_000_000L / 60
        var last = System.nanoTime(); var acc = 0L
        while (running) {
            val now = System.nanoTime(); acc += now - last; last = now
            while (acc >= step) { update(); acc -= step }
            val c = holder.lockCanvas() ?: continue
            try { drawFrame(c) } finally { holder.unlockCanvasAndPost(c) }
            try { Thread.sleep(2) } catch (_: InterruptedException) {}
        }
    }

    private fun overlap(ax: Float, ay: Float, aw: Float, ah: Float,
                        bx: Float, by: Float, bw: Float, bh: Float) =
        ax < bx + bw && ax + aw > bx && ay < by + bh && ay + ah > by

    private fun heroBoxTop() = if (crouching) hy + 12f else hy
    private fun heroBoxH() = if (crouching) 20f else 32f

    /** Rettangolo del colpo attivo (la palla con la catena), oppure null. */
    private fun hitBox(): RectF? {
        if (atkT <= 0) return null
        val len = if (atkCrouch) CATK_LEN else ATK_LEN
        val wind = if (atkCrouch) 6 else 5
        val t = len - atkT - wind
        if (t < 0) return null
        val n = minOf(t, 3)
        val qx = hx - 8f
        val oy = hy + if (atkCrouch) 14f else 6f
        val reach = 48f + 16f * n
        return if (face) RectF(hx + 16f, oy, qx + reach, oy + 16f)
        else RectF(qx + 32f - reach, oy, hx, oy + 16f)
    }

    /** Disegna carica, catena e palla seguendo i tempi dell'originale. */
    private fun drawWeapon(c: Canvas) {
        if (atkT <= 0) return
        val len = if (atkCrouch) CATK_LEN else ATK_LEN
        val wind = if (atkCrouch) 6 else 5
        val el = len - atkT
        val qx = hx - 8f
        val oy = hy + if (atkCrouch) 14f else 6f
        fun px(ox: Float) = if (face) qx + ox else qx + 16f - ox
        if (el < wind) {
            val wx = if (atkCrouch) -15f else -12f
            val wy = if (atkCrouch) 0f else -8f
            drawBmp(c, chainWind, px(wx), hy + wy, !face)
        } else {
            val n = minOf(el - wind, 3)
            for (i in 0 until n) drawBmp(c, chainLink, px(32f + 16f * i), oy, !face)
            drawBmp(c, chainBall, px(32f + 16f * n), oy, !face)
        }
    }

    private fun update() {
        val d = downSet
        fun edge(k: String) = k in d && k !in prev
        val jumpP = edge("A"); val atkP = edge("B")
        val lP = edge("L"); val rP = edge("R"); val vP = edge("V")
        prev = d
        tick++

        if (vP) { mode = (mode + 1) % 3; page = 0 }
        if (mode != 0) {
            val pages = (2048 + PER_PAGE - 1) / PER_PAGE
            if (rP) page = (page + 1) % pages
            if (lP) page = (page - 1 + pages) % pages
            return
        }
        if (hp <= 0) { if (jumpP) resetGame(); return }

        crouching = "D" in d && onGround
        var ax = 0f
        if (!crouching) {
            if ("L" in d) ax -= 1f
            if ("R" in d) ax += 1f
        }
        if (atkT > 0) ax *= 0.3f
        if (ax != 0f) face = ax > 0f
        hx = (hx + ax * 1.5f).coerceIn(8f, LEVEL_W - 24f)

        if (jumpP && onGround && !crouching) { vy = -5.2f; onGround = false }
        vy += 0.28f
        val prevBottom = hy + 32f
        hy += vy
        val bottom = hy + 32f
        onGround = false
        if (vy >= 0f) {
            if (bottom >= GROUND) { hy = GROUND - 32f; vy = 0f; onGround = true }
            else for (p in plats) {
                if (prevBottom <= p[1] && bottom >= p[1] && hx + 16 > p[0] && hx < p[0] + p[2]) {
                    hy = p[1] - 32f; vy = 0f; onGround = true
                }
            }
        }

        if (atkP && atkT == 0) {
            atkCrouch = crouching
            atkT = if (crouching) CATK_LEN else ATK_LEN
        }
        if (atkT > 0) atkT--
        if (inv > 0) inv--

        val hb = hitBox()
        for (i in ex.indices) {
            ex[i] += if (hx > ex[i]) 0.4f else -0.4f
            val er = RectF(ex[i], GROUND - 28f, ex[i] + 18f, GROUND)
            if (hb != null && ehp[i] > 0 && RectF.intersects(hb, er)) {
                ehp[i]--
                ex[i] += if (hx > ex[i]) -10f else 10f
                if (ehp[i] <= 0) {
                    score += 200
                    ex[i] = (hx + 220f + Random.nextInt(200)).coerceAtMost(LEVEL_W - 24f)
                    ehp[i] = 2
                    continue
                }
            }
            if (inv == 0 && overlap(hx, heroBoxTop(), 16f, heroBoxH(), ex[i], GROUND - 28f, 18f, 28f)) {
                hp--; inv = 80
                hx = (hx + if (ex[i] > hx) -14f else 14f).coerceIn(8f, LEVEL_W - 24f)
            }
        }
    }

    // ---- disegno ----
    private fun drawBmp(c: Canvas, b: Bitmap, x: Float, y: Float, flip: Boolean) {
        if (flip) {
            c.save()
            c.scale(-1f, 1f, x + b.width / 2f, y + b.height / 2f)
            c.drawBitmap(b, x, y, pix)
            c.restore()
        } else {
            c.drawBitmap(b, x, y, pix)
        }
    }

    private fun drawFrame(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(Color.rgb(8, 8, 32))
        val s = minOf(w / LW, h / LH)
        c.save()
        c.translate((w - LW * s) / 2f, (h - LH * s) / 2f)
        c.scale(s, s)
        c.clipRect(0f, 0f, LW, LH)

        if (mode == 0) drawGame(c) else drawViewer(c)
        c.restore()

        for ((k, r) in btns) {
            if (mode != 0 && (k == "A" || k == "B" || k == "D")) continue
            c.drawRoundRect(r, 24f, 24f, btnFill)
            val label = when (k) { "L" -> "<"; "R" -> ">"; "D" -> "v"; else -> k }
            c.drawText(label, r.centerX(), r.centerY() + 14f, btnText)
        }
    }

    private fun heroImage(): Bitmap = when {
        inv > 65 -> heroHurt
        atkT > 0 && atkCrouch -> if (CATK_LEN - atkT < 6) heroCatk[0] else heroCatk[1]
        atkT > 0 -> if (ATK_LEN - atkT < 5) heroAtk[0] else heroAtk[1]
        !onGround -> heroJump[(tick / 7) % 3]
        crouching -> heroCrouch
        "L" in downSet || "R" in downSet -> heroWalk[(tick / 6) % 4]
        else -> heroIdle
    }

    private fun drawGame(c: Canvas) {
        val cam = (hx - 100f).coerceIn(0f, LEVEL_W - LW)
        c.save(); c.translate(-cam, 0f)

        var x = (cam / 16).toInt() * 16f
        while (x < cam + LW + 16) {
            for (row in 0..2) tiles.draw(c, Frames.GROUND_TILE, x, GROUND + row * 16f, false, groundPaint)
            x += 16f
        }
        for (p in plats) {
            var px = p[0]
            while (px < p[0] + p[2]) { tiles.draw(c, Frames.GROUND_TILE, px, p[1], false, groundPaint); px += 16f }
        }
        for (i in ex.indices) {
            // le immagini dell'orco guardano a sinistra
            drawBmp(c, orc[(tick / 10 + i) % 4], ex[i] - 7f, GROUND - 32f, ex[i] < hx)
        }

        if (inv == 0 || (tick / 4) % 2 == 0) {
            // le immagini dell'eroe guardano a destra
            drawBmp(c, heroImage(), hx - 8f, hy, !face)
            drawWeapon(c)
        }
        val hb = hitBox()
        if (hb != null) c.drawRect(hb, hitPaint)
        c.restore()

        c.drawText("SCORE $score   VITE $hp", 70f, 14f, text)
        if (hp <= 0) c.drawText("GAME OVER - premi A", 70f, 100f, text)
    }

    private fun drawViewer(c: Canvas) {
        val atlas = if (mode == 1) sprites else tiles
        val start = page * PER_PAGE
        for (i in 0 until PER_PAGE) {
            val idx = start + i
            if (idx >= 2048) break
            val cx = (i % 12) * 20f + 8f
            val cy = (i / 12) * 28f + 4f
            atlas.draw(c, idx, cx, cy, false, plain)
            c.drawText(idx.toString(), cx, cy + 22f, small)
        }
        val name = if (mode == 1) "SPRITE" else "TILE"
        c.drawText("$name  pag ${page + 1}   (< > cambia pagina, V cambia modo)", 8f, 214f, text)
    }
}
