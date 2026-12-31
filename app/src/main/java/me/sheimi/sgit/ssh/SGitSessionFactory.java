package me.sheimi.sgit.ssh;

import org.apache.sshd.common.util.io.PathUtils;
import org.eclipse.jgit.errors.TransportException;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.RemoteSession;
import org.eclipse.jgit.transport.SshSessionFactory;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.transport.sshd.SshdSessionFactory;
import org.eclipse.jgit.transport.sshd.SshdSessionFactoryBuilder;
import org.eclipse.jgit.util.FS;

import me.sheimi.sgit.MGitApplication;
import timber.log.Timber;

/**
 * SSH transport for JGit backed by Apache MINA SSHD (JGit's {@code ssh.apache} module).
 *
 * <p>Host keys are checked through {@link HostKeyDatabase}: unknown keys are shown to the user
 * as fingerprints before being trusted, and a changed key is rejected unless the user explicitly
 * trusts the new one.
 */
public class SGitSessionFactory extends SshSessionFactory {

    private final SshdSessionFactory delegate;

    public SGitSessionFactory() {
        PrivateKeyUtils.migratePrivateKeys();
        // Android has no user.home; SSHD throws "No user home folder available" without this.
        // (The GSS auth factory is replaced at build time; see app/build.gradle.kts.)
        PathUtils.setUserHomeFolderResolver(
                () -> MGitApplication.getContext().getFilesDir().toPath());
        delegate = new SshdSessionFactoryBuilder()
                .setHomeDirectory(MGitApplication.getContext().getFilesDir())
                .setSshDirectory(PrivateKeyUtils.getPrivateKeyFolder())
                // All key files in the app's key folder, not just OpenSSH's default names.
                .setDefaultIdentities(ignored -> PrivateKeyUtils.getKeyPaths())
                // keyboard-interactive too: some servers (PAM based, e.g. some Debian setups)
                // only offer that for passwords
                .setPreferredAuthentications("publickey,keyboard-interactive,password")
                .setServerKeyDatabase((homeDir, sshDirectory) -> new HostKeyDatabase())
                .build(null);
    }

    @Override
    public String getType() {
        return delegate.getType();
    }

    @Override
    public RemoteSession getSession(URIish uri, CredentialsProvider credentialsProvider,
            FS fs, int tms) throws TransportException {
        // Answer key passphrases from saved passphrases and passwords from the git command's own
        // credentials (#109, #118).
        CredentialsProvider wrapped = new SshCredentialsProvider(
                credentialsProvider, MGitApplication.getSshCredentialsProvider());
        try {
            return delegate.getSession(uri, wrapped, fs, tms);
        } catch (TransportException e) {
            throw e;
        } catch (Exception | LinkageError e) {
            // LinkageError covers NoClassDefFoundError/ExceptionInInitializerError from
            // optional Java SE APIs missing on Android, without swallowing OOM/StackOverflow.
            // TransportGitSsh wraps any non-TransportException in the unhelpful
            // "remote hung up unexpectedly", hiding the actual cause (missing class,
            // key loading failure, host key rejection, ...). Re-throw as a
            // TransportException so the real reason reaches the UI.
            Timber.e(e, "SSH session setup failed for %s", uri);
            Throwable root = e;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            String detail = root.getClass().getName()
                    + (root.getMessage() == null ? "" : ": " + root.getMessage());
            TransportException failure = new TransportException(uri, detail);
            failure.initCause(e);
            throw failure;
        }
    }
}
