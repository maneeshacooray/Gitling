package me.sheimi.sgit.database.models;

import com.manichord.mgit.auth.RepoCredentials;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import android.util.SparseArray;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.errors.ConfigInvalidException;
import org.eclipse.jgit.util.FS;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.api.ListBranchCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;

import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import me.sheimi.android.utils.FsUtils;
import me.sheimi.sgit.MGitApplication;
import me.sheimi.sgit.database.RepoContract;
import me.sheimi.sgit.database.RepoDbManager;
import me.sheimi.sgit.exception.StopTaskException;
import me.sheimi.sgit.preference.PreferenceHelper;
import me.sheimi.sgit.repo.tasks.repo.RepoOpTask;
import timber.log.Timber;

/**
 * Model for a local repo
 */
public class Repo implements Comparable<Repo>, Serializable {

    /**
     * Generated serialVersionID
     */
    private static final long serialVersionUID = -4921633809823078221L;

    public static final String TAG = Repo.class.getSimpleName();

    public static final int COMMIT_TYPE_HEAD = 0;
    public static final int COMMIT_TYPE_TAG = 1;
    public static final int COMMIT_TYPE_TEMP = 2;
    public static final int COMMIT_TYPE_REMOTE = 3;
    public static final int COMMIT_TYPE_UNKNOWN = -1;

    private int mID;
    private String mLocalPath;
    private String mRemoteURL;
    private String mUsername;
    private String mPassword;
    private String mRepoStatus;
    private String mLastCommitter;
    private String mLastCommitterEmail;
    private Date mLastCommitDate;
    private String mLastCommitMsg;
    private boolean mPinned;
    private Set<String> mTags;
    private boolean isDeleted = false;

    // lazy load
    private Set<String> mRemotes;
    private Git mGit;
    private StoredConfig mStoredConfig;

    public static final String DOT_GIT_DIR = ".git";
    public static final String EXTERNAL_PREFIX = "external://";
    public static final String REPO_DIR = "repo";
    private static final String NOMEDIA_FILE = ".nomedia";

    private static SparseArray<RepoOpTask> mRepoTasks = new SparseArray<RepoOpTask>();

    public Repo(Cursor cursor) {
        mID = RepoContract.getRepoID(cursor);
        mRemoteURL = RepoContract.getRemoteURL(cursor);
        mLocalPath = RepoContract.getLocalPath(cursor);
        mUsername = RepoContract.getUsername(cursor);
        mPassword = RepoContract.getPassword(cursor);
        mRepoStatus = RepoContract.getRepoStatus(cursor);
        mLastCommitter = RepoContract.getLatestCommitterName(cursor);
        mLastCommitterEmail = RepoContract.getLatestCommitterEmail(cursor);
        mLastCommitDate = RepoContract.getLatestCommitDate(cursor);
        mLastCommitMsg = RepoContract.getLatestCommitMsg(cursor);
        mPinned = RepoContract.getPinned(cursor);
        mTags = parseTags(RepoContract.getTags(cursor));
    }

    private static Set<String> parseTags(String raw) {
        Set<String> tags = new LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) return tags;
        for (String t : raw.split(",")) {
            String trimmed = t.trim();
            if (!trimmed.isEmpty()) tags.add(trimmed);
        }
        return tags;
    }

    private static String serializeTags(Set<String> tags) {
        return String.join(",", tags);
    }

    public Bundle getBundle() {
        Bundle bundle = new Bundle();
        bundle.putSerializable(TAG, this);
        return bundle;
    }

    public static Repo createRepo(String localPath, String remoteURL, String status) {
        return getRepoById(RepoDbManager.createRepo(localPath, remoteURL, status));
    }

    public static Repo importRepo(String localPath, String status) {
        return getRepoById(RepoDbManager.importRepo(localPath, status));
    }

    public static Repo getRepoById(long id) {
        Cursor c = RepoDbManager.getRepoById(id);
        c.moveToFirst();
        Repo repo = new Repo(c);
        c.close();
        return repo;
    }

    public static List<Repo> getRepoList(Context context, Cursor cursor) {
        List<Repo> repos = new ArrayList<Repo>();
        cursor.moveToFirst();
        while (!cursor.isAfterLast()) {
            repos.add(new Repo(cursor));
            cursor.moveToNext();
        }
        return repos;
    }

    public int getID() {
        return mID;
    }

    public String getLocalPath() {
        return mLocalPath;
    }

    public String getDiaplayName() {
        if (!isExternal())
            return mLocalPath;
        String[] strs = mLocalPath.split("/");
        return strs[strs.length - 1] + " (external)";
    }

    public static boolean isExternal(String path) {
        return path.startsWith(EXTERNAL_PREFIX);
    }

    public boolean isExternal() {
        return isExternal(getLocalPath());
    }

    public String getRemoteURL() {
        return mRemoteURL;
    }

    public String getRepoStatus() {
        return mRepoStatus;
    }

    public String getLastCommitter() {
        return mLastCommitter;
    }

    public String getLastCommitterEmail() {
        return mLastCommitterEmail;
    }

    public String getLastCommitMsg() {
        return mLastCommitMsg;
    }

    public String getLastCommitFullMsg() {
	RevCommit commit = getLatestCommit();
	if (commit == null) {
	    return getLastCommitMsg();
	}
	return commit.getFullMessage();
    }

    public Date getLastCommitDate() {
        return mLastCommitDate;
    }

    public String getPassword() {
        return mPassword;
    }

    public String getUsername() {
        return mUsername;
    }

    public void setUsername(String username) {
        mUsername = username;
    }

    public void setPassword(String password) {
        mPassword = password;
    }

    public void cancelTask() {
        RepoOpTask task = mRepoTasks.get(getID());
        if (task == null)
            return;
        task.cancelTask();
        removeTask(task);
    }

    public boolean addTask(RepoOpTask task) {
        if (mRepoTasks.get(getID()) != null)
            return false;
        mRepoTasks.put(getID(), task);
        return true;
    }

    public void removeTask(RepoOpTask task) {
        RepoOpTask runningTask = mRepoTasks.get(getID());
        if (runningTask == null || runningTask != task)
            return;
        mRepoTasks.remove(getID());
    }

    /** Whether this repo's exclusive-task slot (see addTask) is currently held. Used by
     * GitlingDocumentsProvider to refuse external writes while a git operation (checkout,
     * pull, merge, ...) may be rewriting the working tree. */
    public boolean hasOngoingTask() {
        return mRepoTasks.get(getID()) != null;
    }

    public void updateStatus(String status) {
        ContentValues values = new ContentValues();
        mRepoStatus = status;
        values.put(RepoContract.RepoEntry.COLUMN_NAME_REPO_STATUS, status);
        RepoDbManager.updateRepo(mID, values);
    }

    public void updateRemote() {
        ContentValues values = new ContentValues();
        values.put(RepoContract.RepoEntry.COLUMN_NAME_REMOTE_URL,
                getRemoteOriginURL());
        RepoDbManager.updateRepo(mID, values);
    }

    /** Overwrites the stored remote URL (used after resolving a nostr:// address to a git clone
     * URL, so the clone and all later fetch/pull use the resolved URL; see #133). */
    public void setRemoteURL(String url) {
        mRemoteURL = url;
        ContentValues values = new ContentValues();
        values.put(RepoContract.RepoEntry.COLUMN_NAME_REMOTE_URL, url);
        RepoDbManager.updateRepo(mID, values);
    }

    private void writeObject(java.io.ObjectOutputStream out) throws IOException {
        out.writeInt(mID);
        out.writeObject(mRemoteURL);
        out.writeObject(mLocalPath);
        out.writeObject(mUsername);
        out.writeObject(mPassword);
        out.writeObject(mRepoStatus);
        out.writeObject(mLastCommitter);
        out.writeObject(mLastCommitterEmail);
        out.writeObject(mLastCommitDate);
        out.writeObject(mLastCommitMsg);
        out.writeBoolean(mPinned);
        out.writeObject(serializeTags(mTags));
    }

    private void readObject(java.io.ObjectInputStream in) throws IOException,
            ClassNotFoundException {
        mID = in.readInt();
        mRemoteURL = (String) in.readObject();
        mLocalPath = (String) in.readObject();
        mUsername = (String) in.readObject();
        mPassword = (String) in.readObject();
        mRepoStatus = (String) in.readObject();
        mLastCommitter = (String) in.readObject();
        mLastCommitterEmail = (String) in.readObject();
        mLastCommitDate = (Date) in.readObject();
        mLastCommitMsg = (String) in.readObject();
        mPinned = in.readBoolean();
        mTags = parseTags((String) in.readObject());
    }

    public boolean isPinned() {
        return mPinned;
    }

    public void togglePinned() {
        mPinned = !mPinned;
        ContentValues values = new ContentValues();
        values.put(RepoContract.RepoEntry.COLUMN_NAME_PINNED, mPinned ? 1 : 0);
        RepoDbManager.updateRepo(mID, values);
    }

    public Set<String> getLabels() {
        return mTags;
    }

    public boolean hasLabel(String label) {
        return mTags.contains(label);
    }

    public void setLabels(Set<String> labels) {
        mTags = new LinkedHashSet<>(labels);
        ContentValues values = new ContentValues();
        values.put(RepoContract.RepoEntry.COLUMN_NAME_TAGS, serializeTags(mTags));
        RepoDbManager.updateRepo(mID, values);
    }

    @Override
    public int compareTo(Repo repo) {
        return repo.getID() - getID();
    }

    public void deleteRepo() {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                deleteRepoSync();
            }
        });
        thread.start();
    }

    public void deleteRepoSync() {
        if (isDeleted)
            return;
        RepoDbManager.deleteRepo(mID);
        if (!isExternal()) {
            File fileToDelete = getDir();
            FsUtils.deleteFile(fileToDelete);
        }
        isDeleted = true;
    }

    public boolean renameRepo(String repoName) {
        File directory = getDir();
        if (FsUtils.renameDirectory(directory, repoName)) {
            ContentValues values = new ContentValues();
            String oldLocalPath = mLocalPath;
            mLocalPath = isExternal()
                ? EXTERNAL_PREFIX + directory.getParent() + File.separator + repoName
                : repoName;
            values.put(RepoContract.RepoEntry.COLUMN_NAME_LOCAL_PATH, mLocalPath);
            RepoDbManager.updateRepo(getID(), values);
            // Per-host credentials are keyed by local path
            RepoCredentials.INSTANCE.onRepoRenamed(oldLocalPath, mLocalPath);

            return true;
        }

        return false;
    }

    public void updateLatestCommitInfo() {
        RevCommit commit = getLatestCommit();
        ContentValues values = new ContentValues();
        String email = "";
        String uname = "";
        String commitDateStr = "";
        String msg = "";
        if (commit != null) {
            PersonIdent committer = commit.getCommitterIdent();
            if (committer != null) {
                email = committer.getEmailAddress() != null ? committer
                        .getEmailAddress() : email;
                uname = committer.getName() != null ? committer.getName()
                        : uname;
            }
            msg = commit.getShortMessage() != null ? commit.getShortMessage()
                    : msg;
            long date = committer.getWhen().getTime();
            commitDateStr = Long.toString(date);

        }
        values.put(RepoContract.RepoEntry.COLUMN_NAME_LATEST_COMMIT_DATE,
                commitDateStr);
        values.put(RepoContract.RepoEntry.COLUMN_NAME_LATEST_COMMIT_MSG, msg);
        values.put(RepoContract.RepoEntry.COLUMN_NAME_LATEST_COMMITTER_EMAIL,
                email);
        values.put(RepoContract.RepoEntry.COLUMN_NAME_LATEST_COMMITTER_UNAME,
                uname);
        RepoDbManager.updateRepo(getID(), values);
    }

    public String getBranchName() {
        try {
            return getGit().getRepository().getFullBranch();
        } catch (IOException|StopTaskException e) {
            Timber.e(e, "error getting branch name");
        }
        return "";
    }

    public String[] getBranches() {
        try {
            Set<String> branchSet = new HashSet<String>();
            List<String> branchList = new ArrayList<String>();
            List<Ref> localRefs = getGit().branchList().call();
            for (Ref ref : localRefs) {
                branchSet.add(ref.getName());
                branchList.add(ref.getName());
            }
            List<Ref> remoteRefs = getGit().branchList()
                    .setListMode(ListBranchCommand.ListMode.REMOTE).call();
            for (Ref ref : remoteRefs) {
                String name = ref.getName();
                String localName = convertRemoteName(name);
                if (branchSet.contains(localName))
                    continue;
                branchList.add(name);
            }
            return branchList.toArray(new String[0]);
        } catch (GitAPIException|StopTaskException e) {
            Timber.e(e);
        }
        return new String[0];
    }

    private RevCommit getLatestCommit() {
        try {
            Iterable<RevCommit> commits = getGit().log().setMaxCount(1).call();
            Iterator<RevCommit> it = commits.iterator();
            if (!it.hasNext())
                return null;
            return it.next();
        } catch (GitAPIException|StopTaskException e) {
            Timber.e(e);
        }
        return null;
    }

    private RevCommit getCommitByRevStr(String commitRevStr) {
        try {
            Repository repository = getGit().getRepository();
            ObjectId id = repository.resolve(commitRevStr);
            RevWalk revWalk = new RevWalk(getGit().getRepository());
            return (id != null) ? revWalk.parseCommit(id) : null;
        } catch (StopTaskException | IOException e) {
            Timber.e(e, "error parsing commit id: %s", commitRevStr);
            return null;
        }
    }

    public boolean isInitialCommit(String commit) {
        RevCommit revCommit = getCommitByRevStr(commit);
        return revCommit != null && revCommit.getParentCount() == 0;
    }

    public List<Ref> getLocalBranches() {
        try {
            List<Ref> localRefs = getGit().branchList().call();
            return localRefs;
        } catch (GitAPIException|StopTaskException e) {
            Timber.e(e);
        }
        return new ArrayList<Ref>();
    }

    public String[] getTags() {
        try {
            List<Ref> refs = getGit().tagList().call();
            String[] tags = new String[refs.size()];
            // convert refs/tags/[branch] -> heads/[branch]
            for (int i = 0; i < tags.length; ++i) {
                tags[i] = refs.get(i).getName();
            }
            return tags;
        } catch (GitAPIException|StopTaskException e) {
            Timber.e(e);
        }
        return new String[0];
    }

    public String getCurrentDisplayName() {
        return getCommitDisplayName(getBranchName());
    }

    public static int getCommitType(String[] splits) {
        if (splits.length == 4)
            return COMMIT_TYPE_REMOTE;
        if (splits.length != 3)
            return COMMIT_TYPE_TEMP;
        String type = splits[1];
        if ("tags".equals(type))
            return COMMIT_TYPE_TAG;
        return COMMIT_TYPE_HEAD;
    }

    /**
     * Returns the type of ref based on the refs full path within .git/
     * @param fullRefName
     * @return
     */
    public static int getCommitType(String fullRefName) {
        if (fullRefName != null && fullRefName.startsWith(Constants.R_REFS)) {
            if (fullRefName.startsWith(Constants.R_HEADS)) {
                return COMMIT_TYPE_HEAD;
            } else if (fullRefName.startsWith(Constants.R_TAGS)) {
                return COMMIT_TYPE_TAG;
            } else if (fullRefName.startsWith(Constants.R_REMOTES)) {
                return  COMMIT_TYPE_REMOTE;
            }
        }
        return COMMIT_TYPE_UNKNOWN;
    }

    /**
     * Return just the name of the ref, with any prefixes like "heads", "remotes", "tags" etc.
     * @param name
     * @return
     */
    public static String getCommitName(String name) {
        String[] splits = name.split("/");
        int type = getCommitType(splits);
        switch (type) {
            case COMMIT_TYPE_TEMP:
            case COMMIT_TYPE_TAG:
            case COMMIT_TYPE_HEAD:
                return getCommitDisplayName(name);
            case COMMIT_TYPE_REMOTE:
                return splits[3];
        }
        return null;
    }

    /**
     *
     * @param ref
     * @return  Shortened version of full ref path, suitable for display in UI
     */
    public static String getCommitDisplayName(String ref) {
        if (getCommitType(ref) == COMMIT_TYPE_REMOTE) {
            return (ref != null && ref.length() > Constants.R_REFS.length()) ? ref.substring(Constants.R_REFS.length()) : "";
        }
        return Repository.shortenRefName(ref);
    }

    /**
     *
     * @param remote
     * @return null if remote is not found to be a remote ref in this repo
     */
    public static String convertRemoteName(String remote) {
        if (getCommitType(remote) != COMMIT_TYPE_REMOTE) {
            return null;
        } else {
            String[] splits = remote.split("/");
            return String.format("refs/heads/%s", splits[3]);
        }
    }

    public static File getDir(PreferenceHelper preferenceHelper, String localpath) {
        if (Repo.isExternal(localpath)) {
            return new File(localpath.substring(Repo.EXTERNAL_PREFIX.length()));
        }
        File repoDir = preferenceHelper.getRepoRoot();
        if (repoDir == null) {
            // Must go through getDefaultRepoRootDir() (not FsUtils.getExternalDir() directly)
            // so this respects the current useSharedMediaStorage setting -- otherwise every
            // bare-named repo resolves to the private root regardless of the toggle, which is
            // exactly backwards for anything cloned/created *after* flipping it (existing repos
            // get physically moved by moveReposBetweenDefaultRoots(), but that move is wasted if
            // this method still points at the old location for everyday access).
            repoDir = getDefaultRepoRootDir();
            Timber.d("PRESET repo path:"+new File(repoDir, localpath).getAbsolutePath());
            return new File(repoDir, localpath);
        } else {
            repoDir = new File(preferenceHelper.getRepoRoot(), localpath);
            Timber.d("CUSTOM repo path:"+repoDir);
            return repoDir;
        }
    }

    /** The default root all repos live under -- either Android/data/<pkg>/files (private to
     * Gitling, the default) or Android/media/<pkg> (reachable by other apps with their own
     * storage access), per PreferenceHelper.useSharedMediaStorage(). Both are permission-free
     * for Gitling itself; see FsUtils.getMediaDir(). Used both for display (Settings, clone
     * destination) and to detect a stale custom root left over from before repos were
     * restricted to one of these two directories. */
    public static File getDefaultRepoRootDir() {
        PreferenceHelper prefs = ((MGitApplication) MGitApplication.getContext()).getPrefenceHelper();
        boolean shared = prefs.useSharedMediaStorage();
        if (prefs.useSdCardStorage()) {
            File sdDir = FsUtils.getSdCardDir(REPO_DIR, true, shared);
            if (sdDir != null) {
                return sdDir;
            }
            // SD card is selected but not currently present (card removed). Fall back to primary
            // storage so nothing crashes and repos already there stay reachable; repos on the
            // absent card reappear once it is reinserted.
        }
        return shared
                ? FsUtils.getMediaDir(REPO_DIR, true)
                : FsUtils.getExternalDir(REPO_DIR, true);
    }

    /** Keeps a .nomedia marker in the shared-media repos root (Android/media/<pkg>/repo) in step
     * with the "make repos visible to other apps" setting, so gallery apps using the MediaStore
     * index don't list images from inside repos. It lives in the root rather than in each repo so
     * it never shows up as an untracked file in a repo's working tree. Created when {@code
     * sharedMedia} is true, removed when false (without creating the media dir just to check).
     * Does disk I/O, so call it off the main thread. */
    public static void syncNoMediaMarker(boolean sharedMedia) {
        // When shared, the current default root is a media dir (primary or SD card), so put the
        // marker there. When not shared, only the primary media dir needs checking for an old
        // marker to remove (don't create it just to look).
        File root = sharedMedia ? getDefaultRepoRootDir() : FsUtils.getMediaDir(REPO_DIR, false);
        File marker = new File(root, NOMEDIA_FILE);
        try {
            if (sharedMedia) {
                if (!marker.exists() && !marker.createNewFile()) {
                    Timber.w("Could not create %s", marker);
                }
            } else if (marker.exists() && !marker.delete()) {
                Timber.w("Could not delete %s", marker);
            }
        } catch (IOException e) {
            Timber.e(e, "Failed to sync %s", marker);
        }
    }

    /** Moves every bare, root-relative (non-external) repo's directory from one default root to
     * the other -- called when the user flips the "make repos visible to other apps" Settings
     * toggle. Both roots are always accessible to Gitling regardless of the current setting (see
     * getDefaultRepoRootDir()), so this is a real move, not just a migration notice like
     * migrateAwayFromCustomRoot() -- nothing needs to become unreachable here. Skips (and logs)
     * any repo whose destination already exists rather than risk overwriting unrelated data.
     *
     * <p>All or nothing: the two roots are on different mounts, so a move is a copy then a
     * delete, and a copy can fail partway (e.g. on a file Android won't let Gitling read, see
     * FsUtils.findEaccesFile, or a full disk). Then the partial copy is deleted and every repo
     * already moved is moved back, so no repo is left resolving to a half-copied directory.
     * Callers should check for unreadable files first (see BlockedFileRepair) and restore the
     * setting when this fails.
     *
     * @return null if everything moved, else the error that stopped it */
    public static IOException moveReposBetweenDefaultRoots(Context context, File oldRoot, File newRoot) {
        List<Repo> allRepos = Repo.getRepoList(context, RepoDbManager.queryAllRepo());
        List<File[]> moved = new ArrayList<>();
        for (Repo repo : allRepos) {
            if (repo.isExternal()) {
                continue;
            }
            File oldDir = new File(oldRoot, repo.mLocalPath);
            File newDir = new File(newRoot, repo.mLocalPath);
            if (!oldDir.exists() || oldDir.equals(newDir)) {
                continue;
            }
            if (newDir.exists()) {
                Timber.w("Skipping move for %s -- destination already exists: %s", repo.mLocalPath, newDir);
                continue;
            }
            try {
                moveRepoDir(oldDir, newDir);
                moved.add(new File[]{oldDir, newDir});
                ignoreFileModeAndSymlinks(newDir);
            } catch (IOException e) {
                Timber.e(e, "Failed to move repo %s from %s to %s", repo.mLocalPath, oldDir, newDir);
                for (File[] pair : moved) {
                    try {
                        moveRepoDir(pair[1], pair[0]);
                        ignoreFileModeAndSymlinks(pair[0]);
                    } catch (IOException back) {
                        Timber.e(back, "Failed to move %s back to %s", pair[1], pair[0]);
                    }
                }
                return e;
            }
        }
        return null;
    }

    /**
     * Turns off core.filemode and core.symlinks in the repo at {@code repoDir}. Moving a repo
     * between the private and shared roots copies it (they're different mounts), and the copy
     * keeps neither executable bits nor symbolic links; shared storage can't hold them at all. A
     * repo cloned into private storage gets core.filemode = true there, so after a move every
     * executable file showed as modified. Off, git ignores the difference and keeps the modes
     * recorded in the index, which is how repos cloned into shared storage already are. File
     * modes can still be changed through the index ("Make executable").
     *
     * @return true if either setting had to be turned off
     */
    public static boolean ignoreFileModeAndSymlinks(File repoDir) {
        try {
            FileBasedConfig config = new FileBasedConfig(new File(repoDir, DOT_GIT_DIR + "/config"), FS.DETECTED);
            config.load();
            boolean fileMode = config.getBoolean("core", null, "filemode", true);
            boolean symlinks = config.getBoolean("core", null, "symlinks", true);
            if (!fileMode && !symlinks) {
                return false;
            }
            config.setBoolean("core", null, "filemode", false);
            config.setBoolean("core", null, "symlinks", false);
            config.save();
            return true;
        } catch (IOException | ConfigInvalidException e) {
            Timber.e(e, "Could not update the git config in %s", repoDir);
            return false;
        }
    }

    /** One-time pass applying {@link #ignoreFileModeAndSymlinks} to every repo, for repos moved
     * between roots before the move did it: those show executable files as modified until it
     * runs. Does disk I/O, so call it off the main thread. */
    public static void ignoreFileModeInAllRepos(Context context) {
        Cursor cursor = RepoDbManager.queryAllRepo();
        List<Repo> repos = getRepoList(context, cursor);
        cursor.close();
        PreferenceHelper prefs = ((MGitApplication) context.getApplicationContext()).getPrefenceHelper();
        for (Repo repo : repos) {
            File dir = getDir(prefs, repo.mLocalPath);
            if (new File(dir, DOT_GIT_DIR).isDirectory() && ignoreFileModeAndSymlinks(dir)) {
                Timber.i("Turned off core.filemode and core.symlinks in %s", dir);
            }
        }
    }

    /** Rename when possible, otherwise copy then delete. Unlike commons-io's moveDirectory, a
     * failed copy deletes the partial destination, and the source is only deleted once the copy
     * is complete, so an exception always means the source is still whole. A failure deleting
     * the source after a complete copy is only logged: the repo is already whole at newDir. */
    private static void moveRepoDir(File oldDir, File newDir) throws IOException {
        if (oldDir.renameTo(newDir)) {
            return;
        }
        try {
            FsUtils.copyDirectoryThrows(oldDir, newDir);
        } catch (IOException e) {
            FsUtils.deleteDirectory(newDir);
            throw e;
        }
        if (!FsUtils.deleteDirectory(oldDir)) {
            Timber.e("Moved %s but could not delete the original", oldDir);
        }
    }

    /** One-time migration for anyone updating from a build that still let them set a custom
     * repo root: that root is no longer reachable without MANAGE_EXTERNAL_STORAGE, which this
     * app no longer requests. Mirrors the bookkeeping the old (now-removed) setLocalRepoRoot()
     * did when switching roots the other way -- any repo still using a bare, root-relative
     * localPath has its old absolute location baked in via the external:// marker before the
     * preference is cleared, so it keeps pointing at where it actually lives (now inaccessible,
     * but correctly so) instead of silently resolving against the new default root, which could
     * coincidentally collide with an unrelated same-named repo created there later.
     *
     * @return true if a migration actually happened (i.e. there was a custom root configured) */
    public static boolean migrateAwayFromCustomRoot(Context context) {
        PreferenceHelper prefs = ((MGitApplication) context.getApplicationContext()).getPrefenceHelper();
        File oldRoot = prefs.getRepoRoot();
        if (oldRoot == null) {
            return false;
        }

        List<Repo> allRepos = Repo.getRepoList(context, RepoDbManager.queryAllRepo());
        for (Repo repo : allRepos) {
            if (!repo.isExternal()) {
                repo.mLocalPath = EXTERNAL_PREFIX + oldRoot.getAbsolutePath() + "/" + repo.mLocalPath;
                RepoDbManager.setLocalPath(repo.getID(), repo.mLocalPath);
            }
        }
        prefs.setRepoRoot("");
        return true;
    }

    public File getDir() {
        PreferenceHelper prefHelper = ((MGitApplication) MGitApplication.getContext()).getPrefenceHelper();
        return Repo.getDir(prefHelper, getLocalPath());
    }

    public Git getGit() throws StopTaskException {
        if (mGit != null)
            return mGit;
        try {
            File repoFile = getDir();
            mGit = Git.open(repoFile);
            return mGit;
        } catch (IOException e) {
            Timber.e(e);
            throw new StopTaskException();
        }
    }

    public StoredConfig getStoredConfig() throws StopTaskException {
        if (mStoredConfig == null) {
            mStoredConfig = getGit().getRepository().getConfig();
        }
        return mStoredConfig;
    }

    public String getRemoteOriginURL() {
        try {
            StoredConfig config = getStoredConfig();
            String origin = config.getString("remote", "origin", "url");
            if (origin != null && !origin.isEmpty())
                return origin;
            Set<String> remoteNames = config.getSubsections("remote");
            if (remoteNames.size() == 0)
                return "";
            String url = config.getString("remote", remoteNames.iterator()
                    .next(), "url");
            return url;
        } catch (StopTaskException e) {
        }
        return "";
    }

    /** The URL configured for a specific named remote (e.g. "origin", "upstream") -- unlike
     * {@link #getRemoteOriginURL()}, this looks up the remote actually being operated on rather
     * than always falling back to "origin" or the first remote, which matters for credential
     * selection on a repo with more than one remote (see setCredentials() in RepoOpTask). */
    public String getRemoteURL(String remoteName) {
        try {
            StoredConfig config = getStoredConfig();
            String url = config.getString("remote", remoteName, "url");
            return url != null ? url : "";
        } catch (StopTaskException e) {
        }
        return "";
    }

    public Set<String> getRemotes() {
        if (mRemotes != null)
            return mRemotes;
        try {
            StoredConfig config = getStoredConfig();
            Set<String> remotes = config.getSubsections("remote");
            mRemotes = new HashSet<String>(remotes);
            return mRemotes;
        } catch (StopTaskException e) {
        }
        return new HashSet<String>();
    }

    public void setRemote(String remote, String url) throws IOException {
        try {
            StoredConfig config = getStoredConfig();
            Set<String> remoteNames = config.getSubsections("remote");
            if (remoteNames.contains(remote)) {
                throw new IOException(String.format(
                        "Remote %s already exists.", remote));
            }
            config.setString("remote", remote, "url", url);
            String fetch = String.format("+refs/heads/*:refs/remotes/%s/*",
                    remote);
            config.setString("remote", remote, "fetch", fetch);
            config.save();
            mRemotes.add(remote);
        } catch (StopTaskException e) {
        }
    }

    public void removeRemote(String remote) throws IOException {
        try {
            StoredConfig config = getStoredConfig();
            Set<String> remoteNames = config.getSubsections("remote");
            if (!remoteNames.contains(remote)) {
                throw new IOException(String.format("Remote %s does not exist.", remote));
            }
            config.unsetSection("remote", remote);
            config.save();
            mRemotes.remove(remote);
        } catch (StopTaskException e) {
        }
    }

    public void saveCredentials() {
        RepoDbManager.persistCredentials(getID(), getUsername(), getPassword());
    }
}
