import type {
  AssertionPreviewBody,
  CheckFixture,
  CheckTestScript,
  CheckedTestScript,
  DraftSummary,
  DraftView,
  EvaluationRequest,
  EvaluationView,
  ExchangeView,
  ExploreRequest,
  FixtureCheck,
  FixtureDetail,
  FixtureEntry,
  FixtureExpectation,
  GenerationView,
  GeneratorView,
  IgCheck,
  IgEntry,
  IgProfileView,
  ImportedFile,
  Info,
  NewDraft,
  PreviewView,
  Problem,
  RawExchange,
  RunPreview,
  RunSummary,
  RunView,
  SaveDraft,
  SaveFixture,
  SaveTestScript,
  SavedDraft,
  SavedFixture,
  SavedTestScript,
  ServerCheck,
  ServerProfile,
  StartGeneration,
  StartRun,
  Structure,
  StructureRequest,
  StructureSchema,
  SuggestionView,
  Suite,
  SuiteIgs,
  SuiteView,
  TestScriptEntry,
  TestScriptFile,
  UpdateArtifact,
  ValidateExchange,
  ValidateTestScript,
  ValidationView,
  ValidatorCheck,
  ValidatorProfile,
  ValidatorView,
} from './types';
import { PROBLEM_PREFIX } from './types';

/** A problem the API answered with (RFC 9457): what is wrong, in the words the workbench chose. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly problem: Problem,
  ) {
    super(problem.detail ?? problem.title);
    this.name = 'ApiError';
  }

  /** The kind of problem: `validation`, `not-found`, `server-unreachable`, `unauthorized`, … */
  get kind(): string {
    return this.problem.type.startsWith(PROBLEM_PREFIX) ? this.problem.type.slice(PROBLEM_PREFIX.length) : this.problem.type;
  }

  /** One entry per thing that is wrong with the input, for a `validation` problem. */
  get problems(): string[] {
    return this.problem.problems ?? [];
  }

  /** The request id of the exchange that failed, for `server-unreachable`. */
  get requestId(): string | undefined {
    return this.problem.requestId;
  }
}

type Fetch = (input: string, init?: RequestInit) => Promise<Response>;

/** The API of the workbench under /api/v1; the access token is the cookie the printed link sets. */
export class ApiClient {
  constructor(
    private readonly fetchFn: Fetch = (input, init) => fetch(input, init),
    private readonly base = '/api/v1',
  ) {}

  private async request<T>(method: string, path: string, body?: unknown): Promise<T> {
    const answer = await this.send(method, path, 'application/json', body);
    if (answer.status === 204) return undefined as T;
    return parseJson(answer.text) as T;
  }

  /** A text/plain answer (`effective-config.yml`, the log); a problem is still an ApiError. */
  private async requestText(path: string): Promise<string> {
    return (await this.send('GET', path, 'text/plain, application/json')).text;
  }

  private async send(method: string, path: string, accept: string, body?: unknown): Promise<{ status: number; text: string }> {
    const headers: Record<string, string> = { Accept: accept };
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    let response: Response;
    try {
      response = await this.fetchFn(this.base + path, {
        method,
        headers,
        credentials: 'same-origin',
        body: body === undefined ? undefined : JSON.stringify(body),
      });
    } catch (e) {
      throw new ApiError(0, {
        type: `${PROBLEM_PREFIX}unreachable`,
        title: 'The workbench does not answer',
        status: 0,
        detail: `The workbench does not answer (${e instanceof Error ? e.message : String(e)}). Is it still running?`,
      });
    }
    if (response.status === 204) return { status: 204, text: '' };
    const text = await response.text();
    if (!response.ok) {
      const json = parseJson(text);
      const problem = isProblem(json)
        ? json
        : { type: `${PROBLEM_PREFIX}http-${response.status}`, title: response.statusText || 'Error', status: response.status };
      throw new ApiError(response.status, problem);
    }
    return { status: response.status, text };
  }

  workbench(): Promise<Info> {
    return this.request('GET', '/workbench');
  }

  listServers(): Promise<ServerProfile[]> {
    return this.request('GET', '/servers');
  }
  createServer(profile: ServerProfile): Promise<ServerProfile> {
    return this.request('POST', '/servers', profile);
  }
  updateServer(id: string, profile: ServerProfile): Promise<ServerProfile> {
    return this.request('PUT', `/servers/${encodeURIComponent(id)}`, profile);
  }
  deleteServer(id: string): Promise<void> {
    return this.request('DELETE', `/servers/${encodeURIComponent(id)}`);
  }
  checkServer(id: string): Promise<ServerCheck> {
    return this.request('POST', `/servers/${encodeURIComponent(id)}/check`);
  }

  listIgs(): Promise<IgEntry[]> {
    return this.request('GET', '/igs');
  }
  createIg(entry: IgEntry): Promise<IgEntry> {
    return this.request('POST', '/igs', entry);
  }
  updateIg(id: string, entry: IgEntry): Promise<IgEntry> {
    return this.request('PUT', `/igs/${encodeURIComponent(id)}`, entry);
  }
  deleteIg(id: string): Promise<void> {
    return this.request('DELETE', `/igs/${encodeURIComponent(id)}`);
  }
  checkIg(id: string): Promise<IgCheck> {
    return this.request('POST', `/igs/${encodeURIComponent(id)}/check`);
  }
  listIgProfiles(id: string): Promise<IgProfileView[]> {
    return this.request('GET', `/igs/${encodeURIComponent(id)}/profiles`);
  }

  listSuites(): Promise<SuiteView[]> {
    return this.request('GET', '/suites');
  }
  createSuite(suite: Suite): Promise<SuiteView> {
    return this.request('POST', '/suites', suite);
  }
  updateSuite(name: string, suite: Suite): Promise<SuiteView> {
    return this.request('PUT', `/suites/${encodeURIComponent(name)}`, suite);
  }
  deleteSuite(name: string): Promise<void> {
    return this.request('DELETE', `/suites/${encodeURIComponent(name)}`);
  }
  suiteIgs(name: string): Promise<SuiteIgs> {
    return this.request('GET', `/suites/${encodeURIComponent(name)}/igs`);
  }
  setSuiteIgs(name: string, igs: string[]): Promise<SuiteIgs> {
    return this.request('PUT', `/suites/${encodeURIComponent(name)}/igs`, { igs });
  }

  sendRequest(request: ExploreRequest): Promise<ExchangeView> {
    return this.request('POST', '/explore/requests', request);
  }
  exchange(id: string): Promise<ExchangeView> {
    return this.request('GET', `/explore/exchanges/${encodeURIComponent(id)}`);
  }
  rawExchange(id: string): Promise<RawExchange> {
    return this.request('GET', `/explore/exchanges/${encodeURIComponent(id)}/raw`);
  }
  evaluate(request: EvaluationRequest): Promise<EvaluationView> {
    return this.request('POST', '/explore/evaluations', request);
  }
  previewAssertion(body: AssertionPreviewBody): Promise<PreviewView> {
    return this.request('POST', '/explore/assertion-previews', body);
  }
  validateExchange(id: string, body: ValidateExchange): Promise<ValidationView> {
    return this.request('POST', `/explore/exchanges/${encodeURIComponent(id)}/validate`, body);
  }
  assertionSuggestions(id: string, version?: string): Promise<SuggestionView[]> {
    const query = version ? `?version=${encodeURIComponent(version)}` : '';
    return this.request('GET', `/explore/exchanges/${encodeURIComponent(id)}/assertion-suggestions${query}`);
  }

  listValidators(): Promise<ValidatorView[]> {
    return this.request('GET', '/validators');
  }
  createValidator(profile: ValidatorProfile): Promise<ValidatorView> {
    return this.request('POST', '/validators', profile);
  }
  updateValidator(id: string, profile: ValidatorProfile): Promise<ValidatorView> {
    return this.request('PUT', `/validators/${encodeURIComponent(id)}`, profile);
  }
  deleteValidator(id: string): Promise<void> {
    return this.request('DELETE', `/validators/${encodeURIComponent(id)}`);
  }
  checkValidator(id: string): Promise<ValidatorCheck> {
    return this.request('POST', `/validators/${encodeURIComponent(id)}/check`);
  }

  workspaceFile(path: string): Promise<ImportedFile> {
    return this.request('GET', `/workspace/files?path=${encodeURIComponent(path)}`);
  }

  listTestScripts(suite: string): Promise<TestScriptEntry[]> {
    return this.request('GET', `${suitePath(suite)}/testscripts`);
  }
  getTestScript(suite: string, file: string): Promise<TestScriptFile> {
    return this.request('GET', `${suitePath(suite)}/testscripts/${encodeURIComponent(file)}`);
  }
  checkTestScript(suite: string, body: CheckTestScript): Promise<CheckedTestScript> {
    return this.request('POST', `${suitePath(suite)}/testscripts/check`, body);
  }
  /** A TestScript described by its parts, after the edits (by the path of an element) that are asked for; nothing is written to the suite. */
  structureTestScript(suite: string, body: StructureRequest): Promise<Structure> {
    return this.request('POST', `${suitePath(suite)}/testscripts/structure`, body);
  }
  /** What an operation and an assertion can hold in a FHIR version: the form of the structured editor is drawn from it. */
  getTestScriptSchema(version: string): Promise<StructureSchema> {
    return this.request('GET', `/testscript-schemas/${encodeURIComponent(version)}`);
  }
  validateTestScript(suite: string, body: ValidateTestScript): Promise<ValidationView> {
    return this.request('POST', `${suitePath(suite)}/testscripts/validate`, body);
  }
  addTestScript(suite: string, body: SaveTestScript): Promise<SavedTestScript> {
    return this.request('POST', `${suitePath(suite)}/testscripts`, body);
  }
  replaceTestScript(suite: string, file: string, body: SaveTestScript): Promise<SavedTestScript> {
    return this.request('PUT', `${suitePath(suite)}/testscripts/${encodeURIComponent(file)}`, body);
  }
  deleteTestScript(suite: string, file: string): Promise<void> {
    return this.request('DELETE', `${suitePath(suite)}/testscripts/${encodeURIComponent(file)}`);
  }

  listFixtures(suite: string): Promise<FixtureEntry[]> {
    return this.request('GET', `${suitePath(suite)}/fixtures`);
  }
  getFixture(suite: string, file: string): Promise<FixtureDetail> {
    return this.request('GET', `${suitePath(suite)}/fixtures/${encodeURIComponent(file)}`);
  }
  checkFixture(suite: string, body: CheckFixture): Promise<FixtureCheck> {
    return this.request('POST', `${suitePath(suite)}/fixtures/check`, body);
  }
  addFixture(suite: string, body: SaveFixture): Promise<SavedFixture> {
    return this.request('POST', `${suitePath(suite)}/fixtures`, body);
  }
  replaceFixture(suite: string, file: string, body: SaveFixture): Promise<SavedFixture> {
    return this.request('PUT', `${suitePath(suite)}/fixtures/${encodeURIComponent(file)}`, body);
  }
  /** A fixture that TestScripts use is a `conflict` that names them, unless `force` is set. */
  deleteFixture(suite: string, file: string, force = false): Promise<void> {
    return this.request('DELETE', `${suitePath(suite)}/fixtures/${encodeURIComponent(file)}${force ? '?force=true' : ''}`);
  }
  setFixtureExpectation(suite: string, file: string, body: FixtureExpectation): Promise<FixtureEntry> {
    return this.request('PUT', `${suitePath(suite)}/fixtures/${encodeURIComponent(file)}/expectation`, body);
  }

  listGenerators(): Promise<GeneratorView[]> {
    return this.request('GET', '/generators');
  }
  listGenerations(): Promise<GenerationView[]> {
    return this.request('GET', '/generations');
  }
  startGeneration(body: StartGeneration): Promise<GenerationView> {
    return this.request('POST', '/generations', body);
  }
  getGeneration(id: string): Promise<GenerationView> {
    return this.request('GET', `/generations/${encodeURIComponent(id)}`);
  }
  cancelGeneration(id: string): Promise<GenerationView> {
    return this.request('POST', `/generations/${encodeURIComponent(id)}/cancel`);
  }

  /** Only the drafts made for `suite`, if given. */
  listDrafts(suite?: string): Promise<DraftSummary[]> {
    return this.request('GET', suite === undefined ? '/drafts' : `/drafts?suite=${encodeURIComponent(suite)}`);
  }
  keepDraft(body: NewDraft): Promise<DraftView> {
    return this.request('POST', '/drafts', body);
  }
  /** With `validate`, a validator is asked about each artifact, which takes as long as the validator does. */
  getDraft(id: string, validate = false): Promise<DraftView> {
    return this.request('GET', `/drafts/${encodeURIComponent(id)}${validate ? '?validate=true' : ''}`);
  }
  deleteDraft(id: string): Promise<void> {
    return this.request('DELETE', `/drafts/${encodeURIComponent(id)}`);
  }
  updateDraftArtifact(id: string, artifactId: string, body: UpdateArtifact): Promise<DraftView> {
    return this.request('PUT', `/drafts/${encodeURIComponent(id)}/artifacts/${encodeURIComponent(artifactId)}`, body);
  }
  saveDraft(id: string, body: SaveDraft): Promise<SavedDraft> {
    return this.request('POST', `/drafts/${encodeURIComponent(id)}/save`, body);
  }

  /** What a run would do – problems, missing environment variables, TestScripts, configuration – sending and writing nothing. */
  previewRun(body: StartRun): Promise<RunPreview> {
    return this.request('POST', '/runs/preview', body);
  }
  /** The answer is at once (202): the run, running. A second one while it runs is a `run-active` problem. */
  startRun(body: StartRun): Promise<RunView> {
    return this.request('POST', '/runs', body);
  }
  listRuns(): Promise<RunSummary[]> {
    return this.request('GET', '/runs');
  }
  getRun(id: string): Promise<RunView> {
    return this.request('GET', `/runs/${encodeURIComponent(id)}`);
  }
  cancelRun(id: string): Promise<RunView> {
    return this.request('POST', `/runs/${encodeURIComponent(id)}/cancel`);
  }
  runExchange(id: string, requestId: string): Promise<RawExchange> {
    return this.request('GET', `/runs/${encodeURIComponent(id)}/exchanges/${encodeURIComponent(requestId)}`);
  }
  /** `effective-config.yml` of the run, as text. */
  runEffectiveConfig(id: string): Promise<string> {
    return this.requestText(`/runs/${encodeURIComponent(id)}/effective-config`);
  }
  /** `testrunner.log` of the run, as text. */
  runLog(id: string): Promise<string> {
    return this.requestText(`/runs/${encodeURIComponent(id)}/log`);
  }
}

/** Where `report.html` of a run is served, for a frame or a link (it is no JSON, so the client does not fetch it). */
export function runReportUrl(id: string, base = '/api/v1'): string {
  return `${base}/runs/${encodeURIComponent(id)}/report`;
}

function parseJson(text: string): unknown {
  try {
    return text === '' ? undefined : JSON.parse(text);
  } catch {
    return undefined;
  }
}

function suitePath(suite: string): string {
  return `/suites/${encodeURIComponent(suite)}`;
}

function isProblem(value: unknown): value is Problem {
  return typeof value === 'object' && value !== null && typeof (value as Problem).type === 'string' && typeof (value as Problem).title === 'string';
}
