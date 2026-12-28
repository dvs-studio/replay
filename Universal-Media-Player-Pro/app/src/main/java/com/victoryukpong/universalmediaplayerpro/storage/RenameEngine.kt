package com.victoryukpong.universalmediaplayerpro.storage

import java.io.File
import java.io.IOException

enum class NumberStyle(val label: String) { NONE("None"), DIGITS("1 2 3"), LOWER("a b c"), UPPER("A B C"), ROMAN("I II III") }
enum class NumberOrder(val label: String) {
    SHOWN("As shown"), NAME("Name"), CREATED("Date created"), MODIFIED("Date modified"), SIZE("Size")
}
enum class CaseMode(val label: String) { KEEP("Keep case"), LOWER("lower"), UPPER("UPPER"), TITLE("Title Case") }

data class RenameRules(
    val keepName: Boolean = true,
    val newName: String = "",
    /** Texts to erase from the name, one per comma. */
    val erase: String = "",
    val eraseFirst: Int = 0,
    val eraseLast: Int = 0,
    val eraseDigits: Boolean = false,
    val caseMode: CaseMode = CaseMode.KEEP,
    val prefix: String = "",
    val midfix: String = "",
    /** Character position for the midfix; negative means after the name. */
    val midfixAt: Int = -1,
    val suffix: String = "",
    val numberStyle: NumberStyle = NumberStyle.NONE,
    val numberFirst: Boolean = true,
    val start: Int = 1,
    val step: Int = 1,
    val padding: Int = 0,
    val separator: String = " ",
    val order: NumberOrder = NumberOrder.SHOWN
)

data class RenameSource(
    val name: String,
    val isDirectory: Boolean = false,
    val createdMs: Long = 0,
    val modifiedMs: Long = 0,
    val size: Long = 0
)

data class RenameStep(val from: String, val to: String, val problem: String? = null)

/** Builds new names and applies them to one folder. Pure JVM code so it is unit-testable. */
object RenameEngine {
    /** ".hidden" and "name" have no extension; "a.tar.gz" keeps ".gz". */
    fun split(name: String, isDirectory: Boolean): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (isDirectory || dot <= 0) name to "" else name.substring(0, dot) to name.substring(dot)
    }

    fun number(value: Int, style: NumberStyle, padding: Int): String = when (style) {
        NumberStyle.NONE -> ""
        NumberStyle.DIGITS -> value.toString().padStart(padding.coerceIn(0, 12), '0')
        NumberStyle.LOWER -> letters(value)
        NumberStyle.UPPER -> letters(value).uppercase()
        NumberStyle.ROMAN -> roman(value)
    }

    private fun letters(value: Int): String {
        var v = value.coerceAtLeast(1)
        val out = StringBuilder()
        while (v > 0) {
            v--
            out.append('a' + v % 26)
            v /= 26
        }
        return out.reverse().toString()
    }

    private fun roman(value: Int): String {
        if (value !in 1..3999) return value.toString()
        var v = value
        val out = StringBuilder()
        listOf(1000 to "M", 900 to "CM", 500 to "D", 400 to "CD", 100 to "C", 90 to "XC", 50 to "L",
            40 to "XL", 10 to "X", 9 to "IX", 5 to "V", 4 to "IV", 1 to "I").forEach { (n, s) ->
            while (v >= n) { out.append(s); v -= n }
        }
        return out.toString()
    }

    private fun stem(original: String, rules: RenameRules): String {
        var text = original
        rules.erase.split(',').filter { it.isNotEmpty() }.forEach { text = text.replace(it, "", ignoreCase = true) }
        text = text.drop(rules.eraseFirst.coerceAtLeast(0)).dropLast(rules.eraseLast.coerceAtLeast(0))
        if (rules.eraseDigits) text = text.filterNot { it.isDigit() }
        text = text.trim()
        if (!rules.keepName) text = rules.newName
        text = when (rules.caseMode) {
            CaseMode.KEEP -> text
            CaseMode.LOWER -> text.lowercase()
            CaseMode.UPPER -> text.uppercase()
            CaseMode.TITLE -> text.split(' ').joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.uppercase() } }
        }
        if (rules.midfix.isNotEmpty()) {
            val at = if (rules.midfixAt < 0) text.length else rules.midfixAt.coerceAtMost(text.length)
            text = text.substring(0, at) + rules.midfix + text.substring(at)
        }
        return rules.prefix + text + rules.suffix
    }

    fun order(items: List<RenameSource>, by: NumberOrder): List<RenameSource> = when (by) {
        NumberOrder.SHOWN -> items
        NumberOrder.NAME -> items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        NumberOrder.CREATED -> items.sortedBy { it.createdMs }
        NumberOrder.MODIFIED -> items.sortedBy { it.modifiedMs }
        NumberOrder.SIZE -> items.sortedBy { it.size }
    }

    /** [existing] is every name in the folder. Shared storage ignores case, so checks do too. */
    fun plan(items: List<RenameSource>, rules: RenameRules, existing: Collection<String>): List<RenameStep> {
        val ordered = order(items, rules.order)
        val steps = ordered.mapIndexed { index, item ->
            val (name, extension) = split(item.name, item.isDirectory)
            var result = stem(name, rules)
            val tag = number(rules.start + index * rules.step, rules.numberStyle, rules.padding)
            if (tag.isNotEmpty()) {
                result = when {
                    result.isEmpty() -> tag
                    rules.numberFirst -> tag + rules.separator + result
                    else -> result + rules.separator + tag
                }
            }
            RenameStep(item.name, result + extension, if (result.isBlank()) "The name would be empty" else null)
        }
        val moving = steps.map { it.from.lowercase() }.toSet()
        val staying = existing.map { it.lowercase() }.filterNot { it in moving }.toSet()
        val wanted = steps.groupingBy { it.to.lowercase() }.eachCount()
        return steps.map { step ->
            val key = step.to.lowercase()
            val problem = step.problem ?: when {
                !FileManagerHelpers.isSafeFileName(step.to) -> "Not allowed as a file name"
                step.to != step.to.trim() -> "Starts or ends with a space"
                step.to.toByteArray().size > 255 -> "Name is too long"
                wanted.getValue(key) > 1 -> "Same name as another item"
                key in staying -> "That name is already taken"
                else -> null
            }
            step.copy(problem = problem)
        }
    }

    /**
     * Renames in two passes (through temporary names) so swaps and renumbering cannot collide.
     * On any failure everything is put back. Returns the steps that would undo the change.
     */
    fun apply(folder: File, steps: List<RenameStep>): List<RenameStep> {
        require(steps.none { it.problem != null }) { "Fix the highlighted names first." }
        val changes = steps.filter { it.from != it.to }
        val stamp = System.nanoTime()
        val done = ArrayList<Pair<File, File>>() // from -> to, in the order performed
        fun move(from: File, to: File) {
            if (!from.renameTo(to)) throw IOException("Android refused to rename “${from.name}”.")
            done.add(from to to)
        }
        try {
            val temporary = changes.mapIndexed { i, step ->
                File(folder, ".ump-rename-$stamp-$i").also { move(File(folder, step.from), it) }
            }
            changes.forEachIndexed { i, step ->
                val target = File(folder, step.to)
                // renameTo would silently replace a file that appeared since the preview.
                if (target.exists()) throw IOException("“${step.to}” already exists.")
                move(temporary[i], target)
            }
        } catch (error: Throwable) {
            done.asReversed().forEach { (from, to) -> to.renameTo(from) }
            throw error
        }
        return changes.map { RenameStep(it.to, it.from) }
    }
}
