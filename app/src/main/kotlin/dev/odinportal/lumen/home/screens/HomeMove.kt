package dev.odinportal.lumen.home.screens

/**
 * A card or a game being moved along Spotlight's row (Selene's Move, `HomeNav.cs` MoveCard / MoveGame): Left / Right swap
 * it with its neighbour, A (or Y) drops it there, B puts the row back as it was. [order] holds card keys for a card and game
 * ids for a game; nothing is saved until the drop.
 */
class RowMove private constructor(
    /** The moving card's key or game's id. */
    val id: String,
    val isCard: Boolean,
    val startOrder: List<String>,
    val order: List<String>,
) {
    val startIndex: Int get() = startOrder.indexOf(id)
    val index: Int get() = order.indexOf(id)

    /** The focus key of what moves. */
    val focusKey: String get() = if (isCard) HomeKeys.card(id) else HomeKeys.tile(id)

    /** One place along ([step] +1 right, -1 left), or null at either end. */
    fun step(step: Int): RowMove? {
        val from = index
        val to = from + step
        if (from < 0 || to !in order.indices) return null
        val next = order.toMutableList()
        next[from] = next[to]
        next[to] = id
        return RowMove(id, isCard, startOrder, next)
    }

    /** [items] (keyed by [keyOf]) in this move's order; anything the move doesn't know (the row changed under it) after. */
    fun <T> arrange(items: List<T>, keyOf: (T) -> String): List<T> {
        val place = HashMap<String, Int>(order.size * 2).apply { order.forEachIndexed { i, key -> put(key, i) } }
        return items.sortedBy { place[keyOf(it)] ?: Int.MAX_VALUE }
    }

    companion object {
        fun card(key: String, row: List<String>): RowMove? = if (key in row) RowMove(key, true, row, row) else null
        fun game(id: String, row: List<String>): RowMove? = if (id in row) RowMove(id, false, row, row) else null
    }
}

/**
 * [shown] (in the shipped order) in the order the player moved them to ([saved], card keys). A card not in [saved] (switched
 * on since, or new) goes back in after the card it follows as shipped, as Selene's `RefreshCards` does.
 */
fun orderedCards(shown: List<SpotlightCard>, saved: List<String>): List<SpotlightCard> {
    if (saved.isEmpty()) return shown
    val result = saved.mapNotNull { key -> shown.firstOrNull { it.key == key } }.distinct().toMutableList()
    shown.forEachIndexed { i, card ->
        if (card in result) return@forEachIndexed
        val after = shown.subList(0, i).lastOrNull { it in result }
        result.add(if (after == null) 0 else result.indexOf(after) + 1, card)
    }
    return result
}

/** The cards' order to keep after a drop: the row's cards as they stand, then any saved card not shown now (switched off). */
fun savedCardOrder(row: List<String>, saved: List<String>): List<String> = row + saved.filter { it !in row }

/**
 * Selene's MoveGame pins every game from the start of the row up to the farther of the moved game's two places, in the
 * order now shown; pins the row didn't show (a hidden game) keep their order after them.
 */
fun movedPins(move: RowMove, saved: List<String>): List<String> {
    val prefix = move.order.subList(0, maxOf(move.startIndex, move.index) + 1)
    return prefix + saved.filter { it !in prefix }
}

/** [games] with the pinned ones ([pins], ids) first in their pinned order; the rest keep their order. */
fun <T> pinnedFirst(games: List<T>, pins: List<String>, idOf: (T) -> String): List<T> {
    if (pins.isEmpty()) return games
    val place = HashMap<String, Int>(pins.size * 2).apply { pins.forEachIndexed { i, id -> putIfAbsent(id, i) } }
    val (pinned, rest) = games.partition { idOf(it) in place }
    return pinned.sortedBy { place.getValue(idOf(it)) } + rest
}
