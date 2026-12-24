package com.docuvault.app

import com.docuvault.app.data.dedup.Sha256Deduplicator
import com.docuvault.app.data.remote.GeminiApiKeyStore
import com.docuvault.app.data.remote.GeminiNamingClient
import com.docuvault.app.data.remote.GeminiNamingResult
import com.docuvault.app.data.remote.WebDocumentStructureLookup
import com.docuvault.app.data.storage.DocuVaultDocumentsProvider
import com.docuvault.app.data.storage.ProcessingStateStore
import com.docuvault.app.data.storage.StorageCrawler
import com.docuvault.app.worker.ApiUpgradeNotification
import com.docuvault.app.domain.model.DocumentCategory
import com.docuvault.app.domain.model.DocumentEntity
import com.docuvault.app.domain.model.ProcessingProgress
import com.docuvault.app.domain.search.DocumentFileTypeFilter
import com.docuvault.app.domain.search.DocumentSearchEngine
import com.docuvault.app.domain.search.DocumentSortOption
import com.docuvault.app.domain.taxonomy.DocumentAnchorDetector
import com.docuvault.app.domain.taxonomy.DocumentContentValidator
import com.docuvault.app.domain.taxonomy.DocumentSidePairer
import com.docuvault.app.domain.taxonomy.DocumentTaxonomyEngine
import com.docuvault.app.domain.taxonomy.NamingConsistencyGuard
import com.docuvault.app.domain.taxonomy.NamingQualityComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DocuVaultUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun medicalCtScan_includesFirstNameDoctorClinicAndDdMmmYy() {
        val result = DocumentTaxonomyEngine.classify(
            extractedText = "Patient Name : CHANDAN SHARMA Report Date/Time : 25-07-2025 Modality : CT Ref. Phys. :DR S SAXENA Noida MRI Diagnostic Centre",
            originalFileName = "scan.pdf",
            extension = "pdf",
            fallbackTimestampMs = 0L
        )
        assertEquals(DocumentCategory.MEDICAL, result.category)
        assertFalse(result.isLowConfidence)
        assertEquals("Chandan_DrSaxena_NoidaMRI_CTScan_25Jul25", result.proposedNameWithoutExt)
    }

    @Test
    fun medicalLabReport_usesShortLplIssuerAndDdMmmYy() {
        val result = DocumentTaxonomyEngine.classify(
            extractedText = "Mr. CHANDAN SHARMA Lab No. 492396003 Reported 3/8/2025 LPL-NOIDA2 LAB",
            originalFileName = "report.pdf",
            extension = "pdf",
            fallbackTimestampMs = 0L
        )
        assertEquals(DocumentCategory.MEDICAL, result.category)
        assertEquals("Chandan_LPL_LabReport_03Aug25", result.proposedNameWithoutExt)
    }

    @Test
    fun zerodhaMarginStatement_usesFirstNameIssuerAndDdMmmYy() {
        val result = DocumentTaxonomyEngine.classify(
            extractedText = "Daily Margin Statement as On Trade Date: 23/10/2026 Name: CHANDAN SHARMA For Zerodha Broking Limited",
            originalFileName = "margin.pdf",
            extension = "pdf",
            fallbackTimestampMs = 0L
        )
        assertEquals(DocumentCategory.FINANCE, result.category)
        assertEquals("Chandan_Zerodha_Margin_23Oct26", result.proposedNameWithoutExt)
    }

    @Test
    fun vehicleInsurance_extractsHyphenatedRegAndShortInsurer() {
        val result = DocumentTaxonomyEngine.classify(
            extractedText = "HDFC ERGO General Insurance Motor Policy Private Car Registration No UP-70-GC-1986 Issuance Date 17/11/2026",
            originalFileName = "policy_doc.pdf",
            extension = "pdf",
            fallbackTimestampMs = 0L
        )
        assertEquals(DocumentCategory.PROPERTY, result.category)
        assertEquals("UP70GC1986_HDFCErgo_Policy_17Nov26", result.proposedNameWithoutExt)
    }

    @Test
    fun boardingPass_extractsFirstNameAirlineFlightSeatAndDdMmmYy() {
        val result = DocumentTaxonomyEngine.classify(
            extractedText = "BOARDING PASS IndiGo Flight 6E 2134 Seat: 14A Passenger: Mr. Chandan Sharma Date 2026-05-29 BLR to DEL",
            originalFileName = "boarding_pass.pdf",
            extension = "pdf",
            fallbackTimestampMs = 0L
        )
        assertEquals(DocumentCategory.TRAVEL, result.category)
        assertEquals("Chandan_IndiGo_6E2134_Seat14A_BoardingPass_29May26", result.proposedNameWithoutExt)
    }

    @Test
    fun hindiDocument_isClassifiedCorrectly() {
        val result = DocumentTaxonomyEngine.classify(
            extractedText = "डॉक्टर वर्मा क्लिनिक प्रिस्क्रिप्शन दिनांक 2026-11-18",
            originalFileName = "scan_hindi.jpg",
            extension = "jpg",
            fallbackTimestampMs = 0L
        )
        assertEquals(DocumentCategory.MEDICAL, result.category)
        assertEquals("Prescription_18Nov26", result.proposedNameWithoutExt)
    }

    @Test
    fun contentDrivenNaming_buildsDescriptiveNameFromUnseenDocumentSummary() {
        val recipe = DocumentTaxonomyEngine.classify(
            extractedText = "CONVECTION MICROWAVE WEIGHT-LOSS RECIPE Spiced Lemon-Garlic Baked Fish 21 Nov 2026",
            originalFileName = "recipe.pdf",
            extension = "pdf",
            fallbackTimestampMs = 0L
        )
        assertEquals(DocumentCategory.OTHER, recipe.category)
        assertFalse(recipe.isLowConfidence)
        assertTrue(recipe.proposedNameWithoutExt.contains("Convection"))
        assertTrue(recipe.proposedNameWithoutExt.endsWith("_21Nov26"))

        val safeQuery = WebDocumentStructureLookup.buildSafeTopicQuery("FibroScan 2 KPa 7.2 Liver Elastography csharma@gmail.com 9911594686")
        assertTrue(safeQuery != null && !safeQuery.contains("@") && !safeQuery.contains("9911594686"))

        val unreadable = DocumentTaxonomyEngine.classify(
            extractedText = "123 456 789",
            originalFileName = "shot.jpg",
            extension = "jpg",
            fallbackTimestampMs = 0L
        )
        assertTrue(unreadable.isLowConfidence)
    }

    @Test
    fun contentValidator_andNamingComparator_andGeminiParsing_work() {
        assertFalse(DocumentContentValidator.isValidDocumentContent("blurry photo"))
        assertTrue(DocumentContentValidator.isValidDocumentContent("Apollo Clinic\nPatient: Chandan Sharma\nDate: 2026-11-18"))

        val chosen = NamingQualityComparator.pickBetterName(
            localName = "BoardingPass_29May26",
            onlineName = "Chandan_IndiGo_6E2134_Seat14A_BoardingPass_29May26"
        )
        assertEquals("Chandan_IndiGo_6E2134_Seat14A_BoardingPass_29May26", chosen)

        assertFalse(GeminiApiKeyStore.isPlausibleKeyFormat("short"))
        assertTrue(GeminiApiKeyStore.isPlausibleKeyFormat("AIzaSyDummyTestKey1234567890"))

        val mockGeminiJson = """
            {
              "candidates": [{
                "content": {
                  "parts": [{
                    "text": "{\"suggested_name\":\"UP70GC1986_HDFCErgo_Policy_17Nov26.pdf\",\"category\":\"Property\",\"sub_type\":\"Vehicle Insurance\",\"reason\":\"Extracted vehicle registration and insurer.\"}"
                  }]
                }
              }]
            }
        """.trimIndent()
        val parsed = GeminiNamingClient.parseGeminiResponse(mockGeminiJson)
        assertEquals("UP70GC1986_HDFCErgo_Policy_17Nov26", parsed?.suggestedNameWithoutExt)
        assertEquals(DocumentCategory.PROPERTY, parsed?.category)
    }

    @Test
    fun formulatedRealWorldRules_matchExpectedNames() {
        assertEquals(
            "Samsung_Form16_AY_2026-27",
            DocumentTaxonomyEngine.classify(
                "SAMSUNG INDIA ELECTRONICS PRIVATE LIMITED Form 16 Assessment Year 2026-27",
                "old.pdf", "pdf", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "TRACES_Form16_AY_2017-18",
            DocumentTaxonomyEngine.classify(
                "FORM NO. 16 Certificate under Section 203 of the Income-tax Act, 1961 Assessment Year 2017-18",
                "old.pdf", "pdf", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "ITR_AY2025-26",
            DocumentTaxonomyEngine.classify(
                "INDIAN INCOME TAX RETURN ACKNOWLEDGEMENT Date of filing : 23-Aug-2025 Assessment Year 2025-26",
                "old.pdf", "pdf", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "Equities_CapitalGain_04Dec24",
            DocumentTaxonomyEngine.classify(
                "116358990 - Capital Gain Report - Assets as on 2024/12/04 SECURITY BUY TRANSACTION QTY",
                "old.xlsx", "xlsx", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "MutualFunds_CapitalGain_01Apr24",
            DocumentTaxonomyEngine.classify(
                "Capital Gain / Loss Statement for the period : 01 April 2024 - 31 March 2025",
                "old.xlsx", "xlsx", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "Chandan_ICICI_Statement_31Oct26",
            DocumentTaxonomyEngine.classify(
                "1 S No. Transaction Date Cheque Number Transaction Remarks 1 31.10.2026 AIRTEL PAY UPI ICICI",
                "Dashara_Airtel_Policy_31Oct26.pdf", "pdf", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "Chandan_Fortis_HealthPolicy_Query_25Jul25",
            DocumentTaxonomyEngine.classify(
                "Date: 25-07-2025 To, Fortis Hospitals Ltd. (Noida) SUBJECT: Additional Query Name: Chandan Sharma Policy Holder: Samsung India TPA: Volo Health",
                "old.pdf", "pdf", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "ILBS_CashlessAuth_06Sep26",
            DocumentTaxonomyEngine.classify(
                "Cashless Authorization Letter Date: 06-09-2026 Hospital Name: Institute of Liver and Biliary Science Policy Holder: Samsung India TPA: Volo Health",
                "old.pdf", "pdf", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "Samsung_CorpInsurance_FamilyCard_01Jan26",
            DocumentTaxonomyEngine.classify(
                "Employee Id : 22517842 Policy Holder : Samsung India Electronics Pvt Ltd Insurer : IFFCO Tokio General Insurance Co. Ltd. TPA : Volo Health 01-01-2026",
                "old.pdf", "pdf", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "Allahabad_JalKal_Bill_02May25",
            DocumentTaxonomyEngine.classify(
                "जलकल विभाग नगर निगम प्रयागराज Bill Date: 02-05-2025 Pay Your Bill on - www.allahabadmc.gov.in",
                "VoterID_02May25.pdf", "pdf", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "MarriageRegistrationCtfkt_Amit_Priya_14Feb26",
            DocumentTaxonomyEngine.classify(
                "CERTIFICATE OF REGISTRATION OF MARRIAGE Date: 14/02/2026 Husband Name: Amit Kumar Wife Name: Priya Singh",
                "marriage.pdf", "pdf", 0L
            ).proposedNameWithoutExt
        )
        assertEquals(
            "Chandan_Resume_08Mar26",
            DocumentTaxonomyEngine.classify(
                "Chandan Sharma Summary Over eleven years of professional work in software development 08-03-2026",
                "Amazon_Receipt_08Mar26.pdf", "pdf", 0L
            ).proposedNameWithoutExt
        )
    }

    @Test
    fun documentSearchEngine_matchesAnyOrderAcrossNameAndSummary_rankedMaxToMin() {
        val d1 = DocumentEntity(
            id = "1", originalPath = "/a", originalName = "a.pdf",
            currentPath = "/a", currentName = "Chandan_ILBS_CTScan_15Oct26.pdf",
            category = DocumentCategory.MEDICAL, subType = "CTScan", aiReason = "",
            contentSummary = "Hepatology Cirrhosis report for Chandan Sharma",
            sizeBytes = 100, lastModifiedMs = 100, isRenamed = true
        )
        val d2 = DocumentEntity(
            id = "2", originalPath = "/b", originalName = "b.pdf",
            currentPath = "/b", currentName = "Chandan_Zerodha_Margin_23Oct26.pdf",
            category = DocumentCategory.FINANCE, subType = "Margin", aiReason = "",
            contentSummary = "NSE BSE MCX daily margin statement",
            sizeBytes = 100, lastModifiedMs = 200, isRenamed = true
        )
        val d3 = DocumentEntity(
            id = "3", originalPath = "/c", originalName = "c.pdf",
            currentPath = "/c", currentName = "UP70GC1986_HDFCErgo_Policy_30Apr26.pdf",
            category = DocumentCategory.PROPERTY, subType = "Policy", aiReason = "",
            contentSummary = "Maruti XL6 policy for Chandan",
            sizeBytes = 100, lastModifiedMs = 300, isRenamed = true
        )

        // Query in arbitrary order: "cirrhosis oct26 chandan"
        // d1 matches all 3 ("cirrhosis" in summary, "oct26" + "chandan" in name)
        // d2 matches 2 ("chandan" + "oct26")
        // d3 matches 1 ("chandan" in summary)
        val results = DocumentSearchEngine.search(listOf(d3, d2, d1), "cirrhosis oct26 chandan")
        assertEquals(listOf("1", "2", "3"), results.map { it.id })
    }

    @Test
    fun processingProgress_andSha256Deduplicator_work() {
        val progress = ProcessingProgress(totalInBatch = 10, completedInBatch = 4, averageMsPerItem = 1400L)
        assertEquals(6, progress.pendingCount)
        assertEquals(0.4f, progress.progressFraction, 0.001f)
        assertEquals(8L, progress.estimatedSecondsRemaining)

        val f1 = tempFolder.newFile("a.txt").apply { writeText("identical content") }
        val f2 = tempFolder.newFile("b.txt").apply { writeText("identical content") }
        val f3 = tempFolder.newFile("c.txt").apply { writeText("different content") }
        assertEquals(1, Sha256Deduplicator.findDuplicates(listOf(f1, f2, f3)).size)
    }

    @Test
    fun geminiPrompt_reflectsContentIntention_andQuotaDetectionWorks() {
        val prompt = GeminiNamingClient.buildPrompt(
            extractedText = "Sample medical lab report for Chandan Sharma dated 03 Aug 2025",
            originalFileName = "IMG_1234.pdf",
            localCandidate = "Chandan_LabReport_03Aug25"
        )
        assertTrue(prompt.contains("MAIN INTENTION"))
        assertTrue(prompt.contains("accurately reflect the actual contents"))

        assertTrue(GeminiNamingClient.isQuotaExhaustedResponse(429, ""))
        assertTrue(GeminiNamingClient.isQuotaExhaustedResponse(403, """{"error":{"status":"RESOURCE_EXHAUSTED"}}"""))
        assertTrue(GeminiNamingClient.isQuotaExhaustedResponse(403, "Quota exceeded for quota metric"))
        assertFalse(GeminiNamingClient.isQuotaExhaustedResponse(400, "Bad request"))
        assertFalse(GeminiNamingClient.isQuotaExhaustedResponse(403, "API key invalid"))
    }

    @Test
    fun processingStateStore_parsesTriStateAndLegacyBooleans() {
        assertEquals(ProcessingStateStore.STATE_API, ProcessingStateStore.parseProcessedState("API"))
        assertEquals(ProcessingStateStore.STATE_API, ProcessingStateStore.parseProcessedState("Gemini"))
        assertEquals(ProcessingStateStore.STATE_LOCAL, ProcessingStateStore.parseProcessedState("LOCAL"))
        assertEquals(ProcessingStateStore.STATE_UNPROCESSED, ProcessingStateStore.parseProcessedState("UNPROCESSED"))
        assertEquals(ProcessingStateStore.STATE_LOCAL, ProcessingStateStore.parseProcessedState(true, "Local"))
        assertEquals(ProcessingStateStore.STATE_API, ProcessingStateStore.parseProcessedState(true, "API"))
        assertEquals(ProcessingStateStore.STATE_UNPROCESSED, ProcessingStateStore.parseProcessedState(false, null))
    }

    @Test
    fun apiUpgradeNotification_formatsRemainingTime_andCountsApiProcessed() {
        assertEquals("5h 59m", ApiUpgradeNotification.formatRemainingTime((5 * 60 + 59) * 60_000L))
        assertEquals("42m", ApiUpgradeNotification.formatRemainingTime(42 * 60_000L))
        assertEquals("< 1m", ApiUpgradeNotification.formatRemainingTime(15_000L))

        val snapshot = ProcessingStateStore.Snapshot(
            processedStatusMap = mutableMapOf(
                "a|1|1" to ProcessingStateStore.STATE_API,
                "b|2|2" to ProcessingStateStore.STATE_LOCAL,
                "c|3|3" to ProcessingStateStore.STATE_API
            )
        )
        assertEquals(2, ProcessingStateStore.countApiProcessed(snapshot))
    }

    @Test
    fun geminiFallbackModels_andFallbackConditions_areConfigured() {
        assertEquals(
            listOf("gemini-3.8-flash", "gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.0-flash"),
            GeminiNamingClient.FALLBACK_MODELS
        )
        assertTrue(GeminiNamingClient.shouldFallbackToNextModel(503, ""))
        assertTrue(GeminiNamingClient.shouldFallbackToNextModel(429, ""))
        assertTrue(GeminiNamingClient.shouldFallbackToNextModel(404, ""))
        assertTrue(GeminiNamingClient.shouldFallbackToNextModel(403, "RESOURCE_EXHAUSTED"))
        assertFalse(GeminiNamingClient.shouldFallbackToNextModel(400, "Invalid argument"))
        assertFalse(GeminiNamingClient.shouldFallbackToNextModel(401, "Unauthorized"))

        val listModelsJson = """
            {
              "models": [
                {"name": "models/gemini-embedding-001", "supportedGenerationMethods": ["embedContent"]},
                {"name": "models/gemini-2.5-flash-tts", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.0-pro", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.5-flash", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.8-flash", "supportedGenerationMethods": ["generateContent"]}
              ]
            }
        """.trimIndent()
        assertEquals(
            listOf("gemini-3.8-flash", "gemini-3.5-flash", "gemini-3.0-pro"),
            GeminiNamingClient.parseAvailableModels(listModelsJson)
        )
    }

    @Test
    fun anchorDetector_andConsistencyGuard_preventAadhaarHijackAsInsurance() {
        val aadhaarText = """
            Unique Identification Authority of India (UIDAI)
            Government of India
            Name: Chandan Sharma
            Aadhaar No: 1234 5678 9012
            Note: Do not share with unverified insurance or policy agents.
        """.trimIndent()

        val anchor = DocumentAnchorDetector.detectStrongAnchor(aadhaarText)
        assertTrue(anchor != null)
        assertEquals(DocumentCategory.IDENTITY, anchor!!.category)
        assertEquals("Aadhaar", anchor.docType)

        val local = DocumentTaxonomyEngine.classify(
            extractedText = aadhaarText,
            originalFileName = "doc.pdf",
            extension = "pdf",
            fallbackTimestampMs = 0L
        )
        assertEquals(DocumentCategory.IDENTITY, local.category)
        assertTrue(local.proposedNameWithoutExt.contains("Aadhar"))

        val prompt = GeminiNamingClient.buildPrompt(
            extractedText = aadhaarText,
            originalFileName = "doc.pdf",
            localCandidate = local.proposedNameWithoutExt,
            lockedCategory = anchor.category.displayName,
            lockedDocType = anchor.docType
        )
        assertTrue(prompt.contains("CONFIRMED DOCUMENT TYPE: Aadhaar (Category: Identity)"))

        val badLlm = GeminiNamingResult(
            suggestedNameWithoutExt = "Chandan_Insurance_Policy_02May25",
            category = DocumentCategory.PROPERTY,
            subType = "Insurance",
            reason = "Misclassified"
        )
        val guarded = NamingConsistencyGuard.verifyOrCorrect(aadhaarText, badLlm, local)
        assertEquals(DocumentCategory.IDENTITY, guarded.category)
        assertEquals(local.proposedNameWithoutExt, guarded.suggestedNameWithoutExt)
    }

    @Test
    fun storageCrawler_includesAllUserFolders_andExcludesAndroidDirs() {
        val root = tempFolder.newFolder("emulated")
        val customDir = java.io.File(root, "MyInvoices").apply { mkdirs() }
        val customFile = java.io.File(customDir, "bill.pdf").apply { writeText("bill") }
        val androidDir = java.io.File(root, "Android/data/com.example").apply { mkdirs() }
        java.io.File(androidDir, "cache.json").apply { writeText("{}") }
        val androidMedia = java.io.File(root, "Android/media").apply { mkdirs() }
        java.io.File(androidMedia, "hidden.jpg").apply { writeText("img") }

        assertTrue(StorageCrawler.isExcludedDirectory(java.io.File(root, "Android")))
        assertTrue(StorageCrawler.isExcludedDirectory(androidDir))
        assertTrue(StorageCrawler.isExcludedDirectory(androidMedia))
        assertFalse(StorageCrawler.isExcludedDirectory(customDir))

        val found = StorageCrawler.crawl(roots = listOf(root))
        assertEquals(listOf(customFile.absolutePath), found.map { it.absolutePath })
    }

    @Test
    fun documentSearchEngine_filtersByCategoryAndFileType() {
        val pdfMedical = DocumentEntity(
            id = "1", originalPath = "/a", originalName = "a.pdf",
            currentPath = "/a", currentName = "Chandan_LPL_LabReport_03Aug25.pdf",
            category = DocumentCategory.MEDICAL, subType = "LabReport", aiReason = "",
            contentSummary = "blood test", sizeBytes = 100, lastModifiedMs = 100, isRenamed = true
        )
        val imgIdentity = DocumentEntity(
            id = "2", originalPath = "/b", originalName = "b.jpg",
            currentPath = "/b", currentName = "Chandan_Aadhar_Card_01Jan25.jpg",
            category = DocumentCategory.IDENTITY, subType = "Aadhaar", aiReason = "",
            contentSummary = "uidai aadhaar", sizeBytes = 100, lastModifiedMs = 200, isRenamed = true
        )
        val imgMedical = DocumentEntity(
            id = "3", originalPath = "/c", originalName = "c.png",
            currentPath = "/c", currentName = "Chandan_Prescription_05May25.png",
            category = DocumentCategory.MEDICAL, subType = "Prescription", aiReason = "",
            contentSummary = "rx", sizeBytes = 100, lastModifiedMs = 300, isRenamed = true
        )
        val docs = listOf(pdfMedical, imgIdentity, imgMedical)

        assertEquals(
            listOf("1", "3"),
            DocumentSearchEngine.filterAndSearch(docs, "", categoryFilter = DocumentCategory.MEDICAL).map { it.id }
        )
        assertEquals(
            listOf("1"),
            DocumentSearchEngine.filterAndSearch(docs, "", fileTypeFilter = DocumentFileTypeFilter.PDF).map { it.id }
        )
        assertEquals(
            listOf("2", "3"),
            DocumentSearchEngine.filterAndSearch(docs, "", fileTypeFilter = DocumentFileTypeFilter.IMAGE).map { it.id }
        )
        assertEquals(
            listOf("3"),
            DocumentSearchEngine.filterAndSearch(
                docs,
                query = "",
                categoryFilter = DocumentCategory.MEDICAL,
                fileTypeFilter = DocumentFileTypeFilter.IMAGE
            ).map { it.id }
        )
        assertEquals(
            listOf("2", "1", "3"),
            DocumentSearchEngine.filterAndSearch(docs, "", sortOption = DocumentSortOption.NAME_ASC).map { it.id }
        )
        assertEquals(
            listOf("3", "1", "2"),
            DocumentSearchEngine.filterAndSearch(docs, "", sortOption = DocumentSortOption.NAME_DESC).map { it.id }
        )
        assertEquals(
            listOf("3", "2", "1"),
            DocumentSearchEngine.filterAndSearch(docs, "", sortOption = DocumentSortOption.DATE_NEWEST).map { it.id }
        )
        assertEquals(
            listOf("1", "2", "3"),
            DocumentSearchEngine.filterAndSearch(docs, "", sortOption = DocumentSortOption.DATE_OLDEST).map { it.id }
        )
    }

    @Test
    fun extractFirstName_ignoresAgeOnNextLine_andContentFingerprintMatchesRewrittenCopy() {
        val prescription = """
            Max Super Speciality Hospital
            Patient Name:
            Age: 6 Yrs  Sex: Female
            Rx Prescription Date: 24 Nov 2026
            Dr. Sanjay Sharma
        """.trimIndent()
        val result = DocumentTaxonomyEngine.classify(
            extractedText = prescription,
            originalFileName = "scan.pdf",
            extension = "pdf",
            fallbackTimestampMs = 0L
        )
        assertFalse(result.proposedNameWithoutExt.startsWith("Age_"))
        assertTrue(result.proposedNameWithoutExt.contains("Max"))

        val fp1 = Sha256Deduplicator.contentFingerprint(prescription)
        val fp2 = Sha256Deduplicator.contentFingerprint(prescription.replace("\n", "   "))
        assertTrue(fp1 != null && fp1 == fp2)
        assertEquals(null, Sha256Deduplicator.contentFingerprint("too short"))
    }

    @Test
    fun documentsProvider_virtualCategoryFoldersAndSorting_work() {
        assertTrue(DocuVaultDocumentsProvider.VIRTUAL_CATEGORY_FOLDERS_ENABLED)
        assertEquals(DocumentCategory.MEDICAL, DocuVaultDocumentsProvider.parseCategory("MEDICAL"))
        assertEquals(DocumentCategory.FINANCE, DocuVaultDocumentsProvider.parseCategory("Finance"))
        assertEquals(DocumentCategory.OTHER, DocuVaultDocumentsProvider.parseCategory("unknown"))

        val medId = DocuVaultDocumentsProvider.categoryDocId(DocumentCategory.MEDICAL)
        assertEquals(DocumentCategory.MEDICAL, DocuVaultDocumentsProvider.parseCategoryFromDocId(medId))
        assertEquals(null, DocuVaultDocumentsProvider.parseCategoryFromDocId("docuvault_dir_root"))

        val d1 = DocumentEntity(
            id = "1", originalPath = "/a", originalName = "a.pdf",
            currentPath = "/a", currentName = "B_Report.pdf",
            category = DocumentCategory.MEDICAL, subType = "Lab", aiReason = "",
            sizeBytes = 300, lastModifiedMs = 100
        )
        val d2 = DocumentEntity(
            id = "2", originalPath = "/b", originalName = "b.pdf",
            currentPath = "/b", currentName = "A_Card.pdf",
            category = DocumentCategory.IDENTITY, subType = "ID", aiReason = "",
            sizeBytes = 100, lastModifiedMs = 300
        )
        val docs = listOf(d1, d2)

        assertEquals(listOf("2", "1"), DocuVaultDocumentsProvider.sortDocuments(docs, null).map { it.id })
        assertEquals(listOf("2", "1"), DocuVaultDocumentsProvider.sortDocuments(docs, "_display_name ASC").map { it.id })
        assertEquals(listOf("1", "2"), DocuVaultDocumentsProvider.sortDocuments(docs, "_display_name DESC").map { it.id })
        assertEquals(listOf("1", "2"), DocuVaultDocumentsProvider.sortDocuments(docs, "_size DESC").map { it.id })
    }

    @Test
    fun documentSidePairer_pairsFrontAndBackAndCountsAsOne() {
        val dir = tempFolder.newFolder("scans")
        val frontByName = java.io.File(dir, "aadhaar_front.jpg").apply { writeText("f") }
        val backByName = java.io.File(dir, "aadhaar_back.jpg").apply { writeText("b") }
        val standalonePdf = java.io.File(dir, "invoice.pdf").apply { writeText("p") }

        val namedPairs = DocumentSidePairer.pairFiles(listOf(backByName, frontByName, standalonePdf))
        assertEquals(2, namedPairs.size)
        val aadhaarPair = namedPairs.first { it.primaryFile == frontByName }
        assertEquals(backByName, aadhaarPair.backFile)
        assertEquals(2, aadhaarPair.sideCount)

        // Generic camera filenames paired via shared Aadhaar number / complementary front-back OCR
        val camFront = java.io.File(dir, "IMG_20261225_001.jpg").apply { writeText("1") }
        val camBack = java.io.File(dir, "IMG_20261225_002.jpg").apply { writeText("2") }
        val otherMedical = java.io.File(dir, "IMG_20261225_003.jpg").apply { writeText("3") }
        val texts = mapOf(
            camFront.absolutePath to "Government of India Chandan Sharma DOB 1990-05-01 Male 1234 5678 9012",
            camBack.absolutePath to "Unique Identification Authority of India Address S/O Ramesh Sharma Noida PIN 201301 1234 5678 9012",
            otherMedical.absolutePath to "Apollo Diagnostics Patient Name: Chandan Lab No: 99123 HbA1c 5.4"
        )
        val ocrPairs = DocumentSidePairer.pairFiles(
            files = listOf(camBack, camFront, otherMedical),
            textProvider = { texts[it.absolutePath] }
        )
        assertEquals(2, ocrPairs.size)
        val pairedCam = ocrPairs.first { it.backFile != null }
        assertEquals(camFront, pairedCam.primaryFile)
        assertEquals(camBack, pairedCam.backFile)

        val entity = DocumentEntity(
            id = "e1",
            originalPath = camFront.absolutePath,
            originalName = camFront.name,
            currentPath = camFront.absolutePath,
            currentName = "Chandan_UIDAI_Aadhaar_Front.jpg",
            category = DocumentCategory.IDENTITY,
            subType = "Aadhaar",
            aiReason = "Paired",
            sizeBytes = 2L,
            lastModifiedMs = 100L,
            backPath = camBack.absolutePath,
            backName = "Chandan_UIDAI_Aadhaar_Back.jpg"
        )
        assertTrue(entity.hasBackSide)
        assertEquals(2, entity.sideCount)
    }

    @Test
    fun namingConsistencyGuard_choosesSameNameLocallyAndViaApi() {
        val samples = listOf(
            "Mr. CHANDAN SHARMA Lab No. 492396003 Reported 3/8/2025 LPL-NOIDA2 LAB",
            "Daily Margin Statement as On Trade Date: 23/10/2026 Name: CHANDAN SHARMA For Zerodha Broking Limited",
            "BOARDING PASS IndiGo Flight 6E 2134 Seat: 14A Passenger: Mr. Chandan Sharma Date 2026-05-29 BLR to DEL",
            "HDFC ERGO General Insurance Motor Policy Private Car Registration No UP-70-GC-1986 Issuance Date 17/11/2026",
            "Unique Identification Authority of India Aadhaar Chandan Sharma DOB 01/01/1990 1234 5678 9012"
        )

        for (text in samples) {
            val local = DocumentTaxonomyEngine.classify(
                extractedText = text,
                originalFileName = "scan.pdf",
                extension = "pdf",
                fallbackTimestampMs = 0L
            )
            assertFalse(local.isLowConfidence)

            val apiVariant = GeminiNamingResult(
                suggestedNameWithoutExt = "Different_API_Name_2026",
                category = local.category,
                subType = "API Variant",
                reason = "API paraphrase"
            )
            val guarded = NamingConsistencyGuard.verifyOrCorrect(text, apiVariant, local)
            assertEquals(local.proposedNameWithoutExt, guarded.suggestedNameWithoutExt)
            assertEquals(local.category, guarded.category)
        }

        // Low-confidence fallback strips generic category prefixes from LLM output
        val lowConfLocal = DocumentTaxonomyEngine.classify(
            extractedText = "123 456 789",
            originalFileName = "note.jpg",
            extension = "jpg",
            fallbackTimestampMs = 0L
        )
        assertTrue(lowConfLocal.isLowConfidence)
        val prefixedLlm = GeminiNamingResult(
            suggestedNameWithoutExt = "Doc_Chandan_Receipt_Receipt_25Dec26",
            category = DocumentCategory.OTHER,
            subType = "Receipt",
            reason = "LLM"
        )
        val normalized = NamingConsistencyGuard.verifyOrCorrect("123 456 789", prefixedLlm, lowConfLocal)
        assertEquals("Chandan_Receipt_25Dec26", normalized.suggestedNameWithoutExt)
    }

    @Test
    fun processingStateStore_resolveFileState_survivesTimestampAndSizeChangesAfterReopen() {
        val dir = tempFolder.newFolder("reopen")
        val front = java.io.File(dir, "Chandan_Aadhar_Card_01Jan24_Front.jpg").apply {
            writeText("front-v1")
            setLastModified(1_000_000L)
        }
        val back = java.io.File(dir, "Chandan_Aadhar_Card_01Jan24_Back.jpg").apply {
            writeText("back-v1")
            setLastModified(1_000_000L)
        }

        val statusMap = mutableMapOf(
            ProcessingStateStore.fileStorageKey(front) to ProcessingStateStore.STATE_API,
            ProcessingStateStore.fileStorageKey(back) to ProcessingStateStore.STATE_API
        )
        val summariesMap = mapOf(
            front.absolutePath to org.json.JSONObject().apply {
                put("source", "API")
                put("backPath", back.absolutePath)
            }
        )

        // Simulate external viewer touching lastModified & size when re-opening
        front.writeText("front-v1-touched")
        front.setLastModified(2_000_000L)
        back.setLastModified(2_000_000L)

        assertEquals(null, statusMap[ProcessingStateStore.fileStorageKey(front)])
        assertEquals(
            ProcessingStateStore.STATE_API,
            ProcessingStateStore.resolveFileState(front, statusMap, summariesMap)
        )
        assertEquals(
            ProcessingStateStore.STATE_API,
            ProcessingStateStore.resolveFileState(back, statusMap, summariesMap)
        )
    }

    @Test
    fun imageDocumentOptimizer_enforcesUnderTwoMegabytesAndSampleSize() {
        assertTrue(com.docuvault.app.data.storage.ImageDocumentOptimizer.MAX_OPTIMIZED_BYTES < 2 * 1024 * 1024)
        assertEquals(1, com.docuvault.app.data.storage.ImageDocumentOptimizer.computeInSampleSize(1600, 2000, 2200))
        assertEquals(2, com.docuvault.app.data.storage.ImageDocumentOptimizer.computeInSampleSize(4500, 6000, 2200))
        assertEquals(4, com.docuvault.app.data.storage.ImageDocumentOptimizer.computeInSampleSize(9000, 12000, 2200))
    }

    @Test
    fun birthCertificate_withAadhaarMention_isRenamedAsBirthCertificateNotAadhaar() {
        val birthCertText = """
            BIRTH CERTIFICATE
            Department of Planning, Govt of Uttar Pradesh
            Registration of Births and Deaths Act, 1969
            Name: CHARUVI SHARMA
            Date of Birth: 02-05-2019
            Place of Birth: Noida
            Name of Mother: Priya Sharma  Mother Aadhaar No: 1234 5678 9012
            Name of Father: Chandan Sharma  Father Aadhaar No: 9876 5432 1098
        """.trimIndent()
        val anchor = DocumentAnchorDetector.detectStrongAnchor(birthCertText)
        assertEquals("BirthCertificate", anchor?.docType)

        val result = DocumentTaxonomyEngine.classify(
            extractedText = birthCertText,
            originalFileName = "scan_001.jpg",
            extension = "jpg",
            fallbackTimestampMs = 0L
        )
        assertEquals(DocumentCategory.IDENTITY, result.category)
        assertTrue(result.proposedNameWithoutExt.contains("Birth_Certificate"))
        assertFalse(result.proposedNameWithoutExt.contains("Aadhar", ignoreCase = true))
    }

    @Test
    fun documentsWithAadhaarNumber_areNotMisclassifiedAsAadhaarCard() {
        val itrWithAadhaar = """
            INDIAN INCOME TAX RETURN ACKNOWLEDGEMENT
            Assessment Year 2025-26
            Name: CHANDAN SHARMA  Aadhaar No: 1234 5678 9012
            E-Filing Acknowledgement Number 9988776655
        """.trimIndent()
        val itrResult = DocumentTaxonomyEngine.classify(itrWithAadhaar, "doc.pdf", "pdf", 0L)
        assertEquals(DocumentCategory.FINANCE, itrResult.category)
        assertTrue(itrResult.proposedNameWithoutExt.startsWith("ITR_"))

        val tracesWithAadhaar = """
            TRACES TDSCPC Certificate
            Assessment Year 2026-27
            Employee Aadhaar: 1234 5678 9012
        """.trimIndent()
        val tracesResult = DocumentTaxonomyEngine.classify(tracesWithAadhaar, "doc.pdf", "pdf", 0L)
        assertEquals(DocumentCategory.FINANCE, tracesResult.category)
        assertTrue(tracesResult.proposedNameWithoutExt.contains("TRACES"))

        val updateForm = """
            AADHAAR ENROLMENT/UPDATE FORM
            Demographic Update Request
            Name: Chandan Sharma  Aadhaar No: 1234 5678 9012  Date: 15-08-2026
        """.trimIndent()
        val updateResult = DocumentTaxonomyEngine.classify(updateForm, "doc.jpg", "jpg", 0L)
        assertEquals(DocumentCategory.IDENTITY, updateResult.category)
        assertTrue(updateResult.proposedNameWithoutExt.contains("Aadhar_Update_Form"))

        val policeVerif = """
            POLICE VERIFICATION CERTIFICATE
            Superintendent of Police Noida
            Name: Chandan Sharma  Aadhaar Number: 1234 5678 9012
            No criminal record found. Date: 10/11/2026
        """.trimIndent()
        val policeResult = DocumentTaxonomyEngine.classify(policeVerif, "doc.pdf", "pdf", 0L)
        assertTrue(policeResult.proposedNameWithoutExt.contains("Police_Verification"))
        assertFalse(policeResult.proposedNameWithoutExt.contains("Aadhar", ignoreCase = true))

        val iglBill = """
            INDRAPRASTHA GAS LIMITED (IGL)
            Piped Natural Gas Bill  BP Number 400123456
            Customer Aadhaar: 1234 5678 9012  Bill Date: 12-12-2026
        """.trimIndent()
        val iglResult = DocumentTaxonomyEngine.classify(iglBill, "doc.pdf", "pdf", 0L)
        assertEquals(DocumentCategory.BILLING, iglResult.category)
        assertTrue(iglResult.proposedNameWithoutExt.startsWith("IGL_Bill_"))
    }

    @Test
    fun dataTypeTabs_filterAndResolvePreferredPath() {
        val pairedDoc = DocumentEntity(
            id = "1",
            originalPath = "/scans/img.jpg",
            originalName = "img.jpg",
            currentPath = "/scans/Aadhaar.png",
            currentName = "Aadhaar.png",
            category = DocumentCategory.IDENTITY,
            subType = "Aadhaar",
            aiReason = "",
            sizeBytes = 100,
            lastModifiedMs = 100,
            pdfPath = "/scans/Aadhaar.pdf"
        )
        val xlsxDoc = DocumentEntity(
            id = "2",
            originalPath = "/docs/gain.xlsx",
            originalName = "gain.xlsx",
            currentPath = "/docs/Equities_CapitalGain.xlsx",
            currentName = "Equities_CapitalGain.xlsx",
            category = DocumentCategory.FINANCE,
            subType = "Excel",
            aiReason = "",
            sizeBytes = 100,
            lastModifiedMs = 100
        )

        assertTrue(DocumentSearchEngine.matchesFileType(pairedDoc, DocumentFileTypeFilter.IMAGE))
        assertTrue(DocumentSearchEngine.matchesFileType(pairedDoc, DocumentFileTypeFilter.PDF))
        assertFalse(DocumentSearchEngine.matchesFileType(pairedDoc, DocumentFileTypeFilter.XLSX))
        assertTrue(DocumentSearchEngine.matchesFileType(xlsxDoc, DocumentFileTypeFilter.XLSX))

        assertEquals(
            "/scans/Aadhaar.pdf",
            DocumentSearchEngine.resolveDisplayPathForFilter(pairedDoc, DocumentFileTypeFilter.PDF)
        )
        assertEquals(
            "/scans/Aadhaar.png",
            DocumentSearchEngine.resolveDisplayPathForFilter(pairedDoc, DocumentFileTypeFilter.IMAGE)
        )
    }
}
