package at.hl7.testing.runner.workbench.web;

/** What the API tests share. */
abstract class ApiTestBase extends WebTestSupport {

    static final String PATIENT = """
            {"resourceType":"Patient","id":"1","name":[{"family":"Muster","given":["Andreas","Max"]}],
             "birthDate":"1990-12-24"}""";
}
