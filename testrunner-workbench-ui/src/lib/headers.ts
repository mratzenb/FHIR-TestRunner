/** One header of a request as a person edits it. */
export interface HeaderRow {
  name: string;
  value: string;
}

/** The rows as the API takes them: blank rows left out, a name that is repeated keeps its last value. */
export function rowsToMap(rows: readonly HeaderRow[]): Record<string, string> {
  const map: Record<string, string> = {};
  for (const row of rows) {
    const name = row.name.trim();
    if (name !== '') map[name] = row.value;
  }
  return map;
}

/** The map as rows, in the order of its names, with a blank row at the end to type into. */
export function mapToRows(map: Readonly<Record<string, string>> | undefined): HeaderRow[] {
  const rows = Object.entries(map ?? {}).map(([name, value]) => ({ name, value }));
  rows.sort((a, b) => a.name.localeCompare(b.name));
  return [...rows, { name: '', value: '' }];
}
