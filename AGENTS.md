# Project Workflow Rules

## Incremental Update & README Consolidation
1. **Before Implementing Fixes or New Features**:
   - Create a temporary versioned update file at the project root (`update_v1.md`, `update_v2.md`, etc., incrementing the version number based on existing `update_v*.md` files).
   - Document the defect root cause or new feature specification in that file, then implement the code changes based on it.
2. **When "Update README" Is Requested**:
   - Merge all `update_v*.md` files into `README.md` so `README.md` reflects the latest instructions, architecture, and features.
   - Remove any outdated or irrelevant statements from `README.md`.
   - Delete all temporary `update_v*.md` files from the project once the merge is complete.
