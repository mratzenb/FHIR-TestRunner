// The types of the API, generated from openapi.yaml of the web module (npm run generate): a change of the contract that
// this front end does not follow breaks its compile (ADR-0029, ADR-0030).
import type { components } from './schema';

type Schemas = components['schemas'];

export type Problem = Schemas['Problem'];
export type Info = Schemas['Info'];
export type ServerProfile = Schemas['ServerProfile'];
export type OAuth2Profile = Schemas['OAuth2Profile'];
export type LastCheck = Schemas['LastCheck'];
export type ServerCheck = Schemas['ServerCheck'];
export type SuiteComparison = Schemas['SuiteComparison'];
export type IgEntry = Schemas['IgEntry'];
export type IgSource = Schemas['IgSource'];
export type IgCheck = Schemas['IgCheck'];
export type IgDependencyView = Schemas['IgDependencyView'];
export type IgProfileView = Schemas['IgProfileView'];
export type Suite = Schemas['Suite'];
export type SuiteView = Schemas['SuiteView'];
export type SuiteIgs = Schemas['SuiteIgs'];
export type SuiteIg = Schemas['SuiteIg'];
export type ExploreRequest = Schemas['ExploreRequest'];
export type ExchangeView = Schemas['ExchangeView'];
export type HeaderView = Schemas['HeaderView'];
export type BodyView = Schemas['BodyView'];
export type RawExchange = Schemas['RawExchange'];
export type EvaluationRequest = Schemas['EvaluationRequest'];
export type EvaluationView = Schemas['EvaluationView'];
export type ValueView = Schemas['ValueView'];
export type NoteView = Schemas['NoteView'];
export type AssertionPreviewBody = Schemas['AssertionPreviewBody'];
export type PreviewView = Schemas['PreviewView'];

/** The kinds of problem the API names, the part of `type` after `urn:testrunner:problem:`. */
export const PROBLEM_PREFIX = 'urn:testrunner:problem:';
