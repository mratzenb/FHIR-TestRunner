import { describe, expect, it } from 'vitest';
import { detectFormat, fixtureNameProblem, formatOfName, suggestFixtureName, suggestTestScriptName, testScriptNameProblem, withFormat } from '../src/lib/names';

describe('names', () => {
  it('detects the format of a text and of a name', () => {
    expect(detectFormat('{"resourceType":"TestScript"}')).toBe('json');
    expect(detectFormat('  \n<TestScript xmlns="http://hl7.org/fhir"/>')).toBe('xml');
    expect(detectFormat('')).toBe('json');
    expect(formatOfName('TestScript-a.XML')).toBe('xml');
    expect(formatOfName('TestScript-a.txt')).toBeUndefined();
  });

  it('accepts TestScript-<name>.json|xml and nothing else', () => {
    expect(testScriptNameProblem('TestScript-read-patient.json')).toBeUndefined();
    expect(testScriptNameProblem('TestScript-a.b_c.xml')).toBeUndefined();
    for (const bad of ['read.json', 'TestScript-.json', 'TestScript-a.txt', 'TestScript-a/b.json', '../TestScript-a.json', 'TestScript- a.json', 'testscript-a.json']) {
      expect(testScriptNameProblem(bad)).toContain('TestScript-<name>');
    }
  });

  it('wants the ending of the name to be the format of the text', () => {
    expect(testScriptNameProblem('TestScript-a.json', 'json')).toBeUndefined();
    expect(testScriptNameProblem('TestScript-a.json', 'xml')).toContain('XML');
    expect(fixtureNameProblem('Patient-Example.xml', 'json')).toContain('JSON');
  });

  it('accepts <ResourceType>-<id>.json|xml for a fixture', () => {
    expect(fixtureNameProblem('Patient-Example.json')).toBeUndefined();
    expect(fixtureNameProblem('Observation-a.b-c.xml')).toBeUndefined();
    for (const bad of ['Patient.json', 'patient-1.json', 'Patient-1.txt', 'Patient-1/2.json', 'Patient-.json']) {
      expect(fixtureNameProblem(bad)).toContain('<ResourceType>-<id>');
    }
  });

  it('suggests names from what the check found', () => {
    expect(suggestFixtureName({ resourceType: 'Patient', resourceId: 'p1' }, 'xml')).toBe('Patient-p1.xml');
    expect(suggestFixtureName({ resourceType: 'Patient' }, 'json')).toBeUndefined();
    expect(suggestFixtureName(undefined, 'json')).toBeUndefined();
    expect(suggestTestScriptName('TestScript-read.json', 'xml')).toBe('TestScript-read.xml');
    expect(suggestTestScriptName(undefined, 'json')).toBe('TestScript-new.json');
    expect(withFormat('TestScript-read', 'json')).toBe('TestScript-read.json');
  });
});
