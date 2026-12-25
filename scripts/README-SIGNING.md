# One-time Windows release signing setup

1. Sign in to your GitHub account in your browser.
2. Run SETUP-SIGNING.cmd from the extracted setup folder. Type CREATE only if you have never created the permanent CaraTiempo key before.
3. The script generates a private key on your PC, saves a backup in %LOCALAPPDATA%\CaraTiempo\Signing\signing-bundle.json and copies the bundle to your clipboard. In the GitHub secret page opened by the script, enter CARATIEMPO_SIGNING_BUNDLE as the name and paste the clipboard contents as the secret value. Save the secret. Never paste it anywhere else.
4. Return to the setup window and press Enter to clear the clipboard and open GitHub Actions. Choose Run workflow on main.
5. When the build succeeds, download the APK from GitHub Releases. The old debug build may need to be uninstalled once because its signing key was temporary. Your locally saved settings will be removed, but online accounts and contacts are unaffected.
6. Install the new APK. Future releases can be installed over it from Settings > App updates.

Keep a secure offline backup of signing-bundle.json; it contains the private release key and its password. Do not publish it, share it, or regenerate it. If the secret ever needs restoring, use this exact backup. The release workflow blocks changes to the signing certificate after the first release. It does not overwrite published versions.

The website/backend does not need to be redeployed for this update. Android will prompt for installation and may request permission to install apps from CaraTiempo.
