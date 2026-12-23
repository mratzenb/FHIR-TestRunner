import type { OptionView } from '../api/types';

export type OptionValues = Record<string, string>;

/** The values a form starts with: the defaults the generator declares; a boolean without one is off. */
export function defaultValues(options: readonly OptionView[]): OptionValues {
  const values: OptionValues = {};
  for (const option of options) {
    if (option.defaultValue !== undefined) values[option.name] = option.defaultValue;
    else if (option.type === 'boolean') values[option.name] = 'false';
  }
  return values;
}

const INTEGER = /^-?\d+$/;

/** What is wrong with the values, by the name of the option; nothing for one that is fine. */
export function optionProblems(options: readonly OptionView[], values: OptionValues): Record<string, string> {
  const problems: Record<string, string> = {};
  for (const option of options) {
    const value = (values[option.name] ?? '').trim();
    if (value === '') {
      if (option.required && option.type !== 'boolean') problems[option.name] = 'Required.';
    } else if (option.type === 'integer' && !INTEGER.test(value)) {
      problems[option.name] = 'A whole number.';
    } else if (option.type === 'choice' && option.allowedValues.length > 0 && !option.allowedValues.includes(value)) {
      problems[option.name] = `One of ${option.allowedValues.join(', ')}.`;
    }
  }
  return problems;
}

/** The values as the API takes them (all strings, by name); an option left blank is absent, so it has its default. */
export function collectValues(options: readonly OptionView[], values: OptionValues): OptionValues {
  const collected: OptionValues = {};
  for (const option of options) {
    const value = values[option.name] ?? '';
    if (value.trim() !== '') collected[option.name] = option.type === 'text' ? value : value.trim();
  }
  return collected;
}
