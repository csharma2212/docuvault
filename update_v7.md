# Update v7 — v1.3.0 Reset, Birth Certificate Naming, Image/PDF-Only Copies, Expandable Cards & Review Navigation

## Specification
1. **Post-Install Reset for Re-Picking (`app/build.gradle.kts`, `AppStorageMigration`)**:
   - Bump `versionCode` to `4` and `versionName` to `"1.3.0"`.
   - Update `AppStorageMigration` (`cleaned_for_version_4`) so previously processed files are reverted to their original names and cleared from `docuvault_state_prefs` on install for re-picking and re-processing.
2. **Birth Certificate vs. Aadhaar Disambiguation (`DocumentAnchorDetector`, `DocumentTaxonomyEngine`)**:
   - Add `scoreBirthCertificate(...)` to `DocumentAnchorDetector` so Birth Certificates mentioning parent/child Aadhaar numbers are locked as `BirthCertificate` (`<FirstName>_Birth_Certificate_<DDMMMYY>`) instead of `Aadhaar`.
3. **PNG & PDF Copies Only for Image and PDF Files (`ImageDocumentOptimizer`, `DocuVaultViewModel`)**:
   - For image files (`jpg`, `jpeg`, `png`): produce orientation-0 PNG(s) and PDF, each `< 2 MB`.
   - For PDF files (`pdf`): produce an optimized PDF (`< 2 MB`) and orientation-0 PNG preview (`< 2 MB`).
   - For all other file types (`docx`, `doc`, `xlsx`, `xls`, `pptx`, `ppt`, `txt`, `csv`, `json`): rename physically only as per data type without creating PNG or PDF copies.
4. **Expandable/Collapsible Image & PDF Structure (`DocuVaultComponents`)**:
   - `DocumentCard` provides an expandable/collapsible `Files (N)` section for image and PDF documents that have PNG/PDF/Back companion files, allowing each file version to be opened individually.
5. **Previous / Next Review Navigation (`MainActivity`, `DocuVaultComponents`)**:
   - Reviewing a processed document opens a Review Dialog with `Previous` and `Next` navigation buttons to step through processed files, along with document summary, reason, and file-open actions.
