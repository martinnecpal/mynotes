package sk.peropoznamky.model

import java.io.IOException

/** Dôvod chyby, ktorý uvidí používateľ. Text k nemu dopĺňa UI (Texts.kt), model jazyk nepozná. */
enum class Problem {
    CORRUPT, NOT_A_NOTE, NEWER_VERSION,
    NOTES_FOLDER, PROJECT_READ, PROJECT_CREATE, PROJECT_DELETE,
    ALREADY_THERE, ALREADY_LISTED, MOVE, NOTE_SAVE, NOTE_DELETE, TRASH,
    FILE_OPEN, FILE_CREATE, OPEN_NOTE_UNSAVED,
    INCOMPLETE, BACKUP_INCOMPLETE, NOT_A_BACKUP, BACKUP_NAMES, BACKUP_TOO_LARGE,
    PDF_PASSWORD, PDF_CORRUPT, PDF_EMPTY, PDF_TOO_LARGE,
    DOWNLOAD,
}

/** [arg] sa doplní do textu, napr. verzia súboru. */
class ProblemException(val problem: Problem, cause: Throwable? = null, val arg: Any? = null) :
    IOException(if (arg == null) problem.name else "${problem.name} ($arg)", cause)
