package app.buckykeys.keyboard.ime.engine

import android.view.KeyEvent
import app.buckykeys.keyboard.ime.engine.fake.FakeInputSink
import app.buckykeys.keyboard.ime.engine.fake.FakeInputSink.Emitted.Key
import app.buckykeys.keyboard.ime.engine.fake.FakeInputSink.Emitted.Text
import app.buckykeys.keyboard.ime.geometry.KeyboardGeometry
import app.buckykeys.keyboard.ime.layout.BuiltInLayouts
import app.buckykeys.keyboard.ime.layout.FallbackLayout
import app.buckykeys.keyboard.ime.layout.KeyCode
import app.buckykeys.keyboard.ime.layout.KeyDef
import app.buckykeys.keyboard.ime.layout.KeySpec
import app.buckykeys.keyboard.ime.layout.Layout
import app.buckykeys.keyboard.ime.layout.ModifierKind
import app.buckykeys.keyboard.ime.layout.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardEngineTest {

    private val ctrl = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
    private val fnBit = 1 shl ModifierKind.FN.ordinal
    private val shift = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
    private val ctrlBit = 1 shl ModifierKind.CTRL.ordinal

    private var geometry = KeyboardGeometry(FallbackLayout.pcFullEnUs, 1080, 120)
    private var engine = KeyboardEngine(geometry, LONG_PRESS_MS)
    private val sink = FakeInputSink()
    private var now = 0L
    private val del = Key(KeyEvent.KEYCODE_DEL, 0)

    @Test
    fun `tapping a letter commits it as text`() {
        tap("c")
        assertEquals(listOf(Text("c")), sink.emitted)
    }

    @Test
    fun `ctrl then c sends the c key with ctrl meta and clears ctrl`() {
        tap("Ctrl")
        tap("c")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_C, ctrl)), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `escape sends the escape key`() {
        tap("Esc")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_ESCAPE, 0)), sink.emitted)
    }

    @Test
    fun `enter sends the raw enter key`() {
        tap("Enter")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_ENTER, 0)), sink.emitted)
    }

    @Test
    fun `backspace sends the del key`() {
        tap("⌫")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_DEL, 0)), sink.emitted)
    }

    @Test
    fun `shift then a commits an uppercase a`() {
        tap("⇧")
        tap("a")
        assertEquals(listOf(Text("A")), sink.emitted)
    }

    @Test
    fun `ctrl and shift then up combine both metas`() {
        tap("Ctrl")
        tap("⇧")
        tap("↑")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_DPAD_UP, ctrl or shift)), sink.emitted)
    }

    @Test
    fun `a modifier tap alone emits nothing`() {
        tap("Ctrl")
        assertTrue(sink.emitted.isEmpty())
        assertEquals(1 shl ModifierKind.CTRL.ordinal, engine.modifierMask)
    }

    @Test
    fun `tapping ctrl twice locks it for every following key`() {
        tap("Ctrl")
        tap("Ctrl")
        tap("c")
        tap("d")
        assertEquals(
            listOf(Key(KeyEvent.KEYCODE_C, ctrl), Key(KeyEvent.KEYCODE_D, ctrl)),
            sink.emitted,
        )
        assertEquals(ctrlBit, engine.lockedMask)
    }

    @Test
    fun `tapping ctrl a third time turns it off`() {
        tap("Ctrl")
        tap("Ctrl")
        tap("Ctrl")
        tap("c")
        assertEquals(listOf(Text("c")), sink.emitted)
        assertEquals(0, engine.modifierMask)
        assertEquals(0, engine.lockedMask)
    }

    @Test
    fun `a one-shot modifier is not locked`() {
        tap("Ctrl")
        assertEquals(ctrlBit, engine.modifierMask)
        assertEquals(0, engine.lockedMask)
    }

    @Test
    fun `a locked modifier and a one-shot one combine, and only the one-shot one clears`() {
        tap("Ctrl")
        tap("Ctrl")
        tap("⇧")
        tap("↑")
        tap("↑")
        assertEquals(
            listOf(
                Key(KeyEvent.KEYCODE_DPAD_UP, ctrl or shift),
                Key(KeyEvent.KEYCODE_DPAD_UP, ctrl),
            ),
            sink.emitted,
        )
    }

    @Test
    fun `holding ctrl while tapping c chords them`() {
        down("Ctrl", pointer = 0)
        tap("c", pointer = 1)
        up("Ctrl", pointer = 0)
        assertEquals(listOf(Key(KeyEvent.KEYCODE_C, ctrl)), sink.emitted)
    }

    @Test
    fun `releasing a chorded modifier leaves it off`() {
        down("Ctrl", pointer = 0)
        tap("c", pointer = 1)
        up("Ctrl", pointer = 0)
        tap("d")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_C, ctrl), Text("d")), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `a held modifier applies to every key tapped while it is down`() {
        down("⇧", pointer = 0)
        tap("a", pointer = 1)
        tap("b", pointer = 1)
        up("⇧", pointer = 0)
        assertEquals(listOf(Text("A"), Text("B")), sink.emitted)
    }

    @Test
    fun `a held modifier shows as active`() {
        down("Ctrl", pointer = 0)
        assertEquals(ctrlBit, engine.modifierMask)
    }

    @Test
    fun `a cancelled modifier press changes nothing`() {
        down("Ctrl", pointer = 0)
        cancel(pointer = 0)
        tap("c")
        assertEquals(listOf(Text("c")), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `sliding off a modifier before lifting does not toggle it`() {
        down("Ctrl", pointer = 0)
        up("c", pointer = 0)
        assertEquals(0, engine.modifierMask)
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `reset clears locked modifiers too`() {
        tap("Ctrl")
        tap("Ctrl")
        engine.reset()
        assertEquals(0, engine.lockedMask)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `ctrl then a char with no key code commits the text and clears ctrl`() {
        geometry =
            KeyboardGeometry(
                Layout(
                    "test",
                    "test",
                    listOf(
                        Row(
                            listOf(
                                KeySpec(KeyDef.Modifier(ModifierKind.CTRL), "Ctrl"),
                                KeySpec(KeyDef.Char("§", "§"), "§"),
                            ),
                        ),
                    ),
                ),
                200,
                100,
            )
        engine = KeyboardEngine(geometry, LONG_PRESS_MS)
        tap("Ctrl")
        tap("§")
        assertEquals(listOf(Text("§")), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `lifting on a different key types the key under the finger as in Hacker's Keyboard`() {
        tap("Ctrl")
        down("a", pointer = 0)
        up("d", pointer = 0)
        assertEquals(listOf(Key(KeyEvent.KEYCODE_D, ctrl)), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `lifting above the keyboard types nothing`() {
        val (ax, ay) = centre("a")
        engine.onPointer(0, ax, ay, PointerAction.DOWN, now, sink)
        engine.onPointer(0, ax, -50f, PointerAction.UP, now, sink)
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `sliding from a letter onto a modifier types nothing`() {
        down("a", pointer = 0)
        up("Ctrl", pointer = 0)
        assertTrue(sink.emitted.isEmpty())
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `sliding from a modifier onto a letter types nothing`() {
        down("Ctrl", pointer = 0)
        up("a", pointer = 0)
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `a tap that slides a little onto the next key still types the pressed key`() {
        val i = indexOf("g") * 4
        val r = geometry.rects
        val y = (r[i + 1] + r[i + 3]) / 2f
        val slip = (r[i + 2] - r[i]) / 4f
        engine.onPointer(0, r[i + 2] - 1f, y, PointerAction.DOWN, now, sink)
        engine.onPointer(0, r[i + 2] + slip, y, PointerAction.MOVE, now, sink)
        engine.onPointer(0, r[i + 2] + slip, y, PointerAction.UP, now, sink)
        assertEquals(listOf(Text("g")), sink.emitted)
    }

    @Test
    fun `a slide to the middle of the next key types that key`() {
        down("g", pointer = 0)
        move("h", pointer = 0)
        up("h", pointer = 0)
        assertEquals(listOf(Text("h")), sink.emitted)
    }

    @Test
    fun `a cancelled press emits nothing and keeps the pending modifier`() {
        tap("Ctrl")
        val (cx, cy) = centre("c")
        engine.onPointer(0, cx, cy, PointerAction.DOWN, now, sink)
        engine.onPointer(0, cx, cy, PointerAction.CANCEL, now, sink)
        assertTrue(sink.emitted.isEmpty())
        tap("c")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_C, ctrl)), sink.emitted)
    }

    @Test
    fun `two overlapping pointers each emit their own key`() {
        val (ax, ay) = centre("a")
        val (sx, sy) = centre("s")
        engine.onPointer(0, ax, ay, PointerAction.DOWN, now, sink)
        engine.onPointer(1, sx, sy, PointerAction.DOWN, now, sink)
        engine.onPointer(0, ax, ay, PointerAction.UP, now, sink)
        engine.onPointer(1, sx, sy, PointerAction.UP, now, sink)
        assertEquals(listOf(Text("a"), Text("s")), sink.emitted)
    }

    @Test
    fun `a pressed key reports pressed until it is released`() {
        val index = indexOf("a")
        val (ax, ay) = centre("a")
        engine.onPointer(0, ax, ay, PointerAction.DOWN, now, sink)
        assertTrue(engine.isPressed(index))
        engine.onPointer(0, ax, ay, PointerAction.UP, now, sink)
        assertFalse(engine.isPressed(index))
    }

    @Test
    fun `a pointer id beyond the tracked range is ignored`() {
        val (ax, ay) = centre("a")
        engine.onPointer(42, ax, ay, PointerAction.DOWN, now, sink)
        engine.onPointer(42, ax, ay, PointerAction.UP, now, sink)
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `reset clears pressed keys and modifiers`() {
        tap("Ctrl")
        val (ax, ay) = centre("a")
        engine.onPointer(0, ax, ay, PointerAction.DOWN, now, sink)
        engine.reset()
        engine.onPointer(0, ax, ay, PointerAction.UP, now, sink)
        assertTrue(sink.emitted.isEmpty())
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `holding backspace repeats after 400 ms and then every 50 ms`() {
        down("⌫", pointer = 0)
        tick(399)
        assertTrue(sink.emitted.isEmpty())
        tick(400)
        tick(450)
        tick(500)
        now = 520
        up("⌫", pointer = 0)
        assertEquals(listOf(del, del, del), sink.emitted)
    }

    @Test
    fun `the next deadline follows the repeat and clears on release`() {
        assertEquals(KeyboardEngine.NO_DEADLINE, engine.nextDeadline)
        down("⌫", pointer = 0)
        assertEquals(400L, engine.nextDeadline)
        tick(400)
        assertEquals(450L, engine.nextDeadline)
        up("⌫", pointer = 0)
        assertEquals(KeyboardEngine.NO_DEADLINE, engine.nextDeadline)
    }

    @Test
    fun `a late tick sends one repeat rather than a burst`() {
        down("⌫", pointer = 0)
        tick(1000)
        assertEquals(listOf(del), sink.emitted)
        assertEquals(1050L, engine.nextDeadline)
    }

    @Test
    fun `letters do not repeat`() {
        down("a", pointer = 0)
        tick(300)
        tick(350)
        tick(1000)
        up("a", pointer = 0)
        assertEquals(listOf(Text("A")), sink.emitted)
    }

    @Test
    fun `delete and the arrows repeat`() {
        listOf("Del", "←", "↑", "↓", "→").forEach { label ->
            down(label, pointer = 0)
            assertEquals(label, now + 400, engine.nextDeadline)
            up(label, pointer = 0)
        }
    }

    @Test
    fun `holding space types one space on release`() {
        down("", pointer = 0)
        assertEquals(KeyboardEngine.NO_DEADLINE, engine.nextDeadline)
        tick(2000)
        now = 2000
        up("", pointer = 0)
        assertEquals(listOf(Text(" ")), sink.emitted)
    }

    @Test
    fun `a one-shot ctrl applies to every repeat and clears on release`() {
        tap("Ctrl")
        down("←", pointer = 0)
        tick(400)
        tick(450)
        up("←", pointer = 0)
        tap("←")
        val left = KeyEvent.KEYCODE_DPAD_LEFT
        assertEquals(listOf(Key(left, ctrl), Key(left, ctrl), Key(left, 0)), sink.emitted)
    }

    @Test
    fun `sliding off a repeating key stops the repeat`() {
        down("⌫", pointer = 0)
        tick(400)
        now = 420
        move("a", pointer = 0)
        tick(450)
        up("a", pointer = 0)
        assertEquals(listOf(del), sink.emitted)
        assertEquals(KeyboardEngine.NO_DEADLINE, engine.nextDeadline)
    }

    @Test
    fun `moving within a repeating key keeps the repeat`() {
        down("⌫", pointer = 0)
        move("⌫", pointer = 0)
        tick(400)
        assertEquals(listOf(del), sink.emitted)
    }

    @Test
    fun `a cancel stops the repeat`() {
        down("⌫", pointer = 0)
        tick(400)
        cancel(pointer = 0)
        tick(450)
        assertEquals(listOf(del), sink.emitted)
        assertEquals(KeyboardEngine.NO_DEADLINE, engine.nextDeadline)
    }

    @Test
    fun `pressing another key stops the repeat`() {
        down("⌫", pointer = 0)
        tick(400)
        now = 420
        tap("a", pointer = 1)
        tick(450)
        up("⌫", pointer = 0)
        assertEquals(listOf(del, Text("a")), sink.emitted)
    }

    @Test
    fun `holding ctrl through a repeat does not leave ctrl on`() {
        down("Ctrl", pointer = 0)
        down("←", pointer = 1)
        tick(400)
        up("Ctrl", pointer = 0)
        up("←", pointer = 1)
        assertEquals(listOf(Key(KeyEvent.KEYCODE_DPAD_LEFT, ctrl)), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `pressing a modifier keeps the repeat going with that modifier`() {
        down("←", pointer = 0)
        tick(400)
        now = 420
        down("⇧", pointer = 1)
        tick(450)
        val left = KeyEvent.KEYCODE_DPAD_LEFT
        assertEquals(listOf(Key(left, 0), Key(left, shift)), sink.emitted)
    }

    @Test
    fun `reset stops the repeat`() {
        down("⌫", pointer = 0)
        engine.reset()
        tick(400)
        assertTrue(sink.emitted.isEmpty())
        assertEquals(KeyboardEngine.NO_DEADLINE, engine.nextDeadline)
    }

    @Test
    fun `holding a letter past the long-press timeout types its shifted form`() {
        down("a", pointer = 0)
        assertEquals(300L, engine.nextDeadline)
        tick(300)
        up("a", pointer = 0)
        assertEquals(listOf(Text("A")), sink.emitted)
        assertEquals(KeyboardEngine.NO_DEADLINE, engine.nextDeadline)
    }

    @Test
    fun `a letter released before the long-press timeout types normally`() {
        down("a", pointer = 0)
        tick(299)
        up("a", pointer = 0)
        assertEquals(listOf(Text("a")), sink.emitted)
    }

    @Test
    fun `holding 1 opens its alternates and lifting picks the shifted symbol`() {
        down("1", pointer = 0)
        tick(300)
        assertTrue(sink.emitted.isEmpty())
        assertEquals(indexOf("1"), engine.popup.keyIndex)
        assertEquals(2, engine.popup.count)
        assertEquals(0, engine.popup.selected)
        up("1", pointer = 0)
        assertEquals(listOf(Text("!")), sink.emitted)
        assertFalse(engine.popup.isOpen)
    }

    @Test
    fun `holding 1 and sliding to the next cell picks f1`() {
        down("1", pointer = 0)
        tick(300)
        slideToAlternate(1)
        assertEquals(listOf(Key(KeyEvent.KEYCODE_F1, 0)), sink.emitted)
    }

    @Test
    fun `the popup sits one row above its key`() {
        down("1", pointer = 0)
        tick(300)
        val i = indexOf("1") * 4
        val r = geometry.rects
        assertEquals(r[i + 1] - 120f, engine.popup.top, 0.01f)
        assertEquals(120f, engine.popup.cellHeight, 0.01f)
    }

    @Test
    fun `popup cells on a narrow key are as wide as the row is tall`() {
        down("1", pointer = 0)
        tick(300)
        val i = indexOf("1") * 4
        assertTrue(geometry.rects[i + 2] - geometry.rects[i] < 120f)
        assertEquals(120f, engine.popup.cellWidth, 0.01f)
    }

    @Test
    fun `the first popup cell is centred over its key`() {
        down("5", pointer = 0)
        tick(300)
        val (x, _) = centre("5")
        val firstCell =
            (0 until engine.popup.columns).first { engine.popup.alternateAt(0, it) == 0 }
        val cellCentre = engine.popup.left + (firstCell + 0.5f) * engine.popup.cellWidth
        assertEquals(x, cellCentre, 0.01f)
    }

    @Test
    fun `sliding below the key dismisses the popup without typing`() {
        down("1", pointer = 0)
        tick(300)
        val (x, y) = centre("1")
        engine.onPointer(0, x, y + 120f, PointerAction.MOVE, now, sink)
        assertEquals(AlternatesPopup.NONE, engine.popup.selected)
        engine.onPointer(0, x, y + 120f, PointerAction.UP, now, sink)
        assertTrue(sink.emitted.isEmpty())
        assertFalse(engine.popup.isOpen)
    }

    @Test
    fun `sliding along the popup selects an alternate`() {
        useRow(accented, char("x"), char("y"), char("z"))
        down("e", pointer = 0)
        tick(300)
        engine.onPointer(0, 150f, 60f, PointerAction.MOVE, now, sink)
        assertEquals(1, engine.popup.selected)
        engine.onPointer(0, 150f, 60f, PointerAction.UP, now, sink)
        assertEquals(listOf(Text("è")), sink.emitted)
    }

    @Test
    fun `a popup near the right edge stays inside the keyboard`() {
        useRow(char("x"), char("y"), char("z"), accented)
        down("e", pointer = 0)
        tick(300)
        assertEquals(400f, engine.popup.left + 3 * engine.popup.cellWidth, 0.01f)
    }

    @Test
    fun `near the right edge the first alternate still sits above the key`() {
        useRow(char("x"), char("y"), char("z"), accented)
        down("e", pointer = 0)
        tick(300)
        assertTrue(engine.popup.reversed)
        up("e", pointer = 0)
        assertEquals(listOf(Text("é")), sink.emitted)
    }

    @Test
    fun `near the right edge sliding left walks through the alternates`() {
        useRow(char("x"), char("y"), char("z"), accented)
        down("e", pointer = 0)
        tick(300)
        engine.onPointer(0, 250f, 60f, PointerAction.MOVE, now, sink)
        assertEquals(1, engine.popup.selected)
        engine.onPointer(0, 150f, 60f, PointerAction.UP, now, sink)
        assertEquals(listOf(Text("ê")), sink.emitted)
    }

    @Test
    fun `holding a letter with accents types its capital`() {
        geometry = KeyboardGeometry(FallbackLayout.pcFullEnUs, 1080, 120)
        engine = KeyboardEngine(geometry, LONG_PRESS_MS)
        down("o", pointer = 0)
        tick(LONG_PRESS_MS)
        up("o", pointer = 0)
        assertEquals(listOf(Text("O")), sink.emitted)
    }

    @Test
    fun `a popup wider than the keyboard shrinks its cells`() {
        useRow(char("x"), accented)
        down("e", pointer = 0)
        tick(300)
        assertEquals(0f, engine.popup.left, 0.01f)
        assertEquals(400f / 3, engine.popup.cellWidth, 0.01f)
    }

    @Test
    fun `a popup with more than six alternates wraps into two rows`() {
        useWideRow(manyAccents(10))
        down("a", pointer = 0)
        tick(300)
        assertEquals(2, engine.popup.rows)
        assertEquals(5, engine.popup.columns)
        val i = indexOf("a") * 4
        assertEquals(geometry.rects[i + 1] - 2 * 120f, engine.popup.top, 0.01f)
    }

    @Test
    fun `six alternates stay in one row`() {
        useWideRow(manyAccents(6))
        down("a", pointer = 0)
        tick(300)
        assertEquals(1, engine.popup.rows)
        assertEquals(6, engine.popup.columns)
    }

    @Test
    fun `the first alternate stays under the finger in a two-row popup`() {
        useWideRow(manyAccents(10))
        down("a", pointer = 0)
        tick(300)
        assertEquals(0, engine.popup.selected)
        up("a", pointer = 0)
        assertEquals(listOf(Text("a0")), sink.emitted)
    }

    @Test
    fun `sliding up into the second row selects its alternate`() {
        useWideRow(manyAccents(10))
        down("a", pointer = 0)
        tick(300)
        slideToAlternate(7)
        assertEquals(listOf(Text("a7")), sink.emitted)
    }

    @Test
    fun `an empty cell in the short top row selects nothing`() {
        useWideRow(manyAccents(9))
        down("a", pointer = 0)
        tick(300)
        val popup = engine.popup
        val cell =
            (0 until popup.columns).first { popup.alternateAt(1, it) == AlternatesPopup.NONE }
        val x = popup.left + (cell + 0.5f) * popup.cellWidth
        engine.onPointer(0, x, popup.top + popup.cellHeight / 2f, PointerAction.MOVE, now, sink)
        assertEquals(AlternatesPopup.NONE, popup.selected)
        engine.onPointer(0, x, popup.top + popup.cellHeight / 2f, PointerAction.UP, now, sink)
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `a key with no alternates and no shifted form does not long press`() {
        useRow(KeySpec(KeyDef.Char("-", "-"), "-"))
        down("-", pointer = 0)
        assertEquals(KeyboardEngine.NO_DEADLINE, engine.nextDeadline)
    }

    @Test
    fun `pressing the next key before the long-press timeout cancels the long press`() {
        down("a", pointer = 0)
        now = 100
        down("s", pointer = 1)
        tick(300)
        up("a", pointer = 0)
        assertEquals(400L, engine.nextDeadline)
        up("s", pointer = 1)
        assertEquals(listOf(Text("a"), Text("s")), sink.emitted)
    }

    @Test
    fun `a one-shot ctrl applies to the chosen alternate and then clears`() {
        tap("Ctrl")
        down("1", pointer = 0)
        tick(300)
        slideToAlternate(1)
        assertEquals(listOf(Key(KeyEvent.KEYCODE_F1, ctrl)), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `a cancel closes the popup without typing`() {
        down("1", pointer = 0)
        tick(300)
        cancel(pointer = 0)
        assertFalse(engine.popup.isOpen)
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `a second finger closes the popup and the first finger types nothing`() {
        down("1", pointer = 0)
        tick(300)
        tap("a", pointer = 1)
        up("1", pointer = 0)
        assertFalse(engine.popup.isOpen)
        assertEquals(listOf(Text("a")), sink.emitted)
    }

    @Test
    fun `reset closes the popup`() {
        down("1", pointer = 0)
        tick(300)
        engine.reset()
        assertFalse(engine.popup.isOpen)
    }

    @Test
    fun `pressing a letter previews it until it is lifted`() {
        down("a", pointer = 0)
        assertEquals(indexOf("a"), engine.previewKey)
        up("a", pointer = 0)
        assertEquals(KeyboardEngine.NO_PREVIEW, engine.previewKey)
    }

    @Test
    fun `modifiers are not previewed`() {
        down("Ctrl", pointer = 0)
        assertEquals(KeyboardEngine.NO_PREVIEW, engine.previewKey)
    }

    @Test
    fun `special keys and the space bar are previewed`() {
        down("⌫", pointer = 0)
        assertEquals(indexOf("⌫"), engine.previewKey)
        up("⌫", pointer = 0)
        down("", pointer = 0)
        assertEquals(indexOf(""), engine.previewKey)
    }

    @Test
    fun `the latest finger owns the preview`() {
        down("a", pointer = 0)
        down("s", pointer = 1)
        assertEquals(indexOf("s"), engine.previewKey)
        up("s", pointer = 1)
        assertEquals(KeyboardEngine.NO_PREVIEW, engine.previewKey)
    }

    @Test
    fun `sliding onto the next key moves the preview there`() {
        down("a", pointer = 0)
        move("s", pointer = 0)
        assertEquals(indexOf("s"), engine.previewKey)
    }

    @Test
    fun `sliding onto the next key moves the highlight there`() {
        down("g", pointer = 0)
        move("h", pointer = 0)
        assertTrue(engine.isPressed(indexOf("h")))
        assertFalse(engine.isPressed(indexOf("g")))
        up("h", pointer = 0)
        assertEquals(listOf(Text("h")), sink.emitted)
    }

    @Test
    fun `a small slip keeps the highlight on the pressed key`() {
        val i = indexOf("g") * 4
        val r = geometry.rects
        val y = (r[i + 1] + r[i + 3]) / 2f
        engine.onPointer(0, r[i + 2] - 1f, y, PointerAction.DOWN, now, sink)
        engine.onPointer(0, r[i + 2] + (r[i + 2] - r[i]) / 4f, y, PointerAction.MOVE, now, sink)
        assertTrue(engine.isPressed(indexOf("g")))
    }

    @Test
    fun `sliding onto a modifier keeps the highlight off it and types nothing`() {
        down("a", pointer = 0)
        move("Ctrl", pointer = 0)
        assertFalse(engine.isPressed(indexOf("Ctrl")))
        up("Ctrl", pointer = 0)
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `sliding onto another key restarts the long press there`() {
        down("a", pointer = 0)
        now = 200
        move("1", pointer = 0)
        tick(400)
        assertFalse(engine.popup.isOpen)
        tick(500)
        assertTrue(engine.popup.isOpen)
    }

    @Test
    fun `a second letter pressed before the first is lifted keeps the typing order`() {
        down("a", pointer = 0)
        down("s", pointer = 1)
        up("s", pointer = 1)
        up("a", pointer = 0)
        assertEquals(listOf(Text("a"), Text("s")), sink.emitted)
    }

    @Test
    fun `the earlier letter is typed once when a second finger lands`() {
        down("a", pointer = 0)
        down("s", pointer = 1)
        assertEquals(listOf(Text("a")), sink.emitted)
        up("a", pointer = 0)
        assertEquals(listOf(Text("a")), sink.emitted)
    }

    @Test
    fun `a backspace tapped while a letter is still held deletes after the letter`() {
        down("a", pointer = 0)
        tap("⌫", pointer = 1)
        up("a", pointer = 0)
        assertEquals(listOf(Text("a"), del), sink.emitted)
    }

    @Test
    fun `a letter tapped while backspace is still held deletes first`() {
        down("⌫", pointer = 0)
        tap("a", pointer = 1)
        up("⌫", pointer = 0)
        assertEquals(listOf(del, Text("a")), sink.emitted)
    }

    @Test
    fun `a backspace tap that drifts up a little still deletes`() {
        val i = indexOf("⌫") * 4
        val r = geometry.rects
        val x = (r[i] + r[i + 2]) / 2f
        engine.onPointer(0, x, r[i + 1] + 2f, PointerAction.DOWN, now, sink)
        engine.onPointer(0, x, r[i + 1] - (r[i + 3] - r[i + 1]) / 4f, PointerAction.UP, now, sink)
        assertEquals(listOf(del), sink.emitted)
    }

    @Test
    fun `holding shift while rolling two letters capitalises both`() {
        down("⇧", pointer = 0)
        down("a", pointer = 1)
        down("s", pointer = 2)
        up("a", pointer = 1)
        up("s", pointer = 2)
        up("⇧", pointer = 0)
        assertEquals(listOf(Text("A"), Text("S")), sink.emitted)
    }

    @Test
    fun `an open popup hides the preview`() {
        down("1", pointer = 0)
        tick(300)
        assertEquals(KeyboardEngine.NO_PREVIEW, engine.previewKey)
    }

    @Test
    fun `a long press that types the shifted letter hides the preview`() {
        down("a", pointer = 0)
        tick(300)
        assertEquals(KeyboardEngine.NO_PREVIEW, engine.previewKey)
    }

    @Test
    fun `cancel and reset hide the preview`() {
        down("a", pointer = 0)
        cancel(pointer = 0)
        assertEquals(KeyboardEngine.NO_PREVIEW, engine.previewKey)
        down("a", pointer = 0)
        engine.reset()
        assertEquals(KeyboardEngine.NO_PREVIEW, engine.previewKey)
    }

    @Test
    fun `tonos then alpha types the accented alpha`() {
        useGreek()
        tap("΄")
        tap("α")
        assertEquals(listOf(Text("ά")), sink.emitted)
    }

    @Test
    fun `shift then the tonos key gives dialytika for the next letter only`() {
        useGreek()
        tap("⇧")
        tap("΄")
        tap("ι")
        assertEquals(listOf(Text("ϊ")), sink.emitted)
    }

    @Test
    fun `shift after the tonos gives the accented capital`() {
        useGreek()
        tap("΄")
        tap("⇧")
        tap("α")
        assertEquals(listOf(Text("Ά")), sink.emitted)
    }

    @Test
    fun `a letter with no accented form types the mark and then the letter`() {
        useGreek()
        tap("΄")
        tap("ψ")
        assertEquals(listOf(Text("΄"), Text("ψ")), sink.emitted)
    }

    @Test
    fun `the tonos key twice types the tonos once`() {
        useGreek()
        tap("΄")
        tap("΄")
        assertEquals(listOf(Text("΄")), sink.emitted)
        assertEquals(KeyboardEngine.NO_DEAD_KEY, engine.pendingDeadKey)
    }

    @Test
    fun `tonos then space types the tonos alone`() {
        useGreek()
        tap("΄")
        tap("")
        assertEquals(listOf(Text("΄")), sink.emitted)
    }

    @Test
    fun `backspace cancels a pending tonos and sends nothing`() {
        useGreek()
        tap("΄")
        tap("⌫")
        tap("α")
        assertEquals(listOf(Text("α")), sink.emitted)
    }

    @Test
    fun `enter after a pending tonos clears it and still sends enter`() {
        useGreek()
        tap("΄")
        tap("Enter")
        tap("α")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_ENTER, 0), Text("α")), sink.emitted)
    }

    @Test
    fun `holding a dead key types its plain mark from the popup`() {
        useDeadTilde()
        down("ˇ", pointer = 0)
        tick(300)
        assertEquals(3, engine.popup.count)
        slideToAlternate(0)
        assertEquals(listOf(Text("~")), sink.emitted)
        assertEquals(KeyboardEngine.NO_DEAD_KEY, engine.pendingDeadKey)
    }

    @Test
    fun `tapping a dead key with alternates still waits for the letter`() {
        useDeadTilde()
        tap("ˇ")
        assertEquals(indexOf("ˇ"), engine.pendingDeadKey)
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `a pending dead key is reported for highlighting`() {
        useGreek()
        tap("΄")
        assertEquals(indexOf("΄"), engine.pendingDeadKey)
        tap("α")
        assertEquals(KeyboardEngine.NO_DEAD_KEY, engine.pendingDeadKey)
    }

    @Test
    fun `ctrl on a greek letter sends the latin letter at that position`() {
        useGreek()
        tap("Ctrl")
        tap("ψ")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_C, ctrl)), sink.emitted)
    }

    @Test
    fun `ctrl on the tonos key sends its latin key and leaves nothing pending`() {
        useGreek()
        tap("Ctrl")
        tap("΄")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_SEMICOLON, ctrl)), sink.emitted)
        assertEquals(KeyboardEngine.NO_DEAD_KEY, engine.pendingDeadKey)
    }

    @Test
    fun `the language key requests a switch once`() {
        useGreek()
        tap("🌐")
        assertEquals("@language", engine.takeSwitchRequest())
        assertEquals(null, engine.takeSwitchRequest())
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `reset clears a pending dead key`() {
        useGreek()
        tap("΄")
        engine.reset()
        tap("α")
        assertEquals(listOf(Text("α")), sink.emitted)
    }

    @Test
    fun `locked and one-shot modifiers survive a geometry change`() {
        tap("Ctrl")
        tap("Ctrl")
        tap("⇧")
        swapGeometry(KeyboardGeometry(FallbackLayout.pcFullEnUs, 720, 100))
        tap("↑")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_DPAD_UP, ctrl or shift)), sink.emitted)
        assertEquals(ctrlBit, engine.lockedMask)
    }

    @Test
    fun `a pending dead key survives a geometry change`() {
        useGreek()
        tap("΄")
        swapGeometry(KeyboardGeometry(lastLayout, 800, 90))
        assertEquals(indexOf("΄"), engine.pendingDeadKey)
        tap("α")
        assertEquals(listOf(Text("ά")), sink.emitted)
    }

    @Test
    fun `a geometry with no matching dead key drops the pending mark`() {
        useGreek()
        tap("΄")
        swapGeometry(KeyboardGeometry(FallbackLayout.pcFullEnUs, 1080, 120))
        assertEquals(KeyboardEngine.NO_DEAD_KEY, engine.pendingDeadKey)
        tap("a")
        assertEquals(listOf(Text("a")), sink.emitted)
    }

    @Test
    fun `a finger held through a geometry change types nothing when it lifts`() {
        down("a", pointer = 0)
        swapGeometry(KeyboardGeometry(FallbackLayout.pcFullEnUs, 720, 100))
        assertFalse(engine.isPressed(indexOf("a")))
        up("a", pointer = 0)
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `a held modifier does not stick after a geometry change`() {
        down("Ctrl", pointer = 0)
        swapGeometry(KeyboardGeometry(FallbackLayout.pcFullEnUs, 720, 100))
        up("Ctrl", pointer = 0)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `a geometry change stops the long press and closes the popup`() {
        down("1", pointer = 0)
        tick(300)
        swapGeometry(KeyboardGeometry(FallbackLayout.pcFullEnUs, 720, 100))
        assertFalse(engine.popup.isOpen)
        down("a", pointer = 0)
        swapGeometry(KeyboardGeometry(FallbackLayout.pcFullEnUs, 1080, 120))
        assertEquals(KeyboardEngine.NO_DEADLINE, engine.nextDeadline)
    }

    @Test
    fun `two ctrl keys held and released first to last leave ctrl off`() {
        useTwoCtrls()
        down("Ctrl", pointer = 0)
        down("RCtrl", pointer = 1)
        up("Ctrl", pointer = 0)
        assertEquals(ctrlBit, engine.modifierMask)
        up("RCtrl", pointer = 1)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `two ctrl keys held and released last to first leave ctrl off`() {
        useTwoCtrls()
        down("Ctrl", pointer = 0)
        down("RCtrl", pointer = 1)
        up("RCtrl", pointer = 1)
        assertEquals(ctrlBit, engine.modifierMask)
        up("Ctrl", pointer = 0)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `releasing one of two held ctrl keys keeps ctrl for the next key`() {
        useTwoCtrls()
        down("Ctrl", pointer = 0)
        down("RCtrl", pointer = 1)
        up("Ctrl", pointer = 0)
        tap("c", pointer = 2)
        up("RCtrl", pointer = 1)
        assertEquals(listOf(Key(KeyEvent.KEYCODE_C, ctrl)), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `ctrl on the tonos key clears a tonos that was already pending`() {
        useGreek()
        tap("΄")
        tap("Ctrl")
        tap("΄")
        tap("α")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_SEMICOLON, ctrl), Text("α")), sink.emitted)
    }

    @Test
    fun `ctrl on a dead key with no latin key code still arms the dead key`() {
        useRow(
            KeySpec(KeyDef.Dead("΄", "¨", latin = "§"), "΄"),
            KeySpec(KeyDef.Char("α", "Α", composed = mapOf("΄" to "ά")), "α"),
            KeySpec(KeyDef.Modifier(ModifierKind.CTRL), "Ctrl"),
        )
        tap("Ctrl")
        tap("΄")
        tap("α")
        assertEquals(listOf(Text("ά")), sink.emitted)
    }

    @Test
    fun `with shift locked the tonos still gives the accented capital`() {
        useGreek()
        tap("⇧")
        tap("⇧")
        tap("΄")
        tap("α")
        assertEquals(listOf(Text("Ά")), sink.emitted)
    }

    @Test
    fun `holding shift on the tonos key gives dialytika`() {
        useGreek()
        down("⇧", pointer = 1)
        tap("΄", pointer = 0)
        up("⇧", pointer = 1)
        tap("ι")
        assertEquals(listOf(Text("ϊ")), sink.emitted)
    }

    @Test
    fun `the dead key shows its shifted mark for one-shot shift but not locked shift`() {
        useGreek()
        assertFalse(engine.deadKeyShifted)
        tap("⇧")
        assertTrue(engine.deadKeyShifted)
        tap("⇧")
        assertFalse(engine.deadKeyShifted)
    }

    @Test
    fun `lifting on a popup cell commits that cell even without a move`() {
        useRow(accented, char("x"), char("y"), char("z"))
        down("e", pointer = 0)
        tick(300)
        engine.onPointer(0, 250f, 60f, PointerAction.UP, now, sink)
        assertEquals(listOf(Text("ê")), sink.emitted)
    }

    @Test
    fun `lifting below the key after sliding along the popup types nothing`() {
        useRow(accented, char("x"), char("y"), char("z"))
        down("e", pointer = 0)
        tick(300)
        engine.onPointer(0, 150f, 60f, PointerAction.MOVE, now, sink)
        engine.onPointer(0, 150f, 300f, PointerAction.UP, now, sink)
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `a long press that types the shifted letter is counted`() {
        down("a", pointer = 0)
        assertEquals(0, engine.longPressCount)
        tick(300)
        assertEquals(1, engine.longPressCount)
    }

    @Test
    fun `a long press that opens the popup is counted`() {
        down("1", pointer = 0)
        tick(300)
        assertEquals(1, engine.longPressCount)
    }

    @Test
    fun `a key repeat is not counted as a long press`() {
        down("⌫", pointer = 0)
        tick(400)
        tick(450)
        assertEquals(0, engine.longPressCount)
    }

    @Test
    fun `swiping right on the space bar requests the next language and types nothing`() {
        engine.languageSwipe = true
        swipeSpace(by = 100f)
        assertEquals(BuiltInLayouts.NEXT_LANGUAGE, engine.takeSwitchRequest())
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `swiping left on the space bar requests the previous language`() {
        engine.languageSwipe = true
        swipeSpace(by = -100f)
        assertEquals(BuiltInLayouts.PREVIOUS_LANGUAGE, engine.takeSwitchRequest())
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `a language swipe hides the space bar preview`() {
        engine.languageSwipe = true
        val (x, y) = centre("")
        engine.onPointer(0, x, y, PointerAction.DOWN, now, sink)
        engine.onPointer(0, x + 100f, y, PointerAction.MOVE, now, sink)
        assertEquals(KeyboardEngine.NO_PREVIEW, engine.previewKey)
    }

    @Test
    fun `a short slide on the space bar still types a space`() {
        engine.languageSwipe = true
        swipeSpace(by = 40f)
        assertEquals(null, engine.takeSwitchRequest())
        assertEquals(listOf(Text(" ")), sink.emitted)
    }

    @Test
    fun `with one language a swipe on the space bar types a space`() {
        swipeSpace(by = 100f)
        assertEquals(null, engine.takeSwitchRequest())
        assertEquals(listOf(Text(" ")), sink.emitted)
    }

    @Test
    fun `one swipe switches the language once`() {
        engine.languageSwipe = true
        val (x, y) = centre("")
        engine.onPointer(0, x, y, PointerAction.DOWN, now, sink)
        engine.onPointer(0, x + 100f, y, PointerAction.MOVE, now, sink)
        assertEquals(BuiltInLayouts.NEXT_LANGUAGE, engine.takeSwitchRequest())
        engine.onPointer(0, x + 200f, y, PointerAction.MOVE, now, sink)
        engine.onPointer(0, x + 200f, y, PointerAction.UP, now, sink)
        assertEquals(null, engine.takeSwitchRequest())
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `a swipe on a long-held space bar still switches`() {
        engine.languageSwipe = true
        val (x, y) = centre("")
        engine.onPointer(0, x, y, PointerAction.DOWN, now, sink)
        tick(2000L)
        engine.onPointer(0, x + 100f, y, PointerAction.MOVE, now, sink)
        assertEquals(BuiltInLayouts.NEXT_LANGUAGE, engine.takeSwitchRequest())
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `a swipe keeps a one-shot shift for the next key`() {
        engine.languageSwipe = true
        tap("⇧")
        swipeSpace(by = 100f)
        tap("c")
        assertEquals(listOf(Text("C")), sink.emitted)
    }

    @Test
    fun `fn then a number sends the f key and clears fn`() {
        tap("Fn")
        tap("1")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_F1, 0)), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `a locked fn keeps sending f keys`() {
        tap("Fn")
        tap("Fn")
        tap("1")
        tap("2")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_F1, 0), Key(KeyEvent.KEYCODE_F2, 0)), sink.emitted)
    }

    @Test
    fun `with fn toggling one tap keeps fn on until the next tap`() {
        engine.fnToggles = true
        tap("Fn")
        tap("1")
        tap("2")
        tap("Fn")
        tap("1")
        assertEquals(
            listOf(Key(KeyEvent.KEYCODE_F1, 0), Key(KeyEvent.KEYCODE_F2, 0), Text("1")),
            sink.emitted,
        )
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `fn toggling leaves ctrl one-shot`() {
        engine.fnToggles = true
        tap("Ctrl")
        tap("c")
        tap("c")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_C, ctrl), Text("c")), sink.emitted)
    }

    @Test
    fun `holding fn while pressing up sends page up`() {
        down("Fn", pointer = 0)
        tap("↑", pointer = 1)
        up("Fn", pointer = 0)
        assertEquals(listOf(Key(KeyEvent.KEYCODE_PAGE_UP, 0)), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `ctrl and fn together send ctrl with the f key`() {
        tap("Ctrl")
        tap("Fn")
        tap("5")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_F5, ctrl)), sink.emitted)
    }

    @Test
    fun `fn then a key without an fn variant types the key`() {
        tap("Fn")
        tap("c")
        assertEquals(listOf(Text("c")), sink.emitted)
        assertEquals(0, engine.modifierMask)
    }

    @Test
    fun `fn and an arrow repeat the fn variant`() {
        tap("Fn")
        down("↓", pointer = 0)
        tick(400L)
        tick(450L)
        up("↓", pointer = 0)
        assertEquals(
            listOf(Key(KeyEvent.KEYCODE_PAGE_DOWN, 0), Key(KeyEvent.KEYCODE_PAGE_DOWN, 0)),
            sink.emitted,
        )
    }

    @Test
    fun `letting go of fn before the key still sends the fn variant`() {
        down("Fn", pointer = 0)
        down("1", pointer = 1)
        up("Fn", pointer = 0)
        up("1", pointer = 1)
        assertEquals(listOf(Key(KeyEvent.KEYCODE_F1, 0)), sink.emitted)
    }

    @Test
    fun `fn on the number row does not open the long-press popup`() {
        tap("Fn")
        down("1", pointer = 0)
        assertEquals(KeyboardEngine.NO_DEADLINE, engine.nextDeadline)
    }

    @Test
    fun `holding the keyboard key requests the full layout`() {
        useRow(keyboardKey, char("c"))
        down("⌨", pointer = 0)
        tick(LONG_PRESS_MS)
        up("⌨", pointer = 0)
        assertEquals(BuiltInLayouts.FULL_LAYOUT, engine.takeSwitchRequest())
        assertEquals(null, engine.takeSwitchRequest())
    }

    @Test
    fun `tapping the keyboard key requests the other keyboard`() {
        useRow(keyboardKey, char("c"))
        tap("⌨")
        assertEquals(BuiltInLayouts.OTHER_KEYBOARD, engine.takeSwitchRequest())
    }

    @Test
    fun `tapping the compact key requests the compact layout`() {
        useRow(KeySpec(KeyDef.LayoutSwitch(BuiltInLayouts.COMPACT_LAYOUT), "⌨"), char("c"))
        tap("⌨")
        assertEquals(BuiltInLayouts.COMPACT_LAYOUT, engine.takeSwitchRequest())
        assertTrue(sink.emitted.isEmpty())
    }

    @Test
    fun `a key with then types and then requests the switch`() {
        useRow(
            KeySpec(KeyDef.Char(" ", " "), "space", then = BuiltInLayouts.PAGE_LETTERS),
            char("c"),
        )
        tap("space")
        assertEquals(listOf(Text(" ")), sink.emitted)
        assertEquals(BuiltInLayouts.PAGE_LETTERS, engine.takeSwitchRequest())
    }

    @Test
    fun `auto shift capitalises the next letter and clears`() {
        engine.setAutoShift(true)
        tap("c")
        assertEquals(listOf(Text("C")), sink.emitted)
        assertFalse(engine.autoShift)
    }

    @Test
    fun `tapping shift while auto shift is on turns it off`() {
        engine.setAutoShift(true)
        tap("⇧")
        tap("c")
        assertEquals(listOf(Text("c")), sink.emitted)
        assertEquals(0, engine.lockedMask)
    }

    @Test
    fun `auto shift does not survive reset`() {
        engine.setAutoShift(true)
        engine.reset()
        assertFalse(engine.autoShift)
        tap("c")
        assertEquals(listOf(Text("c")), sink.emitted)
    }

    @Test
    fun `auto shift shows as an active shift`() {
        engine.setAutoShift(true)
        assertTrue(engine.modifierMask and (1 shl ModifierKind.SHIFT.ordinal) != 0)
    }

    @Test
    fun `auto shift does not reach enter`() {
        engine.setAutoShift(true)
        tap("Enter")
        assertEquals(listOf(Key(KeyEvent.KEYCODE_ENTER, 0)), sink.emitted)
    }

    @Test
    fun `auto shift does not reach backspace`() {
        engine.setAutoShift(true)
        tap("⌫")
        assertEquals(listOf(del), sink.emitted)
    }

    @Test
    fun `a greek sentence can start with an accented capital`() {
        useGreek()
        engine.setAutoShift(true)
        tap("΄")
        tap("α")
        assertEquals(listOf(Text("Ά")), sink.emitted)
    }

    @Test
    fun `holding the keyboard key counts as a long press`() {
        useRow(keyboardKey, char("c"))
        down("⌨", pointer = 0)
        tick(LONG_PRESS_MS)
        assertEquals(1, engine.longPressCount)
    }

    private val keyboardKey =
        KeySpec(KeyDef.LayoutSwitch(BuiltInLayouts.OTHER_KEYBOARD, BuiltInLayouts.FULL_LAYOUT), "⌨")

    @Test
    fun `a full width popup keeps the first alternate under a middle key`() {
        useTenKeys()
        down("k2", pointer = 0)
        tick(LONG_PRESS_MS)
        up("k2", pointer = 0)
        assertEquals(listOf(Text("0")), sink.emitted)
    }

    @Test
    fun `ten alternates fill the bottom row first and continue in the row above`() {
        useTenKeys()
        down("k2", pointer = 0)
        tick(LONG_PRESS_MS)
        val x = engine.popup.left + 1.5f * engine.popup.cellWidth
        engine.onPointer(0, x, 60f, PointerAction.MOVE, now, sink)
        assertEquals(1, engine.popup.selected)
        engine.onPointer(0, x, -180f, PointerAction.MOVE, now, sink)
        assertEquals(6, engine.popup.selected)
        engine.onPointer(0, x, -180f, PointerAction.UP, now, sink)
        assertEquals(listOf(Text("6")), sink.emitted)
    }

    private fun useTenKeys() {
        val digits = List(10) { KeyDef.Char("$it", "$it") }
        val keys =
            List(10) { i ->
                if (i == 2) KeySpec(KeyDef.Char("e", "E", digits), "k2")
                else KeySpec(KeyDef.Char("k$i", "K$i"), "k$i")
            }
        lastLayout = Layout("ten", "ten", listOf(Row(keys)))
        geometry = KeyboardGeometry(lastLayout, 1000, 120)
        engine = KeyboardEngine(geometry, LONG_PRESS_MS)
    }

    @Test
    fun `a key held through a page switch types the key under it on the new page`() {
        useRow(
            KeySpec(KeyDef.Char(" ", " "), "space", then = BuiltInLayouts.PAGE_LETTERS),
            char("@"),
        )
        down("space", pointer = 0)
        down("@", pointer = 1)
        up("space", pointer = 0)
        assertEquals(BuiltInLayouts.PAGE_LETTERS, engine.takeSwitchRequest())
        val letters =
            KeyboardGeometry(Layout("l", "l", listOf(Row(listOf(char("q"), char("a"))))), 400, 120)
        engine.setGeometry(letters, keepPointers = true)
        geometry = letters
        up("a", pointer = 1)
        assertEquals(listOf(Text(" "), Text("a")), sink.emitted)
    }

    @Test
    fun `a symbol held while a page switching key is tapped is typed first`() {
        useRow(
            KeySpec(KeyDef.Char(" ", " "), "space", then = BuiltInLayouts.PAGE_LETTERS),
            char("@"),
        )
        down("@", pointer = 1)
        tap("space", pointer = 0)
        up("@", pointer = 1)
        assertEquals(listOf(Text("@"), Text(" ")), sink.emitted)
    }

    @Test
    fun `a page switching key held while another key is pressed waits for its lift`() {
        useRow(
            KeySpec(KeyDef.Char(" ", " "), "space", then = BuiltInLayouts.PAGE_LETTERS),
            char("@"),
        )
        down("space", pointer = 0)
        down("@", pointer = 1)
        assertTrue(sink.emitted.isEmpty())
        assertEquals(null, engine.takeSwitchRequest())
    }

    @Test
    fun `auto shift leaves symbols alone`() {
        useRow(KeySpec(KeyDef.Char(";", ":"), ";"), char("c"))
        engine.setAutoShift(true)
        tap(";")
        assertEquals(listOf(Text(";")), sink.emitted)
    }

    @Test
    fun `holding a punctuation key on the full layout types its shifted symbol`() {
        down("/", pointer = 0)
        tick(LONG_PRESS_MS)
        up("/", pointer = 0)
        assertEquals(listOf(Text("?")), sink.emitted)
    }

    private fun swipeSpace(by: Float) {
        val (x, y) = centre("")
        engine.onPointer(0, x, y, PointerAction.DOWN, now, sink)
        engine.onPointer(0, x + by, y, PointerAction.MOVE, now, sink)
        engine.onPointer(0, x + by, y, PointerAction.UP, now, sink)
    }

    @Test
    fun `meta then a sends a with the meta state`() {
        useRow(KeySpec(KeyDef.Modifier(ModifierKind.META), "❖"), char("a"))
        tap("❖")
        tap("a")
        assertEquals(
            listOf(Key(KeyEvent.KEYCODE_A, KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON)),
            sink.emitted,
        )
    }

    @Test
    fun `meta locks with a double tap like ctrl`() {
        useRow(KeySpec(KeyDef.Modifier(ModifierKind.META), "❖"), char("a"))
        tap("❖")
        tap("❖")
        assertEquals(1 shl ModifierKind.META.ordinal, engine.lockedMask)
    }

    @Test
    fun `the new specials send their android key codes`() {
        assertEquals(KeyEvent.KEYCODE_SYSRQ, KeyCodes.forSpecial(KeyCode.SYSRQ))
        assertEquals(KeyEvent.KEYCODE_SCROLL_LOCK, KeyCodes.forSpecial(KeyCode.SCROLL_LOCK))
        assertEquals(KeyEvent.KEYCODE_BREAK, KeyCodes.forSpecial(KeyCode.BREAK))
        assertEquals(KeyEvent.KEYCODE_NUM_LOCK, KeyCodes.forSpecial(KeyCode.NUM_LOCK))
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, KeyCodes.forSpecial(KeyCode.DPAD_CENTER))
    }

    @Test
    fun `a held fn stays held across a swap and clears after a chord on the new page`() {
        useRow(KeySpec(KeyDef.Modifier(ModifierKind.FN), "Fn"), char("a"))
        down("Fn", pointer = 0)
        val fnPage =
            KeyboardGeometry(
                Layout(
                    "fn",
                    "fn",
                    listOf(Row(listOf(KeySpec(KeyDef.Modifier(ModifierKind.FN), "Fn"), char("7")))),
                ),
                400,
                120,
            )
        engine.setGeometry(fnPage, keepPointers = true)
        geometry = fnPage
        assertEquals(fnBit, engine.modifierMask and fnBit)
        tap("7", pointer = 1)
        up("Fn", pointer = 0)
        assertEquals(listOf(Text("7")), sink.emitted)
        assertEquals(0, engine.modifierMask and fnBit)
    }

    @Test
    fun `a held fn is dropped when the new geometry has something else under the finger`() {
        useRow(KeySpec(KeyDef.Modifier(ModifierKind.FN), "Fn"), char("a"))
        down("Fn", pointer = 0)
        val other =
            KeyboardGeometry(Layout("o", "o", listOf(Row(listOf(char("q"), char("a"))))), 400, 120)
        engine.setGeometry(other, keepPointers = true)
        geometry = other
        assertEquals(0, engine.modifierMask and fnBit)
    }

    @Test
    fun `a pending dead mark is dropped when the new geometry has no dead key`() {
        useRow(KeySpec(KeyDef.Dead("ˇ", "~"), "ˇ"), char("a"))
        tap("ˇ")
        val plain =
            KeyboardGeometry(Layout("p", "p", listOf(Row(listOf(char("q"), char("a"))))), 400, 120)
        engine.setGeometry(plain, keepPointers = true)
        geometry = plain
        tap("a")
        assertEquals(listOf(Text("a")), sink.emitted)
    }

    private fun swapGeometry(next: KeyboardGeometry) {
        geometry = next
        engine.setGeometry(next)
    }

    private var lastLayout: Layout = FallbackLayout.pcFullEnUs

    private fun useTwoCtrls() {
        useRow(
            KeySpec(KeyDef.Modifier(ModifierKind.CTRL), "Ctrl"),
            char("c"),
            KeySpec(KeyDef.Modifier(ModifierKind.CTRL), "RCtrl"),
        )
    }

    private fun useGreek() {
        useRow(
            KeySpec(KeyDef.Dead("΄", "¨", latin = ";"), "΄"),
            KeySpec(
                KeyDef.Char(
                    "α",
                    "Α",
                    composed = mapOf("΄" to "ά"),
                    composedShifted = mapOf("΄" to "Ά"),
                ),
                "α",
            ),
            KeySpec(
                KeyDef.Char(
                    "ι",
                    "Ι",
                    composed = mapOf("΄" to "ί", "¨" to "ϊ"),
                    composedShifted = mapOf("΄" to "Ί", "¨" to "Ϊ"),
                ),
                "ι",
            ),
            KeySpec(KeyDef.Char("ψ", "Ψ", latin = "c"), "ψ"),
            KeySpec(KeyDef.Char(" ", " "), ""),
            KeySpec(KeyDef.Special(KeyCode.BACKSPACE), "⌫"),
            KeySpec(KeyDef.Special(KeyCode.ENTER), "Enter"),
            KeySpec(KeyDef.Modifier(ModifierKind.SHIFT), "⇧"),
            KeySpec(KeyDef.Modifier(ModifierKind.CTRL), "Ctrl"),
            KeySpec(KeyDef.LayoutSwitch("@language"), "🌐"),
        )
    }

    private val accented =
        KeySpec(
            KeyDef.Char(
                "e",
                "E",
                listOf(KeyDef.Char("é", "É"), KeyDef.Char("è", "È"), KeyDef.Char("ê", "Ê")),
            ),
            "e",
        )

    @Test
    fun `a fresh keyboard types the key under the touch`() {
        tapAt(leftEdge("d") - 10f, centre("d").second)
        assertEquals(listOf(Text("s")), sink.emitted)
    }

    @Test
    fun `after taps that land low and left the keyboard shifts touches up and right`() {
        learnOffset(-30f, 30f)
        tapAt(leftEdge("d") - 10f, centre("d").second)
        assertEquals(listOf(Text("d")), sink.emitted)
    }

    @Test
    fun `a learned offset carries over to a new engine sharing the bias`() {
        val bias = TouchBias()
        engine = KeyboardEngine(geometry, LONG_PRESS_MS, bias)
        learnOffset(-30f, 30f)
        engine = KeyboardEngine(geometry, LONG_PRESS_MS, bias)
        tapAt(leftEdge("d") - 10f, centre("d").second)
        assertEquals(listOf(Text("d")), sink.emitted)
    }

    @Test
    fun `taps that slide onto another key teach nothing`() {
        repeat(100) {
            val (x, y) = centre("f")
            engine.onPointer(0, x, y, PointerAction.DOWN, now, sink)
            val (gx, gy) = centre("g")
            engine.onPointer(0, gx, gy, PointerAction.MOVE, now, sink)
            engine.onPointer(0, gx, gy, PointerAction.UP, now, sink)
        }
        sink.emitted.clear()
        tapAt(leftEdge("d") - 10f, centre("d").second)
        assertEquals(listOf(Text("s")), sink.emitted)
    }

    @Test
    fun `taps on the space bar teach nothing`() {
        val space =
            (0 until geometry.keyCount).first { geometry.spec(it).def == KeyDef.Char(" ", " ") }
        val r = geometry.rects
        val y = (r[space * 4 + 1] + r[space * 4 + 3]) / 2f
        repeat(100) { tapAt(r[space * 4] + 5f, y + 50f) }
        sink.emitted.clear()
        tapAt(leftEdge("d") - 10f, centre("d").second)
        assertEquals(listOf(Text("s")), sink.emitted)
    }

    @Test
    fun `rolled keys teach the offset too`() {
        repeat(100) {
            val (fx, fy) = centre("f")
            val (jx, jy) = centre("j")
            engine.onPointer(0, fx - 30f, fy + 30f, PointerAction.DOWN, now, sink)
            engine.onPointer(1, jx - 30f, jy + 30f, PointerAction.DOWN, now, sink)
            engine.onPointer(0, fx - 30f, fy + 30f, PointerAction.UP, now, sink)
            engine.onPointer(1, jx - 30f, jy + 30f, PointerAction.UP, now, sink)
        }
        sink.emitted.clear()
        tapAt(leftEdge("d") - 10f, centre("d").second)
        assertEquals(listOf(Text("d")), sink.emitted)
    }

    private fun learnOffset(dx: Float, dy: Float) {
        repeat(100) {
            for (label in listOf("f", "g", "h", "j")) {
                val (x, y) = centre(label)
                tapAt(x + dx, y + dy)
            }
        }
        sink.emitted.clear()
    }

    private fun tapAt(x: Float, y: Float) {
        engine.onPointer(0, x, y, PointerAction.DOWN, now, sink)
        engine.onPointer(0, x, y, PointerAction.UP, now, sink)
    }

    private fun leftEdge(label: String): Float = geometry.rects[indexOf(label) * 4]

    private fun char(c: String): KeySpec = KeySpec(KeyDef.Char(c, c.uppercase()), c)

    private fun manyAccents(n: Int): KeySpec =
        KeySpec(KeyDef.Char("a", "A", List(n) { KeyDef.Char("a$it", "A$it") }), "a")

    private fun useWideRow(key: KeySpec) {
        lastLayout = Layout("test", "test", listOf(Row(listOf(char("x"), key, char("y")))))
        geometry = KeyboardGeometry(lastLayout, 1080, 120)
        engine = KeyboardEngine(geometry, LONG_PRESS_MS)
    }

    private fun useRow(vararg keys: KeySpec) {
        lastLayout = Layout("test", "test", listOf(Row(keys.toList())))
        geometry = KeyboardGeometry(lastLayout, 400, 120)
        engine = KeyboardEngine(geometry, LONG_PRESS_MS)
    }

    private fun tap(label: String, pointer: Int = 0) {
        down(label, pointer)
        up(label, pointer)
    }

    private fun down(label: String, pointer: Int) {
        val (x, y) = centre(label)
        engine.onPointer(pointer, x, y, PointerAction.DOWN, now, sink)
    }

    private fun up(label: String, pointer: Int) {
        val (x, y) = centre(label)
        engine.onPointer(pointer, x, y, PointerAction.UP, now, sink)
    }

    private fun move(label: String, pointer: Int) {
        val (x, y) = centre(label)
        engine.onPointer(pointer, x, y, PointerAction.MOVE, now, sink)
    }

    private fun slideToAlternate(alternate: Int) {
        val popup = engine.popup
        val row = alternate / popup.columns
        val cell = (0 until popup.columns).first { popup.alternateAt(row, it) == alternate }
        val x = popup.left + (cell + 0.5f) * popup.cellWidth
        val y = popup.rowTop(row) + popup.cellHeight / 2f
        engine.onPointer(0, x, y, PointerAction.MOVE, now, sink)
        engine.onPointer(0, x, y, PointerAction.UP, now, sink)
    }

    private fun useDeadTilde() {
        val alternates = listOf(KeyDef.Char("~", "~"), KeyDef.Char("`", "`"), KeyDef.Char("ˇ", "ˇ"))
        val dead = KeySpec(KeyDef.Dead("ˇ", "~", latin = "`", alternates = alternates), "ˇ")
        val row = Row(listOf(dead, KeySpec(KeyDef.Char("a", "A"), "a")))
        geometry = KeyboardGeometry(Layout("test", "test", listOf(row, row)), 1080, 120)
        engine = KeyboardEngine(geometry, LONG_PRESS_MS)
    }

    private fun tick(time: Long) {
        now = time
        engine.onTick(now, sink)
    }

    private fun cancel(pointer: Int) {
        engine.onPointer(pointer, 0f, 0f, PointerAction.CANCEL, now, sink)
    }

    private fun indexOf(label: String): Int =
        (0 until geometry.keyCount).first { geometry.spec(it).label == label }

    private fun centre(label: String): Pair<Float, Float> {
        val i = indexOf(label) * 4
        val r = geometry.rects
        return (r[i] + r[i + 2]) / 2f to (r[i + 1] + r[i + 3]) / 2f
    }

    private companion object {
        const val LONG_PRESS_MS = 300L
    }
}
