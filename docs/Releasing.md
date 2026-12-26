# Releasing

How a version gets from the source to a phone.

## Android

1. Set `versionCode` and `versionName` in `app/build.gradle.kts`, add a `## <version>` section to
   `CHANGELOG.md`, commit and push to `main`. Version names are plain numbers (`3.0.2`): the updater compares
   them number by number.
2. The Build workflow runs the tests and builds the app. It leaves an **unsigned** APK as the
   `countermand-apk` artifact and on the `ci-apk` branch (one commit, replaced on every build).
3. On the machine that holds the release key, when that build has finished:

       COUNTERMAND_KEYSTORE=/path/to/countermand.keystore tools/drop-release.sh

   It signs the APK (`tools/sign-apk.sh`, which refuses an APK built from a different commit), and pushes it
   to the `apk-drop` branch. The Publish APK workflow there creates the release `v<version>` with the
   changelog section as its notes and a `.sha256` file next to the APK, then rebuilds the website.

To sign a build without publishing it, run `tools/sign-apk.sh` on its own; it writes
`release/countermand-<version>.apk`.

The release key is not in this repository and not in GitHub's secrets. Its certificate's SHA-256 is
`41:8A:34:2E:9A:EA:E5:B1:77:BD:06:65:C0:9B:2D:B3:3B:5D:EC:9C:48:6C:CD:C3:7D:88:AA:4E:CD:F3:C2:00`;
`apksigner verify --print-certs` on a real build prints the same digest. Android only installs an update over
an app signed with the same key, so builds signed with any other key need the old app uninstalled first.

The app is not shrunk with R8 yet (see the comment in `app/build.gradle.kts`).

## The updater

The app asks `api.github.com/repos/lionblaze55/countermand/releases/latest` for the newest release, at most
every six hours when it starts, or when Check now is pressed in the menu. If the release's version is higher
than its own and has a file ending in `.apk`, it offers it, downloads it, checks it against the `.sha256`
file published beside it, and hands it to Android's installer. The code is `core/net/Updates.kt` (shared with
the Linux build to come, and tested in `UpdatesTest`) and `app/.../Updater.kt`.

Pre-releases and drafts are never offered: GitHub leaves them out of "latest".

## Website

`site/build.py` builds the site from `site/`, `docs/` (the wiki), `CHANGELOG.md` and the releases on GitHub,
and the Website workflow publishes it to the `gh-pages` branch, which GitHub Pages serves at
<https://lionblaze55.github.io/countermand/>. It runs when any of those change and after every release.

    pip install markdown
    python site/build.py            # writes _site/
    python -m http.server -d _site  # preview at http://localhost:8000

## Linux

Not built yet. The plan is the same as Holotrace's: a `:pc` module, a `tar.gz` made by a pack script and
added to the release by the Publish APK workflow, and the same updater looking for `-linux-x64.tar.gz`.
