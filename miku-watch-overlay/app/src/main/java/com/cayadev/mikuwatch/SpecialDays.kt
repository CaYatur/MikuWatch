package com.cayadev.mikuwatch

import java.util.Calendar

/** v0.7.0: the few days a year on which Miku throws a party. Plain Kotlin, unit tested. */
enum class SpecialDay { NEW_YEAR_EVE, NEW_YEAR, MIKU_DAY, MIKU_BIRTHDAY }

object SpecialDays {
    fun of(cal: Calendar): SpecialDay? = of(cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))

    fun of(month: Int, day: Int): SpecialDay? = when (month * 100 + day) {
        1231 -> SpecialDay.NEW_YEAR_EVE
        101 -> SpecialDay.NEW_YEAR
        309 -> SpecialDay.MIKU_DAY       // 3/9 reads "mi-ku"
        831 -> SpecialDay.MIKU_BIRTHDAY  // released on 31 August 2007
        else -> null
    }

    /** yyyyMMdd, used to celebrate each day only once. */
    fun dayKey(cal: Calendar): Int =
        cal.get(Calendar.YEAR) * 10000 + (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)

    fun greeting(day: SpecialDay, year: Int, turkish: Boolean): String = when (day) {
        SpecialDay.NEW_YEAR_EVE -> if (turkish) "Yılın son günü! ♪" else "Last day of the year! ♪"
        SpecialDay.NEW_YEAR -> if (turkish) "Mutlu yıllar $year!" else "Happy New Year $year!"
        SpecialDay.MIKU_DAY -> if (turkish) "3/9: Miku Günü! ♪" else "3/9: Miku Day! ♪"
        SpecialDay.MIKU_BIRTHDAY -> if (turkish) "Bugün Miku'nun doğum günü!" else "It's Miku's birthday!"
    }
}
