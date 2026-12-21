# Changelog

All notable changes to Gitling are documented here, newest first. This is generated from the
in-app "What's New" history (`app/src/main/java/com/manichord/mgit/whatsnew/WhatsNewContent.kt`)
and the per-release notes under `fastlane/metadata/android/en-US/changelogs/`; update this file
as part of cutting each release (see `docs/agents/release-process.md`).

## 1.0.68 - 2026-12-21
- Clone repositories from nostr:// addresses (Nostr NIP-34).
- Clone from Git servers on your local network on Android 17, which now blocks local connections unless you grant a new permission.
- Added Traditional Chinese (Taiwan) translation.
- Long file names in the Files list now wrap instead of being cut off.

## 1.0.67 - 2026-11-27
- Connect to servers with self-signed or untrusted HTTPS certificates, after confirming you trust them.
- Clearer message when cloning a SHA-256 repository, instead of a confusing error.
- Fixed a crash on first launch when setting up the repository database.
- Fixed a crash when cloning very large repositories.
- Fixed an out-of-memory crash when opening very large repositories.
- Fixed a crash on Android 6 and 7 caused by an unsupported file API.

## 1.0.66 - 2026-11-17
- Choose the app's language in Settings, separately from your device language.
- Right-to-left layout support: the app now mirrors fully in Arabic and Hebrew, and both are back in the language list.
- Clone large repositories faster with a shallow clone option, and see progress from the moment a clone starts.
- Import SSH keys using your device's file picker.
- Sign in to SSH servers that prompt for your password interactively (keyboard-interactive).
- Fixed a crash on very large repositories when counting what's waiting to sync.

## 1.0.65 - 2026-10-20
- A refreshed look built on Material 3 Expressive across the repo list, repo screen, settings and home screen widget.
- Pull, Commit and Push are now one tap away on the repo screen, with counts of what's waiting to pull, push and commit.
- The operations menu is grouped into sections and translated, with Delete repository set apart.
- Fixed cloning, pulling and pushing over SSH with a username and password.
- Fixed executable files showing as modified after moving repos to or from shared storage.
- Fixed Diff in the operations menu not opening the Commits tab.

## 1.0.64 - 2026-10-19
- Import an existing repository from a folder on your device or a ZIP file, for example to bring repos over from MGit.
- The console now supports git submodule status, init and update.
- Fixed the status bar icons being hard to see in light mode on Android 15 and newer.
- Fixed Spanish showing "Romper" instead of "Cancelar" on Cancel buttons, and translated a few remaining English texts in Spanish and Korean.

## 1.0.63 - 2026-10-19
- Gitling no longer asks for the photos and videos permission. On Android 13 and newer, if an image another app added to a repo can't be read, a "Fix access" button repairs it in one step.
- Fixed turning "Make repos visible to other apps" on or off leaving repos half moved when a file couldn't be copied.
- Passwords typed into the login prompt are now remembered per remote host, so a repo with remotes on different hosts uses the right login for each.
- Every option in the file long-press menu now shows in all languages, and "Make executable" now takes effect.
- Fixed a crash when the screen changed (for example switching dark mode or language) while an error was showing.
- Fixed error messages showing "Error occurred" twice.

## 1.0.62 - 2026-09-30
- Tap the path bar on the Files tab to jump straight to a folder (contributed by BugeStudioTeam).
- You can now drag and drop text from other apps into any text field.
- Fixed a crash when renaming a branch or tag, which could leave the repository pointing at a missing branch.
- Fixed a crash when searching commits quickly.
- Fixed typing in the commit author field being interrupted by the suggestion list.
- Clearer error message when cherry-picking a commit that doesn't exist.
- The git console now keeps a separate history for each repository.

## 1.0.61 - 2026-09-23
- Updated a core security library to include upstream compatibility improvements for newer Android devices with 16 KB memory pages.

## 1.0.60 - 2026-09-22
- Added a Rename option to the file long-press menu.
- Fixed saved credentials being applied to the wrong remote when a repo has more than one.
- Fixed the repo operations menu opening on the wrong side of the screen.
- Fixed a crash opening the Commits tab on a repository with no commits yet.
- Repo images no longer show up in your phone's gallery when "Make repos visible to other apps" is on.
- Fixed the system back button on the Files tab to go up a folder instead of leaving the screen.

## 1.0.58 - 2026-08-04
- Fixed a crash staging certain files (small text files with a .gitattributes filter or needing line-ending conversion) on Android 12 and older.

## 1.0.59 - 2026-08-08
- Your repos now show up as a "Gitling" location in the system Files app and any file picker, so other apps can browse and edit them directly.

## 1.0.57 - 2026-07-30
- Fixed a crash diffing or staging an image when repos are stored in the shared media folder (Settings > Make repos visible to other apps).

## 1.0.56 - 2026-07-22
- Added Arabic language support and Arabic F-Droid store listing, contributed by nemoXdev.

## 1.0.55 - 2026-07-20
- Improved deep-link handling for .git URLs to better match Android's App Links compatibility requirements.

## 1.0.54 - 2026-07-20
- Fixed a crash opening or initializing a repository on Android 12 and older (a gap in JGit's compatibility patch for newer InputStream APIs missing on those versions).

## 1.0.53 - 2026-07-19
- Fixed several rare crashes when reopening a dialog (merge, push, rebase, remove remote, checkout, and file operations) right after the app restarts.
- Fixed a crash showing an error dialog if the app was backgrounded while a clone, pull, or push was still running.

## 1.0.52 - 2026-07-13
- Fixed a crash when tapping Clone or Init before typing a repository name.
- Fixed a crash generating a DSA SSH key with the default key length.
- Fixed a rare crash pulling right after the app restarts.
- The Clone/Init sheet now shows validation errors instead of closing silently.

## 1.0.51 - 2026-07-10
- Properly fixed the widget's refresh button crowding the top-right corner — the 1.0.50 fix didn't actually move it.

## 1.0.50 - 2026-07-08
- Fixed the widget's refresh button crowding the top-right corner.
- Fixed the keyboard covering the Remote URL and Local Path fields when cloning a repository.

## 1.0.49 - 2026-07-07
- Housekeeping release: corrects the What's New entry for 1.0.48, which shipped without it. No functional changes.

## 1.0.48 - 2026-07-07
- Redesigned home screen widget — new Material 3 look with a title bar, always-visible branch and last commit message at every size, and a bigger minimum size for easier reading.

## 1.0.47 - 2026-07-06
- Stage All and Unstage All on the Status screen — bulk-stage or unstage every file in one tap.

## 1.0.46 - 2026-07-06
- Widget now adapts to its size — compact mode at 1 cell tall shows just repo names and status dots; taller sizes show branch name and last commit message.

## 1.0.45 - 2026-07-06
- Removed the automatic "update available" banner from the home screen — check for updates any time from Settings.

## 1.0.44 - 2026-07-06
- Self-hosted Forgejo and Gitea support — add a Custom account type with your instance URL and credentials are applied automatically on clone, fetch, and pull.

## 1.0.43 - 2026-07-06
- Fixed blank File tab after switching to Blame and back — file content now stays visible when returning to the File tab.

## 1.0.42 - 2026-07-03
- fetch and pull commands added to the git console — sync with your remote directly from the Console tab.

## 1.0.41 - 2026-07-03
- Redesigned home screen widget — each repo now shows its branch name, last commit message, and a status indicator (clean vs. dirty).

## 1.0.40 - 2026-07-03
- Git command console — tap the new Console tab inside any repo to run status, log, diff, branch, and stash commands directly in the app. No terminal needed; commands run via JGit and output appears in a monospace session view with quick-action chips and command history.

## 1.0.39 - 2026-07-02
- Tag repositories with labels and filter the list — long-press a repo, tap Tags, and use the filter chips at the top of the repo list

## 1.0.38 - 2026-07-02
- Pin repositories to keep them at the top of the list — long-press a repo and tap Pin, tap Unpin to release

## 1.0.37 - 2026-06-29
- Fixed clone crash on Android 12 (API 31) — JGit now works correctly on all supported Android versions
- Clone button is now always reachable by scrolling the clone sheet

## 1.0.36 - 2026-06-26
- Added Submodule Update action to the repo drawer — init and update submodules in already-cloned repos
- Fixed Clone recursively checkbox not toggling visually

## 1.0.35 - 2026-06-26
- Fixed bright splash screen flash on cold launch in dark mode
- Added monochrome icon for themed home screens on Android 13+

## 1.0.34 - 2026-06-25
- Added a Blame tab to the file viewer -- see which commit last touched each line

## 1.0.33 - 2026-06-25
- Fixed text overflow on long branch/remote/file names and committer names

## 1.0.32 - 2026-06-24
- Redesigned commit rows to show author and date in a two-line layout

## 1.0.30 - 2026-06-23
- Fixed the Cherry Pick dialog's guide text overflowing past the field border

## 1.0.29 - 2026-06-22
- Fixed a crash tapping a repo in the home-screen widget right after the app had been killed in the background

## 1.0.28 - 2026-06-22
- Added a home-screen widget -- shows your repos and whether each has uncommitted changes, tap one to open it. Add it from Settings or your launcher's widget picker

## 1.0.27 - 2026-06-22
- Housekeeping release -- removes an extra metadata block Google's build tooling adds to the downloadable APK (F-Droid's verification rejects it), no user-facing changes

## 1.0.26 - 2026-06-22
- Housekeeping release -- stops stripping debug symbols from bundled third-party native libraries so builds are byte-identical across machines (needed for F-Droid's reproducible-build verification), no user-facing changes

## 1.0.25 - 2026-06-22
- Housekeeping release -- switches the build's required JDK version to one already available on F-Droid's build servers (fixes a build policy conflict there), no user-facing changes

## 1.0.24 - 2026-06-22
- Housekeeping release -- lets the build system auto-download the exact JDK it needs on machines that don't already have it (fixes a build failure on F-Droid's build servers), no user-facing changes

## 1.0.23 - 2026-06-22
- Housekeeping release -- pins the exact JDK used to build the app so different build machines produce identical APKs (needed for F-Droid's reproducible-build verification), no user-facing changes

## 1.0.22 - 2026-06-22
- Fixed a bug where the app could land on a blank screen after Android relaunches it (e.g. after certain system display/font settings change) -- it now correctly reopens to wherever you were

## 1.0.21 - 2026-06-22
- Fixed a crash opening a repo's Files or Status tab right after Android relaunches the app (e.g. after certain system display/font settings change)

## 1.0.20 - 2026-06-22
- Fixed a bug where cloning a new repo after turning on "Make repos visible to other apps" still used the old private location instead

## 1.0.19 - 2026-06-21
- Added a Settings toggle to make repos visible to other apps (e.g. a file manager) -- still no extra permission needed either way, and switching it moves your existing repos automatically

## 1.0.18 - 2026-06-21
- Gitling no longer requests broad storage access -- repos now live in Gitling's own private folder. If you'd picked a custom storage location before, you'll see a one-time notice and need to re-clone repos that were stored there

## 1.0.17 - 2026-06-21
- Added search to the Files and Commits tabs inside a repo -- find a file anywhere in the repo, or a commit by message, author, or hash

## 1.0.16 - 2026-06-21
- Added search to the repo list -- tap the search icon to filter by name, remote, committer, or commit message

## 1.0.15 - 2026-06-21
- Added a "Check for Updates" button in Settings, and the version row there now shows your actual installed version

## 1.0.14 - 2026-06-21
- Gitling now lets you know when a new version is available on GitHub

## 1.0.13 - 2026-06-21
- Picking a new repo storage location now finds and adds any existing repos already there

## 1.0.12 - 2026-06-21
- Fixed a crash opening Push, Pull, Merge, Rebase, Remove Remote, or Checkout from a commit -- sorry about that one

## 1.0.11 - 2026-06-21
- Fixed a newly-connected GitHub account not showing up until the app was restarted
- The repo list's "+" button no longer says "New repo" -- it covers cloning and importing too

## 1.0.10 - 2026-06-21
- Housekeeping release -- no user-facing changes

## 1.0.9 - 2026-06-21
- Housekeeping release -- no user-facing changes

## 1.0.8 - 2026-06-21
- Fixed the file viewer showing a blank page for most files
- Under-the-hood rewrite: the whole app now runs as a single screen with smooth in-app navigation instead of jumping between separate screens

## 1.0.7 - 2026-06-20
- Commit graph now shows branch, tag, and HEAD labels inline, lazygit-style

## 1.0.6 - 2026-06-20
- Commit graph redesigned to match lazygit's compact terminal style -- denser lanes and one line per commit instead of tall cards

## 1.0.5 - 2026-06-20
- You're looking at it -- Gitling now shows what's new after each update

## 1.0.4 - 2026-06-20
- Status now shows a real per-file list -- stage or unstage individual files instead of just two giant diff buttons
- Added icons throughout the repo menu and the Accounts screen's add button

## 1.0.3 - 2026-06-20
- Every dialog in the app now matches Gitling's own look instead of the system default
- Fixed screens not picking up a theme change made elsewhere until restarted

## 1.0.2 - 2026-06-20
- Refreshed repo list with a clearer "New repo" button and GitHub connect banner
- Started migrating dialogs across the app to match Gitling's brand colors

## 1.0.0 / 1.0.1 - 2026-06-20
- Initial Gitling releases (fork of MGit) -- no per-release notes recorded for these two.
