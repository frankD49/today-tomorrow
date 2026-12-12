package com.kosd.today.data

import androidx.room.withTransaction
import com.kosd.today.domain.DayRules
import com.kosd.today.domain.PlannerRules
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class DayToken(val planId: String, val localDate: String)
data class TodayState(
    val loaded: Boolean = false,
    val date: LocalDate = LocalDate.now(),
    val plan: DailyPlan? = null,
    val blocks: List<ActivityBlock> = emptyList(),
    val closure: DailyClosure? = null,
    val tomorrow: DailyPlan? = null,
    val tomorrowBlocks: List<ActivityBlock> = emptyList()
) {
    val closed get() = closure?.localDate == date.toString()
    val previousScore get() = DayRules.previousScore(closure?.localDate, closure?.selfAssessmentPercent, date)
    val token get() = plan?.let { DayToken(it.id, it.localDate) }
    val tomorrowToken get() = tomorrow?.let { DayToken(it.id, it.localDate) }
}

interface DayAlerts {
    suspend fun reconcile(state: TodayState)
    fun transition(token: DayToken, block: ActivityBlock)
}

data class ReplanPreview(
    val moves: List<Pair<ActivityBlock, Int>>,
    val unscheduled: List<ActivityBlock>
)

data class FreeFitPreview(
    val placements: List<Pair<ActivityBlock, Int>>,
    val remaining: List<ActivityBlock>
)

class TodayRepository(
    private val database: TodayDatabase,
    private val clock: Clock? = null,
    private val alerts: DayAlerts? = null
) {
    private val dao = database.todayDao()
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(TodayState())
    val state = mutableState.asStateFlow()
    private val mutableHistory = MutableStateFlow<List<ClosureRecord>>(emptyList())
    val history = mutableHistory.asStateFlow()
    private fun date() = LocalDate.now(clock ?: Clock.systemDefaultZone())
    private fun minute() = LocalTime.now(clock ?: Clock.systemDefaultZone()).let { it.hour * 60 + it.minute }

    /** Called inside every transaction, including notification and alarm entry points. */
    private suspend fun expire() {
        val today = date()
        dao.clearPlansBefore(today.toString())
        dao.clearPlansAfter(today.plusDays(1).toString())
        dao.closure()?.let {
            val closureDate = LocalDate.parse(it.localDate)
            if (closureDate < today.minusDays(1) || closureDate > today) dao.clearClosure()
        }
    }

    private suspend fun publish() {
        val today = date()
        val todayPlan = dao.plan(today.toString())
        val tomorrowPlan = dao.plan(today.plusDays(1).toString())
        val snapshot = TodayState(true, today, todayPlan,
            todayPlan?.let { dao.blocks(it.id) } ?: emptyList(), dao.closure(),
            tomorrowPlan, tomorrowPlan?.let { dao.blocks(it.id) } ?: emptyList())
        mutableState.value = snapshot
        mutableHistory.value = dao.history()
        // The transaction is committed before touching AlarmManager / NotificationManager.
        alerts?.reconcile(snapshot)
    }

    suspend fun refresh() = mutex.withLock {
        database.withTransaction { expire() }
        publish()
    }

    suspend fun begin(): DayToken? = mutex.withLock {
        database.withTransaction {
            expire()
            if (dao.closure()?.localDate != date().toString() && dao.plan(date().toString()) == null) {
                dao.putPlan(DailyPlan(UUID.randomUUID().toString(), date().toString()))
            }
        }
        publish()
        mutableState.value.token
    }

    /** Opens (or first creates) tomorrow's plan. Works even after today is closed. */
    suspend fun beginTomorrow(): DayToken? = mutex.withLock {
        database.withTransaction {
            expire()
            val tomorrow = date().plusDays(1).toString()
            if (dao.plan(tomorrow) == null) {
                dao.putPlan(DailyPlan(UUID.randomUUID().toString(), tomorrow))
            }
        }
        publish()
        mutableState.value.tomorrowToken
    }

    /** A token stays valid while its day is today or tomorrow; today's token dies with its closure. */
    private suspend fun current(token: DayToken): DailyPlan? {
        val target = runCatching { LocalDate.parse(token.localDate) }.getOrNull() ?: return null
        if (!DayRules.isPlannableDate(target, date())) return null
        val plan = dao.plan(token.localDate) ?: return null
        if (!DayRules.isCurrent(plan.id, plan.localDate, token.planId, token.localDate, target)) return null
        if (target == date() && dao.closure()?.localDate == date().toString()) return null
        return plan
    }

    private suspend fun change(token: DayToken, block: suspend (DailyPlan) -> String?): String? = mutex.withLock {
        val result = database.withTransaction {
            expire()
            val plan = current(token)
            if (plan == null) "This plan is no longer available." else block(plan)
        }
        publish()
        result
    }

    suspend fun draft(token: DayToken, text: String) = change(token) {
        dao.updatePlan(it.copy(draft = text)); null
    }

    suspend fun add(token: DayToken, title: String, start: Int, duration: Int, fixed: Boolean): Pair<String?, ActivityBlock?> {
        var created: ActivityBlock? = null
        val error = change(token) {
            when {
                title.isBlank() -> "Enter an activity name."
                start !in 0..1439 || duration !in 1..1440 || start + duration > 1440 -> "The activity must fit inside the day."
                it.active && it.localDate == date().toString() && start < minute() -> "Choose a time remaining today."
                dao.blocks(it.id).any { b -> b.state == "PLANNED" && start < b.endMinute && start + duration > b.startMinute } -> "That time is already occupied."
                else -> {
                    val block = ActivityBlock(UUID.randomUUID().toString(), it.id, title.trim(), start, duration, fixed)
                    dao.putBlock(block)
                    created = block
                    null
                }
            }
        }
        return error to created
    }

    suspend fun addDraft(token: DayToken, tomorrowStart: Int = 0) = change(token) { plan ->
        val titles = plan.draft.lines().map(String::trim).filter(String::isNotEmpty)
        if (titles.isEmpty()) return@change "Enter an activity first."
        val occupied = dao.blocks(plan.id).filter { it.state == "PLANNED" }
            .map { it.startMinute until it.endMinute }.toMutableList()
        // Today packs after now; tomorrow's draft packs from that day's chosen start.
        val earliest = if (plan.localDate == date().toString()) minute() + 1 else tomorrowStart.coerceIn(0, 1439)
        val additions = mutableListOf<ActivityBlock>()
        for (title in titles) {
            val start = DayRules.firstSlot(earliest, 30, occupied)
                ?: return@change "No free slot left in the day. Try shorter activities with Add activity."
            additions += ActivityBlock(UUID.randomUUID().toString(), plan.id, title, start, 30, false)
            occupied += start until start + 30
        }
        additions.forEach { dao.putBlock(it) }
        dao.updatePlan(plan.copy(draft = ""))
        null
    }

    suspend fun activate(token: DayToken) = change(token) {
        when {
            it.localDate != date().toString() -> "Tomorrow starts on its own — review it in the morning."
            dao.blocks(it.id).isEmpty() -> "Add at least one activity."
            else -> {
                dao.updatePlan(it.copy(active = true, draft = "")); null
            }
        }
    }

    suspend fun setState(token: DayToken, id: String, state: String) = change(token) {
        require(state in setOf("PLANNED", "COMPLETED", "UNFINISHED"))
        dao.blocks(it.id).find { b -> b.id == id }?.let { b -> dao.putBlock(b.copy(state = state)) }
        null
    }

    suspend fun remove(token: DayToken, id: String) = change(token) {
        dao.deleteBlock(id); null
    }

    suspend fun restore(token: DayToken, block: ActivityBlock) = change(token) {
        dao.putBlock(block); null
    }

    suspend fun close(token: DayToken, mood: Int? = null) = change(token) {
        if (it.localDate != date().toString()) return@change "Only today can be closed."
        val blocks = dao.blocks(it.id)
        val percent = PlannerRules.completion(blocks.count { block -> block.state == "COMPLETED" }, blocks.size)
        val record = it.localDate
        // Both writes participate in change()'s single Room transaction.
        dao.putClosure(DailyClosure(localDate = record, selfAssessmentPercent = percent, mood = mood))
        dao.putRecord(ClosureRecord(localDate = record, percent = percent, mood = mood))
        dao.clearPlan(record) // FK cascade clears this day's blocks; a drafted tomorrow survives.
        null
    }

    suspend fun reopen(token: DayToken, plan: DailyPlan, blocks: List<ActivityBlock>): String? = mutex.withLock {
        val result = database.withTransaction {
            expire()
            if (dao.closure()?.localDate != date().toString()) "Today is not closed." else {
                dao.deleteRecord(date().toString())
                dao.clearClosure()
                dao.putPlan(plan.copy(active = true, draft = ""))
                blocks.forEach { dao.putBlock(it) }
                null
            }
        }
        publish()
        result
    }

    /** Copies today's UNFINISHED/UNSCHEDULED blocks into tomorrow at caller-chosen starts. */
    suspend fun carryOver(tomorrowToken: DayToken, items: List<Pair<String, Int>>) = change(tomorrowToken) { tomorrow ->
        val wanted = items.toMap()
        val source = dao.plan(date().toString())?.let { dao.blocks(it.id) }.orEmpty()
            .filter { it.id in wanted && it.state in setOf("UNFINISHED", "UNSCHEDULED") }
        if (source.isEmpty()) return@change "Nothing to carry over."
        val existing = dao.blocks(tomorrow.id)
        val occupied = existing.filter { it.state == "PLANNED" }
            .map { it.startMinute until it.endMinute }.toMutableList()
        // Validate every placement before writing anything, so a clash never half-carries.
        val copies = mutableListOf<Pair<ActivityBlock, ActivityBlock>>()
        for (block in source) {
            if (existing.any { it.title.equals(block.title, ignoreCase = true) } ||
                copies.any { it.second.title.equals(block.title, ignoreCase = true) }) continue
            val start = wanted.getValue(block.id)
            if (start !in 0..1439 || start + block.durationMinutes > 1440) return@change "The activity must fit inside the day."
            if (occupied.any { start <= it.last && start + block.durationMinutes > it.first }) {
                return@change "\"${block.title}\" clashes with another activity tomorrow."
            }
            copies += block to block.copy(id = UUID.randomUUID().toString(), planId = tomorrow.id,
                startMinute = start, state = "PLANNED", externalId = null)
            occupied += start until start + block.durationMinutes
        }
        if (copies.isEmpty()) return@change "Those activities are already in tomorrow's plan."
        for ((origin, copy) in copies) {
            dao.putBlock(copy)
            dao.checklistItems(origin.id).forEach {
                dao.putChecklistItem(ChecklistItem(blockId = copy.id, name = it.name, checked = it.checked, position = it.position))
            }
        }
        null
    }

    suspend fun reschedule(token: DayToken, id: String, remainingMinutes: Int) = change(token) {
        val blocks = dao.blocks(it.id)
        val activity = blocks.find { b -> b.id == id } ?: return@change "Activity no longer available."
        if (remainingMinutes <= 0) return@change "Enter a positive number of minutes."
        val occupied = blocks.filter { b -> b.id != id && b.state == "PLANNED" }
            .map { b -> b.startMinute until b.endMinute }
        val earliest = if (it.localDate == date().toString()) minute() + 1 else 0
        val slot = DayRules.firstSlot(earliest, remainingMinutes, occupied)
        if (slot == null) "No free slot left in the day" else {
            dao.putBlock(activity.copy(startMinute = slot, durationMinutes = remainingMinutes, state = "PLANNED"))
            null
        }
    }

    /** Packs every not-yet-started flexible block into the earliest free slots after now. */
    suspend fun replanPreview(): ReplanPreview = mutex.withLock {
        database.withTransaction { expire() }
        val nowMinute = minute()
        val blocks = dao.plan(date().toString())?.let { dao.blocks(it.id) }.orEmpty()
            .filter { it.state == "PLANNED" }
        // Fixed appointments and already-running/past blocks keep their time and stay obstacles.
        val occupied = blocks.filter { it.fixed || it.startMinute < nowMinute }
            .map { it.startMinute until it.endMinute }.toMutableList()
        val flexible = blocks.filter { !it.fixed && it.startMinute >= nowMinute }
            .sortedBy { it.startMinute }
        val moves = mutableListOf<Pair<ActivityBlock, Int>>()
        val unscheduled = mutableListOf<ActivityBlock>()
        for (block in flexible) {
            val slot = DayRules.firstSlot(nowMinute + 1, block.durationMinutes, occupied)
            if (slot == null) unscheduled += block
            else {
                moves += block to slot
                occupied += slot until slot + block.durationMinutes
            }
        }
        publish()
        ReplanPreview(moves, unscheduled)
    }

    /** Tries to slot UNSCHEDULED blocks into the day's remaining free gaps, moving nothing else. */
    suspend fun unscheduledFitPreview(): FreeFitPreview = mutex.withLock {
        database.withTransaction { expire() }
        val nowMinute = minute()
        val todayBlocks = dao.plan(date().toString())?.let { dao.blocks(it.id) }.orEmpty()
        val occupied = todayBlocks.filter { it.state == "PLANNED" }
            .map { it.startMinute until it.endMinute }.toMutableList()
        val placements = mutableListOf<Pair<ActivityBlock, Int>>()
        val remaining = mutableListOf<ActivityBlock>()
        for (block in todayBlocks.filter { it.state == "UNSCHEDULED" }.sortedBy { it.startMinute }) {
            val slot = DayRules.firstSlot(nowMinute + 1, block.durationMinutes, occupied)
            if (slot == null) remaining += block
            else {
                placements += block to slot
                occupied += slot until slot + block.durationMinutes
            }
        }
        publish()
        FreeFitPreview(placements, remaining)
    }

    /** Applies a confirmed replan; moved blocks get new starts, the rest become UNSCHEDULED. */
    suspend fun applyReplan(token: DayToken, moves: List<Pair<String, Int>>, unscheduledIds: List<String>): String? = change(token) {
        if (it.localDate != date().toString()) return@change "Replan only applies to today."
        val blocks = dao.blocks(it.id)
        val moveMap = moves.toMap()
        val unplaced = unscheduledIds.toSet()
        val updated = blocks.map { block ->
            when {
                block.id in moveMap -> block.copy(startMinute = moveMap.getValue(block.id), state = "PLANNED")
                block.id in unplaced -> block.copy(state = "UNSCHEDULED")
                else -> block
            }
        }
        val planned = updated.filter { it.state == "PLANNED" }.sortedBy { it.startMinute }
        if (planned.zipWithNext().any { (a, b) -> a.endMinute > b.startMinute }) {
            "Schedule changed — try replan again."
        } else {
            val before = blocks.associateBy { it.id }
            updated.filter { it != before[it.id] }.forEach { dao.putBlock(it) }
            null
        }
    }

    /** Extends a running/planned block by extraMinutes if it doesn't collide with other planned work. */
    suspend fun extend(token: DayToken, id: String, extraMinutes: Int) = change(token) {
        val blocks = dao.blocks(it.id)
        val activity = blocks.find { b -> b.id == id } ?: return@change "Activity no longer available."
        val newDuration = activity.durationMinutes + extraMinutes
        if (extraMinutes <= 0 || activity.startMinute + newDuration > 1440) return@change "Not enough time left today."
        val clash = blocks.firstOrNull { b -> b.id != id && b.state == "PLANNED" &&
            activity.startMinute < b.endMinute && activity.startMinute + newDuration > b.startMinute }
        if (clash != null) {
            val hhmm = "%02d:%02d".format(clash.startMinute / 60, clash.startMinute % 60)
            "${clash.title} stays at $hhmm — review on phone."
        } else {
            dao.putBlock(activity.copy(durationMinutes = newDuration, state = "PLANNED")); null
        }
    }

    suspend fun checklistItems(blockId: String): List<Pair<String, Boolean>> =
        dao.checklistItems(blockId).map { it.name to it.checked }

    suspend fun saveChecklistItems(blockId: String, items: List<Pair<String, Boolean>>) {
        mutex.withLock {
            database.withTransaction {
                dao.clearChecklist(blockId)
                items.forEachIndexed { index, (name, checked) ->
                    dao.putChecklistItem(ChecklistItem(blockId = blockId, name = name, checked = checked, position = index))
                }
            }
        }
    }

    suspend fun deliverTransition(token: DayToken, blockId: String, boundary: Int) = mutex.withLock {
        val block = database.withTransaction {
            expire()
            val plan = current(token)
            if (plan?.active != true || plan.localDate != date().toString()) null else dao.blocks(plan.id).find {
                it.id == blockId && it.state == "PLANNED" &&
                    boundary in listOf(it.startMinute, it.endMinute) && minute() >= boundary
            }
        }
        publish()
        if (block != null) alerts?.transition(token, block)
    }
}
