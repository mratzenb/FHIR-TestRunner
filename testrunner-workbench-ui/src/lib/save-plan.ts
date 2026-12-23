import type { ArtifactView, DraftView, SaveDraft } from '../api/types';
import { artifactState } from './validation';

/** A file that saving a draft would write, as the author is shown it before confirming. */
export interface PlannedFile {
  artifactId: string;
  kind: 'testscript' | 'fixture';
  name: string;
  state: string;
  exists: boolean;
  savable: boolean;
  reasons: string[];
}

/** The files of a draft in the order they are written: the fixtures first, so a TestScript finds what it refers to. */
export function buildSavePlan(draft: Pick<DraftView, 'artifacts'>): PlannedFile[] {
  const planned = draft.artifacts.map((a: ArtifactView) => ({
    artifactId: a.id,
    kind: a.kind,
    name: a.name,
    state: artifactState(a),
    exists: a.exists,
    savable: a.savable,
    reasons: a.reasons,
  }));
  return [...planned.filter((f) => f.kind === 'fixture'), ...planned.filter((f) => f.kind !== 'fixture')];
}

/** The files of the suite that would be overwritten and that the author has not said may be. */
export function unconfirmedReplacements(plan: readonly PlannedFile[], replace: ReadonlySet<string>): PlannedFile[] {
  return plan.filter((f) => f.exists && !replace.has(f.name));
}

/** Whether saving can be offered: every artifact is savable and nothing would be overwritten unasked. */
export function canSave(plan: readonly PlannedFile[], replace: ReadonlySet<string>): boolean {
  return plan.length > 0 && plan.every((f) => f.savable) && unconfirmedReplacements(plan, replace).length === 0;
}

/** The request: only files that exist and that the author ticked may be replaced; nothing else is named. */
export function saveRequest(plan: readonly PlannedFile[], replace: ReadonlySet<string>): SaveDraft {
  return { replace: plan.filter((f) => f.exists && replace.has(f.name)).map((f) => f.name) };
}
