// Settings › Recently Deleted: how long deleted purchases and subscriptions are kept, and emptying it.
package com.jlees.mibudget.ui.settings

import androidx.compose.ui.draw.alpha
import com.jlees.mibudget.data.KeepDeleted
import com.jlees.mibudget.ui.common.Sym

fun recentlyDeletedSection(c: SettingsCtx): SettingsSection {
    val s = c.s
    return SettingsSection("deleted", "Recently Deleted", Sym.RestoreFromTrash, "How deleted things are kept", buildList {
        add(SettingsRow("Recently Deleted", "trash restore undo deleted bin") {
            LinkItem(Sym.RestoreFromTrash, "Recently Deleted", if (c.trashCount == 0) "Nothing deleted" else "${com.jlees.mibudget.domain.plural(c.trashCount, "item")}", onClick = c.openRecentlyDeleted)
        })
        add(SettingsRow("Keep Deleted Items", "days week month trash how long") {
            ChoiceItem(Sym.Schedule, "Keep Deleted Items", "How long deleted things stay in Recently Deleted", KeepDeleted.entries.map { it to it.label }, s.keepDeleted) { v -> c.chooseKeepDeleted(v) }
        })
        // shown either way; with nothing in it, faded and doing nothing (mi.'s disabled look)
        add(SettingsRow("Empty Recently Deleted", "clear trash delete forever") {
            val empty = c.trashCount == 0
            androidx.compose.foundation.layout.Box(if (empty) androidx.compose.ui.Modifier.alpha(0.38f) else androidx.compose.ui.Modifier) {
                Item(Sym.Delete, "Empty Recently Deleted", if (empty) "Nothing deleted" else "Delete everything in it for good", danger = true, onClick = if (empty) null else c.askEmptyTrash)
            }
        })
    })
}
