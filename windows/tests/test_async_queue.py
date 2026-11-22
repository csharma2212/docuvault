import json, time, sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import pytest
from smartdoc.library import connect, scan, rows
from smartdoc.async_queue import SequentialGeminiQueue

def test_sequential_gemini_queue_step_completion(tmp_path, monkeypatch):
    monkeypatch.setenv('HOME', str(tmp_path))
    monkeypatch.setenv('USERPROFILE', str(tmp_path))
    
    docs_dir = tmp_path / "docs"
    docs_dir.mkdir()
    f1 = docs_dir / "PAN_Card_Test.pdf"
    f1.write_bytes(b"%PDF-1.4 test pan card ABCDE1234F")
    
    conn = connect(docs_dir)
    scan(conn, docs_dir)
    
    def fake_classify(name, data, endpoint, token, **kwargs):
        return {
            'Status': 'OK',
            'Category': 'PAN Card',
            'SuggestedName': 'PAN_Card_ABCDE1234F_2024-01-01',
            'Specifics': 'Contains PAN number',
            'Provider': 'Google Gemini 2.5 Flash',
            'Text': 'test pan card ABCDE1234F',
            'PromptSent': {'system_instruction': 'Classify document...', 'user_text': 'test pan card ABCDE1234F'},
            'RawResponse': {'category': 'PAN Card', 'proposed_name': 'PAN_Card_ABCDE1234F_2024-01-01'}
        }
        
    monkeypatch.setattr('smartdoc.async_queue.classify_hosted', fake_classify)
    
    queue = SequentialGeminiQueue()
    callback_called = []
    
    def on_step(path, res, err):
        callback_called.append((path, res, err))
        
    accepted = queue.submit_task(str(f1), "https://example.com", "fake_token", on_complete=on_step)
    assert accepted is True
    
    for _ in range(50):
        if not queue.is_busy():
            break
        time.sleep(0.05)
        
    assert not queue.is_busy()
    assert len(callback_called) == 1
    assert callback_called[0][0] == str(f1)
    assert callback_called[0][1]['Status'] == 'OK'
    
    rec = rows(conn, docs_dir)[0]
    assert rec['status'] == 'done'
    assert rec['category'] == 'PAN Card'
    assert ('ABCDE1234F' in rec['proposed'] or 'PANCard' in rec['proposed'] or 'PAN_Card' in rec['proposed'] or 'PAN_' in rec['proposed'])
    assert rec['virtual_name'] == rec['proposed']
    spec = json.loads(rec['specifics'])
    assert spec['provider'] == 'Google Gemini 2.5 Flash'
    assert 'prompt_sent' in spec
    assert 'raw_response' in spec
    assert spec['raw_response']['category'] == 'PAN Card'
    conn.close()

def test_sequential_gemini_queue_failure_callback(tmp_path, monkeypatch):
    monkeypatch.setenv('HOME', str(tmp_path))
    monkeypatch.setenv('USERPROFILE', str(tmp_path))
    
    docs_dir = tmp_path / "docs"
    docs_dir.mkdir()
    f1 = docs_dir / "Prescription_Test.pdf"
    f1.write_bytes(b"%PDF-1.4 prescription Dr Sharma Rx Paracetamol")
    
    conn = connect(docs_dir)
    scan(conn, docs_dir)
    
    def fake_classify_error(name, data, endpoint, token, **kwargs):
        return {
            'Status': 'API_ERROR',
            'Specifics': 'Hosted classifier HTTP 503: Service overloaded',
            'PromptSent': {'system_instruction': 'Classify...'},
            'RawResponse': {'error': 'overloaded'}
        }
        
    monkeypatch.setattr('smartdoc.async_queue.classify_hosted', fake_classify_error)
    
    queue = SequentialGeminiQueue()
    queue.retry_delay = 0.001
    callback_called = []
    
    accepted = queue.submit_task(
        str(f1), "https://example.com", "fake_token",
        on_complete=lambda path, res, err: callback_called.append((path, res, err))
    )
    assert accepted is True
    
    for _ in range(50):
        if not queue.is_busy():
            break
        time.sleep(0.05)
        
    assert not queue.is_busy()
    assert len(callback_called) == 1

    # Verify provider_failure_event is set and halts further queue processing
    fail_ev = queue.get_provider_failure_event()
    assert fail_ev is not None
    assert fail_ev['file_name'] == "Prescription_Test.pdf"
    assert "Both AI services" in fail_ev['error'] or "503" in fail_ev['error']

    # Any new task submission must be rejected immediately while provider_failure_event is active
    f2 = docs_dir / "Another_Doc.pdf"
    f2.write_bytes(b"%PDF-1.4 another document")
    assert queue.submit_task(str(f2), "https://example.com", "fake_token") is False

    # Clearing the failure event allows tasks again
    queue.clear_provider_failure_event()
    assert queue.get_provider_failure_event() is None

    rec = rows(conn, docs_dir)[0]
    assert rec['status'] == 'pending'
    spec = json.loads(rec['specifics'])
    assert '503' in spec['cloud_error']
    assert 'missing GEMINI_API_KEY' not in spec['cloud_error']
    assert 'prompt_sent' in spec
    assert 'raw_response' in spec
    conn.close()

def test_sequential_gemini_queue_fallback_to_groq(tmp_path, monkeypatch):
    monkeypatch.setenv('HOME', str(tmp_path))
    monkeypatch.setenv('USERPROFILE', str(tmp_path))
    
    docs_dir = tmp_path / "docs"
    docs_dir.mkdir()
    f1 = docs_dir / "Salary_Slip_Test.pdf"
    f1.write_bytes(b"%PDF-1.4 salary slip employee earnings June 2024")
    
    conn = connect(docs_dir)
    scan(conn, docs_dir)
    
    calls = []
    def fake_classify_fallback(name, data, endpoint, token, preferred_provider='gemini', **kwargs):
        calls.append(preferred_provider)
        if preferred_provider == 'gemini':
            # Gemini fails
            return {
                'Status': 'API_ERROR',
                'Specifics': 'Hosted classifier HTTP 503: Gemini overloaded'
            }
        else:
            # Groq succeeds!
            return {
                'Status': 'OK',
                'Category': 'Salary Slip / Payslip',
                'SuggestedName': 'WRK_Payslip_[01,Jun,24]',
                'Specifics': 'Classified by Groq fallback',
                'Provider': 'Groq',
                'Text': 'salary slip employee earnings June 2024',
                'PromptSent': {},
                'RawResponse': {}
            }
            
    monkeypatch.setattr('smartdoc.async_queue.classify_hosted', fake_classify_fallback)
    
    queue = SequentialGeminiQueue()
    queue.retry_delay = 0.001
    callback_called = []
    
    accepted = queue.submit_task(
        str(f1), "https://example.com", "fake_token",
        preferred_provider='gemini',
        on_complete=lambda path, res, err: callback_called.append((path, res, err))
    )
    assert accepted is True
    
    for _ in range(50):
        if not queue.is_busy():
            break
        time.sleep(0.05)
        
    assert not queue.is_busy()
    assert len(callback_called) == 1
    # Verify Gemini was tried 3 times, then Groq was called and succeeded!
    assert calls.count('gemini') == 3
    assert calls.count('groq') == 1
    assert queue.get_provider_failure_event() is None  # Queue did NOT pause!
    
    rec = rows(conn, docs_dir)[0]
    assert rec['status'] == 'done'
    assert rec['category'] == 'Salary Slip / Payslip'
    conn.close()

