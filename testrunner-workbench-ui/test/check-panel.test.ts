import { afterEach, describe, expect, it, vi } from 'vitest';
import type { CheckedTestScript, FixtureCheck, FixtureLink } from '../src/api/types';
import { find, findAll, flush, mount, textOf } from './helpers';

vi.mock('../src/ui/editor', async () => await import('./editor-mock'));
await import('../src/ui/check-panel');
await import('../src/ui/fixture-check');

const link = (change: Partial<FixtureLink>): FixtureLink => ({ id: 'f', origin: 'none', tried: [], autocreate: false, autodelete: false, usedBy: [], notes: [], ...change });

function checked(change: Partial<CheckedTestScript> = {}): CheckedTestScript {
  return { state: 'ok', format: 'json', tests: 2, destinations: [], readWarnings: [], problems: [], warnings: [], fixtures: [], profiles: [], exists: false, name: 'ReadPatient', version: 'R4', ...change };
}

type Panel = HTMLElement & { check: CheckedTestScript | undefined };

describe('wb-check-panel', () => {
  afterEach(() => (document.body.innerHTML = ''));

  async function show(check: CheckedTestScript) {
    const panel = mount<Panel>('wb-check-panel', { check });
    await flush(panel as never);
    return panel;
  }

  it('shows the state, the version and the problems with the place each names', async () => {
    const panel = await show(
      checked({
        state: 'problems',
        problems: ["Test 'read', action 2: an assertion needs an operation before it"],
        warnings: ["Test 'read': no assertion"],
        readWarnings: ['Ignored while reading the TestScript: TestScript.extension'],
      }),
    );

    const text = textOf(panel);
    expect((find(panel, '.pill') as HTMLElement).textContent).toBe('problems');
    expect(text).toContain("Test 'read', action 2: an assertion needs an operation before it");
    expect(text).toContain("Test 'read': no assertion");
    expect(text).toContain('Ignored while reading');
    expect(text).toContain('TestScript.extension');
    expect(text).toContain('FHIR R4');
    expect(text).toContain('2 tests');
    expect(text).not.toContain('No problems');
  });

  it('says there are no problems for one that is ok, and that an unreadable file is no TestScript', async () => {
    expect(textOf(await show(checked()))).toContain('No problems');
    const unreadable = await show(checked({ state: 'unreadable', version: undefined }));
    expect(textOf(unreadable)).toContain('no TestScript of any version');
  });

  it('shows where each fixture resolves to: a file, contained, none – or MISSING with the files that were tried', async () => {
    const panel = await show(
      checked({
        fixtures: [
          link({ id: 'p', reference: 'Patient/Example', origin: 'example-instance', file: 'Patient-Example.json', autocreate: true, usedBy: ["Test 'read': operation 1"] }),
          link({ id: 'c', reference: '#inline', origin: 'contained' }),
          link({ id: 'n', origin: 'none' }),
          link({ id: 'm', reference: 'Observation/Missing', origin: 'missing', tried: ['Observation-Missing.json', 'Observation-Missing.xml'], autodelete: true }),
        ],
      }),
    );

    const rows = findAll(panel, 'tr.fixture').map((row) => textOf(row));
    expect(rows[0]).toContain('Patient-Example.json');
    expect(rows[0]).toContain('autocreate');
    expect(rows[0]).toContain("Test 'read': operation 1");
    expect(rows[1]).toContain('contained in the TestScript');
    expect(rows[2]).toContain('no resource');
    expect(rows[3]).toContain('MISSING');
    expect(rows[3]).toContain('Observation-Missing.json, Observation-Missing.xml');
    expect(rows[3]).toContain('autodelete');
    expect(findAll(panel, '.pill.bad').map((p) => p.textContent)).toContain('MISSING');
  });

  it('shows what the runner does beyond the specification as information, never as an error', async () => {
    const note = 'Reference rewriting is a convenience of this runner; portable: choose the id with update.';
    const panel = await show(checked({ fixtures: [link({ id: 'p', origin: 'example-instance', file: 'Patient-p.json', notes: [note] })] }));

    const notes = find(panel, 'tr.notes') as HTMLElement;
    expect(textOf(notes)).toContain(note);
    expect(notes.querySelector('.bad, .warn')).toBeNull();
    expect(notes.querySelector('ul')?.classList.contains('neutral')).toBe(true);
  });

  it('shows whether the profiles are defined, with the hints of the IGs that define a similar one', async () => {
    const panel = await show(
      checked({
        profiles: [
          { id: 'a', canonical: 'http://x/StructureDefinition/A', status: 'defined', definedBy: ['at-core'], alsoDefined: [], message: 'Defined by at-core' },
          {
            id: 'b',
            canonical: 'http://x/StructureDefinition/B',
            status: 'undefined',
            definedBy: [],
            alsoDefined: [
              { ig: 'other-ig', url: 'http://y/StructureDefinition/B', name: 'B', inSuite: false },
              { ig: 'at-core', url: 'http://x/StructureDefinition/B2', name: 'B2', inSuite: true },
            ],
            message: 'No IG of the suite defines it',
          },
          { id: 'c', canonical: 'http://x/StructureDefinition/C', status: 'no-igs', definedBy: [], alsoDefined: [], message: 'The suite has no IGs' },
        ],
      }),
    );

    const profiles = findAll(panel, 'li.profile');
    expect(profiles.map((p) => p.querySelector('.pill')?.textContent)).toEqual(['defined', 'undefined', 'no-igs']);
    expect(profiles[0]?.querySelector('.pill')?.classList.contains('ok')).toBe(true);
    expect(textOf(profiles[0] as HTMLElement).match(/Defined by/g)).toHaveLength(1);
    expect(profiles[1]?.querySelector('.pill')?.classList.contains('warn')).toBe(true);
    const hints = findAll(profiles[1] as HTMLElement, '.hint').map((h) => textOf(h));
    expect(hints[0]).toContain('Defined by IG other-ig as http://y/StructureDefinition/B');
    expect(hints[0]).toContain('that this suite does not use');
    expect(hints[1]).not.toContain('does not use');
    expect(textOf(profiles[2] as HTMLElement)).toContain('The suite has no IGs');
  });

  it('shows nothing without a check', async () => {
    const panel = mount<Panel>('wb-check-panel');
    await flush(panel as never);

    expect(textOf(panel)).toBe('');
  });
});

describe('wb-fixture-check', () => {
  afterEach(() => (document.body.innerHTML = ''));

  const validation = (state: 'valid' | 'invalid' | 'not-validated', profile?: string) => ({ state, version: 'R4', profile, igs: [], issues: [], warnings: [], reason: state === 'not-validated' ? 'no validator' : undefined });

  function fixtureCheck(change: Partial<FixtureCheck> = {}): FixtureCheck {
    return {
      resourceType: 'Patient', resourceId: 'p1', claims: ['http://x/StructureDefinition/P'], version: 'R4', expectation: 'valid', state: 'valid',
      validations: [validation('valid', 'http://x/StructureDefinition/P')], findings: [], problems: [], notes: [], savable: true, exists: false, ...change,
    };
  }

  async function show(check: FixtureCheck) {
    const panel = mount<HTMLElement & { check: FixtureCheck }>('wb-fixture-check', { check });
    await flush(panel as never);
    return panel;
  }

  it('shows a valid fixture that can be saved', async () => {
    const panel = await show(fixtureCheck());

    const pills = findAll(panel, '.pill').map((p) => p.textContent);
    expect(pills).toContain('valid');
    expect(pills).toContain('can be saved');
    expect(textOf(panel)).toContain('Patient/p1');
  });

  it('does not flag a fixture for being invalid when it is meant to be, and lets the findings decide', async () => {
    const meant = await show(fixtureCheck({ expectation: 'invalid', reason: 'negative example', state: 'invalid', validations: [validation('invalid')], savable: true }));
    const pill = find(meant, '.pill') as HTMLElement;
    expect(pill.textContent).toBe('invalid – as meant');
    expect(pill.classList.contains('bad')).toBe(false);
    expect(textOf(meant)).toContain('Reason: negative example');
    expect(find(meant, 'div.warn')).toBeUndefined();

    const finding = await show(fixtureCheck({ expectation: 'invalid', state: 'valid', findings: ['It is valid though it is meant to be invalid'] }));
    expect(textOf(find(finding, 'div.warn') as HTMLElement)).toContain('It is valid though it is meant to be invalid');
  });

  it('shows not-validated as that, never as valid, and what is wrong with the file itself', async () => {
    const panel = await show(fixtureCheck({ state: 'not-validated', validations: [validation('not-validated')], savable: false, problems: ['Not JSON: unexpected end'], notes: ['It claims no profile'] }));

    const pills = findAll(panel, '.pill');
    expect(pills.find((p) => p.textContent === 'not validated')?.classList.contains('warn')).toBe(true);
    expect(pills.map((p) => p.textContent)).toContain('cannot be saved');
    expect(textOf(find(panel, 'div.bad') as HTMLElement)).toContain('Not JSON: unexpected end');
    expect(textOf(panel)).toContain('ℹ It claims no profile');
    expect(textOf(panel)).toContain('no validator');
  });
});
