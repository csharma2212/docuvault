package com.smartdoc.poc

import org.junit.Assert.*
import org.junit.Test

class ClassifierTest {
    @Test
    fun categoriesAreStrict() {
        assertTrue(Classifier.validate("Medical Record"))
        assertTrue(Classifier.validate("Government-issued Document"))
        assertTrue(Classifier.validate("Organization-issued ID Card"))
        assertTrue(Classifier.validate("Legal Document"))
        assertFalse(Classifier.validate("Invalid Category"))
    }

    @Test
    fun fallbackExists() {
        assertEquals("uncategorizable input", Classifier.FALLBACK)
        assertTrue(Classifier.validate(Classifier.FALLBACK))
    }

    @Test
    fun emptyApiKeyReturnsInputError() {
        val result = Classifier.classify("doc.png", byteArrayOf(1, 2, 3), "", "gemini-2.5-flash")
        assertEquals("INPUT_ERROR", result.status)
        assertEquals(Classifier.FALLBACK, result.category)
    }

    @Test
    fun emptyModelReturnsInputError() {
        val result = Classifier.classify("doc.png", byteArrayOf(1, 2, 3), "dummy-key", "")
        assertEquals("INPUT_ERROR", result.status)
        assertEquals(Classifier.FALLBACK, result.category)
    }

    @Test
    fun expandedCategoriesPresent() {
        assertEquals(19, Classifier.categories.size)
        assertTrue(Classifier.categories.containsAll(listOf(
            "Medical Record",
            "Government-issued Document",
            "Organization-issued ID Card",
            "Legal Document",
            "uncategorizable input"
        )))
    }

    @Test
    fun categoryCodesAnd40CharNaming() {
        assertEquals("IDN", Classifier.resolveCategoryCode("Identity"))
        assertEquals("EDU", Classifier.resolveCategoryCode("Education"))
        assertEquals("MED", Classifier.resolveCategoryCode("Medical"))
        assertEquals("FIN", Classifier.resolveCategoryCode("Finance"))
        assertEquals("WRK", Classifier.resolveCategoryCode("Work"))
        assertEquals("PRO", Classifier.resolveCategoryCode("Property"))
        assertEquals("BIZ", Classifier.resolveCategoryCode("Business"))
        assertEquals("LAW", Classifier.resolveCategoryCode("Legal"))
        assertEquals("TPT", Classifier.resolveCategoryCode("Transport"))
        assertEquals("TRV", Classifier.resolveCategoryCode("Travel"))
        assertEquals("INS", Classifier.resolveCategoryCode("Insurance"))
        assertEquals("UTL", Classifier.resolveCategoryCode("Utilities"))
        assertEquals("AGR", Classifier.resolveCategoryCode("Agriculture"))

        // Date formatting
        assertEquals("[15,Nov,26]", Classifier.formatDdMMMyy("15-Nov-2026"))
        assertEquals("[15,Nov,26]", Classifier.formatDdMMMyy("2026-11-15"))

        // Generation
        val name1 = Classifier.generateCompliantProposedName("Finance", "Income Tax Form 16", "15-Nov-2026", "sample.pdf")
        assertEquals("FIN_IncomeTaxForm16_[15,Nov,26].pdf", name1)
        assertTrue(name1.length <= 40)

        // Super long doc type truncated to <= 40
        val longName = Classifier.generateCompliantProposedName(
            "Property",
            "Super Extremely Long Non-Agricultural Land Conversion Approval Certificate And Order",
            "15-Nov-2026",
            "scan.pdf"
        )
        assertTrue("Expected <= 40 chars, got: ${longName.length} ($longName)", longName.length <= 40)
        assertTrue(longName.startsWith("PRO_"))
        assertTrue(longName.endsWith("_[15,Nov,26].pdf"))
    }

    @Test
    fun specialNamingConventionsForIndianIDs() {
        val panMeta = org.json.JSONObject()
            .put("pan_number", "ABCDE1234F")
            .put("full_name", "Rahul Sharma")
        val panName = Classifier.generateCompliantProposedName(
            category = "Identity",
            documentType = "Permanent Account Number Card",
            issuedDate = "15-Nov-2026",
            originalName = "pan.pdf",
            metadata = panMeta
        )
        assertEquals("PAN_ABCDE1234F_RahulSharma_[15,Nov,26].pdf", panName)

        val passMeta = org.json.JSONObject()
            .put("passport_number", "Z1234567")
            .put("full_name", "Rahul Sharma")
            .put("valid_up_to", "25-Dec-2031")
        val passName = Classifier.generateCompliantProposedName(
            category = "Identity",
            documentType = "Passport",
            issuedDate = "15-Nov-2026",
            originalName = "pass.pdf",
            metadata = passMeta
        )
        assertEquals("PASSPORT_Z1234567_RahulSharma_[25,Dec,31].pdf", passName)

        val voterMeta = org.json.JSONObject()
            .put("epic_number", "ABC1234567")
            .put("full_name", "Rahul Sharma")
        val voterName = Classifier.generateCompliantProposedName(
            category = "Identity",
            documentType = "Voter Identity Card",
            issuedDate = "15-Nov-2026",
            originalName = "voter.pdf",
            metadata = voterMeta
        )
        assertEquals("VOTERID_ABC1234567_RahulSharma_[15,Nov,26].pdf", voterName)

        val aadhMeta = org.json.JSONObject()
            .put("aadhaar_number", "1234 5678 9012")
            .put("full_name", "Rahul Sharma")
        val aadhName = Classifier.generateCompliantProposedName(
            category = "Identity",
            documentType = "Aadhaar Card",
            issuedDate = "15-Nov-2026",
            originalName = "aadhaar.pdf",
            metadata = aadhMeta
        )
        assertEquals("AADHAAR_123456789012_RahulSharma_[15,Nov,26].pdf", aadhName)

        val dlMeta = org.json.JSONObject()
            .put("dl_number", "DL1420110012345")
            .put("full_name", "Rahul Sharma")
        val dlName = Classifier.generateCompliantProposedName(
            category = "Identity",
            documentType = "Driving License",
            issuedDate = "15-Nov-2026",
            originalName = "dl.pdf",
            metadata = dlMeta
        )
        assertEquals("DRIVINGLIC_DL1420110012345_RahulSharma_[15,Nov,26].pdf", dlName)
    }

    @Test
    fun specialNamingConventionsForDoctorPrescriptionAndLabReports() {
        val rxMeta = org.json.JSONObject()
            .put("hospital_name", "Max Super Speciality Hospital")
            .put("doctor_name", "Dr. Ramesh Gupta")
            .put("patient_name", "Rahul Sharma")
        val rxName = Classifier.generateCompliantProposedName(
            category = "Medical",
            documentType = "Medical Prescription",
            issuedDate = "15-Nov-2026",
            originalName = "rx.pdf",
            metadata = rxMeta
        )
        assertEquals("Max_DrGupta_RahulSharma_[15,Nov,26].pdf", rxName)

        val rxMeta2 = org.json.JSONObject()
            .put("hospital_name", "Sir Ganga Ram Hospital")
            .put("doctor_name", "Dr. A.K. Sharma")
            .put("patient_name", "Priya Mehra")
        val rxName2 = Classifier.generateCompliantProposedName(
            category = "Medical",
            documentType = "Medical Prescription",
            issuedDate = "10-Oct-2025",
            originalName = "doc.jpg",
            metadata = rxMeta2
        )
        assertEquals("GangaRam_DrSharma_PriyaMehra_[10,Oct,25].jpg", rxName2)

        val labMeta1 = org.json.JSONObject()
            .put("lab_name", "Dr. Lal PathLabs")
            .put("test_name", "Liver Function Test (LFT) and Kidney Function Test (KFT)")
        val labName1 = Classifier.generateCompliantProposedName(
            category = "Medical",
            documentType = "Diagnostic Laboratory Report",
            issuedDate = "15-Nov-2026",
            originalName = "report.pdf",
            metadata = labMeta1
        )
        assertEquals("LalPath_LFT_KFT_[15,Nov,26].pdf", labName1)

        val labMeta2 = org.json.JSONObject()
            .put("lab_name", "SRL Diagnostics")
            .put("test_name", "Complete Blood Count (CBC)")
        val labName2 = Classifier.generateCompliantProposedName(
            category = "Medical",
            documentType = "Blood Test Report",
            issuedDate = "12-Jan-2026",
            originalName = "cbc.pdf",
            metadata = labMeta2
        )
        assertEquals("SRL_CBC_[12,Jan,26].pdf", labName2)
    }

    @Test
    fun smartDocsTransferPathAndTimestampFormat() {
        val cal = java.util.Calendar.getInstance()
        cal.set(2026, java.util.Calendar.NOVEMBER, 15, 22, 50, 0)
        val testDate = cal.time

        val timestamp = Classifier.formatTransferTimestamp(testDate)
        assertEquals("151126_22:50:00", timestamp)
        assertEquals("/storage/emulated/0/Download/SmartDocsTransferd", Classifier.SMART_DOCS_TRANSFER_BASE_PATH)

        val fullPath = Classifier.buildTransferFullPath(date = testDate)
        assertEquals("/storage/emulated/0/Download/SmartDocsTransferd/151126_22:50:00", fullPath)
    }

    @Test
    fun rejectedNonTextualStatusAndFiltering() {
        val testDoc = Doc(
            uri = "content://media/101",
            name = "blank_image.jpg",
            type = "Image",
            modified = 1700000000L,
            size = 2048L,
            status = "REJECTED_NON_TEXTUAL",
            category = "Rejected Non-Textual"
        )
        assertEquals("REJECTED_NON_TEXTUAL", testDoc.status)
        assertEquals("Rejected Non-Textual", testDoc.category)

        val persistentDocs = listOf(
            testDoc,
            Doc(uri = "content://media/102", name = "aadhaar.pdf", type = "PDF", modified = 1700000000L, size = 5000L, status = "True", category = "Identity"),
            Doc(uri = "content://media/103", name = "receipt.pdf", type = "PDF", modified = 1700000000L, size = 3000L, status = "False", category = "Finance")
        )

        // Non-textual documents (< 5 chars) saved with status = "REJECTED_NON_TEXTUAL" or "NO_TEXT"
        val nonTextUris = persistentDocs.filter { it.status == "REJECTED_NON_TEXTUAL" || it.status == "NO_TEXT" }.map { it.uri }.toSet()
        assertTrue(nonTextUris.contains("content://media/101"))
        assertFalse(nonTextUris.contains("content://media/102"))
        assertFalse(nonTextUris.contains("content://media/103"))

        // Eligible candidates filtering excludes rejected non-textual files
        val candidates = listOf(
            Doc(uri = "content://media/101", name = "blank_image.jpg", type = "Image", modified = 1700000000L, size = 2048L),
            Doc(uri = "content://media/103", name = "receipt.pdf", type = "PDF", modified = 1700000000L, size = 3000L)
        )
        val eligible = candidates.filter { it.uri !in nonTextUris }
        assertEquals(1, eligible.size)
        assertEquals("receipt.pdf", eligible[0].name)
    }
}
