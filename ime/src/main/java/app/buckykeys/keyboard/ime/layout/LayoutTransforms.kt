package app.buckykeys.keyboard.ime.layout

public fun Layout.withoutLanguageKey(): Layout = withoutSwitchKey(BuiltInLayouts.NEXT_LANGUAGE)

public fun Layout.withoutSwitchKey(targetId: String): Layout =
    copy(
        rows =
            rows.mapNotNull { row ->
                val removed = row.keys.filter { it.switchesTo(targetId) }
                if (removed.isEmpty()) return@mapNotNull row
                val kept = row.keys.filter { !it.switchesTo(targetId) }
                val widest = kept.maxByOrNull { it.width } ?: return@mapNotNull null
                val freed = removed.sumOf { it.width.toDouble() }.toFloat()
                row.copy(
                    keys =
                        kept.map { if (it === widest) it.copy(width = it.width + freed) else it },
                )
            },
    )

private fun KeySpec.switchesTo(targetId: String): Boolean =
    (def as? KeyDef.LayoutSwitch)?.targetId == targetId

public fun Layout.withSwitchTarget(from: String, to: String): Layout =
    copy(
        rows =
            rows.map { row ->
                row.copy(
                    keys =
                        row.keys.map {
                            if (it.switchesTo(from)) it.copy(def = KeyDef.LayoutSwitch(to)) else it
                        },
                )
            },
    )

public fun Layout.withCompactKey(): Layout =
    copy(
        rows =
            rows.map { row ->
                val spaceIndex = row.keys.indexOfFirst { it.isSpace() }
                if (spaceIndex < 0 || row.keys[spaceIndex].width <= COMPACT_KEY_WIDTH) {
                    return@map row
                }
                val space = row.keys[spaceIndex]
                val compactKey =
                    KeySpec(
                        KeyDef.LayoutSwitch(BuiltInLayouts.COMPACT_LAYOUT),
                        DefaultLabels.of(KeyDef.LayoutSwitch(BuiltInLayouts.COMPACT_LAYOUT)),
                        COMPACT_KEY_WIDTH,
                    )
                row.copy(
                    keys =
                        row.keys.take(spaceIndex) +
                            compactKey +
                            space.copy(width = space.width - COMPACT_KEY_WIDTH) +
                            row.keys.drop(spaceIndex + 1),
                )
            },
    )

private fun KeySpec.isSpace(): Boolean = def is KeyDef.Char && def.primary == " "

private const val COMPACT_KEY_WIDTH = 1f
