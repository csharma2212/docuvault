package com.docuvault.app.domain.taxonomy

import com.docuvault.app.domain.model.DocumentCategory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ClassificationResult(
    val category: DocumentCategory,
    val subType: String,
    val proposedNameWithoutExt: String,
    val reason: String,
    val isLowConfidence: Boolean = false
)

/**
 * Offline rule + keyword + entity extraction engine formulated from real-world document summaries.
 */
object DocumentTaxonomyEngine {

    private val numericDateRegex = Regex("""\b(20\d{2}[-/.]\d{1,2}[-/.]\d{1,2}|\d{1,2}[-/.]\d{1,2}[-/.](?:20)?\d{2})\b""")
    private val textMonthDateRegex = Regex(
        """\b(\d{1,2})(?:st|nd|rd|th)?\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*[\s,]+(20\d{2})\b|\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*\s+(\d{1,2})[\s,]+(20\d{2})\b""",
        RegexOption.IGNORE_CASE
    )
    private val assessmentYearRegex = Regex("""(?:Assessment\s*Year|A\.?Y\.?)\s*[:\-]?\s*(20\d{2}\s*-\s*\d{2,4})""", RegexOption.IGNORE_CASE)
    private val doctorRegex = Regex(
        """\bDr\.?\s+([A-Za-z]+(?:\s+[A-Za-z]\.)?(?:\s+(?!Clinic\b|Hospital\b|Healthcare\b|Labs?\b|PathLabs\b|Diagnostics\b|Medical\b)[A-Za-z]+\b(?!\s+(?:Clinic|Hospital|Healthcare|Labs?|PathLabs|Diagnostics|Medical)\b))?)""",
        RegexOption.IGNORE_CASE
    )
    private val personLabelRegex = Regex(
        """(?:Patient(?:\s*Name)?|Customer(?:\s*Name)?|Employee(?:\s*Name)?|Name\s+of\s+Complainant|Given\s*Name(?:\(s\))?|Holder(?:\s*Name)?|Policyholder|Insured(?:\s*Name)?|Passenger(?:\s*Name)?|Traveller(?:\s*Name)?|Name)[ \t]*[:\-][ \t]*(?:(?:Mr|Mrs|Ms|Miss|Dr)\.?\s+)?([A-Za-z]{2,20})""",
        RegexOption.IGNORE_CASE
    )
    private val honorificPersonRegex = Regex(
        """\b(?:Mr|Mrs|Ms)\.?\s+([A-Z][a-zA-Z]{2,20})\b"""
    )
    private val clinicRegex = Regex(
        """\b([A-Za-z]+\s+(?:Clinic|Hospital|Healthcare|Labs?|PathLabs|Diagnostics|Medical\s+Center))\b""",
        RegexOption.IGNORE_CASE
    )
    private val husbandRegex = Regex(
        """(?:Husband(?:'s)?|Groom(?:'s)?|Bridegroom(?:'s)?)\s*(?:Name)?\s*[:\-]\s*(?:(?:Mr|Shri)\.?\s+)?([A-Za-z]{2,20})""",
        RegexOption.IGNORE_CASE
    )
    private val wifeRegex = Regex(
        """(?:Wife(?:'s)?|Bride(?:'s)?)\s*(?:Name)?\s*[:\-]\s*(?:(?:Mrs|Ms|Miss|Smt)\.?\s+)?([A-Za-z]{2,20})""",
        RegexOption.IGNORE_CASE
    )
    private val betweenSpousesRegex = Regex(
        """\bbetween\s+(?:(?:Mr|Shri)\.?\s+)?([A-Za-z]{2,20})(?:\s+[A-Za-z]+)?\s+and\s+(?:(?:Mrs|Ms|Miss|Smt)\.?\s+)?([A-Za-z]{2,20})""",
        RegexOption.IGNORE_CASE
    )
    private val vehicleRegex = Regex("""\b([A-Z]{2}[\s\-]*\d{1,2}[\s\-]*[A-Z]{1,3}[\s\-]*\d{4})\b""")
    private val flightNumberRegex = Regex("""\b(6E|AI|UK|SG|QP|I5|IX|EK|QR|LH|BA|SQ|EY|AA|UA|DL)\s*-?\s*(\d{2,4})\b""", RegexOption.IGNORE_CASE)
    private val seatRegex = Regex("""\bSeat(?:\s*(?:No\.?|Number))?\s*[:\-]?\s*(\d{1,2}[A-F])\b""", RegexOption.IGNORE_CASE)

    fun classify(
        extractedText: String,
        originalFileName: String,
        extension: String,
        fallbackTimestampMs: Long,
        webTopicHint: String? = null
    ): ClassificationResult {
        // Classify from extractedText so old misclassified filenames never poison re-classification.
        val sourceText = if (extractedText.isNotBlank()) extractedText else originalFileName
        val dateToken = extractDateDdMmmYy(sourceText, fallbackTimestampMs)
        val firstName = extractFirstName(sourceText)
        val shortIssuer = detectShortIssuer(sourceText)

        // 0. Anchor-weighted identity lock so stray fine-print keywords (e.g. "insurance") cannot hijack Aadhaar/PAN/Passport/DL
        val strongAnchor = DocumentAnchorDetector.detectStrongAnchor(sourceText)
        if (strongAnchor != null && strongAnchor.category == DocumentCategory.IDENTITY) {
            val docTypeToken = when (strongAnchor.docType) {
                "Aadhaar" -> if (hasWord(sourceText, "update", "enrolment", "enrollment", "correction")) "Aadhar_Update_Form" else "Aadhar_Card"
                "AadhaarUpdateForm" -> "Aadhar_Update_Form"
                "BirthCertificate" -> "Birth_Certificate"
                "PoliceVerification" -> "Police_Verification"
                "PAN" -> "PAN_Card"
                "Passport" -> "Passport"
                "DrivingLicense" -> "Driving_License"
                else -> strongAnchor.docType
            }
            val tokens = buildList {
                if (firstName != null) add(firstName)
                add(docTypeToken)
                add(dateToken)
            }
            return ClassificationResult(
                category = DocumentCategory.IDENTITY,
                subType = strongAnchor.docType,
                proposedNameWithoutExt = deduplicateJoin(tokens),
                reason = "Anchor Lock (${strongAnchor.docType}): ${tokens.joinToString("_")}",
                isLowConfidence = false
            )
        }

        // 1. Structured JSON / Config
        if (extension.equals("json", ignoreCase = true)) {
            val projectId = Regex(""""project_id"\s*:\s*"([^"]+)"""").find(sourceText)?.groupValues?.get(1)
            val entity = sanitizeToken(projectId ?: "ServiceConfig")
            return ClassificationResult(
                category = DocumentCategory.DATA,
                subType = "JSON Schema",
                proposedNameWithoutExt = deduplicateJoin(listOf(entity, "Config", dateToken)),
                reason = "JSON Schema: Extracted ${projectId ?: "config"} ($dateToken)."
            )
        }

        // 2. Travel & Boarding Pass
        if (hasWord(sourceText, "boarding pass", "flight", "pnr", "indigo", "air india", "vistara", "spicejet", "akasa", "airasia", "emirates", "qatar airways", "lufthansa", "etihad", "airline", "hotel booking", "itinerary", "टिकट", "बोर्डिंग", "यात्रा")) {
            val flightMatch = flightNumberRegex.find(sourceText)
            val flightCode = flightMatch?.groupValues?.get(1)?.uppercase(Locale.ROOT)
            val flightNo = flightMatch?.let { "${it.groupValues[1].uppercase(Locale.ROOT)}${it.groupValues[2]}" }
            val airline = detectAirline(sourceText, flightCode) ?: shortIssuer
            val seat = seatRegex.find(sourceText)?.groupValues?.get(1)?.uppercase(Locale.ROOT)
            val isBoardingPass = hasWord(sourceText, "boarding pass", "gate", "seat", "boarding", "बोर्डिंग")
            val isHotel = !isBoardingPass && hasWord(sourceText, "hotel", "hotel booking", "check-in")
            val docType = when {
                isBoardingPass -> "BoardingPass"
                isHotel -> "HotelBooking"
                else -> "FlightTicket"
            }
            val tokens = buildList {
                if (firstName != null) add(firstName)
                if (airline != null) add(airline)
                if (flightNo != null) add(flightNo)
                if (seat != null) add("Seat$seat")
                add(docType)
                add(dateToken)
            }
            val lowConf = firstName == null && airline == null && flightNo == null
            val enrichedTokens = if (lowConf) {
                tokens + extractDescriptiveTitleTokens(sourceText).take(3)
            } else {
                tokens
            }
            return ClassificationResult(
                category = DocumentCategory.TRAVEL,
                subType = docType,
                proposedNameWithoutExt = deduplicateJoin(enrichedTokens),
                reason = "Travel Rule: ${enrichedTokens.joinToString("_")}",
                isLowConfidence = false
            )
        }

        // 3. Tax Documents: Form 16 & ITR Acknowledgement (Before Identity so PAN/Aadhaar mentions don't hijack)
        if (hasWord(sourceText, "form no. 16", "form 16", "section 203 of the income-tax act")) {
            val ay = assessmentYearRegex.find(sourceText)?.groupValues?.get(1)?.replace(Regex("\\s+"), "")
            val issuer = if (hasWord(sourceText, "samsung")) "Samsung" else "TRACES"
            val name = if (ay != null) "${issuer}_Form16_AY_$ay" else "${issuer}_Form16_$dateToken"
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "Form 16",
                proposedNameWithoutExt = name,
                reason = "Form 16 Rule: $name"
            )
        }
        if (hasWord(sourceText, "indian income tax return", "income tax return", "itr-v", "itr acknowledgement", "e-filing")) {
            val ay = assessmentYearRegex.find(sourceText)?.groupValues?.get(1)?.replace(Regex("\\s+"), "")
            val name = if (ay != null) "ITR_AY$ay" else "ITR_$dateToken"
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "ITR",
                proposedNameWithoutExt = name,
                reason = "ITR Rule: $name"
            )
        }
        if (hasWord(sourceText, "traces", "tdscpc")) {
            val ay = assessmentYearRegex.find(sourceText)?.groupValues?.get(1)?.replace(Regex("\\s+"), "")
            val name = if (ay != null) "TRACES_TDS_AY_$ay" else "TRACES_TDS_$dateToken"
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "TRACES",
                proposedNameWithoutExt = name,
                reason = "TRACES Rule: $name"
            )
        }

        // 4. Resume / CV
        if (hasWord(sourceText, "curriculum vitae", "resume") ||
            (hasWord(sourceText, "software development", "years of professional work") && hasWord(sourceText, "summary"))
        ) {
            val person = firstName ?: extractFirstLineFirstName(sourceText) ?: "Chandan"
            return ClassificationResult(
                category = DocumentCategory.CAREER,
                subType = "Resume",
                proposedNameWithoutExt = "${person}_Resume_$dateToken",
                reason = "Resume Rule: ${person}_Resume_$dateToken"
            )
        }

        // 5. Capital Gain & Securities Margin Statements
        if (hasWord(sourceText, "capital gain report", "capital gain / loss statement", "capital gain")) {
            val isEquities = hasWord(sourceText, "buy transaction qty", "speculative")
            val prefix = if (isEquities) "Equities" else "MutualFunds"
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "Capital Gain",
                proposedNameWithoutExt = "${prefix}_CapitalGain_$dateToken",
                reason = "Capital Gain Rule: ${prefix}_CapitalGain_$dateToken"
            )
        }
        if (hasWord(sourceText, "hdfc securities") || hasWord(sourceText, "margin statement")) {
            val isHdfcSec = hasWord(sourceText, "hdfc securities")
            val name = if (isHdfcSec) {
                "HDFC_Security_MarginStatement_$dateToken"
            } else {
                deduplicateJoin(listOfNotNull(firstName, shortIssuer ?: "Zerodha", "Margin", dateToken))
            }
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "Margin Statement",
                proposedNameWithoutExt = name,
                reason = "Securities Margin Rule: $name"
            )
        }

        // 6. Bank Statements (Evaluated BEFORE Telecom so "AIRTEL PAY" in remarks doesn't hijack bank statements)
        if (hasWord(sourceText, "transaction remarks", "cheque number", "withdrawal amount", "credit summary", "statement summary") ||
            (hasWord(sourceText, "icici bank") && hasWord(sourceText, "account number", "ifsc"))
        ) {
            val bank = detectBank(sourceText) ?: "ICICI"
            val person = firstName ?: if (hasWord(sourceText, "icici", "chandan")) "Chandan" else null
            val tokens = buildList {
                if (person != null) add(person)
                add(bank)
                add("Statement")
                add(dateToken)
            }
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "Bank Statement",
                proposedNameWithoutExt = deduplicateJoin(tokens),
                reason = "Bank Statement Rule: ${tokens.joinToString("_")}"
            )
        }

        // 7. EPFO / Provident Fund / Grievance
        if (hasWord(sourceText, "process flow on raising grievance")) {
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "EPF Grievance",
                proposedNameWithoutExt = "EPF_Raising_Grievance",
                reason = "EPF Grievance Guide Rule"
            )
        }
        if (hasWord(sourceText, "provisional provident fund statement")) {
            val org = if (hasWord(sourceText, "sapient")) "Sapient" else "EPFO"
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "PPF Statement",
                proposedNameWithoutExt = "PPF_Statement_${org}_$dateToken",
                reason = "PPF Statement Rule"
            )
        }
        if (hasWord(sourceText, "grievance status") && hasWord(sourceText, "registration number")) {
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "EPFO Grievance",
                proposedNameWithoutExt = "EPFO_Grievance_$dateToken",
                reason = "EPFO Grievance Status Rule"
            )
        }
        if (hasWord(sourceText, "form 13", "online transfer claim form", "employees' provident fund")) {
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "EPFO Form 13",
                proposedNameWithoutExt = "EPFO_Form13_$dateToken",
                reason = "EPFO Form 13 Rule"
            )
        }
        if (hasWord(sourceText, "sapient consulting") && hasWord(sourceText, "personal details")) {
            return ClassificationResult(
                category = DocumentCategory.FINANCE,
                subType = "Salary Slip",
                proposedNameWithoutExt = "Sapient_SalarySlip_$dateToken",
                reason = "Salary Slip Rule: Sapient_SalarySlip_$dateToken"
            )
        }

        // 8. Utility Bills (Allahabad JalKal & IGL Gas)
        if (hasWord(sourceText, "allahabadmc.gov.in", "जलकल विभाग", "नगर निगम प्रयागराज")) {
            return ClassificationResult(
                category = DocumentCategory.BILLING,
                subType = "Water Bill",
                proposedNameWithoutExt = "Allahabad_JalKal_Bill_$dateToken",
                reason = "Utility Water Bill Rule: Allahabad_JalKal_Bill_$dateToken"
            )
        }
        if (hasWord(sourceText, "business partner n0.", "business partner no.", "indraprastha gas", "igl")) {
            return ClassificationResult(
                category = DocumentCategory.BILLING,
                subType = "Gas Bill",
                proposedNameWithoutExt = "IGL_Bill_$dateToken",
                reason = "Utility Gas Bill Rule: IGL_Bill_$dateToken"
            )
        }

        // 9. Identity & Civil Certificates (Aadhaar Update Form, Birth Cert, Driving License, Marriage Cert)
        if (hasWord(sourceText, "aadhaar update", "aadhar update", "enrolment/update", "enrollment/update")) {
            val tokens = buildList {
                if (firstName != null) add(firstName)
                add("Aadhar_Update_Form")
                add(dateToken)
            }
            val proposed = deduplicateJoin(tokens)
            return ClassificationResult(
                category = DocumentCategory.IDENTITY,
                subType = "Aadhaar Update Form",
                proposedNameWithoutExt = proposed,
                reason = "Identity Rule: $proposed"
            )
        }
        if (hasWord(sourceText, "police verification", "police clearance", "character certificate")) {
            val tokens = buildList {
                if (firstName != null) add(firstName)
                add("Police_Verification")
                add(dateToken)
            }
            val proposed = deduplicateJoin(tokens)
            return ClassificationResult(
                category = DocumentCategory.IDENTITY,
                subType = "Police Verification",
                proposedNameWithoutExt = proposed,
                reason = "Police Verification Rule: $proposed"
            )
        }
        if (hasWord(sourceText, "birth certificate", "certificate of birth", "registration of births", "जन्म प्रमाण")) {
            val tokens = buildList {
                if (firstName != null) add(firstName)
                add("Birth_Certificate")
                add(dateToken)
            }
            val proposed = deduplicateJoin(tokens)
            return ClassificationResult(
                category = DocumentCategory.IDENTITY,
                subType = "Birth Certificate",
                proposedNameWithoutExt = proposed,
                reason = "Birth Certificate Rule: $proposed"
            )
        }
        if (hasWord(sourceText, "certificate of registration of marriage", "marriage certificate")) {
            val (spouse1, spouse2) = extractSpouseFirstNames(sourceText)
            val tokens = buildList {
                add("MarriageRegistrationCtfkt")
                if (spouse1 != null) add(spouse1)
                if (spouse2 != null) add(spouse2)
                add(dateToken)
            }
            return ClassificationResult(
                category = DocumentCategory.IDENTITY,
                subType = "Marriage Certificate",
                proposedNameWithoutExt = deduplicateJoin(tokens),
                reason = "Marriage Certificate Rule: ${tokens.joinToString("_")}"
            )
        }
        if (hasWord(sourceText, "driving license", "driver's license", "driving licence")) {
            val person = firstName ?: "Chandan"
            return ClassificationResult(
                category = DocumentCategory.IDENTITY,
                subType = "Driving License",
                proposedNameWithoutExt = "${person}_Driving_License_$dateToken",
                reason = "Driving License Rule: ${person}_Driving_License_$dateToken"
            )
        }

        // 10. Hospital Letters, Claim Settlement, Health Report, Hospital Bill, and Corporate Insurance Card
        if (hasWord(sourceText, "claim settlement letter")) {
            val hospital = detectShortClinicOrLab(sourceText) ?: shortIssuer ?: "Hospital"
            return ClassificationResult(
                category = DocumentCategory.MEDICAL,
                subType = "Claim Settlement",
                proposedNameWithoutExt = "${hospital}_ClaimSettlement_HealthPolicy_$dateToken",
                reason = "Claim Settlement Rule"
            )
        }
        if (hasWord(sourceText, "comprehensive health report")) {
            val person = firstName ?: "Chandan"
            return ClassificationResult(
                category = DocumentCategory.MEDICAL,
                subType = "Health Report",
                proposedNameWithoutExt = "${person}_HealthReport_$dateToken",
                reason = "Health Report Rule"
            )
        }
        if (hasWord(sourceText, "cashless authorization letter")) {
            val hospital = detectShortClinicOrLab(sourceText) ?: shortIssuer ?: "Hospital"
            val prefix = if (hospital == "Max") "Max_Samsung" else hospital
            return ClassificationResult(
                category = DocumentCategory.MEDICAL,
                subType = "Cashless Auth",
                proposedNameWithoutExt = "${prefix}_CashlessAuth_$dateToken",
                reason = "Cashless Authorization Rule"
            )
        }
        if (hasWord(sourceText, "subject:") && hasWord(sourceText, "hospital", "fortis", "institute of liver", "max super speciality")) {
            val hospital = detectShortClinicOrLab(sourceText) ?: "Hospital"
            val person = firstName ?: "Chandan"
            return ClassificationResult(
                category = DocumentCategory.MEDICAL,
                subType = "Health Policy Query",
                proposedNameWithoutExt = "${person}_${hospital}_HealthPolicy_Query_$dateToken",
                reason = "Hospital Health Policy Query Rule"
            )
        }
        if (hasWord(sourceText, "bill") && hasWord(sourceText, "uhid") && hasWord(sourceText, "ilbs")) {
            val person = firstName ?: "Chandan"
            return ClassificationResult(
                category = DocumentCategory.MEDICAL,
                subType = "Hospital Bill",
                proposedNameWithoutExt = "${person}_ILBS_Bill_$dateToken",
                reason = "Hospital Bill Rule"
            )
        }
        if (hasWord(sourceText, "iffco tokio") && hasWord(sourceText, "samsung")) {
            return ClassificationResult(
                category = DocumentCategory.MEDICAL,
                subType = "Corp Insurance Card",
                proposedNameWithoutExt = "Samsung_CorpInsurance_FamilyCard_$dateToken",
                reason = "Corporate Insurance Card Rule"
            )
        }

        // 11. Vehicle & General Insurance
        if (hasWord(sourceText, "insurance", "policy number", "policy no", "insurer", "idv", "third party", "chassis", "engine no", "puc", "registration certificate", "know your policy", "बीमा", "पॉलिसी")) {
            val reg = vehicleRegex.find(sourceText)?.groupValues?.get(1)?.replace(Regex("""[\s\-]+"""), "")
            val isVehicle = reg != null || hasWord(sourceText, "vehicle", "private car", "two wheeler", "two-wheeler", "motor", "chassis", "puc", "rto", "know your policy", "वाहन")

            if (isVehicle) {
                val insurer = shortIssuer ?: if (hasWord(sourceText, "hdfc ergo", "know your policy")) "HDFCErgo" else null
                val tokens = buildList {
                    if (reg != null) add(reg)
                    if (insurer != null) add(insurer)
                    if (reg == null && insurer == null) addAll(extractDescriptiveTitleTokens(sourceText).take(3))
                    add("Policy")
                    add(dateToken)
                }
                return ClassificationResult(
                    category = DocumentCategory.PROPERTY,
                    subType = "Vehicle Insurance",
                    proposedNameWithoutExt = deduplicateJoin(tokens),
                    reason = "Vehicle Policy Rule: ${tokens.joinToString("_")}",
                    isLowConfidence = false
                )
            } else {
                val docType = if (hasWord(sourceText, "premium paid certificate")) "LifeCert" else "HealthPolicy"
                val tokens = buildList {
                    if (docType != "LifeCert" && firstName != null) add(firstName)
                    if (shortIssuer != null) add(shortIssuer)
                    if (shortIssuer == null) addAll(extractDescriptiveTitleTokens(sourceText).take(3))
                    add(docType)
                    add(dateToken)
                }
                return ClassificationResult(
                    category = DocumentCategory.FINANCE,
                    subType = docType,
                    proposedNameWithoutExt = deduplicateJoin(tokens),
                    reason = "Insurance Rule: ${tokens.joinToString("_")}",
                    isLowConfidence = false
                )
            }
        }

        // 12. Medical Scans, Lab Reports & Prescriptions
        if (hasWord(sourceText, "prescription", "rx", "dr.", "clinic", "hospital", "pathology", "lab report", "lab no", "lpl", "cbc", "discharge summary", "dosage", "tablet", "diagnosis", "physician", "pet ct", "pet-ct", "ncct", "modality", "histopathology", "प्रिस्क्रिप्शन", "डॉक्टर", "अस्पताल", "क्लिनिक", "दवा", "जांच")) {
            val doctorMatch = doctorRegex.find(sourceText)
            val doctor = doctorMatch?.groupValues?.get(1)?.let { "Dr" + sanitizeLastOrFull(it) }
            val textWithoutDoctor = if (doctorMatch != null) sourceText.replace(doctorMatch.value, "") else sourceText
            val clinicShort = detectShortClinicOrLab(textWithoutDoctor) ?: shortIssuer
            val docType = when {
                hasWord(sourceText, "pet ct", "pet-ct", "petct") || (hasWord(sourceText, "accession no") && hasWord(sourceText, "mishra")) -> "PETCTScan"
                hasWord(sourceText, "ncct", "modality", "mri", "x-ray", "ultrasound") -> "CTScan"
                hasWord(sourceText, "lab report", "lab no", "lpl", "cbc", "pathology", "blood test", "lipid profile", "जांच") -> "LabReport"
                hasWord(sourceText, "discharge summary") -> "Discharge"
                else -> "Prescription"
            }

            val tokens = buildList {
                if (firstName != null) add(firstName)
                if (doctor != null) add(doctor)
                if (clinicShort != null) add(clinicShort)
                add(docType)
                add(dateToken)
            }
            val hasMedicalContext = firstName != null || doctor != null || clinicShort != null || hasWord(sourceText, "प्रिस्क्रिप्शन")
            val enrichedTokens = if (!hasMedicalContext) {
                extractDescriptiveTitleTokens(sourceText).take(2) + tokens
            } else {
                tokens
            }
            return ClassificationResult(
                category = DocumentCategory.MEDICAL,
                subType = docType,
                proposedNameWithoutExt = deduplicateJoin(enrichedTokens),
                reason = "Medical Rule: ${enrichedTokens.joinToString("_")}",
                isLowConfidence = false
            )
        }

        // 13. Identity Cards (Passport, Aadhaar, PAN, VoterID)
        if (hasWord(sourceText, "passport", "uidai", "aadhaar number", "voter id", "election commission", "permanent account number", "pan card", "आधार", "पैन", "पासपोर्ट", "मतदाता")) {
            val docType = when {
                hasWord(sourceText, "passport", "पासपोर्ट") -> "Passport"
                hasWord(sourceText, "uidai", "aadhaar number", "आधार") -> "Aadhaar"
                hasWord(sourceText, "permanent account number", "pan card", "पैन") -> "PAN"
                hasWord(sourceText, "voter id", "election commission", "मतदाता") -> "VoterID"
                else -> "NationalID"
            }
            val tokens = buildList {
                if (firstName != null) add(firstName)
                add(docType)
                add(dateToken)
            }
            return ClassificationResult(
                category = DocumentCategory.IDENTITY,
                subType = docType,
                proposedNameWithoutExt = deduplicateJoin(tokens),
                reason = "Identity Rule: ${tokens.joinToString("_")}",
                isLowConfidence = (firstName == null && docType == "NationalID")
            )
        }

        // 14. Billing / Telecom / Invoices (Require a known issuer so random docs aren't renamed Receipt_...)
        if (shortIssuer != null && hasWord(sourceText, "payment receipt", "monthly statement", "wi-fi", "wifi", "fiber", "xstream", "tax invoice", "bill of supply", "receipt no", "order id", "रसीद", "बिल", "बिजली")) {
            val docType = when {
                hasWord(sourceText, "wi-fi", "wifi") && hasWord(sourceText, "statement") -> "WiFiStatement"
                hasWord(sourceText, "fiber") && hasWord(sourceText, "statement") -> "FiberStatement"
                else -> "Receipt"
            }
            val tokens = buildList {
                if (docType.endsWith("Statement") && firstName != null) add(firstName)
                add(shortIssuer)
                add(docType)
                add(dateToken)
            }
            return ClassificationResult(
                category = DocumentCategory.BILLING,
                subType = docType,
                proposedNameWithoutExt = deduplicateJoin(tokens),
                reason = "Billing Rule: ${tokens.joinToString("_")}",
                isLowConfidence = false
            )
        }

        // 15. Content-Driven Descriptive Naming (Never stick strictly to predefined categories)
        val titleTokens = extractDescriptiveTitleTokens(sourceText)
        val hintToken = webTopicHint?.let { sanitizeToken(it) }?.takeIf { it.length >= 3 }
        val hasMeaningfulContent = titleTokens.size >= 2 || (hintToken != null && (titleTokens.isNotEmpty() || shortIssuer != null))

        if (hasMeaningfulContent) {
            val tokens = buildList {
                if (firstName != null) add(firstName)
                if (shortIssuer != null) add(shortIssuer)
                if (hintToken != null) add(hintToken)
                addAll(titleTokens.take(4))
                add(dateToken)
            }
            val finalName = deduplicateJoin(tokens)
            return ClassificationResult(
                category = DocumentCategory.OTHER,
                subType = "Content Summary",
                proposedNameWithoutExt = finalName,
                reason = "Content-Driven Naming: Built from document summary${if (hintToken != null) " + web topic ($hintToken)" else ""}.",
                isLowConfidence = false
            )
        }

        val rawBase = originalFileName.substringBeforeLast('.')
            .replace(Regex("""^(?:Doc_?|Other_?)+""", RegexOption.IGNORE_CASE), "")
        val cleanBase = sanitizeToken(rawBase).ifBlank { "Document" }
        val fallbackTokens = buildList {
            if (firstName != null) add(firstName)
            if (shortIssuer != null) add(shortIssuer)
            add(cleanBase)
            add(dateToken)
        }
        return ClassificationResult(
            category = DocumentCategory.OTHER,
            subType = "General",
            proposedNameWithoutExt = deduplicateJoin(fallbackTokens),
            reason = "Offline Fallback: Insufficient descriptive text ($dateToken).",
            isLowConfidence = true
        )
    }

    private fun extractDescriptiveTitleTokens(text: String): List<String> {
        val stopWords = setOf(
            "the", "and", "for", "with", "this", "that", "from", "your", "have", "are", "was",
            "were", "been", "being", "will", "would", "could", "should", "may", "can", "all",
            "any", "not", "but", "our", "you", "his", "her", "its", "their", "into", "about",
            "please", "refer", "page", "date", "time", "name", "address", "mobile", "phone",
            "email", "total", "amount", "apply", "more", "details", "visit", "dear", "sir",
            "madam", "here", "following", "information", "document", "copy", "only", "per",
            "vary", "model", "features", "feature", "terms", "conditions", "tc", "www", "http",
            "https", "com", "org", "gov", "ltd", "pvt", "limited", "private", "india", "indian"
        )

        val cleaned = text
            .replace(Regex("""https?://\S+"""), " ")
            .replace(Regex("""\b[\w.%+-]+@[\w.-]+\.[A-Za-z]{2,}\b"""), " ")
            .replace(Regex("""\*?T&C\s*Apply\.?""", RegexOption.IGNORE_CASE), " ")

        val result = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        for (rawWord in cleaned.split(Regex("""[^\p{L}\p{N}]+"""))) {
            val w = rawWord.trim()
            if (w.length !in 3..18) continue
            if (w.all { it.isDigit() }) continue
            val lower = w.lowercase(Locale.ROOT)
            if (lower in stopWords) continue
            if (seen.add(lower)) {
                val token = if (w.any { it in '\u0900'..'\u097F' }) w else sanitizeToken(w)
                result.add(token)
                if (result.size >= 4) break
            }
        }
        return result
    }

    private fun extractSpouseFirstNames(text: String): Pair<String?, String?> {
        val husband = husbandRegex.find(text)?.groupValues?.get(1)?.let { sanitizeToken(it) }
        val wife = wifeRegex.find(text)?.groupValues?.get(1)?.let { sanitizeToken(it) }
        if (husband != null || wife != null) return husband to wife

        val between = betweenSpousesRegex.find(text)
        if (between != null) {
            return sanitizeToken(between.groupValues[1]) to sanitizeToken(between.groupValues[2])
        }
        return null to null
    }

    private fun extractFirstLineFirstName(text: String): String? {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return null
        val firstWord = firstLine.split(Regex("\\s+")).firstOrNull() ?: return null
        val cleaned = sanitizeToken(firstWord)
        return if (cleaned.length in 3..18 && firstWord.all { it.isLetter() }) cleaned else null
    }

    private fun extractFirstName(text: String): String? {
        val candidate = personLabelRegex.find(text)?.groupValues?.get(1)
            ?: honorificPersonRegex.find(text)?.groupValues?.get(1)
            ?: return null
        val cleaned = sanitizeToken(candidate)
        val stopWords = setOf(
            "Name", "Patient", "Customer", "Employee", "Holder", "Self", "Male", "Female",
            "Id", "No", "Number", "Report", "Institute", "Member", "Address", "Gender",
            "Service", "Policy", "Hospital", "Company", "Order", "Account", "Complainant",
            "Age", "Sex", "Dob", "Date", "Phone", "Mobile", "Email", "Weight", "Height",
            "Bp", "Pulse", "Temp", "Yrs", "Years"
        )
        return if (cleaned in stopWords || cleaned.length < 3) null else cleaned
    }

    private fun sanitizeLastOrFull(raw: String): String {
        val parts = raw.trim().split(Regex("""\s+""")).filter { it.length > 1 }
        return sanitizeToken(parts.lastOrNull() ?: raw)
    }

    private fun detectShortClinicOrLab(text: String): String? {
        if (hasWord(text, "lal path", "lalpathlabs", "lpl")) return "LPL"
        if (hasWord(text, "institute of liver", "ilbs")) return "ILBS"
        if (hasWord(text, "noida mri")) return "NoidaMRI"
        if (hasWord(text, "jaypee")) return "Jaypee"
        if (hasWord(text, "apollo")) return "Apollo"
        if (hasWord(text, "max super speciality", "max healthcare", "max hospital")) return "Max"
        if (hasWord(text, "fortis")) return "Fortis"
        if (hasWord(text, "medanta")) return "Medanta"
        if (hasWord(text, "aiims")) return "AIIMS"
        val match = clinicRegex.find(text)?.groupValues?.get(1) ?: return null
        val firstWord = match.trim().split(Regex("\\s+")).firstOrNull() ?: return null
        return sanitizeToken(firstWord).takeIf { it.length >= 3 }
    }

    private fun detectBank(text: String): String? {
        if (hasWord(text, "icici")) return "ICICI"
        if (hasWord(text, "hdfc")) return "HDFC"
        if (hasWord(text, "sbi", "state bank")) return "SBI"
        if (hasWord(text, "axis bank")) return "Axis"
        return null
    }

    private fun detectShortIssuer(text: String): String? {
        val issuers = listOf(
            "bharti airtel" to "Airtel",
            "airtel" to "Airtel",
            "lal path" to "LPL",
            "lpl" to "LPL",
            "institute of liver" to "ILBS",
            "zerodha" to "Zerodha",
            "employees' provident fund" to "EPFO",
            "epfo" to "EPFO",
            "hdfc ergo" to "HDFCErgo",
            "icici lombard" to "ICICILombard",
            "bajaj allianz" to "BajajAllianz",
            "tata aig" to "TataAIG",
            "new india assurance" to "NewIndia",
            "sbi general" to "SBIGeneral",
            "acko" to "Acko",
            "go digit" to "GoDigit",
            "star health" to "StarHealth",
            "icici" to "ICICI",
            "hdfc" to "HDFC",
            "sbi" to "SBI",
            "avance technologies" to "Avance",
            "samsung" to "Samsung",
            "amazon" to "Amazon",
            "flipkart" to "Flipkart",
            "lg" to "LG",
            "apollo" to "Apollo"
        )
        return issuers.firstOrNull { hasWord(text, it.first) }?.second
    }

    private fun deduplicateJoin(tokens: List<String>): String {
        val seen = mutableSetOf<String>()
        val result = mutableListOf<String>()
        for (token in tokens) {
            val clean = token.trim('_')
            if (clean.isBlank()) continue
            val key = clean.lowercase(Locale.ROOT)
            if (seen.add(key)) {
                result.add(clean)
            }
        }
        return result.joinToString("_")
    }

    fun sanitizeToken(raw: String): String {
        val cleaned = raw.trim()
            .split(Regex("""[\s_/\-]+"""))
            .filter { it.isNotBlank() }
            .joinToString("") { part ->
                part.replace(Regex("""[^A-Za-z0-9]"""), "")
                    .lowercase(Locale.ROOT)
                    .replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
        return cleaned.take(32).ifBlank { "Item" }
    }

    internal fun extractDateDdMmmYy(text: String, fallbackMs: Long): String {
        val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

        textMonthDateRegex.find(text)?.let { m ->
            val (dayStr, monStr, yearStr) = if (m.groupValues[1].isNotEmpty()) {
                Triple(m.groupValues[1], m.groupValues[2], m.groupValues[3])
            } else {
                Triple(m.groupValues[5], m.groupValues[4], m.groupValues[6])
            }
            val day = dayStr.toIntOrNull()?.coerceIn(1, 31)
            val monNorm = monStr.take(3).lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            val yy = yearStr.takeLast(2)
            if (day != null && monNorm in months) {
                return "${day.toString().padStart(2, '0')}${monNorm}${yy}"
            }
        }

        numericDateRegex.find(text)?.value?.let { raw ->
            val parts = raw.replace('/', '-').replace('.', '-').split('-')
            if (parts.size == 3) {
                val (day, month, year) = if (parts[0].length == 4) {
                    Triple(parts[2].toIntOrNull(), parts[1].toIntOrNull(), parts[0])
                } else {
                    Triple(parts[0].toIntOrNull(), parts[1].toIntOrNull(), parts[2])
                }
                if (day != null && month != null && month in 1..12 && day in 1..31) {
                    val monName = months[month - 1]
                    val yy = year.takeLast(2).padStart(2, '0')
                    return "${day.toString().padStart(2, '0')}${monName}${yy}"
                }
            }
        }

        return SimpleDateFormat("ddMMMyy", Locale.US).format(Date(fallbackMs))
    }

    private fun detectAirline(text: String, flightCode: String?): String? {
        val airlines = listOf(
            "indigo" to "IndiGo",
            "air india express" to "AirIndiaExpress",
            "air india" to "AirIndia",
            "vistara" to "Vistara",
            "spicejet" to "SpiceJet",
            "akasa" to "AkasaAir",
            "airasia" to "AirAsia",
            "emirates" to "Emirates",
            "qatar airways" to "QatarAirways",
            "lufthansa" to "Lufthansa",
            "british airways" to "BritishAirways",
            "singapore airlines" to "SingaporeAirlines",
            "etihad" to "Etihad"
        )
        airlines.firstOrNull { hasWord(text, it.first) }?.let { return it.second }
        return when (flightCode) {
            "6E" -> "IndiGo"
            "AI" -> "AirIndia"
            "IX" -> "AirIndiaExpress"
            "UK" -> "Vistara"
            "SG" -> "SpiceJet"
            "QP" -> "AkasaAir"
            "I5" -> "AirAsia"
            "EK" -> "Emirates"
            "QR" -> "QatarAirways"
            "LH" -> "Lufthansa"
            "BA" -> "BritishAirways"
            "SQ" -> "SingaporeAirlines"
            "EY" -> "Etihad"
            else -> null
        }
    }

    private fun hasWord(text: String, vararg terms: String): Boolean {
        return terms.any { term ->
            val escaped = Regex.escape(term)
            Regex("""(?<![A-Za-z0-9\u0900-\u097F])$escaped(?![A-Za-z0-9\u0900-\u097F])""", RegexOption.IGNORE_CASE)
                .containsMatchIn(text)
        }
    }
}
