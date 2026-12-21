package app.buckykeys.keyboard

import android.content.Intent
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.inputmethodservice.InputMethodService.Insets
import android.os.Build
import android.view.View
import android.view.inputmethod.EditorInfo
import app.buckykeys.keyboard.billing.domain.repository.BillingRepository
import app.buckykeys.keyboard.ime.dispatch.InputDispatcher
import app.buckykeys.keyboard.ime.geometry.cappedRowHeightPx
import app.buckykeys.keyboard.ime.geometry.compactKeyboardRowHeightPx
import app.buckykeys.keyboard.ime.layout.BuiltInLayouts
import app.buckykeys.keyboard.ime.layout.FallbackLayout
import app.buckykeys.keyboard.ime.layout.Layout
import app.buckykeys.keyboard.ime.layout.withCompactKey
import app.buckykeys.keyboard.ime.layout.withCompactRows
import app.buckykeys.keyboard.ime.layout.withExtraRows
import app.buckykeys.keyboard.ime.layout.withSwitchTarget
import app.buckykeys.keyboard.ime.layout.withoutLanguageKey
import app.buckykeys.keyboard.ime.view.KeyboardActions
import app.buckykeys.keyboard.ime.view.KeyboardView
import app.buckykeys.keyboard.ime.view.LanguageChangeListener
import app.buckykeys.keyboard.ime.view.isPasswordInput
import app.buckykeys.keyboard.profile.Profile
import app.buckykeys.keyboard.profile.fieldFlags
import app.buckykeys.keyboard.profile.fullLayoutFor
import app.buckykeys.keyboard.profile.fullLayoutIds
import app.buckykeys.keyboard.profile.fullPageIds
import app.buckykeys.keyboard.profile.fullPagesFor
import app.buckykeys.keyboard.profile.optionalLayoutIds
import app.buckykeys.keyboard.profile.profileFor
import app.buckykeys.keyboard.profile.startPageFor
import app.buckykeys.keyboard.settings.SettingsActivity
import app.buckykeys.keyboard.settings.keyboard.domain.model.KeyboardSettings
import app.buckykeys.keyboard.settings.keyboard.domain.model.OutsideTerminals
import app.buckykeys.keyboard.settings.keyboard.domain.model.TouchOffset
import app.buckykeys.keyboard.settings.keyboard.domain.repository.KeyboardSettingsRepository
import app.buckykeys.keyboard.settings.keyboard.domain.repository.TouchOffsetRepository
import dagger.hilt.android.AndroidEntryPoint
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@AndroidEntryPoint
class BuckyImeService : InputMethodService() {

    @Inject lateinit var billingRepository: BillingRepository

    @Inject lateinit var keyboardSettingsRepository: KeyboardSettingsRepository

    @Inject lateinit var touchOffsetRepository: TouchOffsetRepository

    private var syncedOffset: TouchOffset? = null

    private val serviceScope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.Main.immediate +
                CoroutineExceptionHandler { _, throwable ->
                    Timber.e(throwable, "keyboard service coroutine failed")
                },
        )

    private var keyboardView: KeyboardView? = null

    private var settings = KeyboardSettings.defaults(Locale.getDefault().language)

    private var viewSettings: KeyboardSettings? = null

    private var viewProfile: Profile? = null

    private var viewForcedFull = false

    private var viewUsedFallback = false

    private var profile = Profile.FULL

    private var lastPackage: String? = null

    private var forcedFull = false

    private var autoCapitalizeField = false

    private val layouts = ImeSession.layouts

    private val dispatcher = InputDispatcher { currentInputConnection }

    private val languageChangeListener = LanguageChangeListener { ImeSession.languageIndex = it }

    private val actions = KeyboardActions { target ->
        when (target) {
            BuiltInLayouts.OTHER_KEYBOARD -> handOff()
            BuiltInLayouts.SETTINGS -> openSettings()
            BuiltInLayouts.FULL_LAYOUT -> {
                forcedFull = true
                applyProfile(Profile.FULL)
                configureField(currentInputEditorInfo)
            }
            BuiltInLayouts.COMPACT_LAYOUT -> {
                forcedFull = false
                applyProfile(Profile.COMPACT)
                configureField(currentInputEditorInfo)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        serviceScope.launch {
            billingRepository.entitlement.collect { Timber.d("entitlement: %s", it) }
        }
        serviceScope.launch {
            preload(settings)
            refreshView()
        }
        serviceScope.launch {
            keyboardSettingsRepository.settings
                .distinctUntilChanged()
                .catch { Timber.e(it, "keyboard settings failed, keeping the current ones") }
                .collect { latest ->
                    preload(latest)
                    settings = latest
                    ImeSession.languageIndex =
                        ImeSession.languageIndex.coerceIn(0, maxOf(0, latest.languages.lastIndex))
                    if (isInputViewShown) startField(currentInputEditorInfo) else refreshView()
                }
        }
        serviceScope.launch {
            touchOffsetRepository.offset
                .catch { Timber.e(it, "touch offset failed, keeping the learned one") }
                .collect(::applyStoredOffset)
        }
    }

    // A value we didn't just save is the first load or a reset from settings.
    private fun applyStoredOffset(stored: TouchOffset) {
        if (stored == syncedOffset) return
        syncedOffset = stored
        ImeSession.touchBias.restore(stored.x, stored.y)
    }

    private fun saveLearnedOffset() {
        if (syncedOffset == null) return
        val bias = ImeSession.touchBias
        val learned = TouchOffset(bias.x, bias.y)
        if (learned == syncedOffset) return
        syncedOffset = learned
        serviceScope.launch {
            try {
                touchOffsetRepository.save(learned)
            } catch (e: IOException) {
                Timber.e(e, "saving the touch offset failed")
            }
        }
    }

    override fun onCreateInputView(): View = createView().also(::adopt)

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        startField(info)
    }

    private fun startField(info: EditorInfo?) {
        val packageName = info?.packageName
        if (packageName != lastPackage) {
            lastPackage = packageName
            forcedFull = false
            if (packageName != ImeSession.handedOffFrom) ImeSession.handedOffFrom = null
        }
        val chosen =
            profileFor(
                packageName,
                settings.outsideTerminals,
                this.packageName,
                forcedFull,
                settings.outsideTerminals == OutsideTerminals.OTHER_KEYBOARD && canHandOff(),
                ImeSession.handedOffFrom,
            )
        if (chosen == Profile.HAND_OFF && handOff()) return
        applyProfile(if (chosen == Profile.HAND_OFF) Profile.COMPACT else chosen)
        configureField(info)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd,
        )
        if (autoCapitalizeField) updateAutoShift()
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val view = keyboardView ?: return
        if (!isInputViewShown) return
        outInsets.contentTopInsets += view.keysTop
        outInsets.visibleTopInsets += view.keysTop
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_CONTENT
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboardView?.resetState()
        saveLearnedOffset()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        keyboardView = null
        super.onDestroy()
    }

    private fun openSettings() {
        requestHideSelf(0)
        startActivity(
            Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun applyProfile(next: Profile) {
        profile = next
        refreshView()
    }

    private fun configureField(info: EditorInfo?) {
        val inputType = info?.inputType ?: 0
        val flags = fieldFlags(profile, info?.packageName, inputType, settings)
        dispatcher.rawEnter = flags.rawEnter
        dispatcher.imeOptions = info?.imeOptions ?: 0
        dispatcher.inputType = inputType
        dispatcher.doubleSpacePeriod = flags.doubleSpacePeriod
        autoCapitalizeField = flags.autoCapitalize
        keyboardView?.previewEnabled = previewAllowed(info)
        val fieldPage = startPageFor(inputType)
        if (profile == Profile.COMPACT) {
            keyboardView?.showCompactFieldPage(fieldPage)
        } else {
            keyboardView?.showFieldPage(fieldPage)
        }
        updateAutoShift()
    }

    private fun updateAutoShift() {
        val view = keyboardView ?: return
        val inputType = currentInputEditorInfo?.inputType ?: 0
        val on =
            autoCapitalizeField && (currentInputConnection?.getCursorCapsMode(inputType) ?: 0) != 0
        view.setAutoShift(on)
    }

    private fun canHandOff(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && shouldOfferSwitchingToNextInputMethod()

    private fun handOff(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        ImeSession.handedOffFrom = currentInputEditorInfo?.packageName
        return switchToPreviousInputMethod()
    }

    private suspend fun preload(target: KeyboardSettings) {
        val wanted =
            target.languages.flatMap { listOf(it.layoutId, it.compactLayoutId) } +
                fullLayoutIds(target.languages, target.fullLayoutStyle) +
                fullPageIds(target.fullLayoutStyle) +
                BuiltInLayouts.COMPACT_SYMBOLS +
                BuiltInLayouts.COMPACT_SYMBOLS_MORE +
                BuiltInLayouts.COMPACT_NUMERIC
        val missing = wanted.distinct().filter { it !in layouts }
        if (missing.isEmpty()) return
        val optional = optionalLayoutIds(target.languages, target.fullLayoutStyle)
        val loaded =
            withContext(Dispatchers.Default) {
                missing.mapNotNull { id ->
                    val layout =
                        if (id in optional) BuiltInLayouts.loadOrNull(assets, id)
                        else BuiltInLayouts.load(assets, id)
                    layout?.let { id to it }
                }
            }
        layouts.putAll(loaded)
    }

    private fun refreshView() {
        if (keyboardView == null) return
        val upToDate =
            viewSettings?.let { viewKey(it) == viewKey(settings) } == true &&
                profile == viewProfile &&
                forcedFull == viewForcedFull
        if (upToDate && !viewUsedFallback) return
        rebuildView()
    }

    private fun rebuildView() {
        try {
            val view = createView()
            setInputView(view)
            adopt(view)
        } catch (e: RuntimeException) {
            Timber.e(e, "rebuilding the keyboard failed, keeping the current one")
        }
    }

    private fun adopt(view: KeyboardView) {
        view.previewEnabled = previewAllowed(currentInputEditorInfo)
        keyboardView = view
        viewSettings = settings
        viewProfile = profile
        viewForcedFull = forcedFull
    }

    private fun createView(): KeyboardView =
        try {
            keyboardView(profile == Profile.COMPACT)
        } catch (e: RuntimeException) {
            Timber.e(e, "building the keyboard failed, using the built-in layout")
            viewUsedFallback = true
            keyboardView(compact = false, fallback = true)
        }

    private fun keyboardView(compact: Boolean, fallback: Boolean = false): KeyboardView {
        val languages =
            when {
                fallback -> listOf(FallbackLayout.pcFullEnUs.withCompactKeyWhenForced())
                compact -> compactLanguages()
                else -> fullLanguages()
            }
        val realCompact = compact && languages.all { it.rows.size <= COMPACT_ROWS }
        val numberRow = realCompact && settings.numberRow
        val cliRow = realCompact && settings.cliRow && isLandscape()
        val shown = languages.map { it.withCompactRows(numberRow, cliRow) }
        val rows = shown.maxOf { it.rows.size }
        return KeyboardView(
            context = this,
            languages = shown,
            initialLanguageIndex = ImeSession.languageIndex,
            languageChangeListener = languageChangeListener,
            sink = dispatcher,
            latencyLogging = BuildConfig.DEBUG,
            rowHeightPx = if (realCompact) compactRowHeightFor(rows) else rowHeightPx(rows),
            haptics = settings.haptics,
            labelScale = settings.labelScalePercent / PERCENT,
            pages =
                when {
                    fallback -> emptyMap()
                    compact -> compactPages(numberRow, cliRow)
                    else -> fullPages()
                },
            actions = actions,
            fnToggles = settings.fnToggles,
            touchBias = ImeSession.touchBias,
        )
    }

    private fun fullLanguages(): List<Layout> {
        val style = settings.fullLayoutStyle
        val switchable =
            switchable(settings.languages.map { fullLayoutFor(it, style, layouts::get) })
        return switchable.map {
            it.withCompactKeyWhenForced().withExtraRows(settings.fKeyRow, settings.extraRow)
        }
    }

    // The Fn page gets the same extra rows, so the keyboard keeps its height when Fn toggles.
    private fun fullPages(): Map<String, Layout> =
        fullPagesFor(settings.fullLayoutStyle, layouts::get).mapValues { (_, page) ->
            page.withCompactKeyWhenForced().withExtraRows(settings.fKeyRow, settings.extraRow)
        } + numericPage()

    private fun Layout.withCompactKeyWhenForced(): Layout =
        if (forcedFull) withCompactKey() else this

    private fun numericPage(): Map<String, Layout> =
        layouts[BuiltInLayouts.COMPACT_NUMERIC]
            ?.let { mapOf(BuiltInLayouts.PAGE_NUMERIC to it) }
            .orEmpty()

    private fun compactLanguages(): List<Layout> {
        val switchable = switchable(settings.languages.map { layouts[it.compactLayoutId] })
        return if (canHandOff()) switchable else switchable.map { it.withKeyboardKeyToFull() }
    }

    private fun compactPages(numberRow: Boolean, cliRow: Boolean): Map<String, Layout> {
        val handOff = canHandOff()
        return mapOf(
                BuiltInLayouts.PAGE_SYMBOLS to layouts[BuiltInLayouts.COMPACT_SYMBOLS],
                BuiltInLayouts.PAGE_SYMBOLS_MORE to layouts[BuiltInLayouts.COMPACT_SYMBOLS_MORE],
                BuiltInLayouts.PAGE_NUMERIC to layouts[BuiltInLayouts.COMPACT_NUMERIC],
            )
            .mapNotNull { (page, layout) -> layout?.let { page to it } }
            .toMap()
            .mapValues { (page, layout) ->
                val routed = if (handOff) layout else layout.withKeyboardKeyToFull()
                if (page == BuiltInLayouts.PAGE_NUMERIC) routed
                else routed.withCompactRows(numberRow, cliRow)
            }
    }

    // Without another keyboard ⌨ can't hand off, so a tap shows the full layout instead.
    private fun Layout.withKeyboardKeyToFull(): Layout =
        withSwitchTarget(BuiltInLayouts.OTHER_KEYBOARD, BuiltInLayouts.FULL_LAYOUT)

    private fun switchable(cached: List<Layout?>): List<Layout> {
        viewUsedFallback = cached.any { it == null }
        val enabled =
            cached
                .map { it ?: FallbackLayout.pcFullEnUs }
                .ifEmpty { listOf(FallbackLayout.pcFullEnUs) }
        return if (enabled.size == 1) enabled.map { it.withoutLanguageKey() } else enabled
    }

    private fun chosenRowHeightPx(): Int {
        val dp = if (isLandscape()) settings.landscapeRowHeightDp else settings.rowHeightDp
        return (dp * resources.displayMetrics.density).roundToInt()
    }

    private fun rowHeightPx(rows: Int): Int =
        cappedRowHeightPx(
            chosenRowHeightPx(),
            rows,
            resources.displayMetrics.heightPixels,
            isLandscape(),
        )

    private fun compactRowHeightFor(rows: Int): Int =
        compactKeyboardRowHeightPx(
            chosenRowHeightPx(),
            fullRowCount(),
            rows,
            resources.displayMetrics.heightPixels,
            isLandscape(),
        )

    private fun fullRowCount(): Int =
        FallbackLayout.pcFullEnUs.withExtraRows(settings.fKeyRow, settings.extraRow).rows.size

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun previewAllowed(info: EditorInfo?): Boolean =
        settings.keyPreview && !isPasswordInput(info?.inputType ?: 0)

    private companion object {
        const val PERCENT = 100f
        const val COMPACT_ROWS = 4
    }
}

private fun viewKey(settings: KeyboardSettings): KeyboardSettings =
    settings.copy(
        outsideTerminals = OutsideTerminals.COMPACT,
        autoCapitalize = true,
        doubleSpacePeriod = true,
    )
