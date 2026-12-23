import { describe, expect, it } from 'vitest';
import type { ArtifactView, IssueView, ValidationView, VersionCheck } from '../src/api/types';
import {
  artifactState,
  checkPill,
  describeVersionCheck,
  expectationPill,
  fixtureStatePill,
  issueMarkers,
  position,
  savedFixturePill,
  savedPill,
  severityTone,
  validationPill,
} from '../src/lib/validation';

function view(state: ValidationView['state'], issues: IssueView[] = []): ValidationView {
  return { state, version: 'R4', igs: [], issues, warnings: [] };
}

describe('validationPill', () => {
  it('is ok only for what the API says is valid', () => {
    expect(validationPill('valid')).toEqual({ tone: 'ok', label: 'valid' });
    expect(validationPill('invalid')).toEqual({ tone: 'bad', label: 'invalid' });
  });

  it('never shows not-validated – or anything it does not know – as ok', () => {
    expect(validationPill('not-validated')).toEqual({ tone: 'warn', label: 'not validated' });
    for (const state of ['', 'VALID', 'unknown', 'ok', undefined]) {
      expect(validationPill(state).tone).not.toBe('ok');
      expect(validationPill(state).label).toBe('not validated');
    }
  });
});

describe('fixtureStatePill', () => {
  it('does not flag a fixture for being invalid when it is meant to be', () => {
    expect(fixtureStatePill('invalid', 'invalid')).toEqual({ tone: 'neutral', label: 'invalid – as meant' });
    expect(fixtureStatePill('invalid', 'valid').tone).toBe('bad');
  });

  it('still does not call a fixture meant to be invalid valid when it was not validated', () => {
    expect(fixtureStatePill('not-validated', 'invalid').tone).toBe('warn');
    expect(fixtureStatePill('valid', 'valid').tone).toBe('ok');
  });
});

describe('savedPill', () => {
  it('says "saved, not validated" for a file that was written without validation', () => {
    expect(savedPill('not-validated')).toEqual({ tone: 'warn', label: 'saved, not validated' });
    expect(savedPill('valid')).toEqual({ tone: 'ok', label: 'saved, valid' });
    expect(savedPill('invalid').tone).toBe('bad');
    expect(savedFixturePill('invalid', 'invalid').tone).toBe('neutral');
    expect(savedFixturePill('not-validated', 'invalid').label).toBe('saved, not validated');
  });
});

describe('the other pills', () => {
  it('maps the state of a check and an expectation', () => {
    expect(checkPill('ok').tone).toBe('ok');
    expect(checkPill('problems').tone).toBe('bad');
    expect(checkPill('unreadable').tone).toBe('bad');
    expect(checkPill('x').tone).toBe('warn');
    expect(expectationPill('valid')).toEqual({ tone: 'neutral', label: 'valid' });
    expect(expectationPill('invalid').label).toBe('invalid – meant');
    expect(severityTone('fatal')).toBe('bad');
    expect(severityTone('warning')).toBe('warn');
    expect(severityTone('information')).toBe('neutral');
  });

  it('takes the state of an artifact from what the gates said, else it is not validated', () => {
    const base: Omit<ArtifactView, 'kind'> = { id: 'a', name: 'n', version: 'R4', format: 'json', content: '', expectation: 'valid', notes: [], exists: false, savable: true, reasons: [] };
    const testScript: ArtifactView = { ...base, kind: 'testscript' };
    const fixture: ArtifactView = { ...base, kind: 'fixture' };

    expect(artifactState(testScript)).toBe('not-validated');
    expect(artifactState({ ...testScript, validation: view('valid') })).toBe('valid');
    expect(artifactState(fixture)).toBe('not-validated');
    expect(artifactState({ ...fixture, validation: view('invalid') })).toBe('invalid');
    expect(artifactState({ ...fixture, fixture: { state: 'valid' } as ArtifactView['fixture'] })).toBe('valid');
  });
});

describe('issueMarkers', () => {
  it('marks one line per line, with the worst severity, in the order of the text', () => {
    const markers = issueMarkers([
      { severity: 'warning', message: 'w', line: 9, col: 1 },
      { severity: 'error', message: 'e', line: 3 },
      { severity: 'information', message: 'i', line: 9 },
      { severity: 'error', message: 'worse', line: 9 },
      { severity: 'fatal', message: 'f', line: 3 },
    ]);

    expect(markers).toEqual([
      { line: 3, severity: 'fatal', message: 'f' },
      { line: 9, severity: 'error', message: 'worse' },
    ]);
  });

  it('leaves out issues that have no usable line', () => {
    expect(issueMarkers([{ severity: 'error', message: 'x' }, { severity: 'error', message: 'y', line: 0 }, { severity: 'error', message: 'z', line: 1.5 }])).toEqual([]);
  });

  it('says where an issue is as line:col, or the line alone', () => {
    expect(position({ severity: 'error', message: 'x', line: 12, col: 5 })).toBe('12:5');
    expect(position({ severity: 'error', message: 'x', line: 12 })).toBe('12');
    expect(position({ severity: 'error', message: 'x' })).toBeUndefined();
  });
});

describe('describeVersionCheck', () => {
  const ready: VersionCheck = { version: 'R4', valid: view('valid'), invalid: view('invalid'), ready: true };

  it('is ready when the valid TestScript is valid and the invalid one invalid', () => {
    expect(describeVersionCheck(ready)).toEqual({ ready: true, notes: [] });
  });

  it('says that a validator that finds the invalid TestScript valid validates nothing', () => {
    const result = describeVersionCheck({ ...ready, invalid: view('valid'), ready: true });

    expect(result.ready).toBe(false);
    expect(result.notes.join(' ')).toContain('validates nothing');
  });

  it('is not ready when either answer was not a validation', () => {
    expect(describeVersionCheck({ ...ready, valid: view('not-validated') }).ready).toBe(false);
    expect(describeVersionCheck({ ...ready, invalid: view('not-validated') }).ready).toBe(false);
    expect(describeVersionCheck({ ...ready, ready: false }).ready).toBe(false);
  });
});
