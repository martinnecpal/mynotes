package sk.peropoznamky.update

/** Kedy kontrolovať a kedy ponúknuť aktualizáciu (čistý Kotlin, testy na JVM). Časy sú v ms. */
object UpdateSchedule {
    const val CHECK_INTERVAL = 6 * 60 * 60 * 1000L
    const val SNOOZE = 24 * 60 * 60 * 1000L

    /** Čas v budúcnosti (posunuté hodiny) sa neberie do úvahy. */
    fun shouldCheck(now: Long, lastCheck: Long) = now - lastCheck !in 0 until CHECK_INTERVAL

    /** „Neskôr“ platí iba pre odloženú verziu; novšia sa ponúkne hneď. */
    fun shouldOffer(now: Long, installed: Int, available: Int, snoozed: Int, snoozedAt: Long) =
        available > installed && (available != snoozed || now - snoozedAt !in 0 until SNOOZE)
}
