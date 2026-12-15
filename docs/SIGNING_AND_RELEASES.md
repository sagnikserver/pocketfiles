# Signing, Key Backup, and GitHub Releases Guide

## 1. Keep One Signing Key & Application ID Forever
Android only allows an in-place update when the new APK has:
- The exact same `applicationId` (`com.pocketfiles.explorer`)
- A strictly higher `versionCode` than the installed app
- The **exact same release signing certificate**

Never lose your release keystore. If you lose it, you cannot update existing installs without uninstalling first (which deletes app settings and remembered folder permissions).

## 2. Generate and Back Up Your Release Keystore
Run this locally (outside git, or in a gitignored folder like `local-signing/`):

```powershell
& "E:\Program Files\Android Studio\jbr\bin\keytool.exe" -genkeypair -v `
  -keystore local-signing/pocketfiles-release.jks `
  -keyalg RSA -keysize 4096 -validity 10000 `
  -alias pocketfiles
```

Back up immediately:
1. Copy `pocketfiles-release.jks` to an encrypted USB drive or password manager file vault.
2. Store the keystore password, key alias, and key password in your password manager.
3. Verify `.gitignore` excludes `*.jks`, `*.keystore`, and `keystore.properties` (never commit them).

## 3. Configure GitHub Actions Secrets
Encode the `.jks` file to Base64 (PowerShell):
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("local-signing\pocketfiles-release.jks")) | Set-Clipboard
```

In your GitHub repository → **Settings → Secrets and variables → Actions**, add:
- `ANDROID_KEYSTORE_BASE64`: Base64 contents from clipboard
- `ANDROID_KEYSTORE_PASSWORD`: your keystore password
- `ANDROID_KEY_ALIAS`: e.g. `pocketfiles`
- `ANDROID_KEY_PASSWORD`: your key password

### Keeping Source Private with a Separate Public Releases Repo
If your source repository is **private**:
1. Create a separate **public** empty repository (e.g. `yourname/pocketfiles-releases`) for APK + `version.json` releases only.
2. Create a fine-grained GitHub Personal Access Token (PAT) scoped ONLY to that public releases repo with **Contents: Read and write**.
3. Save that PAT in the private source repo's Actions secrets as `RELEASES_REPO_TOKEN`.
4. When running the **Build and Publish Signed Release** workflow manually, enter `yourname/pocketfiles-releases` in the `releases_repo` input.
5. In the Android app: **Settings → Check for updates**, set repository to `yourname/pocketfiles-releases`.

## 4. Publishing an Update
1. Open GitHub → **Actions → Build and Publish Signed Release → Run workflow**.
2. Enter a higher `version_code` (e.g. `2`, then `3`, etc.) and `version_name` (e.g. `1.0.1`).
3. Add release notes and (optionally) `releases_repo`.
4. Once published, open PocketFiles on your phone → **Settings → Check for updates**.
