package fr.timothesandt.pixelyear.domain

/** Une note est un entier de 0 à 100 ; 7,4 est stocké 74. */
object Score {
    const val MIN = 0
    const val MAX = 100

    fun requireValid(value: Int): Int {
        require(value in MIN..MAX) { "Note hors limites : $value (attendu $MIN..$MAX)" }
        return value
    }

    /** Texte affiché : 74 devient « 7,4 ». */
    fun format(value: Int): String = "${value / 10},${value % 10}"
}
