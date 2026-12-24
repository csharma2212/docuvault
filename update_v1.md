# Update v1 — Virtual Category Folders & Sorting in `DocuVaultDocumentsProvider`

## Context & Problem
When external apps open Android's system file picker (`DocumentsUI` via `ACTION_OPEN_DOCUMENT` or `ACTION_GET_CONTENT`), `DocumentsUI` controls the UI chrome and does not always display a search bar (or hides it in certain views/OEM skins). Previously, `DocuVaultDocumentsProvider` exposed only a single flat root (`docuvault_dir_root`) listing all documents unsorted, making it difficult to locate a specific document without search.

## Specification
1. **Reversible Feature Toggle**:
   - Add a `VIRTUAL_CATEGORY_FOLDERS_ENABLED` flag (default `true`) in `DocuVaultDocumentsProvider` so virtual category folders can be cleanly disabled/reverted back to the flat-list behavior if needed.
2. **Virtual Category & Recent Folders**:
   - Under `ROOT_DOC_ID` (`docuvault_dir_root`), when `VIRTUAL_CATEGORY_FOLDERS_ENABLED` is `true`, `queryChildDocuments` exposes:
     - `Recent` (`docuvault_dir_recent`) — documents sorted newest-first (`lastModifiedMs` descending, up to 50).
     - Non-empty `DocumentCategory` folders (`docuvault_dir_cat_<CATEGORY_NAME>`), ordered by `DocumentCategory.entries`, each showing its display name and item count in `COLUMN_SUMMARY`.
   - `queryDocument` resolves both `ROOT_DOC_ID`, `docuvault_dir_recent`, and `docuvault_dir_cat_<CATEGORY_NAME>` directory rows, as well as individual file rows.
   - `queryChildDocuments` for a category folder returns only files belonging to that `DocumentCategory` (parsed from `file_summaries` `"category"` field, defaulting to `DocumentCategory.OTHER`).
3. **Sorting & Search**:
   - Respect `sortOrder` when provided (e.g., `last_modified DESC`, `_display_name ASC/DESC`, `_size DESC/ASC`), defaulting to newest-first (`lastModifiedMs` descending).
   - `querySearchDocuments` continues to use `DocumentSearchEngine.search(docs, query)` across all persisted documents regardless of folder view.
   - Fix `loadPersistedDocuments()` to parse the persisted `"category"` field from `file_summaries` instead of hardcoding `DocumentCategory.OTHER`.
