package at.hl7.testing.runner.workbench.web;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaConstructor;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.annotation.Annotation;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The rules of ADR-0029 for the workbench modules, enforced (it sees every workbench class; the {@code ArchitectureTest} of
 * {@code testrunner-app} keeps checking the rest): the services use no Spring, no servlet and no HAPI class and only
 * the core API; Spring MVC only in {@code workbench.web}; the public types declare where null is allowed; nothing of the
 * existing modules knows the workbench.
 */
class WorkbenchArchitectureTest {

    private static final String WORKBENCH = "at.hl7.testing.runner.workbench";
    private static final String WEB = WORKBENCH + ".web..";

    static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("at.hl7.testing.runner");
    }

    /**
     * The public API of the core, as in {@code ArchitectureTest} of {@code testrunner-app} (the two lists are the same on
     * purpose: using anything else from outside the core means adding it there and here). The workbench adds nothing
     * of its own.
     */
    static final List<String> CORE_API_PACKAGES = List.of(
            "at.hl7.testing.runner.core.model..", "at.hl7.testing.runner.core.config..",
            "at.hl7.testing.runner.core.spi..", "at.hl7.testing.runner.core.report..",
            "at.hl7.testing.runner.core.evaluate..", "at.hl7.testing.runner.core.ig..");

    static final List<String> CORE_API_TYPES = List.of(
            "at.hl7.testing.runner.core.engine.TestRunner", "at.hl7.testing.runner.core.engine.TestRunners",
            "at.hl7.testing.runner.core.engine.RunControl", "at.hl7.testing.runner.core.engine.RunListener",
            "at.hl7.testing.runner.core.engine.RunInfo", "at.hl7.testing.runner.core.engine.AssertionPreview",
            "at.hl7.testing.runner.core.engine.TestScriptInspector",
            // what the runner understands of an operation and an assertion, as data: the structured editor offers it (P4)
            "at.hl7.testing.runner.core.engine.ActionVocabulary",
            // a resource read from JSON or XML into one shape: what the generator of a CapabilityStatement reads it with (P4)
            "at.hl7.testing.runner.core.content.FhirElement",
            "at.hl7.testing.runner.core.engine.ConfigurationException",
            "at.hl7.testing.runner.core.http.HttpTransport", "at.hl7.testing.runner.core.http.JdkHttpTransport",
            "at.hl7.testing.runner.core.http.TimeLimitedHttp",
            "at.hl7.testing.runner.core.http.Exchange", "at.hl7.testing.runner.core.http.FhirRequest",
            "at.hl7.testing.runner.core.http.FhirResponse", "at.hl7.testing.runner.core.http.HttpHeaders",
            "at.hl7.testing.runner.core.http.FhirHttpClient", "at.hl7.testing.runner.core.http.CommunicationLog",
            "at.hl7.testing.runner.core.http.AccessTokens");

    @Test
    void theServicesUseNoSpringNoServletAndNoHapi() {
        noClasses().that().resideInAPackage(WORKBENCH + "..").and().resideOutsideOfPackage(WEB)
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.servlet..",
                        "org.apache.catalina..", "org.apache.tomcat..", "ca.uhn.fhir..", "org.hl7.fhir..",
                        "at.hl7.testing.runner.fhir..", "at.hl7.testing.runner.autoconfigure..",
                        "at.hl7.testing.runner.app..")
                .check(classes);
    }

    /**
     * ADR-0029: the services depend on {@code validation-cli} for the validators and for nothing else of it – the factory of the
     * managed validator and the adapter of an attached one, both behind the {@code ProfileValidator} port of the core.
     */
    @Test
    void theServicesUseOfTheValidationModuleIsTheFactoryAndTheAttachAdapterOnly() {
        noClasses().that().resideInAPackage(WORKBENCH + "..").and().resideOutsideOfPackage(WEB)
                .should().dependOnClassesThat(resideInAPackage("at.hl7.testing.runner.validation..").and(not(
                        DescribedPredicate.describe("ProfileValidators or ValidatorAttachedProfileValidator",
                                type -> type.getName().equals("at.hl7.testing.runner.validation.cli.ProfileValidators")
                                        || type.getName().equals(
                                        "at.hl7.testing.runner.validation.cli.ValidatorAttachedProfileValidator")))))
                .check(classes);
    }

    /**
     * ADR-0037: a generator's library is known to its adapter only. The services and the API of generators depend on no library;
     * the adapter modules, when there are some, are the only code that does – and nothing but an adapter depends on one.
     */
    @Test
    void theGeneratorApiKnowsNothingOfTheServicesOrTheWeb() {
        noClasses().that().resideInAPackage(WORKBENCH + ".generator..")
                .should().dependOnClassesThat().resideInAnyPackage(WORKBENCH + ".workspace..", WORKBENCH + ".ig..",
                        WORKBENCH + ".suite..", WORKBENCH + ".server..", WORKBENCH + ".explore..",
                        WORKBENCH + ".validate..", WORKBENCH + ".author..", WORKBENCH + ".generate..", WEB,
                        "org.springframework..", "at.hl7.testing.runner.validation..")
                .check(classes);
    }

    @Test
    void theWorkbenchUsesOnlyThePublicApiOfTheCore() {
        DescribedPredicate<JavaClass> api = resideInAnyPackage(CORE_API_PACKAGES.toArray(String[]::new))
                .or(DescribedPredicate.describe("a type of the core API " + CORE_API_TYPES,
                        type -> CORE_API_TYPES.stream().anyMatch(t -> type.getName().equals(t)
                                || type.getName().startsWith(t + "$"))));
        noClasses().that().resideInAPackage(WORKBENCH + "..")
                .should().dependOnClassesThat(resideInAPackage("at.hl7.testing.runner.core..").and(not(api)))
                .check(classes);
    }

    @Test
    void springMvcAndTheServletApiOnlyInTheWebPackage() {
        noClasses().that().resideOutsideOfPackage(WEB)
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..",
                        "org.springframework.http..", "jakarta.servlet..")
                .check(classes);
    }

    @Test
    void nothingOfTheExistingModulesKnowsTheWorkbench() {
        noClasses().that().resideInAnyPackage("at.hl7.testing.runner.core..", "at.hl7.testing.runner.fhir..",
                        "at.hl7.testing.runner.validation..", "at.hl7.testing.runner.autoconfigure..",
                        "at.hl7.testing.runner.app..")
                .should().dependOnClassesThat().resideInAPackage(WORKBENCH + "..").check(classes);
    }

    @Test
    void theServicePackagesAreFreeOfCycles() {
        slices().matching(WORKBENCH + ".(*)..").should().beFreeOfCycles().check(classes);
    }

    @Test
    void controllersCallServicesAndHoldNoRule() {
        noClasses().that().resideInAPackage(WORKBENCH + ".web.api..")
                .should().dependOnClassesThat().resideInAnyPackage("at.hl7.testing.runner.core..",
                        WORKBENCH + ".workspace.WorkbenchStore")
                .check(classes);
    }

    /** As in the other modules (ADR-0017): every reference-typed position of a public type says where null is allowed. */
    @Test
    void publicApiDeclaresWhereNullIsAllowed() {
        List<String> missing = new ArrayList<>();
        for (JavaClass type : classes) {
            if (!type.getPackageName().startsWith(WORKBENCH) || !isPublic(type)) {
                continue;
            }
            for (JavaMethod method : type.getMethods()) {
                if (!isApiMember(method) || method.getModifiers().contains(JavaModifier.SYNTHETIC)
                        || method.getModifiers().contains(JavaModifier.BRIDGE) || isGenerated(type, method)) {
                    continue;
                }
                if (!method.getRawReturnType().isPrimitive() && !hasNullness(method.reflect().getAnnotations())) {
                    missing.add(method.getFullName() + ": return value");
                }
                checkParameters(method.reflect().getParameters(), method.getFullName(), missing);
            }
            for (JavaConstructor constructor : type.getConstructors()) {
                if (isApiMember(constructor) && !constructor.getModifiers().contains(JavaModifier.SYNTHETIC)) {
                    checkParameters(constructor.reflect().getParameters(), constructor.getFullName(), missing);
                }
            }
            if (type.isRecord()) {
                for (RecordComponent component : type.reflect().getRecordComponents()) {
                    if (!component.getType().isPrimitive() && !hasNullness(component.getAnnotations())) {
                        missing.add(type.getName() + "." + component.getName() + ": record component");
                    }
                }
            }
        }
        assertThat(missing).as("public API without @Nonnull or @Nullable").isEmpty();
    }

    private static boolean isPublic(JavaClass type) {
        return type.getModifiers().contains(JavaModifier.PUBLIC) && !type.isAnnotation()
                && type.getEnclosingClass().map(outer -> isPublic(outer)).orElse(true);
    }

    private static boolean isApiMember(JavaCodeUnit member) {
        return member.getModifiers().contains(JavaModifier.PUBLIC)
                || member.getModifiers().contains(JavaModifier.PROTECTED)
                || member.getOwner().isInterface() && !member.getModifiers().contains(JavaModifier.PRIVATE);
    }

    /** What the compiler writes: enum {@code values}/{@code valueOf}, and a record's own {@code equals} and friends. */
    private static boolean isGenerated(JavaClass type, JavaMethod method) {
        String name = method.getName();
        if (type.isEnum()) {
            return name.equals("values") || name.equals("valueOf");
        }
        boolean objectMethod = name.equals("equals") && method.getParameters().size() == 1
                || (name.equals("hashCode") || name.equals("toString")) && method.getParameters().isEmpty();
        return type.isRecord() && objectMethod && !hasNullness(method.reflect().getAnnotations())
                && Arrays.stream(method.reflect().getParameters()).noneMatch(p -> hasNullness(p.getAnnotations()));
    }

    private static void checkParameters(Parameter[] parameters, String owner, List<String> missing) {
        for (Parameter parameter : parameters) {
            if (!parameter.getType().isPrimitive() && !hasNullness(parameter.getAnnotations())) {
                missing.add(owner + ": parameter " + parameter.getName());
            }
        }
    }

    private static boolean hasNullness(Annotation[] annotations) {
        return Arrays.stream(annotations).anyMatch(a -> a instanceof Nonnull || a instanceof Nullable);
    }
}
