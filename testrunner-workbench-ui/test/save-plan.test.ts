import { describe, expect, it } from 'vitest';
import type { ArtifactView, DraftView } from '../src/api/types';
import { buildSavePlan, canSave, saveRequest, unconfirmedReplacements } from '../src/lib/save-plan';

function artifact(id: string, kind: ArtifactView['kind'], name: string, change: Partial<ArtifactView> = {}): ArtifactView {
  return { id, kind, name, version: 'R4', format: 'json', content: '{}', expectation: 'valid', notes: [], exists: false, savable: true, reasons: [], ...change };
}

const draft: Pick<DraftView, 'artifacts'> = {
  artifacts: [
    artifact('a1', 'testscript', 'TestScript-read.json', { validation: { state: 'valid', version: 'R4', igs: [], issues: [], warnings: [] } }),
    artifact('a2', 'fixture', 'Patient-p1.json', { exists: true }),
    artifact('a3', 'fixture', 'Observation-o1.json'),
  ],
};

describe('buildSavePlan', () => {
  it('lists the fixtures first, so that a TestScript finds what it refers to, each with its state', () => {
    const plan = buildSavePlan(draft);

    expect(plan.map((f) => f.name)).toEqual(['Patient-p1.json', 'Observation-o1.json', 'TestScript-read.json']);
    expect(plan.map((f) => f.state)).toEqual(['not-validated', 'not-validated', 'valid']);
    expect(plan.find((f) => f.name === 'Patient-p1.json')?.exists).toBe(true);
  });
});

describe('replacing', () => {
  const plan = buildSavePlan(draft);

  it('does not let a file that exists be overwritten unless it is ticked', () => {
    expect(unconfirmedReplacements(plan, new Set()).map((f) => f.name)).toEqual(['Patient-p1.json']);
    expect(canSave(plan, new Set())).toBe(false);
    expect(canSave(plan, new Set(['Patient-p1.json']))).toBe(true);
    expect(saveRequest(plan, new Set())).toEqual({ replace: [] });
    expect(saveRequest(plan, new Set(['Patient-p1.json']))).toEqual({ replace: ['Patient-p1.json'] });
  });

  it('names only files that exist, whatever was ticked', () => {
    expect(saveRequest(plan, new Set(['TestScript-read.json', 'Observation-o1.json', 'Patient-p1.json']))).toEqual({ replace: ['Patient-p1.json'] });
  });

  it('cannot be saved when one artifact is not savable, or there is nothing to save', () => {
    const blocked = buildSavePlan({ artifacts: [artifact('a', 'testscript', 'TestScript-x.json', { savable: false, reasons: ['No assertion'] })] });

    expect(canSave(blocked, new Set())).toBe(false);
    expect(blocked[0]?.reasons).toEqual(['No assertion']);
    expect(canSave([], new Set())).toBe(false);
  });
});
