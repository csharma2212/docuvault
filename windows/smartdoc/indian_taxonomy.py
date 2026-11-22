"""Indian Document Taxonomy, Keyword Classification, Date Extraction, and Smart Naming.
Supports 519 standard Indian document categories across identity, educational, legal,
tax, financial, employment, property, medical, utility, and commercial sectors.
"""
import re
from datetime import datetime
from pathlib import Path

# Complete Indian Taxonomy (519 Granular Categories)
INDIAN_CATEGORIES = ['Aadhaar Card', 'Permanent Account Number Card', 'Voter Identity Card', 'Passport', 'Driving License', 'Ration Card', 'Birth Certificate', 'Death Certificate', 'Marriage Certificate', 'Domicile Certificate', 'Income Certificate', 'Caste Certificate', 'Other Backward Class Certificate', 'Economically Weaker Section Certificate', 'Legal Heir Certificate', 'Encumbrance Certificate', 'Transfer Certificate', 'Migration Certificate', 'Character Certificate', 'Bonafide Certificate', 'Overseas Citizen of India Card', 'Person of Indian Origin Card', 'Visa Document', 'Residence Certificate', 'Class 10 Marksheet', 'Class 12 Marksheet', 'Undergraduate Degree Certificate', 'Postgraduate Degree Certificate', 'Provisional Degree Certificate', 'School Leaving Certificate', 'Semester Marksheet', 'Grade Card', 'Hall Ticket', 'Convocation Letter', 'Academic Transcript', 'Course Completion Certificate', 'Extracurricular Activity Certificate', 'Sports Merit Certificate', 'National Cadet Corps Certificate', 'National Service Scheme Certificate', 'Scout and Guide Certificate', 'Entrance Exam Admit Card', 'Entrance Exam Scorecard', 'Counseling Allotment Letter', 'Seat Confirmation Letter', 'Tuition Fee Receipt', 'Thesis Submission Certificate', 'PhD Degree Certificate', 'Engineering Degree Certificate', 'Diploma Certificate', 'Industrial Training Institute Certificate', 'National Skill Development Corporation Certificate', 'Apprenticeship Certificate', 'Internship Completion Certificate', 'Fellowship Award Letter', 'Scholarship Sanction Letter', 'Research Grant Award Letter', 'Language Proficiency Certificate', 'IELTS Scorecard', 'TOEFL Scorecard', 'GRE Scorecard', 'GMAT Scorecard', 'Study Abroad Offer Letter', 'Confirmation of Acceptance for Studies Letter', 'I-20 Form', 'DS-160 Form', 'Schengen Visa Form', 'Disability Certificate', 'Ayushman Bharat Health Account Card', 'Ayushman Card', 'Central Government Health Scheme Card', 'Ex-Servicemen Contributory Health Scheme Card', 'Employees State Insurance Corporation Card', 'Medical Fitness Certificate', 'Hospital Discharge Summary', 'Diagnostic Laboratory Report', 'Medical Prescription', 'Organ Donor Certificate', 'Blood Group Certificate', 'Vaccination Certificate', 'COVID-19 Vaccination Certificate', 'MRI Report', 'X-Ray Report', 'CT Scan Report', 'Ultrasound Report', 'Blood Test Report', 'Pathology Report', 'Biopsy Report', 'Disability Medical Certificate', 'Severe Disability Certificate', 'Specified Disease Treatment Receipt', 'Audiometry Report', 'Vision Certificate', 'Color Blindness Certificate', 'Physical Fitness Certificate', 'Income Tax Return Verification Form', 'Form 16', 'Form 16A', 'Form 26AS', 'Annual Information Statement', 'Taxpayer Information Summary', 'Form 15G', 'Form 15H', 'Lower Deduction Certificate', 'Advance Tax Challan', 'Self-Assessment Tax Challan', 'Regular Assessment Tax Challan', 'Wealth Tax Return', 'Form 12BB', 'Form 49A', 'Form 49B', 'Form 10E', 'Income Tax Assessment Order', 'Tax Deduction at Source Certificate', 'Tax Collection at Source Certificate', 'Bank Passbook', 'Cheque Book', 'Fixed Deposit Receipt', 'Recurring Deposit Receipt', 'Demat Account Statement', 'Mutual Fund Account Statement', 'Consolidated Account Statement', 'Systematic Investment Plan Statement', 'Capital Gains Statement', 'Sovereign Gold Bond Certificate', 'Employees Provident Fund Statement', 'Public Provident Fund Passbook', 'National Pension System Permanent Retirement Account Number Card', 'Savings Account Statement', 'Current Account Statement', 'Non-Resident External Account Statement', 'Non-Resident Ordinary Account Statement', 'Loan Account Statement', 'Credit Card Statement', 'Credit Card Bill', 'Universal Account Number Card', 'Pension Payment Order', 'PF Transfer Claim Form', 'PF Withdrawal Form', 'Form 19', 'Form 10C', 'Form 31', 'Form 10D', 'Pension Claim Form', 'Monthly Pension Form', 'EPS Nomination Form', 'Gratuity Nomination Form', 'Shram Card', 'Mahatma Gandhi National Rural Employment Guarantee Act Job Card', 'Employee Offer Letter', 'Employee Appointment Letter', 'Employee Relieving Letter', 'Employee Experience Certificate', 'Employee Salary Slip', 'Employee Appraisal Letter', 'Bonus Letter', 'Increment Letter', 'Arrears Statement', 'Non-Disclosure Agreement', 'Employment Contract', 'Maternity Benefit Claim Form', 'Dependent Identity Card', 'Leave Travel Concession Bill', 'Medical Reimbursement Claim Form', 'Travelling Allowance Bill', 'Dearness Allowance Document', 'House Rent Allowance Receipt', 'Leave Encashment Statement', 'Voluntary Retirement Scheme Offer Document', 'Notice Pay Recovery Receipt', 'Full and Final Settlement Statement', 'Universal Land Parcel Identification Number', 'Khatauni', 'Khasra', 'Record of Rights', 'Sale Deed', 'Lease Deed', 'Rent Agreement', 'Sub-letting Agreement', 'Commercial Lease Deed', 'Mutation Certificate', 'Property Tax Receipt', 'Patta Document', 'Search Report', 'Property Assessment Order', 'Building Plan Approval Certificate', 'Occupancy Certificate', 'Completion Certificate', 'Commencement Certificate', 'Real Estate Regulatory Authority Registration Certificate', 'Allotment Letter', 'Builder-Buyer Agreement', 'Possession Letter', 'Society No Dues Certificate', 'Cooperative Housing Society Share Certificate', 'Non-Agricultural Order', 'Land Conversion Certificate', 'Rent Receipt', 'Life Insurance Policy Document', 'Health Insurance Policy Document', 'Motor Vehicle Insurance Policy', 'Two Wheeler Insurance', 'Commercial Vehicle Insurance', 'Marine Insurance Policy', 'Transit Insurance Policy', 'Burglary Insurance Policy', 'Fire Insurance Policy', 'Fidelity Guarantee Insurance Policy', 'Directors and Officers Liability Insurance', 'Professional Indemnity Insurance', 'Public Liability Insurance', 'Workmen Compensation Insurance Policy', 'Group Term Life Insurance Policy', 'Group Health Insurance Policy', 'Travel Insurance Policy', 'Medical Insurance Premium Receipt', 'Electricity Bill', 'Water Bill', 'Piped Gas Bill', 'Liquefied Petroleum Gas Passbook', 'Landline Telephone Bill', 'Broadband Internet Bill', 'Postpaid Mobile Bill', 'Municipal Corporation Tax Receipt', 'Vehicle Registration Certificate', 'Pollution Under Control Certificate', 'Vehicle Fitness Certificate', 'Commercial Vehicle Permit', 'Learner Driving License', 'International Driving Permit', 'FASTag Registration Document', 'Toll Tax Receipt', 'Traffic Challan Document', 'Notice of Transfer of Ownership of Motor Vehicle', 'Report of Transfer of Ownership of Motor Vehicle', 'Application for Transfer of Ownership in case of Death', 'Application for Making Entry of an Agreement of Hire Purchase', 'Notice of Termination of an Agreement of Hire Purchase', 'Vehicle Sale Receipt', 'Surveyor Motor Claim Report', 'Total Loss Settlement Letter', 'Salvage Value Document', 'Udyam Registration Certificate', 'Goods and Services Tax Registration Certificate', 'Certificate of Incorporation', 'Memorandum of Association', 'Articles of Association', 'Partnership Deed', 'Limited Liability Partnership Agreement', 'Trade License', 'Food Safety and Standards Authority of India License', 'Import Export Code Certificate', 'Fire No Objection Certificate', 'State Pollution Control Board NOC', 'Shops and Establishments Act Registration Certificate', 'Customs Duty Receipt', 'Bill of Lading', 'Air Waybill', 'Letter of Credit', 'Bank Guarantee Document', 'Promissory Note', 'Bill of Exchange', 'Auditor Report', 'Balance Sheet Document', 'Profit and Loss Statement', 'Cash Flow Statement', 'Statement of Changes in Equity', 'Directors Report', 'Annual Return', 'Financial Statement', 'Director Identification Number Allotment Letter', 'Cryptographic Signature Token Document', 'Chartered Accountant Certificate', 'Company Secretary Certificate', 'Cost Accountant Certificate', 'Net Worth Certificate', 'Solvency Certificate', 'Valuation Report', 'Actuarial Valuation Report', 'Startup India Recognition Certificate', 'DPIIT Registration Document', 'MSME Samadhaan Filing Document', 'Kisan Credit Card Passbook', 'Soil Health Card', 'Crop Insurance Policy', 'Agricultural Land Passbook', 'Education Loan Sanction Letter', 'Education Loan Disbursement Letter', 'Home Loan Sanction Letter', 'Home Loan Agreement', 'Personal Loan Agreement', 'Vehicle Loan Agreement', 'Business Loan Agreement', 'Overdraft Facility Agreement', 'Cash Credit Limit Sanction Letter', 'Loan Pre-closure Statement', 'Loan Closure No Objection Certificate', 'Amortization Schedule', 'CIBIL Credit Report', 'Experian Credit Report', 'Equifax Credit Report', 'CRIF High Mark Credit Report', 'Home Loan Interest Certificate', 'Education Loan Interest Certificate', 'Affidavit', 'Power of Attorney', 'Will Document', 'Gift Deed', 'Relinquishment Deed', 'Trust Deed', 'Indemnity Bond', 'Surety Bond', 'Bail Bond', 'Court Summons', 'Court Judgment Document', 'Decree Certificate', 'Caveat Petition', 'Habeas Corpus Petition', 'Notarized Document', 'Stamp Paper', 'Judicial Stamp Paper', 'Franked Document', 'Non-compete Agreement', 'Divorce Decree Document', 'Separation Agreement', 'Maintenance Order', 'Adoption Deed', 'Guardianship Certificate', 'Custody Order', 'Name Change Gazette Notification', 'Gender Change Gazette Notification', 'Religion Change Document', 'Signature Verification Certificate', 'Photograph Verification Certificate', 'Legal Notice', 'Reply to Legal Notice', 'Cease and Desist Notice', 'Arbitral Award Document', 'Mediation Settlement Agreement', 'Lok Adalat Award', 'FIR Cancellation Report', 'Charge Sheet Document', 'Autopsy Report', 'Police Clearance Certificate', 'First Information Report', 'Motor Accident Claims Tribunal Petition', 'Consumer Court Complaint Document', 'Joint Venture Agreement', 'Memorandum of Understanding', 'Service Level Agreement', 'Vendor EmpEmpanelment Letter', 'Tender Document', 'Earnest Money Deposit Receipt', 'Performance Bank Guarantee', 'Letter of Intent', 'Work Order', 'Measurement Book Document', 'Running Account Bill', 'Completion Report', 'Defect Liability Certificate', 'Handing Over Certificate', 'Wayleave Agreement', 'Right of Way Document', 'Easement Right Document', 'Hypothecation Agreement', 'Pledge Agreement', 'Mortgage Deed', 'Deed of Assignment', 'Conveyance Deed', 'Exchange Deed', 'Partition Deed', 'Family Settlement Agreement', 'Surrender Deed', 'Rectification Deed', 'Cancellation Deed', 'Revocation of Power of Attorney', 'Sub-Lease Agreement', 'Leave and License Agreement', 'Rent Control Act Registration', 'Paying Guest Agreement', 'Hostel Accommodation Allotment Letter', 'Arms License', 'Liquor Permit', 'Broadcast License', 'Amateur Radio License', 'Drone Registration Certificate', 'Pilot License', 'Seafarer Identification Document', 'Merchant Navy Continuous Discharge Certificate', 'Emigration Check Required Document', 'Emigration Clearance Document', 'Pravasi Bharatiya Bima Yojana Policy', 'Yellow Fever Vaccination Certificate', 'Polio Vaccination Certificate', 'International Certificate of Vaccination', 'Export Promotion Capital Goods Authorization', 'Advance Authorization Certificate', 'Duty Free Import Authorization', 'Certificate of Origin', 'Phytosanitary Certificate', 'Health Certificate for Export', 'Directorate General of Foreign Trade Certificate', 'Registration Cum Membership Certificate', 'ISO Certification Document', 'BIS Hallmark Certificate', 'Agmark Certificate', 'ISI Mark Certificate', 'Trademark Registration Certificate', 'Patent Certificate', 'Copyright Registration Certificate', 'Geographical Indication Certificate', 'Design Registration Certificate', 'Khadi Mark Certificate', 'Handloom Mark Certificate', 'Silk Mark Certificate', 'Trademark Search Report', 'Copyright Assignment Deed', 'Patent Licensing Agreement', 'Franchise Agreement', 'Professional Tax Enrolment Certificate', 'Professional Tax Registration Certificate', 'Municipal Trade License', 'Contract Labour License', 'Provident Fund Registration Certificate', 'ESIC Registration Certificate', 'Factory License', 'Boiler Registration Certificate', 'Lift Inspector License', 'Weighing and Measuring Instruments Stamping Certificate', 'Entertainment Tax Registration', 'Luxury Tax Registration', 'Cinema License', 'Hotel License', 'Restaurant License', 'Liquor Serving License', 'Private Security Agency Regulation Act License', 'Telecom Regulatory Authority of India Registration', 'Other Service Provider License', 'Internet Service Provider License', 'Virtual Network Operator License', 'Authorized Dealer License', 'Money Changer License', 'Non-Banking Financial Company Registration Certificate', 'Microfinance Institution Registration', 'Chit Fund Registration Certificate', 'Nidhi Company Registration', 'Section 8 Company License', 'NGO Darpan Registration Document', 'Foreign Contribution Regulation Act Registration', 'Society Registration Certificate', 'Trust Registration Certificate', 'Section 12A Registration Certificate', 'Section 80G Registration Certificate', 'Corporate Social Responsibility Project Registration', 'Securities and Exchange Board of India Registration Certificate', 'Stock Broker License', 'Depository Participant License', 'Portfolio Manager Registration', 'Investment Adviser Registration', 'Mutual Fund Distributor Certificate', 'Insurance Regulatory and Development Authority of India License', 'Insurance Agent License', 'Surveyor and Loss Assessor License', 'Third Party Administrator License', 'Custom House Agent License', 'Freight Forwarder Registration', 'Multimodal Transport Operator Registration', 'Port Trust Registration Certificate', 'Dock Entry Permit', 'Airport Entry Permit', 'Bureau of Civil Aviation Security Clearance', 'Transit Way Bill', 'Lorry Receipt', 'Goods Receipt Note', 'Delivery Challan', 'Purchase Order', 'Proforma Invoice', 'Commercial Invoice', 'Debit Note', 'Credit Note', 'Receipt Voucher', 'Payment Voucher', 'Journal Voucher', 'Petty Cash Voucher', 'Boarding Pass', 'Flight Ticket', 'Train Ticket', 'Bus Ticket', 'Hotel Booking Confirmation', 'Forex Purchase Receipt', 'Customs Declaration Form', 'Police Verification Report', 'Background Verification Report', 'Credit Reference Letter', 'Income Proof Document', 'Address Proof Document', 'Identity Proof Document', 'Age Proof Document', 'Relationship Proof Document', 'Survival Certificate', 'Life Certificate', 'Unmarried Certificate', 'Bachelorhood Certificate', 'Trade Test Certificate', 'Proficiency Certificate', 'TPA ID Card', 'Cashless Pre-Authorization Form', 'Cashless Approval Letter', 'Cashless Denial Letter', 'Claim Settlement Letter', 'Claim Denial Letter', 'TPA Query Letter', 'Explanation of Benefits', 'Detailed Hospital Bill', 'Final Hospital Bill', 'Breakup of Hospital Bill', 'Implant Invoice', 'Surgeon Certificate', 'Treating Doctor Certificate']

# Classification rules
TAXONOMY_RULES = {'Aadhaar Card': {'keywords': ['uidai', 'unique identification authority of india', 'aadhaar', 'aadhar', 'mera aadhaar meri pehchan', 'enrolment no', 'enrolment number', 'vid', 'virtual id', 'government of india'], 'regex': ['\\b\\d{4}\\s\\d{4}\\s\\d{4}\\b', '\\baadha?ar\\b', '\\buidai\\b'], 'weight': 5}, 'Permanent Account Number Card': {'keywords': ['permanent account number', 'income tax department', 'pan card', "father's name", 'govt. of india', 'pan no', 'pan number'], 'regex': ['\\b[A-Z]{5}[0-9]{4}[A-Z]\\b', '\\bpermanent\\s+account\\s+number\\b', '\\bpan\\s+card\\b'], 'weight': 5}, 'Voter Identity Card': {'keywords': ['election commission of india', 'electoral photo identity card', 'voter id', 'voter card', "elector's name", 'epic no', 'epic number', 'vidhan sabha', 'parliamentary constituency', 'elector'], 'regex': ['\\b[A-Z]{3}[0-9]{7}\\b', '\\belector(?:al)?\\b', '\\bvoter\\s*(?:id|card)\\b'], 'weight': 5}, 'Passport': {'keywords': ['republic of india', 'passport', 'ministry of external affairs', 'passport no', 'place of birth', 'place of issue', 'given name', 'surname', 'nationality indian'], 'regex': ['\\b[A-PR-WYa-pr-wy][1-9]\\d\\s?\\d{4}[1-9]\\b', '\\bpassport\\b'], 'weight': 5}, 'Driving License': {'keywords': ['driving licence', 'driving license', 'driver licence', 'driver license', "driver's licence", "driver's license", 'parivahan', 'sarathi', 'morth', 'ministry of road transport', 'transport department', 'motor vehicles department', 'indian union driving licence', 'licensing authority', 'form 7', 'dl no', 'dl.no', 'dl number', 'authorisation to drive', 'authorized to drive', 'validity (nt)', 'validity (tr)', 'nt validity', 'tr validity', 'lmv', 'mcwg', 'mcwog', 'hgv', 'badge no', "learner's licence", 'driving permit', 'rto', 'dto', 'motor vehicle'], 'regex': ['\\b[A-Z]{2}[-\\s/]?[0-9]{2}[-\\s/]?[0-9]{4}[-\\s/]?[0-9]{7}\\b', '\\bDL[-\\s]?[0-9]{2,}\\b', '\\bdriving\\s*licen[sc]e\\b', '\\bdl\\s*(?:no|number)?[:\\s-]*([A-Z0-9/\\-]{7,20})\\b', '\\bsarathi\\b', '\\bparivahan\\b'], 'weight': 5}, 'Ration Card': {'keywords': ['ration card'], 'regex': ['\\bration\\ card\\b'], 'weight': 3}, 'Birth Certificate': {'keywords': ['birth certificate'], 'regex': ['\\bbirth\\ certificate\\b'], 'weight': 3}, 'Death Certificate': {'keywords': ['death certificate'], 'regex': ['\\bdeath\\ certificate\\b'], 'weight': 3}, 'Marriage Certificate': {'keywords': ['marriage certificate'], 'regex': ['\\bmarriage\\ certificate\\b'], 'weight': 3}, 'Domicile Certificate': {'keywords': ['domicile certificate'], 'regex': ['\\bdomicile\\ certificate\\b'], 'weight': 3}, 'Income Certificate': {'keywords': ['income certificate'], 'regex': ['\\bincome\\ certificate\\b'], 'weight': 3}, 'Caste Certificate': {'keywords': ['caste certificate'], 'regex': ['\\bcaste\\ certificate\\b'], 'weight': 3}, 'Other Backward Class Certificate': {'keywords': ['other backward class certificate'], 'regex': ['\\bother\\ backward\\ class\\ certificate\\b'], 'weight': 3}, 'Economically Weaker Section Certificate': {'keywords': ['economically weaker section certificate'], 'regex': ['\\beconomically\\ weaker\\ section\\ certificate\\b'], 'weight': 3}, 'Legal Heir Certificate': {'keywords': ['legal heir certificate'], 'regex': ['\\blegal\\ heir\\ certificate\\b'], 'weight': 3}, 'Encumbrance Certificate': {'keywords': ['encumbrance certificate'], 'regex': ['\\bencumbrance\\ certificate\\b'], 'weight': 3}, 'Transfer Certificate': {'keywords': ['transfer certificate'], 'regex': ['\\btransfer\\ certificate\\b'], 'weight': 3}, 'Migration Certificate': {'keywords': ['migration certificate'], 'regex': ['\\bmigration\\ certificate\\b'], 'weight': 3}, 'Character Certificate': {'keywords': ['character certificate'], 'regex': ['\\bcharacter\\ certificate\\b'], 'weight': 3}, 'Bonafide Certificate': {'keywords': ['bonafide certificate'], 'regex': ['\\bbonafide\\ certificate\\b'], 'weight': 3}, 'Overseas Citizen of India Card': {'keywords': ['overseas citizen of india card'], 'regex': ['\\boverseas\\ citizen\\ of\\ india\\ card\\b'], 'weight': 3}, 'Person of Indian Origin Card': {'keywords': ['person of indian origin card'], 'regex': ['\\bperson\\ of\\ indian\\ origin\\ card\\b'], 'weight': 3}, 'Visa Document': {'keywords': ['visa document'], 'regex': ['\\bvisa\\ document\\b'], 'weight': 3}, 'Residence Certificate': {'keywords': ['residence certificate'], 'regex': ['\\bresidence\\ certificate\\b'], 'weight': 3}, 'Class 10 Marksheet': {'keywords': ['class 10 marksheet'], 'regex': ['\\bclass\\ 10\\ marksheet\\b'], 'weight': 3}, 'Class 12 Marksheet': {'keywords': ['class 12 marksheet'], 'regex': ['\\bclass\\ 12\\ marksheet\\b'], 'weight': 3}, 'Undergraduate Degree Certificate': {'keywords': ['undergraduate degree certificate'], 'regex': ['\\bundergraduate\\ degree\\ certificate\\b'], 'weight': 3}, 'Postgraduate Degree Certificate': {'keywords': ['postgraduate degree certificate'], 'regex': ['\\bpostgraduate\\ degree\\ certificate\\b'], 'weight': 3}, 'Provisional Degree Certificate': {'keywords': ['provisional degree certificate'], 'regex': ['\\bprovisional\\ degree\\ certificate\\b'], 'weight': 3}, 'School Leaving Certificate': {'keywords': ['school leaving certificate'], 'regex': ['\\bschool\\ leaving\\ certificate\\b'], 'weight': 3}, 'Semester Marksheet': {'keywords': ['semester marksheet'], 'regex': ['\\bsemester\\ marksheet\\b'], 'weight': 3}, 'Grade Card': {'keywords': ['grade card'], 'regex': ['\\bgrade\\ card\\b'], 'weight': 3}, 'Hall Ticket': {'keywords': ['hall ticket'], 'regex': ['\\bhall\\ ticket\\b'], 'weight': 3}, 'Convocation Letter': {'keywords': ['convocation letter'], 'regex': ['\\bconvocation\\ letter\\b'], 'weight': 3}, 'Academic Transcript': {'keywords': ['academic transcript'], 'regex': ['\\bacademic\\ transcript\\b'], 'weight': 3}, 'Course Completion Certificate': {'keywords': ['course completion certificate'], 'regex': ['\\bcourse\\ completion\\ certificate\\b'], 'weight': 3}, 'Extracurricular Activity Certificate': {'keywords': ['extracurricular activity certificate'], 'regex': ['\\bextracurricular\\ activity\\ certificate\\b'], 'weight': 3}, 'Sports Merit Certificate': {'keywords': ['sports merit certificate'], 'regex': ['\\bsports\\ merit\\ certificate\\b'], 'weight': 3}, 'National Cadet Corps Certificate': {'keywords': ['national cadet corps certificate'], 'regex': ['\\bnational\\ cadet\\ corps\\ certificate\\b'], 'weight': 3}, 'National Service Scheme Certificate': {'keywords': ['national service scheme certificate'], 'regex': ['\\bnational\\ service\\ scheme\\ certificate\\b'], 'weight': 3}, 'Scout and Guide Certificate': {'keywords': ['scout and guide certificate'], 'regex': ['\\bscout\\ and\\ guide\\ certificate\\b'], 'weight': 3}, 'Entrance Exam Admit Card': {'keywords': ['entrance exam admit card'], 'regex': ['\\bentrance\\ exam\\ admit\\ card\\b'], 'weight': 3}, 'Entrance Exam Scorecard': {'keywords': ['entrance exam scorecard'], 'regex': ['\\bentrance\\ exam\\ scorecard\\b'], 'weight': 3}, 'Counseling Allotment Letter': {'keywords': ['counseling allotment letter'], 'regex': ['\\bcounseling\\ allotment\\ letter\\b'], 'weight': 3}, 'Seat Confirmation Letter': {'keywords': ['seat confirmation letter'], 'regex': ['\\bseat\\ confirmation\\ letter\\b'], 'weight': 3}, 'Tuition Fee Receipt': {'keywords': ['tuition fee receipt'], 'regex': ['\\btuition\\ fee\\ receipt\\b'], 'weight': 3}, 'Thesis Submission Certificate': {'keywords': ['thesis submission certificate'], 'regex': ['\\bthesis\\ submission\\ certificate\\b'], 'weight': 3}, 'PhD Degree Certificate': {'keywords': ['phd degree certificate'], 'regex': ['\\bphd\\ degree\\ certificate\\b'], 'weight': 3}, 'Engineering Degree Certificate': {'keywords': ['engineering degree certificate'], 'regex': ['\\bengineering\\ degree\\ certificate\\b'], 'weight': 3}, 'Diploma Certificate': {'keywords': ['diploma certificate'], 'regex': ['\\bdiploma\\ certificate\\b'], 'weight': 3}, 'Industrial Training Institute Certificate': {'keywords': ['industrial training institute certificate'], 'regex': ['\\bindustrial\\ training\\ institute\\ certificate\\b'], 'weight': 3}, 'National Skill Development Corporation Certificate': {'keywords': ['national skill development corporation certificate'], 'regex': ['\\bnational\\ skill\\ development\\ corporation\\ certificate\\b'], 'weight': 3}, 'Apprenticeship Certificate': {'keywords': ['apprenticeship certificate'], 'regex': ['\\bapprenticeship\\ certificate\\b'], 'weight': 3}, 'Internship Completion Certificate': {'keywords': ['internship completion certificate'], 'regex': ['\\binternship\\ completion\\ certificate\\b'], 'weight': 3}, 'Fellowship Award Letter': {'keywords': ['fellowship award letter'], 'regex': ['\\bfellowship\\ award\\ letter\\b'], 'weight': 3}, 'Scholarship Sanction Letter': {'keywords': ['scholarship sanction letter'], 'regex': ['\\bscholarship\\ sanction\\ letter\\b'], 'weight': 3}, 'Research Grant Award Letter': {'keywords': ['research grant award letter'], 'regex': ['\\bresearch\\ grant\\ award\\ letter\\b'], 'weight': 3}, 'Language Proficiency Certificate': {'keywords': ['language proficiency certificate'], 'regex': ['\\blanguage\\ proficiency\\ certificate\\b'], 'weight': 3}, 'IELTS Scorecard': {'keywords': ['ielts scorecard'], 'regex': ['\\bielts\\ scorecard\\b'], 'weight': 3}, 'TOEFL Scorecard': {'keywords': ['toefl scorecard'], 'regex': ['\\btoefl\\ scorecard\\b'], 'weight': 3}, 'GRE Scorecard': {'keywords': ['gre scorecard'], 'regex': ['\\bgre\\ scorecard\\b'], 'weight': 3}, 'GMAT Scorecard': {'keywords': ['gmat scorecard'], 'regex': ['\\bgmat\\ scorecard\\b'], 'weight': 3}, 'Study Abroad Offer Letter': {'keywords': ['study abroad offer letter'], 'regex': ['\\bstudy\\ abroad\\ offer\\ letter\\b'], 'weight': 3}, 'Confirmation of Acceptance for Studies Letter': {'keywords': ['confirmation of acceptance for studies letter'], 'regex': ['\\bconfirmation\\ of\\ acceptance\\ for\\ studies\\ letter\\b'], 'weight': 3}, 'I-20 Form': {'keywords': ['i-20 form', 'i 20 form'], 'regex': ['\\bi\\-20\\ form\\b'], 'weight': 3}, 'DS-160 Form': {'keywords': ['ds-160 form', 'ds 160 form'], 'regex': ['\\bds\\-160\\ form\\b'], 'weight': 3}, 'Schengen Visa Form': {'keywords': ['schengen visa form'], 'regex': ['\\bschengen\\ visa\\ form\\b'], 'weight': 3}, 'Disability Certificate': {'keywords': ['disability certificate'], 'regex': ['\\bdisability\\ certificate\\b'], 'weight': 3}, 'Ayushman Bharat Health Account Card': {'keywords': ['ayushman bharat health account card'], 'regex': ['\\bayushman\\ bharat\\ health\\ account\\ card\\b'], 'weight': 3}, 'Ayushman Card': {'keywords': ['ayushman card'], 'regex': ['\\bayushman\\ card\\b'], 'weight': 3}, 'Central Government Health Scheme Card': {'keywords': ['central government health scheme card'], 'regex': ['\\bcentral\\ government\\ health\\ scheme\\ card\\b'], 'weight': 3}, 'Ex-Servicemen Contributory Health Scheme Card': {'keywords': ['ex-servicemen contributory health scheme card', 'ex servicemen contributory health scheme card'], 'regex': ['\\bex\\-servicemen\\ contributory\\ health\\ scheme\\ card\\b'], 'weight': 3}, 'Employees State Insurance Corporation Card': {'keywords': ['employees state insurance corporation card'], 'regex': ['\\bemployees\\ state\\ insurance\\ corporation\\ card\\b'], 'weight': 3}, 'Medical Fitness Certificate': {'keywords': ['medical fitness certificate'], 'regex': ['\\bmedical\\ fitness\\ certificate\\b'], 'weight': 3}, 'Hospital Discharge Summary': {'keywords': ['hospital discharge summary'], 'regex': ['\\bhospital\\ discharge\\ summary\\b'], 'weight': 3}, 'Diagnostic Laboratory Report': {'keywords': ['diagnostic', 'pathology', 'laboratory report', 'lab report', 'test report', 'reference range', 'biological reference', 'observed value', 'specimen', 'investigation report', 'clinical laboratory'], 'regex': ['\\breference\\s+range\\b', '\\bbiological\\s+ref\\b', '\\bobserved\\s+value\\b', '\\blab(?:oratory)?\\s+report\\b'], 'weight': 5}, 'Medical Prescription': {'keywords': ['prescription', 'dr.', 'dr ', 'doctor', 'physician', 'surgeon', 'consultant', 'clinic', 'hospital', 'patient name', 'rx', 'rx:', 'tablet', 'tab.', 'capsule', 'cap.', 'syrup', 'syp.', 'dosage', 'diagnosis', 'chief complaint', 'advice', 'consultation', 'opd slip', 'opd ticket', 'clinical notes', '1-0-1', '0-1-0', '1-0-0', '0-0-1', 'od', 'bd', 'tds', 'qid', 'bed rest', 'follow up', 'mg'], 'regex': ['\\b(?:tab|cap|syp)\\.?\\s+[A-Za-z0-9]+\\b', '\\b(?:rx|r[xX])[:\\s]\\b', '\\bdr\\.?\\s+[A-Za-z]+\\b', '\\bpatient\\s+(?:name|age)\\b', '\\bprescri(?:be|ption)\\b'], 'weight': 5}, 'Organ Donor Certificate': {'keywords': ['organ donor certificate'], 'regex': ['\\borgan\\ donor\\ certificate\\b'], 'weight': 3}, 'Blood Group Certificate': {'keywords': ['blood group certificate'], 'regex': ['\\bblood\\ group\\ certificate\\b'], 'weight': 3}, 'Vaccination Certificate': {'keywords': ['vaccination certificate'], 'regex': ['\\bvaccination\\ certificate\\b'], 'weight': 3}, 'COVID-19 Vaccination Certificate': {'keywords': ['covid-19 vaccination certificate', 'covid 19 vaccination certificate'], 'regex': ['\\bcovid\\-19\\ vaccination\\ certificate\\b'], 'weight': 3}, 'MRI Report': {'keywords': ['mri report'], 'regex': ['\\bmri\\ report\\b'], 'weight': 3}, 'X-Ray Report': {'keywords': ['x-ray report', 'x ray report'], 'regex': ['\\bx\\-ray\\ report\\b'], 'weight': 3}, 'CT Scan Report': {'keywords': ['ct scan report'], 'regex': ['\\bct\\ scan\\ report\\b'], 'weight': 3}, 'Ultrasound Report': {'keywords': ['ultrasound report'], 'regex': ['\\bultrasound\\ report\\b'], 'weight': 3}, 'Blood Test Report': {'keywords': ['blood test', 'complete blood count', 'cbc', 'lipid profile', 'hba1c', 'thyroid profile', 'liver function test', 'lft', 'kidney function test', 'kft', 'hemoglobin', 'wbc count', 'platelet count', 'fasting blood sugar'], 'regex': ['\\bblood\\s+test\\b', '\\blipid\\s+profile\\b', '\\bhba1c\\b', '\\bcomplete\\s+blood\\s+count\\b'], 'weight': 5}, 'Pathology Report': {'keywords': ['pathology report', 'histopathology', 'cytopathology', 'biopsy', 'microscopic examination', 'gross examination', 'pathologist'], 'regex': ['\\bpathology\\s+report\\b', '\\bhistopatholog(?:y|ical)\\b'], 'weight': 5}, 'Biopsy Report': {'keywords': ['biopsy report'], 'regex': ['\\bbiopsy\\ report\\b'], 'weight': 3}, 'Disability Medical Certificate': {'keywords': ['disability medical certificate'], 'regex': ['\\bdisability\\ medical\\ certificate\\b'], 'weight': 3}, 'Severe Disability Certificate': {'keywords': ['severe disability certificate'], 'regex': ['\\bsevere\\ disability\\ certificate\\b'], 'weight': 3}, 'Specified Disease Treatment Receipt': {'keywords': ['specified disease treatment receipt'], 'regex': ['\\bspecified\\ disease\\ treatment\\ receipt\\b'], 'weight': 3}, 'Audiometry Report': {'keywords': ['audiometry report'], 'regex': ['\\baudiometry\\ report\\b'], 'weight': 3}, 'Vision Certificate': {'keywords': ['vision certificate'], 'regex': ['\\bvision\\ certificate\\b'], 'weight': 3}, 'Color Blindness Certificate': {'keywords': ['color blindness certificate'], 'regex': ['\\bcolor\\ blindness\\ certificate\\b'], 'weight': 3}, 'Physical Fitness Certificate': {'keywords': ['physical fitness certificate'], 'regex': ['\\bphysical\\ fitness\\ certificate\\b'], 'weight': 3}, 'Income Tax Return Verification Form': {'keywords': ['indian income tax return', 'itr-v', 'income tax return acknowledgement', 'assessment year', 'computation of total income', 'e-filing', 'incometax.gov.in', 'itr 1', 'itr 2', 'itr 3', 'itr 4', 'itr verification'], 'regex': ['\\bitr[-\\s]?[1-7v]\\b', '\\backnowledgement\\s+number\\b'], 'weight': 5}, 'Form 16': {'keywords': ['form no. 16', 'form 16', 'certificate under section 203', 'tax deducted at source', 'part a', 'part b', 'assessment year', 'tan of employer', 'pan of employee'], 'regex': ['\\bform\\s*(?:no\\.?\\s*)?16\\b', '\\bsection\\s*203\\b'], 'weight': 5}, 'Form 16A': {'keywords': ['form no. 16a', 'form 16a', 'certificate under section 203', 'tds certificate', 'quarter', 'tan of deductor'], 'regex': ['\\bform\\s*(?:no\\.?\\s*)?16a\\b'], 'weight': 5}, 'Form 26AS': {'keywords': ['form 26as', 'annual tax statement', 'part a - details of tax deducted', 'financial year', 'assessment year', 'traces', 'tax credit statement'], 'regex': ['\\bform\\s*26as\\b', '\\btax\\s+credit\\s+statement\\b'], 'weight': 5}, 'Annual Information Statement': {'keywords': ['annual information statement'], 'regex': ['\\bannual\\ information\\ statement\\b'], 'weight': 3}, 'Taxpayer Information Summary': {'keywords': ['taxpayer information summary'], 'regex': ['\\btaxpayer\\ information\\ summary\\b'], 'weight': 3}, 'Form 15G': {'keywords': ['form 15g'], 'regex': ['\\bform\\ 15g\\b'], 'weight': 3}, 'Form 15H': {'keywords': ['form 15h'], 'regex': ['\\bform\\ 15h\\b'], 'weight': 3}, 'Lower Deduction Certificate': {'keywords': ['lower deduction certificate'], 'regex': ['\\blower\\ deduction\\ certificate\\b'], 'weight': 3}, 'Advance Tax Challan': {'keywords': ['advance tax challan'], 'regex': ['\\badvance\\ tax\\ challan\\b'], 'weight': 3}, 'Self-Assessment Tax Challan': {'keywords': ['self-assessment tax challan', 'self assessment tax challan'], 'regex': ['\\bself\\-assessment\\ tax\\ challan\\b'], 'weight': 3}, 'Regular Assessment Tax Challan': {'keywords': ['regular assessment tax challan'], 'regex': ['\\bregular\\ assessment\\ tax\\ challan\\b'], 'weight': 3}, 'Wealth Tax Return': {'keywords': ['wealth tax return'], 'regex': ['\\bwealth\\ tax\\ return\\b'], 'weight': 3}, 'Form 12BB': {'keywords': ['form 12bb'], 'regex': ['\\bform\\ 12bb\\b'], 'weight': 3}, 'Form 49A': {'keywords': ['form 49a'], 'regex': ['\\bform\\ 49a\\b'], 'weight': 3}, 'Form 49B': {'keywords': ['form 49b'], 'regex': ['\\bform\\ 49b\\b'], 'weight': 3}, 'Form 10E': {'keywords': ['form 10e'], 'regex': ['\\bform\\ 10e\\b'], 'weight': 3}, 'Income Tax Assessment Order': {'keywords': ['income tax assessment order'], 'regex': ['\\bincome\\ tax\\ assessment\\ order\\b'], 'weight': 3}, 'Tax Deduction at Source Certificate': {'keywords': ['tax deduction at source certificate'], 'regex': ['\\btax\\ deduction\\ at\\ source\\ certificate\\b'], 'weight': 3}, 'Tax Collection at Source Certificate': {'keywords': ['tax collection at source certificate'], 'regex': ['\\btax\\ collection\\ at\\ source\\ certificate\\b'], 'weight': 3}, 'Bank Passbook': {'keywords': ['bank passbook', 'passbook', 'cif no', 'cif number', 'account no', 'branch manager', 'ifsc'], 'regex': ['\\bpassbook\\b', '\\bcif\\s*no\\b'], 'weight': 5}, 'Cheque Book': {'keywords': ['cheque book'], 'regex': ['\\bcheque\\ book\\b'], 'weight': 3}, 'Fixed Deposit Receipt': {'keywords': ['fixed deposit receipt'], 'regex': ['\\bfixed\\ deposit\\ receipt\\b'], 'weight': 3}, 'Recurring Deposit Receipt': {'keywords': ['recurring deposit receipt'], 'regex': ['\\brecurring\\ deposit\\ receipt\\b'], 'weight': 3}, 'Demat Account Statement': {'keywords': ['demat account statement'], 'regex': ['\\bdemat\\ account\\ statement\\b'], 'weight': 3}, 'Mutual Fund Account Statement': {'keywords': ['mutual fund account statement'], 'regex': ['\\bmutual\\ fund\\ account\\ statement\\b'], 'weight': 3}, 'Consolidated Account Statement': {'keywords': ['consolidated account statement'], 'regex': ['\\bconsolidated\\ account\\ statement\\b'], 'weight': 3}, 'Systematic Investment Plan Statement': {'keywords': ['systematic investment plan statement'], 'regex': ['\\bsystematic\\ investment\\ plan\\ statement\\b'], 'weight': 3}, 'Capital Gains Statement': {'keywords': ['capital gains statement'], 'regex': ['\\bcapital\\ gains\\ statement\\b'], 'weight': 3}, 'Sovereign Gold Bond Certificate': {'keywords': ['sovereign gold bond certificate'], 'regex': ['\\bsovereign\\ gold\\ bond\\ certificate\\b'], 'weight': 3}, 'Employees Provident Fund Statement': {'keywords': ['employees provident fund statement', 'epfo', "employees' provident fund", 'provident fund', 'epf', 'uan', 'universal account number', 'member passbook', 'pf passbook', 'epf statement'], 'regex': ['\\bepfo\\b', '\\buan\\b[:\\s]*\\d{12}', '\\bprovident\\s+fund\\b'], 'weight': 5}, 'Public Provident Fund Passbook': {'keywords': ['public provident fund passbook'], 'regex': ['\\bpublic\\ provident\\ fund\\ passbook\\b'], 'weight': 3}, 'National Pension System Permanent Retirement Account Number Card': {'keywords': ['national pension system permanent retirement account number card'], 'regex': ['\\bnational\\ pension\\ system\\ permanent\\ retirement\\ account\\ number\\ card\\b'], 'weight': 3}, 'Savings Account Statement': {'keywords': ['savings account statement', 'savings bank account', 'account statement', 'statement of account', 'ifsc', 'ifsc code', 'rtgs', 'neft', 'upi', 'imps', 'account number', 'savings account', 'state bank of india', 'sbi', 'hdfc bank', 'icici bank', 'axis bank', 'punjab national bank', 'pnb', 'canara bank', 'kotak mahindra', 'bank of baroda', 'union bank'], 'regex': ['\\b[A-Z]{4}0[A-Z0-9]{6}\\b', '\\bsavings\\s+account\\b', '\\baccount\\s+statement\\b'], 'weight': 5}, 'Current Account Statement': {'keywords': ['current account statement', 'current account', 'statement of account', 'ifsc', 'overdraft', 'cash credit'], 'regex': ['\\bcurrent\\s+account\\b', '\\baccount\\s+statement\\b'], 'weight': 5}, 'Non-Resident External Account Statement': {'keywords': ['non-resident external account statement', 'non resident external account statement'], 'regex': ['\\bnon\\-resident\\ external\\ account\\ statement\\b'], 'weight': 3}, 'Non-Resident Ordinary Account Statement': {'keywords': ['non-resident ordinary account statement', 'non resident ordinary account statement'], 'regex': ['\\bnon\\-resident\\ ordinary\\ account\\ statement\\b'], 'weight': 3}, 'Loan Account Statement': {'keywords': ['loan account statement'], 'regex': ['\\bloan\\ account\\ statement\\b'], 'weight': 3}, 'Credit Card Statement': {'keywords': ['credit card statement', 'card statement', 'total amount due', 'minimum amount due', 'payment due date', 'credit limit', 'available credit', 'card number', 'reward points', 'statement period'], 'regex': ['\\btotal\\s+amount\\s+due\\b', '\\bminimum\\s+amount\\s+due\\b', '\\bcredit\\s+card\\b'], 'weight': 5}, 'Credit Card Bill': {'keywords': ['credit card bill'], 'regex': ['\\bcredit\\ card\\ bill\\b'], 'weight': 3}, 'Universal Account Number Card': {'keywords': ['uan card', 'universal account number card', 'epfo uan'], 'regex': ['\\buan\\s+card\\b'], 'weight': 5}, 'Pension Payment Order': {'keywords': ['pension payment order'], 'regex': ['\\bpension\\ payment\\ order\\b'], 'weight': 3}, 'PF Transfer Claim Form': {'keywords': ['form 13', 'form-13', 'form 13 (revised)', 'transfer claim', 'transfer of provident fund', 'transfer of pf', 'pf transfer'], 'regex': ['\\bform\\s*(?:no\\.?\\s*)?13\\b', '\\btransfer\\s+claim\\b'], 'weight': 5}, 'PF Withdrawal Form': {'keywords': ['pf withdrawal form'], 'regex': ['\\bpf\\ withdrawal\\ form\\b'], 'weight': 3}, 'Form 19': {'keywords': ['form 19'], 'regex': ['\\bform\\ 19\\b'], 'weight': 3}, 'Form 10C': {'keywords': ['form 10c'], 'regex': ['\\bform\\ 10c\\b'], 'weight': 3}, 'Form 31': {'keywords': ['form 31'], 'regex': ['\\bform\\ 31\\b'], 'weight': 3}, 'Form 10D': {'keywords': ['form 10d'], 'regex': ['\\bform\\ 10d\\b'], 'weight': 3}, 'Pension Claim Form': {'keywords': ['pension claim form'], 'regex': ['\\bpension\\ claim\\ form\\b'], 'weight': 3}, 'Monthly Pension Form': {'keywords': ['monthly pension form'], 'regex': ['\\bmonthly\\ pension\\ form\\b'], 'weight': 3}, 'EPS Nomination Form': {'keywords': ['eps nomination form'], 'regex': ['\\beps\\ nomination\\ form\\b'], 'weight': 3}, 'Gratuity Nomination Form': {'keywords': ['gratuity nomination form'], 'regex': ['\\bgratuity\\ nomination\\ form\\b'], 'weight': 3}, 'Shram Card': {'keywords': ['shram card'], 'regex': ['\\bshram\\ card\\b'], 'weight': 3}, 'Mahatma Gandhi National Rural Employment Guarantee Act Job Card': {'keywords': ['mahatma gandhi national rural employment guarantee act job card'], 'regex': ['\\bmahatma\\ gandhi\\ national\\ rural\\ employment\\ guarantee\\ act\\ job\\ card\\b'], 'weight': 3}, 'Employee Offer Letter': {'keywords': ['employee offer letter'], 'regex': ['\\bemployee\\ offer\\ letter\\b'], 'weight': 3}, 'Employee Appointment Letter': {'keywords': ['employee appointment letter'], 'regex': ['\\bemployee\\ appointment\\ letter\\b'], 'weight': 3}, 'Employee Relieving Letter': {'keywords': ['employee relieving letter'], 'regex': ['\\bemployee\\ relieving\\ letter\\b'], 'weight': 3}, 'Employee Experience Certificate': {'keywords': ['employee experience certificate'], 'regex': ['\\bemployee\\ experience\\ certificate\\b'], 'weight': 3}, 'Employee Salary Slip': {'keywords': ['salary slip', 'payslip', 'pay slip', 'earnings', 'deductions', 'basic salary', 'hra', 'dearness allowance', 'gross pay', 'net pay', 'employee code', 'employee id', 'take home pay', 'pf deduction'], 'regex': ['\\bpay\\s*slip\\b', '\\bsalary\\s*slip\\b', '\\bgross\\s+pay\\b', '\\bnet\\s+pay\\b'], 'weight': 5}, 'Employee Appraisal Letter': {'keywords': ['employee appraisal letter'], 'regex': ['\\bemployee\\ appraisal\\ letter\\b'], 'weight': 3}, 'Bonus Letter': {'keywords': ['bonus letter'], 'regex': ['\\bbonus\\ letter\\b'], 'weight': 3}, 'Increment Letter': {'keywords': ['increment letter'], 'regex': ['\\bincrement\\ letter\\b'], 'weight': 3}, 'Arrears Statement': {'keywords': ['arrears statement'], 'regex': ['\\barrears\\ statement\\b'], 'weight': 3}, 'Non-Disclosure Agreement': {'keywords': ['non-disclosure agreement', 'non disclosure agreement'], 'regex': ['\\bnon\\-disclosure\\ agreement\\b'], 'weight': 3}, 'Employment Contract': {'keywords': ['employment contract'], 'regex': ['\\bemployment\\ contract\\b'], 'weight': 3}, 'Maternity Benefit Claim Form': {'keywords': ['maternity benefit claim form'], 'regex': ['\\bmaternity\\ benefit\\ claim\\ form\\b'], 'weight': 3}, 'Dependent Identity Card': {'keywords': ['dependent identity card'], 'regex': ['\\bdependent\\ identity\\ card\\b'], 'weight': 3}, 'Leave Travel Concession Bill': {'keywords': ['leave travel concession bill'], 'regex': ['\\bleave\\ travel\\ concession\\ bill\\b'], 'weight': 3}, 'Medical Reimbursement Claim Form': {'keywords': ['medical reimbursement claim form'], 'regex': ['\\bmedical\\ reimbursement\\ claim\\ form\\b'], 'weight': 3}, 'Travelling Allowance Bill': {'keywords': ['travelling allowance bill'], 'regex': ['\\btravelling\\ allowance\\ bill\\b'], 'weight': 3}, 'Dearness Allowance Document': {'keywords': ['dearness allowance document'], 'regex': ['\\bdearness\\ allowance\\ document\\b'], 'weight': 3}, 'House Rent Allowance Receipt': {'keywords': ['house rent allowance receipt'], 'regex': ['\\bhouse\\ rent\\ allowance\\ receipt\\b'], 'weight': 3}, 'Leave Encashment Statement': {'keywords': ['leave encashment statement'], 'regex': ['\\bleave\\ encashment\\ statement\\b'], 'weight': 3}, 'Voluntary Retirement Scheme Offer Document': {'keywords': ['voluntary retirement scheme offer document'], 'regex': ['\\bvoluntary\\ retirement\\ scheme\\ offer\\ document\\b'], 'weight': 3}, 'Notice Pay Recovery Receipt': {'keywords': ['notice pay recovery receipt'], 'regex': ['\\bnotice\\ pay\\ recovery\\ receipt\\b'], 'weight': 3}, 'Full and Final Settlement Statement': {'keywords': ['full and final settlement statement'], 'regex': ['\\bfull\\ and\\ final\\ settlement\\ statement\\b'], 'weight': 3}, 'Universal Land Parcel Identification Number': {'keywords': ['universal land parcel identification number'], 'regex': ['\\buniversal\\ land\\ parcel\\ identification\\ number\\b'], 'weight': 3}, 'Khatauni': {'keywords': ['khatauni'], 'regex': ['\\bkhatauni\\b'], 'weight': 3}, 'Khasra': {'keywords': ['khasra'], 'regex': ['\\bkhasra\\b'], 'weight': 3}, 'Record of Rights': {'keywords': ['record of rights'], 'regex': ['\\brecord\\ of\\ rights\\b'], 'weight': 3}, 'Sale Deed': {'keywords': ['sale deed'], 'regex': ['\\bsale\\ deed\\b'], 'weight': 3}, 'Lease Deed': {'keywords': ['lease deed', 'lease agreement', 'lease draft', 'draft lease', 'commercial lease', 'residential lease', 'sublease', 'sub-lease', 'lessor', 'lessee', 'demised premises', 'scheduled premises', 'agreement of lease', 'draft'], 'regex': ['\\blease\\s+(?:agreement|deed|draft)\\b', '\\b(lessor)\\b.*?\\b(lessee)\\b'], 'weight': 5}, 'Rent Agreement': {'keywords': ['rent agreement', 'rental agreement', 'tenancy agreement', 'tenancy contract', 'landlord', 'tenant', 'demised premises', 'monthly rent', 'security deposit', 'lock-in period', 'notice period', 'stamp duty', 'stamp paper', 'maintenance charges', 'fixtures and fittings', 'peaceful possession'], 'regex': ['\\brent(?:al)?\\s+agreement\\b', '\\bmonthly\\s+rent\\b', '\\bsecurity\\s+deposit\\b', '\\b(landlord|tenant)\\b'], 'weight': 5}, 'Sub-letting Agreement': {'keywords': ['sub-letting agreement', 'sub letting agreement'], 'regex': ['\\bsub\\-letting\\ agreement\\b'], 'weight': 3}, 'Commercial Lease Deed': {'keywords': ['commercial lease deed'], 'regex': ['\\bcommercial\\ lease\\ deed\\b'], 'weight': 3}, 'Mutation Certificate': {'keywords': ['mutation certificate'], 'regex': ['\\bmutation\\ certificate\\b'], 'weight': 3}, 'Property Tax Receipt': {'keywords': ['property tax receipt'], 'regex': ['\\bproperty\\ tax\\ receipt\\b'], 'weight': 3}, 'Patta Document': {'keywords': ['patta document'], 'regex': ['\\bpatta\\ document\\b'], 'weight': 3}, 'Search Report': {'keywords': ['search report'], 'regex': ['\\bsearch\\ report\\b'], 'weight': 3}, 'Property Assessment Order': {'keywords': ['property assessment order'], 'regex': ['\\bproperty\\ assessment\\ order\\b'], 'weight': 3}, 'Building Plan Approval Certificate': {'keywords': ['building plan approval certificate'], 'regex': ['\\bbuilding\\ plan\\ approval\\ certificate\\b'], 'weight': 3}, 'Occupancy Certificate': {'keywords': ['occupancy certificate'], 'regex': ['\\boccupancy\\ certificate\\b'], 'weight': 3}, 'Completion Certificate': {'keywords': ['completion certificate'], 'regex': ['\\bcompletion\\ certificate\\b'], 'weight': 3}, 'Commencement Certificate': {'keywords': ['commencement certificate'], 'regex': ['\\bcommencement\\ certificate\\b'], 'weight': 3}, 'Real Estate Regulatory Authority Registration Certificate': {'keywords': ['real estate regulatory authority registration certificate'], 'regex': ['\\breal\\ estate\\ regulatory\\ authority\\ registration\\ certificate\\b'], 'weight': 3}, 'Allotment Letter': {'keywords': ['allotment letter'], 'regex': ['\\ballotment\\ letter\\b'], 'weight': 3}, 'Builder-Buyer Agreement': {'keywords': ['builder-buyer agreement', 'builder buyer agreement'], 'regex': ['\\bbuilder\\-buyer\\ agreement\\b'], 'weight': 3}, 'Possession Letter': {'keywords': ['possession letter'], 'regex': ['\\bpossession\\ letter\\b'], 'weight': 3}, 'Society No Dues Certificate': {'keywords': ['society no dues certificate'], 'regex': ['\\bsociety\\ no\\ dues\\ certificate\\b'], 'weight': 3}, 'Cooperative Housing Society Share Certificate': {'keywords': ['cooperative housing society share certificate'], 'regex': ['\\bcooperative\\ housing\\ society\\ share\\ certificate\\b'], 'weight': 3}, 'Non-Agricultural Order': {'keywords': ['non-agricultural order', 'non agricultural order'], 'regex': ['\\bnon\\-agricultural\\ order\\b'], 'weight': 3}, 'Land Conversion Certificate': {'keywords': ['land conversion certificate'], 'regex': ['\\bland\\ conversion\\ certificate\\b'], 'weight': 3}, 'Rent Receipt': {'keywords': ['rent receipt'], 'regex': ['\\brent\\ receipt\\b'], 'weight': 3}, 'Life Insurance Policy Document': {'keywords': ['life insurance policy document'], 'regex': ['\\blife\\ insurance\\ policy\\ document\\b'], 'weight': 3}, 'Health Insurance Policy Document': {'keywords': ['health insurance policy document'], 'regex': ['\\bhealth\\ insurance\\ policy\\ document\\b'], 'weight': 3}, 'Motor Vehicle Insurance Policy': {'keywords': ['motor insurance', 'policy certificate', 'third party insurance', 'comprehensive policy', 'two wheeler policy', 'private car policy', 'idv', 'insured declared value'], 'regex': ['\\bmotor\\s+insurance\\b', '\\binsured\\s+declared\\s+value\\b'], 'weight': 5}, 'Two Wheeler Insurance': {'keywords': ['two wheeler insurance'], 'regex': ['\\btwo\\ wheeler\\ insurance\\b'], 'weight': 3}, 'Commercial Vehicle Insurance': {'keywords': ['commercial vehicle insurance'], 'regex': ['\\bcommercial\\ vehicle\\ insurance\\b'], 'weight': 3}, 'Marine Insurance Policy': {'keywords': ['marine insurance policy'], 'regex': ['\\bmarine\\ insurance\\ policy\\b'], 'weight': 3}, 'Transit Insurance Policy': {'keywords': ['transit insurance policy'], 'regex': ['\\btransit\\ insurance\\ policy\\b'], 'weight': 3}, 'Burglary Insurance Policy': {'keywords': ['burglary insurance policy'], 'regex': ['\\bburglary\\ insurance\\ policy\\b'], 'weight': 3}, 'Fire Insurance Policy': {'keywords': ['fire insurance policy'], 'regex': ['\\bfire\\ insurance\\ policy\\b'], 'weight': 3}, 'Fidelity Guarantee Insurance Policy': {'keywords': ['fidelity guarantee insurance policy'], 'regex': ['\\bfidelity\\ guarantee\\ insurance\\ policy\\b'], 'weight': 3}, 'Directors and Officers Liability Insurance': {'keywords': ['directors and officers liability insurance'], 'regex': ['\\bdirectors\\ and\\ officers\\ liability\\ insurance\\b'], 'weight': 3}, 'Professional Indemnity Insurance': {'keywords': ['professional indemnity insurance'], 'regex': ['\\bprofessional\\ indemnity\\ insurance\\b'], 'weight': 3}, 'Public Liability Insurance': {'keywords': ['public liability insurance'], 'regex': ['\\bpublic\\ liability\\ insurance\\b'], 'weight': 3}, 'Workmen Compensation Insurance Policy': {'keywords': ['workmen compensation insurance policy'], 'regex': ['\\bworkmen\\ compensation\\ insurance\\ policy\\b'], 'weight': 3}, 'Group Term Life Insurance Policy': {'keywords': ['group term life insurance policy'], 'regex': ['\\bgroup\\ term\\ life\\ insurance\\ policy\\b'], 'weight': 3}, 'Group Health Insurance Policy': {'keywords': ['group health insurance policy'], 'regex': ['\\bgroup\\ health\\ insurance\\ policy\\b'], 'weight': 3}, 'Travel Insurance Policy': {'keywords': ['travel insurance policy'], 'regex': ['\\btravel\\ insurance\\ policy\\b'], 'weight': 3}, 'Medical Insurance Premium Receipt': {'keywords': ['medical insurance premium receipt'], 'regex': ['\\bmedical\\ insurance\\ premium\\ receipt\\b'], 'weight': 3}, 'Electricity Bill': {'keywords': ['electricity bill', 'power distribution', 'consumer no', 'ca no', 'meter number', 'units consumed', 'kwh', 'discom', 'bses', 'tata power', 'msedcl', 'bescom', 'uppcl', 'torrent power', 'bill amount'], 'regex': ['\\bconsumer\\s+(?:no|number|id)\\b', '\\bmeter\\s+reading\\b', '\\belectricity\\s+bill\\b'], 'weight': 5}, 'Water Bill': {'keywords': ['water bill', 'jal board', 'delhi jal board', 'water supply', 'water sewerage', 'meter reading', 'water consumption'], 'regex': ['\\bwater\\s+bill\\b', '\\bjal\\s+board\\b'], 'weight': 5}, 'Piped Gas Bill': {'keywords': ['piped natural gas', 'png bill', 'igl', 'indraprastha gas', 'mgl', 'mahanagar gas', 'piped gas bill'], 'regex': ['\\bpng\\s+bill\\b', '\\bpiped\\s+gas\\b'], 'weight': 5}, 'Liquefied Petroleum Gas Passbook': {'keywords': ['indane', 'bharat gas', 'hp gas', 'lpg', 'cylinder booking', 'consumer number', 'distributor name', 'cash memo', 'petroleum', 'indane gas', 'hindustan petroleum', 'bharat petroleum', 'lpg passbook'], 'regex': ['\\blpg\\b', '\\bcash\\s+memo\\b', '\\bgas\\s+passbook\\b'], 'weight': 5}, 'Landline Telephone Bill': {'keywords': ['landline telephone bill'], 'regex': ['\\blandline\\ telephone\\ bill\\b'], 'weight': 3}, 'Broadband Internet Bill': {'keywords': ['broadband internet bill'], 'regex': ['\\bbroadband\\ internet\\ bill\\b'], 'weight': 3}, 'Postpaid Mobile Bill': {'keywords': ['postpaid mobile bill'], 'regex': ['\\bpostpaid\\ mobile\\ bill\\b'], 'weight': 3}, 'Municipal Corporation Tax Receipt': {'keywords': ['municipal corporation tax receipt'], 'regex': ['\\bmunicipal\\ corporation\\ tax\\ receipt\\b'], 'weight': 3}, 'Vehicle Registration Certificate': {'keywords': ['registration certificate', 'rc book', 'chassis no', 'engine no', 'vehicle class', "maker's name", 'vahan', 'registration no', 'regn no', 'parivahan sewa'], 'regex': ['\\bchassis\\s+no\\b', '\\bengine\\s+no\\b', '\\bregistration\\s+certificate\\b'], 'weight': 5}, 'Pollution Under Control Certificate': {'keywords': ['pollution under control certificate'], 'regex': ['\\bpollution\\ under\\ control\\ certificate\\b'], 'weight': 3}, 'Vehicle Fitness Certificate': {'keywords': ['vehicle fitness certificate'], 'regex': ['\\bvehicle\\ fitness\\ certificate\\b'], 'weight': 3}, 'Commercial Vehicle Permit': {'keywords': ['commercial vehicle permit'], 'regex': ['\\bcommercial\\ vehicle\\ permit\\b'], 'weight': 3}, 'Learner Driving License': {'keywords': ['learner driving license'], 'regex': ['\\blearner\\ driving\\ license\\b'], 'weight': 3}, 'International Driving Permit': {'keywords': ['international driving permit'], 'regex': ['\\binternational\\ driving\\ permit\\b'], 'weight': 3}, 'FASTag Registration Document': {'keywords': ['fastag registration document'], 'regex': ['\\bfastag\\ registration\\ document\\b'], 'weight': 3}, 'Toll Tax Receipt': {'keywords': ['toll tax receipt'], 'regex': ['\\btoll\\ tax\\ receipt\\b'], 'weight': 3}, 'Traffic Challan Document': {'keywords': ['traffic challan document'], 'regex': ['\\btraffic\\ challan\\ document\\b'], 'weight': 3}, 'Notice of Transfer of Ownership of Motor Vehicle': {'keywords': ['notice of transfer of ownership of motor vehicle'], 'regex': ['\\bnotice\\ of\\ transfer\\ of\\ ownership\\ of\\ motor\\ vehicle\\b'], 'weight': 3}, 'Report of Transfer of Ownership of Motor Vehicle': {'keywords': ['report of transfer of ownership of motor vehicle'], 'regex': ['\\breport\\ of\\ transfer\\ of\\ ownership\\ of\\ motor\\ vehicle\\b'], 'weight': 3}, 'Application for Transfer of Ownership in case of Death': {'keywords': ['application for transfer of ownership in case of death'], 'regex': ['\\bapplication\\ for\\ transfer\\ of\\ ownership\\ in\\ case\\ of\\ death\\b'], 'weight': 3}, 'Application for Making Entry of an Agreement of Hire Purchase': {'keywords': ['application for making entry of an agreement of hire purchase'], 'regex': ['\\bapplication\\ for\\ making\\ entry\\ of\\ an\\ agreement\\ of\\ hire\\ purchase\\b'], 'weight': 3}, 'Notice of Termination of an Agreement of Hire Purchase': {'keywords': ['notice of termination of an agreement of hire purchase'], 'regex': ['\\bnotice\\ of\\ termination\\ of\\ an\\ agreement\\ of\\ hire\\ purchase\\b'], 'weight': 3}, 'Vehicle Sale Receipt': {'keywords': ['vehicle sale receipt'], 'regex': ['\\bvehicle\\ sale\\ receipt\\b'], 'weight': 3}, 'Surveyor Motor Claim Report': {'keywords': ['surveyor motor claim report'], 'regex': ['\\bsurveyor\\ motor\\ claim\\ report\\b'], 'weight': 3}, 'Total Loss Settlement Letter': {'keywords': ['total loss settlement letter'], 'regex': ['\\btotal\\ loss\\ settlement\\ letter\\b'], 'weight': 3}, 'Salvage Value Document': {'keywords': ['salvage value document'], 'regex': ['\\bsalvage\\ value\\ document\\b'], 'weight': 3}, 'Udyam Registration Certificate': {'keywords': ['udyam registration certificate'], 'regex': ['\\budyam\\ registration\\ certificate\\b'], 'weight': 3}, 'Goods and Services Tax Registration Certificate': {'keywords': ['goods and services tax registration certificate'], 'regex': ['\\bgoods\\ and\\ services\\ tax\\ registration\\ certificate\\b'], 'weight': 3}, 'Certificate of Incorporation': {'keywords': ['certificate of incorporation'], 'regex': ['\\bcertificate\\ of\\ incorporation\\b'], 'weight': 3}, 'Memorandum of Association': {'keywords': ['memorandum of association'], 'regex': ['\\bmemorandum\\ of\\ association\\b'], 'weight': 3}, 'Articles of Association': {'keywords': ['articles of association'], 'regex': ['\\barticles\\ of\\ association\\b'], 'weight': 3}, 'Partnership Deed': {'keywords': ['partnership deed'], 'regex': ['\\bpartnership\\ deed\\b'], 'weight': 3}, 'Limited Liability Partnership Agreement': {'keywords': ['limited liability partnership agreement'], 'regex': ['\\blimited\\ liability\\ partnership\\ agreement\\b'], 'weight': 3}, 'Trade License': {'keywords': ['trade license'], 'regex': ['\\btrade\\ license\\b'], 'weight': 3}, 'Food Safety and Standards Authority of India License': {'keywords': ['food safety and standards authority of india license'], 'regex': ['\\bfood\\ safety\\ and\\ standards\\ authority\\ of\\ india\\ license\\b'], 'weight': 3}, 'Import Export Code Certificate': {'keywords': ['import export code certificate'], 'regex': ['\\bimport\\ export\\ code\\ certificate\\b'], 'weight': 3}, 'Fire No Objection Certificate': {'keywords': ['fire no objection certificate'], 'regex': ['\\bfire\\ no\\ objection\\ certificate\\b'], 'weight': 3}, 'State Pollution Control Board NOC': {'keywords': ['state pollution control board noc'], 'regex': ['\\bstate\\ pollution\\ control\\ board\\ noc\\b'], 'weight': 3}, 'Shops and Establishments Act Registration Certificate': {'keywords': ['shops and establishments act registration certificate'], 'regex': ['\\bshops\\ and\\ establishments\\ act\\ registration\\ certificate\\b'], 'weight': 3}, 'Customs Duty Receipt': {'keywords': ['customs duty receipt'], 'regex': ['\\bcustoms\\ duty\\ receipt\\b'], 'weight': 3}, 'Bill of Lading': {'keywords': ['bill of lading'], 'regex': ['\\bbill\\ of\\ lading\\b'], 'weight': 3}, 'Air Waybill': {'keywords': ['air waybill'], 'regex': ['\\bair\\ waybill\\b'], 'weight': 3}, 'Letter of Credit': {'keywords': ['letter of credit'], 'regex': ['\\bletter\\ of\\ credit\\b'], 'weight': 3}, 'Bank Guarantee Document': {'keywords': ['bank guarantee document'], 'regex': ['\\bbank\\ guarantee\\ document\\b'], 'weight': 3}, 'Promissory Note': {'keywords': ['promissory note'], 'regex': ['\\bpromissory\\ note\\b'], 'weight': 3}, 'Bill of Exchange': {'keywords': ['bill of exchange'], 'regex': ['\\bbill\\ of\\ exchange\\b'], 'weight': 3}, 'Auditor Report': {'keywords': ['auditor report'], 'regex': ['\\bauditor\\ report\\b'], 'weight': 3}, 'Balance Sheet Document': {'keywords': ['balance sheet document'], 'regex': ['\\bbalance\\ sheet\\ document\\b'], 'weight': 3}, 'Profit and Loss Statement': {'keywords': ['profit and loss statement'], 'regex': ['\\bprofit\\ and\\ loss\\ statement\\b'], 'weight': 3}, 'Cash Flow Statement': {'keywords': ['cash flow statement'], 'regex': ['\\bcash\\ flow\\ statement\\b'], 'weight': 3}, 'Statement of Changes in Equity': {'keywords': ['statement of changes in equity'], 'regex': ['\\bstatement\\ of\\ changes\\ in\\ equity\\b'], 'weight': 3}, 'Directors Report': {'keywords': ['directors report'], 'regex': ['\\bdirectors\\ report\\b'], 'weight': 3}, 'Annual Return': {'keywords': ['annual return'], 'regex': ['\\bannual\\ return\\b'], 'weight': 3}, 'Financial Statement': {'keywords': ['financial statement'], 'regex': ['\\bfinancial\\ statement\\b'], 'weight': 3}, 'Director Identification Number Allotment Letter': {'keywords': ['director identification number allotment letter'], 'regex': ['\\bdirector\\ identification\\ number\\ allotment\\ letter\\b'], 'weight': 3}, 'Cryptographic Signature Token Document': {'keywords': ['cryptographic signature token document'], 'regex': ['\\bcryptographic\\ signature\\ token\\ document\\b'], 'weight': 3}, 'Chartered Accountant Certificate': {'keywords': ['chartered accountant certificate'], 'regex': ['\\bchartered\\ accountant\\ certificate\\b'], 'weight': 3}, 'Company Secretary Certificate': {'keywords': ['company secretary certificate'], 'regex': ['\\bcompany\\ secretary\\ certificate\\b'], 'weight': 3}, 'Cost Accountant Certificate': {'keywords': ['cost accountant certificate'], 'regex': ['\\bcost\\ accountant\\ certificate\\b'], 'weight': 3}, 'Net Worth Certificate': {'keywords': ['net worth certificate'], 'regex': ['\\bnet\\ worth\\ certificate\\b'], 'weight': 3}, 'Solvency Certificate': {'keywords': ['solvency certificate'], 'regex': ['\\bsolvency\\ certificate\\b'], 'weight': 3}, 'Valuation Report': {'keywords': ['valuation report'], 'regex': ['\\bvaluation\\ report\\b'], 'weight': 3}, 'Actuarial Valuation Report': {'keywords': ['actuarial valuation report'], 'regex': ['\\bactuarial\\ valuation\\ report\\b'], 'weight': 3}, 'Startup India Recognition Certificate': {'keywords': ['startup india recognition certificate'], 'regex': ['\\bstartup\\ india\\ recognition\\ certificate\\b'], 'weight': 3}, 'DPIIT Registration Document': {'keywords': ['dpiit registration document'], 'regex': ['\\bdpiit\\ registration\\ document\\b'], 'weight': 3}, 'MSME Samadhaan Filing Document': {'keywords': ['msme samadhaan filing document'], 'regex': ['\\bmsme\\ samadhaan\\ filing\\ document\\b'], 'weight': 3}, 'Kisan Credit Card Passbook': {'keywords': ['kisan credit card passbook'], 'regex': ['\\bkisan\\ credit\\ card\\ passbook\\b'], 'weight': 3}, 'Soil Health Card': {'keywords': ['soil health card'], 'regex': ['\\bsoil\\ health\\ card\\b'], 'weight': 3}, 'Crop Insurance Policy': {'keywords': ['crop insurance policy'], 'regex': ['\\bcrop\\ insurance\\ policy\\b'], 'weight': 3}, 'Agricultural Land Passbook': {'keywords': ['agricultural land passbook'], 'regex': ['\\bagricultural\\ land\\ passbook\\b'], 'weight': 3}, 'Education Loan Sanction Letter': {'keywords': ['education loan sanction letter'], 'regex': ['\\beducation\\ loan\\ sanction\\ letter\\b'], 'weight': 3}, 'Education Loan Disbursement Letter': {'keywords': ['education loan disbursement letter'], 'regex': ['\\beducation\\ loan\\ disbursement\\ letter\\b'], 'weight': 3}, 'Home Loan Sanction Letter': {'keywords': ['home loan sanction letter'], 'regex': ['\\bhome\\ loan\\ sanction\\ letter\\b'], 'weight': 3}, 'Home Loan Agreement': {'keywords': ['home loan agreement'], 'regex': ['\\bhome\\ loan\\ agreement\\b'], 'weight': 3}, 'Personal Loan Agreement': {'keywords': ['personal loan agreement'], 'regex': ['\\bpersonal\\ loan\\ agreement\\b'], 'weight': 3}, 'Vehicle Loan Agreement': {'keywords': ['vehicle loan agreement'], 'regex': ['\\bvehicle\\ loan\\ agreement\\b'], 'weight': 3}, 'Business Loan Agreement': {'keywords': ['business loan agreement'], 'regex': ['\\bbusiness\\ loan\\ agreement\\b'], 'weight': 3}, 'Overdraft Facility Agreement': {'keywords': ['overdraft facility agreement'], 'regex': ['\\boverdraft\\ facility\\ agreement\\b'], 'weight': 3}, 'Cash Credit Limit Sanction Letter': {'keywords': ['cash credit limit sanction letter'], 'regex': ['\\bcash\\ credit\\ limit\\ sanction\\ letter\\b'], 'weight': 3}, 'Loan Pre-closure Statement': {'keywords': ['loan pre-closure statement', 'loan pre closure statement'], 'regex': ['\\bloan\\ pre\\-closure\\ statement\\b'], 'weight': 3}, 'Loan Closure No Objection Certificate': {'keywords': ['loan closure no objection certificate'], 'regex': ['\\bloan\\ closure\\ no\\ objection\\ certificate\\b'], 'weight': 3}, 'Amortization Schedule': {'keywords': ['amortization schedule'], 'regex': ['\\bamortization\\ schedule\\b'], 'weight': 3}, 'CIBIL Credit Report': {'keywords': ['cibil credit report'], 'regex': ['\\bcibil\\ credit\\ report\\b'], 'weight': 3}, 'Experian Credit Report': {'keywords': ['experian credit report'], 'regex': ['\\bexperian\\ credit\\ report\\b'], 'weight': 3}, 'Equifax Credit Report': {'keywords': ['equifax credit report'], 'regex': ['\\bequifax\\ credit\\ report\\b'], 'weight': 3}, 'CRIF High Mark Credit Report': {'keywords': ['crif high mark credit report'], 'regex': ['\\bcrif\\ high\\ mark\\ credit\\ report\\b'], 'weight': 3}, 'Home Loan Interest Certificate': {'keywords': ['home loan interest certificate'], 'regex': ['\\bhome\\ loan\\ interest\\ certificate\\b'], 'weight': 3}, 'Education Loan Interest Certificate': {'keywords': ['education loan interest certificate'], 'regex': ['\\beducation\\ loan\\ interest\\ certificate\\b'], 'weight': 3}, 'Affidavit': {'keywords': ['affidavit'], 'regex': ['\\baffidavit\\b'], 'weight': 3}, 'Power of Attorney': {'keywords': ['power of attorney'], 'regex': ['\\bpower\\ of\\ attorney\\b'], 'weight': 3}, 'Will Document': {'keywords': ['will document'], 'regex': ['\\bwill\\ document\\b'], 'weight': 3}, 'Gift Deed': {'keywords': ['gift deed'], 'regex': ['\\bgift\\ deed\\b'], 'weight': 3}, 'Relinquishment Deed': {'keywords': ['relinquishment deed'], 'regex': ['\\brelinquishment\\ deed\\b'], 'weight': 3}, 'Trust Deed': {'keywords': ['trust deed'], 'regex': ['\\btrust\\ deed\\b'], 'weight': 3}, 'Indemnity Bond': {'keywords': ['indemnity bond'], 'regex': ['\\bindemnity\\ bond\\b'], 'weight': 3}, 'Surety Bond': {'keywords': ['surety bond'], 'regex': ['\\bsurety\\ bond\\b'], 'weight': 3}, 'Bail Bond': {'keywords': ['bail bond'], 'regex': ['\\bbail\\ bond\\b'], 'weight': 3}, 'Court Summons': {'keywords': ['court summons'], 'regex': ['\\bcourt\\ summons\\b'], 'weight': 3}, 'Court Judgment Document': {'keywords': ['court judgment document'], 'regex': ['\\bcourt\\ judgment\\ document\\b'], 'weight': 3}, 'Decree Certificate': {'keywords': ['decree certificate'], 'regex': ['\\bdecree\\ certificate\\b'], 'weight': 3}, 'Caveat Petition': {'keywords': ['caveat petition'], 'regex': ['\\bcaveat\\ petition\\b'], 'weight': 3}, 'Habeas Corpus Petition': {'keywords': ['habeas corpus petition'], 'regex': ['\\bhabeas\\ corpus\\ petition\\b'], 'weight': 3}, 'Notarized Document': {'keywords': ['notarized document'], 'regex': ['\\bnotarized\\ document\\b'], 'weight': 3}, 'Stamp Paper': {'keywords': ['stamp paper'], 'regex': ['\\bstamp\\ paper\\b'], 'weight': 3}, 'Judicial Stamp Paper': {'keywords': ['judicial stamp paper'], 'regex': ['\\bjudicial\\ stamp\\ paper\\b'], 'weight': 3}, 'Franked Document': {'keywords': ['franked document'], 'regex': ['\\bfranked\\ document\\b'], 'weight': 3}, 'Non-compete Agreement': {'keywords': ['non-compete agreement', 'non compete agreement'], 'regex': ['\\bnon\\-compete\\ agreement\\b'], 'weight': 3}, 'Divorce Decree Document': {'keywords': ['divorce decree document'], 'regex': ['\\bdivorce\\ decree\\ document\\b'], 'weight': 3}, 'Separation Agreement': {'keywords': ['separation agreement'], 'regex': ['\\bseparation\\ agreement\\b'], 'weight': 3}, 'Maintenance Order': {'keywords': ['maintenance order'], 'regex': ['\\bmaintenance\\ order\\b'], 'weight': 3}, 'Adoption Deed': {'keywords': ['adoption deed'], 'regex': ['\\badoption\\ deed\\b'], 'weight': 3}, 'Guardianship Certificate': {'keywords': ['guardianship certificate'], 'regex': ['\\bguardianship\\ certificate\\b'], 'weight': 3}, 'Custody Order': {'keywords': ['custody order'], 'regex': ['\\bcustody\\ order\\b'], 'weight': 3}, 'Name Change Gazette Notification': {'keywords': ['name change gazette notification'], 'regex': ['\\bname\\ change\\ gazette\\ notification\\b'], 'weight': 3}, 'Gender Change Gazette Notification': {'keywords': ['gender change gazette notification'], 'regex': ['\\bgender\\ change\\ gazette\\ notification\\b'], 'weight': 3}, 'Religion Change Document': {'keywords': ['religion change document'], 'regex': ['\\breligion\\ change\\ document\\b'], 'weight': 3}, 'Signature Verification Certificate': {'keywords': ['signature verification certificate'], 'regex': ['\\bsignature\\ verification\\ certificate\\b'], 'weight': 3}, 'Photograph Verification Certificate': {'keywords': ['photograph verification certificate'], 'regex': ['\\bphotograph\\ verification\\ certificate\\b'], 'weight': 3}, 'Legal Notice': {'keywords': ['legal notice'], 'regex': ['\\blegal\\ notice\\b'], 'weight': 3}, 'Reply to Legal Notice': {'keywords': ['reply to legal notice'], 'regex': ['\\breply\\ to\\ legal\\ notice\\b'], 'weight': 3}, 'Cease and Desist Notice': {'keywords': ['cease and desist notice'], 'regex': ['\\bcease\\ and\\ desist\\ notice\\b'], 'weight': 3}, 'Arbitral Award Document': {'keywords': ['arbitral award document'], 'regex': ['\\barbitral\\ award\\ document\\b'], 'weight': 3}, 'Mediation Settlement Agreement': {'keywords': ['mediation settlement agreement'], 'regex': ['\\bmediation\\ settlement\\ agreement\\b'], 'weight': 3}, 'Lok Adalat Award': {'keywords': ['lok adalat award'], 'regex': ['\\blok\\ adalat\\ award\\b'], 'weight': 3}, 'FIR Cancellation Report': {'keywords': ['fir cancellation report'], 'regex': ['\\bfir\\ cancellation\\ report\\b'], 'weight': 3}, 'Charge Sheet Document': {'keywords': ['charge sheet document'], 'regex': ['\\bcharge\\ sheet\\ document\\b'], 'weight': 3}, 'Autopsy Report': {'keywords': ['autopsy report'], 'regex': ['\\bautopsy\\ report\\b'], 'weight': 3}, 'Police Clearance Certificate': {'keywords': ['police clearance certificate'], 'regex': ['\\bpolice\\ clearance\\ certificate\\b'], 'weight': 3}, 'First Information Report': {'keywords': ['first information report'], 'regex': ['\\bfirst\\ information\\ report\\b'], 'weight': 3}, 'Motor Accident Claims Tribunal Petition': {'keywords': ['motor accident claims tribunal petition'], 'regex': ['\\bmotor\\ accident\\ claims\\ tribunal\\ petition\\b'], 'weight': 3}, 'Consumer Court Complaint Document': {'keywords': ['consumer court complaint document'], 'regex': ['\\bconsumer\\ court\\ complaint\\ document\\b'], 'weight': 3}, 'Joint Venture Agreement': {'keywords': ['joint venture agreement'], 'regex': ['\\bjoint\\ venture\\ agreement\\b'], 'weight': 3}, 'Memorandum of Understanding': {'keywords': ['memorandum of understanding'], 'regex': ['\\bmemorandum\\ of\\ understanding\\b'], 'weight': 3}, 'Service Level Agreement': {'keywords': ['service level agreement'], 'regex': ['\\bservice\\ level\\ agreement\\b'], 'weight': 3}, 'Vendor EmpEmpanelment Letter': {'keywords': ['vendor empempanelment letter'], 'regex': ['\\bvendor\\ empempanelment\\ letter\\b'], 'weight': 3}, 'Tender Document': {'keywords': ['tender document'], 'regex': ['\\btender\\ document\\b'], 'weight': 3}, 'Earnest Money Deposit Receipt': {'keywords': ['earnest money deposit receipt'], 'regex': ['\\bearnest\\ money\\ deposit\\ receipt\\b'], 'weight': 3}, 'Performance Bank Guarantee': {'keywords': ['performance bank guarantee'], 'regex': ['\\bperformance\\ bank\\ guarantee\\b'], 'weight': 3}, 'Letter of Intent': {'keywords': ['letter of intent'], 'regex': ['\\bletter\\ of\\ intent\\b'], 'weight': 3}, 'Work Order': {'keywords': ['work order'], 'regex': ['\\bwork\\ order\\b'], 'weight': 3}, 'Measurement Book Document': {'keywords': ['measurement book document'], 'regex': ['\\bmeasurement\\ book\\ document\\b'], 'weight': 3}, 'Running Account Bill': {'keywords': ['running account bill'], 'regex': ['\\brunning\\ account\\ bill\\b'], 'weight': 3}, 'Completion Report': {'keywords': ['completion report'], 'regex': ['\\bcompletion\\ report\\b'], 'weight': 3}, 'Defect Liability Certificate': {'keywords': ['defect liability certificate'], 'regex': ['\\bdefect\\ liability\\ certificate\\b'], 'weight': 3}, 'Handing Over Certificate': {'keywords': ['handing over certificate'], 'regex': ['\\bhanding\\ over\\ certificate\\b'], 'weight': 3}, 'Wayleave Agreement': {'keywords': ['wayleave agreement'], 'regex': ['\\bwayleave\\ agreement\\b'], 'weight': 3}, 'Right of Way Document': {'keywords': ['right of way document'], 'regex': ['\\bright\\ of\\ way\\ document\\b'], 'weight': 3}, 'Easement Right Document': {'keywords': ['easement right document'], 'regex': ['\\beasement\\ right\\ document\\b'], 'weight': 3}, 'Hypothecation Agreement': {'keywords': ['hypothecation agreement'], 'regex': ['\\bhypothecation\\ agreement\\b'], 'weight': 3}, 'Pledge Agreement': {'keywords': ['pledge agreement'], 'regex': ['\\bpledge\\ agreement\\b'], 'weight': 3}, 'Mortgage Deed': {'keywords': ['mortgage deed'], 'regex': ['\\bmortgage\\ deed\\b'], 'weight': 3}, 'Deed of Assignment': {'keywords': ['deed of assignment'], 'regex': ['\\bdeed\\ of\\ assignment\\b'], 'weight': 3}, 'Conveyance Deed': {'keywords': ['conveyance deed'], 'regex': ['\\bconveyance\\ deed\\b'], 'weight': 3}, 'Exchange Deed': {'keywords': ['exchange deed'], 'regex': ['\\bexchange\\ deed\\b'], 'weight': 3}, 'Partition Deed': {'keywords': ['partition deed'], 'regex': ['\\bpartition\\ deed\\b'], 'weight': 3}, 'Family Settlement Agreement': {'keywords': ['family settlement agreement'], 'regex': ['\\bfamily\\ settlement\\ agreement\\b'], 'weight': 3}, 'Surrender Deed': {'keywords': ['surrender deed'], 'regex': ['\\bsurrender\\ deed\\b'], 'weight': 3}, 'Rectification Deed': {'keywords': ['rectification deed'], 'regex': ['\\brectification\\ deed\\b'], 'weight': 3}, 'Cancellation Deed': {'keywords': ['cancellation deed'], 'regex': ['\\bcancellation\\ deed\\b'], 'weight': 3}, 'Revocation of Power of Attorney': {'keywords': ['revocation of power of attorney'], 'regex': ['\\brevocation\\ of\\ power\\ of\\ attorney\\b'], 'weight': 3}, 'Sub-Lease Agreement': {'keywords': ['sub-lease agreement', 'sub lease agreement'], 'regex': ['\\bsub\\-lease\\ agreement\\b'], 'weight': 3}, 'Leave and License Agreement': {'keywords': ['leave and license', 'licensor', 'licensee', 'licensed premises', 'leave and license agreement'], 'regex': ['\\bleave\\s+and\\s+licen[sc]e\\b'], 'weight': 5}, 'Rent Control Act Registration': {'keywords': ['rent control act registration'], 'regex': ['\\brent\\ control\\ act\\ registration\\b'], 'weight': 3}, 'Paying Guest Agreement': {'keywords': ['paying guest agreement'], 'regex': ['\\bpaying\\ guest\\ agreement\\b'], 'weight': 3}, 'Hostel Accommodation Allotment Letter': {'keywords': ['hostel accommodation allotment letter'], 'regex': ['\\bhostel\\ accommodation\\ allotment\\ letter\\b'], 'weight': 3}, 'Arms License': {'keywords': ['arms license'], 'regex': ['\\barms\\ license\\b'], 'weight': 3}, 'Liquor Permit': {'keywords': ['liquor permit'], 'regex': ['\\bliquor\\ permit\\b'], 'weight': 3}, 'Broadcast License': {'keywords': ['broadcast license'], 'regex': ['\\bbroadcast\\ license\\b'], 'weight': 3}, 'Amateur Radio License': {'keywords': ['amateur radio license'], 'regex': ['\\bamateur\\ radio\\ license\\b'], 'weight': 3}, 'Drone Registration Certificate': {'keywords': ['drone registration certificate'], 'regex': ['\\bdrone\\ registration\\ certificate\\b'], 'weight': 3}, 'Pilot License': {'keywords': ['pilot license'], 'regex': ['\\bpilot\\ license\\b'], 'weight': 3}, 'Seafarer Identification Document': {'keywords': ['seafarer identification document'], 'regex': ['\\bseafarer\\ identification\\ document\\b'], 'weight': 3}, 'Merchant Navy Continuous Discharge Certificate': {'keywords': ['merchant navy continuous discharge certificate'], 'regex': ['\\bmerchant\\ navy\\ continuous\\ discharge\\ certificate\\b'], 'weight': 3}, 'Emigration Check Required Document': {'keywords': ['emigration check required document'], 'regex': ['\\bemigration\\ check\\ required\\ document\\b'], 'weight': 3}, 'Emigration Clearance Document': {'keywords': ['emigration clearance document'], 'regex': ['\\bemigration\\ clearance\\ document\\b'], 'weight': 3}, 'Pravasi Bharatiya Bima Yojana Policy': {'keywords': ['pravasi bharatiya bima yojana policy'], 'regex': ['\\bpravasi\\ bharatiya\\ bima\\ yojana\\ policy\\b'], 'weight': 3}, 'Yellow Fever Vaccination Certificate': {'keywords': ['yellow fever vaccination certificate'], 'regex': ['\\byellow\\ fever\\ vaccination\\ certificate\\b'], 'weight': 3}, 'Polio Vaccination Certificate': {'keywords': ['polio vaccination certificate'], 'regex': ['\\bpolio\\ vaccination\\ certificate\\b'], 'weight': 3}, 'International Certificate of Vaccination': {'keywords': ['international certificate of vaccination'], 'regex': ['\\binternational\\ certificate\\ of\\ vaccination\\b'], 'weight': 3}, 'Export Promotion Capital Goods Authorization': {'keywords': ['export promotion capital goods authorization'], 'regex': ['\\bexport\\ promotion\\ capital\\ goods\\ authorization\\b'], 'weight': 3}, 'Advance Authorization Certificate': {'keywords': ['advance authorization certificate'], 'regex': ['\\badvance\\ authorization\\ certificate\\b'], 'weight': 3}, 'Duty Free Import Authorization': {'keywords': ['duty free import authorization'], 'regex': ['\\bduty\\ free\\ import\\ authorization\\b'], 'weight': 3}, 'Certificate of Origin': {'keywords': ['certificate of origin'], 'regex': ['\\bcertificate\\ of\\ origin\\b'], 'weight': 3}, 'Phytosanitary Certificate': {'keywords': ['phytosanitary certificate'], 'regex': ['\\bphytosanitary\\ certificate\\b'], 'weight': 3}, 'Health Certificate for Export': {'keywords': ['health certificate for export'], 'regex': ['\\bhealth\\ certificate\\ for\\ export\\b'], 'weight': 3}, 'Directorate General of Foreign Trade Certificate': {'keywords': ['directorate general of foreign trade certificate'], 'regex': ['\\bdirectorate\\ general\\ of\\ foreign\\ trade\\ certificate\\b'], 'weight': 3}, 'Registration Cum Membership Certificate': {'keywords': ['registration cum membership certificate'], 'regex': ['\\bregistration\\ cum\\ membership\\ certificate\\b'], 'weight': 3}, 'ISO Certification Document': {'keywords': ['iso certification document'], 'regex': ['\\biso\\ certification\\ document\\b'], 'weight': 3}, 'BIS Hallmark Certificate': {'keywords': ['bis hallmark certificate'], 'regex': ['\\bbis\\ hallmark\\ certificate\\b'], 'weight': 3}, 'Agmark Certificate': {'keywords': ['agmark certificate'], 'regex': ['\\bagmark\\ certificate\\b'], 'weight': 3}, 'ISI Mark Certificate': {'keywords': ['isi mark certificate'], 'regex': ['\\bisi\\ mark\\ certificate\\b'], 'weight': 3}, 'Trademark Registration Certificate': {'keywords': ['trademark registration certificate'], 'regex': ['\\btrademark\\ registration\\ certificate\\b'], 'weight': 3}, 'Patent Certificate': {'keywords': ['patent certificate'], 'regex': ['\\bpatent\\ certificate\\b'], 'weight': 3}, 'Copyright Registration Certificate': {'keywords': ['copyright registration certificate'], 'regex': ['\\bcopyright\\ registration\\ certificate\\b'], 'weight': 3}, 'Geographical Indication Certificate': {'keywords': ['geographical indication certificate'], 'regex': ['\\bgeographical\\ indication\\ certificate\\b'], 'weight': 3}, 'Design Registration Certificate': {'keywords': ['design registration certificate'], 'regex': ['\\bdesign\\ registration\\ certificate\\b'], 'weight': 3}, 'Khadi Mark Certificate': {'keywords': ['khadi mark certificate'], 'regex': ['\\bkhadi\\ mark\\ certificate\\b'], 'weight': 3}, 'Handloom Mark Certificate': {'keywords': ['handloom mark certificate'], 'regex': ['\\bhandloom\\ mark\\ certificate\\b'], 'weight': 3}, 'Silk Mark Certificate': {'keywords': ['silk mark certificate'], 'regex': ['\\bsilk\\ mark\\ certificate\\b'], 'weight': 3}, 'Trademark Search Report': {'keywords': ['trademark search report'], 'regex': ['\\btrademark\\ search\\ report\\b'], 'weight': 3}, 'Copyright Assignment Deed': {'keywords': ['copyright assignment deed'], 'regex': ['\\bcopyright\\ assignment\\ deed\\b'], 'weight': 3}, 'Patent Licensing Agreement': {'keywords': ['patent licensing agreement'], 'regex': ['\\bpatent\\ licensing\\ agreement\\b'], 'weight': 3}, 'Franchise Agreement': {'keywords': ['franchise agreement'], 'regex': ['\\bfranchise\\ agreement\\b'], 'weight': 3}, 'Professional Tax Enrolment Certificate': {'keywords': ['professional tax enrolment certificate'], 'regex': ['\\bprofessional\\ tax\\ enrolment\\ certificate\\b'], 'weight': 3}, 'Professional Tax Registration Certificate': {'keywords': ['professional tax registration certificate'], 'regex': ['\\bprofessional\\ tax\\ registration\\ certificate\\b'], 'weight': 3}, 'Municipal Trade License': {'keywords': ['municipal trade license'], 'regex': ['\\bmunicipal\\ trade\\ license\\b'], 'weight': 3}, 'Contract Labour License': {'keywords': ['contract labour license'], 'regex': ['\\bcontract\\ labour\\ license\\b'], 'weight': 3}, 'Provident Fund Registration Certificate': {'keywords': ['provident fund registration certificate'], 'regex': ['\\bprovident\\ fund\\ registration\\ certificate\\b'], 'weight': 3}, 'ESIC Registration Certificate': {'keywords': ['esic registration certificate'], 'regex': ['\\besic\\ registration\\ certificate\\b'], 'weight': 3}, 'Factory License': {'keywords': ['factory license'], 'regex': ['\\bfactory\\ license\\b'], 'weight': 3}, 'Boiler Registration Certificate': {'keywords': ['boiler registration certificate'], 'regex': ['\\bboiler\\ registration\\ certificate\\b'], 'weight': 3}, 'Lift Inspector License': {'keywords': ['lift inspector license'], 'regex': ['\\blift\\ inspector\\ license\\b'], 'weight': 3}, 'Weighing and Measuring Instruments Stamping Certificate': {'keywords': ['weighing and measuring instruments stamping certificate'], 'regex': ['\\bweighing\\ and\\ measuring\\ instruments\\ stamping\\ certificate\\b'], 'weight': 3}, 'Entertainment Tax Registration': {'keywords': ['entertainment tax registration'], 'regex': ['\\bentertainment\\ tax\\ registration\\b'], 'weight': 3}, 'Luxury Tax Registration': {'keywords': ['luxury tax registration'], 'regex': ['\\bluxury\\ tax\\ registration\\b'], 'weight': 3}, 'Cinema License': {'keywords': ['cinema license'], 'regex': ['\\bcinema\\ license\\b'], 'weight': 3}, 'Hotel License': {'keywords': ['hotel license'], 'regex': ['\\bhotel\\ license\\b'], 'weight': 3}, 'Restaurant License': {'keywords': ['restaurant license'], 'regex': ['\\brestaurant\\ license\\b'], 'weight': 3}, 'Liquor Serving License': {'keywords': ['liquor serving license'], 'regex': ['\\bliquor\\ serving\\ license\\b'], 'weight': 3}, 'Private Security Agency Regulation Act License': {'keywords': ['private security agency regulation act license'], 'regex': ['\\bprivate\\ security\\ agency\\ regulation\\ act\\ license\\b'], 'weight': 3}, 'Telecom Regulatory Authority of India Registration': {'keywords': ['telecom regulatory authority of india registration'], 'regex': ['\\btelecom\\ regulatory\\ authority\\ of\\ india\\ registration\\b'], 'weight': 3}, 'Other Service Provider License': {'keywords': ['other service provider license'], 'regex': ['\\bother\\ service\\ provider\\ license\\b'], 'weight': 3}, 'Internet Service Provider License': {'keywords': ['internet service provider license'], 'regex': ['\\binternet\\ service\\ provider\\ license\\b'], 'weight': 3}, 'Virtual Network Operator License': {'keywords': ['virtual network operator license'], 'regex': ['\\bvirtual\\ network\\ operator\\ license\\b'], 'weight': 3}, 'Authorized Dealer License': {'keywords': ['authorized dealer license'], 'regex': ['\\bauthorized\\ dealer\\ license\\b'], 'weight': 3}, 'Money Changer License': {'keywords': ['money changer license'], 'regex': ['\\bmoney\\ changer\\ license\\b'], 'weight': 3}, 'Non-Banking Financial Company Registration Certificate': {'keywords': ['non-banking financial company registration certificate', 'non banking financial company registration certificate'], 'regex': ['\\bnon\\-banking\\ financial\\ company\\ registration\\ certificate\\b'], 'weight': 3}, 'Microfinance Institution Registration': {'keywords': ['microfinance institution registration'], 'regex': ['\\bmicrofinance\\ institution\\ registration\\b'], 'weight': 3}, 'Chit Fund Registration Certificate': {'keywords': ['chit fund registration certificate'], 'regex': ['\\bchit\\ fund\\ registration\\ certificate\\b'], 'weight': 3}, 'Nidhi Company Registration': {'keywords': ['nidhi company registration'], 'regex': ['\\bnidhi\\ company\\ registration\\b'], 'weight': 3}, 'Section 8 Company License': {'keywords': ['section 8 company license'], 'regex': ['\\bsection\\ 8\\ company\\ license\\b'], 'weight': 3}, 'NGO Darpan Registration Document': {'keywords': ['ngo darpan registration document'], 'regex': ['\\bngo\\ darpan\\ registration\\ document\\b'], 'weight': 3}, 'Foreign Contribution Regulation Act Registration': {'keywords': ['foreign contribution regulation act registration'], 'regex': ['\\bforeign\\ contribution\\ regulation\\ act\\ registration\\b'], 'weight': 3}, 'Society Registration Certificate': {'keywords': ['society registration certificate'], 'regex': ['\\bsociety\\ registration\\ certificate\\b'], 'weight': 3}, 'Trust Registration Certificate': {'keywords': ['trust registration certificate'], 'regex': ['\\btrust\\ registration\\ certificate\\b'], 'weight': 3}, 'Section 12A Registration Certificate': {'keywords': ['section 12a registration certificate'], 'regex': ['\\bsection\\ 12a\\ registration\\ certificate\\b'], 'weight': 3}, 'Section 80G Registration Certificate': {'keywords': ['section 80g registration certificate'], 'regex': ['\\bsection\\ 80g\\ registration\\ certificate\\b'], 'weight': 3}, 'Corporate Social Responsibility Project Registration': {'keywords': ['corporate social responsibility project registration'], 'regex': ['\\bcorporate\\ social\\ responsibility\\ project\\ registration\\b'], 'weight': 3}, 'Securities and Exchange Board of India Registration Certificate': {'keywords': ['securities and exchange board of india registration certificate'], 'regex': ['\\bsecurities\\ and\\ exchange\\ board\\ of\\ india\\ registration\\ certificate\\b'], 'weight': 3}, 'Stock Broker License': {'keywords': ['stock broker license'], 'regex': ['\\bstock\\ broker\\ license\\b'], 'weight': 3}, 'Depository Participant License': {'keywords': ['depository participant license'], 'regex': ['\\bdepository\\ participant\\ license\\b'], 'weight': 3}, 'Portfolio Manager Registration': {'keywords': ['portfolio manager registration'], 'regex': ['\\bportfolio\\ manager\\ registration\\b'], 'weight': 3}, 'Investment Adviser Registration': {'keywords': ['investment adviser registration'], 'regex': ['\\binvestment\\ adviser\\ registration\\b'], 'weight': 3}, 'Mutual Fund Distributor Certificate': {'keywords': ['mutual fund distributor certificate'], 'regex': ['\\bmutual\\ fund\\ distributor\\ certificate\\b'], 'weight': 3}, 'Insurance Regulatory and Development Authority of India License': {'keywords': ['insurance regulatory and development authority of india license'], 'regex': ['\\binsurance\\ regulatory\\ and\\ development\\ authority\\ of\\ india\\ license\\b'], 'weight': 3}, 'Insurance Agent License': {'keywords': ['insurance agent license'], 'regex': ['\\binsurance\\ agent\\ license\\b'], 'weight': 3}, 'Surveyor and Loss Assessor License': {'keywords': ['surveyor and loss assessor license'], 'regex': ['\\bsurveyor\\ and\\ loss\\ assessor\\ license\\b'], 'weight': 3}, 'Third Party Administrator License': {'keywords': ['third party administrator license'], 'regex': ['\\bthird\\ party\\ administrator\\ license\\b'], 'weight': 3}, 'Custom House Agent License': {'keywords': ['custom house agent license'], 'regex': ['\\bcustom\\ house\\ agent\\ license\\b'], 'weight': 3}, 'Freight Forwarder Registration': {'keywords': ['freight forwarder registration'], 'regex': ['\\bfreight\\ forwarder\\ registration\\b'], 'weight': 3}, 'Multimodal Transport Operator Registration': {'keywords': ['multimodal transport operator registration'], 'regex': ['\\bmultimodal\\ transport\\ operator\\ registration\\b'], 'weight': 3}, 'Port Trust Registration Certificate': {'keywords': ['port trust registration certificate'], 'regex': ['\\bport\\ trust\\ registration\\ certificate\\b'], 'weight': 3}, 'Dock Entry Permit': {'keywords': ['dock entry permit'], 'regex': ['\\bdock\\ entry\\ permit\\b'], 'weight': 3}, 'Airport Entry Permit': {'keywords': ['airport entry permit'], 'regex': ['\\bairport\\ entry\\ permit\\b'], 'weight': 3}, 'Bureau of Civil Aviation Security Clearance': {'keywords': ['bureau of civil aviation security clearance'], 'regex': ['\\bbureau\\ of\\ civil\\ aviation\\ security\\ clearance\\b'], 'weight': 3}, 'Transit Way Bill': {'keywords': ['transit way bill'], 'regex': ['\\btransit\\ way\\ bill\\b'], 'weight': 3}, 'Lorry Receipt': {'keywords': ['lorry receipt'], 'regex': ['\\blorry\\ receipt\\b'], 'weight': 3}, 'Goods Receipt Note': {'keywords': ['goods receipt note'], 'regex': ['\\bgoods\\ receipt\\ note\\b'], 'weight': 3}, 'Delivery Challan': {'keywords': ['delivery challan'], 'regex': ['\\bdelivery\\ challan\\b'], 'weight': 3}, 'Purchase Order': {'keywords': ['purchase order'], 'regex': ['\\bpurchase\\ order\\b'], 'weight': 3}, 'Proforma Invoice': {'keywords': ['proforma invoice'], 'regex': ['\\bproforma\\ invoice\\b'], 'weight': 3}, 'Commercial Invoice': {'keywords': ['commercial invoice'], 'regex': ['\\bcommercial\\ invoice\\b'], 'weight': 3}, 'Debit Note': {'keywords': ['debit note'], 'regex': ['\\bdebit\\ note\\b'], 'weight': 3}, 'Credit Note': {'keywords': ['credit note'], 'regex': ['\\bcredit\\ note\\b'], 'weight': 3}, 'Receipt Voucher': {'keywords': ['receipt voucher'], 'regex': ['\\breceipt\\ voucher\\b'], 'weight': 3}, 'Payment Voucher': {'keywords': ['payment voucher'], 'regex': ['\\bpayment\\ voucher\\b'], 'weight': 3}, 'Journal Voucher': {'keywords': ['journal voucher'], 'regex': ['\\bjournal\\ voucher\\b'], 'weight': 3}, 'Petty Cash Voucher': {'keywords': ['petty cash voucher'], 'regex': ['\\bpetty\\ cash\\ voucher\\b'], 'weight': 3}, 'Boarding Pass': {'keywords': ['boarding pass'], 'regex': ['\\bboarding\\ pass\\b'], 'weight': 3}, 'Flight Ticket': {'keywords': ['flight ticket'], 'regex': ['\\bflight\\ ticket\\b'], 'weight': 3}, 'Train Ticket': {'keywords': ['train ticket'], 'regex': ['\\btrain\\ ticket\\b'], 'weight': 3}, 'Bus Ticket': {'keywords': ['bus ticket'], 'regex': ['\\bbus\\ ticket\\b'], 'weight': 3}, 'Hotel Booking Confirmation': {'keywords': ['hotel booking confirmation'], 'regex': ['\\bhotel\\ booking\\ confirmation\\b'], 'weight': 3}, 'Forex Purchase Receipt': {'keywords': ['forex purchase receipt'], 'regex': ['\\bforex\\ purchase\\ receipt\\b'], 'weight': 3}, 'Customs Declaration Form': {'keywords': ['customs declaration form'], 'regex': ['\\bcustoms\\ declaration\\ form\\b'], 'weight': 3}, 'Police Verification Report': {'keywords': ['police verification report'], 'regex': ['\\bpolice\\ verification\\ report\\b'], 'weight': 3}, 'Background Verification Report': {'keywords': ['background verification report'], 'regex': ['\\bbackground\\ verification\\ report\\b'], 'weight': 3}, 'Credit Reference Letter': {'keywords': ['credit reference letter'], 'regex': ['\\bcredit\\ reference\\ letter\\b'], 'weight': 3}, 'Income Proof Document': {'keywords': ['income proof document'], 'regex': ['\\bincome\\ proof\\ document\\b'], 'weight': 3}, 'Address Proof Document': {'keywords': ['address proof document'], 'regex': ['\\baddress\\ proof\\ document\\b'], 'weight': 3}, 'Identity Proof Document': {'keywords': ['identity proof document'], 'regex': ['\\bidentity\\ proof\\ document\\b'], 'weight': 3}, 'Age Proof Document': {'keywords': ['age proof document'], 'regex': ['\\bage\\ proof\\ document\\b'], 'weight': 3}, 'Relationship Proof Document': {'keywords': ['relationship proof document'], 'regex': ['\\brelationship\\ proof\\ document\\b'], 'weight': 3}, 'Survival Certificate': {'keywords': ['survival certificate'], 'regex': ['\\bsurvival\\ certificate\\b'], 'weight': 3}, 'Life Certificate': {'keywords': ['life certificate'], 'regex': ['\\blife\\ certificate\\b'], 'weight': 3}, 'Unmarried Certificate': {'keywords': ['unmarried certificate'], 'regex': ['\\bunmarried\\ certificate\\b'], 'weight': 3}, 'Bachelorhood Certificate': {'keywords': ['bachelorhood certificate'], 'regex': ['\\bbachelorhood\\ certificate\\b'], 'weight': 3}, 'Trade Test Certificate': {'keywords': ['trade test certificate'], 'regex': ['\\btrade\\ test\\ certificate\\b'], 'weight': 3}, 'Proficiency Certificate': {'keywords': ['proficiency certificate'], 'regex': ['\\bproficiency\\ certificate\\b'], 'weight': 3}, 'TPA ID Card': {'keywords': ['tpa id card'], 'regex': ['\\btpa\\ id\\ card\\b'], 'weight': 3}, 'Cashless Pre-Authorization Form': {'keywords': ['cashless pre-authorization form', 'cashless pre authorization form'], 'regex': ['\\bcashless\\ pre\\-authorization\\ form\\b'], 'weight': 3}, 'Cashless Approval Letter': {'keywords': ['cashless approval letter'], 'regex': ['\\bcashless\\ approval\\ letter\\b'], 'weight': 3}, 'Cashless Denial Letter': {'keywords': ['cashless denial letter'], 'regex': ['\\bcashless\\ denial\\ letter\\b'], 'weight': 3}, 'Claim Settlement Letter': {'keywords': ['claim settlement letter'], 'regex': ['\\bclaim\\ settlement\\ letter\\b'], 'weight': 3}, 'Claim Denial Letter': {'keywords': ['claim denial letter'], 'regex': ['\\bclaim\\ denial\\ letter\\b'], 'weight': 3}, 'TPA Query Letter': {'keywords': ['tpa query letter'], 'regex': ['\\btpa\\ query\\ letter\\b'], 'weight': 3}, 'Explanation of Benefits': {'keywords': ['explanation of benefits'], 'regex': ['\\bexplanation\\ of\\ benefits\\b'], 'weight': 3}, 'Detailed Hospital Bill': {'keywords': ['detailed hospital bill'], 'regex': ['\\bdetailed\\ hospital\\ bill\\b'], 'weight': 3}, 'Final Hospital Bill': {'keywords': ['final hospital bill'], 'regex': ['\\bfinal\\ hospital\\ bill\\b'], 'weight': 3}, 'Breakup of Hospital Bill': {'keywords': ['breakup of hospital bill'], 'regex': ['\\bbreakup\\ of\\ hospital\\ bill\\b'], 'weight': 3}, 'Implant Invoice': {'keywords': ['implant invoice'], 'regex': ['\\bimplant\\ invoice\\b'], 'weight': 3}, 'Surgeon Certificate': {'keywords': ['surgeon certificate'], 'regex': ['\\bsurgeon\\ certificate\\b'], 'weight': 3}, 'Treating Doctor Certificate': {'keywords': ['treating doctor certificate'], 'regex': ['\\btreating\\ doctor\\ certificate\\b'], 'weight': 3}}

# Legacy aliases for robust backward compatibility in local heuristics & tests
CATEGORY_ALIASES = {
    "pan card": "Permanent Account Number Card",
    "voter id card": "Voter Identity Card",
    "driving licence": "Driving License",
    "salary slip / payslip": "Employee Salary Slip",
    "form 16 / tds certificate": "Form 16",
    "form 26as / tax statement": "Form 26AS",
    "rental / lease agreement": "Rent Agreement",
    "epf / provident fund (form 13 / uan)": "PF Transfer Claim Form",
    "bank statement": "Savings Account Statement",
    "medical diagnostic / lab report": "Diagnostic Laboratory Report",
}

def extract_dates(text):
    """Extract dates from text in Indian formats (DD/MM/YYYY, DD-Mon-YYYY, AY 20XX-YY, etc.)."""
    dates = []
    
    # 1. Assessment / Financial Year: e.g. AY 2024-25 or FY 2023-24
    ay_match = re.search(r"\b(AY|FY)\s*[-:]?\s*(20\d{2}[-–]\d{2,4})\b", text, re.IGNORECASE)
    if ay_match:
        dates.append(f"{ay_match.group(1).upper()}_{ay_match.group(2).replace('–', '-')}")
        
    # 2. Written ordinal date: e.g. 1st day of October 2024, 15th August 2024
    ord_match = re.search(
        r"\b(\d{1,2})(?:st|nd|rd|th)?\s+(?:day\s+of\s+)?(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\s+(20\d{2}|19\d{2})\b",
        text, re.IGNORECASE
    )
    if ord_match:
        d, m, y = ord_match.groups()
        months = {'jan':1,'feb':2,'mar':3,'apr':4,'may':5,'jun':6,'jul':7,'aug':8,'sep':9,'oct':10,'nov':11,'dec':12}
        m_num = months.get(m[:3].lower(), 1)
        dates.append(f"{y}-{m_num:02d}-{int(d):02d}")
        
    # 3. Standard DD/MM/YYYY or DD-MM-YYYY
    std_dates = re.findall(r"\b(\d{1,2})[/.-](\d{1,2})[/.-](20\d{2}|19\d{2})\b", text)
    for d, m, y in std_dates[:3]:
        dates.append(f"{y}-{int(m):02d}-{int(d):02d}")
        
    # 4. Month Year: e.g. Oct 2024, October 2024
    month_year = re.findall(r"\b(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\s+(20\d{2})\b", text, re.IGNORECASE)
    for m, y in month_year[:2]:
        dates.append(f"{m[:3].capitalize()}_{y}")
        
    return dates

def deduce_category(text, original_name="", return_details=False):
    """Categorize document based strictly on content metadata text (filename is NEVER evaluated).
    When multiple categories match, the category with the maximum number of matched identifiers wins."""
    content = (text or "").strip()
    if not content:
        if return_details:
            return "Other Document", 0, {"keywords": [], "patterns": [], "identifiers": [], "matched_count": 0}
        return "Other Document", 0
        
    lower_text = content.lower()
    normalized = re.sub(r"[\W_]+", " ", lower_text)
    scores = {}
    evidence_breakdown = {}
    
    for category, rule in TAXONOMY_RULES.items():
        matched_identifiers = []
        for kw in rule.get("keywords", []):
            if kw in lower_text or kw in normalized:
                matched_identifiers.append(kw)
        for pattern in rule.get("regex", []):
            if re.search(pattern, content, re.IGNORECASE) or re.search(pattern, normalized, re.IGNORECASE):
                matched_identifiers.append(pattern)
                
        if matched_identifiers:
            matched_count = len(matched_identifiers)
            total_specificity = sum(len(m) for m in matched_identifiers)
            scores[category] = (matched_count, total_specificity, rule.get("weight", 3))
            evidence_breakdown[category] = {
                "keywords": [k for k in matched_identifiers if not k.startswith("\\b") and not k.startswith("r\"")],
                "patterns": [p for p in matched_identifiers if p.startswith("\\b") or p.startswith("r\"")],
                "identifiers": matched_identifiers,
                "matched_count": matched_count,
                "score": matched_count
            }
            
    if not scores:
        if return_details:
            return "Other Document", 0, {"keywords": [], "patterns": [], "identifiers": [], "matched_count": 0}
        return "Other Document", 0
        
    # The category with the MAXIMUM number of matched identifiers wins
    best_category = max(scores.items(), key=lambda x: (x[1][0], x[1][2], x[1][1]))
    details = evidence_breakdown.get(best_category[0], {"keywords": [], "patterns": [], "identifiers": [], "score": best_category[1][0]})
    
    if return_details:
        return best_category[0], best_category[1][0], details
    return best_category[0], best_category[1][0]

CATEGORY_CODES = {
    'Identity': 'IDN',
    'Education': 'EDU',
    'Medical': 'MED',
    'Finance': 'FIN',
    'Work': 'WRK',
    'Property': 'PRO',
    'Business': 'BIZ',
    'Legal': 'LAW',
    'Transport': 'TPT',
    'Travel': 'TRV',
    'Insurance': 'INS',
    'Utilities': 'UTL',
    'Agriculture': 'AGR'
}

def resolve_category_code(category: str) -> str:
    if not category:
        return 'OTH'
    c_clean = str(category).strip()
    if c_clean in CATEGORY_CODES:
        return CATEGORY_CODES[c_clean]
    for cat, code in CATEGORY_CODES.items():
        if cat.lower() == c_clean.lower():
            return code
    low = c_clean.lower()
    if any(k in low for k in ['ident', 'aadhaar', 'pan', 'passport', 'voter', 'permanent account', 'ration', 'citizenship']):
        return 'IDN'
    if any(k in low for k in ['educat', 'marksheet', 'degree', 'school', 'college', 'transcript', 'diploma']):
        return 'EDU'
    if any(k in low for k in ['medic', 'health', 'hosp', 'doctor', 'patient', 'lab', 'patholog', 'prescription', 'diagnostic']):
        return 'MED'
    if any(k in low for k in ['finan', 'bank', 'tax', 'income', 'salary', 'loan', 'invest', 'saving', 'account', 'statement', 'passbook', 'credit', 'debit', 'cheque', 'demat', 'mutual fund', 'form 16', 'form 26as', 'itr']):
        return 'FIN'
    if any(k in low for k in ['work', 'employ', 'job', 'offer', 'reliev', 'apprais', 'provident', 'epf', 'pf', 'gratuity', 'pension', 'wage']):
        return 'WRK'
    if any(k in low for k in ['prop', 'land', 'rent', 'lease', 'deed', 'flat', 'house', 'building', 'khatauni', 'khasra', 'mutation', 'patta']):
        return 'PRO'
    if any(k in low for k in ['busin', 'gst', 'trade', 'tender', 'incorporat', 'comp', 'msme', 'udyam']):
        return 'BIZ'
    if any(k in low for k in ['law', 'legal', 'court', 'affidavit', 'notar', 'notice', 'agreement', 'contract']):
        return 'LAW'
    if any(k in low for k in ['transport', 'vehic', 'rc', 'driving', 'toll', 'permit', 'fastag', 'challan']):
        return 'TPT'
    if any(k in low for k in ['travel', 'ticket', 'flight', 'train', 'boarding', 'visa', 'hotel']):
        return 'TRV'
    if any(k in low for k in ['insur', 'policy', 'claim', 'premium']):
        return 'INS'
    if any(k in low for k in ['utilit', 'bill', 'electric', 'water', 'gas', 'broadband', 'telecom', 'phone']):
        return 'UTL'
    if any(k in low for k in ['agri', 'kisan', 'crop', 'soil']):
        return 'AGR'
    return 'OTH'

MONTH_NAMES = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
MONTH_LOOKUP = {
    'jan': 0, 'january': 0, 'feb': 1, 'february': 1, 'mar': 2, 'march': 2,
    'apr': 3, 'april': 3, 'may': 4, 'jun': 5, 'june': 5, 'jul': 6, 'july': 6,
    'aug': 7, 'august': 7, 'sep': 8, 'sept': 8, 'september': 8, 'oct': 9, 'october': 9,
    'nov': 10, 'november': 10, 'dec': 11, 'december': 11
}

def format_dd_mmm_yy(raw_date: str) -> str:
    if raw_date:
        s = str(raw_date).strip()
        # 1. YYYY-MM-DD
        m = re.search(r'\b(20\d{2})[-/.](\d{1,2})[-/.](\d{1,2})\b', s)
        if m:
            y = int(m.group(1)) % 100
            mo = int(m.group(2)) - 1
            d = int(m.group(3))
            if 0 <= mo <= 11 and 1 <= d <= 31:
                return f"[{d:02d},{MONTH_NAMES[mo]},{y:02d}]"

        # 2. DD-MM-YYYY or DD/MM/YY
        m = re.search(r'\b(\d{1,2})[-/.](\d{1,2})[-/.](20\d{2}|\d{2})\b', s)
        if m:
            d = int(m.group(1))
            mo = int(m.group(2)) - 1
            y = int(m.group(3))
            if y > 1900:
                y %= 100
            if 0 <= mo <= 11 and 1 <= d <= 31:
                return f"[{d:02d},{MONTH_NAMES[mo]},{y:02d}]"

        # 3. DD-Mon-YYYY or DD Mon YYYY or DDMonYY
        m = re.search(r'\b(\d{1,2})[-/\s]*([a-zA-Z]{3,})[-/\s]*(20\d{2}|\d{2})\b', s)
        if m:
            d = int(m.group(1))
            m_str = m.group(2).lower()
            y = int(m.group(3))
            if y > 1900:
                y %= 100
            mo = MONTH_LOOKUP.get(m_str) or MONTH_LOOKUP.get(m_str[:3])
            if mo is not None and 1 <= d <= 31:
                return f"[{d:02d},{MONTH_NAMES[mo]},{y:02d}]"

        # 4. Mon DD, YYYY
        m = re.search(r'\b([a-zA-Z]{3,})[-/\s]+(\d{1,2})[-/\s,\'"]+(20\d{2}|\d{2})\b', s)
        if m:
            m_str = m.group(1).lower()
            d = int(m.group(2))
            y = int(m.group(3))
            if y > 1900:
                y %= 100
            mo = MONTH_LOOKUP.get(m_str) or MONTH_LOOKUP.get(m_str[:3])
            if mo is not None and 1 <= d <= 31:
                return f"[{d:02d},{MONTH_NAMES[mo]},{y:02d}]"

    now = datetime.now()
    d = now.day
    mo = now.month - 1
    y = now.year % 100
    return f"[{d:02d},{MONTH_NAMES[mo]},{y:02d}]"

PHRASE_ABBREVIATIONS = {
    'permanent account number card': 'PANCard',
    'permanent account number': 'PANCard',
    'pan card': 'PANCard',
    'aadhaar card': 'AadhaarCard',
    'aadhar card': 'AadhaarCard',
    'voter identity card': 'VoterID',
    'voter id card': 'VoterID',
    'driving license': 'DrivingLic',
    'driving licence': 'DrivingLic',
    'ration card': 'RationCard',
    'income tax return verification form': 'ITRVerification',
    'income tax return': 'ITR',
    'income tax form 16': 'IncomeTaxForm16',
    'form 16': 'Form16',
    'form 16a': 'Form16A',
    'form 26as': 'Form26AS',
    'hospital discharge summary': 'DischSumm',
    'diagnostic laboratory report': 'DiagLabRpt',
    'blood test report': 'BloodTestRpt',
    'pathology report': 'PathRpt',
    'medical prescription': 'MedicalRx',
    'builder-buyer agreement': 'BuilderBuyerAgrmt',
    'rent agreement': 'RentAgrmt',
    'rental agreement': 'RentAgrmt',
    'sale deed': 'SaleDeed',
    'lease deed': 'LeaseDeed',
    'electricity bill': 'ElecBill',
    'water bill': 'WaterBill',
    'piped gas bill': 'GasBill',
    'class 10 marksheet': 'Class10MrkSht',
    'class 12 marksheet': 'Class12MrkSht',
    'school leaving certificate': 'SchlLvgCert',
    'birth certificate': 'BirthCert',
    'death certificate': 'DeathCert',
    'marriage certificate': 'MarriageCert',
    'caste certificate': 'CasteCert',
    'domicile certificate': 'DomicileCert',
    'transfer certificate': 'TransferCert',
    'migration certificate': 'MigrationCert',
    'character certificate': 'CharacterCert',
    'bonafide certificate': 'BonafideCert',
    'degree certificate': 'DegreeCert',
    'provisional degree certificate': 'ProvDegreeCert',
    'health insurance policy': 'HealthInsPolicy',
    'life insurance policy': 'LifeInsPolicy',
    'motor vehicle insurance policy': 'MotorInsPolicy',
    'vehicle registration certificate': 'VehicleRC',
    'pollution under control certificate': 'PollutionPUC'
}

WORD_ABBREVIATIONS = {
    'certificate': 'Cert', 'certificates': 'Certs',
    'agreement': 'Agrmt', 'agreements': 'Agrmts',
    'statement': 'Stmt', 'statements': 'Stmts',
    'registration': 'Reg', 'application': 'Appln',
    'declaration': 'Decl', 'marksheet': 'MrkSht',
    'provisional': 'Prov', 'permanent': 'Perm',
    'account': 'Acct', 'number': 'No',
    'verification': 'Verif', 'department': 'Dept',
    'authority': 'Auth', 'transfer': 'Trfr',
    'migration': 'Migr', 'character': 'Char',
    'examination': 'Exam', 'secondary': 'Sec',
    'higher': 'Hgr', 'undergraduate': 'UG',
    'postgraduate': 'PG', 'degree': 'Deg',
    'school': 'Schl', 'leaving': 'Lvg',
    'semester': 'Sem', 'scorecard': 'Scorecard',
    'confirmation': 'Conf', 'allotment': 'Allot',
    'receipt': 'Rcpt', 'receipts': 'Rcpts',
    'submission': 'Subm', 'engineering': 'Engg',
    'diploma': 'Dipl', 'industrial': 'Ind',
    'training': 'Trng', 'institute': 'Inst',
    'national': 'Natl', 'development': 'Dev',
    'corporation': 'Corp', 'apprenticeship': 'Appr',
    'internship': 'Intern', 'completion': 'Compl',
    'fellowship': 'Fellow', 'scholarship': 'Schol',
    'sanction': 'Sanc', 'research': 'Rsch',
    'proficiency': 'Prof', 'disability': 'Disab',
    'government': 'Govt', 'health': 'Hlth',
    'scheme': 'Schm', 'employees': 'Emp',
    'employee': 'Emp', 'medical': 'Med',
    'fitness': 'Fit', 'hospital': 'Hosp',
    'discharge': 'Disch', 'summary': 'Summ',
    'diagnostic': 'Diag', 'laboratory': 'Lab',
    'prescription': 'Rx', 'vaccination': 'Vacc',
    'report': 'Rpt', 'reports': 'Rpts',
    'pathology': 'Path', 'treatment': 'Trtmnt',
    'deduction': 'Deduc', 'collection': 'Coll',
    'passbook': 'Passbk', 'recurring': 'Recur',
    'consolidated': 'Consol', 'provident': 'PF',
    'pension': 'Pens', 'payment': 'Pymt',
    'savings': 'Sav', 'saving': 'Sav',
    'current': 'Curr', 'credit': 'Credit',
    'card': 'Card', 'universal': 'Univ',
    'withdrawal': 'Wdrwl', 'appointment': 'Appt',
    'relieving': 'Reliev', 'experience': 'Exp',
    'salary': 'Sal', 'slip': 'Slip',
    'appraisal': 'Appr', 'increment': 'Incr',
    'contract': 'Cntrct', 'settlement': 'Sttlmnt',
    'identification': 'ID', 'commercial': 'Comm',
    'residential': 'Res', 'mutation': 'Mut',
    'property': 'Prop', 'building': 'Bldg',
    'approval': 'Apprv', 'occupancy': 'Occup',
    'insurance': 'Ins', 'premium': 'Prem',
    'electricity': 'Elec', 'telephone': 'Phone',
    'broadband': 'BB', 'internet': 'Net',
    'mobile': 'Mob', 'municipal': 'Muni',
    'pollution': 'Poll', 'driving': 'Drive',
    'license': 'Lic', 'licence': 'Lic',
    'vehicle': 'Veh', 'incorporation': 'Incorp',
    'association': 'Assn', 'limited': 'Ltd',
    'clearance': 'Clr', 'invoice': 'Inv',
    'voucher': 'Voucher', 'booking': 'Book'
}

def abbreviate_doc_type(doc_type: str, max_len: int = 24) -> str:
    if not doc_type or not str(doc_type).strip():
        return 'Document'[:max_len]
    clean = str(doc_type).strip()
    lower = clean.lower()
    if lower in PHRASE_ABBREVIATIONS:
        return PHRASE_ABBREVIATIONS[lower][:max_len]

    words = [w for w in re.split(r'[\s_\-]+', clean) if w]
    pascal_parts = []
    for w in words:
        w_low = w.lower()
        if w_low in WORD_ABBREVIATIONS:
            pascal_parts.append(WORD_ABBREVIATIONS[w_low])
        else:
            cleaned = re.sub(r'[^a-zA-Z0-9]', '', w)
            if cleaned:
                pascal_parts.append(cleaned[0].upper() + cleaned[1:])
    result = "".join(pascal_parts) or 'Document'
    return result[:max_len]

def clean_pascal_case(s: str, max_len: int = 20) -> str:
    if not s or not isinstance(s, str):
        return ""
    clean = re.sub(r'[_\-.]+', ' ', s)
    clean = re.sub(r'[^a-zA-Z0-9\s]', '', clean)
    words = [w for w in clean.split() if w]
    if not words:
        return ""
    res = "".join(w[0].upper() + w[1:].lower() for w in words)
    return res[:max_len]

KNOWN_HOSPITALS = [
    ([r'max'], 'Max'),
    ([r'apollo', r'apolo'], 'Apollo'),
    ([r'ganga\s*ram'], 'GangaRam'),
    ([r'jaypee'], 'Jaypee'),
    ([r'fortis'], 'Fortis'),
    ([r'medanta'], 'Medanta'),
    ([r'aiims'], 'AIIMS'),
    ([r'manipal'], 'Manipal'),
    ([r'narayana'], 'Narayana'),
    ([r'columbia\s*asia'], 'ColumbiaAsia'),
    ([r'artemis'], 'Artemis'),
    ([r'kims'], 'KIMS'),
    ([r'care\s*hosp'], 'Care'),
    ([r'hinduja'], 'Hinduja'),
    ([r'kokilaben'], 'Kokilaben'),
]

def resolve_short_hospital(hospital_raw: str = '', text: str = '') -> str:
    combined = f"{hospital_raw or ''} {text or ''}"
    for patterns, short in KNOWN_HOSPITALS:
        if any(re.search(p, combined, re.IGNORECASE) for p in patterns):
            return short
    if hospital_raw:
        cleaned = clean_pascal_case(hospital_raw, 12)
        if cleaned:
            return cleaned
    return "Hospital"

DOCTOR_CREDENTIALS = {'rx', 'md', 'mbbs', 'ms', 'frcs', 'bams', 'bhms', 'dnb', 'dm', 'mch', 'consultant', 'physician', 'surgeon'}
PATIENT_STOPWORDS = {'age', 'aged', 'years', 'yr', 'yrs', 'male', 'female', 'm', 'f', 'is', 'was', 'bed', 'rest', 'admitted', 'opd', 'ipd'}

def resolve_doctor_name(doctor_raw: str = '', text: str = '') -> str:
    doc_str = (doctor_raw or '').strip()
    if not doc_str and text:
        m = re.search(r'\bDr\.?\s+([A-Za-z]+(?:\s+[A-Za-z]+)?)\b', text, re.IGNORECASE)
        if m:
            doc_str = m.group(1)
    if not doc_str:
        return "DrDoctor"
    clean = re.sub(r'[^a-zA-Z0-9\s]', '', doc_str).strip()
    tokens = [t for t in clean.split() if t]
    if not tokens:
        return "DrDoctor"
    main_tokens = tokens
    if tokens[0].lower() in ('dr', 'doctor'):
        main_tokens = tokens[1:]
    if not main_tokens:
        return "DrDoctor"
    valid_tokens = [t for t in main_tokens if t.lower() not in DOCTOR_CREDENTIALS]
    if not valid_tokens:
        valid_tokens = main_tokens
    last_name = valid_tokens[-1]
    formatted_last = last_name[0].upper() + last_name[1:].lower()
    return f"Dr{formatted_last[:14]}"

def resolve_patient_name(patient_raw: str = '', text: str = '') -> str:
    p_str = (patient_raw or '').strip()
    if not p_str and text:
        m = re.search(r'\b(?:Patient|Name|Pt\.?)\s*[:\-]?\s*([A-Za-z]+(?:\s+[A-Za-z]+)?)\b', text, re.IGNORECASE)
        if m:
            candidate = m.group(1).strip()
            cand_tokens = [t.lower() for t in candidate.split()]
            if not any(t in PATIENT_STOPWORDS for t in cand_tokens):
                p_str = candidate
    if not p_str:
        return "Patient"
    tokens = [t for t in p_str.split() if t.lower() not in PATIENT_STOPWORDS]
    if not tokens:
        return "Patient"
    pascal = clean_pascal_case(" ".join(tokens), 18)
    return pascal if pascal else "Patient"

KNOWN_LABS = [
    ([r'lal\s*path', r'dr\s*lal'], 'LalPath'),
    ([r'\bsrl\b', r'agilus'], 'SRL'),
    ([r'metropolis'], 'Metropolis'),
    ([r'thyrocare'], 'Thyrocare'),
    ([r'pathkind'], 'Pathkind'),
    ([r'apollo\s*diag', r'apollo\s*clinic'], 'ApolloDiag'),
    ([r'max\s*lab'], 'MaxLab'),
    ([r'suburban'], 'Suburban'),
    ([r'vijaya'], 'Vijaya'),
    ([r'quest\s*diag'], 'Quest'),
    ([r'healthians'], 'Healthians'),
    ([r'tata\s*1mg', r'1mg'], 'Tata1mg'),
    ([r'redcliffe'], 'Redcliffe'),
]

def resolve_short_lab(lab_raw: str = '', text: str = '') -> str:
    combined = f"{lab_raw or ''} {text or ''}"
    for patterns, short in KNOWN_LABS:
        if any(re.search(p, combined, re.IGNORECASE) for p in patterns):
            return short
    if lab_raw:
        cleaned = clean_pascal_case(lab_raw, 12)
        if cleaned:
            return cleaned
    return "Lab"

KNOWN_TESTS = [
    ([r'\blft\b', r'liver\s+function', r'sgot', r'sgpt', r'bilirubin'], 'LFT'),
    ([r'\bkft\b', r'\brft\b', r'kidney\s+function', r'renal\s+function', r'creatinine'], 'KFT'),
    ([r'\bcbc\b', r'complete\s+blood', r'hemogram', r'platelet'], 'CBC'),
    ([r'\busg\b', r'ultrasound', r'ultrasonography', r'sonography'], 'USG'),
    ([r'\blipid\b', r'cholesterol', r'triglycerides'], 'Lipid'),
    ([r'\bthyroid\b', r'\btft\b', r'\btsh\b'], 'Thyroid'),
    ([r'\bhba1c\b', r'glycated', r'blood\s+sugar', r'glucose'], 'HbA1c'),
    ([r'\burine\b'], 'Urine'),
    ([r'\bmri\b'], 'MRI'),
    ([r'\bct\b', r'computed\s+tomography'], 'CT'),
    ([r'\bx[- ]?ray\b'], 'XRay'),
    ([r'\becg\b', r'\bekg\b'], 'ECG'),
    ([r'\bbiopsy\b', r'histopath'], 'Biopsy'),
    ([r'\bvit(?:amin)?\s*d\b'], 'VitD'),
    ([r'\bvit(?:amin)?\s*b12\b'], 'VitB12'),
]

def resolve_short_tests(test_raw: str = '', text: str = '', doc_type: str = '') -> str:
    combined = f"{test_raw or ''} {doc_type or ''} {text or ''}"
    matched = []
    for patterns, short in KNOWN_TESTS:
        if any(re.search(p, combined, re.IGNORECASE) for p in patterns):
            if short not in matched:
                matched.append(short)
                if len(matched) >= 3:
                    break
    if matched:
        return "_".join(matched)
    if test_raw:
        cleaned = clean_pascal_case(test_raw, 16)
        if cleaned:
            return cleaned
    return "Report"

def generate_compliant_proposed_name(category: str, document_type: str = '', issued_date: str = '', original_name: str = '', text: str = '', metadata: dict = None) -> str:
    cat_code = resolve_category_code(category)
    meta = metadata if isinstance(metadata, dict) else {}
    doc_lower = (document_type or category or '').lower()
    text_content = (text or '').strip()

    ext = '.pdf'
    if original_name and '.' in original_name:
        raw_ext = '.' + original_name.rsplit('.', 1)[-1].lower()
        if 2 <= len(raw_ext) <= 6:
            ext = raw_ext

    # 1. Doctor's Prescription
    # Special naming: <HOSPITAL NAME IN SHORT>_<Doctor's Name>_<Patient's Name>_[Date on prescription in DDMMMYY format]
    is_prescription = 'prescription' in doc_lower or 'medicalrx' in doc_lower
    has_rx_details = bool(
        meta.get('hospital_name') or meta.get('doctor_name') or meta.get('patient_name') or
        (text_content and (re.search(r'\bDr\.?\s+[A-Za-z]', text_content, re.IGNORECASE) or re.search(r'\b(?:hospital|clinic|patient)\b', text_content, re.IGNORECASE)))
    )
    if is_prescription and has_rx_details:
        hosp = resolve_short_hospital(meta.get('hospital_name', ''), text_content)
        dr = resolve_doctor_name(meta.get('doctor_name', ''), text_content)
        pt = resolve_patient_name(meta.get('patient_name', ''), text_content)
        date_val = issued_date or meta.get('issued_date') or meta.get('report_date')
        if not date_val:
            extracted = extract_dates(f"{text_content} {original_name}")
            date_val = extracted[0] if extracted else ''
        date_formatted = format_dd_mmm_yy(date_val)
        return f"{hosp}_{dr}_{pt}_{date_formatted}{ext}"

    # 2. Lab Reports
    # Special naming: <LAB_NAME>_<Various tests in short like LFT, KFT, USG, etc>_[Date of report in DDMMMYY format]
    is_lab = any(k in doc_lower for k in ('diagnostic', 'lab', 'pathology', 'blood test', 'diaglab', 'bloottest', 'pathrpt'))
    has_lab_details = bool(
        meta.get('lab_name') or meta.get('test_name') or meta.get('tests') or
        (text_content and any(any(re.search(p, text_content, re.IGNORECASE) for p in pats) for pats, _ in KNOWN_TESTS)) or
        (text_content and any(any(re.search(p, text_content, re.IGNORECASE) for p in pats) for pats, _ in KNOWN_LABS))
    )
    if is_lab and has_lab_details:
        lab = resolve_short_lab(meta.get('lab_name', ''), text_content)
        tests = resolve_short_tests(meta.get('test_name') or meta.get('tests', ''), text_content, document_type)
        date_val = issued_date or meta.get('issued_date') or meta.get('report_date')
        if not date_val:
            extracted = extract_dates(f"{text_content} {original_name}")
            date_val = extracted[0] if extracted else ''
        date_formatted = format_dd_mmm_yy(date_val)
        return f"{lab}_{tests}_{date_formatted}{ext}"

    # 3. Indian IDs in ideal format (PAN Card, Passport, Voter ID, Aadhaar, Driving License)
    # 3a. PAN Card: PAN_<PAN No>_<Person Name>_[DDMMMYY]
    is_pan = 'pan card' in doc_lower or 'permanent account number' in doc_lower or doc_lower == 'pan'
    if is_pan:
        pan_no = meta.get('pan_number') or meta.get('id_number') or ''
        if not pan_no and text_content:
            m = re.search(r'\b([A-Z]{5}[0-9]{4}[A-Z])\b', text_content)
            if m:
                pan_no = m.group(1)
        pan_clean = str(pan_no).strip().upper() if pan_no else ''
        if re.match(r'^[A-Z]{5}[0-9]{4}[A-Z]$', pan_clean):
            person_name = clean_pascal_case(meta.get('full_name') or meta.get('name') or meta.get('cardholder_name', ''), 20) or 'CardHolder'
            date_val = issued_date or meta.get('issued_date') or meta.get('date_of_birth')
            if not date_val:
                extracted = extract_dates(f"{text_content} {original_name}")
                date_val = extracted[0] if extracted else ''
            date_formatted = format_dd_mmm_yy(date_val)
            return f"PAN_{pan_clean}_{person_name}_{date_formatted}{ext}"

    # 3b. Passport: PASSPORT_<Passport no>_<Person Name>_[Valid Up To Date in DDMMMYY format]
    is_passport = 'passport' in doc_lower
    if is_passport:
        passport_no = meta.get('passport_number') or meta.get('id_number') or ''
        if not passport_no and text_content:
            m = re.search(r'\b([A-PR-WYa-pr-wy][1-9]\d{6,7})\b', text_content) or re.search(r'\b([A-Z][0-9]{7})\b', text_content)
            if m:
                passport_no = m.group(1)
        pass_clean = str(passport_no).strip().upper() if passport_no else ''
        if pass_clean and re.match(r'^[A-Z0-9]{7,9}$', pass_clean):
            person_name = clean_pascal_case(meta.get('full_name') or meta.get('name', ''), 20) or 'Holder'
            valid_up_to = meta.get('valid_up_to') or meta.get('expiry_date') or meta.get('valid_until')
            if not valid_up_to and text_content:
                m = re.search(r'(?:valid\s*(?:up\s*to|until)?|expiry\s*date|date\s*of\s*expiry)\s*[:\-]?\s*(\d{1,2}[-/.][a-zA-Z0-9]+[-/.]\d{2,4}|\d{4}[-/.]\d{1,2}[-/.]\d{1,2})', text_content, re.IGNORECASE)
                if m:
                    valid_up_to = m.group(1)
            date_val = valid_up_to or issued_date or meta.get('issued_date')
            if not date_val:
                extracted = extract_dates(f"{text_content} {original_name}")
                date_val = extracted[0] if extracted else ''
            date_formatted = format_dd_mmm_yy(date_val)
            return f"PASSPORT_{pass_clean}_{person_name}_{date_formatted}{ext}"

    # 3c. Voter ID: VOTERID_<EPIC No>_<Person Name>_[DDMMMYY]
    is_voter = 'voter' in doc_lower
    if is_voter:
        epic_no = meta.get('epic_number') or meta.get('voter_id') or meta.get('id_number') or ''
        if not epic_no and text_content:
            m = re.search(r'\b([A-Z]{3}[0-9]{7})\b', text_content)
            if m:
                epic_no = m.group(1)
        epic_clean = str(epic_no).strip().upper() if epic_no else ''
        if epic_clean and re.match(r'^[A-Z]{3}[0-9]{7}$', epic_clean):
            person_name = clean_pascal_case(meta.get('full_name') or meta.get('name', ''), 20) or 'Voter'
            date_val = issued_date or meta.get('issued_date')
            if not date_val:
                extracted = extract_dates(f"{text_content} {original_name}")
                date_val = extracted[0] if extracted else ''
            date_formatted = format_dd_mmm_yy(date_val)
            return f"VOTERID_{epic_clean}_{person_name}_{date_formatted}{ext}"

    # 3d. Aadhaar: AADHAAR_<Aadhaar No>_<Person Name>_[DDMMMYY]
    is_aadhaar = 'aadhaar' in doc_lower or 'aadhar' in doc_lower
    if is_aadhaar:
        aadh_no = meta.get('aadhaar_number') or meta.get('id_number') or ''
        if not aadh_no and text_content:
            m = re.search(r'\b(\d{4}\s?\d{4}\s?\d{4})\b', text_content)
            if m:
                aadh_no = re.sub(r'\s+', '', m.group(1))
        elif aadh_no:
            aadh_no = re.sub(r'\s+', '', str(aadh_no))
        aadh_clean = str(aadh_no) if aadh_no else ''
        if aadh_clean and (re.match(r'^\d{12}$', aadh_clean) or re.match(r'^[X\d]{8}\d{4}$', aadh_clean)):
            person_name = clean_pascal_case(meta.get('full_name') or meta.get('name', ''), 20) or 'Resident'
            date_val = issued_date or meta.get('issued_date')
            if not date_val:
                extracted = extract_dates(f"{text_content} {original_name}")
                date_val = extracted[0] if extracted else ''
            date_formatted = format_dd_mmm_yy(date_val)
            return f"AADHAAR_{aadh_clean}_{person_name}_{date_formatted}{ext}"

    # 3e. Driving License: DRIVINGLIC_<DL No>_<Person Name>_[DDMMMYY]
    is_dl = 'driving' in doc_lower
    if is_dl:
        dl_no = meta.get('dl_number') or meta.get('driving_license_number') or meta.get('id_number') or ''
        if not dl_no and text_content:
            m = re.search(r'\b([A-Z]{2}[0-9]{2,3}[0-9]{7,11})\b', text_content)
            if m:
                dl_no = m.group(1)
        dl_clean = re.sub(r'[\s\-]', '', str(dl_no)).upper() if dl_no else ''
        if len(dl_clean) >= 9:
            person_name = clean_pascal_case(meta.get('full_name') or meta.get('name', ''), 20) or 'Driver'
            date_val = issued_date or meta.get('issued_date')
            if not date_val:
                extracted = extract_dates(f"{text_content} {original_name}")
                date_val = extracted[0] if extracted else ''
            date_formatted = format_dd_mmm_yy(date_val)
            return f"DRIVINGLIC_{dl_clean}_{person_name}_{date_formatted}{ext}"

    # 4. Standard taxonomy naming convention:
    # Strict formula: CAT_DocTypeAbbrev_[dd,MMM,yy].ext <= 40 chars
    date_val = issued_date or meta.get('issued_date')
    if not date_val:
        extracted = extract_dates(f"{text_content} {original_name}")
        date_val = extracted[0] if extracted else ''
    date_formatted = format_dd_mmm_yy(date_val)

    max_doc_len = max(4, 40 - 3 - 1 - 1 - len(date_formatted) - len(ext))
    effective_type = document_type or category
    abbrev = abbreviate_doc_type(effective_type, max_doc_len)

    filename = f"{cat_code}_{abbrev}_{date_formatted}{ext}"
    if len(filename) > 40:
        excess = len(filename) - 40
        truncated_abbrev = abbrev[:max(1, len(abbrev) - excess)]
        return f"{cat_code}_{truncated_abbrev}_{date_formatted}{ext}"
    return filename

def is_compliant_proposed_name(name: str) -> bool:
    """Check if filename strictly follows compliant naming conventions:
    1. Standard: CAT_DocumentNameAbbrev_[dd,MMM,yy].ext (<= 40 chars)
    2. Indian IDs: PAN_..., PASSPORT_..., VOTERID_..., AADHAAR_..., DRIVINGLIC_...
    3. Prescription: <Hospital>_<Doctor>_<Patient>_[dd,MMM,yy].ext
    4. Lab Report: <Lab>_<Tests>_[dd,MMM,yy].ext
    """
    if not name or not isinstance(name, str) or name in ('N/A', '...'):
        return False
    if len(name) <= 40 and re.match(r'^[A-Z]{3}_[A-Za-z0-9]+_\[[0-9]{2},[A-Za-z]{3},[0-9]{2}\]\.[a-zA-Z0-9]+$', name):
        return True
    if re.match(r'^(?:PAN|PASSPORT|VOTERID|AADHAAR|DRIVINGLIC)_[A-Za-z0-9]+_[A-Za-z0-9]+_\[[0-9]{2},[A-Za-z]{3},[0-9]{2}\]\.[a-zA-Z0-9]+$', name):
        return True
    if re.match(r'^[A-Za-z0-9]+_Dr[A-Za-z0-9]+_[A-Za-z0-9]+_\[[0-9]{2},[A-Za-z]{3},[0-9]{2}\]\.[a-zA-Z0-9]+$', name):
        return True
    if re.match(r'^[A-Za-z0-9]+_[A-Za-z0-9_]+_\[[0-9]{2},[A-Za-z]{3},[0-9]{2}\]\.[a-zA-Z0-9]+$', name):
        return True
    return False

def generate_proposed_name(category, text="", original_name="", document_type="", issued_date="", metadata=None):
    """Generate a compliant proposed name strictly consistent with Android app and Cloudflare worker."""
    return generate_compliant_proposed_name(
        category=category,
        document_type=document_type,
        issued_date=issued_date,
        original_name=original_name,
        text=text,
        metadata=metadata
    )

def classify_and_name_locally(text, original_name="", return_details=False):
    """Run local Indian document rules on text to return category, proposed name, and structured evidence."""
    cat, score, details = deduce_category(text, original_name, return_details=True)
    proposed = generate_proposed_name(cat, text, original_name)
    
    matched_kws = details.get("keywords", [])
    matched_pats = details.get("patterns", [])
    
    basis_parts = []
    if matched_kws:
        clean_kws = ", ".join(matched_kws[:6])
        basis_parts.append(f"Matched Keywords: [{clean_kws}]")
    if matched_pats:
        basis_parts.append(f"Triggered Patterns: {len(matched_pats)} regex rule(s)")
    if score > 0:
        basis_parts.append(f"Confidence Weight: {score}")
    else:
        basis_parts.append("Basis: General document fallback (no specific taxonomy patterns matched)")
        
    dates = extract_dates(f"{text} {original_name}")
    if dates:
        basis_parts.append(f"Extracted Date: {dates[0]}")
        
    if re.search(r"\b(draft|incomplete)\b", f"{text} {original_name}", re.IGNORECASE):
        basis_parts.append("Status: Incomplete / Draft Document Detected")
        
    evidence_summary = " • " + " | ".join(basis_parts)
    
    if return_details:
        return cat, proposed, evidence_summary
    return cat, proposed
