# Testing a FHIR server with TestScripts

[Home](README.md) › Testing a FHIR server

You know FHIR, and testing it is new to you: start here. The first half explains the idea on **one small TestScript**. In the second half you
run it in the [workbench](workbench.md), see it go wrong twice, and correct it. That takes about 15 minutes.

## Why test?

An Implementation Guide says what a server **should** do. Its CapabilityStatement says what it **claims** to do. A test shows what it
**does**: it sends real requests and compares the answers with what you expect.

You can do that by hand, with a REST client. But then nobody can repeat it next month, after an update, or against another server. A **TestScript** is that test
written down – as a FHIR resource. So it can be published with an IG, read by people, and run by any test engine. The workbench has one inside: the FHIR TestScript Runner.

> **Validation is not testing.** A validator looks at a resource: does it fit the profile? A test looks at a server: does it do the right thing with it?
> A test can use the validator, to check a resource that the server returned.

## A TestScript, part by part

In words, the example says:

> There is a patient on the server. If I read it, I get it back with the name that I sent. If I read a patient that does not exist, the server says so.

```mermaid
flowchart LR
    subgraph setup [Setup]
        a["create the patient<br/>(the fixture)"]
    end
    subgraph tests [Tests]
        b["<b>Read</b><br/>GET the patient<br/>200? the right name?"] --> c["<b>Unknown</b><br/>GET another one<br/>does the server say so?"]
    end
    subgraph teardown [Teardown]
        d["delete the patient"]
    end
    setup --> tests --> teardown
```

The file is [`TestScript-first-patient.json`](../../workbench-demo/first-failure/Test_Scripts/TestScript-first-patient.json).

**A fixture is the data of the test.** It has a name, here `patient`, and refers to a resource in a file. `autocreate` creates it on the server before the tests,
`autodelete` deletes it afterwards. So the test brings what it needs and leaves nothing behind.

```json
"fixture": [
    {
      "id": "patient",
      "autocreate": true,
      "autodelete": true,
      "resource": { "reference": "Patient/first-patient" }
    }
]
```

**A variable is a value with a name.** This one takes the family name from the fixture. `${family}` puts it in wherever it is needed.

```json
{ "name": "family", "expression": "Patient.name.family", "sourceId": "patient" }
```

**A test has actions, one after the other.** An action is one of two things. An **operation** sends a request, here a read of the patient that was created:

```json
"operation": {
            "type": { "system": "http://terminology.hl7.org/CodeSystem/testscript-operation-codes", "code": "read" },
            "resource": "Patient",
            …
            "targetId": "patient"
          }
```

An **assertion** says what you expect of the answer. It looks at the status, a header, or – with FHIRPath – at anything in the body:

```json
"assert": {
            "description": "It has the family name that was sent",
            "expression": "Patient.name.family",
            "operator": "equals",
            "value": "${family}",
            "warningOnly": false
          }
```

**Setup and teardown** are what happens before and after the tests. Here the fixture does it all. A TestScript can also have its own `setup` and `teardown` with
operations, for example to create a second resource.

## Four outcomes

| Outcome | It means | Then look at |
|---|---|---|
| `pass` | everything was as expected | |
| `fail` | the server answered, but **not as expected** | the assertion and the answer: which of the two is right? |
| `error` | the test **could not be carried out** – the fixture was refused, the server did not answer, the TestScript has a mistake | the message: what is missing? It says nothing yet about what you wanted to test |
| `skip` | it did not run, for example because the setup went wrong | what went wrong before it |

The difference between `fail` and `error` is the most useful one to know. A `fail` is a result: you learned something about the server, or about your
expectation. After an `error` you still know nothing.

## Your first failure

The example has **two mistakes on purpose**. You need the workbench with its demo servers: [Quick start with Docker](workbench.md#quick-start-with-docker).
The TestScript is in the suite `first-failure`.

### 1. Run it

Open **Runs**, tick `first-failure`, press **Start**. The first run takes a little longer, because the validator has to start.

The result is `error`. Open the phases of the TestScript. The *Setup* says:

```text
Fixture initialization failed: Fixture 'patient' could not be created (REQ-0001): HTTP 422 Unprocessable Content …
```

Both tests are `skip`: without a patient on the server there is nothing to read.

### 2. Ask the server why

Every request has a number. Press **REQ-0001**: you see what was sent, and what the server answered. The answer is an OperationOutcome. Look for the issue
with the severity `error`, and read its `diagnostics`:

```text
Patient.identifier:socialSecurityNumber: max allowed = 1, but found 2
```

The patient claims the AT Core profile in `meta.profile`. This server checks such a claim, and the profile allows one social security number.

**So the server is right, and our data is wrong.**

### 3. Correct the fixture

Press **open fixture patient**, next to the message. The file opens in *Author*. The validator has found the same problem.

Delete the second `identifier`, with the comma before it. The finding goes away. Press **Save**.

### 4. Run it again

Back to **Runs**, tick `first-failure`, **Start**. Now the result is `fail`. That is progress: the patient was created, the test *Read* is a `pass`, and *Unknown* says:

```text
Assert failed: responseCode '400' [REQ-0003] - Expected '400', got '404'
```

Press **REQ-0003**. The server was asked for a patient that does not exist, and says 404.

### 5. Who is right?

This is the question behind every `fail`. The specification answers it: a read of an unknown resource is
[404 Not Found](https://hl7.org/fhir/R4/http.html#read). The server is right again, and the expectation is wrong.

If the server had answered 200 here, the test would have found a bug. The rule is the same: do not change an assertion to make it green. First find out who is right.

### 6. Correct the assertion

Open **Author**, choose `first-failure`, and open the TestScript. Change `"responseCode": "400"` to `"404"`: in the text, or in *Operations and assertions*. **Save**, and run it once more.

The result is `pass`: the patient was created, read, and deleted again.

### What you have seen

* An `error` came first and hid the `fail` behind it. That is normal: solve them in this order.
* The message names a request, and the request shows the reason. You did not have to guess.
* A test can be wrong like any other code. Both times it was the test and not the server.

## Try it yourself

* Change the family name in the fixture. Is the test still a `pass`? Why? (Look at `${family}`.)
* Expect another name: put `"value": "Huber"` in the assertion. Is it a `fail` or an `error`?
* Write `Patient.nam.family` in the assertion. The expression finds nothing, and the run says *Expected 'Muster', got 'null'*: a `fail`, although only the test is wrong.
  How would you notice?
* Write `"targetId": "patiant"` in the test *Read*. What does *Author* say before anything is sent? Can you save it?
* Remove `meta.profile` from the shipped fixture, with both social security numbers in it. Does the server accept the patient? What did you test then?

To start over, take the two files from
[`workbench-demo/first-failure`](../../workbench-demo/first-failure) again, or [reset the demo](workbench.md#a-workshop-in-90-minutes).

## Where to go next

| You want to … | Read |
|---|---|
| see everything the workbench does, and let it write a TestScript for you | [The workbench – a tour](workbench.md), [Generate](workbench.md#generate-a-testscript-from-an-exchange) |
| copy a longer example: create, read, search, update, delete | [Samples](samples.md) |
| know which assertions there are | [Samples › Assertions](samples.md#assertions) |
| know more about data that the tests need | [Fixtures](fixtures.md), [Variables](variables.md) |
| look up a word | [Glossary](glossary.md) |
| read the specification | [TestScript in FHIR R4](https://hl7.org/fhir/R4/testscript.html), [Testing FHIR](https://hl7.org/fhir/R4/testing.html) |
