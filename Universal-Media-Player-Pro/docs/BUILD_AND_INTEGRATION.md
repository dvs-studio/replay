# Build and integration

1. Put the delivered ZIP in `incoming/` and run the unzip workflow. It writes only the listed files.
2. Run the existing **build-ump-pro-android** workflow. It runs the native host tests, then `testDebugUnitTest lintDebug assembleDebug assembleRelease`.
3. No new Gradle dependencies. No workflow change: new C++ code is header-only or in files already compiled.
4. `versionCode` is 2, `versionName` 0.2.0. The workflow signs each run with a new key, so uninstall the old build first.

Local host tests, from `Universal-Media-Player-Pro/`:

```sh
g++ -std=c++20 -Wall -Wextra -Iapp/src/main/cpp tools/native_parser_tests.cpp app/src/main/cpp/{MeshParsers,LegacyMeshParsers,TinyInflate}.cpp -o /tmp/ump-tests && /tmp/ump-tests
```

If CI reports a compile or lint error, send the first error lines back; that is enough to fix it.
