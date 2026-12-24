# Live Interpreter for Android

Live Mandarin and English captions. The server half, a small Cloudflare Worker, lives in its own repository.

This first commit is a faithful reconstruction of the source of v1.5.1, recovered from the released APK. Every string constant and Android API call in the release build is present in this one, except where the decompiler had expanded `try`/`finally` blocks or inlined lambdas.

Build with `./gradlew assembleDebug` or any Gradle 8.10+, JDK 17+ and Android SDK 35.
