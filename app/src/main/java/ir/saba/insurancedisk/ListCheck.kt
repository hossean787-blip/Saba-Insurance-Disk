package ir.saba.insurancedisk

/**
 * Result of the pre-flight check of one monthly list (spec §11).
 *
 * The export stops at the first problem; this report gathers every blocking
 * issue and every warning so the operator can fix the whole list in one pass
 * before the official disk files are produced.
 */
internal object ListCheck {
    enum class Level { BLOCKER, WARNING }

    data class Issue(
        val level: Level,
        val area: String,
        val message: String
    )

    data class PersonLine(
        val name: String,
        val insuranceNo: String,
        val days: Int,
        val subject: Long,
        val insured: Long,
        val blockers: Int,
        val warnings: Int
    )

    data class Report(
        val listId: Long,
        val workshop: String,
        val workshopCode: String,
        val period: String,
        val listNo: String,
        val people: Int,
        val totalDays: Long,
        val totalSubject: Long,
        val totalInsured: Long,
        val totalEmployer: Long,
        val totalPayable: Long,
        val issues: List<Issue>,
        val lines: List<PersonLine>
    ) {
        val blockers: List<Issue> get() = issues.filter { it.level == Level.BLOCKER }
        val warnings: List<Issue> get() = issues.filter { it.level == Level.WARNING }

        /** Only a list without blocking issues may be exported. */
        val ready: Boolean get() = blockers.isEmpty()

        /** Blocking issues grouped by the part of the list they belong to. */
        fun blockerGroups(): List<Pair<String, List<Issue>>> =
            blockers.groupBy { it.area }.map { (area, items) -> area to items }

        fun warningGroups(): List<Pair<String, List<Issue>>> =
            warnings.groupBy { it.area }.map { (area, items) -> area to items }
    }
}
