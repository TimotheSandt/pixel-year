package fr.timothesandt.pixelyear.domain

/** Le mot qui accompagne une note. [below] est la borne haute, exclue. */
enum class MoodLevel(private val below: Int) {
    BLACK(15),
    HARD(35),
    MIXED(50),
    FAIR(65),
    GOOD(80),
    VERY_GOOD(90),
    EXCEPTIONAL(Score.MAX + 1);

    /** Les notes de ce niveau. */
    val scores: IntRange get() = (entries.getOrNull(ordinal - 1)?.below ?: Score.MIN)..<below

    companion object {
        fun of(score: Int): MoodLevel {
            Score.requireValid(score)
            return entries.first { score < it.below }
        }
    }
}
