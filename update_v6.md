# Update v6 — Image Orientation Normalization (0°) & Optimized PNG/PDF (< 2 MB)

## Specification
1. **Image Orientation Normalization (`orientation = 0`)**:
   - When processing image documents (`jpg`, `jpeg`, `png`), read the EXIF orientation tag (`ExifInterface.TAG_ORIENTATION`) and transform the decoded `Bitmap` via `Matrix` (rotation/flip) so the pixel data is upright (`0°` orientation) before OCR and output generation.
   - `DocumentTextExtractor` uses the orientation-normalized bitmap for ML Kit OCR when decoding images.
2. **Optimized PNG & PDF Output (`< 2 MB`)**:
   - `ImageDocumentOptimizer` prepares both:
     - **PNG version(s)**: `<BaseName>.png` (or `<BaseName>_Front.png` & `<BaseName>_Back.png` for 2-sided documents), upright (`orientation = 0`), compressed and iteratively downscaled if needed so each PNG is strictly under `2 MB` (`<= 1,950,000` bytes).
     - **PDF version**: `<BaseName>.pdf` (1 page for single-sided, 2 pages Front + Back for 2-sided documents), rendered with upright (`orientation = 0`) bitmaps and iteratively scaled if needed so the PDF is strictly under `2 MB` (`<= 1,950,000` bytes).
   - Both outputs are synced with `MediaStore` via `MediaScannerConnection.scanFile`.
   - `pdfPath` is recorded in `ProcessingStateStore` (`file_summaries`) and excluded from duplicate/pending re-queuing in `DocuVaultViewModel`, `ApiUpgradeWorker`, and `DocuVaultDocumentsProvider`.
