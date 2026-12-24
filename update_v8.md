# Update v8 — v1.4.0 Version Bump & Post-Install Reset

## Specification
1. **Version Bump (`app/build.gradle.kts`)**:
   - Increment `versionCode` from `4` to `5` and `versionName` from `"1.3.0"` to `"1.4.0"`.
2. **One-Time Post-Install Reset (`AppStorageMigration`)**:
   - Update migration flag to `cleaned_for_version_5` so installing `v1.4.0` reverts previously renamed files to their original names and clears `docuvault_state_prefs`, `cacheDir`, `codeCacheDir`, and `filesDir` for fresh offline-only processing.
