# Update v5 — v1.2.0 Offline-Only Processing & Post-Install Reset

## Specification
1. **Version Bump (`app/build.gradle.kts`)**:
   - Increment `versionCode` from `2` to `3` and `versionName` from `"1.1.0"` to `"1.2.0"`.
2. **One-Time Post-Install Reset (`AppStorageMigration`)**:
   - On first launch after installing `versionCode = 3` (`KEY_CLEANED_V3`):
     - Read persisted `file_summaries` and revert any previously renamed files (and paired back files) on disk back to their `originalName` / `backOriginalName` via `PhysicalRenamer.revertRename`.
     - Cancel any scheduled `ApiUpgradeWorker` and clear any saved `GeminiApiKeyStore` key.
     - Clear `cacheDir`, `codeCacheDir`, `filesDir`, and all `shared_prefs` files except `docuvault_migration_prefs`.
3. **Offline-Only Processing (`DocuVaultViewModel`, `MainActivity`, `DocuVaultComponents`)**:
   - Remove online/API processing from the UI and ViewModel:
     - TopAppBar badge updated from `Local + API` to `Offline Only`.
     - Removed Google AI Studio API key fields and `Use API` option from `SettingsDialog` and the processing prompt.
     - `DocuVaultViewModel.startProcessing(...)` always executes offline/local processing, never calls `GeminiNamingClient`, and never schedules `ApiUpgradeWorker` or `ApiUpgradeNotification`.
