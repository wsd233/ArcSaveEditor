package moe.wsd.arcsave

import androidx.annotation.StringRes
import java.io.IOException
import moe.wsd.arcsave.io.StorageException
import moe.wsd.arcsave.io.StorageException.Reason
import moe.wsd.arcsave.save.WriteSession

internal open class EditorException(@StringRes val text: Int) : IOException()

internal fun EditorSession.errorMessage(
    error: Throwable?,
    @StringRes fallback: Int = R.string.operation_incomplete,
): String =
    when (error) {
        is EditorException -> localized(error.text)
        is WriteSession.Stale -> localized(R.string.write_context_changed)
        is StorageException -> localized(error.reason.messageId(), *error.arguments)
        else -> localized(fallback)
    }

@StringRes
private fun Reason.messageId(): Int =
    when (this) {
        Reason.FILE_TOO_LARGE -> R.string.file_too_large
        Reason.INVALID_SAVE -> R.string.save_invalid
        Reason.UNSUPPORTED_SCHEMA -> R.string.save_unsupported_schema
        Reason.INVALID_VERSION -> R.string.save_invalid_version
        Reason.TOO_MANY_SCORES -> R.string.save_too_many_scores
        Reason.INVALID_SCORE -> R.string.save_invalid_score
        Reason.DUPLICATE_SCORE -> R.string.save_duplicate_score
        Reason.INVALID_CLEAR -> R.string.save_invalid_clear
        Reason.SCHEMA_MISMATCH -> R.string.save_schema_mismatch
        Reason.SCORE_CHANGED -> R.string.game_score_changed
        Reason.VERIFY_FAILED -> R.string.write_verify_failed
        Reason.BACKUP_UNAVAILABLE -> R.string.backup_read_failed
        Reason.ROOT_DENIED -> R.string.root_authorization_failed
        Reason.ROOT_TIMEOUT -> R.string.root_timeout
        Reason.ROOT_NAMESPACE -> R.string.root_namespace_failed
        Reason.GAME_RUNNING -> R.string.game_running
        Reason.GAME_STATE_UNKNOWN -> R.string.game_state_unknown
        Reason.PENDING_JOURNAL -> R.string.save_pending_journal
        Reason.SAVE_CHANGED -> R.string.save_changed
        Reason.SAVE_INACCESSIBLE -> R.string.game_save_inaccessible
        Reason.INVALID_CONTEXT -> R.string.save_context_invalid
        Reason.ROOT_FAILED -> R.string.root_failed
    }
