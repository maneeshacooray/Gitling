package me.sheimi.sgit.ssh;

import org.eclipse.jgit.errors.UnsupportedCredentialItem;
import org.eclipse.jgit.transport.CredentialItem;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.URIish;

import java.util.Locale;

/**
 * What an SSH session asks for, answered from the right place: passphrases for the app's
 * private keys from the saved passphrases ({@code keys}), and everything else (the password for
 * password or keyboard-interactive login) from the git command's own credentials, i.e. the
 * username and password entered in the "Needs Authentication" dialog ({@code command}).
 */
class SshCredentialsProvider extends CredentialsProvider {

    private final CredentialsProvider command;
    private final CredentialsProvider keys;

    SshCredentialsProvider(CredentialsProvider command, CredentialsProvider keys) {
        this.command = command;
        this.keys = keys;
    }

    @Override
    public boolean isInteractive() {
        // Apache MINA SSHD checks this before allowing keyboard-interactive auth; this wrapper
        // can answer those prompts from the command's credentials and the saved key passphrases.
        return true;
    }

    @Override
    public boolean supports(CredentialItem... items) {
        for (CredentialItem item : items) {
            if (item instanceof CredentialItem.StringType) {
                continue;
            }
            if (command == null || !command.supports(item)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean get(URIish uri, CredentialItem... items) throws UnsupportedCredentialItem {
        boolean filled = false;
        for (CredentialItem item : items) {
            if (isKeyPassphrase(item)) {
                if (keys != null) {
                    filled |= keys.get(uri, item);
                }
            } else if (item instanceof CredentialItem.StringType) {
                // Keyboard-interactive prompts arrive as StringType with the server's own text
                // (e.g. "Password:" or a PAM prompt). UsernamePasswordCredentialsProvider only
                // answers exactly "Password: ", so phrase-different servers (rsync.net, PAM)
                // failed with "Auth fail for methods ...,keyboard-interactive" (#118).
                filled |= fillFromPassword(uri, (CredentialItem.StringType) item);
            } else if (command != null && command.supports(item)) {
                filled |= command.get(uri, item);
            }
        }
        return filled;
    }

    /** Answers a keyboard-interactive prompt with the password the user entered (held by the git
     * command's own credentials provider). */
    private boolean fillFromPassword(URIish uri, CredentialItem.StringType item) {
        if (command == null) {
            return false;
        }
        CredentialItem.Password password = new CredentialItem.Password();
        try {
            if (command.get(uri, password) && password.getValue() != null) {
                item.setValue(new String(password.getValue()));
                return true;
            }
            return false;
        } finally {
            password.clear();
        }
    }

    /** JGit asks for a key's passphrase with a prompt containing the key file path. */
    private static boolean isKeyPassphrase(CredentialItem item) {
        return item instanceof CredentialItem.StringType
                && item.getPromptText() != null
                && item.getPromptText().toLowerCase(Locale.ROOT).contains("passphrase");
    }
}
