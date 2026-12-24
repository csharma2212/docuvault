# Update v4 — Prevent Duplicate File Creation When Re-Opening Processed Documents

## Root Cause
When an already-processed document is opened in an external viewer app:
1. The viewer may touch the file's `lastModified` timestamp (or metadata/size), which changes `ProcessingStateStore.fileStorageKey(file)` (`<dir>|<length>|<lastModified>`).
2. Because `DocuVaultViewModel` and `ApiUpgradeWorker` only checked `processedStatusMap[fileStorageKey(file)]`, the already-processed file appeared `UNPROCESSED` on the next delta scan, causing it to be re-queued, re-processed, and potentially renamed again (or suffixed with `_1` if a viewer-cached copy existed).
3. `ApiUpgradeWorker` did not check `contentHashToPrimaryPath` before renaming, so a viewer-created copy with identical extracted content could be renamed as `<Name>_1.<ext>` instead of being recognized as a content duplicate.

## Specification
1. **Path-Resilient State Resolution (`ProcessingStateStore.resolveFileState`)**:
   - Check `processedStatusMap[fileStorageKey(file)]` first.
   - If not found (e.g., `lastModified` or `length` changed when opened), fall back to `fileSummariesMap[file.absolutePath]` (and any paired `backPath` entry in `fileSummariesMap`) to resolve `STATE_API` or `STATE_LOCAL` from the persisted `"source"` field.
   - Use `ProcessingStateStore.resolveFileState` in both `DocuVaultViewModel` and `ApiUpgradeWorker` so opening an already-processed document never re-queues or duplicates it.
2. **Content-Duplicate Guard in `ApiUpgradeWorker` & `DocuVaultViewModel`**:
   - Before renaming in `ApiUpgradeWorker`, check if the extracted `contentFingerprint` already maps to a different existing file in `fileSummariesMap`; if so, skip renaming so no `_1` duplicate file is created.
