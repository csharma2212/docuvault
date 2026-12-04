# DocuVault — Offline-First AI Document Manager for Android

**DocuVault** (`com.docuvault.app`, `v1.1.0`) is an offline-first, privacy-centric document manager and smart file organizer for Android (Android 8.0 – Android 16, `minSdk 26`, `targetSdk 35`). It continuously crawls local storage, extracts English and Hindi (Devanagari) text on-device, validates real document content, renames files physically on disk using a concise content-driven naming convention, and syncs updates immediately with Android's `MediaStore`.

---

## Key Features

- **Collect First, Then Choose**: Crawls supported files and detects exact duplicates before processing. After collection, choose local-only or API-assisted classification and physical renaming.
- **English & Hindi (Devanagari) OCR + Multi-Format Extraction**:
  - **Images (`jpg`, `jpeg`, `png`)**: On-device ML Kit Latin + Devanagari OCR v2 (printed and handwritten).
  - **PDFs (`pdf`)**: PDFBox Android text extraction (first 3 pages) with automatic **scanned-PDF OCR fallback** (`PdfRenderer` + ML Kit Latin/Devanagari OCR when fewer than 40 non-whitespace characters are extracted).
  - **Office OpenXML (`docx`, `xlsx`, `pptx`)**: Built-in ZIP/XML text extraction.
  - **Text & Structured Data (`txt`, `csv`, `json`)**: Bounded head reads.
- **Hybrid 3-Tier Naming & 4 Accuracy Safeguards**:
  - Uses `<PersonFirstNameOrObject>_<ShortIssuerOrClinic>_<ShortDocType>_<DDMMMYY>` without generic category prefixes (`Doc_`, `Medical_`, `Finance_`, etc.).
  - **Anchor-Weighted Scoring (`DocumentAnchorDetector` + `DocumentTaxonomyEngine`)**: Scores unambiguous domain anchors (`UIDAI`/`Aadhaar`/`आधार`, `PAN`, `Passport`, `DrivingLicense`, `MedicalReport`, `Form16`, `ITR`, `BoardingPass`, `VehicleInsurance`) with header weighting before general keyword rules so stray fine-print words cannot hijack classification, and restricts `personLabelRegex` to same-line separators with field-label stop-words (`Age`, `Sex`, `Dob`, etc.).
  - **Optional On-Device LLM (`LocalLlmNamingClient`)**: Runs local MediaPipe `.task`/`.bin` models when installed in `filesDir/models` or `Documents/DocuVault/models`, falling back seamlessly to `DocumentTaxonomyEngine`.
  - **Locked Type Prompt Hints & Post-LLM Consistency Guard (`NamingConsistencyGuard`)**: Passes confirmed `lockedCategory`/`lockedDocType` into the Gemini prompt and validates LLM outputs against strong document anchors before physical renaming.
- **API-First Gemini Naming, Live Model Discovery & Background Upgrade Cycle**:
  - Local processing performs extraction, classification, and naming on-device without remote requests.
  - When API-assisted processing is active and a **Google AI Studio API key** (stored encrypted via `EncryptedSharedPreferences`) is configured, `GeminiNamingClient` calls `gemini-3.8-flash` first for every valid document—explicitly instructed that the filename must accurately reflect the document's actual contents—and on `503`, `404`, or `429`/`403` quota errors dynamically queries `GET /v1beta/models` (cached 1 hour) to fall back through active `generateContent` Flash/Gemini models.
  - Once quota is exhausted across available models, remaining documents are processed locally (`LOCAL` state) and `ApiUpgradeWorker` (`WorkManager`, `NetworkType.CONNECTED`, 6-hour retry cycle—or **30-minute** retry when all models return `503`) automatically upgrades `LOCAL` / `UNPROCESSED` files to `API` once available, repeating until all valid documents are API-renamed.
  - **Persistent Background Timer Notification (`ApiUpgradeNotification`)**: Whenever the background timer is waiting for reset, an ongoing notification (persisting across app kills, using `POST_NOTIFICATIONS` on Android 13+) displays the total files processed by API so far, pending count, and a live countdown chronometer.
- **Physical On-Disk Renaming, 1-Click Undo & MediaStore Sync**:
  - Renames files directly on storage with `_1`, `_2` collision handling and broadcasts `MediaScannerConnection.scanFile` so third-party apps see new names immediately.
- **Content Validation & Tri-State Storage Persistence**:
  - Filters out non-document images/files (`DocumentContentValidator`) and persists `invalid_paths`, `reverted_paths`, `processed_status_map` (`<dir>|<size>|<lastModified>` -> `"LOCAL"` | `"API"` | `"UNPROCESSED"`), and `file_summaries` (including `source`, `category`, `contentHash`, `apiPrompt`, and `apiResponse`) via `ProcessingStateStore` in `docuvault_state_prefs`.
- **Ranked Multi-Term Search, Dropdown Filters & Sorting**:
  - Order-independent search across filenames and extracted content summaries (`DocumentSearchEngine`), paired with **Type** (`All Types`, `PDF`, `Image`, `Docs / Other`), **Category**, and **Sort** (`Default`, `Name (A–Z)`, `Name (Z–A)`, `Date (Newest)`, `Date (Oldest)`) controls.
- **Binary + Content Deduplication & Full-Device Storage Crawler**:
  - Detects exact binary duplicates via size + SHA-256 **and** near-duplicate viewer-rewritten copies (e.g., iLovePDF cached PDFs) via normalized-text `contentFingerprint` (`Sha256Deduplicator`). Content duplicates are moved directly to the **Duplicates** tab before prompting for API vs. Local processing.
  - Crawls all accessible user directories from `Environment.getExternalStorageDirectory()` (`maxFiles = 2000`) while excluding `/Android` and all `/Android/*` subdirectories, hidden dot-folders, `lost+found`, `cache`, `temp`, `tmp`, and `DocuVault/models`, plus a 15-minute `DeltaCrawlerWorker` and 5-second active delta watcher.
- **Tap-to-Open, SAF System Search & Picker App Selection Modal**:
  - Tap any card to open the file in external apps via `FileProvider` (`Intent.ACTION_VIEW`).
  - Exposes `DocuVaultDocumentsProvider` (`android.provider.DocumentsProvider`) inside Android's **Browse documents** picker (`DocumentsUI`), bringing `DocumentSearchEngine`'s ranked multi-term name + summary search directly to any app's default attachment search bar.
  - Selecting files in the **Picker** tab and tapping **Attach Selected** opens Android's app selection modal (`ACTION_SEND` / `ACTION_SEND_MULTIPLE` with `FileProvider` `FLAG_GRANT_READ_URI_PERMISSION`) or returns results to `ACTION_GET_CONTENT` callers.

---

## Naming Convention & Formulated Rules

```text
<PersonFirstNameOrObject>_<ShortIssuerOrClinic>_<ShortDocType>_<DDMMMYY>
```

| Domain / Document | Formulated Pattern | Example |
| :--- | :--- | :--- |
| **Medical Scan / Rx / Lab** | `<FirstName>_<DrShort>_<ShortClinicOrLab>_<DocType>_<DDMMMYY>` | `Chandan_DrSaxena_NoidaMRI_CTScan_25Jul25.pdf`, `Chandan_LPL_LabReport_03Aug25.pdf` |
| **Hospital Letters & Bills** | `<Hospital>_<ClaimSettlement|CashlessAuth>_..._<DDMMMYY>` / `<FirstName>_<Hospital>_HealthPolicy_Query_<DDMMMYY>` | `ILBS_ClaimSettlement_HealthPolicy_08Oct26.pdf`, `Chandan_Fortis_HealthPolicy_Query_25Jul25.pdf` |
| **Corporate Health Card** | `Samsung_CorpInsurance_FamilyCard_<DDMMMYY>` | `Samsung_CorpInsurance_FamilyCard_01Jan26.pdf` |
| **Tax (Form 16 & ITR)** | `<Samsung|TRACES>_Form16_AY_<YYYY-YY>` / `ITR_AY<YYYY-YY>` | `Samsung_Form16_AY_2026-27.pdf`, `ITR_AY2025-26.pdf` |
| **Investments & Banking** | `<Equities|MutualFunds>_CapitalGain_<DDMMMYY>`, `<FirstName>_<Bank>_Statement_<DDMMMYY>`, `HDFC_Security_MarginStatement_<DDMMMYY>` | `Equities_CapitalGain_04Dec24.xlsx`, `Chandan_ICICI_Statement_31Oct26.pdf` |
| **EPFO & Salary** | `EPFO_Form13_<DDMMMYY>`, `EPFO_Grievance_<DDMMMYY>`, `PPF_Statement_Sapient_<DDMMMYY>`, `Sapient_SalarySlip_<DDMMMYY>` | `EPFO_Form13_12Oct26.pdf`, `Sapient_SalarySlip_13Jan26.pdf` |
| **Identity & Civil** | `<FirstName>_BirthCtfkt_DOI<DDMMMYY>`, `<FirstName>_Aadhar_Update_Form_<DDMMMYY>`, `<FirstName>_Driving_License_<DDMMMYY>`, `MarriageRegistrationCtfkt_<Spouse1>_<Spouse2>_<DDMMMYY>` | `Charuvi_BirthCtfkt_DOI02May19.pdf`, `MarriageRegistrationCtfkt_Amit_Priya_14Feb26.pdf` |
| **Vehicle Insurance** | `<RegNo>_<Insurer>_Policy_<DDMMMYY>` | `UP70GC1986_HDFCErgo_Policy_30Apr26.pdf` |
| **Travel / Boarding Pass** | `<FirstName>_<Airline>_<FlightNo>_<Seat>_BoardingPass_<DDMMMYY>` | `Chandan_IndiGo_6E2134_Seat14A_BoardingPass_29May26.pdf` |
| **Utilities & Resume** | `Allahabad_JalKal_Bill_<DDMMMYY>`, `IGL_Bill_<DDMMMYY>`, `<FirstName>_Resume_<DDMMMYY>` | `Allahabad_JalKal_Bill_02May25.pdf`, `Chandan_Resume_08Mar26.pdf` |

---

## App UI Overview

- **Bottom Navigation Tabs (with live counts)**:
  - `Organized (<renamed>)`: Metrics row, live `BatchProcessingBanner` during active runs, ranked multi-term Search bar with **Type**, **Category**, and **Sort** dropdowns, **Renamed Files** at the top (each card displaying an `API`, `LOCAL`, or `PENDING` badge and a **Prompt & Reply** dialog for API-traced documents), and queued or unresolved documents at the bottom.
  - `Crawler (<found>)`: Live crawler/AI log feed and manual `WorkManager` scan trigger.
  - `Duplicates (<count>)`: Exact SHA-256 duplicate matches with **Delete Copy**.
  - `Picker (<selected>)`: Multi-select document picker supporting `ACTION_GET_CONTENT`.
- **Processing Choice & Settings Dialog** (`Settings` icon in TopAppBar):
  - Once documents are collected, choose **Process Locally** or **Use API**. API processing opens Settings to enter a key when one is not configured.
  - **Google AI Studio API Key**: **Get Free Key** (`https://aistudio.google.com/apikey`), masked input, **Save Key**, and **Remove Saved API Key**.
  - **Storage Access**: Permission status and quick jump to system settings.
  - **Clear App Stored Data**: Delete button that shows a warning confirmation dialog before clearing stored state and re-running crawling/organizing.

---

## Project Structure

```text
app/src/
├── main/
│   ├── AndroidManifest.xml
│   ├── java/com/docuvault/app/
│   │   ├── data/
│   │   │   ├── dedup/Sha256Deduplicator.kt
│   │   │   ├── extractor/DocumentTextExtractor.kt
│   │   │   ├── remote/
│   │   │   │   ├── GeminiApiKeyStore.kt
│   │   │   │   ├── GeminiNamingClient.kt
│   │   │   │   ├── LocalLlmNamingClient.kt
│   │   │   │   └── WebDocumentStructureLookup.kt
│   │   │   └── storage/
│   │   │       ├── AppStorageMigration.kt
│   │   │       ├── DocuVaultDocumentsProvider.kt
│   │   │       ├── PhysicalRenamer.kt
│   │   │       ├── ProcessingStateStore.kt
│   │   │       └── StorageCrawler.kt
│   │   ├── domain/
│   │   │   ├── model/DocumentModels.kt
│   │   │   ├── search/DocumentSearchEngine.kt
│   │   │   └── taxonomy/
│   │   │       ├── DocumentAnchorDetector.kt
│   │   │       ├── DocumentContentValidator.kt
│   │   │       ├── DocumentTaxonomyEngine.kt
│   │   │       ├── NamingConsistencyGuard.kt
│   │   │       └── NamingQualityComparator.kt
│   │   ├── ui/
│   │   │   ├── DocuVaultViewModel.kt
│   │   │   ├── MainActivity.kt
│   │   │   ├── components/DocuVaultComponents.kt
│   │   │   └── theme/DocuVaultTheme.kt
│   │   └── worker/
│   │       ├── ApiUpgradeNotification.kt
│   │       ├── ApiUpgradeWorker.kt
│   │       └── DeltaCrawlerWorker.kt
│   └── res/
│       ├── drawable/ (ic_launcher_background.xml, ic_launcher_foreground.xml, ic_launcher_monochrome.xml)
│       ├── drawable-nodpi/ (ic_launcher_foreground_img.png)
│       ├── mipmap-anydpi-v26/ (ic_launcher.xml, ic_launcher_round.xml)
│       ├── values/ (ic_launcher_background.xml, strings.xml, themes.xml)
│       └── xml/file_paths.xml
└── test/java/com/docuvault/app/DocuVaultUnitTest.kt
```

---

## Build, Test & Install

### Run Unit Tests & Debug APK
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
.\gradlew.bat installDebug
```

### Build Signed Release APK
Release signing reads `keystore.properties` (with `app/docuvault-release.jks`, both excluded from Git via `.gitignore`) and runs R8 minification + resource shrinking:
```powershell
.\gradlew.bat testDebugUnitTest assembleRelease
adb install -r app\build\outputs\apk\release\app-release.apk
```
