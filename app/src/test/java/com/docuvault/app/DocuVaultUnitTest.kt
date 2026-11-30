package com.docuvault.app

import com.docuvault.app.data.dedup.Sha256Deduplicator
import com.docuvault.app.data.remote.GeminiApiKeyStore
import com.docuvault.app.data.remote.GeminiNamingClient
import com.docuvault.app.data.remote.WebDocumentStructureLookup
import com.docuvault.app.data.storage.ProcessingStateStore
import com.docuvault.app.worker.ApiUpgradeNotification
import com.docuvault.app.domain.model.DocumentCategory
import com.docuvault.app.domain.model.DocumentEntity
import com.docuvault.app.domain.model.ProcessingProgress
import com.docuvault.app.domain.search.DocumentSearchEngine
import com.docuvault.app.domain.taxonomy.DocumentContentValidator
import com.docuvault.app.domain.taxonomy.DocumentTaxonomyEngine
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
}
