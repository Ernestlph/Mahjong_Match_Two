package com.ernestlph.mahjong

import android.app.Activity
import android.graphics.Typeface
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import com.ernestlph.mahjong.core.Game

/**
 * Opens straight onto the saved board. All chrome (header, boosters, overlays) lives in this
 * one view hierarchy so ColorOS never re-shows the system bars for a dialog window.
 */
class MainActivity : Activity(), GameView.Host {
    private lateinit var store: Store
    private lateinit var layouts: LayoutRepo
    override lateinit var sfx: Sfx
    override lateinit var haptics: Haptics
    private lateinit var view: GameView
    private lateinit var game: Game
    private lateinit var levelBadge: TextView
    private var shownLevel = -1
    private lateinit var shuffleBtn: MedallionButton
    private lateinit var undoBtn: MedallionButton
    private lateinit var rescueOverlay: Overlay
    private lateinit var winOverlay: Overlay
    private lateinit var settingsOverlay: Overlay
    private lateinit var soundBtn: PillButton
    private lateinit var vibBtn: PillButton
    private lateinit var stars: StarsView
    private lateinit var restartBtn: PillButton
    private var restartUntil = 0L
    private val resetRestart = Runnable {
        restartUntil = 0
        restartBtn.label = "重新開始 Restart"
    }
    private var backUntil = 0L
    private val atlases = HashMap<Int, Atlas?>()
    private val loader = java.util.concurrent.Executors.newFixedThreadPool(3)
    private fun dp(v: Float) = v * resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        window.setDecorFitsSystemWindows(false)

        store = Store(this)
        layouts = LayoutRepo(assets)
        sfx = Sfx().also { it.enabled = store.sound }
        haptics = Haptics(this).also { it.enabled = store.vibration; it.refreshSystemSetting() }

        val root = FrameLayout(this).apply { isMotionEventSplittingEnabled = false }
        view = GameView(this, this)
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        preload(Atlas.TRAY_SIZE)
        loader.execute {
            val felt = Atlas.bitmap(assets, "felt.jpg")
            val halo = Atlas.bitmap(assets, "halo.png")
            runOnUiThread { if (!isDestroyed) view.setTable(felt, halo) }
        }
        val snapshot = store.snapshot
        val restored = snapshot?.let { s -> Game.restore(s) { layouts.get(it) } }
        game = restored ?: newGame(Game.savedLevel(snapshot))
        val wm = windowManager.currentWindowMetrics
        val b = wm.bounds
        val cut = wm.windowInsets.displayCutout?.safeInsetTop ?: 0
        preload(GameView.pickBoardSize(game.geo, b.width(), b.height(), maxOf(cut, dp(12f).toInt()), resources.displayMetrics.density).first)

        buildHeader(root)
        buildBoosters(root)
        buildOverlays(root)
        setContentView(root)
        // ColorOS starts a codec for each WAV. Let the first traversal finish first.
        view.post { if (!isDestroyed) sfx.load(this) }

        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> view.rootWindowInsets?.let { updateExclusions(it) } }
        root.setOnApplyWindowInsetsListener { _, insets ->
            val cut = insets.displayCutout?.safeInsetTop ?: 0
            val bars = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
            val top = maxOf(cut, if (cut == 0) bars else 0, dp(12f).toInt())
            view.setSafeTop(top)
            updateExclusions(insets)
            (levelBadge.parent as View).let { header ->
                val lp = header.layoutParams as FrameLayout.LayoutParams
                if (lp.topMargin != top) { lp.topMargin = top; header.layoutParams = lp }
            }
            insets
        }

        view.bind(game, fresh = restored == null)
        refreshChrome()
        if (game.isWon) onWin()

        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::handleBack)
    }

    // ColorOS 13 also routes KEYCODE_BACK through the legacy Activity callback.
    @Deprecated("Used by legacy Back dispatch")
    override fun onBackPressed() = handleBack()

    private fun handleBack() {
        val now = SystemClock.uptimeMillis()
        when {
            settingsOverlay.isShowing -> closeSettings()
            now < backUntil -> moveTaskToBack(true)
            else -> {
                backUntil = now + 2000
                haptics.flip()
                view.showExit(true)
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            resetBack()
            view.finishDeal()
        }
        return super.dispatchTouchEvent(event)
    }

    private fun resetBack() {
        if (backUntil == 0L) return
        backUntil = 0
        view.showExit(false)
    }

    override fun onBoardTap(time: Long) {
        shuffleBtn.acceptAfter = time + 350
        undoBtn.acceptAfter = time + 350
    }

    private fun updateExclusions(insets: WindowInsets) {
        val edges = insets.getInsets(WindowInsets.Type.systemGestures())
        val bottom = view.height - maxOf(dp(108f).toInt(), edges.bottom)
        val top = bottom - dp(180f).toInt()
        view.systemGestureExclusionRects = if (anyOverlay() || top < 0) emptyList() else listOf(
            Rect(0, top, edges.left, bottom),
            Rect(view.width - edges.right, top, view.width, bottom)
        )
    }

    // ------------------------------------------------------------------ chrome

    private fun buildHeader(root: FrameLayout) {
        val header = FrameLayout(this)
        levelBadge = TextView(this).apply {
            setTextColor(Pal.CREAM_GOLD)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            background = BadgeDrawable(resources.displayMetrics.density)
            gravity = Gravity.CENTER
            setPadding(dp(14f).toInt(), 0, dp(14f).toInt(), 0)
        }
        header.addView(levelBadge, FrameLayout.LayoutParams(-2, dp(32f).toInt(), Gravity.START or Gravity.CENTER_VERTICAL).apply {
            leftMargin = dp(14f).toInt()
        })
        val gear = MedallionButton(this, Icon.GEAR, null, 34f).apply { setOnClickListener { openSettings() } }
        header.addView(gear, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            rightMargin = dp(10f).toInt()
        })
        // Static chrome is cached in a GPU layer: while tiles animate, HWUI composites it as one
        // textured quad instead of re-rasterising gradients, paths and shadowed text every frame.
        header.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        root.addView(header, FrameLayout.LayoutParams(-1, dp(44f).toInt(), Gravity.TOP))
    }

    private fun buildBoosters(root: FrameLayout) {
        val bar = LinearLayout(this).apply {
            isMotionEventSplittingEnabled = false
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        shuffleBtn = MedallionButton(this, Icon.SHUFFLE, "洗牌 Shuffle", 60f).apply { setOnClickListener { onShuffle() } }
        val hint = MedallionButton(this, Icon.HINT, "提示 Hint", 60f).apply { setOnClickListener { onHint() } }
        undoBtn = MedallionButton(this, Icon.UNDO, "撤銷 Undo", 60f).apply { setOnClickListener { onUndo() } }
        for (b in listOf(shuffleBtn, hint, undoBtn)) {
            bar.addView(b, LinearLayout.LayoutParams(-2, -2))
        }
        bar.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        root.addView(bar, FrameLayout.LayoutParams(-1, dp(104f).toInt(), Gravity.BOTTOM).apply { bottomMargin = 0 })
    }

    private fun buildOverlays(root: FrameLayout) {
        rescueOverlay = Overlay(this, ::refreshChrome).apply {
            title("托盤滿了\nTray is full", 22f)
            add(PillButton(context, Icon.PLAY, "繼續 Continue", true, 76f).apply { setOnClickListener { onContinue() } }, 4f)
            add(PillButton(context, Icon.RESTART, "重新開始 Restart", false, 54f).apply { setOnClickListener { restartLevel() } }, 18f)
        }
        winOverlay = Overlay(this, ::refreshChrome).apply {
            // Measure the card before the last pair lands.
            visibility = View.INVISIBLE
            stars = StarsView(context)
            add(stars, 0f)
            title("太好了！ Well done!", 24f)
            add(PillButton(context, Icon.NEXT, "下一關 Next", true, 76f).apply { setOnClickListener { onNext() } }, 4f)
        }
        settingsOverlay = Overlay(this, ::refreshChrome).apply {
            title("設定 Settings", 22f)
            soundBtn = PillButton(context, Icon.SOUND_ON, "聲音 Sound", false, 58f).apply { setOnClickListener { toggleSound() } }
            vibBtn = PillButton(context, Icon.VIBRATE_ON, "震動 Vibration", false, 58f).apply { setOnClickListener { toggleVibration() } }
            add(soundBtn, 0f)
            add(vibBtn, 14f)
            restartBtn = PillButton(context, Icon.RESTART, "重新開始 Restart", false, 58f).apply {
                setOnClickListener {
                    val now = SystemClock.uptimeMillis()
                    if (now < restartUntil) {
                        closeSettings()
                        restartLevel()
                    } else {
                        restartUntil = now + 3000
                        label = "再按一次重新開始\nTap again to restart"
                        removeCallbacks(resetRestart)
                        postDelayed(resetRestart, 3000)
                    }
                }
            }
            add(restartBtn, 14f)
            add(PillButton(context, Icon.PLAY, "返回 Back", true, 66f).apply { setOnClickListener { closeSettings() } }, 22f)
            setOnClickListener { closeSettings() }
        }
        for (o in listOf(rescueOverlay, winOverlay, settingsOverlay)) root.addView(o, FrameLayout.LayoutParams(-1, -1))
    }

    private fun refreshChrome() {
        // Only touch views whose state changed, so a tap doesn't re-record the chrome.
        if (shownLevel != game.level) {
            shownLevel = game.level
            levelBadge.text = "第 ${game.level} 關 · Lv ${game.level}"
        }
        val undoAlpha = if (game.canUndo()) 1f else 0.55f
        if (undoBtn.alpha != undoAlpha) undoBtn.alpha = undoAlpha
        val soundIcon = if (sfx.enabled) Icon.SOUND_ON else Icon.SOUND_OFF
        if (soundBtn.icon != soundIcon) { soundBtn.icon = soundIcon; soundBtn.dimmed = !sfx.enabled }
        val vibIcon = if (haptics.enabled) Icon.VIBRATE_ON else Icon.VIBRATE_OFF
        if (vibBtn.icon != vibIcon) { vibBtn.icon = vibIcon; vibBtn.dimmed = !haptics.enabled }
        val active = !anyOverlay()
        if (active != view.inputEnabled) {
            view.inputEnabled = active
            view.rootWindowInsets?.let { updateExclusions(it) }
        }
    }

    // ------------------------------------------------------------------ actions

    private fun newGame(level: Int): Game {
        val prog = layouts.progression
        val layout = layouts.get(prog.layoutIdFor(level)) ?: layouts.get(prog.layoutIdFor(1))!!
        return Game.newGame(layout, level, prog.seedFor(level, store.generation))
    }

    private fun start(g: Game) {
        game = g
        shuffleBtn.glowing = false
        view.bind(g)
        save()
        refreshChrome()
    }

    private fun onShuffle() {
        if (anyOverlay() || !view.ready || SystemClock.uptimeMillis() < shuffleBtn.acceptAfter) return
        shuffleBtn.glowing = false
        view.settleAll()
        view.prepareShuffle()
        view.handleBooster(game.shuffle())
    }

    private fun onHint() {
        if (anyOverlay() || !view.ready) return
        view.handleBooster(listOf(game.hint()))
    }

    private fun onUndo() {
        val now = SystemClock.uptimeMillis()
        if (anyOverlay() || !view.ready || now < undoBtn.acceptAfter) return
        undoBtn.feedback(game.canUndo())
        if (!game.canUndo()) {
            sfx.blocked()
            haptics.blocked()
            return
        }
        undoBtn.acceptAfter = now + 350
        haptics.undo()
        view.settleAll()
        view.handleBooster(game.undo())
    }

    private fun onContinue() {
        rescueOverlay.hide()
        view.settleAll()
        view.prepareShuffle()
        view.handleBooster(game.rescueContinue())
    }

    private fun restartLevel() {
        rescueOverlay.hide()
        store.generation = store.generation + 1
        start(newGame(game.level))
    }

    private fun onNext() {
        winOverlay.hide()
        start(newGame(game.level + 1))
    }

    private fun openSettings() {
        if (rescueOverlay.isShowing || winOverlay.isShowing) return
        settingsOverlay.show(); refreshChrome()
    }

    private fun closeSettings() {
        restartBtn.removeCallbacks(resetRestart)
        resetRestart.run()
        settingsOverlay.hide()
    }

    private fun toggleSound() { sfx.enabled = !sfx.enabled; store.sound = sfx.enabled; refreshChrome() }

    private fun toggleVibration() {
        haptics.enabled = !haptics.enabled; store.vibration = haptics.enabled
        if (haptics.enabled) haptics.match()
        refreshChrome()
    }

    private fun anyOverlay() = rescueOverlay.isShowing || winOverlay.isShowing || settingsOverlay.isShowing


    private fun save() = store.saveSnapshot(game.snapshot())

    // ------------------------------------------------------------------ GameView.Host

    private fun preload(facePx: Int) {
        if (atlases.containsKey(facePx)) return
        atlases[facePx] = null
        loader.execute {
            val atlas = Atlas.load(assets, facePx)
            val tray = if (facePx == Atlas.TRAY_SIZE) view.buildTray(atlas) else null
            runOnUiThread {
                if (!isDestroyed) {
                    if (tray != null) view.trayBitmap = tray
                    atlases[facePx] = atlas
                    view.relayout()
                }
            }
        }
    }

    override fun atlas(facePx: Int): Atlas? {
        preload(facePx)
        return atlases[facePx]
    }

    override fun onStateChanged() {
        save()
        refreshChrome()
    }

    override fun onTrayFull() {
        if (!game.isTrayFull || anyOverlay()) return
        rescueOverlay.show()
        refreshChrome()
    }

    override fun onWin() {
        if (!game.isWon) return
        settingsOverlay.hide()
        winOverlay.show()
        stars.celebrate()
        refreshChrome()
    }

    override fun onNoMoves() {
        shuffleBtn.glowing = true
        shuffleBtn.feedback(true)
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        window.insetsController?.let {
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            it.hide(WindowInsets.Type.systemBars())
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        haptics.refreshSystemSetting()
        sfx.resumeAll()
    }

    override fun onPause() {
        resetBack()
        restartBtn.removeCallbacks(resetRestart)
        resetRestart.run()
        save()
        sfx.pauseAll()
        super.onPause()
    }

    override fun onDestroy() {
        loader.shutdown()
        sfx.release()
        haptics.release()
        super.onDestroy()
    }
}
