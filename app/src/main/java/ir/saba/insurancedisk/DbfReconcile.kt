package ir.saba.insurancedisk

/**
 * Reads the two official disk files (for example a copy accepted by a branch) and
 * compares them with the files SURA would generate for the same list. Nothing in
 * this object writes to the database, so a comparison can never alter user data.
 */
internal object DbfReconcile {
    enum class Level { ERROR, WARNING }

    data class Difference(val area: String, val message: String, val level: Level)

    data class Report(
        val differences: List<Difference>,
        val generatedPeople: Int,
        val officialPeople: Int,
        val generatedWorkshop: Map<String, String>,
        val officialWorkshop: Map<String, String>
    ) {
        val ready: Boolean get() = differences.none { it.level == Level.ERROR }
    }

    private val workshopMoney = listOf(
        "DSK_NUM", "DSK_TDD", "DSK_TROOZ", "DSK_TMAH", "DSK_TMAZ",
        "DSK_TMASH", "DSK_TTOTL", "DSK_TBIME", "DSK_TKOSO", "DSK_BIC",
        "DSK_BIMH", "DSK_INC", "DSK_SPOUS"
    )
    private val workshopIdentity = listOf(
        "DSK_ID", "DSK_YY", "DSK_MM", "DSK_LISTNO", "MON_PYM", "DSK_RATE"
    )
    private val insuredMoney = listOf(
        "DSW_DD", "DSW_ROOZ", "DSW_MAH", "DSW_MAZ", "DSW_MASH",
        "DSW_TOTL", "DSW_BIME", "DSW_INC", "DSW_SPOUSE"
    )
    private val insuredIdentity = listOf(
        "DSW_ID", "DSW_YY", "DSW_MM", "DSW_LISTNO", "DSW_ID1", "PER_NATCOD"
    )

    fun compare(
        generated: DiskExport,
        officialWorkshopBytes: ByteArray,
        officialInsuredBytes: ByteArray
    ): Report {
        val generatedWorkshop = Dbf.decode(generated.workshopFile)
        val generatedInsured = Dbf.decode(generated.insuredFile)
        val officialWorkshop = Dbf.decode(officialWorkshopBytes)
        val officialInsured = Dbf.decode(officialInsuredBytes)
        val differences = mutableListOf<Difference>()

        compareFields(
            "فایل کارگاه", TaminDisk.workshopFields, officialWorkshop.fields, differences
        )
        compareFields(
            "فایل بیمه‌شدگان", TaminDisk.insuredFields, officialInsured.fields, differences
        )

        val generatedHeader = generatedWorkshop.records.firstOrNull()
            ?: throw IllegalArgumentException("فایل کارگاه تولیدشده رکورد ندارد.")
        val officialHeader = officialWorkshop.records.firstOrNull()
            ?: throw IllegalArgumentException("فایل رسمی کارگاه رکورد ندارد.")
        val generatedMap = map(generatedWorkshop, generatedHeader)
        val officialMap = map(officialWorkshop, officialHeader)

        if (officialWorkshop.records.size != 1) {
            differences.add(
                Difference(
                    "فایل کارگاه",
                    "فایل رسمی باید یک رکورد کارگاه داشته باشد؛ ${officialWorkshop.records.size} رکورد دارد.",
                    Level.ERROR
                )
            )
        }
        compareValues("فایل کارگاه", "شناسه و دوره", workshopIdentity,
            generatedMap, officialMap, differences)
        compareValues("فایل کارگاه", "جمع‌ها", workshopMoney,
            generatedMap, officialMap, differences)

        val generatedRows = generatedInsured.records.map { map(generatedInsured, it) }
        val officialRows = officialInsured.records.map { map(officialInsured, it) }
        val generatedKeys = generatedRows.groupBy { key(it) }
        val officialKeys = officialRows.groupBy { key(it) }

        if (officialRows.size != generatedRows.size) {
            differences.add(
                Difference(
                    "فایل بیمه‌شدگان",
                    "تعداد رکورد رسمی ${officialRows.size} و تعداد رکورد تولیدشده ${generatedRows.size} است.",
                    Level.ERROR
                )
            )
        }
        generatedKeys.forEach { (key, rows) ->
            if (rows.size > 1) {
                differences.add(
                    Difference(
                        "فایل بیمه‌شدگان",
                        "کلید «${key.ifEmpty { "بدون شناسه" }}» در فایل تولیدشده تکراری است.",
                        Level.ERROR
                    )
                )
            }
        }
        officialKeys.forEach { (key, rows) ->
            if (rows.size > 1) {
                differences.add(
                    Difference(
                        "فایل بیمه‌شدگان",
                        "کلید «${key.ifEmpty { "بدون شناسه" }}» در فایل رسمی تکراری است؛ مقایسهٔ ردیفی ممکن نیست.",
                        Level.ERROR
                    )
                )
            }
        }

        val common = generatedKeys.keys.intersect(officialKeys.keys)
        if (officialKeys.isNotEmpty() && common.isEmpty() &&
            generatedKeys.isNotEmpty()
        ) {
            differences.add(
                Difference(
                    "فایل بیمه‌شدگان",
                    "هیچ کلید مشترکی بین دو فایل پیدا نشد؛ شماره بیمه/کد ملی یا دوره را بررسی کنید.",
                    Level.ERROR
                )
            )
        }

        generatedKeys.forEach { (key, rows) ->
            val generatedRow = rows.firstOrNull() ?: return@forEach
            val officialRow = officialKeys[key]?.firstOrNull()
            if (officialRow == null) {
                differences.add(
                    Difference(
                        "فایل بیمه‌شدگان",
                        "«${name(generatedRow)}» با کلید ${key.ifEmpty { "بدون شناسه" }} در فایل رسمی نیست.",
                        Level.ERROR
                    )
                )
            } else {
                compareValues(
                    "بیمه‌شده ${name(generatedRow)}", "شناسه",
                    insuredIdentity, generatedRow, officialRow, differences
                )
                compareValues(
                    "بیمه‌شده ${name(generatedRow)}", "مبالغ",
                    insuredMoney, generatedRow, officialRow, differences
                )
                compareText(
                    "بیمه‌شده ${name(generatedRow)}", "نام و نام خانوادگی",
                    listOf("DSW_FNAME", "DSW_LNAME"),
                    generatedRow, officialRow, differences
                )
            }
        }
        officialKeys.forEach { (key, rows) ->
            if (key !in generatedKeys) {
                val row = rows.firstOrNull() ?: return@forEach
                differences.add(
                    Difference(
                        "فایل بیمه‌شدگان",
                        "«${name(row)}» با کلید ${key.ifEmpty { "بدون شناسه" }} فقط در فایل رسمی وجود دارد.",
                        Level.ERROR
                    )
                )
            }
        }

        if (differences.isEmpty()) {
            differences.add(
                Difference(
                    "نتیجه", "ساختار، تعداد رکوردها و مبالغ دو فایل با هم یکسان است.",
                    Level.WARNING
                )
            )
        }
        return Report(
            differences, generatedRows.size, officialRows.size,
            generatedMap, officialMap
        )
    }

    private fun compareFields(
        area: String,
        expected: List<DbfField>,
        actual: List<DbfField>,
        differences: MutableList<Difference>
    ) {
        if (expected.size != actual.size) {
            differences.add(
                Difference(
                    area,
                    "تعداد فیلدها باید ${expected.size} باشد؛ فایل رسمی ${actual.size} فیلد دارد.",
                    Level.ERROR
                )
            )
        }
        expected.zip(actual).forEachIndexed { index, (wanted, found) ->
            if (wanted.name != found.name || wanted.type != found.type ||
                wanted.length != found.length || wanted.decimals != found.decimals
            ) {
                differences.add(
                    Difference(
                        area,
                        "فیلد ${index + 1}: انتظار ${wanted.name} ${wanted.type}(${wanted.length}) " +
                            "اما فایل رسمی ${found.name} ${found.type}(${found.length}) دارد.",
                        Level.ERROR
                    )
                )
            }
        }
    }

    private fun compareValues(
        area: String,
        label: String,
        fields: List<String>,
        generated: Map<String, String>,
        official: Map<String, String>,
        differences: MutableList<Difference>
    ) {
        fields.forEach { field ->
            val left = normalizeNumber(generated[field])
            val right = normalizeNumber(official[field])
            if (left != right) {
                differences.add(
                    Difference(
                        area,
                        "$label — $field: تولیدشده «${generated[field] ?: ""}» / رسمی «${official[field] ?: ""}»",
                        Level.ERROR
                    )
                )
            }
        }
    }

    private fun compareText(
        area: String,
        label: String,
        fields: List<String>,
        generated: Map<String, String>,
        official: Map<String, String>,
        differences: MutableList<Difference>
    ) {
        fields.forEach { field ->
            if (normalizeText(generated[field]) != normalizeText(official[field])) {
                differences.add(
                    Difference(
                        area,
                        "$label — $field: تولیدشده «${generated[field] ?: ""}» / رسمی «${official[field] ?: ""}»",
                        Level.WARNING
                    )
                )
            }
        }
    }

    private fun map(table: DbfTable, row: List<String>): Map<String, String> =
        table.fields.mapIndexed { index, field -> field.name to (row.getOrNull(index) ?: "") }.toMap()

    private fun key(row: Map<String, String>): String {
        val insurance = normalizeNumber(row["DSW_ID1"])
        val national = normalizeNumber(row["PER_NATCOD"])
        return "$insurance|$national"
    }

    private fun name(row: Map<String, String>): String =
        listOf(row["DSW_FNAME"], row["DSW_LNAME"]).filterNotNull()
            .joinToString(" ").trim().ifEmpty { "بیمه‌شدهٔ بدون نام" }

    private fun normalizeNumber(value: String?): String =
        (value ?: "").trim().trimStart('0').ifEmpty { "0" }

    private fun normalizeText(value: String?): String =
        TaminDisk.sanitize(value ?: "")
            .replace('\u064A', '\u06CC')
            .replace("\u0643", "\u06A9")
}
