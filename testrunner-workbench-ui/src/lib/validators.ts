import type { ValidatorProfile } from '../api/types';

/** A validator as a person fills it in. */
export interface ValidatorForm {
  /** Empty for a new one: the workbench makes the id from the name. */
  id: string;
  name: string;
  fhirVersion: string;
  url: string;
  igs: string;
  allowRemote: boolean;
  note: string;
}

export function emptyValidatorForm(): ValidatorForm {
  return { id: '', name: '', fhirVersion: 'R4', url: '', igs: '', allowRemote: false, note: '' };
}

/** The IGs one per line: blanks left out, a repeated one once. */
export function igLines(text: string): string[] {
  return [...new Set(text.split(/\r?\n/).map((line) => line.trim()).filter((line) => line !== ''))];
}

export function validatorProfile(form: ValidatorForm): ValidatorProfile {
  return {
    id: form.id,
    name: form.name.trim(),
    mode: 'attach',
    fhirVersion: form.fhirVersion,
    url: form.url.trim(),
    igs: igLines(form.igs),
    allowRemote: form.allowRemote,
    note: form.note.trim() === '' ? undefined : form.note.trim(),
  };
}
