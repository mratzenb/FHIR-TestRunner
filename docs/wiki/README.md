# FHIR TestScript Runner – Wiki

The runner reads FHIR `TestScript` resources and sends their requests to a FHIR server. It checks the responses
and writes the results as JUnit XML, a text summary, JSON, FHIR `TestReport`s and an HTML page. Every HTTP exchange
is logged.

This wiki is a guided tour through the code. It explains the Maven modules, how they work together and why the
design looks the way it does.

```mermaid
flowchart LR
    cfg["Configuration<br/>testrunner.*"] --> runner
    ts["TestScripts<br/>R4 / R5, JSON / XML"] --> runner
    ex["Example Instances<br/>(fixture resources)"] --> runner
    runner["FHIR TestScript Runner"] -- "HTTP requests" --> server[("FHIR server<br/>under test")]
    server -- responses --> runner
    runner -- "validate resources" --> validator["HL7 Validator CLI<br/>validator_cli.jar"]
    runner --> out["Run folder<br/>junit.xml · summary.txt · result.json · report.html<br/>testreports/ · testrunner.log · communication/"]
```

## Where to start

| You want to … | Read |
|---|---|
| **learn what testing a FHIR server is** – one page, and a first exercise in the workbench | [Testing a FHIR server](fhir-testing.md) |
| understand the whole thing in ten minutes | [The big picture](big-picture.md) |
| write and run a TestScript, copy a configuration | [Samples](samples.md) |
| know what a Maven module does | [Modules](modules/README.md) |
| follow a run from start to end | [How a run works](run-lifecycle.md) |
| know how `${variable}` placeholders are resolved | [Variables and placeholders](variables.md) |
| know where fixtures come from and when they are created | [Fixtures](fixtures.md) |
| understand why it is built this way | [Design insights](design-insights.md) |
| add a feature or replace a part | [Extending the runner](extending.md) |
| build, test and run it locally | [Build and test](build-and-test.md) |
| try expressions and paths on the responses of a real HAPI server (R4 and R5) with the AT Core profiles | [Server lab](server-lab.md) |
| test the workbench in a real browser (policy, editor, flows), or write such a test | [Browser tests](modules/testrunner-workbench-e2e.md) |
| explore a server in a browser, evaluate an expression as you type, preview an assertion; configure servers and IGs; add, edit, check and validate TestScripts and fixtures, generate from an exchange | [Workbench](modules/testrunner-workbench-web.md) (start, API, security), [front end](modules/testrunner-workbench-ui.md), [generator API](modules/testrunner-workbench-generator-api.md) |
| see what the workbench can do – a guided tour with screenshots against HAPI R4 and R5 with AT Core, and the script of a workshop | [The workbench – a tour](workbench.md) |
| run it in a GitHub or GitLab pipeline | [CI integration](ci-integration.md) |
| look up a term | [Glossary](glossary.md) |
| find out why a run looks wrong | [Troubleshooting](troubleshooting.md) |
| know what to build next, and in which order | [Next steps](next-steps.md) |
| pick up the plan for Conventional Commits, the CHANGELOG and releases | [Release plan](release-plan.md) |
| pick up the plan for running FHIR `TestPlan` resources (R5+) | [TestPlan plan](testplan-plan.md) |

## The reference documents

The wiki does not repeat the reference documents. It links to them.

| Document | Content |
|---|---|
| [README](../../README.md) | quick start, project layout |
| [architecture.md](../architecture.md) | goals, execution semantics, differences to the Python PoC, open points |
| [configuration.md](../configuration.md) | every `testrunner.*` property, library use, Spring extension |
| [fhir-versions.md](../fhir-versions.md) | R4/R5 mapping in depth, the R6 recipe |
| [logging.md](../logging.md) | run log, request ids, communication log, FHIR TestReports |
| [validation.md](../validation.md) | validator setup, process and server mode, the negative control |
| [ADRs](../adr/README.md) | the architecture decisions, with the alternatives considered |
| [config/](../../config) | development configurations |

The reference documents are the source of truth. When a behaviour changes, update them and the ADR first, then the
wiki.
