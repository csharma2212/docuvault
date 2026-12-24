# Update v2 — Front & Back Document Pairing and Unified Counting

## Root Cause
When a two-sided physical document (such as an Aadhaar card, PAN card, Driving License, Voter ID, Passport, or Insurance card) is scanned as two separate image files (front face and back face):
1. `StorageCrawler.crawl()` discovers both image files independently.
2. `DocuVaultViewModel` (`scanAndProcessDelta`, `restorePersistedDocuments`) and `ProcessingStateStore` treat each file as an independent `DocumentEntity`.
3. As a result, front and back faces are separated into two entries (or one side fails validation/gets a different name), and all dashboard/tab counters (`totalFiles`, `renamedFiles`, `pendingAiFiles`, `crawledFilesCount`, `Organized (N)`, `Picker`) count the single document as `2` instead of `1`.

## Specification
1. **Front & Back Side Pairing (`DocumentSidePairer`)**:
   - Pair front and back image files (`jpg`, `jpeg`, `png`) belonging to the same document using:
     - Explicit filename side markers (`_Front`/`_Back`, `front`/`back`, `side1`/`side2`, `page1`/`page2`, `p1`/`p2`, `1`/`2` with matching stem in the same directory).
     - Shared strong document identifiers in extracted OCR text (Aadhaar number, PAN, Vehicle Registration, DL/Passport/ID numbers).
     - Complementary front/back OCR cues (e.g., front identity headers/fields vs. back address/UIDAI/authority/signature/terms cues) for images in the same directory captured within a short time window, without merging distinct documents of different categories.
   - Preserve both files on disk (never treat a back face as a duplicate to delete).
2. **Unified Processing, Renaming, Undo & Persistence**:
   - `DocumentEntity` tracks optional back-side metadata (`backPath`, `backName`, `originalBackPath`, `originalBackName`), with `sideCount` (`2` when paired, `1` otherwise).
   - Combine extracted text from both front and back faces before validation (`DocumentContentValidator`), classification (`DocumentTaxonomyEngine`), and naming (`GeminiNamingClient` / `LocalLlmNamingClient`).
   - Rename both files consistently using `<ProposedName>_Front.<ext>` and `<ProposedName>_Back.<ext>` via `PhysicalRenamer`, and revert both files together on `undoRename`.
   - Persist `backPath`, `backOriginalName`, and `backRenamedName` in `ProcessingStateStore` (`file_summaries`) and mark both storage keys in `processed_status_map` so restarts and subsequent delta scans keep both sides unified as 1 document.
3. **Unified Counting, UI & Picker / SAF**:
   - Count each paired front+back document as **1** across `totalFiles`, `renamedFiles`, `pendingAiFiles`, `crawledFilesCount`, `Organized (N)`, and `Crawler (N)`.
   - Display a `2 SIDES` (`Front + Back`) badge on `DocumentCard` with an option to open either side.
   - When selecting a paired document in **Picker** (`ACTION_GET_CONTENT` or `ACTION_SEND`), attach **both** front and back file URIs.
   - In `DocuVaultDocumentsProvider`, exclude secondary back-side paths that are already paired with a primary document or expose them cleanly without double-counting.
