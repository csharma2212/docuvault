import test from 'node:test';
import assert from 'node:assert/strict';
import {
  resolveCategoryCode,
  formatDdMMMyy,
  abbreviateDocType,
  generateCompliantFilename
} from '../src/worker.mjs';

test('resolveCategoryCode maps all 13 categories correctly', () => {
  const expected = {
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
  };

  for (const [cat, code] of Object.entries(expected)) {
    assert.equal(resolveCategoryCode(cat), code, `Category ${cat} should resolve to ${code}`);
    assert.equal(resolveCategoryCode(cat.toLowerCase()), code, `Lowercase category ${cat} should resolve to ${code}`);
  }
  // Fallbacks
  assert.equal(resolveCategoryCode('Tax Document'), 'FIN');
  assert.equal(resolveCategoryCode('Bank Statement'), 'FIN');
  assert.equal(resolveCategoryCode('Medical Record'), 'MED');
  assert.equal(resolveCategoryCode('Random Unknown Domain'), 'OTH');
});

test('formatDdMMMyy formats various date strings to [dd,MMM,yy]', () => {
  assert.equal(formatDdMMMyy('15-Nov-2026'), '[15,Nov,26]');
  assert.equal(formatDdMMMyy('2026-11-15'), '[15,Nov,26]');
  assert.equal(formatDdMMMyy('15/11/2026'), '[15,Nov,26]');
  assert.equal(formatDdMMMyy('Nov 15, 2026'), '[15,Nov,26]');
  assert.equal(formatDdMMMyy('01-Jan-2025'), '[01,Jan,25]');
  assert.equal(formatDdMMMyy('31-Dec-2024'), '[31,Dec,24]');
  
  // Empty or invalid falls back to 11 chars [dd,MMM,yy] of today
  const fallback = formatDdMMMyy(null);
  assert.equal(fallback.length, 11);
  assert.match(fallback, /^\[\d{2},[A-Z][a-z]{2},\d{2}\]$/);
});

test('abbreviateDocType compresses common terms in PascalCase', () => {
  assert.equal(abbreviateDocType('Income Tax Form 16', 24), 'IncomeTaxForm16');
  assert.equal(abbreviateDocType('Permanent Account Number Card', 24), 'PANCard');
  assert.equal(abbreviateDocType('Aadhaar Card', 24), 'AadhaarCard');
  assert.equal(abbreviateDocType('Hospital Discharge Summary', 24), 'DischSumm');
  assert.equal(abbreviateDocType('Rent Agreement', 24), 'RentAgrmt');
});

test('generateCompliantFilename strictly adheres to CAT_Doc_[dd,MMM,yy].ext and <= 40 chars', () => {
  const example1 = generateCompliantFilename('Finance', 'Income Tax Form 16', '15-Nov-2026', 'sample.pdf');
  assert.equal(example1, 'FIN_IncomeTaxForm16_[15,Nov,26].pdf');
  assert.ok(example1.length <= 40);

  const example2 = generateCompliantFilename('Identity', 'Permanent Account Number Card', '2026-11-15', 'pan.pdf');
  assert.equal(example2, 'IDN_PANCard_[15,Nov,26].pdf');
  assert.ok(example2.length <= 40);

  // Very long document type that exceeds normal bounds
  const longType = 'Super Extremely Long Non-Agricultural Land Conversion Approval Certificate And Order';
  const longFile = generateCompliantFilename('Property', longType, '15-Nov-2026', 'document.pdf');
  assert.ok(longFile.length <= 40, `Filename "${longFile}" has length ${longFile.length} > 40`);
  assert.ok(longFile.startsWith('PRO_'));
  assert.ok(longFile.endsWith('_[15,Nov,26].pdf'));

  // Test with jpeg extension (5 chars: .jpeg)
  const jpegFile = generateCompliantFilename('Medical', 'Diagnostic Laboratory Report', '15-Nov-2026', 'scan.jpeg');
  assert.ok(jpegFile.length <= 40, `Filename "${jpegFile}" has length ${jpegFile.length} > 40`);
  assert.ok(jpegFile.startsWith('MED_'));
  assert.ok(jpegFile.endsWith('_[15,Nov,26].jpeg'));
});

test('generateCompliantFilename implements special Indian ID naming conventions', () => {
  // PAN Card: PAN_<PAN No>_<Person Name>_[DDMMMYY]
  const panFile = generateCompliantFilename('Identity', 'Permanent Account Number Card', '15-Nov-2026', 'pan_scan.pdf', {
    pan_number: 'ABCDE1234F',
    full_name: 'Rahul Sharma'
  });
  assert.equal(panFile, 'PAN_ABCDE1234F_RahulSharma_[15,Nov,26].pdf');

  // Passport: PASSPORT_<Passport no>_<Person Name>_[Valid Up To Date in DDMMMYY format]
  const passportFile = generateCompliantFilename('Identity', 'Passport', '15-Nov-2026', 'passport.pdf', {
    passport_number: 'Z1234567',
    full_name: 'Rahul Sharma',
    valid_up_to: '25-Dec-2031'
  });
  assert.equal(passportFile, 'PASSPORT_Z1234567_RahulSharma_[25,Dec,31].pdf');

  // Voter ID: VOTERID_<EPIC No>_<Person Name>_[DDMMMYY]
  const voterFile = generateCompliantFilename('Identity', 'Voter Identity Card', '15-Nov-2026', 'voter.pdf', {
    epic_number: 'ABC1234567',
    full_name: 'Rahul Sharma'
  });
  assert.equal(voterFile, 'VOTERID_ABC1234567_RahulSharma_[15,Nov,26].pdf');

  // Aadhaar Card: AADHAAR_<Aadhaar No>_<Person Name>_[DDMMMYY]
  const aadhaarFile = generateCompliantFilename('Identity', 'Aadhaar Card', '15-Nov-2026', 'aadhaar.pdf', {
    aadhaar_number: '1234 5678 9012',
    full_name: 'Rahul Sharma'
  });
  assert.equal(aadhaarFile, 'AADHAAR_123456789012_RahulSharma_[15,Nov,26].pdf');

  // Driving License: DRIVINGLIC_<DL No>_<Person Name>_[DDMMMYY]
  const dlFile = generateCompliantFilename('Identity', 'Driving License', '15-Nov-2026', 'dl.pdf', {
    dl_number: 'DL1420110012345',
    full_name: 'Rahul Sharma'
  });
  assert.equal(dlFile, 'DRIVINGLIC_DL1420110012345_RahulSharma_[15,Nov,26].pdf');
});

test('generateCompliantFilename implements Doctor Prescription special naming convention', () => {
  // <HOSPITAL NAME IN SHORT (like Max, Apollo, GangaRam, Jaypee, etc)>_<Doctor's Name>_<Patient's Name>_[Date on prescription in DDMMMYY format]
  const rx1 = generateCompliantFilename('Medical', 'Medical Prescription', '15-Nov-2026', 'rx.pdf', {
    hospital_name: 'Max Super Speciality Hospital',
    doctor_name: 'Dr. Ramesh Gupta',
    patient_name: 'Rahul Sharma'
  });
  assert.equal(rx1, 'Max_DrGupta_RahulSharma_[15,Nov,26].pdf');

  const rx2 = generateCompliantFilename('Medical', 'Medical Prescription', '10-Oct-2025', 'doc.jpg', {
    hospital_name: 'Sir Ganga Ram Hospital',
    doctor_name: 'Dr. A.K. Sharma',
    patient_name: 'Priya Mehra'
  });
  assert.equal(rx2, 'GangaRam_DrSharma_PriyaMehra_[10,Oct,25].jpg');

  const rx3 = generateCompliantFilename('Medical', 'Doctor Prescription', '20-May-2026', 'rx.pdf', {
    hospital_name: 'Apollo Hospital',
    doctor_name: 'Dr Batra',
    patient_name: 'Amit Kumar'
  });
  assert.equal(rx3, 'Apollo_DrBatra_AmitKumar_[20,May,26].pdf');
});

test('generateCompliantFilename implements Lab Report special naming convention', () => {
  // <LAB_NAME>_<Various tests in short like LFT, KFT, USG, etc>_[Date of report in DDMMMYY format]
  const lab1 = generateCompliantFilename('Medical', 'Diagnostic Laboratory Report', '15-Nov-2026', 'report.pdf', {
    lab_name: 'Dr. Lal PathLabs',
    test_name: 'Liver Function Test (LFT) and Kidney Function Test (KFT)'
  });
  assert.equal(lab1, 'LalPath_LFT_KFT_[15,Nov,26].pdf');

  const lab2 = generateCompliantFilename('Medical', 'Blood Test Report', '12-Jan-2026', 'cbc.pdf', {
    lab_name: 'SRL Diagnostics',
    test_name: 'Complete Blood Count (CBC)'
  });
  assert.equal(lab2, 'SRL_CBC_[12,Jan,26].pdf');

  const lab3 = generateCompliantFilename('Medical', 'Pathology Report', '05-Mar-2026', 'usg.pdf', {
    lab_name: 'Metropolis Healthcare',
    test_name: 'USG Abdomen and Lipid Profile'
  });
  assert.equal(lab3, 'Metropolis_USG_Lipid_[05,Mar,26].pdf');
});
