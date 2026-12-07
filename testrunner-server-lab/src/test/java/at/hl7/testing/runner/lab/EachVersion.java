package at.hl7.testing.runner.lab;

import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Runs every test of the class once per FHIR version ({@link LabVersions#enabled()}): a run for R4 against the R4 lab
 * server, then one for R5 against the R5 server. The version is the argument of the class invocation, shown in the name
 * of the run (so {@code FhirPathOnResourcesIT [R5]} is the R5 run); a method that wants it declares a parameter of type
 * {@code FhirVersion} on a {@code @BeforeParameterizedClassInvocation} method ({@link LabIT}).
 */
@Documented
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@ParameterizedClass(name = "{0}")
@MethodSource("at.hl7.testing.runner.lab.LabVersions#enabled")
@interface EachVersion {
}
