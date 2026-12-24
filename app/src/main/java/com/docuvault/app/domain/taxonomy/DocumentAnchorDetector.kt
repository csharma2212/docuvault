package com.docuvault.app.domain.taxonomy

import com.docuvault.app.domain.model.DocumentCategory

data class DocumentAnchorMatch(
    val category: DocumentCategory,
    val docType: String,
    val score: Int,
    val requiredTokens: Set<String> = emptySet(),
    val forbiddenTokens: Set<String> = emptySet()
)

/**
 * Anchor-weighted domain detector that prevents stray fine-print keywords
 * (e.g., "insurance" on an Aadhaar letter) from hijacking high-confidence documents.
 */
object DocumentAnchorDetector {

    private val aadhaarNumberRegex = Regex("""\b\d{4}\s+\d{4}\s+\d{4}\b""")
    private val panRegex = Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""")
    private val vehicleRegRegex = Regex("""\b[A-Z]{2}[\s\-]*\d{1,2}[\s\-]*[A-Z]{1,3}[\s\-]*\d{4}\b""")

    fun detectStrongAnchor(extractedText: String): DocumentAnchorMatch? {
        if (extractedText.isBlank()) return null
        val header = extractedText.take((extractedText.length / 4).coerceAtLeast(300))

        val candidates = listOf(
            scoreBirthCertificate(extractedText, header),
            scoreAadhaarUpdateForm(extractedText, header),
            scorePoliceVerification(extractedText, header),
            scoreUtilityBill(extractedText, header),
            scoreAadhaar(extractedText, header),
            scorePan(extractedText, header),
            scorePassport(extractedText, header),
            scoreDrivingLicense(extractedText, header),
            scoreMedical(extractedText, header),
            scoreTax(extractedText, header),
            scoreTravel(extractedText, header),
            scoreVehicleInsurance(extractedText, header)
        ).filter { it.score >= 55 }.sortedByDescending { it.score }

        val best = candidates.firstOrNull() ?: return null
        val second = candidates.getOrNull(1)
        if (second != null && best.category != second.category && best.score - second.score < 20) {
            return null
        }
        return best
    }

    private fun scorePhrase(text: String, header: String, phrase: String, weight: Int): Int {
        val inText = text.contains(phrase, ignoreCase = true)
        if (!inText) return 0
        val headerBonus = if (header.contains(phrase, ignoreCase = true)) 10 else 0
        return weight + headerBonus
    }

    private fun scoreBirthCertificate(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "birth certificate", 95)
        score += scorePhrase(text, header, "certificate of birth", 95)
        score += scorePhrase(text, header, "जन्म प्रमाण पत्र", 95)
        score += scorePhrase(text, header, "जन्म प्रमाण-पत्र", 95)
        score += scorePhrase(text, header, "registration of births and deaths", 80)
        score += scorePhrase(text, header, "registration of births", 75)
        score += scorePhrase(text, header, "registrar of births", 75)
        score += scorePhrase(text, header, "place of birth", 35)
        score += scorePhrase(text, header, "name of mother", 30)
        score += scorePhrase(text, header, "name of father", 30)
        score += scorePhrase(text, header, "date of registration", 25)
        score += scorePhrase(text, header, "date of birth", 20)

        return DocumentAnchorMatch(
            category = DocumentCategory.IDENTITY,
            docType = "BirthCertificate",
            score = score,
            requiredTokens = setOf("birth"),
            forbiddenTokens = setOf("aadhar", "aadhaar", "pan", "passport", "insurance", "policy", "boardingpass")
        )
    }

    private fun scoreAadhaarUpdateForm(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "aadhaar enrolment/update", 110)
        score += scorePhrase(text, header, "aadhaar update form", 110)
        score += scorePhrase(text, header, "aadhar update form", 110)
        score += scorePhrase(text, header, "aadhaar update", 85)
        score += scorePhrase(text, header, "aadhar update", 85)
        score += scorePhrase(text, header, "enrolment/update form", 90)
        score += scorePhrase(text, header, "demographic update", 75)
        score += scorePhrase(text, header, "update/correction", 75)
        return DocumentAnchorMatch(
            category = DocumentCategory.IDENTITY,
            docType = "AadhaarUpdateForm",
            score = score,
            requiredTokens = setOf("update"),
            forbiddenTokens = setOf("insurance", "policy", "boardingpass")
        )
    }

    private fun scorePoliceVerification(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "police verification", 110)
        score += scorePhrase(text, header, "police clearance", 110)
        score += scorePhrase(text, header, "character certificate", 95)
        score += scorePhrase(text, header, "superintendent of police", 75)
        score += scorePhrase(text, header, "no criminal record", 75)
        score += scorePhrase(text, header, "police station", 45)
        score += scorePhrase(text, header, "thana", 40)
        return DocumentAnchorMatch(
            category = DocumentCategory.IDENTITY,
            docType = "PoliceVerification",
            score = score,
            requiredTokens = setOf("police"),
            forbiddenTokens = setOf("aadhar", "aadhaar", "pan", "boardingpass")
        )
    }

    private fun scoreUtilityBill(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "indraprastha gas", 115)
        score += scorePhrase(text, header, "igl", 85)
        score += scorePhrase(text, header, "piped natural gas", 80)
        score += scorePhrase(text, header, "jalkal", 100)
        score += scorePhrase(text, header, "jal kal", 100)
        score += scorePhrase(text, header, "electricity bill", 95)
        score += scorePhrase(text, header, "gas bill", 95)
        score += scorePhrase(text, header, "water bill", 95)
        score += scorePhrase(text, header, "bp number", 40)
        score += scorePhrase(text, header, "ca number", 40)
        return DocumentAnchorMatch(
            category = DocumentCategory.BILLING,
            docType = "UtilityBill",
            score = score,
            requiredTokens = setOf("bill"),
            forbiddenTokens = setOf("aadhar", "aadhaar", "pan", "passport")
        )
    }

    private fun scoreAadhaar(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "unique identification authority of india", 70)
        score += scorePhrase(text, header, "uidai", 60)
        score += scorePhrase(text, header, "aadhaar", 55)
        score += scorePhrase(text, header, "aadhar", 55)
        score += scorePhrase(text, header, "आधार", 55)
        score += scorePhrase(text, header, "enrolment no", 35)
        score += scorePhrase(text, header, "virtual id", 25)
        if (aadhaarNumberRegex.containsMatchIn(text)) score += 45

        // Penalize when document clearly belongs to another type that merely cites an Aadhaar number
        val nonAadhaarIndicators = listOf(
            "birth certificate", "certificate of birth", "registration of births", "जन्म प्रमाण",
            "indian income tax return", "income tax return", "itr-v", "itr acknowledgement",
            "traces", "tdscpc", "form 16", "form no. 16", "section 203",
            "police verification", "police clearance", "character certificate",
            "indraprastha gas", "piped natural gas", "electricity bill", "gas bill", "water bill",
            "aadhaar update", "aadhar update", "enrolment/update"
        )
        if (nonAadhaarIndicators.any { text.contains(it, ignoreCase = true) }) {
            score -= 80
        }

        return DocumentAnchorMatch(
            category = DocumentCategory.IDENTITY,
            docType = "Aadhaar",
            score = score,
            requiredTokens = setOf("aadhar", "aadhaar"),
            forbiddenTokens = setOf("insurance", "policy", "premium", "claim", "receipt", "boardingpass", "labreport")
        )
    }

    private fun scorePan(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "permanent account number", 65)
        score += scorePhrase(text, header, "income tax department", 55)
        if (panRegex.containsMatchIn(text) &&
            (text.contains("pan", ignoreCase = true) || text.contains("income tax", ignoreCase = true))
        ) {
            score += 45
        }
        return DocumentAnchorMatch(
            category = DocumentCategory.IDENTITY,
            docType = "PAN",
            score = score,
            requiredTokens = setOf("pan"),
            forbiddenTokens = setOf("insurance", "policy", "prescription", "labreport", "boardingpass")
        )
    }

    private fun scorePassport(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "passport no", 60)
        score += scorePhrase(text, header, "passport number", 60)
        score += scorePhrase(text, header, "republic of india", 30)
        score += scorePhrase(text, header, "given name", 35)
        score += scorePhrase(text, header, "place of issue", 35)
        return DocumentAnchorMatch(
            category = DocumentCategory.IDENTITY,
            docType = "Passport",
            score = score,
            requiredTokens = setOf("passport"),
            forbiddenTokens = setOf("insurance", "policy", "labreport", "prescription")
        )
    }

    private fun scoreDrivingLicense(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "driving licence", 65)
        score += scorePhrase(text, header, "driving license", 65)
        score += scorePhrase(text, header, "transport department", 40)
        score += scorePhrase(text, header, "rto", 30)
        return DocumentAnchorMatch(
            category = DocumentCategory.IDENTITY,
            docType = "DrivingLicense",
            score = score,
            requiredTokens = setOf("driving", "license", "licence", "dl"),
            forbiddenTokens = setOf("insurance", "policy", "labreport", "prescription")
        )
    }

    private fun scoreMedical(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "patient name", 45)
        score += scorePhrase(text, header, "patient :", 40)
        score += scorePhrase(text, header, "lab no", 50)
        score += scorePhrase(text, header, "specimen", 45)
        score += scorePhrase(text, header, "pathlabs", 50)
        score += scorePhrase(text, header, "diagnostics", 40)
        score += scorePhrase(text, header, "modality", 50)
        score += scorePhrase(text, header, "ref. phys", 45)
        score += scorePhrase(text, header, "prescription", 50)
        score += scorePhrase(text, header, "प्रिस्क्रिप्शन", 55)
        score += scorePhrase(text, header, "डॉक्टर", 45)
        score += scorePhrase(text, header, "diagnosis", 40)
        score += scorePhrase(text, header, "hba1c", 45)
        score += scorePhrase(text, header, "ultrasound", 45)
        score += scorePhrase(text, header, "fibroscan", 50)
        score += scorePhrase(text, header, "discharge summary", 55)
        return DocumentAnchorMatch(
            category = DocumentCategory.MEDICAL,
            docType = "MedicalReport",
            score = score,
            requiredTokens = emptySet(),
            forbiddenTokens = setOf("aadhar", "aadhaar", "boardingpass", "form16", "itr")
        )
    }

    private fun scoreTax(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "form no. 16", 90)
        score += scorePhrase(text, header, "form 16", 85)
        score += scorePhrase(text, header, "certificate under section 203", 75)
        score += scorePhrase(text, header, "traces", 85)
        score += scorePhrase(text, header, "tdscpc", 85)
        score += scorePhrase(text, header, "tds", 45)
        score += scorePhrase(text, header, "indian income tax return", 95)
        score += scorePhrase(text, header, "income tax return", 90)
        score += scorePhrase(text, header, "itr-v", 90)
        score += scorePhrase(text, header, "itr acknowledgement", 90)
        score += scorePhrase(text, header, "e-filing", 50)
        score += scorePhrase(text, header, "assessment year", 40)
        val docType = when {
            text.contains("form 16", true) || text.contains("form no. 16", true) -> "Form16"
            text.contains("traces", true) || text.contains("tdscpc", true) -> "TRACES"
            else -> "ITR"
        }
        return DocumentAnchorMatch(
            category = DocumentCategory.FINANCE,
            docType = docType,
            score = score,
            requiredTokens = setOf("form16", "itr", "traces", "tax"),
            forbiddenTokens = setOf("aadhar", "aadhaar", "insurance", "medical", "prescription")
        )
    }

    private fun scoreTravel(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "boarding pass", 75)
        score += scorePhrase(text, header, "pnr", 45)
        score += scorePhrase(text, header, "flight", 35)
        score += scorePhrase(text, header, "seat", 25)
        return DocumentAnchorMatch(
            category = DocumentCategory.TRAVEL,
            docType = "BoardingPass",
            score = score,
            requiredTokens = setOf("boarding", "flight", "ticket", "hotel", "itinerary"),
            forbiddenTokens = setOf("aadhar", "aadhaar", "insurance", "medical", "form16")
        )
    }

    private fun scoreVehicleInsurance(text: String, header: String): DocumentAnchorMatch {
        var score = 0
        score += scorePhrase(text, header, "motor policy", 55)
        score += scorePhrase(text, header, "private car", 45)
        score += scorePhrase(text, header, "two wheeler", 45)
        score += scorePhrase(text, header, "registration no", 40)
        score += scorePhrase(text, header, "chassis no", 45)
        score += scorePhrase(text, header, "engine no", 45)
        if (vehicleRegRegex.containsMatchIn(text)) score += 35
        return DocumentAnchorMatch(
            category = DocumentCategory.PROPERTY,
            docType = "VehicleInsurance",
            score = score,
            requiredTokens = setOf("policy", "insurance"),
            forbiddenTokens = setOf("aadhar", "aadhaar", "medical", "prescription", "boardingpass")
        )
    }
}
