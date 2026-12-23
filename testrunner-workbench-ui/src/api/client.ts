import type {
  AssertionPreviewBody,
  EvaluationRequest,
  EvaluationView,
  ExchangeView,
  ExploreRequest,
  IgCheck,
  IgEntry,
  IgProfileView,
  Info,
  PreviewView,
  Problem,
  RawExchange,
  ServerCheck,
  ServerProfile,
  Suite,
  SuiteIgs,
  SuiteView,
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
    const headers: Record<string, string> = { Accept: 'application/json' };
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
    if (response.status === 204) return undefined as T;
    const text = await response.text();
    let json: unknown;
    try {
      json = text === '' ? undefined : JSON.parse(text);
    } catch {
      json = undefined;
    }
    if (!response.ok) {
      const problem = isProblem(json)
        ? json
        : { type: `${PROBLEM_PREFIX}http-${response.status}`, title: response.statusText || 'Error', status: response.status };
      throw new ApiError(response.status, problem);
    }
    return json as T;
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
}

function isProblem(value: unknown): value is Problem {
  return typeof value === 'object' && value !== null && typeof (value as Problem).type === 'string' && typeof (value as Problem).title === 'string';
}
