# Update v9 — v1.5.0 Data-Type Tabs, Common Search & Preview, Merged Front/Back & Anchor Disambiguation

## Specification
1. **Data-Type Tabs & Common Search (`DocumentSearchEngine`, `MainActivity`)**:
   - Replace the file-type dropdown with scrollable data-type tabs: `All`, `Image`, `PDF`, `JSON`, `DOCX`, `XLSX`, `Other`.
   - Share a common search query, data-type tab, category filter, and sort state across Processed, Pending, and Picker views.
2. **Post-Install Reset (`app/build.gradle.kts`, `AppStorageMigration`)**:
   - Bump `versionCode = 6`, `versionName = "1.5.0"`, and update `AppStorageMigration` (`cleaned_for_version_6`) so previously processed files are reverted and re-picked on install.
3. **Single Merged File for Front & Back (`ImageDocumentOptimizer`, `DocuVaultViewModel`)**:
   - Merge paired front and back images vertically into 1 single upright (`0°`) PNG (`<BaseName>.png`, `< 2 MB`) and 1 single 2-page PDF (`<BaseName>.pdf`, `< 2 MB`), deleting the separate source files and counting the merged document as `1`.
   - For every image and PDF document, generate both optimized PNG and PDF versions (`< 2 MB`), and resolve the preferred file format matching the active data-type tab.
4. **Common Preview Pane with Visual Preview & Previous/Next Arrows (`DocuVaultComponents`, `MainActivity`)**:
   - Tapping any card in Organized (processed/pending) or Picker opens the common `DocumentReviewDialog` preview pane showing an in-app upright bitmap preview (for images and PDFs), metadata, external open button, and `◀` / `▶` navigation buttons.
5. **Improved Anchor & Renaming Disambiguation (`DocumentAnchorDetector`, `DocumentTaxonomyEngine`)**:
   - Prevent Birth Certificates, ITR Returns, TRACES/Form 16, Aadhaar Update Forms, Police Verification certificates, and IGL/utility bills that mention an Aadhaar number from being misclassified as `Aadhar_Card`.
