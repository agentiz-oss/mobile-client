package com.example.app.workers

import com.example.app.data.WorkerDto

/** Only active workers that are currently talking to the server belong in the default fleet view. */
fun isInactiveWorker(worker: WorkerDto): Boolean =
    worker.status != "active" || worker.contactState != "online"

/**
 * "This machine will take no job of this kind right now" — any harness on it is logged out.
 *
 * Read from the server's own per-harness state rather than re-derived from percentages or from the
 * contact state: a logged-out worker keeps polling and keeps looking alive, which is the whole
 * reason this is a separate thing to show.
 */
val WorkerDto.needsLogin: Boolean
    get() = harnesses.any { it.authState == "expired" }

/**
 * A machine somebody has to look at: it is switched on for work and either cannot log in or has
 * stopped answering at all. These are the two states the menu mark counts, so what the mark says
 * and what this screen shows cannot come apart.
 *
 * `never_contacted` is deliberately not one of them — a worker that has never connected is an
 * unfinished setup, not a breakage.
 */
fun isBrokenWorker(worker: WorkerDto): Boolean =
    worker.status == "active" && (worker.contactState == "offline" || worker.needsLogin)

/**
 * The two lists the workers tab is made of.
 *
 * "Inactive" means nobody expects work from it — paused, revoked, never connected — and is folded
 * away by default. A machine that is *supposed* to be working and is not is the opposite of that
 * and stays in the default list: hiding it behind a toggle is how a broken fleet looks like an
 * empty one. Broken ones come first — the list is otherwise in the server's order, and the one row
 * a person opened this screen for must not be the last one.
 */
internal class Fleet(val visible: List<WorkerDto>, val hidden: List<WorkerDto>)

internal fun fleetOf(workers: List<WorkerDto>, showInactive: Boolean): Fleet {
    val hidden = workers.filter { isInactiveWorker(it) && !isBrokenWorker(it) }
    val visible = (if (showInactive) workers else workers - hidden.toSet()).sortedBy { !isBrokenWorker(it) }
    return Fleet(visible, hidden)
}
