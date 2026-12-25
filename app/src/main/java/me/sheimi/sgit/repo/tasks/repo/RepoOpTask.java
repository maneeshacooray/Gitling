package me.sheimi.sgit.repo.tasks.repo;

import me.sheimi.sgit.activities.RepoDetailActivity;
import com.manichord.mgit.MainActivity;
import org.eclipse.jgit.api.TransportCommand;
import org.eclipse.jgit.lib.ProgressMonitor;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import java.util.Locale;
import java.util.regex.Pattern;

import com.manichord.mgit.auth.RepoCredentials;
import me.sheimi.android.activities.SheimiFragmentActivity.OnPasswordEntered;
import me.sheimi.android.utils.BasicFunctions;
import me.sheimi.sgit.R;
import me.sheimi.sgit.database.models.Repo;
import me.sheimi.sgit.repo.tasks.SheimiAsyncTask;
import timber.log.Timber;

public abstract class RepoOpTask extends SheimiAsyncTask<Void, String, Boolean> {

    protected Repo mRepo;
    protected boolean mIsTaskAdded;
    private int mSuccessMsg = 0;

    /** Set on the retry after the user agreed to trust an untrusted/self-signed server certificate
     * (see {@link #isSslTrustError}). The actual trust is persisted per host in
     * {@link com.manichord.mgit.transport.SslTrustStore} and applied by
     * {@link com.manichord.mgit.transport.MGitHttpConnection}; this flag only marks the operation as
     * the post-trust retry so the user is not prompted again in a loop. Off by default, so normal
     * operations verify certificates as usual. */
    protected boolean mTrustSsl = false;

    public RepoOpTask(Repo repo) {
        this(repo, true);
    }

    /**
     * @param requiresExclusiveAccess whether this task needs the repo's single-task-at-a-time
     *                                slot (see Repo.addTask/removeTask) -- true for anything that
     *                                writes to the repo (push/pull/commit/checkout/rebase/etc, the
     *                                default), false for read-only tasks like StatusTask/
     *                                GetCommitTask/CommitDiffTask, which would otherwise contend
     *                                with each other (or with repo-open scaffolding) for no real
     *                                safety benefit -- e.g. switching tabs quickly after opening a
     *                                repo could silently drop a tab's data load with only a toast
     *                                ("A task for this repo is already running") as a clue, leaving
     *                                that tab's loading spinner stuck forever.
     */
    public RepoOpTask(Repo repo, boolean requiresExclusiveAccess) {
        mRepo = repo;
        mIsTaskAdded = requiresExclusiveAccess ? repo.addTask(this) : true;
    }

    /** Set once an auth-failure prompt (password/token entry, or GitHub sign-in #148) is being
     * shown for this operation, so onPostExecute doesn't stack a generic error dialog on top of it
     * -- the prompt already tells the user what went wrong and what to do about it. */
    private boolean mAuthPromptShown = false;

    protected void onPostExecute(Boolean isSuccess) {
        super.onPostExecute(isSuccess);
        mRepo.removeTask(this);
        if (!isSuccess && !isTaskCanceled() && !mAuthPromptShown) {
            if (mException == null) {
                if (mErrorRes != 0) {
                    // showError takes the title first; passing mErrorRes first put the specific
                    // message in the dialog title and "Error occurred" in its body
                    BasicFunctions.showError(BasicFunctions.getActiveActivity(), getErrorTitleRes(), mErrorRes);
                } else {
                    // No specific message: show the task's error title as the body under the
                    // default title, so the dialog isn't left with an empty body
                    BasicFunctions.showError(BasicFunctions.getActiveActivity(), 0, getErrorTitleRes());
                }
            } else {
                // Title first, like showError. The reversed order showed "Error occurred" twice
                // (as the title and as the first line of the body) and put a specific message
                // such as "Pull failed" in the title; a 0 message is skipped by ErrorDialog
                BasicFunctions.showException(BasicFunctions.getActiveActivity(), mException,
                        getErrorTitleRes(), mErrorRes);
            }
        }
        if (isSuccess && mSuccessMsg != 0) {
            BasicFunctions.getActiveActivity().showToastMessage(mSuccessMsg);
        }        recountSyncCounts();
    }

    /** Any task can change what the repo screen's toolbar counts (changed files, commits to push
     * or pull), including file operations that don't refresh the screen themselves. */
    private void recountSyncCounts() {
        if (!(BasicFunctions.getActiveActivity() instanceof MainActivity)) return;
        RepoDetailActivity host = ((MainActivity) BasicFunctions.getActiveActivity()).getCurrentRepoDetailHost();
        if (host != null && host.getRepo().getID() == mRepo.getID()) {
            host.getViewModel().refreshSyncCounts(mRepo);
        }
    }

    protected void setSuccessMsg(int successMsg) {
        mSuccessMsg = successMsg;
    }

    public void executeTask() {
        if (mIsTaskAdded) {
            super.executeTask();
            return;
        }
        BasicFunctions.getActiveActivity().showToastMessage(
                R.string.error_task_running);
    }

    /** Convenience overload for operations with exactly one remote in play (clone), where
     * mRepo.getRemoteURL() (the repo's own stored URL) already is that remote's URL. Anything
     * that operates against a specific named remote on a repo that can have several (push,
     * pull, fetch) must go through {@link #setCredentials(TransportCommand, String)} instead --
     * see its doc comment for why. */
    protected void setCredentials(TransportCommand command) {
        setCredentials(command, mRepo.getRemoteURL());
    }

    /** The remote URL credentials were last resolved for, so credentials typed into the password
     * prompt after an auth failure are remembered for that remote's host (see RepoRemoteOpTask). */
    protected String mCredentialRemoteUrl;

    /** Credentials are resolved per remote host (connected account first, then this repo's
     * credentials for that host), so a repo with e.g. a GitHub and a GitLab remote sends each
     * host its own credentials (#59, #87). See RepoCredentials for the full lookup order. */
    protected void setCredentials(TransportCommand command, String remoteUrl) {
        mCredentialRemoteUrl = remoteUrl;
        RepoCredentials.Credential credential = RepoCredentials.INSTANCE.resolve(mRepo, remoteUrl);
        if (credential != null) {
            command.setCredentialsProvider(new UsernamePasswordCredentialsProvider(
                    credential.getUsername(), credential.getPassword()));
        } else {
            Timber.d("no CredentialsProvider when no username/password provided");
        }
    }

    /** True if {@code t}'s cause chain is a TLS/certificate validation failure, i.e. the server's
     * certificate could not be trusted (self-signed, unknown CA, or otherwise unvalidated). Used to
     * offer the user a "trust this server" retry instead of a dead-end error (#56). Matched by type
     * name and message so it does not depend on importing provider-internal exception classes. */
    protected static boolean isSslTrustError(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            String cls = c.getClass().getName();
            if (cls.contains("SSL") || cls.contains("CertPathValidator")
                    || cls.contains("CertificateException")) {
                return true;
            }
            String msg = c.getMessage();
            if (msg != null && msg.toLowerCase(Locale.ROOT).contains("ssl")) {
                return true;
            }
            if (c.getCause() == c) {
                break;
            }
        }
        return false;
    }

    /** A 64-hex-character run, i.e. a SHA-256 object id. JGit only ever produces 40-hex SHA-1 ids,
     * so one appearing in an error message is a strong sign the remote is a SHA-256 repository. */
    private static final Pattern SHA256_OBJECT_ID = Pattern.compile("\\b[0-9a-f]{64}\\b");

    /** True if {@code t}'s cause chain looks like JGit failing to read a ref advertisement because
     * of an object format it does not support (SHA-256). JGit surfaces this differently depending on
     * the protocol version the server negotiates: a pkt-line "Short read of block" on protocol v2,
     * or an "Invalid ref advertisement line" / "Invalid id" carrying a 64-hex object id on v0. None
     * of these are unique to SHA-256, so callers should confirm the remote's object format before
     * acting on it (see eclipse-jgit/jgit#73, #126). */
    protected static boolean isLikelyObjectFormatError(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            String msg = c.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(Locale.ROOT);
                if (lower.contains("short read of block")
                        || lower.contains("invalid ref advertisement line")
                        || lower.contains("invalid id")
                        || SHA256_OBJECT_ID.matcher(msg).find()) {
                    return true;
                }
            }
            if (c.getCause() == c) {
                break;
            }
        }
        return false;
    }

    protected void handleAuthError(OnPasswordEntered onPassEntered) {
        String msg = mException.getMessage();
        Timber.w("clone Auth error: %s", msg);

        if (msg == null || ((!msg.contains("Auth fail"))
                && (!msg.toLowerCase(Locale.ROOT).contains("auth")))) {
            return;
        }

        // An auth prompt is about to be shown; keep onPostExecute from stacking a generic error
        // dialog on top of it.
        mAuthPromptShown = true;

        String errorInfo = null;
        if (msg.contains("Auth fail")) {
            errorInfo = BasicFunctions.getActiveActivity().getString(
                    R.string.dialog_prompt_for_password_title_auth_fail);
        }

        final me.sheimi.android.activities.SheimiFragmentActivity activity =
                BasicFunctions.getActiveActivity();
        final String errorInfoFinal = errorInfo;

        // On a github.com HTTPS remote with no connected GitHub account, offer OAuth sign-in
        // instead of leaving the user to hunt for a Personal Access Token (#148). GitHub no longer
        // accepts account passwords over HTTPS, so the token prompt alone is a dead end for most.
        if (onPassEntered instanceof RepoRemoteOpTask && shouldOfferGitHubSignIn()) {
            final RepoRemoteOpTask task = (RepoRemoteOpTask) onPassEntered;
            com.manichord.mgit.auth.GitHubSignInPrompt.offer(
                    activity,
                    errorInfoFinal,
                    new Runnable() {
                        @Override
                        public void run() {
                            task.retry();
                        }
                    },
                    new Runnable() {
                        @Override
                        public void run() {
                            activity.promptForPassword(onPassEntered, errorInfoFinal);
                        }
                    });
            return;
        }

        activity.promptForPassword(onPassEntered, errorInfoFinal);
    }

    /** True when the remote that just failed auth is a github.com HTTPS remote and no GitHub
     * account is connected -- the case where OAuth sign-in (#148) is the right fix rather than a
     * password/token prompt. SSH remotes and non-GitHub hosts keep the password path. */
    private boolean shouldOfferGitHubSignIn() {
        String url = mCredentialRemoteUrl;
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        String host;
        try {
            host = new java.net.URI(url).getHost();
        } catch (Exception e) {
            return false;
        }
        if (host == null || !host.toLowerCase(Locale.ROOT).endsWith("github.com")) {
            return false;
        }
        com.manichord.mgit.auth.AccountManager accountManager =
                me.sheimi.sgit.MGitApplication.getContext().getAccountManager();
        if (accountManager == null) {
            return false;
        }
        // Already have a GitHub account but auth still failed? That's a token problem; let the
        // password/token prompt handle it rather than looping the user back through OAuth.
        return accountManager.findAccountForRemoteUrl(url) == null;
    }

    class BasicProgressMonitor implements ProgressMonitor {

        private int mTotalWork;
        private int mWorkDone;
        private int mLastProgress;
        private String mTitle;

        @Override
        public void start(int i) {
        }

        @Override
        public void beginTask(String title, int totalWork) {
            mTotalWork = totalWork;
            mWorkDone = 0;
            mLastProgress = 0;
            if (title != null) {
                mTitle = title;
            }
            setProgress();
        }

        @Override
        public void update(int i) {
            mWorkDone += i;
            if (mTotalWork != ProgressMonitor.UNKNOWN && mTotalWork != 0 && mTotalWork - mLastProgress >= 1) {
                setProgress();
                mLastProgress = mWorkDone;
            }
        }

        @Override
        public void endTask() {
        }

        @Override
        public boolean isCancelled() {
            return isTaskCanceled();
        }

        @Override
        public void showDuration(boolean enabled) {
        }

        private void setProgress() {
            String msg = mTitle;
            int showedWorkDown = Math.min(mWorkDone, mTotalWork);
            int progress = 0;
            String rightHint = "0/0";
            String leftHint = "0%";
            if (mTotalWork != 0) {
                progress = 100 * showedWorkDown / mTotalWork;
                rightHint = showedWorkDown + "/" + mTotalWork;
                leftHint = progress + "%";
            }
            publishProgress(msg, leftHint, rightHint,
                    Integer.toString(progress));
        }

    }

}
