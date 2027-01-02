# Setup guide (for beginners)

You do not need to understand the code to get started. You need to install four things and run a few commands. Do them in order.

## What you will install
1. **Git** (saves versions of your project): https://git-scm.com/downloads
2. **Rust** (the language the audio engine uses): https://rustup.rs and follow its instructions
3. **Android Studio** (includes JDK 21 and the Android SDK): https://developer.android.com/studio
4. A **GitHub account**: https://github.com

## Step 1: put the project on your computer
```bash
git clone https://github.com/androidoreo8/Dazz-It-.git
cd Dazz-It-
```

## Step 2: check the Rust part works
```bash
bash scripts/check.sh
```
You should see `All checks passed.` This needs no phone and no Android tools.

## Step 3: install the Android build helpers
In Android Studio: **Settings > Languages & Frameworks > Android SDK > SDK Tools**, tick **NDK (Side by side)** (`27.2.12479018`) and **Android SDK Command-line Tools**, and install **Android API 36** under **SDK Platforms**, then Apply.

Then, in a terminal:
```bash
rustup target add aarch64-linux-android armv7-linux-androideabi
cargo install cargo-ndk --locked
```
Tell your computer where the NDK is (example for Linux/macOS; adjust the path and version):
```bash
export ANDROID_NDK_HOME="$HOME/Android/Sdk/ndk/27.2.12479018"
```

## Step 4: build the engine and generate the Kotlin glue
```bash
DAZZIT_DEBUG=1 bash scripts/build-rust.sh
bash scripts/gen-bindings.sh
```

## Step 5: run the app
1. Open the `Dazz-It-` repository root folder in Android Studio.
2. Plug in your phone with USB debugging on (**Settings > About phone > tap Build number 7 times > Developer options > USB debugging**).
3. Press the green Run button, or build from the terminal with `./gradlew :app:assembleCompact` (or `./gradlew :app:assembleDebug`).
4. In the app, open **Settings → Audio → USB DAC Probe** to check connected audio hardware and the Rust core.

## If something fails
Copy the full error message and paste it to your AI assistant together with [BRIEF.md](../BRIEF.md) and [STATUS.md](../STATUS.md). The first build on a new machine very often needs one small fix; that is normal.

## Windows note
The scripts are bash scripts. Use WSL (Windows Subsystem for Linux) or Git Bash.
