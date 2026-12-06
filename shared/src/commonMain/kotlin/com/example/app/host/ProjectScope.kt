package com.example.app.host

import com.example.app.data.ActivityDto
import com.example.app.data.ActivitySummaryDto
import com.example.app.data.InboxItemDto
import com.example.app.data.RunBoardDto

/*
 * «Все проекты» or one project: how every project-bound list narrows itself.
 *
 * The server answers with everything the person may see, and each row names its project, so the
 * narrowing is done here rather than asked of the server — one place, and the counters on the
 * menu, Home and the inbox's tabs all come out of the same rule instead of three of them.
 *
 * A row with no project (a note about the server itself — `server.updated`) belongs to «Все
 * проекты» only: it is about the installation, and showing it under one project would be a lie.
 */

/** Whether a row of [projectId] shows while [scope] is selected. Null scope — everything. */
fun inScope(scope: String?, projectId: String?): Boolean = scope == null || projectId == scope

/** What waits on a person, as the selected project sees it; the counters follow the rows. */
fun ActivitySummaryDto.scoped(scope: String?): ActivitySummaryDto {
    if (scope == null) return this
    val mine = items.filter { it.projectId == scope }
    return copy(
        items = mine,
        interactions = interactions.filter { it.projectId == scope },
        proposals = proposals.filter { it.projectId == scope },
        heldRuns = heldRuns.filter { it.projectId == scope },
        // Blocking rows only: a reminder is shown but never counted (see the inbox's rules).
        actionableCount = mine.count { it.isBlocking },
        // A hidden row is a project's too; the count of them cannot be narrowed from here, so it is dropped.
        dismissedCount = 0,
    )
}

/** A blocking row holds something and cannot be dismissed by reading it; it is what the counters count. */
val InboxItemDto.isBlocking: Boolean get() = !dismissible && dismissedAt == null

/** The count the context switcher shows beside a project: what waits on the person there. */
fun ActivitySummaryDto.waitingIn(projectId: String): Int = items.count { it.projectId == projectId && it.isBlocking }

fun List<InboxItemDto>.scoped(scope: String?): List<InboxItemDto> =
    if (scope == null) this else filter { it.projectId == scope }

@JvmName("scopedActivities")
fun List<ActivityDto>.scoped(scope: String?): List<ActivityDto> =
    if (scope == null) this else filter { it.projectId == scope }

fun RunBoardDto.scoped(scope: String?): RunBoardDto =
    if (scope == null) this else copy(
        active = active.filter { it.projectId == scope },
        recent = recent.filter { it.projectId == scope },
    )
