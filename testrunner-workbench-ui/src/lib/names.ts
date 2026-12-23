export type Format = 'json' | 'xml';

/** The format a text is in: XML if it starts with a tag, else JSON. */
export function detectFormat(text: string): Format {
  return text.trimStart().startsWith('<') ? 'xml' : 'json';
}

export function formatOfName(name: string): Format | undefined {
  const lower = name.toLowerCase();
  return lower.endsWith('.json') ? 'json' : lower.endsWith('.xml') ? 'xml' : undefined;
}

const TESTSCRIPT_NAME = /^TestScript-[A-Za-z0-9][A-Za-z0-9._-]*\.(json|xml)$/;
const FIXTURE_NAME = /^[A-Z][A-Za-z0-9]*-[A-Za-z0-9.-]+\.(json|xml)$/;

/** Why a name is not that of a TestScript file, or nothing. The workbench checks it again; this saves the trip. */
export function testScriptNameProblem(name: string, format?: Format): string | undefined {
  if (!TESTSCRIPT_NAME.test(name)) return 'A TestScript file is named TestScript-<name>.json or TestScript-<name>.xml (letters, digits, . _ -).';
  return formatProblem(name, format);
}

/** Why a name is not that of a fixture file, or nothing. */
export function fixtureNameProblem(name: string, format?: Format): string | undefined {
  if (!FIXTURE_NAME.test(name)) return 'A fixture file is named <ResourceType>-<id>.json or .xml, for example Patient-Example.json.';
  return formatProblem(name, format);
}

function formatProblem(name: string, format: Format | undefined): string | undefined {
  const named = formatOfName(name);
  return format !== undefined && named !== format ? `The text is ${format.toUpperCase()}, so the file ends in .${format}.` : undefined;
}

/** The name for a TestScript: the one the check suggested, with the ending of the text's format. */
export function suggestTestScriptName(suggested: string | undefined, format: Format): string {
  return suggested ? withFormat(suggested, format) : `TestScript-new.${format}`;
}

/** `<ResourceType>-<id>.<format>`, if the check found both. */
export function suggestFixtureName(check: { resourceType?: string; resourceId?: string } | undefined, format: Format): string | undefined {
  if (!check?.resourceType || !check.resourceId) return undefined;
  return `${check.resourceType}-${check.resourceId}.${format}`;
}

export function withFormat(name: string, format: Format): string {
  return formatOfName(name) ? name.replace(/\.(json|xml)$/i, `.${format}`) : `${name}.${format}`;
}
