package moe.wsd.arcsave.io;

import java.io.IOException;

public class StorageException extends IOException {
    private static final long serialVersionUID = 1L;

    public enum Reason {
        FILE_TOO_LARGE,
        INVALID_SAVE,
        UNSUPPORTED_SCHEMA,
        INVALID_VERSION,
        TOO_MANY_SCORES,
        INVALID_SCORE,
        DUPLICATE_SCORE,
        INVALID_CLEAR,
        SCHEMA_MISMATCH,
        SCORE_CHANGED,
        VERIFY_FAILED,
        BACKUP_UNAVAILABLE,
        ROOT_DENIED,
        ROOT_TIMEOUT,
        ROOT_NAMESPACE,
        GAME_RUNNING,
        GAME_STATE_UNKNOWN,
        PENDING_JOURNAL,
        SAVE_CHANGED,
        SAVE_INACCESSIBLE,
        INVALID_CONTEXT,
        ROOT_FAILED
    }

    public final Reason reason;
    public final Object[] arguments;

    public StorageException(Reason reason, Throwable cause) {
        this(reason);
        initCause(cause);
    }

    public StorageException(Reason reason, Object... arguments) {
        super(reason.name());
        this.reason = reason;
        this.arguments = arguments;
    }
}
