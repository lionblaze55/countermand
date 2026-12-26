# Releasing

How a build gets from the source to a phone. Publishing releases on GitHub, the in-app updater and the website
are not set up yet; this page covers what exists.

## Android

1. Set `versionCode` and `versionName` in `app/build.gradle.kts`, commit and push to `main`.
2. The Build workflow runs the rules tests and builds the app. It leaves an **unsigned** APK as the
   `countermand-apk` artifact and on the `ci-apk` branch (one commit, replaced on every build).
3. Sign it on the machine that holds the release key:

       COUNTERMAND_KEYSTORE=/path/to/countermand.keystore tools/sign-apk.sh

   The script refuses an APK that was built from a different commit, signs it, verifies it and writes
   `release/countermand-<version>.apk` with a `.sha256` next to it.

The release key is not in this repository and not in GitHub's secrets. Its certificate's SHA-256 is
`41:8A:34:2E:9A:EA:E5:B1:77:BD:06:65:C0:9B:2D:B3:3B:5D:EC:9C:48:6C:CD:C3:7D:88:AA:4E:CD:F3:C2:00`;
`apksigner verify --print-certs` on a real build prints the same digest. Android only installs an update over
an app signed with the same key, so builds signed with any other key need the old app uninstalled first.

The app is not shrunk with R8 yet (see the comment in `app/build.gradle.kts`).

## Linux

Not built yet. The plan is the same as Holotrace's: a `:pc` module and a `tar.gz` made by a pack script.
