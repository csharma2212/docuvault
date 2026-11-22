import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import pytest
from smartdoc.indian_taxonomy import (
    CATEGORY_CODES,
    resolve_category_code,
    format_dd_mmm_yy,
    abbreviate_doc_type,
    generate_compliant_proposed_name,
    INDIAN_CATEGORIES
)

def test_resolve_category_code_all_13_domains():
    expected = {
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
    for cat, code in expected.items():
        assert resolve_category_code(cat) == code
        assert resolve_category_code(cat.lower()) == code

    # Fallbacks and heuristics
    assert resolve_category_code('Tax Document') == 'FIN'
    assert resolve_category_code('Bank Statement') == 'FIN'
    assert resolve_category_code('Medical Diagnostic / Lab Report') == 'MED'
    assert resolve_category_code('Something Totally Unknown') == 'OTH'

def test_format_dd_mmm_yy():
    assert format_dd_mmm_yy('15-Nov-2026') == '[15,Nov,26]'
    assert format_dd_mmm_yy('2026-11-15') == '[15,Nov,26]'
    assert format_dd_mmm_yy('15/11/2026') == '[15,Nov,26]'
    assert format_dd_mmm_yy('Nov 15, 2026') == '[15,Nov,26]'
    assert format_dd_mmm_yy('01-Jan-2025') == '[01,Jan,25]'
    assert format_dd_mmm_yy('31-Dec-2024') == '[31,Dec,24]'
    fallback = format_dd_mmm_yy(None)
    assert len(fallback) == 11

def test_abbreviate_doc_type():
    assert abbreviate_doc_type('Income Tax Form 16', 24) == 'IncomeTaxForm16'
    assert abbreviate_doc_type('Permanent Account Number Card', 24) == 'PANCard'
    assert abbreviate_doc_type('Aadhaar Card', 24) == 'AadhaarCard'
    assert abbreviate_doc_type('Hospital Discharge Summary', 24) == 'DischSumm'
    assert abbreviate_doc_type('Rent Agreement', 24) == 'RentAgrmt'

def test_generate_compliant_proposed_name():
    name1 = generate_compliant_proposed_name('Finance', 'Income Tax Form 16', '15-Nov-2026', 'sample.pdf')
    assert name1 == 'FIN_IncomeTaxForm16_[15,Nov,26].pdf'
    assert len(name1) <= 40

    name2 = generate_compliant_proposed_name('Identity', 'Permanent Account Number Card', '2026-11-15', 'pan.pdf')
    assert name2 == 'IDN_PANCard_[15,Nov,26].pdf'
    assert len(name2) <= 40

    long_type = 'Super Extremely Long Non-Agricultural Land Conversion Approval Certificate And Order'
    long_file = generate_compliant_proposed_name('Property', long_type, '15-Nov-2026', 'document.pdf')
    assert len(long_file) <= 40, f"Expected <= 40, got {len(long_file)}: {long_file}"
    assert long_file.startswith('PRO_')
    assert long_file.endswith('_[15,Nov,26].pdf')

    jpeg_file = generate_compliant_proposed_name('Medical', 'Diagnostic Laboratory Report', '15-Nov-2026', 'scan.jpeg')
    assert len(jpeg_file) <= 40, f"Expected <= 40, got {len(jpeg_file)}: {jpeg_file}"
    assert jpeg_file.startswith('MED_')
    assert jpeg_file.endswith('_[15,Nov,26].jpeg')

def test_all_519_categories_strictly_stay_under_40_chars():
    for cat in INDIAN_CATEGORIES:
        fname = generate_compliant_proposed_name(cat, cat, '15-Nov-2026', 'doc.pdf')
        assert len(fname) <= 40, f"Category '{cat}' produced '{fname}' with length {len(fname)} > 40"
        assert fname.count('_') == 2
        assert fname.endswith('_[15,Nov,26].pdf')

def test_special_naming_conventions_indian_ids():
    # PAN Card: PAN_<PAN No>_<Person Name>_[DDMMMYY]
    pan_file = generate_compliant_proposed_name(
        category='Identity',
        document_type='Permanent Account Number Card',
        issued_date='15-Nov-2026',
        original_name='pan_scan.pdf',
        metadata={'pan_number': 'ABCDE1234F', 'full_name': 'Rahul Sharma'}
    )
    assert pan_file == 'PAN_ABCDE1234F_RahulSharma_[15,Nov,26].pdf'

    # Passport: PASSPORT_<Passport no>_<Person Name>_[Valid Up To Date in DDMMMYY format]
    pass_file = generate_compliant_proposed_name(
        category='Identity',
        document_type='Passport',
        issued_date='15-Nov-2026',
        original_name='passport.pdf',
        metadata={'passport_number': 'Z1234567', 'full_name': 'Rahul Sharma', 'valid_up_to': '25-Dec-2031'}
    )
    assert pass_file == 'PASSPORT_Z1234567_RahulSharma_[25,Dec,31].pdf'

    # Voter ID: VOTERID_<EPIC No>_<Person Name>_[DDMMMYY]
    voter_file = generate_compliant_proposed_name(
        category='Identity',
        document_type='Voter Identity Card',
        issued_date='15-Nov-2026',
        original_name='voter.pdf',
        metadata={'epic_number': 'ABC1234567', 'full_name': 'Rahul Sharma'}
    )
    assert voter_file == 'VOTERID_ABC1234567_RahulSharma_[15,Nov,26].pdf'

    # Aadhaar Card: AADHAAR_<Aadhaar No>_<Person Name>_[DDMMMYY]
    aadhaar_file = generate_compliant_proposed_name(
        category='Identity',
        document_type='Aadhaar Card',
        issued_date='15-Nov-2026',
        original_name='aadhaar.pdf',
        metadata={'aadhaar_number': '1234 5678 9012', 'full_name': 'Rahul Sharma'}
    )
    assert aadhaar_file == 'AADHAAR_123456789012_RahulSharma_[15,Nov,26].pdf'

    # Driving License: DRIVINGLIC_<DL No>_<Person Name>_[DDMMMYY]
    dl_file = generate_compliant_proposed_name(
        category='Identity',
        document_type='Driving License',
        issued_date='15-Nov-2026',
        original_name='dl.pdf',
        metadata={'dl_number': 'DL1420110012345', 'full_name': 'Rahul Sharma'}
    )
    assert dl_file == 'DRIVINGLIC_DL1420110012345_RahulSharma_[15,Nov,26].pdf'

def test_special_naming_conventions_prescription_and_lab_reports():
    # Doctor Prescription: <HOSPITAL NAME IN SHORT>_<Doctor's Name>_<Patient's Name>_[Date on prescription in DDMMMYY format]
    rx1 = generate_compliant_proposed_name(
        category='Medical',
        document_type='Medical Prescription',
        issued_date='15-Nov-2026',
        original_name='rx.pdf',
        metadata={'hospital_name': 'Max Super Speciality Hospital', 'doctor_name': 'Dr. Ramesh Gupta', 'patient_name': 'Rahul Sharma'}
    )
    assert rx1 == 'Max_DrGupta_RahulSharma_[15,Nov,26].pdf'

    rx2 = generate_compliant_proposed_name(
        category='Medical',
        document_type='Medical Prescription',
        issued_date='10-Oct-2025',
        original_name='doc.jpg',
        metadata={'hospital_name': 'Sir Ganga Ram Hospital', 'doctor_name': 'Dr. A.K. Sharma', 'patient_name': 'Priya Mehra'}
    )
    assert rx2 == 'GangaRam_DrSharma_PriyaMehra_[10,Oct,25].jpg'

    rx3 = generate_compliant_proposed_name(
        category='Medical',
        document_type='Doctor Prescription',
        issued_date='20-May-2026',
        original_name='rx.pdf',
        metadata={'hospital_name': 'Apollo Hospital', 'doctor_name': 'Dr Batra', 'patient_name': 'Amit Kumar'}
    )
    assert rx3 == 'Apollo_DrBatra_AmitKumar_[20,May,26].pdf'

    # Lab Reports: <LAB_NAME>_<Various tests in short like LFT, KFT, USG, etc>_[Date of report in DDMMMYY format]
    lab1 = generate_compliant_proposed_name(
        category='Medical',
        document_type='Diagnostic Laboratory Report',
        issued_date='15-Nov-2026',
        original_name='report.pdf',
        metadata={'lab_name': 'Dr. Lal PathLabs', 'test_name': 'Liver Function Test (LFT) and Kidney Function Test (KFT)'}
    )
    assert lab1 == 'LalPath_LFT_KFT_[15,Nov,26].pdf'

    lab2 = generate_compliant_proposed_name(
        category='Medical',
        document_type='Blood Test Report',
        issued_date='12-Jan-2026',
        original_name='cbc.pdf',
        metadata={'lab_name': 'SRL Diagnostics', 'test_name': 'Complete Blood Count (CBC)'}
    )
    assert lab2 == 'SRL_CBC_[12,Jan,26].pdf'

    lab3 = generate_compliant_proposed_name(
        category='Medical',
        document_type='Pathology Report',
        issued_date='05-Mar-2026',
        original_name='usg.pdf',
        metadata={'lab_name': 'Metropolis Healthcare', 'test_name': 'USG Abdomen and Lipid Profile'}
    )
    assert lab3 == 'Metropolis_USG_Lipid_[05,Mar,26].pdf'
