import type { ArtifactView, IssueView, VersionCheck } from '../api/types';

export type Tone = 'ok' | 'warn' | 'bad' | 'neutral';

/** How a state is shown: the colour class and the words. */
export interface Pill {
  tone: Tone;
  label: string;
}

/**
 * What validation said. Only the API's own `valid` is ok: a validation that was not done is "not validated" – a warning
 * colour and those words – and anything this front end does not know is treated the same way (ADR-0035).
 */
export function validationPill(state: string | undefined): Pill {
  if (state === 'valid') return { tone: 'ok', label: 'valid' };
  if (state === 'invalid') return { tone: 'bad', label: 'invalid' };
  return { tone: 'warn', label: 'not validated' };
}

/** The state of a fixture; one that is meant to be invalid is not flagged for being so (ADR-0038). */
export function fixtureStatePill(state: string | undefined, expectation: string | undefined): Pill {
  if (state === 'invalid' && expectation === 'invalid') return { tone: 'neutral', label: 'invalid – as meant' };
  return validationPill(state);
}

/** What the read and the check of a TestScript said (not what validation said). */
export function checkPill(state: string | undefined): Pill {
  if (state === 'ok') return { tone: 'ok', label: 'ok' };
  if (state === 'problems') return { tone: 'bad', label: 'problems' };
  if (state === 'unreadable') return { tone: 'bad', label: 'unreadable' };
  return { tone: 'warn', label: state ?? 'unknown' };
}

/** What a saved file was validated as; never "valid" unless the API said so. */
export function savedPill(state: string | undefined): Pill {
  const pill = validationPill(state);
  if (pill.tone === 'ok') return { tone: 'ok', label: 'saved, valid' };
  if (pill.tone === 'warn') return { tone: 'warn', label: 'saved, not validated' };
  return { tone: 'bad', label: `saved, ${pill.label}` };
}

/** What a saved fixture was validated as; the one meant to be invalid is saved as that, not as a failure. */
export function savedFixturePill(state: string | undefined, expectation: string | undefined): Pill {
  if (state === 'invalid' && expectation === 'invalid') return { tone: 'neutral', label: 'saved, invalid – as meant' };
  return savedPill(state);
}

/** What the author means a fixture to be – not what validation said, so neither is coloured as a result. */
export function expectationPill(expectation: string): Pill {
  return expectation === 'invalid' ? { tone: 'neutral', label: 'invalid – meant' } : { tone: 'neutral', label: 'valid' };
}

export function severityTone(severity: string): Tone {
  if (severity === 'fatal' || severity === 'error') return 'bad';
  if (severity === 'warning') return 'warn';
  return 'neutral';
}

/** The state of an artifact of a draft for the gates: what its fixture check or validation said, else that nothing did. */
export function artifactState(artifact: ArtifactView): string {
  if (artifact.kind === 'fixture') return artifact.fixture?.state ?? artifact.validation?.state ?? 'not-validated';
  return artifact.validation?.state ?? 'not-validated';
}

/** A line of the text that a validator placed an issue on. */
export interface LineMarker {
  line: number;
  severity: IssueView['severity'];
  message: string;
}

const RANK: Record<string, number> = { fatal: 3, error: 2, warning: 1, information: 0 };

/** The lines to mark in the editor: one per line, with the worst severity of the issues on it. */
export function issueMarkers(issues: readonly IssueView[]): LineMarker[] {
  const byLine = new Map<number, LineMarker>();
  for (const issue of issues) {
    if (issue.line === undefined || !Number.isInteger(issue.line) || issue.line < 1) continue;
    const known = byLine.get(issue.line);
    if (!known || (RANK[issue.severity] ?? 0) > (RANK[known.severity] ?? 0)) {
      byLine.set(issue.line, { line: issue.line, severity: issue.severity, message: issue.message });
    }
  }
  return [...byLine.values()].sort((a, b) => a.line - b.line);
}

/** "12:5", or "12" without a column. */
export function position(issue: IssueView): string | undefined {
  if (issue.line === undefined) return undefined;
  return issue.col === undefined ? `${issue.line}` : `${issue.line}:${issue.col}`;
}

/**
 * What the negative control of a validator says for one version: ready only if the valid TestScript came back valid and the
 * invalid one invalid. A validator that calls the invalid one valid validates nothing.
 */
export function describeVersionCheck(check: VersionCheck): { ready: boolean; notes: string[] } {
  const notes: string[] = [];
  if (check.valid.state !== 'valid') notes.push(`The valid TestScript came back ${validationPill(check.valid.state).label}.`);
  if (check.invalid.state === 'valid') notes.push('It says valid to the invalid TestScript: it validates nothing – do not trust it.');
  else if (check.invalid.state !== 'invalid') notes.push('The invalid TestScript was not validated, so it is not known that this validator finds an error.');
  return { ready: check.ready && notes.length === 0, notes };
}
