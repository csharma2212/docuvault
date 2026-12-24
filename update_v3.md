# Update v3 — Consistent Naming Across Local and API Processing

## Root Cause
When the same document is processed locally (`DocumentTaxonomyEngine` / `LocalLlmNamingClient`) versus via Gemini API (`GeminiNamingClient`), two divergences caused different filenames to be chosen:
1. `NamingConsistencyGuard.verifyOrCorrect(...)` only rejected LLM suggestions when strong-anchor `forbiddenTokens`, `categoryMismatch`, or `requiredTokens` failed. Whenever `DocumentTaxonomyEngine` had already classified a known document type with high confidence (`!localFallback.isLowConfidence`), Gemini's paraphrased name (e.g., `Chandan_AadhaarCard_2024` vs. `Chandan_Aadhar_Card_01Jan24`) was accepted, causing local and API runs (and `ApiUpgradeWorker`) to produce different names for the same document.
2. In `DocuVaultViewModel`, `LocalLlmNamingClient` was invoked when `localResult.isLowConfidence || anchor == null`, allowing the local LLM to override high-confidence `DocumentTaxonomyEngine` names for document types without an explicit `DocumentAnchorDetector` anchor (e.g., salary slips, utility bills, bank statements).

## Specification
1. **Canonical Name Lock (`NamingConsistencyGuard`)**:
   - When `!localFallback.isLowConfidence`, `NamingConsistencyGuard.verifyOrCorrect(...)` always returns `localFallback.proposedNameWithoutExt` and `localFallback.category` so every recognized document type gets the exact same canonical filename whether processed locally or via API.
   - When `localFallback.isLowConfidence`, preserve anchor validation and normalize LLM-suggested names (strip generic category prefixes such as `Doc_`, `Medical_`, `Finance_`, `Identity_`, `Billing_`, `Property_`, `Travel_`, `Data_`, `Other_`, and deduplicate underscore-separated tokens).
2. **Consistent Local LLM Invocation (`DocuVaultViewModel`)**:
   - Only invoke `LocalLlmNamingClient` when `localResult.isLowConfidence` is `true`, so confident `DocumentTaxonomyEngine` rules are never overridden locally.
