package io.github.jeroenzzx.salustua

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** The sports to make a plan for. */
val PLANNED = listOf(Sport.RUNNING, Sport.CYCLING, Sport.BIKE, Sport.ROWING, Sport.STRENGTH)

/** Whether a sensor measures the distance, so a step can go by it. */
private val Sport.measured get() = gps || this == Sport.BIKE

/** Names of the plans or routines there are for a sport. */
fun Settings.planNames(sport: Sport): List<String> =
    if (sport == Sport.STRENGTH) routines.map { it.name } else plans.filter { it.sport == sport }.map { it.name }

private fun stepTime(seconds: Int) = durationText(seconds.toLong())

@Composable
private fun Step.lengthText() = seconds?.let(::stepTime) ?: metres?.let { distanceText(it) } ?: stringResource(R.string.until_key)

/** What a step or a plan amounts to, such as "5:00 + 2.4 km". */
@Composable
private fun Plan.totalText() = (
    listOfNotNull(seconds.takeIf { it > 0 }?.let(::stepTime), metres.takeIf { it > 0 }?.let { distanceText(it) }) +
        if (hasOpenSteps) listOf(stringResource(R.string.open_steps)) else emptyList()
    ).joinToString(" + ")

/** One line per block: "6 × Hard 1:00, Easy 1:30". */
@Composable
private fun Block.summary(): String {
    val inside = steps.map { "${stringResource(it.effort.title)} ${it.lengthText()}" }.joinToString(", ")
    return if (times > 1) "$times × ($inside)" else inside
}

@Composable
private fun Goal.summary(): String {
    val what = "$sets × " + if (kg > 0) setText(reps, kg) else "$reps"
    return "$exercise: $what" + rest?.let { " · " + stringResource(R.string.rest_short, stepTime(it)) }.orEmpty()
}

/** The plans of one [sport]. [onOpen] gets the place in the list, or the one after the last for a new one. */
@Composable
fun PlansScreen(sport: Sport, onSport: (Sport) -> Unit, onOpen: (Int) -> Unit, onChallenge: (Move) -> Unit, onUse: () -> Unit) = Page(stringResource(R.string.plans)) {
    val settings = LocalContext.current.app.settings
    Panel {
        Loose { PLANNED.forEach { Chip(stringResource(it.title), it == sport) { onSport(it) } } }
        Text(stringResource(if (sport == Sport.STRENGTH) R.string.routines_note else R.string.plans_note), color = Fold.Quiet)
    }

    fun use(name: String) {
        settings.lastSport = sport
        settings.chosenPlan(sport, name)
        onUse()
    }

    if (sport == Sport.STRENGTH) {
        ChallengeRows(onChallenge)
        var routines by remember { mutableStateOf(settings.routines) }
        routines.withIndex().groupBy { it.value.program }.forEach { (program, days) ->
            Panel(program.ifEmpty { stringResource(R.string.no_program) }) {
                days.forEachIndexed { place, (index, routine) ->
                    if (place > 0) Hairline()
                    PlanRow(
                        routine.name, { use(routine.name) }, { onOpen(index) },
                        if (place == 0) null else ({
                            routines = routines.moved(index, days[place - 1].index)
                            settings.routines = routines
                        }),
                    ) {
                        routine.groups.forEach { group -> Text(group.map { it.summary() }.joinToString("\n+ "), color = Fold.Quiet) }
                    }
                }
            }
        }
        PrimaryButton(stringResource(R.string.new_routine), { onOpen(routines.size) }, Modifier.fillMaxWidth())
    } else {
        var plans by remember { mutableStateOf(settings.plans) }
        val own = plans.withIndex().filter { it.value.sport == sport }
        if (own.isNotEmpty()) Panel {
            own.forEachIndexed { place, (index, plan) ->
                if (place > 0) Hairline()
                PlanRow(
                    plan.name, { use(plan.name) }, { onOpen(index) },
                    if (place == 0) null else ({
                        plans = plans.moved(index, own[place - 1].index)
                        settings.plans = plans
                    }),
                ) {
                    plan.blocks.forEach { Text(it.summary(), color = Fold.Quiet) }
                    Text(stringResource(R.string.together, plan.totalText()), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        PrimaryButton(stringResource(R.string.new_plan), { onOpen(plans.size) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun PlanRow(name: String, onUse: () -> Unit, onChange: () -> Unit, onUp: (() -> Unit)?, about: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (onUp != null) SmallKey("↑", stringResource(R.string.move_up), onUp)
    }
    Column { about() }
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        QuietButton(stringResource(R.string.use_plan), onUse)
        QuietButton(stringResource(R.string.change), onChange)
    }
}

/** The keys under what is being made. */
@Composable
private fun Keep(wrong: Int?, exists: Boolean, onSave: () -> Unit, onDelete: () -> Unit, onDone: () -> Unit) {
    if (wrong != null) Panel { Text(stringResource(wrong), color = Fold.Quiet) }
    PrimaryButton(stringResource(R.string.save), onSave, Modifier.fillMaxWidth(), enabled = wrong == null)
    if (exists) SecondaryButton(stringResource(R.string.delete), onDelete)
    SecondaryButton(stringResource(R.string.cancel), onDone)
}

private val TIMES = listOf(
    10, 15, 20, 30, 40, 45, 60, 75, 90, 105, 120, 150, 180, 210, 240, 300, 360, 420, 480, 600, 720, 900, 1200, 1500, 1800, 2400, 2700, 3600,
    5400, 7200,
)
private val DISTANCES = listOf(
    100, 200, 300, 400, 500, 600, 800, 1000, 1200, 1500, 2000, 2500, 3000, 4000, 5000, 6000, 8000, 10_000, 15_000, 20_000, 30_000, 40_000, 50_000,
)

/** A rail along values that lie further apart as they get bigger. */
@Composable
private fun Values(label: Int, value: Int, all: List<Int>, shown: String, onChange: (Int) -> Unit) {
    val place = all.indexOfLast { it <= value }.coerceAtLeast(0)
    Rail(stringResource(label), place, all.indices, shown) { onChange(all[it.coerceIn(all.indices)]) }
}

/** Makes or changes a plan of steps. What is not saved yet is kept as text, which survives folding the phone. */
@Composable
fun PlanScreen(sport: Sport, index: Int, onDone: () -> Unit) = Page(stringResource(sport.title)) {
    val settings = LocalContext.current.app.settings
    val plans = remember { settings.plans }
    val before = plans.getOrNull(index)
    val usual = stringResource(R.string.usual_plan)
    var text by rememberSaveable { mutableStateOf(listOf(before ?: Plan.intervals("", sport)).asText()) }
    var name by rememberSaveable { mutableStateOf(before?.name ?: usual.takeIf { new -> plans.none { it.sport == sport && it.name == new } }.orEmpty()) }
    // The step that is open: a hundred for each block, and one for each step.
    var open by rememberSaveable { mutableIntStateOf(-1) }
    val blocks = remember(text) { plansFrom(text).first().blocks }

    fun change(new: List<Block>) {
        text = listOf(Plan("", sport, new)).asText()
    }

    fun change(at: Int, new: Block?) = change(blocks.mapIndexedNotNull { i, old -> if (i == at) new?.takeIf { it.steps.isNotEmpty() } else old })

    Panel {
        WordField(stringResource(R.string.plan_name), name) { name = it }
        Text(stringResource(R.string.together, Plan("", sport, blocks).totalText()), color = Fold.Quiet)
    }
    blocks.forEachIndexed { at, block ->
        Panel(if (block.times > 1) stringResource(R.string.repeated, block.times) else stringResource(R.string.once)) {
            block.steps.forEachIndexed { place, step ->
                val id = at * 100 + place
                fun put(new: Step?) = change(at, block.copy(steps = block.steps.mapIndexedNotNull { i, old -> if (i == place) new else old }))
                if (place > 0) Hairline()
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(step.effort.title), style = MaterialTheme.typography.titleMedium)
                        Text(step.lengthText(), color = Fold.Quiet)
                    }
                    QuietButton(stringResource(if (open == id) R.string.done_editing else R.string.change), { open = if (open == id) -1 else id })
                }
                if (open == id) {
                    Loose { Effort.KEYS.forEach { Chip(stringResource(it.title), it == step.effort) { put(step.copy(effort = it)) } } }
                    Text(stringResource(R.string.step_until), color = Fold.Quiet)
                    Loose {
                        Chip(stringResource(R.string.by_time), step.seconds != null) { put(Step(step.effort, seconds = step.seconds ?: 60)) }
                        if (sport.measured) {
                            Chip(stringResource(R.string.by_distance), step.metres != null) { put(Step(step.effort, metres = step.metres ?: 400)) }
                        }
                        Chip(stringResource(R.string.by_key), step.seconds == null && step.metres == null) { put(Step(step.effort)) }
                    }
                    step.seconds?.let { Values(R.string.duration, it, TIMES, step.lengthText()) { new -> put(Step(step.effort, seconds = new)) } }
                    step.metres?.let { Values(R.string.distance, it, DISTANCES, step.lengthText()) { new -> put(Step(step.effort, metres = new)) } }
                    if (blocks.size > 1 || block.steps.size > 1) {
                        QuietButton(stringResource(R.string.remove), {
                            open = -1
                            put(null)
                        })
                    }
                }
            }
            Hairline()
            Rail(stringResource(R.string.rounds), block.times.coerceAtMost(30), 1..30, "${block.times}") { change(at, block.copy(times = it)) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                QuietButton(stringResource(R.string.add_step), {
                    change(at, block.copy(steps = block.steps + Step(if (block.steps.last().effort == Effort.FAST) Effort.EASY else Effort.FAST, 60)))
                    open = at * 100 + block.steps.size
                })
                if (at > 0) {
                    SmallKey("↑", stringResource(R.string.move_up)) {
                        open = -1
                        change(blocks.moved(at, at - 1))
                    }
                }
            }
        }
    }
    SecondaryButton(stringResource(R.string.add_block), {
        // Before cooling down, since that comes last.
        val end = if (blocks.last().steps.last().effort == Effort.COOLDOWN) blocks.size - 1 else blocks.size
        change(blocks.take(end) + Block(listOf(Step(Effort.FAST, 60), Step(Effort.EASY, 60)), 4) + blocks.drop(end))
        open = -1
    })
    val taken = plans.withIndex().any { it.index != index && it.value.sport == sport && it.value.name == name.trim() }
    Keep(
        if (name.isBlank()) R.string.plan_wrong else if (taken) R.string.routine_taken else null, before != null,
        {
            val plan = Plan(name.trim(), sport, blocks)
            settings.plans = if (before != null) plans.mapIndexed { i, old -> if (i == index) plan else old } else plans + plan
            settings.renamed(sport, before?.name, plan.name)
            onDone()
        },
        {
            settings.plans = plans.filterIndexed { i, _ -> i != index }
            settings.renamed(sport, before?.name, null)
            onDone()
        },
        onDone,
    )
}

/** What was chosen to start with follows a new name. */
private fun Settings.renamed(sport: Sport, old: String?, new: String?) {
    if (old != null && old != new && chosenPlan(sport) == old) chosenPlan(sport, new)
}

private const val NAME = 0
private const val SETS = 1
private const val REPS = 2
private const val KG = 3
private const val REST = 4
private const val LINKED = 5
private val EMPTY = listOf("", "3", "10", "0", "", "")

private fun Goal.asFields() = listOf(exercise, "$sets", "$reps", kilosText(kg), rest?.toString().orEmpty(), if (linked) "+" else "")

/** Null when something does not make sense. */
private fun goalFrom(fields: List<String>): Goal? {
    return Goal(
        fields[NAME].trim().ifEmpty { return null },
        fields[SETS].trim().toIntOrNull()?.takeIf { it in 1..20 } ?: return null,
        fields[REPS].trim().toIntOrNull()?.takeIf { it in 1..999 } ?: return null,
        (if (fields[KG].isBlank()) 0.0 else fields[KG].number())?.takeIf { it in 0.0..999.0 } ?: return null,
        fields[REST].toIntOrNull(), fields[LINKED].isNotEmpty(),
    )
}

/** Makes or changes a day of strength training. Fields are kept as typed, as text, which survives folding the phone. */
@Composable
fun RoutineScreen(index: Int, onDone: () -> Unit) = Page(stringResource(R.string.strength)) {
    val app = LocalContext.current.app
    val routines = remember { app.settings.routines }
    val before = routines.getOrNull(index)
    var name by rememberSaveable { mutableStateOf(before?.name.orEmpty()) }
    var program by rememberSaveable { mutableStateOf(before?.program.orEmpty()) }
    var goals by rememberSaveable { mutableStateOf(before?.goals?.map { it.asFields() } ?: listOf(EMPTY)) }
    var open by rememberSaveable { mutableIntStateOf(if (before == null) 0 else -1) }
    val usual = stringArrayResource(R.array.exercises)
    val known = remember {
        (routines.flatMap { it.goals }.map { it.exercise } + app.workouts.all.value.take(50).flatMap { it.sets }.map { it.exercise } + usual)
            .distinct().take(14)
    }

    Panel {
        WordField(stringResource(R.string.routine_name), name) { name = it }
        WordField(stringResource(R.string.program), program) { program = it }
        val programs = routines.map { it.program }.filter { it.isNotEmpty() && it != program }.distinct()
        if (programs.isNotEmpty()) Loose { programs.forEach { Chip(it, false) { program = it } } }
        Text(stringResource(R.string.program_note), color = Fold.Quiet, style = MaterialTheme.typography.bodySmall)
    }
    // A superset is one sheet of glass.
    val groups = goals.indices.fold(emptyList<List<Int>>()) { all, i ->
        if (i > 0 && goals[i - 1][LINKED].isNotEmpty()) all.dropLast(1) + listOf(all.last() + i) else all + listOf(listOf(i))
    }
    groups.forEach { group ->
        Panel(if (group.size > 1) stringResource(R.string.superset) else null) {
            group.forEach { at ->
                val goal = goals[at]
                fun put(field: Int, text: String) {
                    goals = goals.mapIndexed { i, old -> if (i == at) old.mapIndexed { j, part -> if (j == field) text else part } else old }
                }
                if (at != group.first()) Hairline()
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(
                        goalFrom(goal)?.summary() ?: goal[NAME].ifEmpty { stringResource(R.string.exercise) }, Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (at > 0) {
                        SmallKey("↑", stringResource(R.string.move_up)) {
                            goals = goals.moved(at, at - 1)
                            open = -1
                        }
                    }
                    QuietButton(stringResource(if (open == at) R.string.done_editing else R.string.change), { open = if (open == at) -1 else at })
                }
                if (open == at) {
                    WordField(stringResource(R.string.exercise), goal[NAME]) { put(NAME, it) }
                    if (goal[NAME].isBlank()) Loose { known.forEach { Chip(it, false) { put(NAME, it) } } }
                    Amount(stringResource(R.string.sets), goal[SETS], 1.0) { put(SETS, it) }
                    Amount(stringResource(R.string.reps), goal[REPS], 1.0) { put(REPS, it) }
                    Amount(stringResource(R.string.kilos), goal[KG], 2.5) { put(KG, it) }
                    // The place before the first is for the usual rest.
                    val rest = goal[REST].toIntOrNull()
                    val shown = when (rest) {
                        null -> stringResource(R.string.usual)
                        0 -> stringResource(R.string.off)
                        else -> stepTime(rest)
                    }
                    Rail(stringResource(R.string.rest_after), rest?.let { it / 15 + 1 } ?: 0, 0..21, shown) {
                        put(REST, if (it == 0) "" else "${(it - 1) * 15}")
                    }
                    if (at < goals.lastIndex) {
                        ToggleRow(stringResource(R.string.link), goal[LINKED].isNotEmpty(), stringResource(R.string.link_note)) {
                            put(LINKED, if (it) "+" else "")
                        }
                    }
                    if (goals.size > 1) {
                        QuietButton(stringResource(R.string.remove), {
                            goals = goals.filterIndexed { i, _ -> i != at }
                            open = -1
                        })
                    }
                }
            }
        }
    }
    SecondaryButton(stringResource(R.string.add_exercise), {
        open = goals.size
        goals = goals + listOf(EMPTY)
    })
    val read = goals.map(::goalFrom)
    val taken = routines.withIndex().any { it.index != index && it.value.name == name.trim() }
    Keep(
        if (taken) R.string.routine_taken else if (name.isBlank() || null in read) R.string.routine_wrong else null, before != null,
        {
            // Nothing comes after the last one to be linked with.
            val all = read.filterNotNull().let { it.dropLast(1) + it.last().copy(linked = false) }
            val routine = Routine(name.trim(), all, program.trim())
            app.settings.routines = if (before != null) routines.mapIndexed { i, old -> if (i == index) routine else old } else routines + routine
            app.settings.renamed(Sport.STRENGTH, before?.name, routine.name)
            onDone()
        },
        {
            app.settings.routines = routines.filterIndexed { i, _ -> i != index }
            app.settings.renamed(Sport.STRENGTH, before?.name, null)
            onDone()
        },
        onDone,
    )
}
