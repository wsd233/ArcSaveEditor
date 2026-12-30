package moe.wsd.arcsave.save;

import java.io.IOException;
import java.util.Objects;

public final class WriteSession {
    private enum State {
        IDLE,
        LOADING,
        READY,
        ERROR
    }

    enum Stage {
        PREPARING,
        COMMITTING,
        REPLACED,
        VERIFIED
    }

    static final class Read {
        final String key;

        private Read(String key) {
            this.key = key;
        }
    }

    public static final class Context {
        private final Read source;
        final String targetKey;
        public final String originalHash;
        final boolean merge;
        private Stage stage = Stage.PREPARING;

        private Context(Read source, String targetKey, String hash, boolean merge) {
            this.source = source;
            this.targetKey = targetKey;
            originalHash = hash;
            this.merge = merge;
        }

        boolean writesCurrentGame() {
            return source.key.equals(targetKey);
        }

        Stage stage() {
            return stage;
        }

        public void markReplaced() throws Stale {
            if (stage != Stage.COMMITTING) throw new Stale();
            stage = Stage.REPLACED;
        }
    }

    public static final class Stale extends IOException {
        private static final long serialVersionUID = 1L;
    }

    interface Action {
        void run() throws IOException;
    }

    private State state = State.IDLE;
    private boolean authorized, destroyed;
    private Read read;
    private String loadedHash;
    private Context pending, queued, committing;

    synchronized String readyHash(String gameKey) {
        return isReady(gameKey) ? loadedHash : null;
    }

    synchronized boolean hasError() {
        return state == State.ERROR;
    }

    synchronized void revoke() {
        pending = null;
        queued = null;
    }

    synchronized void setRootGranted(boolean granted) {
        authorized = granted && !destroyed;
        clear(State.IDLE);
    }

    synchronized void destroy() {
        destroyed = true;
        setRootGranted(false);
    }

    synchronized void invalidate() {
        clear(State.IDLE);
    }

    private void error() {
        clear(State.ERROR);
    }

    private void clear(State next) {
        read = null;
        loadedHash = null;
        state = next;
        invalidateWrite();
    }

    synchronized Read select(String key) {
        if (!authorized) throw new IllegalStateException();
        clear(State.LOADING);
        read = new Read(Objects.requireNonNull(key));
        return read;
    }

    synchronized boolean isLoading(Read token) {
        return authorized && state == State.LOADING && read == token;
    }

    synchronized boolean failRead(Read token) {
        if (!isLoading(token)) return false;
        error();
        return true;
    }

    boolean publish(Read token, String hash, Action install) throws IOException {
        if (!isLoading(token)) return false;
        install.run();
        synchronized (this) {
            if (!isLoading(token)) return false;
            loadedHash = Objects.requireNonNull(hash);
            state = State.READY;
            return true;
        }
    }

    synchronized boolean isReady(String key) {
        return authorized && state == State.READY && read.key.equals(key);
    }

    synchronized void invalidateWrite() {
        revoke();
        committing = null;
    }

    synchronized Context open(String selectedKey, String targetKey, String hash, boolean merge) {
        if (!isReady(selectedKey)
                || targetKey == null
                || hash == null
                || queued != null
                || committing != null
                || (!merge && !selectedKey.equals(targetKey))
                || (selectedKey.equals(targetKey) && !hash.equals(loadedHash))) return null;
        pending = new Context(read, targetKey, hash, merge);
        return pending;
    }

    synchronized boolean isPending(Context context, String selectedKey, String targetKey) {
        return context != null
                && pending == context
                && isReady(selectedKey)
                && context.targetKey.equals(targetKey);
    }

    synchronized boolean consume(Context context, String selectedKey, String targetKey) {
        if (!isPending(context, selectedKey, targetKey)) return false;
        pending = null;
        queued = context;
        return true;
    }

    synchronized void check(Context context) throws Stale {
        if (context == null || queued != context) throw new Stale();
    }

    synchronized void verifySource(Context context, String observedHash) throws Stale {
        check(context);
        if (!context.originalHash.equals(observedHash)) {
            error();
            throw new Stale();
        }
    }

    public synchronized void beginCommit(Context context) throws Stale {
        check(context);
        queued = null;
        committing = context;
        context.stage = Stage.COMMITTING;
    }

    synchronized void committed(Context context, String verifiedHash) throws Stale {
        if (context == null || committing != context || context.stage != Stage.REPLACED)
            throw new Stale();
        committing = null;
        if (context.writesCurrentGame()) loadedHash = verifiedHash;
        context.stage = Stage.VERIFIED;
    }

    synchronized void failWrite(Context context) {
        if (read == context.source) error();
    }

    synchronized void finish(Context context) {
        if (queued == context) queued = null;
        if (pending == context) pending = null;
        if (committing == context) committing = null;
    }
}
