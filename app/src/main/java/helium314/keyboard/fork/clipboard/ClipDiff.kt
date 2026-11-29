// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.clipboard

/** One RecyclerView notification, in the order it has to be sent. */
sealed interface ListOp {
    data class Remove(val at: Int) : ListOp
    data class Insert(val at: Int) : ListOp
    data class Move(val from: Int, val to: Int) : ListOp
}

/**
 * Fork: turns the clip list the panel shows into the one it should show, as RecyclerView
 * notifications. Applied one after the other, the ops turn [old] into [new] exactly. Ids are unique.
 */
object ClipDiff {
    /** [moved] is the clip that just changed place (pinned, or copied again), so it gets one move instead of its neighbours. */
    fun diff(old: List<Long>, new: List<Long>, moved: Long? = null): List<ListOp> {
        val ops = mutableListOf<ListOp>()
        val list = old.toMutableList()
        val keep = new.toHashSet()
        // removals from the back, so the positions before them stay valid
        for (i in list.indices.reversed()) if (list[i] !in keep) {
            list.removeAt(i)
            ops += ListOp.Remove(i)
        }
        if (moved != null && moved in list) {
            val present = list.toHashSet()
            val to = new.filter { it in present }.indexOf(moved)
            val from = list.indexOf(moved)
            if (from != to) {
                list.add(to, list.removeAt(from))
                ops += ListOp.Move(from, to)
            }
        }
        // the start of list now matches new up to i, so anything still out of place comes from further down
        for (i in new.indices) {
            if (i < list.size && list[i] == new[i]) continue
            val from = list.indexOf(new[i])
            if (from >= 0) {
                list.add(i, list.removeAt(from))
                ops += ListOp.Move(from, i)
            } else {
                list.add(i, new[i])
                ops += ListOp.Insert(i)
            }
        }
        return ops
    }

    /** Applies [ops] to [list], for tests and to check a diff. */
    fun apply(list: List<Long>, new: List<Long>, ops: List<ListOp>): List<Long> {
        val result = list.toMutableList()
        for (op in ops) when (op) {
            is ListOp.Remove -> result.removeAt(op.at)
            is ListOp.Insert -> result.add(op.at, new[op.at])
            is ListOp.Move -> result.add(op.to, result.removeAt(op.from))
        }
        return result
    }
}
