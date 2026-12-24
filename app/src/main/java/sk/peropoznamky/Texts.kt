package sk.peropoznamky

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import sk.peropoznamky.model.NoteMeta
import sk.peropoznamky.model.Problem
import sk.peropoznamky.model.ProblemException
import java.text.DateFormat
import java.util.Date

/** Dôvod chyby pre používateľa v jazyku aplikácie; chyby systému majú vlastný text. */
fun Throwable.userText(ctx: Context): String =
    if (this is ProblemException) ctx.getString(problem.text, arg) else localizedMessage ?: ctx.getString(R.string.unknown_error)

/** Názov v zozname; nečitateľná poznámka vlastný nemá. */
@Composable
fun NoteMeta.displayTitle(): String = if (unreadable) stringResource(R.string.unreadable_note) else title

/** Dátum a čas v tvare podľa jazyka zariadenia. */
fun formatDateTime(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

@get:StringRes
private val Problem.text: Int
    get() = when (this) {
        Problem.CORRUPT -> R.string.problem_corrupt
        Problem.NOT_A_NOTE -> R.string.problem_not_a_note
        Problem.NEWER_VERSION -> R.string.problem_newer_version
        Problem.NOTES_FOLDER -> R.string.problem_notes_folder
        Problem.PROJECT_READ -> R.string.problem_project_read
        Problem.PROJECT_CREATE -> R.string.problem_project_create
        Problem.PROJECT_DELETE -> R.string.problem_project_delete
        Problem.ALREADY_THERE -> R.string.problem_already_there
        Problem.ALREADY_LISTED -> R.string.problem_already_listed
        Problem.MOVE -> R.string.problem_move
        Problem.NOTE_SAVE -> R.string.problem_note_save
        Problem.NOTE_DELETE -> R.string.problem_note_delete
        Problem.TRASH -> R.string.problem_trash
        Problem.FILE_OPEN -> R.string.problem_file_open
        Problem.FILE_CREATE -> R.string.problem_file_create
        Problem.OPEN_NOTE_UNSAVED -> R.string.problem_open_note_unsaved
        Problem.INCOMPLETE -> R.string.problem_incomplete
        Problem.BACKUP_INCOMPLETE -> R.string.problem_backup_incomplete
        Problem.NOT_A_BACKUP -> R.string.problem_not_a_backup
        Problem.BACKUP_NAMES -> R.string.problem_backup_names
        Problem.BACKUP_TOO_LARGE -> R.string.problem_backup_too_large
        Problem.PDF_PASSWORD -> R.string.problem_pdf_password
        Problem.PDF_CORRUPT -> R.string.problem_pdf_corrupt
        Problem.PDF_EMPTY -> R.string.problem_pdf_empty
        Problem.PDF_TOO_LARGE -> R.string.problem_pdf_too_large
        Problem.DOWNLOAD -> R.string.problem_download
    }
